package com.sarim.studio.audio.production

import com.sarim.studio.audio.AudioLoudnessProcessor
import com.sarim.studio.editor.TimelineEditor
import com.sarim.studio.library.AssetPackManager
import com.sarim.studio.library.UnifiedAssetRegistry
import com.sarim.studio.model.AudioClipMixSettings
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineClip
import com.sarim.studio.model.TimelineTrack
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

@Serializable
data class AudioExportConfig(
    val sampleRate: Int = 44_100,
    val channels: Int = 2, // 1 = mono, 2 = stereo
    val bitDepth: Int = 16,
    val bitrateBps: Int = 192_000,
    val masterDspPreset: AudioDspPreset = AudioDspPreset.BROADCAST_MASTER,
    val audioOnlyWav: Boolean = false,
) {
    init {
        require(sampleRate in setOf(22_050, 44_100, 48_000)) { "Supported sample rates: 22050, 44100, 48000" }
        require(channels in 1..2) { "Channels must be 1 (mono) or 2 (stereo)" }
        require(bitDepth == 16) { "PCM16 export supported" }
        require(bitrateBps in 64_000..320_000)
    }
}

data class AudioQualityReport(
    val rmsDbfs: Float,
    val samplePeak: Float,
    val clippedSamples: Int,
    val hasUnintendedSilence: Boolean,
    val timingDriftMs: Long,
    val passed: Boolean,
    val warnings: List<String>,
)

/**
 * Stage 9 — Final Audio Quality Inspector & Standalone WAV Exporter.
 * Measures loudness, peak/clipping, unintended silence, and sync drift before export.
 */
object AudioExportQualityInspector {

    fun inspectMix(
        interleavedStereo: FloatArray,
        sampleRate: Int,
        expectedDurationMs: Long,
        peakLimit: Float = 0.99f,
    ): AudioQualityReport {
        val warnings = mutableListOf<String>()
        if (interleavedStereo.isEmpty()) {
            return AudioQualityReport(
                rmsDbfs = Float.NEGATIVE_INFINITY,
                samplePeak = 0f,
                clippedSamples = 0,
                hasUnintendedSilence = true,
                timingDriftMs = expectedDurationMs,
                passed = false,
                warnings = listOf("Mix buffer is empty."),
            )
        }
        val loudness = AudioLoudnessProcessor.measure(interleavedStereo)
        var clipped = 0
        var silentSamples = 0
        for (s in interleavedStereo) {
            if (abs(s) >= peakLimit) clipped++
            if (abs(s) < 1e-4f) silentSamples++
        }
        val silenceRatio = silentSamples.toFloat() / interleavedStereo.size
        val hasSilence = silenceRatio > 0.98f
        val actualMs = ((interleavedStereo.size / 2L) * 1000L) / sampleRate.coerceAtLeast(1)
        val driftMs = abs(actualMs - expectedDurationMs)

        if (clipped > 0) warnings += "Detected $clipped clipped samples (peak=${String.format(java.util.Locale.US, "%.3f", loudness.samplePeak)})."
        if (hasSilence) warnings += "Track is nearly silent (${(silenceRatio * 100).toInt()}% silence)."
        if (driftMs > 100L) warnings += "Audio/video timing drift is ${driftMs}ms (exceeds 100ms threshold)."

        return AudioQualityReport(
            rmsDbfs = loudness.dbfs,
            samplePeak = loudness.samplePeak,
            clippedSamples = clipped,
            hasUnintendedSilence = hasSilence,
            timingDriftMs = driftMs,
            passed = clipped == 0 && !hasSilence && driftMs <= 100L,
            warnings = warnings,
        )
    }

