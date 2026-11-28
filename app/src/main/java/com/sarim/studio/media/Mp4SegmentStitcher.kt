package com.sarim.studio.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

data class Mp4SegmentInput(val uri: Uri, val frameCount: Int, val framesPerSecond: Int) {
    init {
        require(frameCount > 0)
        require(framesPerSecond in 1..60)
    }
}

data class Mp4StitchResult(val uri: Uri, val totalFrames: Int, val framesPerSecond: Int)

/** Stream-copies compatible MP4 segment tracks while shifting each segment onto one master PTS timeline. */
object Mp4SegmentStitcher {
    private const val MAX_SAMPLE_BYTES = 64 * 1024 * 1024

    suspend fun stitch(
        context: Context,
        segments: List<Mp4SegmentInput>,
        outputUri: Uri,
        onProgress: (completedSegments: Int, totalSegments: Int) -> Unit = { _, _ -> },
    ): Mp4StitchResult = withContext(Dispatchers.IO) {
        require(segments.isNotEmpty())
        val fps = segments.first().framesPerSecond
        require(segments.all { it.framesPerSecond == fps }) { "All segments must use the same frame rate" }
        val totalFramesLong = segments.sumOf { it.frameCount.toLong() }
        require(totalFramesLong in 1..Int.MAX_VALUE.toLong())

        val descriptor = context.contentResolver.openFileDescriptor(outputUri, "w")
            ?: error("Could not open the final MP4 document")
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            val activeMuxer = MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = activeMuxer
            var referenceFormats: List<MediaFormat>? = null
            var muxerTracks: List<Int> = emptyList()
            var accumulatedFrames = 0L

            segments.forEachIndexed { segmentIndex, segment ->
                currentCoroutineContext().ensureActive()
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, segment.uri, null)
                    require(extractor.trackCount > 0) { "Segment ${segmentIndex + 1} has no media tracks" }
                    val formats = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                    val expected = referenceFormats
                    if (expected == null) {
                        referenceFormats = formats
                        muxerTracks = formats.map(activeMuxer::addTrack)
                        activeMuxer.start()
                        muxerStarted = true
                    } else {
                        require(formats.size == expected.size) { "Segment ${segmentIndex + 1} has a different track count" }
                        formats.indices.forEach { track ->
                            require(signature(formats[track]) == signature(expected[track])) {
                                "Segment ${segmentIndex + 1} track $track is not stream-copy compatible"
                            }
                        }
                    }

                    formats.indices.forEach(extractor::selectTrack)
                    val videoTrackIndex = formats.indexOfFirst {
                        runCatching { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }.getOrDefault(false)
                    }
                    require(videoTrackIndex >= 0) { "Segment ${segmentIndex + 1} has no video track" }
                    var videoSamples = 0
                    var buffer = ByteBuffer.allocate(2 * 1024 * 1024)
                    val info = MediaCodec.BufferInfo()
                    val offsetUs = accumulatedFrames * 1_000_000L / fps
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val sourceTrack = extractor.sampleTrackIndex
                        if (sourceTrack < 0) break
                        val sampleSize = extractor.sampleSize
                        require(sampleSize in 1..MAX_SAMPLE_BYTES.toLong()) { "Encoded sample exceeds the 64 MB safety limit" }
                        if (sampleSize > buffer.capacity()) {
                            var capacity = buffer.capacity()
                            while (capacity < sampleSize && capacity < MAX_SAMPLE_BYTES) capacity = (capacity * 2).coerceAtMost(MAX_SAMPLE_BYTES)
                            require(capacity >= sampleSize) { "Encoded sample is too large" }
                            buffer = ByteBuffer.allocate(capacity)
                        }
                        buffer.clear()
                        val read = extractor.readSampleData(buffer, 0)
                        require(read == sampleSize.toInt()) { "Could not read a complete encoded sample" }
                        info.set(0, read, extractor.sampleTime + offsetUs, extractor.sampleFlags)
                        activeMuxer.writeSampleData(muxerTracks[sourceTrack], buffer, info)
                        if (sourceTrack == videoTrackIndex) videoSamples++
                        extractor.advance()
                    }
                    require(videoSamples == segment.frameCount) {
                        "Segment ${segmentIndex + 1} contains $videoSamples video samples; expected ${segment.frameCount}"
                    }
                    accumulatedFrames += segment.frameCount
                    withContext(Dispatchers.Main) { onProgress(segmentIndex + 1, segments.size) }
                } finally {
                    runCatching { extractor.release() }
                }
            }
            check(muxerStarted) { "No compatible MP4 tracks were written" }
            Mp4StitchResult(outputUri, totalFramesLong.toInt(), fps)
        } finally {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { descriptor.close() }
        }
    }

    private fun signature(format: MediaFormat): List<String> {
        val keys = listOf(
            MediaFormat.KEY_MIME,
            MediaFormat.KEY_WIDTH,
            MediaFormat.KEY_HEIGHT,
            MediaFormat.KEY_SAMPLE_RATE,
            MediaFormat.KEY_CHANNEL_COUNT,
            MediaFormat.KEY_PROFILE,
            MediaFormat.KEY_LEVEL,
            MediaFormat.KEY_COLOR_FORMAT,
        )
        val values = keys.map { key ->
            if (!format.containsKey(key)) "-"
            else if (key == MediaFormat.KEY_MIME) format.getString(key) ?: "?"
            else runCatching { format.getInteger(key).toString() }.getOrElse { "?" }
        }.toMutableList()
        listOf("csd-0", "csd-1", "csd-2").forEach { key ->
            val data = if (format.containsKey(key)) runCatching {
                val source = format.getByteBuffer(key)?.duplicate()
                if (source == null) "" else {
                    val bytes = ByteArray(source.remaining())
                    source.get(bytes)
                    bytes.joinToString("") { byte -> "%02x".format(byte) }
                }
            }.getOrElse { "?" } else "-"
            values += data
        }
        return values
    }
}
