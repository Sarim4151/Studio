package com.sarim.studio.device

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
import android.os.Build
import android.os.PowerManager
import com.sarim.studio.media.Yuv420Converter
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.render.ProceduralGraphicRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

data class WorkloadBenchmarkResult(
    val canvasFramesPerSecond: Double,
    val yuvFramesPerSecond: Double,
    val encoderFramesPerSecond: Double?,
    val decoderFramesPerSecond: Double?,
    val encoderName: String?,
    val encodedFrames: Int,
    val elapsedMs: Long,
    val thermalStop: Boolean,
    val completedAtEpochMs: Long = System.currentTimeMillis(),
) {
    fun toReportText(): String = buildString {
        appendLine("Studio workload benchmark")
        appendLine("Studio procedural renderer (software Canvas): %.1f FPS".format(canvasFramesPerSecond))
        appendLine("ARGB to YUV420: %.1f FPS".format(yuvFramesPerSecond))
        appendLine("H.264 encoder: ${encoderFramesPerSecond?.let { "%.1f FPS".format(it) } ?: "not available"}")
        appendLine("MediaMetadataRetriever decode: ${decoderFramesPerSecond?.let { "%.1f FPS".format(it) } ?: "not available"}")
        appendLine("Encoder: ${encoderName ?: "not available"}")
        appendLine("Encoded frames: $encodedFrames")
        appendLine("Elapsed: $elapsedMs ms")
        appendLine("Stopped for thermal state: $thermalStop")
        appendLine("Completed: $completedAtEpochMs")
    }
}

/**
 * Short, opt-in, bounded benchmark of the same Android Canvas, YUV420 conversion and MediaCodec
 * primitives used by Studio export. It allocates only one small bitmap and bounded frame buffers.
 */
object StudioWorkloadBenchmark {
    private const val WIDTH = 640
    private const val HEIGHT = 360
    private const val FPS = 30
    private const val MAX_RENDER_FRAMES = 120
    private const val MAX_ENCODE_FRAMES = 90

