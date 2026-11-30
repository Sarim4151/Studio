package com.sarim.studio.audio

import android.content.Context
import android.net.Uri
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TimelineTrackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/** Resolves project audio clips onto one master timeline and prepares one PCM cache per source URI. */
object AudioProjectResolver {
    suspend fun prepare(
        context: Context,
        project: StudioProject,
        sampleRate: Int = 48_000,
    ): List<FileBackedAudioClip> = withContext(Dispatchers.IO) {
        require(sampleRate in 8_000..192_000)
        val cacheRoot = File(context.cacheDir, "studio-audio-pcm").apply { mkdirs() }
        val sourceFiles = mutableMapOf<String, Pcm16AudioFile>()
        var cachedBytes = 0L
        val result = mutableListOf<FileBackedAudioClip>()
        var sceneStartFrame = 0

        project.scenes.forEach { scene ->
            val layerVisibility = scene.layers.associate { it.id to it.visible }
            scene.tracks.filter { it.kind == TimelineTrackKind.AUDIO }.forEach { track ->
                track.clips.forEach { clip ->
                    val audible = !track.muted && track.visible && clip.visible && !clip.audioMix.muted &&
                        layerVisibility[clip.layerId] != false
                    val sourceUri = clip.sourceUri?.takeIf { it.isNotBlank() }
                    if (audible && sourceUri != null) {
                        val source = sourceFiles[sourceUri] ?: run {
                            val key = MessageDigest.getInstance("SHA-256")
                                .digest(sourceUri.toByteArray(Charsets.UTF_8))
                                .joinToString("") { "%02x".format(it) }
                            val file = File(cacheRoot, "$key.pcm")
                            AudioPcmFileStore.decodeToPcm16File(
                                context, Uri.parse(sourceUri), file, targetSampleRate = sampleRate,
                            ).also {
                                cachedBytes += file.length()
                                require(cachedBytes <= MAX_TOTAL_CACHE_BYTES) {
                                    "Project audio cache exceeds the 1 GB safety limit"
                                }
                                sourceFiles[sourceUri] = it
                            }
                        }
                        val sourceStartSample = (
                            clip.sourceInFrame.toLong() * sampleRate / project.framesPerSecond.coerceAtLeast(1)
                        ).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        val globalStart = sceneStartFrame.toLong() + clip.startFrame
                        require(globalStart in 0..Int.MAX_VALUE.toLong())
                        result += FileBackedAudioClip(
                            startFrame = globalStart.toInt(),
                            durationFrames = clip.durationFrames,
                            sourceStartSample = sourceStartSample,
                            source = source,
                            settings = clip.audioMix,
                            trackMuted = track.muted || !track.visible || !clip.visible || layerVisibility[clip.layerId] == false,
                            playbackRate = clip.playbackRate,
                            trackVolume = track.volume.coerceIn(0f, 2f),
                            volumeKeyframes = clip.keyframes,
                            keyframeFrameOffset = clip.keyframeFrameOffset,
                        )
                    }
                }
            }
            sceneStartFrame += scene.durationFrames
        }
        result
    }

    private const val MAX_TOTAL_CACHE_BYTES = 1_000_000_000L

    fun clearCache(context: Context) {
        File(context.cacheDir, "studio-audio-pcm").deleteRecursively()
    }
}
