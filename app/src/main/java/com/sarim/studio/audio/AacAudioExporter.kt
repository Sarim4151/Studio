package com.sarim.studio.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.app.ActivityManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AacAudioExportResult(
    val file: File,
    val sampleRate: Int,
    val channels: Int,
    val sampleFrames: Long,
)

/** Encodes a file-backed master-timeline mix to AAC-LC without holding the full soundtrack in memory. */
object AacAudioExporter {
    private const val MIME = MediaFormat.MIMETYPE_AUDIO_AAC
    private const val CHANNELS = 2
    private const val INPUT_CHUNK_FRAMES = 1_024

    suspend fun export(
        context: Context,
        clips: List<FileBackedAudioClip>,
        sampleRate: Int,
        framesPerSecond: Int,
        totalFrames: Int,
        outputFile: File,
        onProgress: (completedFrames: Int, totalFrames: Int) -> Unit = { _, _ -> },
    ): AacAudioExportResult = withContext(Dispatchers.IO) {
        require(sampleRate in 8_000..192_000)
        require(framesPerSecond in 1..240)
        require(totalFrames > 0)
        require(clips.all { it.source.sampleRate == sampleRate })
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) require(outputFile.delete()) { "Could not replace existing AAC output" }
        val encoderInfo = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MIME, ignoreCase = true) }
        } ?: error("No AAC audio encoder is available on this device")
        val format = MediaFormat.createAudioFormat(MIME, sampleRate, CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000.coerceAtMost(sampleRate * CHANNELS * 16))
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, INPUT_CHUNK_FRAMES * CHANNELS * 2)
        }

        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var muxerTrack = -1
        var totalSamples = 0L
        try {
            val activeEncoder = MediaCodec.createByCodecName(encoderInfo.name)
            encoder = activeEncoder
            activeEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            activeEncoder.start()
            val activeMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            val info = MediaCodec.BufferInfo()
            var lastOutputProgressNs = System.nanoTime()

            fun drain(endOfStream: Boolean): Boolean {
                while (true) {
                    val outputIndex = activeEncoder.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) return false
                            if (System.nanoTime() - lastOutputProgressNs > 30_000_000_000L) {
                                error("AAC encoder stalled while finalizing")
                            }
                            return false
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxerStarted) { "AAC encoder changed output format more than once" }
                            muxerTrack = activeMuxer.addTrack(activeEncoder.outputFormat)
                            activeMuxer.start()
                            muxerStarted = true
                            lastOutputProgressNs = System.nanoTime()
                        }
                        outputIndex >= 0 -> {
                            val encoded = activeEncoder.getOutputBuffer(outputIndex)
                            if (encoded != null && info.size > 0 &&
                                info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                            ) {
                                check(muxerStarted) { "AAC sample arrived before output format" }
                                val sample = encoded.duplicate()
                                sample.position(info.offset)
                                sample.limit(info.offset + info.size)
                                activeMuxer.writeSampleData(muxerTrack, sample, info)
                                lastOutputProgressNs = System.nanoTime()
                            }
                            val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            activeEncoder.releaseOutputBuffer(outputIndex, false)
                            if (eos) return true
                        }
                    }
                }
            }

            var timelineFrame = 0
            var sampleCursor = 0L
            while (timelineFrame < totalFrames) {
                currentCoroutineContext().ensureActive()
                if (timelineFrame % framesPerSecond == 0) awaitAudioHeadroom(context)
                val frameCount = minOf(framesPerSecond, totalFrames - timelineFrame)
                val mixed = AudioTimelineMixer.mixChunk(
                    clips, sampleRate, framesPerSecond, timelineFrame, frameCount,
                ).interleavedStereo
                val mixedFrames = mixed.size / CHANNELS
                var localFrame = 0
                while (localFrame < mixedFrames) {
                    currentCoroutineContext().ensureActive()
                    var inputIndex = activeEncoder.dequeueInputBuffer(10_000)
                    while (inputIndex < 0) {
                        drain(false)
                        currentCoroutineContext().ensureActive()
                        inputIndex = activeEncoder.dequeueInputBuffer(10_000)
                    }
                    val input = activeEncoder.getInputBuffer(inputIndex)
                        ?: error("AAC encoder returned no input buffer")
                    input.clear()
                    val maxFrames = (input.remaining() / (CHANNELS * 2)).coerceAtMost(INPUT_CHUNK_FRAMES)
                    require(maxFrames > 0) { "AAC input buffer cannot hold one stereo PCM frame" }
                    val chunkFrames = minOf(maxFrames, mixedFrames - localFrame)
                    val pcm = ByteBuffer.allocate(chunkFrames * CHANNELS * 2).order(ByteOrder.LITTLE_ENDIAN)
                    for (frame in 0 until chunkFrames) {
                        for (channel in 0 until CHANNELS) {
                            val sample = mixed[(localFrame + frame) * CHANNELS + channel].coerceIn(-1f, 1f)
                            pcm.putShort((sample * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                        }
                    }
                    pcm.flip()
                    input.put(pcm)
                    val presentationTimeUs = sampleCursor * 1_000_000L / sampleRate
                    activeEncoder.queueInputBuffer(inputIndex, 0, pcm.limit(), presentationTimeUs, 0)
                    sampleCursor += chunkFrames
                    totalSamples += chunkFrames
                    localFrame += chunkFrames
                    drain(false)
                }
                timelineFrame += frameCount
                withContext(Dispatchers.Main) { onProgress(timelineFrame, totalFrames) }
            }

            var eosInput = activeEncoder.dequeueInputBuffer(10_000)
            while (eosInput < 0) {
                drain(false)
                currentCoroutineContext().ensureActive()
                eosInput = activeEncoder.dequeueInputBuffer(10_000)
            }
            activeEncoder.queueInputBuffer(
                eosInput, 0, 0, sampleCursor * 1_000_000L / sampleRate,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
            )
            var outputEnded = false
            while (!outputEnded) {
                currentCoroutineContext().ensureActive()
                outputEnded = drain(true)
            }
            check(muxerStarted) { "AAC encoder did not produce an output track" }
            AacAudioExportResult(outputFile, sampleRate, CHANNELS, totalSamples)
        } catch (error: Throwable) {
            runCatching { outputFile.delete() }
            throw error
        } finally {
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }

    private suspend fun awaitAudioHeadroom(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        check(!memory.lowMemory && memory.availMem >= 512L * 1024L * 1024L) {
            "Audio rendering stopped because Android reports critically low available memory. Retry after closing background apps."
        }
        if (Build.VERSION.SDK_INT < 29) return
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) return
        var waitedMs = 0
        while (power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE && waitedMs < 60_000) {
            currentCoroutineContext().ensureActive()
            delay(5_000)
            waitedMs += 5_000
        }
        check(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) {
            "Audio rendering stopped because the device remained at severe thermal status. Retry after cooling."
        }
    }
    }
}