    /** Writes a standalone 16-bit PCM WAV file (mono or stereo) for audio-only export. */
    fun writeWavExport(
        interleavedStereo: FloatArray,
        config: AudioExportConfig,
        outputFile: File,
    ): File {
        require(interleavedStereo.size % 2 == 0)
        val processed = AudioDspChain.processStereo(
            interleavedStereo,
            config.sampleRate,
            AudioDspSettings.forPreset(config.masterDspPreset),
        )
        val frames = processed.size / 2
        val outSamples = if (config.channels == 1) {
            ShortArray(frames) { i ->
                val mono = 0.5f * (processed[i * 2] + processed[i * 2 + 1])
                (mono.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
        } else {
            ShortArray(processed.size) { i ->
                (processed[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
        }
        val dataBytes = outSamples.size * 2
        outputFile.parentFile?.mkdirs()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1) // PCM
            putShort(config.channels.toShort())
            putInt(config.sampleRate)
            putInt(config.sampleRate * config.channels * 2)
            putShort((config.channels * 2).toShort())
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataBytes)
        }.array()
        val body = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        outSamples.forEach { body.putShort(it) }
        FileOutputStream(outputFile).use { out ->
            out.write(header)
            out.write(body.array())
        }
        return outputFile
    }
}

/**
 * Stage 8 — AI Sound Director.
 * Reads an approved NarrationScriptDocument, places narration clips, ducked background music,
 * and Phase 5 starter SFX onto editable audio tracks, synchronizes captions & multi-speaker
 * lip-sync, and strictly preserves manually edited audio clips.
 */
object AiSoundDirector {

    fun assembleAudioProduction(
        project: StudioProject,
        document: NarrationScriptDocument,
        packManager: AssetPackManager? = null,
        includeMusic: Boolean = true,
        includeTransitionSfx: Boolean = true,
        manuallyEditedAudioClipIds: Set<String> = emptySet(),
    ): Pair<StudioProject, SubtitleTrack> {
        val fps = project.framesPerSecond.coerceAtLeast(1)
        val catalog = UnifiedAssetRegistry.collectCatalog(packManager)
        val subtitleTrack = SubtitleAndTranscriptEngine.buildTrackFromNarration(document)

        val updatedScenes = project.scenes.map { baseScene ->
            var scene = baseScene
            val audioLayer = scene.layers.firstOrNull { it.kind == LayerKind.AUDIO }
                ?: StudioLayer(name = "Narration & Mix", kind = LayerKind.AUDIO).also { scene = TimelineEditor.addLayer(scene, it) }
            val textLayer = scene.layers.firstOrNull { it.kind == LayerKind.TEXT }
                ?: StudioLayer(name = "Synced Subtitles", kind = LayerKind.TEXT).also { scene = TimelineEditor.addLayer(scene, it) }
            val narrTrack = scene.tracks.firstOrNull { it.kind == TimelineTrackKind.AUDIO }
                ?: TimelineTrack(name = "Narration", kind = TimelineTrackKind.AUDIO).also { scene = TimelineEditor.addTrack(scene, it) }
            val textTrack = scene.tracks.firstOrNull { it.kind == TimelineTrackKind.TEXT }
                ?: TimelineTrack(name = "Subtitles", kind = TimelineTrackKind.TEXT).also { scene = TimelineEditor.addTrack(scene, it) }

            val preservedManualClips = narrTrack.clips.filter { it.id in manuallyEditedAudioClipIds }
            val sceneSegments = document.segments.filter { it.sceneId == scene.id }

            val newAudioClips = mutableListOf<TimelineClip>()
            var cursorMs = 0L
            for (seg in sceneSegments) {
                cursorMs += seg.pauseBeforeMs
                val startFrame = ((cursorMs / 1000f) * fps).toInt().coerceAtLeast(0)
                val durFrames = ((seg.audioDurationMs.coerceAtLeast(500L) / 1000f) * fps).toInt().coerceAtLeast(4)
                val clipId = "narr_${seg.id}"
                if (clipId !in manuallyEditedAudioClipIds) {
                    val uri = seg.cachedAudioPath?.let { p -> if (p.startsWith("/")) File(p).toURI().toString() else p }
                    newAudioClips += TimelineClip(
                        id = clipId,
                        layerId = audioLayer.id,
                        startFrame = startFrame,
                        durationFrames = durFrames,
                        sourceUri = uri,
                        sourceMimeType = "audio/wav",
                        sourceDurationMs = seg.audioDurationMs,
                        assetId = seg.id,
                        audioMix = AudioClipMixSettings(volume = 1.0f, targetLufs = -16f, duckingGroup = "narration"),
                    )
                }
                scene = TimelineEditor.addCaption(scene, textTrack.id, textLayer.id, seg.text, startFrame, durFrames)
                cursorMs += seg.audioDurationMs.coerceAtLeast(500L) + seg.pauseAfterMs
            }

            scene = scene.copy(
                tracks = scene.tracks.map { tr ->
                    if (tr.id == narrTrack.id) tr.copy(clips = preservedManualClips + newAudioClips) else tr
                },
            )

            // Add ducked background music bed + transition SFX from Phase 5 library
            if (includeMusic) {
                catalog.firstOrNull { it.id == "mus_ambient_drone" }?.let { bgm ->
                    scene = UnifiedAssetRegistry.applyAsset(scene, bgm, null, null, 0, fps).first
                }
            }
            if (includeTransitionSfx) {
                catalog.firstOrNull { it.id == "sfx_whoosh" }?.let { whoosh ->
                    scene = UnifiedAssetRegistry.applyAsset(scene, whoosh, null, null, 0, fps).first
                }
            }

            // Sync multi-speaker dialogue lip-sync onto character rigs
            scene = DialogueLipSyncCoordinator.synchronizeDialogueTurns(scene, document, fps)
            scene
        }

        return project.copy(scenes = updatedScenes) to subtitleTrack
    }
}
