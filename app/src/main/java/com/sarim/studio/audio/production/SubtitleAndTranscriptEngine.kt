package com.sarim.studio.audio.production

import kotlinx.serialization.Serializable
import java.util.Locale
import java.util.UUID

@Serializable
data class WordTimestamp(
    val word: String,
    val startMs: Long,
    val endMs: Long,
    val confidence: Float = 0.85f,
)

@Serializable
data class TranscriptSegment(
    val id: String = UUID.randomUUID().toString(),
    val speakerId: String? = null,
    val speakerLabel: String = "",
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<WordTimestamp> = emptyList(),
    val confidence: Float = 0.85f,
    val manuallyEdited: Boolean = false,
) {
    init {
        require(startMs >= 0L && endMs >= startMs)
    }
}

@Serializable
data class SubtitleTrack(
    val id: String = UUID.randomUUID().toString(),
    val languageCode: String = "en-US",
    val label: String = "English",
    val segments: List<TranscriptSegment> = emptyList(),
    val karaokeHighlightEnabled: Boolean = true,
)

/**
 * Stage 6 — Transcription, Multi-Language Subtitles, Karaoke Highlighting, and SRT Import/Export.
 * Never invents spoken words; preserves manual user edits and speaker diarization labels.
 */
object SubtitleAndTranscriptEngine {

    fun buildTrackFromNarration(
        document: NarrationScriptDocument,
        languageCode: String = "en-US",
        label: String = "Primary Subtitles",
    ): SubtitleTrack {
        val speakersById = document.speakers.associateBy { it.id }
        var cursorMs = 0L
        val segments = document.segments.map { seg ->
            val start = cursorMs + seg.pauseBeforeMs
            val dur = seg.audioDurationMs.coerceAtLeast(1000L)
            val end = start + dur
            cursorMs = end + seg.pauseAfterMs
            val words = distributeWordTimestamps(seg.text, start, end)
            TranscriptSegment(
                id = "sub_${seg.id}",
                speakerId = seg.speakerId,
                speakerLabel = speakersById[seg.speakerId]?.displayName.orEmpty(),
                startMs = start,
                endMs = end,
                text = seg.text,
                words = words,
                confidence = 1.0f, // Grounded directly in user/approved script text
            )
        }
        return SubtitleTrack(languageCode = languageCode, label = label, segments = segments)
    }

    fun distributeWordTimestamps(text: String, startMs: Long, endMs: Long): List<WordTimestamp> {
        val rawWords = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (rawWords.isEmpty()) return emptyList()
        val totalMs = (endMs - startMs).coerceAtLeast(rawWords.size.toLong())
        val totalChars = rawWords.sumOf { it.length.coerceAtLeast(1) }.coerceAtLeast(1)
        var cursor = startMs
        return rawWords.mapIndexed { idx, w ->
            val share = if (idx == rawWords.lastIndex) endMs - cursor else (totalMs * w.length.coerceAtLeast(1)) / totalChars
            val wEnd = (cursor + share.coerceAtLeast(1L)).coerceAtMost(endMs)
            WordTimestamp(w, cursor, wEnd).also { cursor = wEnd }
        }
    }

    fun editSegmentText(track: SubtitleTrack, segmentId: String, newText: String): SubtitleTrack =
        track.copy(
            segments = track.segments.map { seg ->
                if (seg.id != segmentId) seg else seg.copy(
                    text = newText.trim(),
                    words = distributeWordTimestamps(newText.trim(), seg.startMs, seg.endMs),
                    manuallyEdited = true,
                )
            },
        )

    fun shiftTrackTiming(track: SubtitleTrack, deltaMs: Long): SubtitleTrack =
        track.copy(
            segments = track.segments.map { seg ->
                val newStart = (seg.startMs + deltaMs).coerceAtLeast(0L)
                val dur = seg.endMs - seg.startMs
                seg.copy(
                    startMs = newStart,
                    endMs = newStart + dur,
                    words = seg.words.map { w ->
                        w.copy(startMs = (w.startMs + deltaMs).coerceAtLeast(0L), endMs = (w.endMs + deltaMs).coerceAtLeast(0L))
                    },
                )
            },
        )

    /** Returns the active word index for karaoke-style highlighting at [timeMs], or -1 if none. */
    fun activeWordIndexAt(segment: TranscriptSegment, timeMs: Long): Int =
        segment.words.indexOfFirst { timeMs in it.startMs..it.endMs }

    fun exportSrt(track: SubtitleTrack, includeSpeakerPrefix: Boolean = false): String = buildString {
        track.segments.forEachIndexed { idx, seg ->
            appendLine(idx + 1)
            appendLine("${formatSrtTime(seg.startMs)} --> ${formatSrtTime(seg.endMs)}")
            val prefix = if (includeSpeakerPrefix && seg.speakerLabel.isNotBlank()) "${seg.speakerLabel}: " else ""
            appendLine("$prefix${seg.text}")
            appendLine()
        }
    }.trimEnd()

    fun parseSrt(srtContent: String, languageCode: String = "en-US", label: String = "Imported SRT"): SubtitleTrack {
        val blocks = srtContent.trim().split(Regex("\\r?\\n\\s*\\r?\\n"))
        val segments = mutableListOf<TranscriptSegment>()
        val timeRegex = Regex("(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2}):(\\d{2})[,.](\\d{3})")
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotBlank() }
            if (lines.size < 2) continue
            val timeLineIdx = lines.indexOfFirst { timeRegex.containsMatchIn(it) }
            if (timeLineIdx < 0) continue
            val m = timeRegex.find(lines[timeLineIdx]) ?: continue
            val startMs = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
            val endMs = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8]).coerceAtLeast(startMs)
            val text = lines.drop(timeLineIdx + 1).joinToString(" ").trim()
            if (text.isNotBlank()) {
                segments += TranscriptSegment(
                    startMs = startMs,
                    endMs = endMs,
                    text = text,
                    words = distributeWordTimestamps(text, startMs, endMs),
                )
            }
        }
        return SubtitleTrack(languageCode = languageCode, label = label, segments = segments)
    }

    private fun toMs(h: String, m: String, s: String, ms: String): Long =
        h.toLong() * 3_600_000L + m.toLong() * 60_000L + s.toLong() * 1_000L + ms.toLong()

    private fun formatSrtTime(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val mins = (safe % 3_600_000L) / 60_000L
        val secs = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, mins, secs, millis)
    }
}
