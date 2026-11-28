package com.sarim.studio.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AudioSourceMetadata(val durationMs: Long?)

/** Reads basic audio duration off the main thread; unsupported document providers remain importable. */
suspend fun readAudioSourceMetadata(context: Context, uri: Uri): AudioSourceMetadata =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.takeIf { it > 0L }
            AudioSourceMetadata(duration)
        } catch (_: Exception) {
            AudioSourceMetadata(null)
        } finally {
            runCatching { retriever.release() }
        }
    }
