package com.sarim.studio.editor

import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.FrameDrawingTrack
import com.sarim.studio.model.StampPack
import com.sarim.studio.model.StudioProject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class KinetiFrameProjectArchive(
    val formatVersion: Int = 1,
    val sourceFormat: String = "kframe-studio-bridge",
    val project: StudioProject,
)

@Serializable
data class KinetiFrameActorArchive(
    val formatVersion: Int = 1,
    val rig: CharacterRig,
    val drawingLayers: List<FrameDrawingTrack> = emptyList(),
)

/**
 * Portable `.kframe` and `.kpack` JSON archive codec for sharing rigs,
 * stamp packs, and full animated scenes cleanly across Studio and KinetiFrame workflows.
 */
object KinetiFrameArchiveCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun exportKframeProject(project: StudioProject): String =
        json.encodeToString(KinetiFrameProjectArchive.serializer(), KinetiFrameProjectArchive(project = project))

    fun importKframeProject(rawJson: String): StudioProject =
        json.decodeFromString(KinetiFrameProjectArchive.serializer(), rawJson).project

    fun exportKframeActor(rig: CharacterRig, drawingLayers: List<FrameDrawingTrack> = emptyList()): String =
        json.encodeToString(KinetiFrameActorArchive.serializer(), KinetiFrameActorArchive(rig = rig, drawingLayers = drawingLayers))

    fun importKframeActor(rawJson: String): KinetiFrameActorArchive =
        json.decodeFromString(KinetiFrameActorArchive.serializer(), rawJson)

    fun exportKpack(pack: StampPack): String =
        json.encodeToString(StampPack.serializer(), pack)

    fun importKpack(rawJson: String): StampPack =
        json.decodeFromString(StampPack.serializer(), rawJson)
}
