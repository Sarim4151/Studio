package com.sarim.studio.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import com.sarim.studio.model.RenderCheckpoint
import com.sarim.studio.audio.AudioProjectResolver
import com.sarim.studio.audio.AacAudioExporter
import com.sarim.studio.model.RenderSegment
import com.sarim.studio.model.RenderSegmentStatus
import com.sarim.studio.model.SegmentedRenderManifest
import com.sarim.studio.model.StudioProject
import com.sarim.studio.device.DeviceCapabilityProfiler
import com.sarim.studio.render.RenderSegmentPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

data class SegmentedRenderResult(
    val finalUri: Uri,
    val totalFrames: Int,
    val framesPerSecond: Int,
    val segmentCount: Int,
    val resumedSegmentCount: Int,
    val provenanceUri: Uri? = null,
    val recoveryWarnings: List<String> = emptyList(),
)

/**
 * Creates scene-aware MP4 segments, verifies and checkpoints each one, resumes valid outputs,
 * then stream-copy stitches the segments into the user-selected final document.
 */
object SegmentedRenderCoordinator {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun renderAndStitch(
        context: Context,
        project: StudioProject,
        directoryTreeUri: Uri,
        finalOutputUri: Uri,
        targetSegmentFrames: Int = 5 * 60 * project.framesPerSecond,
        onProgress: (completedSegments: Int, totalSegments: Int, segmentFrame: Int, segmentFrames: Int) -> Unit = { _, _, _, _ -> },
    ): SegmentedRenderResult = withContext(Dispatchers.IO) {
        val preflight = VideoExportValidator.inspect(project, allowAudioTracks = true)
        require(preflight.canExport) { preflight.errors.joinToString("\n") }
        require(targetSegmentFrames > 0)
        val devicePolicy = DeviceCapabilityProfiler.inspect(context).renderPolicy
        val policySegmentFrames = devicePolicy.recommendedSegmentMinutes * 60 * project.framesPerSecond
        val effectiveSegmentFrames = minOf(targetSegmentFrames, policySegmentFrames).coerceAtLeast(project.framesPerSecond * 30)
        val fingerprint = fingerprint(project)
        val safeProjectKey = MessageDigest.getInstance("SHA-256")
            .digest(project.id.toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { "%02x".format(it) }
        val checkpointFile = AtomicFile(File(context.filesDir, "render-sessions/$safeProjectKey.json").apply {
            parentFile?.mkdirs()
        })
        val recoveryWarnings = mutableListOf<String>()
        val previousManifest = loadManifest(checkpointFile)
        if (checkpointFile.baseFile.exists() && previousManifest == null) {
            recoveryWarnings += "The previous render checkpoint was unreadable; a fresh render plan was created. Unreferenced segment files from the interrupted attempt may remain in the chosen output folder."
        }
        val reusableManifest = previousManifest?.takeIf {
            it.projectId == project.id && it.projectFingerprint == fingerprint &&
                it.framesPerSecond == project.framesPerSecond && it.width == project.width &&
                it.height == project.height && it.totalFrames == preflight.totalFrames &&
                isReusableManifest(it, preflight.totalFrames)
        }
        if (previousManifest != null && reusableManifest == null) {
            recoveryWarnings += "The previous checkpoint did not match this project revision or had invalid segment state; a fresh render plan was created. Its old output files were not deleted because their ownership could not be safely re-established."
        }
        var manifest = reusableManifest
            ?: createManifest(project, fingerprint, preflight.totalFrames, effectiveSegmentFrames)
        saveManifest(checkpointFile, manifest)

        val parentDocument = DocumentsContract.buildDocumentUriUsingTree(
            directoryTreeUri, DocumentsContract.getTreeDocumentId(directoryTreeUri),
        )
        var resumed = 0
        manifest.segments.forEachIndexed { index, originalSegment ->
            currentCoroutineContext().ensureActive()
            var segment = manifest.segments[index]
            val existingUri = segment.outputUri.takeIf { it.isNotBlank() }?.let(Uri::parse)
            if (segment.status == RenderSegmentStatus.COMPLETE && existingUri != null &&
                segment.checksum.isNotBlank() &&
                runCatching {
                    checksum(context, existingUri) == segment.checksum &&
                        validateVideo(context, existingUri, project.width, project.height,
                            segment.frameCount, project.framesPerSecond)
                }.getOrDefault(false)
            ) {
                resumed++
                withContext(Dispatchers.Main) { onProgress(index, manifest.segments.size, segment.frameCount, segment.frameCount) }
                return@forEachIndexed
            }

            if (existingUri != null) {
                // Never trust a partially written file after interruption; discard it and start fresh.
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, existingUri) }
            }
            val outputUri = DocumentsContract.createDocument(
                context.contentResolver,
                parentDocument,
                "video/mp4",
                "segment_${(index + 1).toString().padStart(3, '0')}_${segment.startFrame}-${segment.endFrameExclusive}_${manifest.planId.take(8)}.mp4",
            ) ?: error("Could not create MP4 for segment ${index + 1}")
            segment = segment.copy(status = RenderSegmentStatus.RENDERING, outputUri = outputUri.toString(), checksum = "")
            manifest = updateSegment(manifest, index, segment)
            saveManifest(checkpointFile, manifest)

            try {
                Mp4VideoExporter.exportSegment(
                    context, project, segment.startFrame, segment.endFrameExclusive, outputUri,
                    allowAudioTracks = true,
                ) { completed, total ->
                    onProgress(index, manifest.segments.size, completed, total)
                }
                require(validateVideo(context, outputUri, project.width, project.height,
                    segment.frameCount, project.framesPerSecond)) {
                    "Segment ${index + 1} failed MP4 validation"
                }
                val digest = checksum(context, outputUri)
                segment = segment.copy(
                    status = RenderSegmentStatus.COMPLETE,
                    checksum = digest,
                )
                manifest = updateSegment(manifest, index, segment)
                saveManifest(checkpointFile, manifest)
                onProgress(index, manifest.segments.size, segment.frameCount, segment.frameCount)
            } catch (error: Throwable) {
                segment = segment.copy(status = RenderSegmentStatus.FAILED)
                manifest = updateSegment(manifest, index, segment)
                saveManifest(checkpointFile, manifest)
                if (error is CancellationException) throw error
                throw error
            }
        }

