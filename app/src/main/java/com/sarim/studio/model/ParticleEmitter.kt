package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** Deterministic, composition-normalized 2D particle emitter. */
@Serializable
data class ParticleEmitter(
    val id: String = UUID.randomUUID().toString(), val name: String = "Particle Emitter",
    val x: Float = 0.5f, val y: Float = 0.5f, val startSeconds: Float = 0f, val durationSeconds: Float = 8f,
    val emissionRate: Float = 12f, val lifetimeSeconds: Float = 1.8f, val speed: Float = 0.12f,
    val angleDegrees: Float = -90f, val spreadDegrees: Float = 35f, val gravity: Float = 0.035f,
    val particleSize: Float = 0.009f, val sizeVariation: Float = 0.45f,
    val colorArgb: Int = 0xFF83D9C4.toInt(), val seed: Int = 4151, val visible: Boolean = true,
) {
    init {
        require(x.isFinite() && y.isFinite())
        require(startSeconds.isFinite() && startSeconds >= 0f)
        require(durationSeconds.isFinite() && durationSeconds > 0f)
        require(emissionRate.isFinite() && emissionRate in 0.1f..120f)
        require(lifetimeSeconds.isFinite() && lifetimeSeconds in 0.05f..30f)
        require(speed.isFinite() && speed in 0f..2f)
        require(angleDegrees.isFinite() && spreadDegrees.isFinite() && spreadDegrees in 0f..360f)
        require(gravity.isFinite() && gravity in -2f..2f)
        require(particleSize.isFinite() && particleSize in 0.001f..0.1f)
        require(sizeVariation.isFinite() && sizeVariation in 0f..1f)
    }
}
