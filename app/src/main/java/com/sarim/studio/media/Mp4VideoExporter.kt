package com.sarim.studio.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.app.ActivityManager
import android.os.PowerManager
import kotlinx.coroutines.delay
import com.sarim.studio.device.DeviceCapabilityProfiler
import com.sarim.studio.audio.AacAudioExporter
import com.sarim.studio.audio.AudioProjectResolver
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import java.io.File
import com.sarim.studio.render.ProceduralGraphicRenderer
import com.sarim.studio.render.SceneFrameResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class VideoExportResult(
    val uri: Uri,
    val width: Int,
    val height: Int,
    val frames: Int,
    val framesPerSecond: Int,
    val mimeType: String = "video/mp4",
    val provenanceUri: Uri? = null,
)

/**
 * Sequential CPU-rendered H.264 export for the procedural scene renderer.
 * Frames are generated, converted and submitted one at a time; no video-length bitmap/PCM arrays exist.
 */
object Mp4VideoExporter {
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val MAX_BITRATE = 16_000_000

    suspend fun export(
        context: Context,
        project: StudioProject,
        outputUri: Uri,
        onProgress: (completedFrames: Int, totalFrames: Int) -> Unit = { _, _ -> },
    ): VideoExportResult {
        val preflight = VideoExportValidator.inspect(project, allowAudioTracks = true)
        require(preflight.canExport) { preflight.errors.joinToString("\n") }
        val hasAudibleAudio = project.scenes.any { scene ->
            scene.tracks.any { track ->
                track.kind == TimelineTrackKind.AUDIO && !track.muted &&
                    track.clips.any { clip ->
                        !clip.sourceUri.isNullOrBlank() && clip.visible && !clip.audioMix.muted &&
                            scene.layers.none { it.id == clip.layerId && !it.visible }
                    }
            }
        }
        val result = if (hasAudibleAudio) {
            val videoFile = File(context.cacheDir, "studio-single-video-${project.id}.mp4")
            val audioFile = File(context.cacheDir, "studio-single-audio-${project.id}.m4a")
            runCatching { videoFile.delete() }
            runCatching { audioFile.delete() }
            try {
                val videoOnly = exportRange(
                    context, project, Uri.fromFile(videoFile), 0, preflight.totalFrames, true,
                ) { done, total -> onProgress((done * 0.85f).toInt(), total) }
                val muxedOk = runCatching {
                    val sampleRate = project.continuityProfile?.audioSampleRate ?: 48_000
                    val audioClips = AudioProjectResolver.prepare(context, project, sampleRate = sampleRate)
                    if (audioClips.isNotEmpty()) {
                        AacAudioExporter.export(
                            context, audioClips, sampleRate = sampleRate,
                            framesPerSecond = project.framesPerSecond,
                            totalFrames = preflight.totalFrames,
                            outputFile = audioFile,
                        ) { done, total ->
                            onProgress((total * 0.85f + done * 0.15f).toInt().coerceAtMost(total), total)
                        }
                        Mp4AudioMuxer.mux(context, videoFile, audioFile, outputUri)
                        true
                    } else false
                }.getOrDefault(false)
                if (muxedOk) {
                    videoOnly.copy(uri = outputUri)
                } else {
                    context.contentResolver.openOutputStream(outputUri)?.use { out ->
                        videoFile.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: error("Could not write fallback video output")
                    videoOnly.copy(uri = outputUri)
                }
            } finally {
                runCatching { videoFile.delete() }
                runCatching { audioFile.delete() }
                runCatching { AudioProjectResolver.clearCache(context) }
            }
        } else {
            exportRange(context, project, outputUri, 0, preflight.totalFrames, true, onProgress)
        }
        require(validateOutput(context, result)) { "The encoded MP4 did not pass metadata validation" }
        val provenanceUri = ExportProvenanceWriter.writeBesideDocument(context, project, result.uri)
        return result.copy(provenanceUri = provenanceUri)
    }

    /** Encodes a half-open master-timeline frame range as an independently playable MP4 segment. */
    suspend fun exportSegment(
        context: Context,
        project: StudioProject,
        startFrame: Int,
        endFrameExclusive: Int,
        outputUri: Uri,
        allowAudioTracks: Boolean = false,
        onProgress: (completedFrames: Int, totalFrames: Int) -> Unit = { _, _ -> },
    ): VideoExportResult {
        val preflight = VideoExportValidator.inspect(project, allowAudioTracks)
        require(preflight.canExport) { preflight.errors.joinToString("\n") }
        require(startFrame >= 0 && endFrameExclusive > startFrame && endFrameExclusive <= preflight.totalFrames)
        val result = exportRange(context, project, outputUri, startFrame, endFrameExclusive, allowAudioTracks, onProgress)
        require(validateOutput(context, result)) { "The encoded segment did not pass metadata validation" }
        return result
    }

    private suspend fun exportRange(
        context: Context,
        project: StudioProject,
        outputUri: Uri,
        startFrame: Int,
        endFrameExclusive: Int,
        allowAudioTracks: Boolean,
        onProgress: (completedFrames: Int, totalFrames: Int) -> Unit,
    ): VideoExportResult = withContext(Dispatchers.IO) {
        val preflight = VideoExportValidator.inspect(project, allowAudioTracks)
        require(preflight.canExport) { preflight.errors.joinToString("\n") }
        val width = project.width
        val height = project.height
        val fps = project.framesPerSecond
        val totalFrames = endFrameExclusive - startFrame
        val choice = findEncoder(width, height, fps)
        val codecInfo = choice.info
        val colorFormat = choice.colorFormat
        val yuvLayout = choice.layout
        val yuvStandard = if (width >= 1280 || height >= 720) Yuv420Converter.Standard.BT709
            else Yuv420Converter.Standard.BT601
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            val bitrate = (width.toLong() * height * fps / 5L).coerceIn(1_000_000L, MAX_BITRATE.toLong()).toInt()
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            setInteger(MediaFormat.KEY_COLOR_STANDARD,
                if (yuvStandard == Yuv420Converter.Standard.BT709) MediaFormat.COLOR_STANDARD_BT709
                else MediaFormat.COLOR_STANDARD_BT601_NTSC)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        }

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        val yuv = ByteArray(width * height * 3 / 2)
        val descriptor = try {
            context.contentResolver.openFileDescriptor(outputUri, "w")
                ?: error("Could not open the selected output document")
        } catch (error: Throwable) {
            bitmap.recycle()
            throw error
        }
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerTrack = -1
        val canvas = Canvas(bitmap)
        val renderer = ProceduralGraphicRenderer(context.filesDir.resolve("assets"))
        val devicePolicy = DeviceCapabilityProfiler.inspect(context).renderPolicy
        var videoCompositor = VideoFrameCompositor(context, devicePolicy.maxConcurrentVideoDecoders)
        var compositorSceneId = project.scenes.first().id
        try {
            val activeEncoder = MediaCodec.createByCodecName(codecInfo.name)
            encoder = activeEncoder
            activeEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            activeEncoder.start()
            val activeMuxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            val bufferInfo = MediaCodec.BufferInfo()
            var outputEnded = false
            var lastOutputProgressNs = System.nanoTime()

            fun drain(endOfStream: Boolean): Boolean {
                var sawEnd = false
                while (true) {
                    val outputIndex = activeEncoder.dequeueOutputBuffer(
                        bufferInfo, if (endOfStream) 10_000 else 0,
                    )
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) return sawEnd
                            if (System.nanoTime() - lastOutputProgressNs > 30_000_000_000L) {
                                error("Video encoder stalled while finalizing")
                            }
                            return sawEnd
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxerStarted) { "Encoder changed output format more than once" }
                            muxerTrack = activeMuxer.addTrack(activeEncoder.outputFormat)
                            activeMuxer.start()
                            muxerStarted = true
                            lastOutputProgressNs = System.nanoTime()
                        }
                        outputIndex >= 0 -> {
                            val encoded = activeEncoder.getOutputBuffer(outputIndex)
                            if (encoded != null && bufferInfo.size > 0 &&
                                bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                            ) {
                                check(muxerStarted) { "Encoder produced a sample before its output format" }
                                val sample = encoded.duplicate()
                                sample.position(bufferInfo.offset)
                                sample.limit(bufferInfo.offset + bufferInfo.size)
                                activeMuxer.writeSampleData(muxerTrack, sample, bufferInfo)
                                lastOutputProgressNs = System.nanoTime()
                            }
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) sawEnd = true
                            activeEncoder.releaseOutputBuffer(outputIndex, false)
                            if (sawEnd) return true
                        }
                    }
                }
            }

            var lastSceneIndex = -1
            for (frameIndex in startFrame until endFrameExclusive) {
                currentCoroutineContext().ensureActive()
                if ((frameIndex - startFrame) % fps.coerceAtLeast(1) == 0) awaitRenderHeadroom(context)
                val position = SceneFrameResolver.resolve(project.scenes, frameIndex)
                val scene = position.scene
                if (position.sceneIndex != lastSceneIndex || scene.id != compositorSceneId) {
                    videoCompositor.close()
                    videoCompositor = VideoFrameCompositor(context, devicePolicy.maxConcurrentVideoDecoders)
                    compositorSceneId = scene.id
                    lastSceneIndex = position.sceneIndex
                }
                val localFrame = position.localFrame
                bitmap.eraseColor(Color.BLACK)
                SceneFrameRenderer.render(
                    canvas = canvas,
                    scene = scene,
                    frame = localFrame.toFloat(),
                    framesPerSecond = fps,
                    width = width,
                    height = height,
                    renderer = renderer,
                    videoCompositor = videoCompositor,
                )
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
                Yuv420Converter.convertInto(pixels, width, height, yuvLayout, yuv, yuvStandard)

                var inputIndex = activeEncoder.dequeueInputBuffer(10_000)
                while (inputIndex < 0) {
                    drain(false)
                    currentCoroutineContext().ensureActive()
                    inputIndex = activeEncoder.dequeueInputBuffer(10_000)
                }
                val presentationTimeUs = (frameIndex - startFrame).toLong() * 1_000_000L / fps
                if (choice.flexibleImageInput) {
                    val inputImage = activeEncoder.getInputImage(inputIndex)
                        ?: error("Flexible YUV420 encoder did not expose an input Image")
                    try {
                        Yuv420Converter.writePlanarToImage(yuv, width, height, inputImage)
                    } finally {
                        inputImage.close()
                    }
                    activeEncoder.queueInputBuffer(inputIndex, 0, 0, presentationTimeUs, 0)
                } else {
                    val input = activeEncoder.getInputBuffer(inputIndex)
                        ?: error("Video encoder returned no input buffer")
                    input.clear()
                    require(input.remaining() >= yuv.size) { "Encoder input buffer is smaller than one YUV frame" }
                    input.put(yuv)
                    activeEncoder.queueInputBuffer(inputIndex, 0, yuv.size, presentationTimeUs, 0)
                }
                drain(false)

                val completedFrames = frameIndex - startFrame + 1
                if (completedFrames % fps.coerceAtLeast(1) == 0 || completedFrames == totalFrames) {
                    withContext(Dispatchers.Main) { onProgress(completedFrames, totalFrames) }
                }
            }

            var eosInput = activeEncoder.dequeueInputBuffer(10_000)
            while (eosInput < 0) {
                drain(false)
                currentCoroutineContext().ensureActive()
                eosInput = activeEncoder.dequeueInputBuffer(10_000)
            }
            activeEncoder.queueInputBuffer(
                eosInput, 0, 0, totalFrames.toLong() * 1_000_000L / fps,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
            )
            while (!outputEnded) {
                currentCoroutineContext().ensureActive()
                outputEnded = drain(true)
            }
            check(muxerStarted) { "Encoder did not produce an MP4 output track" }
            VideoExportResult(outputUri, width, height, totalFrames, fps)
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoCompositor.close() }
            runCatching { bitmap.recycle() }
            runCatching { descriptor.close() }
        }
    }

    private suspend fun awaitRenderHeadroom(context: Context) {
        val app = context.applicationContext
        val activityManager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(activityManager::getMemoryInfo)
        check(!memory.lowMemory && memory.availMem >= 512L * 1024L * 1024L) {
            "Rendering paused because Android reports critically low available memory. The current segment can be retried."
        }
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) return
        var waitedMs = 0
        while (power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE && waitedMs < 60_000) {
            currentCoroutineContext().ensureActive()
            delay(5_000)
            waitedMs += 5_000
        }
        check(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) {
            "Rendering stopped because the device remained at severe thermal status. Retry after cooling."
        }
    }

    private suspend fun validateOutput(context: Context, result: VideoExportResult): Boolean =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, result.uri)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                val expected = result.frames.toLong() * 1_000L / result.framesPerSecond
                width == result.width && height == result.height && duration != null &&
                    kotlin.math.abs(duration - expected) <= maxOf(1200L, 4_000L / result.framesPerSecond)
            } catch (_: Exception) {
                false
            } finally {
                runCatching { retriever.release() }
            }
        }

    private data class EncoderChoice(
        val info: MediaCodecInfo,
        val colorFormat: Int,
        val layout: Yuv420Converter.Layout,
        val flexibleImageInput: Boolean = false,
    )

    private fun findEncoder(width: Int, height: Int, fps: Int): EncoderChoice {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(MIME, ignoreCase = true) } }
            .sortedBy { info -> if (android.os.Build.VERSION.SDK_INT >= 29 && info.isHardwareAccelerated) 0 else 1 }
        for (info in codecs) {
            val capabilities = runCatching { info.getCapabilitiesForType(MIME) }.getOrNull() ?: continue
            val videoCapabilities = capabilities.videoCapabilities ?: continue
            if (!videoCapabilities.areSizeAndRateSupported(width, height, fps.toDouble())) continue
            val formats = capabilities.colorFormats.toSet()
            // Flexible Image input exposes actual row/pixel strides, avoiding assumptions about
            // vendor-specific padded byte-buffer layouts. Prefer it whenever the encoder supports it.
            if (MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible in formats) {
                return EncoderChoice(info, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
                    Yuv420Converter.Layout.PLANAR, flexibleImageInput = true)
            }
            if (MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in formats) {
                return EncoderChoice(info, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
                    Yuv420Converter.Layout.SEMI_PLANAR)
            }
            if (MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar in formats) {
                return EncoderChoice(info, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
                    Yuv420Converter.Layout.PLANAR)
            }
        }
        error("No H.264 encoder supports ${width}x${height} at ${fps} FPS with a compatible YUV420 input format")
    }
}
