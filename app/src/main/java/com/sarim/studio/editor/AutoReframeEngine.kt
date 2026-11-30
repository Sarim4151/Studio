package com.sarim.studio.editor

import com.sarim.studio.model.AspectRatioPreset
import com.sarim.studio.model.ClipCrop
import com.sarim.studio.model.GraphicElementKind
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.TextAlignment
import com.sarim.studio.model.TextAnimationPreset
import com.sarim.studio.model.TimelineTrackKind

/**
 * Upgrade #2 — One-Tap 16:9 -> 9:16 Auto-Reframe Engine.
 * Converts any StudioProject to a target aspect ratio (e.g. YouTube 16:9 -> Shorts 9:16)
 * while keeping active 2D character rigs, subjects, and karaoke captions centered in the
 * mobile safe zone—without destroying or flattening the editable project.
 */
object AutoReframeEngine {

    fun reframeProject(
        project: StudioProject,
        targetAspect: AspectRatioPreset = AspectRatioPreset.PORTRAIT_9_16,
    ): StudioProject {
        val resized = TimelineEditor.setProjectAspectRatio(project, targetAspect)
        val isPortrait = targetAspect.height > targetAspect.width

        val reframedScenes = resized.scenes.map { scene ->
            // 1. Center character rigs into safe vertical/horizontal framing
            val nextRigs = scene.characterRigs.mapIndexed { idx, rig ->
                if (isPortrait) {
                    val x = when (scene.characterRigs.size) {
                        1 -> 0.50f
                        else -> if (idx % 2 == 0) 0.34f else 0.66f
                    }
                    rig.copy(rootX = x, rootY = 0.60f, scale = rig.scale.coerceIn(0.65f, 0.92f))
                } else {
                    rig.copy(rootX = rig.rootX.coerceIn(0.18f, 0.82f), rootY = rig.rootY.coerceIn(0.45f, 0.72f))
                }
            }

            // 2. Reframe captions & titles inside 9:16 mobile safe zone + enable Karaoke highlight on captions
            val nextGraphics = scene.graphics.map { el ->
                if (el.kind != GraphicElementKind.TEXT) {
                    el
                } else if (isPortrait) {
                    val isCap = el.textStyle.isCaption
                    val isLt = el.textStyle.isLowerThird
                    el.copy(
                        x = 0.5f,
                        y = when {
                            isCap -> 0.76f
                            isLt -> 0.68f
                            else -> el.y.coerceIn(0.18f, 0.45f)
                        },
                        textSize = el.textSize.coerceIn(0.032f, 0.058f),
                        textStyle = el.textStyle.copy(
                            alignment = TextAlignment.CENTER,
                            animation = if (isCap) TextAnimationPreset.KARAOKE else el.textStyle.animation,
                        ),
                    )
                } else {
                    el
                }
            }

            // 3. Center-crop landscape video clips cleanly when reframing to 9:16
            val nextTracks = scene.tracks.map { tr ->
                if (tr.kind != TimelineTrackKind.VIDEO) tr else tr.copy(
                    clips = tr.clips.map { cl ->
                        val srcW = cl.sourceWidth ?: 0
                        val srcH = cl.sourceHeight ?: 0
                        if (isPortrait && srcW > srcH && srcW > 0) {
                            // Keep centered vertical slice of landscape footage
                            cl.copy(crop = ClipCrop(left = 0.22f, top = 0f, right = 0.78f, bottom = 1f))
                        } else if (!isPortrait && cl.crop.left == 0.22f && cl.crop.right == 0.78f) {
                            cl.copy(crop = ClipCrop())
                        } else {
                            cl
                        }
                    },
                )
            }

            scene.copy(
                characterRigs = nextRigs,
                graphics = nextGraphics,
                tracks = nextTracks,
            )
        }

        return resized.copy(scenes = reframedScenes)
    }
}
