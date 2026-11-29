package com.sarim.studio.device

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.PowerManager
import com.sarim.studio.media.Yuv420Converter
import com.sarim.studio.model.GraphicElement
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.render.ProceduralGraphicRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class WorkloadBenchmarkResult(
    val canvasFramesPerSecond: Double,
    val yuvFramesPerSecond: Double,
    val encoderFramesPerSecond: Double?,
    val encoderName: String?,
    val encodedFrames: Int,
    val elapsedMs: Long,
    val thermalStop: Boolean,
    val completedAtEpochMs: Long = System.currentTimeMillis(),
) {
    fun toReportText(): String = buildString {
        appendLine("Studio workload benchmark")
        appendLine("Canvas draw: %.1f FPS".format(canvasFramesPerSecond))
        appendLine("ARGB to YUV420: %.1f FPS".format(yuvFramesPerSecond))
        appendLine("H.264 encoder: ${encoderFramesPerSecond?.let { "%.1f FPS".format(it) } ?: "not available"}")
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
            repeat(canvasFrames.coerceAtLeast(1)) {
                currentCoroutineContext().ensureActive()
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
                val codecResult = encodeSample(power, yuv)
                encoderFps = codecResult?.let { result ->
                    encodedFrames = result.second
                    if (result.second > 0) result.second * 1_000_000_000.0 / result.third.coerceAtLeast(1L) else null
                }
                encoderName = codecResult?.first
                if (shouldStopForThermal(power)) thermalStop = true
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000L
            val result = WorkloadBenchmarkResult(
                canvasFramesPerSecond = canvasFps,
                yuvFramesPerSecond = yuvFps,
                encoderFramesPerSecond = encoderFps,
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

    private suspend fun encodeSample(power: PowerManager, yuv: ByteArray): Triple<String, Int, Long>? {
        val mime = MediaFormat.MIMETYPE_VIDEO_AVC
        val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { it.isEncoder && it.supportedTypes.any { type -> type.equals(mime, true) } }
            .sortedBy { if (Build.VERSION.SDK_INT >= 29 && it.isHardwareAccelerated) 0 else 1 }
        for (info in candidates) {
            val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: continue
            val color = when {
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar in caps.colorFormats ->
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar in caps.colorFormats ->
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                else -> continue
            }
            val videoCaps = caps.videoCapabilities ?: continue
            if (!videoCaps.areSizeAndRateSupported(WIDTH, HEIGHT, FPS.toDouble())) continue
            var codec: MediaCodec? = null
            var started = false
            try {
                val active = MediaCodec.createByCodecName(info.name)
                codec = active
                val format = MediaFormat.createVideoFormat(mime, WIDTH, HEIGHT).apply {
                    setInteger(MediaFormat.KEY_COLOR_FORMAT, color)
                    setInteger(MediaFormat.KEY_BIT_RATE, 1_500_000)
                    setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
                active.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                active.start()
                started = true
                val layout = if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar)
                    Yuv420Converter.Layout.SEMI_PLANAR else Yuv420Converter.Layout.PLANAR
                val sample = if (layout == Yuv420Converter.Layout.SEMI_PLANAR) yuv else ByteArray(yuv.size)
                if (sample !== yuv) {
                    // Generate a planar input only when the encoder requires it.
                    val pixels = IntArray(WIDTH * HEIGHT) { 0xff26384a.toInt() }
                    Yuv420Converter.convertInto(pixels, WIDTH, HEIGHT, layout, sample, Yuv420Converter.Standard.BT709)
                }
                val startedAt = System.nanoTime()
                val infoBuffer = MediaCodec.BufferInfo()
                var outputFrames = 0
                var inputFrames = 0
                var eos = false
                while (inputFrames < MAX_ENCODE_FRAMES && !eos) {
                    currentCoroutineContext().ensureActive()
                    if (shouldStopForThermal(power)) break
                    val inputIndex = active.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val input = active.getInputBuffer(inputIndex) ?: error("Encoder input buffer unavailable")
                        input.clear()
                        if (input.remaining() < sample.size) error("Encoder input buffer too small")
                        input.put(sample)
                        active.queueInputBuffer(inputIndex, 0, sample.size, inputFrames.toLong() * 1_000_000L / FPS, 0)
                        inputFrames++
                    }
                    var outputIndex = active.dequeueOutputBuffer(infoBuffer, 0)
                    while (outputIndex >= 0) {
                        if (infoBuffer.size > 0 && infoBuffer.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) outputFrames++
                        eos = infoBuffer.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        active.releaseOutputBuffer(outputIndex, false)
                        outputIndex = active.dequeueOutputBuffer(infoBuffer, 0)
                    }
                }
                if (inputFrames > 0) {
                    var eosInput = active.dequeueInputBuffer(10_000)
                    if (eosInput >= 0) {
                        active.queueInputBuffer(eosInput, 0, 0, inputFrames.toLong() * 1_000_000L / FPS, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        val deadline = System.nanoTime() + 5_000_000_000L
                        while (!eos && System.nanoTime() < deadline) {
                            val outputIndex = active.dequeueOutputBuffer(infoBuffer, 10_000)
                            if (outputIndex >= 0) {
                                if (infoBuffer.size > 0 && infoBuffer.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) outputFrames++
                                eos = infoBuffer.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                                active.releaseOutputBuffer(outputIndex, false)
                            }
                        }
                    }
                }
                val elapsed = (System.nanoTime() - startedAt).coerceAtLeast(1L)
                if (outputFrames > 0) return Triple(info.name, outputFrames, elapsed)
            } catch (_: Exception) {
                // Try the next advertised encoder; a device may expose unusable codec entries.
            } finally {
                if (started) runCatching { codec?.stop() }
                runCatching { codec?.release() }
            }
        }
        return null
    }

    private fun shouldStopForThermal(power: PowerManager): Boolean =
        Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
}
