package com.sarim.studio.render

import com.sarim.studio.model.CameraKeyframe
import com.sarim.studio.model.SceneCamera
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraSamplerTest {
    @Test fun interpolatesCameraPositionAndZoom() {
        val camera = SceneCamera(listOf(
            CameraKeyframe(frame = 0, offsetX = 0f, zoom = 1f),
            CameraKeyframe(frame = 20, offsetX = 0.5f, zoom = 2f),
        ))
        val pose = CameraSampler.sample(camera, 10f)
        assertEquals(0.25f, pose.offsetX, 0.0001f)
        assertEquals(1.5f, pose.zoom, 0.0001f)
    }

    @Test fun usesShortestRotationPathAcrossWrap() {
        val camera = SceneCamera(listOf(
            CameraKeyframe(frame = 0, rotationDegrees = 350f),
            CameraKeyframe(frame = 10, rotationDegrees = 10f),
        ))
        assertEquals(360f, CameraSampler.sample(camera, 5f).rotationDegrees, 0.0001f)
    }

    @Test fun cameraKeyframeEasingChangesTheInterpolatedPose() {
        val camera = SceneCamera(listOf(
            CameraKeyframe(frame = 0, offsetX = 0f, zoom = 1f,
                easingToNext = com.sarim.studio.model.KeyframeEasing.EASE_IN),
            CameraKeyframe(frame = 20, offsetX = 1f, zoom = 2f),
        ))
        val pose = CameraSampler.sample(camera, 10f)
        assertEquals(0.25f, pose.offsetX, 0.0001f)
        assertEquals(1.25f, pose.zoom, 0.0001f)
    }

    @Test fun emptyCameraIsIdentity() {
        assertEquals(CameraPose(), CameraSampler.sample(SceneCamera(), 10f))
    }
}
