package com.sarim.studio.audio

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/** Decodes one source into a disk-backed 48 kHz-style PCM16 cache without retaining the track in RAM. */
object AudioPcmFileStore {
    suspend fun decodeToPcm16File(
        context: Context,
        uri: Uri,
        outputFile: File,
        targetSampleRate: Int = 48_000,
        maxDurationSeconds: Int = 2 * 60 * 60,
    ): Pcm16AudioFile = withContext(Dispatchers.IO) {
        require(targetSampleRate in 8_000..192_000)
        require(maxDurationSeconds in 1..(2 * 60 * 60))
        outputFile.parentFile?.mkdirs()
        val partial = File(outputFile.parentFile, outputFile.name + ".partial")
        var frameCount = 0L
        try {
            RandomAccessFile(partial, "rw").use { output ->
                output.setLength(0L)
                AudioPcmDecoder.decode(context, uri) { chunk ->
                    val stereo = PcmFormatConverter.toStereo(chunk.samples, chunk.channelCount)
                    val normalized = if (chunk.sampleRate == targetSampleRate) stereo
                        else PcmFormatConverter.resampleLinear(stereo, 2, chunk.sampleRate, targetSampleRate)
                    val chunkFrames = normalized.size / 2
                    val targetStartFrame = (chunk.presentationTimeUs.coerceAtLeast(0L) *
                        targetSampleRate / 1_000_000L)
                    val targetEndFrame = targetStartFrame + chunkFrames
                    require(targetEndFrame <= targetSampleRate.toLong() * maxDurationSeconds) {
                        "Decoded audio exceeds the configured cache duration limit"
                    }
                    val encoded = ByteArrayOutputStream(normalized.size * 2)
                    Pcm16FileIO.writeFloatChunk(encoded, normalized)
                    output.seek(targetStartFrame * 4L)
                    output.write(encoded.toByteArray())
                    frameCount = maxOf(frameCount, targetEndFrame)
                }
                output.setLength(frameCount * 4L)
            }
            require(frameCount > 0L) { "Audio source produced no decodable PCM samples" }
            if (outputFile.exists()) require(outputFile.delete()) { "Could not replace previous PCM cache file" }
            require(partial.renameTo(outputFile)) { "Could not finalize decoded PCM cache file" }
            Pcm16AudioFile(outputFile, targetSampleRate, frameCount)
        } catch (error: Throwable) {
            runCatching { partial.delete() }
            throw error
        }
    }
}
