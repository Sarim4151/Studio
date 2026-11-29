package com.sarim.studio.ai

import com.sarim.studio.model.CameraKeyframe
import com.sarim.studio.model.LayerKind
import com.sarim.studio.model.SceneCamera
import com.sarim.studio.model.StudioLayer
import com.sarim.studio.model.StudioProject
import com.sarim.studio.model.StudioScene
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Small, deterministic, allow-listed production tools. They only mutate editable project data.
 * No file/network/shell access is exposed to model-generated actions.
 */
object DirectorProductionTools {
    fun createRegistry(): DirectorToolRegistry = DirectorToolRegistry(
        listOf(CreateSceneTool(), AddLayerTool(), SetCameraKeyframeTool()),
    )

    /**
     * Remaps storyboard scene IDs in director actions (`targetId` and `parametersJson["sceneId"]`)
     * to the generated editable `StudioScene.id` UUIDs so approved actions target real scenes.
     */
    fun remapActionSceneIds(
        actions: List<DirectorAction>,
        sceneIdMap: Map<String, String>,
    ): List<DirectorAction> {
        if (sceneIdMap.isEmpty() || actions.isEmpty()) return actions
        return actions.map { action ->
            val remappedTarget = action.targetId?.let { sceneIdMap[it] ?: it }
            val remappedParams = runCatching {
                val obj = Json.parseToJsonElement(action.parametersJson).jsonObject
                val rawSceneId = obj["sceneId"]?.jsonPrimitive?.contentOrNull
                val mappedSceneId = rawSceneId?.let { sceneIdMap[it] }
                if (mappedSceneId != null && mappedSceneId != rawSceneId) {
                    val updatedMap = obj.toMutableMap()
                    updatedMap["sceneId"] = JsonPrimitive(mappedSceneId)
                    JsonObject(updatedMap).toString()
                } else {
                    action.parametersJson
                }
            }.getOrDefault(action.parametersJson)
            action.copy(targetId = remappedTarget, parametersJson = remappedParams)
        }
    }

    private fun params(action: DirectorAction): JsonObject =
        Json.parseToJsonElement(action.parametersJson).jsonObject

