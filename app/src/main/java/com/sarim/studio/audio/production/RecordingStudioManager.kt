package com.sarim.studio.audio.production

import kotlinx.serialization.Serializable
import java.io.File
import java.util.UUID

@Serializable
enum class RecordingQualityPreset(val label: String, val sampleRate: Int, val bitRate: Int) {
    VOICE_16K("Voice (16 kHz · Compact)", 16_000, 64_000),
    STUDIO_44K("Studio (44.1 kHz · 128 kbps)", 44_100, 128_000),
    BROADCAST_48K("Broadcast (48 kHz · 192 kbps)", 48_000, 192_000),
}

@Serializable
data class RecordingTake(
    val id: String = UUID.randomUUID().toString(),
    val segmentId: String? = null,
    val takeNumber: Int,
    val originalFilePath: String,
    val durationMs: Long,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = durationMs,
    val quality: RecordingQualityPreset = RecordingQualityPreset.STUDIO_44K,
    val noiseReductionUsed: Boolean = true,
    val punchInOffsetMs: Long = 0L,
    val selected: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
) {
    val trimmedDurationMs: Long get() = (trimEndMs - trimStartMs).coerceAtLeast(0L)
}

/**
 * Stage 4 — Non-destructive Recording Studio take manager.
 * Preserves all original recording files across multiple takes, punch-in retakes, and trims.
 */
class RecordingStudioManager {
    private val takes = mutableListOf<RecordingTake>()

    fun recordTake(
        file: File,
        durationMs: Long,
        segmentId: String? = null,
        quality: RecordingQualityPreset = RecordingQualityPreset.STUDIO_44K,
        noiseReductionUsed: Boolean = true,
        punchInOffsetMs: Long = 0L,
    ): RecordingTake {
        val nextNum = takes.count { it.segmentId == segmentId } + 1
        // Deselect previous take for same segment
        for (i in takes.indices) {
            if (takes[i].segmentId == segmentId && takes[i].selected) {
                takes[i] = takes[i].copy(selected = false)
            }
        }
        val take = RecordingTake(
            segmentId = segmentId,
            takeNumber = nextNum,
            originalFilePath = file.absolutePath,
            durationMs = durationMs.coerceAtLeast(1L),
            trimStartMs = 0L,
            trimEndMs = durationMs.coerceAtLeast(1L),
            quality = quality,
            noiseReductionUsed = noiseReductionUsed,
            punchInOffsetMs = punchInOffsetMs.coerceAtLeast(0L),
            selected = true,
        )
        takes += take
        return take
    }

    fun listTakes(segmentId: String? = null): List<RecordingTake> =
        if (segmentId == null) takes.toList() else takes.filter { it.segmentId == segmentId }

    fun selectTake(takeId: String): RecordingTake? {
        val target = takes.firstOrNull { it.id == takeId } ?: return null
        for (i in takes.indices) {
            if (takes[i].segmentId == target.segmentId) {
                takes[i] = takes[i].copy(selected = takes[i].id == takeId)
            }
        }
        return takes.first { it.id == takeId }
    }

    /** Non-destructive trim: adjusts trimStartMs/trimEndMs while leaving originalFilePath untouched. */
    fun trimTakeNonDestructive(takeId: String, startMs: Long, endMs: Long): RecordingTake? {
        val idx = takes.indexOfFirst { it.id == takeId }
        if (idx < 0) return null
        val cur = takes[idx]
        val clampedStart = startMs.coerceIn(0L, cur.durationMs - 1L)
        val clampedEnd = endMs.coerceIn(clampedStart + 1L, cur.durationMs)
        val updated = cur.copy(trimStartMs = clampedStart, trimEndMs = clampedEnd)
        takes[idx] = updated
        return updated
    }
}
