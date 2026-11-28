package com.sarim.studio.audio

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Pcm16AudioFile(
    val file: File,
    val sampleRate: Int,
    val frameCount: Long,
) {
    init {
        require(sampleRate in 8_000..192_000)
        require(frameCount >= 0)
    }
}

/** File-backed interleaved stereo PCM16 storage for long sources without whole-track RAM buffers. */
object Pcm16FileIO {
    fun writeFloatChunk(output: OutputStream, interleavedStereo: FloatArray) {
        require(interleavedStereo.size % 2 == 0 && interleavedStereo.size <= Int.MAX_VALUE / 2)
        val bytes = ByteBuffer.allocate(interleavedStereo.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        interleavedStereo.forEach { sample ->
            require(sample.isFinite())
            val value = (sample.coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767)
            bytes.putShort(value.toShort())
        }
        output.write(bytes.array())
    }

    /** Returns the available portion of a source window; offsets are stereo sample frames, not samples. */
    fun readWindow(file: File, startFrame: Long, frameCount: Int): FloatArray {
        require(startFrame >= 0L && startFrame <= Long.MAX_VALUE / 4L)
        require(frameCount in 0..(Int.MAX_VALUE / 4))
        if (frameCount == 0 || !file.isFile) return FloatArray(0)
        val byteOffset = startFrame * 4L
        if (byteOffset >= file.length()) return FloatArray(0)
        val availableFrames = minOf(frameCount.toLong(), (file.length() - byteOffset) / 4L).toInt()
        if (availableFrames <= 0) return FloatArray(0)
        val bytes = ByteArray(availableFrames * 4)
        RandomAccessFile(file, "r").use { input ->
            input.seek(byteOffset)
            input.readFully(bytes)
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(availableFrames * 2) { buffer.short / 32768f }
    }
}
