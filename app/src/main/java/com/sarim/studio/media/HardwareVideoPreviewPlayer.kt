package com.sarim.studio.media

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlin.math.abs

/**
 * Hardware-accelerated Media3 ExoPlayer surface for smooth 24-60fps video clip preview on Android.
 * Plays the active timeline video clip directly via MediaCodec hardware decoding while transparent
 * Compose/Canvas overlays (titles, captions, vector graphics) composite cleanly on top.
 */
@OptIn(UnstableApi::class)
@Composable
fun HardwareVideoPreviewPlayer(
    sourceUri: String,
    sourcePositionMs: Long,
    playbackRate: Float,
    isPlaying: Boolean,
    muted: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(context) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    DisposableEffect(player) {
        onDispose {
            runCatching { player.release() }
        }
    }

    LaunchedEffect(sourceUri) {
        val item = MediaItem.fromUri(Uri.parse(sourceUri))
        player.setMediaItem(item)
        player.prepare()
        player.seekTo(sourcePositionMs.coerceAtLeast(0L))
    }

    LaunchedEffect(playbackRate) {
        val safeRate = playbackRate.coerceIn(0.25f, 4f)
        player.playbackParameters = PlaybackParameters(safeRate)
    }

    LaunchedEffect(muted) {
        player.volume = if (muted) 0f else 1f
    }

    LaunchedEffect(isPlaying, sourcePositionMs) {
        if (isPlaying) {
            if (!player.isPlaying) {
                if (abs(player.currentPosition - sourcePositionMs) > 350L) {
                    player.seekTo(sourcePositionMs.coerceAtLeast(0L))
                }
                player.play()
            } else if (abs(player.currentPosition - sourcePositionMs) > 900L) {
                player.seekTo(sourcePositionMs.coerceAtLeast(0L))
            }
        } else {
            if (player.isPlaying) player.pause()
            if (abs(player.currentPosition - sourcePositionMs) > 120L) {
                player.seekTo(sourcePositionMs.coerceAtLeast(0L))
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                this.player = player
            }
        },
        update = { view ->
            if (view.player !== player) {
                view.player = player
            }
        },
    )
}
