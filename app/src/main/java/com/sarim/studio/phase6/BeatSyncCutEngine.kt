package com.sarim.studio.phase6

import com.sarim.studio.audio.AudioWaveformAnalyzer
import com.sarim.studio.audio.Pcm16AudioFile
import kotlin.math.abs

/**
 * Upgrade 3 — Music Beat-Sync Cut Snapping.
 * Detects transient rhythm peaks from disk-backed PCM16 audio (or falls back to a clean BPM grid)
 * and snaps shot durations in a DirectorEditPlan so visual cuts & transitions land on the beat.
 */
object BeatSyncCutEngine {

    fun detectBeatTimestampsMs(
        pcm: Pcm16AudioFile,
        minBeatIntervalMs: Long = 350L,
    ): List<Long> {
        val totalMs = ((pcm.frameCount * 1000L) / pcm.sampleRate.coerceAtLeast(1)).coerceAtLeast(1L)
        val binCount = (totalMs / 50L).toInt().coerceIn(8, 2400)
        val bins = AudioWaveformAnalyzer.analyze(pcm, binCount)
        if (bins.size < 3) return emptyList()

        val avgRms = bins.map { it.rms }.average().toFloat().coerceAtLeast(0.01f)
        val threshold = avgRms * 1.38f
        val binMs = totalMs.toFloat() / binCount
        val beats = mutableListOf<Long>()
        var lastBeatMs = -minBeatIntervalMs

        for (i in 1 until bins.lastIndex) {
            val cur = bins[i].rms
            if (cur >= threshold && cur >= bins[i - 1].rms && cur >= bins[i + 1].rms) {
                val tMs = (i * binMs).toLong()
                if (tMs - lastBeatMs >= minBeatIntervalMs) {
                    beats += tMs
                    lastBeatMs = tMs
                }
            }
        }
        return beats
    }

    fun generateBpmBeatGridMs(totalDurationMs: Long, bpm: Float = 120f): List<Long> {
        val safeBpm = bpm.coerceIn(60f, 200f)
        val intervalMs = (60_000f / safeBpm).toLong().coerceAtLeast(300L)
        val beats = mutableListOf<Long>()
        var cursor = 0L
        while (cursor <= totalDurationMs) {
            beats += cursor
            cursor += intervalMs
        }
        return beats
    }

    /** Snaps shot end boundaries in [plan] to the nearest beat within [maxSnapDeltaMs]. */
    fun snapPlanCutsToBeats(
        plan: DirectorEditPlan,
        beatTimestampsMs: List<Long>,
        maxSnapDeltaMs: Long = 450L,
    ): DirectorEditPlan {
        if (beatTimestampsMs.isEmpty()) return plan
        var cursorMs = 0L
        val updatedScenes = plan.scenes.map { scene ->
            val updatedShots = scene.shots.map { shot ->
                val rawDurMs = (shot.durationSeconds * 1000f).toLong().coerceAtLeast(800L)
                val targetEndMs = cursorMs + rawDurMs
                val nearest = beatTimestampsMs.minByOrNull { abs(it - targetEndMs) }
                val snappedEndMs = if (nearest != null && abs(nearest - targetEndMs) <= maxSnapDeltaMs && nearest > cursorMs + 500L) {
                    nearest
                } else targetEndMs
                val newDurSec = ((snappedEndMs - cursorMs) / 1000f).coerceIn(0.8f, 30f)
                cursorMs = snappedEndMs
                shot.copy(durationSeconds = newDurSec)
            }
            scene.copy(shots = updatedShots)
        }
        return plan.copy(scenes = updatedScenes)
    }
}