        check(manifest.segments.all { it.status == RenderSegmentStatus.COMPLETE }) {
            "One or more render segments are incomplete"
        }
        val inputs = manifest.segments.map { segment ->
            Mp4SegmentInput(Uri.parse(segment.outputUri), segment.frameCount, project.framesPerSecond)
        }
        val hasAudibleAudio = project.scenes.any { scene ->
            scene.tracks.any { track ->
                track.kind == com.sarim.studio.model.TimelineTrackKind.AUDIO && !track.muted &&
                    track.clips.any { clip -> !clip.sourceUri.isNullOrBlank() && clip.visible && !clip.audioMix.muted &&
                        scene.layers.none { it.id == clip.layerId && !it.visible } }
            }
        }
        val stitched = if (hasAudibleAudio) {
            val videoFile = File(context.cacheDir, "studio-video-${manifest.planId}.mp4")
            val audioFile = File(context.cacheDir, "studio-audio-${manifest.planId}.m4a")
            runCatching { videoFile.delete() }
            runCatching { audioFile.delete() }
            try {
                val video = Mp4SegmentStitcher.stitch(context, inputs, Uri.fromFile(videoFile))
                val audioSampleRate = project.continuityProfile?.audioSampleRate ?: 48_000
                val audioClips = AudioProjectResolver.prepare(context, project, sampleRate = audioSampleRate)
                AacAudioExporter.export(
                    context, audioClips, sampleRate = audioSampleRate,
                    framesPerSecond = project.framesPerSecond,
                    totalFrames = preflight.totalFrames,
                    outputFile = audioFile,
                ) { completed, total ->
                    onProgress(
                        manifest.segments.size - 1,
                        manifest.segments.size,
                        completed,
                        total,
                    )
                }
                val finalUri = Mp4AudioMuxer.mux(
                    context, videoFile, audioFile, finalOutputUri,
                )
                require(hasAudioTrack(context, finalUri)) { "Final MP4 is missing its AAC audio track" }
                Mp4StitchResult(finalUri, video.totalFrames, video.framesPerSecond)
            } finally {
                runCatching { videoFile.delete() }
                runCatching { audioFile.delete() }
                AudioProjectResolver.clearCache(context)
            }
        } else {
            Mp4SegmentStitcher.stitch(context, inputs, finalOutputUri)
        }
        require(validateVideo(context, stitched.uri, project.width, project.height,
            stitched.totalFrames, stitched.framesPerSecond)) {
            "Final stitched MP4 failed validation"
        }
        // Persist provenance before deleting resumable intermediates. If sidecar creation fails,
        // the completed segments and checkpoint remain available for a retry.
        val provenanceUri = ExportProvenanceWriter.write(
            context, project, directoryTreeUri, stitched.uri, manifest.planId, recoveryWarnings,
        )
        // Keep intermediates if rendering, stitching or provenance writing fails.
        // Once both final video and provenance report are verified, remove temporary segments.
        manifest.segments.forEach { segment ->
            segment.outputUri.takeIf { it.isNotBlank() }?.let { uri ->
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, Uri.parse(uri)) }
            }
        }
        runCatching { checkpointFile.delete() }
        SegmentedRenderResult(
            stitched.uri, stitched.totalFrames, stitched.framesPerSecond,
            manifest.segments.size, resumed, provenanceUri, recoveryWarnings.toList(),
        )
    }

    private fun isReusableManifest(
        manifest: SegmentedRenderManifest,
        totalFrames: Int,
    ): Boolean {
        if (manifest.segments.isEmpty()) return false
        var expectedStart = 0
        manifest.segments.forEachIndexed { index, segment ->
            if (segment.index != index || segment.startFrame != expectedStart ||
                segment.endFrameExclusive <= segment.startFrame ||
                segment.endFrameExclusive > totalFrames
            ) return false
            if (segment.status == RenderSegmentStatus.COMPLETE &&
                (segment.outputUri.isBlank() || segment.checksum.isBlank())
            ) return false
            expectedStart = segment.endFrameExclusive
        }
        if (expectedStart != totalFrames) return false
        val completedIndices = manifest.segments
            .filter { it.status == RenderSegmentStatus.COMPLETE }
            .map { it.index }
        return manifest.checkpoint.projectId == manifest.projectId &&
            manifest.checkpoint.planId == manifest.planId &&
            manifest.checkpoint.completedSegmentIndices == completedIndices
    }

    private fun createManifest(
        project: StudioProject,
        fingerprint: String,
        totalFrames: Int,
        targetSegmentFrames: Int,
    ): SegmentedRenderManifest {
        var cursor = 0
        val boundaries = project.scenes.dropLast(1).map { scene ->
            cursor += scene.durationFrames
            cursor
        }
        val segments = RenderSegmentPlanner.plan(totalFrames, targetSegmentFrames, boundaries)
        val planId = java.util.UUID.randomUUID().toString()
        return SegmentedRenderManifest(
            projectId = project.id,
            projectFingerprint = fingerprint,
            planId = planId,
            width = project.width,
            height = project.height,
            framesPerSecond = project.framesPerSecond,
            totalFrames = totalFrames,
            targetSegmentFrames = targetSegmentFrames,
            segments = segments,
            checkpoint = RenderCheckpoint(project.id, planId),
        )
    }

    private fun updateSegment(
        manifest: SegmentedRenderManifest,
        index: Int,
        segment: RenderSegment,
    ): SegmentedRenderManifest {
        val segments = manifest.segments.toMutableList().also { it[index] = segment }
        val completed = segments.filter { it.status == RenderSegmentStatus.COMPLETE }.map { it.index }
        return manifest.copy(
            segments = segments,
            checkpoint = manifest.checkpoint.copy(
                completedSegmentIndices = completed,
                lastUpdatedEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun loadManifest(file: AtomicFile): SegmentedRenderManifest? =
        runCatching { file.openRead().bufferedReader().use { json.decodeFromString<SegmentedRenderManifest>(it.readText()) } }
            .getOrNull()

    private fun saveManifest(file: AtomicFile, manifest: SegmentedRenderManifest) {
        val stream = file.startWrite()
        try {
            stream.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }

    private fun fingerprint(project: StudioProject): String {
        val bytes = json.encodeToString(StudioProject.serializer(), project).toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun checksum(context: Context, uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(uri)
            ?: error("Could not read rendered segment for checksum")
        input.use { stream ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun hasAudioTrack(context: Context, uri: Uri): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            (0 until extractor.trackCount).any { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } catch (_: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun validateVideo(
        context: Context,
        uri: Uri,
        expectedWidth: Int,
        expectedHeight: Int,
        expectedFrames: Int,
        fps: Int,
    ): Boolean {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val expectedDuration = expectedFrames.toLong() * 1000L / fps
            width == expectedWidth && height == expectedHeight && duration != null &&
                kotlin.math.abs(duration - expectedDuration) <= maxOf(100L, 2_000L / fps)
        } catch (_: Exception) {
            false
        } finally {
            runCatching { retriever.release() }
        }
    }
}
