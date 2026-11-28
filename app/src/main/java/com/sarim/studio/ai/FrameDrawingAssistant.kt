package com.sarim.studio.ai

import com.sarim.studio.model.DrawingFrame
import com.sarim.studio.model.FrameDrawingTrack

/**
 * Contract for an optional online or on-device frame-drawing model. No provider is bundled or
 * invoked by default; callers must explicitly connect a provider and preserve its provenance.
 */
data class FrameDrawingRequest(
    val prompt: String,
    val targetFrame: Int,
    val styleId: String,
    val paletteArgb: List<Int>,
    val identityReferenceAssetIds: List<String>,
    val previousFrame: DrawingFrame?,
    val nextFrame: DrawingFrame?,
    val deterministicSeed: Long,
)

data class FrameDrawingResponse(
    val frame: DrawingFrame,
    val providerId: String,
    val modelId: String,
    val sourceAttribution: String? = null,
    val warnings: List<String> = emptyList(),
)

fun interface FrameDrawingProvider {
    suspend fun generate(request: FrameDrawingRequest): FrameDrawingResponse
}

object FrameDrawingAssistant {
    fun request(track: FrameDrawingTrack, targetFrame: Int, prompt: String): FrameDrawingRequest {
        require(targetFrame >= 0 && prompt.isNotBlank())
        val before = track.frames.lastOrNull { it.frame < targetFrame }
        val after = track.frames.firstOrNull { it.frame > targetFrame }
        return FrameDrawingRequest(
            prompt = prompt,
            targetFrame = targetFrame,
            styleId = track.styleId,
            paletteArgb = track.paletteArgb,
            identityReferenceAssetIds = track.identityReferenceAssetIds,
            previousFrame = before,
            nextFrame = after,
            deterministicSeed = track.deterministicSeed,
        )
    }

    fun validateResponse(request: FrameDrawingRequest, response: FrameDrawingResponse) {
        require(response.frame.frame == request.targetFrame) { "Provider returned a different frame number" }
        require(response.providerId.isNotBlank() && response.modelId.isNotBlank()) { "Model provenance is required" }
        require(response.frame.generatedByModel == "${response.providerId}/${response.modelId}") {
            "Generated frame must retain provider/model provenance"
        }
        require(response.frame.prompt == request.prompt) { "Generated frame must retain the generation prompt" }
        require(response.frame.strokes.size <= 2000) { "Generated frame exceeds stroke budget" }
    }
}
