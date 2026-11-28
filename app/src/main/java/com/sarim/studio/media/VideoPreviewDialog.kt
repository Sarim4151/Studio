package com.sarim.studio.media

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** Lightweight hardware-decoded video preview. Export remains a separate pipeline. */
@Composable
fun VideoPreviewDialog(
    uri: String,
    initialPositionMs: Long = 0L,
    playbackRate: Float = 1f,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(uri, initialPositionMs, playbackRate) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            seekTo(initialPositionMs.coerceAtLeast(0L))
            setPlaybackParameters(PlaybackParameters(playbackRate.takeIf { it.isFinite() && it > 0f }?.coerceIn(0.1f, 8f) ?: 1f))
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Video preview") },
        text = {
            AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        this.player = player
                        useController = true
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxWidth().height(220.dp),
            )
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Close") }
        },
    )
}
