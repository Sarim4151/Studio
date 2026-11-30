package com.sarim.studio.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class GpuExportRequest(
    val inputVideoUri: Uri,
    val outputMp4File: File,
    val videoMimeType: String = MimeTypes.VIDEO_H264,
    val audioMimeType: String = MimeTypes.AUDIO_AAC,
    val removeAudio: Boolean = false,
)

/**
 * Hardware-accelerated GPU video export via Jetpack Media3 Transformer (1.11.1).
 * Ideal for fast, cool 1080p MP4 transcoding/trimming on CMF Phone 1 (6GB RAM).
 */
@OptIn(androidx.media3.common.util.UnstableApi::class)
object Media3GpuExporter {

    fun validateRequest(request: GpuExportRequest): Result<Unit> = runCatching {
        require(request.outputMp4File.name.endsWith(".mp4", ignoreCase = true)) {
            "Output file must end with .mp4"
        }
        require(request.videoMimeType.startsWith("video/")) { "Invalid video MIME type" }
    }

    suspend fun exportVideoGpu(
        context: Context,
        request: GpuExportRequest,
    ): Result<File> = runCatching {
        validateRequest(request).getOrThrow()
        request.outputMp4File.parentFile?.mkdirs()
        if (request.outputMp4File.exists()) request.outputMp4File.delete()

        val done = CompletableDeferred<Result<File>>()
        withContext(Dispatchers.Main.immediate) {
            val transformer = Transformer.Builder(context.applicationContext)
                .setVideoMimeType(request.videoMimeType)
                .setAudioMimeType(request.audioMimeType)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        done.complete(Result.success(request.outputMp4File))
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        done.complete(Result.failure(exportException))
                    }
                })
                .build()

            val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(request.inputVideoUri))
                .setRemoveAudio(request.removeAudio)
                .build()
            transformer.start(editedItem, request.outputMp4File.absolutePath)
        }
        done.await().getOrThrow()
    }
}
