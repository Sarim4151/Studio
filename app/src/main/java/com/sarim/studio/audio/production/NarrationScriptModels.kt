package com.sarim.studio.audio.production

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class SpeakerProfile(
    val id: String = UUID.randomUUID().toString(),
    val displayName: String,
    val voiceId: String = "Kore", // Default Gemini prebuilt voice
    val providerId: String = "gemini-tts", // "gemini-tts" or "android-offline-tts"
    val languageCode: String = "en-US",
    val defaultTone: String = "Clear, natural narrator",
    val linkedCharacterRigId: String? = null,
    val isClonedVoice: Boolean = false,
    val consentVerifiedForCloning: Boolean = false,
)

@Serializable
data class PronunciationEntry(
    val term: String,
    val phoneticOverride: String,
    val caseSensitive: Boolean = false,
) {
    init {
        require(term.isNotBlank()) { "Pronunciation term cannot be blank" }
        require(phoneticOverride.isNotBlank()) { "Phonetic override cannot be blank" }
    }
}

@Serializable
data class PronunciationDictionary(
    val entries: List<PronunciationEntry> = emptyList(),
) {
    fun applyTo(text: String): String {
        var result = text
        for (entry in entries) {
            val opts = if (entry.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            val pattern = Regex("\\b${Regex.escape(entry.term)}\\b", opts)
            result = pattern.replace(result, entry.phoneticOverride)
        }
        return result
    }
}

@Serializable
data class NarrationSegment(
    val id: String = UUID.randomUUID().toString(),
    val sceneId: String,
    val orderIndex: Int,
    val speakerId: String,
    val text: String,
    val languageCode: String = "en-US",
    val toneInstruction: String = "Natural conversational",
    val emotion: String = "NEUTRAL",
    val pacingRate: Float = 1.0f,
    val pauseBeforeMs: Long = 150L,
    val pauseAfterMs: Long = 350L,
    val emphasisWords: List<String> = emptyList(),
    val approvedLock: Boolean = false,
    val revision: Int = 1,
    val cachedAudioPath: String? = null,
    val audioDurationMs: Long = 0L,
) {
    init {
        require(pacingRate.isFinite() && pacingRate in 0.5f..2.0f)
        require(pauseBeforeMs in 0L..10_000L && pauseAfterMs in 0L..10_000L)
    }
}

@Serializable
data class ScriptRevision(
    val revisionNumber: Int,
    val timestampEpochMs: Long = System.currentTimeMillis(),
    val note: String = "",
    val segmentCount: Int = 0,
)

@Serializable
data class NarrationScriptDocument(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val speakers: List<SpeakerProfile> = listOf(SpeakerProfile(id = "narrator_1", displayName = "Main Narrator")),
    val segments: List<NarrationSegment> = emptyList(),
    val pronunciationDictionary: PronunciationDictionary = PronunciationDictionary(),
    val revisions: List<ScriptRevision> = emptyList(),
)

/**
 * Stage 2 — Script & Narration Director.
 * Splits briefs/scripts into scene-linked multi-speaker narration segments,
 * supports rewrite/shorten/expand operations, and never silently alters approved segments.
 */
object NarrationScriptDirector {

    fun createFromBrief(
        title: String,
        rawText: String,
        sceneIds: List<String>,
        speakers: List<SpeakerProfile> = listOf(SpeakerProfile(id = "narrator_1", displayName = "Main Narrator")),
        languageCode: String = "en-US",
        defaultTone: String = "Clear, engaging narrator",
    ): NarrationScriptDocument {
        val safeSpeakers = speakers.ifEmpty { listOf(SpeakerProfile(id = "narrator_1", displayName = "Main Narrator")) }
        val safeSceneIds = sceneIds.ifEmpty { listOf("scene_1") }
        val lines = rawText
            .split(Regex("(?<=[.!?])\\s+|\\r?\\n+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf("Welcome to $title.") }

        val speakerByName = safeSpeakers.associateBy { it.displayName.lowercase() }
        val segments = lines.mapIndexed { idx, rawLine ->
            val colonIdx = rawLine.indexOf(':')
            val (speaker, cleanText) = if (colonIdx in 1..28) {
                val candidate = rawLine.substring(0, colonIdx).trim().lowercase()
                val matched = speakerByName[candidate]
                if (matched != null) matched to rawLine.substring(colonIdx + 1).trim()
                else safeSpeakers[idx % safeSpeakers.size] to rawLine
            } else {
                safeSpeakers[idx % safeSpeakers.size] to rawLine
            }
            val sceneId = safeSceneIds[(idx * safeSceneIds.size) / lines.size.coerceAtLeast(1)]
            val words = cleanText.split(Regex("\\s+")).filter { it.isNotBlank() }.size
            val estMs = ((words / 2.6f) * 1000f).toLong().coerceAtLeast(1200L)
            NarrationSegment(
                sceneId = sceneId,
                orderIndex = idx,
                speakerId = speaker.id,
                text = cleanText,
                languageCode = languageCode,
                toneInstruction = speaker.defaultTone.ifBlank { defaultTone },
                audioDurationMs = estMs,
            )
        }

        return NarrationScriptDocument(
            title = title,
            speakers = safeSpeakers,
            segments = segments,
            revisions = listOf(ScriptRevision(1, note = "Initial script breakdown", segmentCount = segments.size)),
        )
    }

    fun approveSegment(doc: NarrationScriptDocument, segmentId: String, locked: Boolean = true): NarrationScriptDocument =
        doc.copy(segments = doc.segments.map { if (it.id == segmentId) it.copy(approvedLock = locked) else it })

    /** Updates a segment only if unlocked (or explicitly authorized). Never silently mutates approved lines. */
    fun updateSegmentText(
        doc: NarrationScriptDocument,
        segmentId: String,
        newText: String,
        allowModifyApproved: Boolean = false,
        note: String = "Manual edit",
    ): Result<NarrationScriptDocument> = runCatching {
        val target = doc.segments.firstOrNull { it.id == segmentId }
            ?: error("Narration segment '$segmentId' not found")
        require(!target.approvedLock || allowModifyApproved) {
            "Segment '${target.id}' is approved and locked; unlock or authorize before modifying."
        }
        val nextRev = (doc.revisions.maxOfOrNull { it.revisionNumber } ?: 0) + 1
        val updated = doc.copy(
            segments = doc.segments.map { seg ->
                if (seg.id != segmentId) seg else seg.copy(
                    text = newText.trim(),
                    revision = seg.revision + 1,
                    cachedAudioPath = null, // invalidate stale audio cache on text change
                )
            },
            revisions = doc.revisions + ScriptRevision(nextRev, note = note, segmentCount = doc.segments.size),
        )
        updated
    }

    fun shortenUnlockedSegment(doc: NarrationScriptDocument, segmentId: String): Result<NarrationScriptDocument> {
        val target = doc.segments.firstOrNull { it.id == segmentId }
            ?: return Result.failure(IllegalArgumentException("Segment not found"))
        val clauses = target.text.split(Regex("[,;—-]+")).map { it.trim() }.filter { it.isNotBlank() }
        val shortened = if (clauses.size > 1) clauses.first() + "." else target.text.split(" ").take(12).joinToString(" ")
        return updateSegmentText(doc, segmentId, shortened, allowModifyApproved = false, note = "Shortened narration segment")
    }

    fun expandUnlockedSegment(doc: NarrationScriptDocument, segmentId: String, detailNote: String): Result<NarrationScriptDocument> {
        val target = doc.segments.firstOrNull { it.id == segmentId }
            ?: return Result.failure(IllegalArgumentException("Segment not found"))
        val expanded = "${target.text.trimEnd('.')} — ${detailNote.trim()}."
        return updateSegmentText(doc, segmentId, expanded, allowModifyApproved = false, note = "Expanded narration segment")
    }
}
