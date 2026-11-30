package com.sarim.studio.audio.production

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

@Serializable
enum class AudioDspPreset(val label: String) {
    NONE("Flat / Bypass"),
    PODCAST_VOICE("Podcast Voice"),
    CINEMATIC_NARRATION("Cinematic Narration"),
    WARM_MUSIC_BED("Warm Music Bed"),
    BROADCAST_MASTER("Broadcast Master"),
}

@Serializable
data class AudioDspSettings(
    val preset: AudioDspPreset = AudioDspPreset.NONE,
    val noiseGateThresholdDb: Float = -55f,
    val noiseGateEnabled: Boolean = false,
    val eqLowGainDb: Float = 0f,
    val eqMidGainDb: Float = 0f,
    val eqHighGainDb: Float = 0f,
    val compressorEnabled: Boolean = false,
    val compressorThresholdDb: Float = -18f,
    val compressorRatio: Float = 3.0f,
    val compressorMakeupDb: Float = 2.0f,
    val deEsserEnabled: Boolean = false,
    val deEsserAmount: Float = 0.35f,
    val limiterCeiling: Float = 0.96f,
) {
    init {
        require(eqLowGainDb in -12f..12f && eqMidGainDb in -12f..12f && eqHighGainDb in -12f..12f)
        require(compressorRatio in 1f..20f)
        require(deEsserAmount in 0f..1f)
        require(limiterCeiling in 0.2f..1f)
    }

    companion object {
        fun forPreset(preset: AudioDspPreset): AudioDspSettings = when (preset) {
            AudioDspPreset.NONE -> AudioDspSettings(preset = preset)
            AudioDspPreset.PODCAST_VOICE -> AudioDspSettings(
                preset = preset,
                noiseGateEnabled = true,
                noiseGateThresholdDb = -46f,
                eqLowGainDb = 1.5f,
                eqMidGainDb = 2.0f,
                eqHighGainDb = 2.5f,
                compressorEnabled = true,
                compressorThresholdDb = -18f,
                compressorRatio = 3.5f,
                compressorMakeupDb = 3.0f,
                deEsserEnabled = true,
                deEsserAmount = 0.4f,
                limiterCeiling = 0.95f,
            )
            AudioDspPreset.CINEMATIC_NARRATION -> AudioDspSettings(
                preset = preset,
                noiseGateEnabled = true,
                noiseGateThresholdDb = -50f,
                eqLowGainDb = 3.0f,
                eqMidGainDb = 0.5f,
                eqHighGainDb = 1.5f,
                compressorEnabled = true,
                compressorThresholdDb = -20f,
                compressorRatio = 3.0f,
                compressorMakeupDb = 2.5f,
                deEsserEnabled = true,
                deEsserAmount = 0.3f,
                limiterCeiling = 0.96f,
            )
            AudioDspPreset.WARM_MUSIC_BED -> AudioDspSettings(
                preset = preset,
                eqLowGainDb = 2.0f,
                eqMidGainDb = -2.5f, // Carve space for narration
                eqHighGainDb = -1.5f,
                compressorEnabled = true,
                compressorThresholdDb = -16f,
                compressorRatio = 2.0f,
                compressorMakeupDb = 0f,
                limiterCeiling = 0.90f,
            )
            AudioDspPreset.BROADCAST_MASTER -> AudioDspSettings(
                preset = preset,
                eqLowGainDb = 0.5f,
                eqMidGainDb = 0.5f,
                eqHighGainDb = 1.0f,
                compressorEnabled = true,
                compressorThresholdDb = -14f,
                compressorRatio = 2.5f,
                compressorMakeupDb = 1.5f,
                limiterCeiling = 0.95f,
            )
        }
    }
}

/**
 * Stage 5 — Non-destructive stereo PCM DSP chain:
 * Noise Gate -> 3-Band Biquad EQ -> De-Esser -> Dynamic Compressor -> Master Limiter.
 */
object AudioDspChain {

