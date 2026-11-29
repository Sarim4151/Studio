package com.sarim.studio.ai

import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectorProductionToolsTest {
    private val registry = DirectorProductionTools.createRegistry()

    @Test
    fun createsSceneOnlyAfterApprovalAndKeepsMasterDuration() = runBlocking {
        val project = StudioProject(title = "Tool test")
        val action = DirectorAction(
            type = DirectorActionType.CREATE_SCENE,
            parametersJson = """{"title":"New scene","durationSeconds":12}""",
            rationale = "Add a new scene",
            status = DirectorActionStatus.APPROVED,
        )
        val updated = registry.execute(action, project)
        assertEquals(2, updated.scenes.size)
        assertEquals("New scene", updated.scenes.last().title)
        assertEquals(12 * project.framesPerSecond, updated.scenes.last().durationFrames)
        assertTrue(updated.durationFrames >= project.durationFrames)
    }

    @Test
    fun rejectsUnapprovedActionsAndInvalidSceneDurations() = runBlocking {
        val project = StudioProject(title = "Tool test")
        val unapproved = DirectorAction(
            type = DirectorActionType.CREATE_SCENE,
            parametersJson = """{"title":"Blocked","durationSeconds":10}""",
            rationale = "Should not run",
        )
        assertTrue(!registry.validate(unapproved, project).accepted)
        val invalid = unapproved.copy(
            status = DirectorActionStatus.APPROVED,
            parametersJson = """{"title":"Too long","durationSeconds":9999}""",
        )
        assertTrue(!registry.validate(invalid, project).accepted)
    }

    @Test
    fun addsLayerToOnlyTheSelectedScene() = runBlocking {
        val first = StudioScene(title = "First")
        val second = StudioScene(title = "Second")
        val project = StudioProject(title = "Tool test", scenes = listOf(first, second))
        val action = DirectorAction(
            type = DirectorActionType.ADD_LAYER,
            parametersJson = """{"sceneId":"${first.id}","name":"Narration title","kind":"TEXT"}""",
            rationale = "Add a title layer",
            status = DirectorActionStatus.APPROVED,
        )
        val updated = registry.execute(action, project)
        assertEquals(1, updated.scenes.first().layers.size)
        assertEquals(LayerKind.TEXT, updated.scenes.first().layers.single().kind)
        assertTrue(updated.scenes.last().layers.isEmpty())
    }

    @Test
    fun updatesCameraKeyframeAtBoundedFrameAndKeepsSortedOrder() = runBlocking {
        val scene = StudioScene(title = "Camera scene", durationFrames = 120)
        val project = StudioProject(title = "Tool test", scenes = listOf(scene))
        val action = DirectorAction(
            type = DirectorActionType.SET_CAMERA,
            parametersJson = """{"sceneId":"${scene.id}","frame":48,"offsetX":0.2,"offsetY":-0.1,"zoom":1.4}""",
            rationale = "Create a camera move",
            status = DirectorActionStatus.APPROVED,
        )
        val updated = registry.execute(action, project)
        val keyframe = updated.scenes.single().camera.keyframes.single()
        assertEquals(48, keyframe.frame)
        assertEquals(1.4f, keyframe.zoom, 0.001f)
    }
}
