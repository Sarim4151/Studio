package com.sarim.studio.render

import com.sarim.studio.model.StudioScene
import org.junit.Assert.assertEquals
import org.junit.Test

class SceneFrameResolverTest {
    @Test fun resolvesFramesAtSceneBoundaries() {
        val scenes = listOf(
            StudioScene(title = "One", durationFrames = 24),
            StudioScene(title = "Two", durationFrames = 48),
            StudioScene(title = "Three", durationFrames = 12),
        )
        val first = SceneFrameResolver.resolve(scenes, 0)
        assertEquals("One", first.scene.title)
        assertEquals(0, first.localFrame)
        val boundary = SceneFrameResolver.resolve(scenes, 24)
        assertEquals("Two", boundary.scene.title)
        assertEquals(0, boundary.localFrame)
        assertEquals(24, boundary.sceneStartFrame)
        val later = SceneFrameResolver.resolve(scenes, 71)
        assertEquals("Two", later.scene.title)
        assertEquals(47, later.localFrame)
        val last = SceneFrameResolver.resolve(scenes, 72)
        assertEquals("Three", last.scene.title)
        assertEquals(0, last.localFrame)
    }

    @Test fun clampsOutsideMasterTimeline() {
        val scenes = listOf(StudioScene(title = "Only", durationFrames = 10))
        assertEquals(0, SceneFrameResolver.resolve(scenes, -100).localFrame)
        assertEquals(9, SceneFrameResolver.resolve(scenes, 100).localFrame)
    }
    @Test fun rejectsEmptySceneListAndNonPositiveSceneDurations() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneFrameResolver.resolve(emptyList(), 0)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneFrameResolver.resolve(listOf(StudioScene(title = "Invalid", durationFrames = 0)), 0)
        }
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneFrameResolver.resolve(listOf(StudioScene(title = "Invalid", durationFrames = -1)), 0)
        }
    }

    @Test fun rejectsMasterTimelineWhoseTotalFrameCountOverflowsSupportedRange() {
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            SceneFrameResolver.resolve(
                listOf(
                    StudioScene(title = "A", durationFrames = Int.MAX_VALUE),
                    StudioScene(title = "B", durationFrames = 1),
                ),
                0,
            )
        }
    }

}