    suspend fun run(context: Context): WorkloadBenchmarkResult = withContext(Dispatchers.Default) {
        val started = System.nanoTime()
        val power = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val renderer = ProceduralGraphicRenderer(context.applicationContext.filesDir.resolve("assets"))
        val elements = (0 until 42).map { index ->
            GraphicElement(
                kind = when (index % 4) {
                    0 -> GraphicElementKind.ROUNDED_RECTANGLE
                    1 -> GraphicElementKind.ELLIPSE
                    2 -> GraphicElementKind.LINE
                    else -> GraphicElementKind.TEXT
                },
                x = ((index * 19) % 80) / 100f,
                y = ((index * 13) % 80) / 100f,
                width = 0.12f + (index % 5) * 0.025f,
                height = 0.08f + (index % 4) * 0.02f,
                startX = 0.05f,
                startY = 0.1f,
                endX = 0.9f,
                endY = 0.85f,
                colorArgb = Color.rgb((index * 37) % 255, (index * 67) % 255, (index * 97) % 255),
                text = "Studio $index",
                textSize = 0.025f,
                durationSeconds = 10f,
            )
        }
        val pixels = IntArray(WIDTH * HEIGHT)
        val yuv = ByteArray(WIDTH * HEIGHT * 3 / 2)
        var thermalStop = false
        var canvasFrames = 0
        var yuvFrames = 0
        var encoderFps: Double? = null
        var decoderFps: Double? = null
        var encoderName: String? = null
        var encodedFrames = 0
        try {
            val renderStart = System.nanoTime()
            for (frame in 0 until MAX_RENDER_FRAMES) {
                currentCoroutineContext().ensureActive()
                if (shouldStopForThermal(power)) { thermalStop = true; break }
                canvas.drawColor(Color.rgb(8, 12, 24))
                renderer.render(
                    canvas = canvas,
                    elements = elements,
                    width = WIDTH,
                    height = HEIGHT,
                    timeSeconds = frame.toFloat() / FPS,
                    frame = frame.toFloat(),
                )
                canvasFrames++
            }
            val renderElapsed = (System.nanoTime() - renderStart).coerceAtLeast(1L)
            val canvasFps = canvasFrames * 1_000_000_000.0 / renderElapsed

            val yuvStart = System.nanoTime()
            for (index in 0 until canvasFrames.coerceAtLeast(1)) {
                currentCoroutineContext().ensureActive()
                if (shouldStopForThermal(power)) { thermalStop = true; break }
                bitmap.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                Yuv420Converter.convertInto(
                    pixels, WIDTH, HEIGHT, Yuv420Converter.Layout.SEMI_PLANAR,
                    yuv, Yuv420Converter.Standard.BT709,
                )
                yuvFrames++
            }
            val yuvElapsed = (System.nanoTime() - yuvStart).coerceAtLeast(1L)
            val yuvFps = yuvFrames * 1_000_000_000.0 / yuvElapsed

            if (!thermalStop && canvasFrames > 0) {
                val codecResult = encodeSample(context.applicationContext.cacheDir, power, yuv)
                codecResult?.let { result ->
                    encodedFrames = result.frames
                    encoderName = result.codecName
                    encoderFps = result.frames * 1_000_000_000.0 / result.elapsedNs.coerceAtLeast(1L)
                    try {
                        decoderFps = decodeSample(result.file, power)
                    } finally {
                        result.file.delete()
                    }
                }
                if (shouldStopForThermal(power)) thermalStop = true
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000L
            val result = WorkloadBenchmarkResult(
                canvasFramesPerSecond = canvasFps,
                yuvFramesPerSecond = yuvFps,
                encoderFramesPerSecond = encoderFps,
                decoderFramesPerSecond = decoderFps,
                encoderName = encoderName,
                encodedFrames = encodedFrames,
                elapsedMs = elapsed,
                thermalStop = thermalStop,
            )
            DeviceCapabilityProfiler.saveBenchmark(context, result)
            result
        } finally {
            bitmap.recycle()
        }
    }

    private data class CodecEncodeSample(
        val codecName: String,
        val frames: Int,
        val elapsedNs: Long,
        val file: File,
    )

    private suspend fun encodeSample(cacheDir: File, power: PowerManager, yuv: ByteArray): CodecEncodeSample? {
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { type -> type.equals(mime, true) } }
            .sortedBy { if (Build.VERSION.SDK_INT >= 29 && it.isHardwareAccelerated) 0 else 1 }
        for (codecInfo in candidates) {
            val caps = runCatching { codecInfo.getCapabilitiesForType(mime) }.getOrNull() ?: continue
            val color = when {
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in caps.colorFormats ->
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar in caps.colorFormats ->
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                else -> continue
            }
            val videoCaps = caps.videoCapabilities ?: continue
            if (!videoCaps.areSizeAndRateSupported(WIDTH, HEIGHT, FPS.toDouble())) continue
            val layout = if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
                Yuv420Converter.Layout.SEMI_PLANAR else Yuv420Converter.Layout.PLANAR
            val sample = if (layout == Yuv420Converter.Layout.SEMI_PLANAR) yuv else ByteArray(yuv.size)
            if (sample !== yuv) {
                val pixels = IntArray(WIDTH * HEIGHT) { 0xff26384a.toInt() }
                Yuv420Converter.convertInto(pixels, WIDTH, HEIGHT, layout, sample, Yuv420Converter.Standard.BT709)
            }
            val outputFile = runCatching { File.createTempFile("studio-device-benchmark-", ".mp4", cacheDir) }.getOrNull()
                ?: return null
            var codec: MediaCodec? = null
            var muxer: MediaMuxer? = null
            var codecStarted = false
            var muxerStarted = false
            var keepFile = false
            try {
                val active = MediaCodec.createByCodecName(codecInfo.name)
                codec = active
                val format = MediaFormat.createVideoFormat(mime, WIDTH, HEIGHT).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, color)
                    setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
                active.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                active.start()
                codecStarted = true
                val activeMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                muxer = activeMuxer
                var muxerTrack = -1
                val infoBuffer = MediaCodec.BufferInfo()
                var outputFrames = 0
                var eos = false
                fun drain() {
                    while (true) {
                        val outputIndex = active.dequeueOutputBuffer(infoBuffer, 0)
                        when {
                            outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                            outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                check(!muxerStarted) { "Benchmark encoder changed format more than once" }
                                muxerTrack = activeMuxer.addTrack(active.outputFormat)
                                activeMuxer.start()
                                muxerStarted = true
                            }
                            outputIndex >= 0 -> {
                                val encoded = active.getOutputBuffer(outputIndex)
                                if (encoded != null && infoBuffer.size > 0 &&
                                    infoBuffer.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                                ) {
                                    check(muxerStarted && muxerTrack >= 0)
                                    val sampleBuffer = encoded.duplicate().apply {
                                        position(infoBuffer.offset)
                                        limit(infoBuffer.offset + infoBuffer.size)
                                    }
                                    activeMuxer.writeSampleData(muxerTrack, sampleBuffer, infoBuffer)
                                    outputFrames++
                                }
                                eos = infoBuffer.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                                active.releaseOutputBuffer(outputIndex, false)
                                if (eos) return
                            }
                        }
                    }
                }

                val startedAt = System.nanoTime()
                var inputFrames = 0
                while (inputFrames < MAX_ENCODE_FRAMES && !eos) {
                    currentCoroutineContext().ensureActive()
                    if (shouldStopForThermal(power)) break
                    val inputIndex = active.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val input = active.getInputBuffer(inputIndex) ?: error("Encoder input buffer unavailable")
                        input.clear()
                        check(input.remaining() >= sample.size) { "Encoder input buffer too small" }
                        input.put(sample)
                        active.queueInputBuffer(inputIndex, 0, sample.size, inputFrames.toLong() * 1_000_000L / FPS, 0)
                        inputFrames++
                    }
                    drain()
                }
                if (inputFrames > 0 && !eos) {
                    val deadline = System.nanoTime() + 5_000_000_000L
                    var eosInput = -1
                    while (eosInput < 0 && System.nanoTime() < deadline) {
                        currentCoroutineContext().ensureActive()
                        eosInput = active.dequeueInputBuffer(10_000)
                        if (eosInput < 0) drain()
                    }
                    if (eosInput >= 0) {
                        active.queueInputBuffer(
                            eosInput, 0, 0, inputFrames.toLong() * 1_000_000L / FPS,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                        )
                        val outputDeadline = System.nanoTime() + 5_000_000_000L
                        while (!eos && System.nanoTime() < outputDeadline) {
                            currentCoroutineContext().ensureActive()
                            drain()
                        }
                    }
                }
                val elapsed = (System.nanoTime() - startedAt).coerceAtLeast(1L)
                if (muxerStarted && outputFrames > 0 && eos) {
                    keepFile = true
                    return CodecEncodeSample(codecInfo.name, outputFrames, elapsed, outputFile)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Retry another advertised encoder if this codec cannot be configured or muxed.
            } finally {
                if (codecStarted) runCatching { codec?.stop() }
                runCatching { codec?.release() }
                if (muxerStarted) runCatching { muxer?.stop() }
                runCatching { muxer?.release() }
                if (!keepFile) outputFile.delete()
            }
        }
        return null
    }

    private fun decodeSample(file: File, power: PowerManager): Double? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: return null
            if (durationMs <= 0L) return null
            val targetFrames = 24
            var decoded = 0
            val startedAt = System.nanoTime()
            for (index in 0 until targetFrames) {
                if (shouldStopForThermal(power)) break
                val timeUs = (durationMs * 1_000L * index / targetFrames).coerceAtLeast(0L)
                val frame = retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST,
                    WIDTH / 2,
                    HEIGHT / 2,
                ) ?: continue
                try {
                    decoded++
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }
            val elapsed = (System.nanoTime() - startedAt).coerceAtLeast(1L)
            if (decoded == 0) null else decoded * 1_000_000_000.0 / elapsed
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun shouldStopForThermal(power: PowerManager): Boolean =
        Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
}