    private fun resolveSceneId(action: DirectorAction, data: JsonObject): String =
        data.string("sceneId")?.trim()?.takeIf { it.isNotEmpty() }
            ?: action.targetId?.trim()?.takeIf { it.isNotEmpty() }
            ?: ""

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.int(key: String): Int? =
        this[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull()

    private fun JsonObject.float(key: String): Float? =
        this[key]?.jsonPrimitive?.contentOrNull?.toFloatOrNull()

    private class CreateSceneTool : DirectorTool {
        override val type = DirectorActionType.CREATE_SCENE

        override suspend fun validate(action: DirectorAction, project: StudioProject): ToolValidation {
            val data = runCatching { params(action) }.getOrElse {
                return ToolValidation(false, "Parameters must be a JSON object")
            }
            val title = data.string("title")?.trim().orEmpty()
            val seconds = data.int("durationSeconds") ?: 30
            if (title.isBlank() || title.length > 120) return ToolValidation(false, "Scene title must be 1–120 characters")
            if (seconds !in 1..600) return ToolValidation(false, "Scene duration must be 1–600 seconds")
            if (project.scenes.size >= 120) return ToolValidation(false, "Project already has the maximum number of scenes")
            val totalFrames = project.scenes.sumOf { it.durationFrames.toLong() } + seconds.toLong() * project.framesPerSecond
            if (totalFrames > 7_200L * project.framesPerSecond.coerceAtLeast(1)) return ToolValidation(false, "Scene would exceed the two-hour project limit")
            return ToolValidation(true, "Scene '$title' (${seconds}s) validated")
        }

        override suspend fun execute(action: DirectorAction, project: StudioProject): StudioProject {
            val data = params(action)
            val seconds = data.int("durationSeconds") ?: 30
            val scene = StudioScene(
                title = data.string("title")!!.trim(),
                durationFrames = seconds * project.framesPerSecond,
            )
            val scenes = project.scenes + scene
            return project.copy(
                scenes = scenes,
                durationFrames = maxOf(project.durationFrames, scenes.sumOf { it.durationFrames }),
            )
        }
    }

    private class AddLayerTool : DirectorTool {
        override val type = DirectorActionType.ADD_LAYER

        override suspend fun validate(action: DirectorAction, project: StudioProject): ToolValidation {
            val data = runCatching { params(action) }.getOrElse {
                return ToolValidation(false, "Parameters must be a JSON object")
            }
            val sceneId = resolveSceneId(action, data)
            val scene = project.scenes.firstOrNull { it.id == sceneId }
                ?: return ToolValidation(false, "Target scene does not exist")
            val name = data.string("name")?.trim().orEmpty()
            if (name.isBlank() || name.length > 80) return ToolValidation(false, "Layer name must be 1–80 characters")
            if (scene.layers.size >= 128) return ToolValidation(false, "Scene already has the maximum number of layers")
            val kind = data.string("kind")?.let { value ->
                runCatching { LayerKind.valueOf(value.uppercase()) }.getOrNull()
            } ?: return ToolValidation(false, "Layer kind is missing or unsupported")
            if (kind == LayerKind.AUDIO) {
                return ToolValidation(false, "Audio layers require a dedicated audio-track tool and cannot be created by this layer action")
            }
            return ToolValidation(true, "Layer '$name' (${kind.name}) validated for scene '${scene.title}'")
        }

        override suspend fun execute(action: DirectorAction, project: StudioProject): StudioProject {
            val data = params(action)
            val sceneId = resolveSceneId(action, data)
            val layer = StudioLayer(
                name = data.string("name")!!.trim(),
                kind = LayerKind.valueOf(data.string("kind")!!.uppercase()),
            )
            return project.copy(scenes = project.scenes.map { scene ->
                if (scene.id == sceneId) scene.copy(layers = scene.layers + layer) else scene
            })
        }
    }

    private class SetCameraKeyframeTool : DirectorTool {
        override val type = DirectorActionType.SET_CAMERA

        override suspend fun validate(action: DirectorAction, project: StudioProject): ToolValidation {
            val data = runCatching { params(action) }.getOrElse {
                return ToolValidation(false, "Parameters must be a JSON object")
            }
            val sceneId = resolveSceneId(action, data)
            val scene = project.scenes.firstOrNull { it.id == sceneId }
                ?: return ToolValidation(false, "Target scene does not exist")
            val frame = data.int("frame") ?: return ToolValidation(false, "Camera frame is required")
            if (frame !in 0 until scene.durationFrames) return ToolValidation(false, "Camera frame is outside the scene")
            val keyframe = runCatching {
                CameraKeyframe(
                    frame = frame,
                    offsetX = data.float("offsetX") ?: 0f,
                    offsetY = data.float("offsetY") ?: 0f,
                    zoom = data.float("zoom") ?: 1f,
                    rotationDegrees = data.float("rotationDegrees") ?: 0f,
                )
            }.getOrElse { return ToolValidation(false, it.message ?: "Invalid camera values") }
            if (scene.camera.keyframes.none { it.frame == frame } && scene.camera.keyframes.size >= 512) {
                return ToolValidation(false, "Scene already has the maximum number of camera keyframes")
            }
            return ToolValidation(true, "Camera keyframe validated at frame ${keyframe.frame}")
        }

        override suspend fun execute(action: DirectorAction, project: StudioProject): StudioProject {
            val data = params(action)
            val sceneId = resolveSceneId(action, data)
            val frame = data.int("frame")!!
            val keyframe = CameraKeyframe(
                frame = frame,
                offsetX = data.float("offsetX") ?: 0f,
                offsetY = data.float("offsetY") ?: 0f,
                zoom = data.float("zoom") ?: 1f,
                rotationDegrees = data.float("rotationDegrees") ?: 0f,
            )
            return project.copy(scenes = project.scenes.map { scene ->
                if (scene.id != sceneId) scene else {
                    val updated = (scene.camera.keyframes.filterNot { it.frame == frame } + keyframe)
                        .sortedBy(CameraKeyframe::frame)
                    scene.copy(camera = SceneCamera(updated))
                }
            })
        }
    }
}