    fun processStereo(
        interleavedStereo: FloatArray,
        sampleRate: Int,
        settings: AudioDspSettings,
    ): FloatArray {
        require(interleavedStereo.size % 2 == 0)
        require(sampleRate in 8_000..192_000)
        val out = interleavedStereo.copyOf()
        val frames = out.size / 2
        if (frames == 0) return out

        // 1. Noise Gate
        if (settings.noiseGateEnabled) {
            val threshLin = dbToLin(settings.noiseGateThresholdDb)
            val atk = exp(-1.0 / (0.005 * sampleRate)).toFloat()
            val rel = exp(-1.0 / (0.120 * sampleRate)).toFloat()
            var env = 0f
            var gateGain = 1f
            for (i in 0 until frames) {
                val peak = max(abs(out[i * 2]), abs(out[i * 2 + 1]))
                env = if (peak > env) atk * env + (1f - atk) * peak else rel * env + (1f - rel) * peak
                val target = if (env < threshLin) 0.12f else 1f
                gateGain = 0.95f * gateGain + 0.05f * target
                out[i * 2] *= gateGain
                out[i * 2 + 1] *= gateGain
            }
        }

        // 2. 3-Band EQ (Low 120Hz, Mid 1500Hz, High 6000Hz)
        if (settings.eqLowGainDb != 0f || settings.eqMidGainDb != 0f || settings.eqHighGainDb != 0f) {
            val lowL = BiquadFilter.peaking(sampleRate, 120.0, 0.8, settings.eqLowGainDb.toDouble())
            val lowR = BiquadFilter.peaking(sampleRate, 120.0, 0.8, settings.eqLowGainDb.toDouble())
            val midL = BiquadFilter.peaking(sampleRate, 1500.0, 1.0, settings.eqMidGainDb.toDouble())
            val midR = BiquadFilter.peaking(sampleRate, 1500.0, 1.0, settings.eqMidGainDb.toDouble())
            val hiL = BiquadFilter.peaking(sampleRate, 6000.0, 0.8, settings.eqHighGainDb.toDouble())
            val hiR = BiquadFilter.peaking(sampleRate, 6000.0, 0.8, settings.eqHighGainDb.toDouble())
            for (i in 0 until frames) {
                out[i * 2] = hiL.process(midL.process(lowL.process(out[i * 2])))
                out[i * 2 + 1] = hiR.process(midR.process(lowR.process(out[i * 2 + 1])))
            }
        }

        // 3. De-Esser (soft attenuation when high-frequency delta energy spikes)
        if (settings.deEsserEnabled && settings.deEsserAmount > 0.01f) {
            var prevL = 0f
            var prevR = 0f
            val amt = settings.deEsserAmount.coerceIn(0f, 1f)
            for (i in 0 until frames) {
                val l = out[i * 2]
                val r = out[i * 2 + 1]
                val hf = max(abs(l - prevL), abs(r - prevR))
                prevL = l; prevR = r
                if (hf > 0.22f) {
                    val atten = (1f - amt * ((hf - 0.22f) / 0.78f).coerceIn(0f, 0.7f)).coerceIn(0.35f, 1f)
                    out[i * 2] *= atten
                    out[i * 2 + 1] *= atten
                }
            }
        }

        // 4. Dynamic Compressor
        if (settings.compressorEnabled) {
            val atk = exp(-1.0 / (0.010 * sampleRate)).toFloat()
            val rel = exp(-1.0 / (0.140 * sampleRate)).toFloat()
            val makeup = dbToLin(settings.compressorMakeupDb)
            var env = 0f
            for (i in 0 until frames) {
                val peak = max(abs(out[i * 2]), abs(out[i * 2 + 1]))
                env = if (peak > env) atk * env + (1f - atk) * peak else rel * env + (1f - rel) * peak
                val envDb = linToDb(env)
                val gainDb = if (envDb > settings.compressorThresholdDb) {
                    val over = envDb - settings.compressorThresholdDb
                    -(over - over / settings.compressorRatio)
                } else 0f
                val gain = dbToLin(gainDb) * makeup
                out[i * 2] *= gain
                out[i * 2 + 1] *= gain
            }
        }

        // 5. Master Bus Limiter
        val ceiling = settings.limiterCeiling.coerceIn(0.2f, 1f)
        for (i in out.indices) {
            out[i] = out[i].coerceIn(-ceiling, ceiling)
        }
        return out
    }

    private fun dbToLin(db: Float): Float = 10.0.pow(db / 20.0).toFloat()
    private fun linToDb(lin: Float): Float = if (lin <= 1e-6f) -120f else (20.0 * ln(lin.toDouble()) / ln(10.0)).toFloat()

    private class BiquadFilter(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double,
    ) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun process(input: Float): Float {
            val x = input.toDouble()
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y.toFloat()
        }

        companion object {
            fun peaking(sampleRate: Int, freqHz: Double, q: Double, gainDb: Double): BiquadFilter {
                val safeFreq = freqHz.coerceIn(20.0, sampleRate * 0.45)
                val a = 10.0.pow(gainDb / 40.0)
                val w0 = 2.0 * PI * safeFreq / sampleRate
                val alpha = sin(w0) / (2.0 * q)
                val cosW0 = cos(w0)
                val b0 = 1.0 + alpha * a
                val b1 = -2.0 * cosW0
                val b2 = 1.0 - alpha * a
                val a0 = 1.0 + alpha / a
                val a1 = -2.0 * cosW0
                val a2 = 1.0 - alpha / a
                return BiquadFilter(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
            }
        }
    }
}
