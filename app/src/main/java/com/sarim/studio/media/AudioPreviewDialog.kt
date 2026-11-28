package com.sarim.studio.media

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

@Composable
fun AudioPreviewDialog(
    uri: String,
    initialPositionMs: Long = 0L,
    playbackRate: Float = 1f,
    volume: Float = 1f,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val player = remember(uri, initialPositionMs, playbackRate, volume) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            this.volume = volume.coerceIn(0f, 1f)
            prepare()
            seekTo(initialPositionMs.coerceAtLeast(0L))
            playbackParameters = androidx.media3.common.PlaybackParameters(
                playbackRate.coerceIn(0.1f, 8f),
            )
            playWhenReady = true
        }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio preview") },
        text = {
            Column {
                Text("Auditioning the selected source clip. Timeline synchronization and multi-track monitoring are handled in a later audio-preview integration.")
                AndroidView(
                    factory = { viewContext -> PlayerView(viewContext).apply { this.player = player } },
                    update = { it.player = player },
                    modifier = Modifier.fillMaxWidth().height(88.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
