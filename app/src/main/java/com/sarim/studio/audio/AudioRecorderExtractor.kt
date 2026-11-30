package com.sarim.studio.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

/**
 * On-device voiceover recording (MediaRecorder -> AAC M4A) and non-destructive audio extraction
 * from video clips (MediaExtractor + MediaMuxer -> M4A) using Android public APIs only.
 */
class VoiceoverRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    val isRecording: Boolean get() = recorder != null

    fun start(fileName: String = "voiceover_${System.currentTimeMillis()}.m4a"): File {
        stopAndDiscard()
        val dir = File(context.cacheDir, "voiceovers").apply { mkdirs() }
        val file = File(dir, fileName)
        @Suppress("DEPRECATION")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }
        mr.setAudioSource(MediaRecorder.AudioSource.MIC)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        mr.setAudioEncodingBitRate(128_000)
        mr.setAudioSamplingRate(44_100)
        mr.setOutputFile(file.absolutePath)
        mr.prepare()
        mr.start()
        recorder = mr
        outputFile = file
        return file
    }

    fun stopAndSave(): File? {
        val mr = recorder ?: return null
        val file = outputFile
        recorder = null
        outputFile = null
        return try {
            mr.stop()
            file?.takeIf { it.isFile && it.length() > 0L }
        } catch (_: Exception) {
            file?.delete()
            null
        } finally {
            runCatching { mr.release() }
        }
    }

    fun stopAndDiscard() {
        val mr = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (mr != null) {
            runCatching { mr.stop() }
            runCatching { mr.release() }
        }
        file?.delete()
    }
}

object VideoAudioExtractor {
    /** Extracts the primary audio track from a video URI into a standalone M4A file without re-encoding video. */
    suspend fun extractAudioTrackToM4a(
        context: Context,
        videoUri: Uri,
        outputFile: File,
    ): File = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, videoUri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }
            require(audioTrackIndex >= 0 && audioFormat != null) {
                "Selected video does not contain an extractable audio track"
            }
            extractor.selectTrack(audioTrackIndex)
            outputFile.parentFile?.mkdirs()
            val outMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = outMuxer
            val muxTrack = outMuxer.addTrack(audioFormat)
            outMuxer.start()
            val bufferSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(16 * 1024, 512 * 1024)
            } else {
                128 * 1024
            }
            val buffer = ByteBuffer.allocate(bufferSize)
            val info = MediaCodec.BufferInfo()
            while (true) {
                info.offset = 0
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                info.size = sampleSize
                info.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                info.flags = extractor.sampleFlags
                outMuxer.writeSampleData(muxTrack, buffer, info)
                extractor.advance()
            }
            outMuxer.stop()
            require(outputFile.isFile && outputFile.length() > 0L) {
                "Extracted audio track was empty"
            }
            outputFile
        } finally {
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }
}
