package com.sarim.studio.editor

import com.sarim.studio.model.CharacterExpression
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.FacialKeyframe
import com.sarim.studio.model.LipSyncViseme
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigBoneRole
import com.sarim.studio.model.RigKeyframe
import kotlin.math.sqrt

/**
 * 2D Character Animation engine supporting human, quadruped (animals/creatures), winged creatures,
 * and robot rigs, audio-reactive lip-sync + blink keyframes, and cross-rig pose retargeting.
 */
object CharacterAnimationEngine {
    fun createQuadrupedRig(name: String = "Quadruped Creature"): CharacterRig {
        val body = RigBone(id = "body", name = "Torso", length = 0.18f, restRotationDegrees = 0f, thickness = 0.032f, role = RigBoneRole.BODY)
        val neck = RigBone(id = "neck", name = "Neck", parentId = "body", length = 0.08f, restRotationDegrees = -45f, thickness = 0.020f, role = RigBoneRole.NECK)
        val head = RigBone(id = "head", name = "Head", parentId = "neck", length = 0.07f, restRotationDegrees = 35f, thickness = 0.026f, role = RigBoneRole.HEAD)
        val tail = RigBone(id = "tail", name = "Tail", parentId = "body", length = 0.12f, restRotationDegrees = 165f, thickness = 0.012f, role = RigBoneRole.TAIL)
        val frontL = RigBone(id = "fl", name = "Front Leg L", parentId = "body", length = 0.12f, restRotationDegrees = 92f, thickness = 0.016f, role = RigBoneRole.LEFT_FRONT_UPPER)
        val frontR = RigBone(id = "fr", name = "Front Leg R", parentId = "body", length = 0.12f, restRotationDegrees = 82f, thickness = 0.016f, role = RigBoneRole.RIGHT_FRONT_UPPER)
        val hindL = RigBone(id = "hl", name = "Hind Leg L", parentId = "body", length = 0.12f, restRotationDegrees = 98f, thickness = 0.018f, role = RigBoneRole.LEFT_HIND_UPPER)
        val hindR = RigBone(id = "hr", name = "Hind Leg R", parentId = "body", length = 0.12f, restRotationDegrees = 88f, thickness = 0.018f, role = RigBoneRole.RIGHT_HIND_UPPER)
        return CharacterRig(name = name, bones = listOf(body, neck, head, tail, frontL, frontR, hindL, hindR))
    }

    fun createRobotRig(name: String = "2D Robot"): CharacterRig {
        val body = RigBone(id = "body", name = "Chassis", length = 0.15f, restRotationDegrees = -90f, thickness = 0.036f, colorArgb = 0xFF7B8FA6.toInt(), role = RigBoneRole.BODY)
        val head = RigBone(id = "head", name = "Visor Head", parentId = "body", length = 0.07f, restRotationDegrees = 0f, thickness = 0.032f, colorArgb = 0xFF83D9C4.toInt(), role = RigBoneRole.HEAD)
        val armL = RigBone(id = "arm_l", name = "Left Arm", parentId = "body", length = 0.11f, restRotationDegrees = 140f, thickness = 0.016f, colorArgb = 0xFF9FB2C9.toInt(), role = RigBoneRole.LEFT_ARM_UPPER)
        val armR = RigBone(id = "arm_r", name = "Right Arm", parentId = "body", length = 0.11f, restRotationDegrees = -140f, thickness = 0.016f, colorArgb = 0xFF9FB2C9.toInt(), role = RigBoneRole.RIGHT_ARM_UPPER)
        val legL = RigBone(id = "leg_l", name = "Left Tread", parentId = "body", length = 0.12f, restRotationDegrees = 165f, thickness = 0.020f, colorArgb = 0xFF5D7087.toInt(), role = RigBoneRole.LEFT_LEG_UPPER)
        val legR = RigBone(id = "leg_r", name = "Right Tread", parentId = "body", length = 0.12f, restRotationDegrees = -165f, thickness = 0.020f, colorArgb = 0xFF5D7087.toInt(), role = RigBoneRole.RIGHT_LEG_UPPER)
        return CharacterRig(name = name, bones = listOf(body, head, armL, armR, legL, legR))
    }

