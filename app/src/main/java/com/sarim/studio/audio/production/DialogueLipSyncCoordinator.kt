package com.sarim.studio.audio.production

import com.sarim.studio.model.CharacterExpression
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.FacialKeyframe
import com.sarim.studio.model.LipSyncViseme
import com.sarim.studio.model.StudioScene

/**
 * Stage 7 — Multi-Speaker Dialogue & Lip-Sync Coordinator.
 * Extracts phoneme/viseme timings from narration text, routes dialogue turns to each speaker's
 * linked CharacterRig, maps facial expressions, supports retiming on audio changes,
 * and preserves manual lip-sync corrections.
 */
object DialogueLipSyncCoordinator {

    fun textToVisemeSequence(text: String): List<LipSyncViseme> {
        val clean = text.lowercase()
        val out = mutableListOf<LipSyncViseme>()
        for (ch in clean) {
            val v = when (ch) {
                'a', 'h' -> LipSyncViseme.A_OPEN
                'e', 'i', 'y' -> LipSyncViseme.E_WIDE
                'o', 'u', 'w' -> LipSyncViseme.O_ROUND
                'm', 'b', 'p' -> LipSyncViseme.M_CLOSED
                'f', 'v' -> LipSyncViseme.F_TEETH
                ' ', '.', ',', '!', '?' -> LipSyncViseme.X_REST
                else -> continue
            }
            if (out.lastOrNull() != v) out += v
        }
        return out.ifEmpty { listOf(LipSyncViseme.X_REST) }
    }

    fun mapEmotionToExpression(emotion: String): CharacterExpression = when (emotion.uppercase()) {
        "HAPPY", "EXCITED", "JOY" -> CharacterExpression.HAPPY
        "SURPRISED", "SHOCKED" -> CharacterExpression.SURPRISED
        "FOCUSED", "SERIOUS", "THINKING" -> CharacterExpression.FOCUSED
        "NEUTRAL" -> CharacterExpression.SPEAKING
        else -> CharacterExpression.SPEAKING
    }

    /**
     * Generates FacialKeyframes for one narration segment starting at [startFrame],
     * preserving any user-corrected manual frames in [manualOverrideFrames].
     */
    fun applySegmentLipSync(
        rig: CharacterRig,
        segment: NarrationSegment,
        startFrame: Int,
        fps: Int,
        manualOverrideFrames: Set<Int> = emptySet(),
    ): CharacterRig {
        val safeFps = fps.coerceAtLeast(1)
        val durationFrames = ((segment.audioDurationMs.coerceAtLeast(300L) / 1000f) * safeFps).toInt().coerceAtLeast(4)
        val visemes = textToVisemeSequence(segment.text)
        val expression = mapEmotionToExpression(segment.emotion)

        val generated = mutableListOf<FacialKeyframe>()
        for (i in 0 until durationFrames step 2) {
            val frame = startFrame + i
            if (frame in manualOverrideFrames) continue
            val vIdx = ((i.toFloat() / durationFrames) * visemes.size).toInt().coerceIn(0, visemes.lastIndex)
            val viseme = visemes[vIdx]
            val mouth = when (viseme) {
                LipSyncViseme.X_REST, LipSyncViseme.M_CLOSED -> 0.05f
                LipSyncViseme.F_TEETH -> 0.25f
                LipSyncViseme.E_WIDE -> 0.55f
                LipSyncViseme.O_ROUND -> 0.65f
                LipSyncViseme.A_OPEN -> 0.85f
            }
            val blink = if (frame > 0 && frame % (safeFps * 3) == 0) 1f else 0f
            generated += FacialKeyframe(frame = frame, mouthOpen = mouth, eyeBlink = blink, expression = expression, viseme = viseme)
        }
        // Rest mouth cleanly at segment end
        val endFrame = startFrame + durationFrames
        if (endFrame !in manualOverrideFrames) {
            generated += FacialKeyframe(frame = endFrame, mouthOpen = 0f, eyeBlink = 0f, expression = CharacterExpression.NEUTRAL, viseme = LipSyncViseme.X_REST)
        }

        val generatedFrames = generated.map { it.frame }.toSet()
        val preserved = rig.facialKeyframes.filter { it.frame in manualOverrideFrames || it.frame !in generatedFrames }
        return rig.copy(facialKeyframes = (preserved + generated).sortedBy { it.frame })
    }

    /** Routes multi-speaker dialogue turns in [document] to their corresponding CharacterRigs in [scene]. */
    fun synchronizeDialogueTurns(
        scene: StudioScene,
        document: NarrationScriptDocument,
        fps: Int,
        manualOverridesByRigId: Map<String, Set<Int>> = emptyMap(),
    ): StudioScene {
        if (scene.characterRigs.isEmpty()) return scene
        val speakersById = document.speakers.associateBy { it.id }
        val sceneSegments = document.segments.filter { it.sceneId == scene.id }
            .ifEmpty { document.segments }
        val safeFps = fps.coerceAtLeast(1)

        var updatedRigs = scene.characterRigs
        var cursorMs = 0L
        for (seg in sceneSegments) {
            cursorMs += seg.pauseBeforeMs
            val startFrame = ((cursorMs / 1000f) * safeFps).toInt().coerceAtLeast(0)
            val speaker = speakersById[seg.speakerId]
            val targetRigId = speaker?.linkedCharacterRigId ?: updatedRigs.first().id
            updatedRigs = updatedRigs.map { rig ->
                if (rig.id != targetRigId) rig
                else applySegmentLipSync(rig, seg, startFrame, safeFps, manualOverridesByRigId[rig.id].orEmpty())
            }
            cursorMs += seg.audioDurationMs.coerceAtLeast(300L) + seg.pauseAfterMs
        }
        return scene.copy(characterRigs = updatedRigs)
    }

    /** Retimes all facial keyframes on [rig] when an audio clip is shifted by [deltaFrames]. */
    fun retimeLipSync(rig: CharacterRig, deltaFrames: Int): CharacterRig =
        rig.copy(
            facialKeyframes = rig.facialKeyframes
                .map { kf -> kf.copy(frame = (kf.frame + deltaFrames).coerceAtLeast(0)) }
                .distinctBy { it.frame }
                .sortedBy { it.frame },
        )
}
