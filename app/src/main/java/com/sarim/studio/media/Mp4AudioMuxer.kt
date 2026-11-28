package com.sarim.studio.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.io.File

/** Muxes a video-only MP4 and an AAC-only M4A into one MP4 without decoding/re-encoding either stream. */
object Mp4AudioMuxer {
    suspend fun mux(
        context: Context,
        videoOnlyFile: File,
        audioOnlyFile: File,
        outputUri: android.net.Uri,
    ): android.net.Uri = withContext(Dispatchers.IO) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        val descriptor = context.contentResolver.openFileDescriptor(outputUri, "w")
            ?: error("Could not open final MP4 output")
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            videoExtractor.setDataSource(videoOnlyFile.absolutePath)
            audioExtractor.setDataSource(audioOnlyFile.absolutePath)
            val videoTrack = (0 until videoExtractor.trackCount).firstOrNull { index ->
                videoExtractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: error("Video-only render has no video track")
            val audioTrack = (0 until audioExtractor.trackCount).firstOrNull { index ->
                audioExtractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("AAC render has no audio track")
            val activeMuxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            val outputVideoTrack = activeMuxer.addTrack(videoExtractor.getTrackFormat(videoTrack))
            val outputAudioTrack = activeMuxer.addTrack(audioExtractor.getTrackFormat(audioTrack))
            activeMuxer.start()
            muxerStarted = true
            videoExtractor.selectTrack(videoTrack)
            audioExtractor.selectTrack(audioTrack)
            copyTrack(videoExtractor, activeMuxer, outputVideoTrack)
            copyTrack(audioExtractor, activeMuxer, outputAudioTrack)
            outputUri
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            runCatching { descriptor.close() }
        }
    }

    private suspend fun copyTrack(extractor: MediaExtractor, muxer: MediaMuxer, outputTrack: Int) {
        var buffer = ByteBuffer.allocate(2 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        var previousPts = -1L
        while (true) {
            currentCoroutineContext().ensureActive()
            if (extractor.sampleTrackIndex < 0) break
            val size = extractor.sampleSize
            require(size in 1..(64L * 1024L * 1024L)) { "Encoded sample exceeds 64 MB safety limit" }
            if (size > buffer.capacity()) {
                var capacity = buffer.capacity()
                while (capacity < size) capacity = (capacity * 2).coerceAtMost(64 * 1024 * 1024)
                require(capacity >= size)
                buffer = ByteBuffer.allocate(capacity)
            }
            buffer.clear()
            val read = extractor.readSampleData(buffer, 0)
            require(read == size.toInt())
            val pts = extractor.sampleTime
            require(pts >= previousPts) { "Source track timestamps are not monotonic" }
            previousPts = pts
            info.set(0, read, pts, extractor.sampleFlags)
            muxer.writeSampleData(outputTrack, buffer, info)
            extractor.advance()
        }
    }
}
