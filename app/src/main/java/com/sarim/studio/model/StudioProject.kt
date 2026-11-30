package com.sarim.studio.model

import kotlinx.serialization.Serializable
import com.sarim.studio.ai.DirectorPlan
import java.util.UUID

@Serializable
enum class AspectRatioPreset(val label: String, val width: Int, val height: Int) {
    LANDSCAPE_16_9("16:9", 1920, 1080),
    PORTRAIT_9_16("9:16", 1080, 1920),
    SQUARE_1_1("1:1", 1080, 1080),
    SOCIAL_4_5("4:5", 1080, 1350),
    CINEMA_21_9("21:9", 2520, 1080),
}

@Serializable
data class AiEditDecision(
    val id: String = UUID.randomUUID().toString(),
    val category: String,
    val summary: String,
    val sceneId: String,
    val trackId: String? = null,
    val clipId: String? = null,
    val applied: Boolean = true,
)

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
    /** Inspectable, individually undoable AI Automatic Editing decisions applied to this project. */
    val aiEditDecisions: List<AiEditDecision> = emptyList(),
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