    fun createWingedCreatureRig(name: String = "Winged Creature"): CharacterRig {
        val body = RigBone(id = "body", name = "Body", length = 0.12f, restRotationDegrees = -15f, thickness = 0.024f, role = RigBoneRole.BODY)
        val head = RigBone(id = "head", name = "Head", parentId = "body", length = 0.06f, restRotationDegrees = 10f, thickness = 0.020f, role = RigBoneRole.HEAD)
        val wingL = RigBone(id = "wing_l", name = "Left Wing", parentId = "body", length = 0.16f, restRotationDegrees = -120f, thickness = 0.016f, role = RigBoneRole.LEFT_WING)
        val wingR = RigBone(id = "wing_r", name = "Right Wing", parentId = "body", length = 0.16f, restRotationDegrees = -60f, thickness = 0.016f, role = RigBoneRole.RIGHT_WING)
        val tail = RigBone(id = "tail", name = "Tail", parentId = "body", length = 0.10f, restRotationDegrees = 175f, thickness = 0.012f, role = RigBoneRole.TAIL)
        return CharacterRig(name = name, bones = listOf(body, head, wingL, wingR, tail))
    }

    /** Generates audio-reactive lip-sync mouthOpen + automatic eye-blink keyframes from interleaved stereo PCM. */
    fun applyAudioLipSync(
        rig: CharacterRig,
        interleavedStereoPcm: FloatArray,
        sampleRate: Int,
        framesPerSecond: Int,
        startFrame: Int = 0,
    ): CharacterRig {
        require(sampleRate > 0 && framesPerSecond > 0)
        if (interleavedStereoPcm.size < 2) return rig
        val samplesPerVideoFrame = (sampleRate / framesPerSecond).coerceAtLeast(1)
        val totalStereoFrames = interleavedStereoPcm.size / 2
        val videoFrameCount = (totalStereoFrames / samplesPerVideoFrame).coerceAtLeast(1)
        val generated = mutableListOf<FacialKeyframe>()
        for (vf in 0 until videoFrameCount) {
            val sStart = vf * samplesPerVideoFrame
            val sEnd = ((vf + 1) * samplesPerVideoFrame).coerceAtMost(totalStereoFrames)
            var sumSq = 0.0
            var zeroCrossings = 0
            var prevMono = 0.0
            for (s in sStart until sEnd) {
                val mono = 0.5 * (interleavedStereoPcm[s * 2] + interleavedStereoPcm[s * 2 + 1])
                sumSq += mono * mono
                if (s > sStart && ((mono >= 0.0 && prevMono < 0.0) || (mono < 0.0 && prevMono >= 0.0))) {
                    zeroCrossings++
                }
                prevMono = mono
            }
            val len = (sEnd - sStart).coerceAtLeast(1)
            val rms = sqrt(sumSq / len).toFloat()
            val zcr = zeroCrossings.toFloat() / len.toFloat()
            val mouthOpen = (rms * 3.2f).coerceIn(0f, 1f)
            val viseme = when {
                rms < 0.03f -> LipSyncViseme.X_REST
                rms < 0.08f -> LipSyncViseme.M_CLOSED
                zcr > 0.25f -> LipSyncViseme.F_TEETH
                zcr > 0.12f -> LipSyncViseme.E_WIDE
                mouthOpen > 0.55f -> LipSyncViseme.A_OPEN
                else -> LipSyncViseme.O_ROUND
            }
            val frameNum = startFrame + vf
            val blink = if (vf > 0 && vf % (framesPerSecond * 3) in 0..2) 1f else 0f
            val expr = if (mouthOpen > 0.18f) CharacterExpression.SPEAKING else CharacterExpression.NEUTRAL
            generated += FacialKeyframe(frame = frameNum, mouthOpen = mouthOpen, eyeBlink = blink, expression = expr, viseme = viseme)
        }
        return rig.copy(facialKeyframes = generated)
    }

