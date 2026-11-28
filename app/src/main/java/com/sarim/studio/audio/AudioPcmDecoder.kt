package com.sarim.studio.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class DecodedPcmChunk(
    val samples: FloatArray,
    val sampleRate: Int,
    val channelCount: Int,
    val presentationTimeUs: Long,
)

/**
 * Bounded streaming audio decoder for document-provider URIs.
 * The callback receives one codec output buffer at a time; no whole-track PCM allocation occurs.
 */
object AudioPcmDecoder {
    suspend fun decode(
        context: Context,
        uri: Uri,
        onChunk: suspend (DecodedPcmChunk) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var outputEos = false
        var inputEos = false
        var sampleRate = 0
        var channels = 0
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
        var lastProgressNs = System.nanoTime()
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("No decodable audio track was found")
            val format = extractor.getTrackFormat(trackIndex)
            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            require(sampleRate in 8_000..192_000 && channels in 1..8) { "Unsupported source audio format" }
            val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
            extractor.selectTrack(trackIndex)
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            while (!outputEos) {
                currentCoroutineContext().ensureActive()
                var progressed = false

                if (!inputEos) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val inputBuffer = decoder.getInputBuffer(inputIndex)
                            ?: error("Decoder returned no input buffer")
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputEos = true
                        } else {
                            codec.queueInputBuffer(
                                inputIndex, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0,
                            )
                            extractor.advance()
                        }
                        progressed = true
                    }
                }

                val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outputIndex >= 0 -> {
                        val buffer = decoder.getOutputBuffer(outputIndex)
                        if (buffer != null && info.size > 0 &&
                            info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                        ) {
                            val outputFormat = decoder.outputFormat
                            sampleRate = outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            pcmEncoding = if (outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            } else AudioFormat.ENCODING_PCM_16BIT
                            require(sampleRate in 8_000..192_000 && channels in 1..8)
                            val pcm = decodeBuffer(buffer, info, pcmEncoding)
                            if (pcm.isNotEmpty()) onChunk(DecodedPcmChunk(pcm, sampleRate, channels, info.presentationTimeUs))
                        }
                        outputEos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        decoder.releaseOutputBuffer(outputIndex, false)
                        progressed = true
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val changed = codec.outputFormat
                        sampleRate = changed.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = changed.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        pcmEncoding = if (changed.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            changed.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else AudioFormat.ENCODING_PCM_16BIT
                        progressed = true
                    }
                }

                if (progressed) {
                    lastProgressNs = System.nanoTime()
                } else if (System.nanoTime() - lastProgressNs > 10_000_000_000L) {
                    error("Audio decoder stalled")
                }
            }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun decodeBuffer(
        source: ByteBuffer,
        info: MediaCodec.BufferInfo,
        encoding: Int,
    ): FloatArray {
        val buffer = source.duplicate().order(ByteOrder.nativeOrder())
        buffer.position(info.offset)
        buffer.limit(info.offset + info.size)
        return when (encoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                require(info.size % 4 == 0) { "Misaligned float PCM buffer" }
                FloatArray(info.size / 4) { buffer.float.coerceIn(-1f, 1f) }
            }
            AudioFormat.ENCODING_PCM_16BIT -> {
                require(info.size % 2 == 0) { "Misaligned 16-bit PCM buffer" }
                FloatArray(info.size / 2) { buffer.short / 32768f }
            }
            else -> error("Unsupported decoder PCM encoding: $encoding")
        }
    }
}
