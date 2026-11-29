package com.sarim.studio.model

import kotlinx.serialization.Serializable
import com.sarim.studio.ai.DirectorPlan
import java.util.UUID

@Serializable
data class StudioProject(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val width: Int = 1920,
    val height: Int = 1080,
    val framesPerSecond: Int = 24,
    val durationFrames: Int = 24 * 30,
    val scenes: List<StudioScene> = listOf(StudioScene(title = "Scene 1", durationFrames = 24 * 30)),
    // Optional, defaulted fields keep older .studio project files readable.
    val continuityProfile: VideoContinuityProfile? = null,
    val renderPlan: MasterRenderPlan? = null,
    val directorPlan: DirectorPlan? = null,
    /** Durable production warnings, rejected-asset reasons and explicit fallback disclosures. */
    val productionAuditNotes: List<String> = emptyList(),
    /** Tracked per-scene visual asset requirements for automatic and manual acquisition. */
    val assetRequirements: List<SceneAssetRequirement> = emptyList(),
)

@Serializable
data class StudioScene(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val durationFrames: Int = 120,
    val layers: List<StudioLayer> = emptyList(),
    val graphics: List<GraphicElement> = emptyList(),
    val particleEmitters: List<ParticleEmitter> = emptyList(),
    val characterRigs: List<CharacterRig> = emptyList(),
    val tracks: List<TimelineTrack> = emptyList(),
    val drawingTracks: List<FrameDrawingTrack> = emptyList(),
    val camera: SceneCamera = SceneCamera(),
    val effects: List<SceneEffect> = emptyList(),
    val images: List<SceneImage> = emptyList(),
    /** Shot-level director descriptions and visual cues used for asset matching; empty for legacy scenes. */
    val visualSearchHints: List<String> = emptyList(),
)

@Serializable
data class StudioLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val kind: LayerKind,
    val visible: Boolean = true,
    val locked: Boolean = false,
)

@Serializable
enum class LayerKind {
    BACKGROUND, IMAGE, VIDEO, TEXT, VECTOR, DRAWING, AUDIO, CHARACTER
}