    /** Retargets bone rotation keyframes from sourceRig onto targetRig by matching RigBoneRole. */
    fun retargetPose(sourceRig: CharacterRig, targetRig: CharacterRig): CharacterRig {
        val sourceByRole = sourceRig.bones
            .filter { it.role != RigBoneRole.OTHER && it.keyframes.isNotEmpty() }
            .associateBy { it.role }
        val updatedBones = targetRig.bones.map { bone ->
            val match = sourceByRole[bone.role]
            if (match == null) bone
            else bone.copy(keyframes = match.keyframes.map { RigKeyframe(it.frame, it.rotationDegrees) })
        }
        return targetRig.copy(bones = updatedBones)
    }

    /** Creates KinetiFrame-inspired 4-view sample actor Tavi with semantic limb roles & expressions. */
    fun createTaviRig(name: String = "Tavi"): CharacterRig {
        val body = RigBone(name = "Body", length = 0.16f, restRotationDegrees = 0f, thickness = 0.044f, colorArgb = 0xFF7B61FF.toInt(), role = RigBoneRole.BODY)
        val neck = RigBone(name = "Neck", parentId = body.id, length = 0.035f, restRotationDegrees = 0f, thickness = 0.022f, colorArgb = 0xFFFFD6BA.toInt(), role = RigBoneRole.NECK)
        val head = RigBone(name = "Head", parentId = neck.id, length = 0.095f, restRotationDegrees = 0f, thickness = 0.056f, colorArgb = 0xFFFFD6BA.toInt(), role = RigBoneRole.HEAD)
        val lArmU = RigBone(name = "Left Upper Arm", parentId = body.id, length = 0.095f, restRotationDegrees = -135f, thickness = 0.020f, colorArgb = 0xFF9F8CFF.toInt(), role = RigBoneRole.LEFT_ARM_UPPER)
        val lArmL = RigBone(name = "Left Forearm", parentId = lArmU.id, length = 0.085f, restRotationDegrees = 20f, thickness = 0.017f, colorArgb = 0xFFFFD6BA.toInt(), role = RigBoneRole.LEFT_ARM_LOWER)
        val rArmU = RigBone(name = "Right Upper Arm", parentId = body.id, length = 0.095f, restRotationDegrees = 135f, thickness = 0.020f, colorArgb = 0xFF9F8CFF.toInt(), role = RigBoneRole.RIGHT_ARM_UPPER)
        val rArmL = RigBone(name = "Right Forearm", parentId = rArmU.id, length = 0.085f, restRotationDegrees = -20f, thickness = 0.017f, colorArgb = 0xFFFFD6BA.toInt(), role = RigBoneRole.RIGHT_ARM_LOWER)
        val lLegU = RigBone(name = "Left Thigh", parentId = body.id, length = 0.105f, restRotationDegrees = -165f, thickness = 0.024f, colorArgb = 0xFF2E3454.toInt(), role = RigBoneRole.LEFT_LEG_UPPER)
        val lLegL = RigBone(name = "Left Shin", parentId = lLegU.id, length = 0.095f, restRotationDegrees = 8f, thickness = 0.020f, colorArgb = 0xFF2E3454.toInt(), role = RigBoneRole.LEFT_LEG_LOWER)
        val rLegU = RigBone(name = "Right Thigh", parentId = body.id, length = 0.105f, restRotationDegrees = 165f, thickness = 0.024f, colorArgb = 0xFF2E3454.toInt(), role = RigBoneRole.RIGHT_LEG_UPPER)
        val rLegL = RigBone(name = "Right Shin", parentId = rLegU.id, length = 0.095f, restRotationDegrees = -8f, thickness = 0.020f, colorArgb = 0xFF2E3454.toInt(), role = RigBoneRole.RIGHT_LEG_LOWER)
        return CharacterRig(
            name = name,
            bones = listOf(body, neck, head, lArmU, lArmL, rArmU, rArmL, lLegU, lLegL, rLegU, rLegL),
            activeView = com.donnclab.kinetiframe.core.actor.rigging.ActorView.THREE_QUARTER,
            facialKeyframes = listOf(
                com.sarim.studio.model.FacialKeyframe(0, mouthOpen = 0.25f, expression = com.sarim.studio.model.CharacterExpression.HAPPY, viseme = com.sarim.studio.model.LipSyncViseme.E_WIDE),
            ),
        )
    }
}
