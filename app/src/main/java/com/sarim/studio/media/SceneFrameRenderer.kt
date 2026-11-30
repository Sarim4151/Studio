package com.sarim.studio.media

import android.graphics.Canvas
import com.sarim.studio.model.StudioScene
import com.sarim.studio.render.CameraPose
import com.sarim.studio.render.ProceduralGraphicRenderer

/**
 * Single scene-frame composition path shared by interactive preview and encoded export.
 *
 * The caller supplies a scene-local frame (not a master-timeline frame). Keeping time,
 * camera/effects, footage underlay and scene layers assembled here prevents preview/export
 * from silently acquiring different render behavior as the compositor evolves.
 */
object SceneFrameRenderer {
    fun render(
        canvas: Canvas,
        scene: StudioScene,
        frame: Float,
        framesPerSecond: Int,
        width: Int,
        height: Int,
        renderer: ProceduralGraphicRenderer,
        videoCompositor: VideoFrameCompositor,
        cameraOverride: CameraPose? = null,
        ikTargetOverride: Pair<Float, Float>? = null,
        meshEditMeshId: String? = null,
        meshEditSelectedVertex: Int? = null,
        meshVertexOverride: Pair<Int, Pair<Float, Float>>? = null,
        isPreview: Boolean = false,
        skipVideoUnderlay: Boolean = false,
    ) {
        require(framesPerSecond > 0) { "Frame rate must be positive" }
        require(frame.isFinite() && frame >= 0f) { "Scene frame must be finite and non-negative" }
        if (width <= 0 || height <= 0) return

        renderer.render(
            canvas = canvas,
            elements = scene.graphics,
            images = scene.images,
            underlayAfterBackground = {
                if (!skipVideoUnderlay) {
                    videoCompositor.drawBackground(
                        canvas = canvas,
                        scene = scene,
                        timelineFrame = frame.toInt(),
                        framesPerSecond = framesPerSecond,
                        width = width,
                        height = height,
                        isPreview = isPreview,
                    )
                }
            },
            width = width,
            height = height,
            timeSeconds = frame / framesPerSecond,
            particleEmitters = scene.particleEmitters,
            characterRigs = scene.characterRigs,
            drawingTracks = scene.drawingTracks,
            camera = scene.camera,
            cameraOverride = cameraOverride,
            effects = scene.effects,
            frame = frame,
            ikTargetOverride = ikTargetOverride,
            meshEditMeshId = meshEditMeshId,
            meshEditSelectedVertex = meshEditSelectedVertex,
            meshVertexOverride = meshVertexOverride,
        )
    }
}
