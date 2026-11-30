package com.sarim.studio.editor

import com.donnclab.kinetiframe.core.actor.artwork.ArtworkSkin
import com.donnclab.kinetiframe.core.actor.artwork.SkinAffine
import com.donnclab.kinetiframe.core.actor.artwork.SkinBone
import com.donnclab.kinetiframe.core.actor.artwork.SkinGrid
import com.donnclab.kinetiframe.core.actor.artwork.SkinMesh
import com.donnclab.kinetiframe.core.actor.artwork.SkinSourceSize
import com.donnclab.kinetiframe.core.actor.artwork.SkinVertex
import com.donnclab.kinetiframe.core.actor.motion.PerformancePlayback
import com.donnclab.kinetiframe.core.actor.motion.PerformanceTiming
import com.donnclab.kinetiframe.core.actor.rigging.ActorView
import com.donnclab.kinetiframe.core.geometry.Point2
import com.donnclab.kinetiframe.engine.rigging.motion.PerformanceClock
import com.donnclab.kinetiframe.engine.math.Fabrik
import com.donnclab.kinetiframe.engine.rigging.math.BendLimits
import com.donnclab.kinetiframe.engine.rigging.math.BendSide
import com.donnclab.kinetiframe.engine.rigging.math.SkinDeformation
import com.donnclab.kinetiframe.engine.rigging.math.TwoBoneIk
import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.ActorViewKeyframe
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RootMotionKeyframe
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigBoneRole
import com.sarim.studio.model.RigKeyframe
import com.sarim.studio.render.CharacterRigSampler
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Modular bridge integrating KinetiFrame's Apache-2.0 `:kinetiframe-engine`
 * (TwoBoneIk, Fabrik multi-bone IK, and dual-quaternion SkinDeformation)
 * with Studio's CharacterRig and AI Director.
 */
object KinetiFrameRigBridge {

    /** Computes world start/end positions and world angle (deg) for every bone at [frame]. */
    fun computeBoneWorldJoints(
        rig: CharacterRig,
        frame: Float = 0f,
    ): Map<String, Pair<Point2, Point2>> {
        val byId = rig.bones.associateBy { it.id }
        val result = mutableMapOf<String, Pair<Point2, Point2>>()
        val worldAngles = mutableMapOf<String, Float>()

        fun visit(bone: RigBone) {
            if (bone.id in result) return
            val parentId = bone.parentId
            val (start, parentAngle) = if (parentId != null && parentId in byId) {
                visit(byId.getValue(parentId))
                val parentEnd = result.getValue(parentId).second
                val pAngle = worldAngles.getValue(parentId)
                parentEnd to pAngle
            } else {
                Point2(rig.rootX, rig.rootY) to 0f
            }
            val localAngle = CharacterRigSampler.rotationAt(bone, frame)
            val worldAngle = parentAngle + localAngle
            val rad = worldAngle * (PI / 180.0)
            val len = bone.length * rig.scale
            val end = Point2(
                start.x + sin(rad).toFloat() * len,
                start.y - cos(rad).toFloat() * len,
            )
            worldAngles[bone.id] = worldAngle
            result[bone.id] = start to end
        }

        rig.bones.forEach(::visit)
        return result
    }

    /**
     * Solves IK for the chain ending at [endBoneId] toward normalized target ([targetX], [targetY])
     * using KinetiFrame's [TwoBoneIk] (for 2-bone limbs) or [Fabrik] (for 3+ bone chains),
     * writing sorted [RigKeyframe]s at [frame].
     */
    fun solveChainIkAtFrame(
        rig: CharacterRig,
        endBoneId: String,
        targetX: Float,
        targetY: Float,
        frame: Int,
        chainLength: Int = 2,
        bendSide: BendSide = BendSide.POSITIVE,
        limits: BendLimits = BendLimits.Default,
    ): CharacterRig {
        val byId = rig.bones.associateBy { it.id }
        if (endBoneId !in byId) return rig

        val chain = mutableListOf<RigBone>()
        var cursor: RigBone? = byId[endBoneId]
        while (cursor != null && chain.size < chainLength.coerceAtLeast(2)) {
            chain.add(cursor)
            cursor = cursor.parentId?.let { byId[it] }
        }
        if (chain.size < 2) return rig
        chain.reverse() // root-to-tip order

        val worldJoints = computeBoneWorldJoints(rig, frame.toFloat())
        val jointPoints = mutableListOf<Point2>()
        jointPoints.add(worldJoints.getValue(chain.first().id).first)
        chain.forEach { jointPoints.add(worldJoints.getValue(it.id).second) }

        val target = Point2(targetX, targetY)
        val solvedPoints = runCatching {
            if (chain.size == 2) {
                TwoBoneIk.solve(jointPoints, target, bendSide, limits)
            } else {
                Fabrik.solve(jointPoints, target)
            }
        }.getOrElse { return rig }

        // Convert solved joint positions back into parent-relative local rotations.
        val rootParentId = chain.first().parentId
        var parentWorldAngle = if (rootParentId != null && rootParentId in worldJoints) {
            val (pStart, pEnd) = worldJoints.getValue(rootParentId)
            vectorToWorldDegrees(pEnd.x - pStart.x, pEnd.y - pStart.y)
        } else 0f

        val updatedRotations = mutableMapOf<String, Float>()
        chain.forEachIndexed { idx, bone ->
            val a = solvedPoints[idx]
            val b = solvedPoints[idx + 1]
            val worldDeg = vectorToWorldDegrees(b.x - a.x, b.y - a.y)
            val localDeg = normalizeDegrees(worldDeg - parentWorldAngle)
            updatedRotations[bone.id] = localDeg
            parentWorldAngle = worldDeg
        }

        val updatedBones = rig.bones.map { bone ->
            val newRot = updatedRotations[bone.id] ?: return@map bone
            val nextKeys = (bone.keyframes.filterNot { it.frame == frame } + RigKeyframe(frame, newRot))
                .sortedBy { it.frame }
            bone.copy(keyframes = nextKeys)
        }
        return rig.copy(bones = updatedBones)
    }

    /**
     * Automatically generates KinetiFrame IK gesture, reach, and wing/tail motion keyframes
     * across [totalFrames] for AI-directed characters, with zero manual keyframing required.
     */
    fun applyAutomaticAiGesturePose(
        rig: CharacterRig,
        totalFrames: Int,
        fps: Int = 24,
        energeticMotion: Boolean = true,
    ): CharacterRig {
        if (totalFrames < 4) return rig
        var current = rig
        val step = (fps / 2).coerceAtLeast(6)
        val frames = (0 until totalFrames step step).toList() + listOf((totalFrames - 1).coerceAtLeast(1))

        val rightHand = rig.bones.firstOrNull { it.role == RigBoneRole.RIGHT_ARM_LOWER }
            ?: rig.bones.firstOrNull { it.role == RigBoneRole.RIGHT_ARM_UPPER && it.parentId != null }
        val leftHand = rig.bones.firstOrNull { it.role == RigBoneRole.LEFT_ARM_LOWER }
            ?: rig.bones.firstOrNull { it.role == RigBoneRole.LEFT_ARM_UPPER && it.parentId != null }
        val rightWing = rig.bones.firstOrNull { it.role == RigBoneRole.RIGHT_WING }
        val leftWing = rig.bones.firstOrNull { it.role == RigBoneRole.LEFT_WING }

        frames.distinct().forEachIndexed { idx, f ->
            val phase = idx * 0.85
            if (rightHand != null) {
                val reachX = current.rootX + (if (energeticMotion) 0.14f else 0.10f) + 0.04f * cos(phase).toFloat()
                val reachY = current.rootY - 0.14f + 0.05f * sin(phase).toFloat()
                current = solveChainIkAtFrame(current, rightHand.id, reachX, reachY, f, chainLength = 2, bendSide = BendSide.POSITIVE)
            }
            if (leftHand != null) {
                val reachX = current.rootX - 0.11f - 0.025f * sin(phase).toFloat()
                val reachY = current.rootY - 0.06f + 0.03f * cos(phase).toFloat()
                current = solveChainIkAtFrame(current, leftHand.id, reachX, reachY, f, chainLength = 2, bendSide = BendSide.NEGATIVE)
            }
            // If the rig has a wing + body parent chain, drive smooth wing-tip IK arcs.
            if (rightWing != null && rightWing.parentId != null) {
                val wingX = current.rootX + 0.18f
                val wingY = current.rootY - 0.08f + 0.09f * sin(phase * 1.4).toFloat()
                current = solveChainIkAtFrame(current, rightWing.id, wingX, wingY, f, chainLength = 2, bendSide = BendSide.POSITIVE)
            }
            if (leftWing != null && leftWing.parentId != null) {
                val wingX = current.rootX - 0.18f
                val wingY = current.rootY - 0.08f + 0.09f * sin(phase * 1.4).toFloat()
                current = solveChainIkAtFrame(current, leftWing.id, wingX, wingY, f, chainLength = 2, bendSide = BendSide.NEGATIVE)
            }
        }
        return current
    }

    /**
     * Bridges Studio's [CharacterMesh] to KinetiFrame's dual-quaternion [SkinDeformation.deform],
     * returning deformed normalized vertex coordinates `[x0, y0, x1, y1, ...]`.
     */
    fun deformCharacterMeshWithKinetiFrame(
        rig: CharacterRig,
        mesh: CharacterMesh,
        frame: Float,
    ): FloatArray {
        if (mesh.vertices.isEmpty()) return FloatArray(0)
        val restJoints = computeBoneWorldJoints(rig, 0f)
        val posedJoints = computeBoneWorldJoints(rig, frame)

        fun toAffine(start: Point2, end: Point2): SkinAffine {
            val dx = end.x - start.x
            val dy = end.y - start.y
            val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1e-4f)
            val ux = dx / len
            val uy = dy / len
            return SkinAffine(
                xRow = Point2(ux, -uy),
                yRow = Point2(uy, ux),
                origin = start,
            )
        }

        val distinctBoneIds = mesh.vertices.flatMap { v -> v.influences.map { it.boneId } }.distinct()
        if (distinctBoneIds.isEmpty()) {
            return FloatArray(mesh.vertices.size * 2).also { out ->
                mesh.vertices.forEachIndexed { i, v ->
                    out[i * 2] = v.x
                    out[i * 2 + 1] = v.y
                }
            }
        }

        val boneIndex = distinctBoneIds.withIndex().associate { it.value to it.index }
        val skinBones = distinctBoneIds.map { boneId ->
            val (rs, re) = restJoints[boneId] ?: (Point2.Zero to Point2(0f, -0.1f))
            SkinBone(boneId = boneId, bindWorld = toAffine(rs, re))
        }
        val skinVertices = mesh.vertices.map { v ->
            val weights = FloatArray(distinctBoneIds.size)
            v.influences.forEach { inf ->
                val idx = boneIndex[inf.boneId] ?: return@forEach
                weights[idx] += inf.weight
            }
            val sum = weights.sum()
            if (sum > 1e-6f) {
                for (i in weights.indices) weights[i] /= sum
            } else {
                weights[0] = 1f
            }
            SkinVertex(x = v.x, y = v.y, weights = weights.toList())
        }
        val artworkSkin = ArtworkSkin(
            source = SkinSourceSize(1, 1),
            grid = SkinGrid(1, 1),
            mesh = SkinMesh(bones = skinBones, vertices = skinVertices),
        )
        val worldMap = distinctBoneIds.associateWith { boneId ->
            val (ps, pe) = posedJoints[boneId] ?: (Point2.Zero to Point2(0f, -0.1f))
            toAffine(ps, pe)
        }
        return SkinDeformation.deform(artworkSkin, worldMap)
    }

    private fun vectorToWorldDegrees(dx: Float, dy: Float): Float {
        return (atan2(dx.toDouble(), (-dy).toDouble()) * (180.0 / PI)).toFloat()
    }

    private fun normalizeDegrees(deg: Float): Float {
        var d = deg % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    enum class RootMotionPresetKind {
        PRESENT_BOUNCE,
        WALK_ACROSS,
        WAVE_GREET,
        JUMP_ARC,
        HOVER_FLOAT,
    }

    data class SampledCharacterPose(
        val rootX: Float,
        val rootY: Float,
        val scale: Float,
        val view: ActorView,
    )

    /** Interpolates rootX, rootY, scale, and ActorView at [frame] from rig keyframes. */
    fun sampleCharacterPoseAt(rig: CharacterRig, frame: Float): SampledCharacterPose {
        val view = rig.viewKeyframes.lastOrNull { it.frame <= frame }?.view ?: rig.activeView
        val keys = rig.rootMotionKeyframes
        if (keys.isEmpty()) return SampledCharacterPose(rig.rootX, rig.rootY, rig.scale, view)
        val before = keys.lastOrNull { it.frame <= frame }
        val after = keys.firstOrNull { it.frame >= frame }
        if (before == null) return SampledCharacterPose(after!!.rootX, after.rootY, after.scale, view)
        if (after == null || before.frame == after.frame) {
            return SampledCharacterPose(before.rootX, before.rootY, before.scale, view)
        }
        val t = ((frame - before.frame) / (after.frame - before.frame)).coerceIn(0f, 1f)
        return SampledCharacterPose(
            rootX = before.rootX + (after.rootX - before.rootX) * t,
            rootY = before.rootY + (after.rootY - before.rootY) * t,
            scale = before.scale + (after.scale - before.scale) * t,
            view = view,
        )
    }

    fun switchActorViewAtFrame(rig: CharacterRig, frame: Int, view: ActorView): CharacterRig {
        val nextKeys = (rig.viewKeyframes.filterNot { it.frame == frame } + ActorViewKeyframe(frame, view))
            .sortedBy { it.frame }
        return rig.copy(activeView = if (frame == 0) view else rig.activeView, viewKeyframes = nextKeys)
    }

    /**
     * Generates deterministic root-motion and rotation keyframes using KinetiFrame's [PerformanceClock].
     */
    fun applyPresetRootMotionProgram(
        rig: CharacterRig,
        preset: RootMotionPresetKind,
        totalFrames: Int,
        fps: Int = 24,
        playback: PerformancePlayback = PerformancePlayback.LOOP,
    ): CharacterRig {
        if (totalFrames < 4) return rig
        val cycleMicros = 2_000_000L
        val timing = PerformanceTiming(durationMicros = cycleMicros, playback = playback)
        val step = (fps / 4).coerceAtLeast(3)
        val frames = (0 until totalFrames step step).toList() + listOf((totalFrames - 1).coerceAtLeast(1))
        val rootKeys = frames.distinct().map { f ->
            val rawMicros = (f.toLong() * 1_000_000L) / fps.coerceAtLeast(1)
            val normMicros = PerformanceClock.normalize(timing, rawMicros)
            val phase = (normMicros.toDouble() / cycleMicros.toDouble()) * 2.0 * PI
            when (preset) {
                RootMotionPresetKind.PRESENT_BOUNCE -> RootMotionKeyframe(
                    frame = f,
                    rootX = rig.rootX + 0.015f * sin(phase).toFloat(),
                    rootY = rig.rootY - kotlin.math.abs(sin(phase)).toFloat() * 0.018f,
                    scale = rig.scale,
                )
                RootMotionPresetKind.WALK_ACROSS -> {
                    val progress = f.toFloat() / totalFrames.coerceAtLeast(1)
                    RootMotionKeyframe(
                        frame = f,
                        rootX = (rig.rootX - 0.12f + progress * 0.28f).coerceIn(0.1f, 0.9f),
                        rootY = rig.rootY - kotlin.math.abs(sin(phase * 2.0)).toFloat() * 0.016f,
                        scale = rig.scale,
                    )
                }
                RootMotionPresetKind.WAVE_GREET -> RootMotionKeyframe(
                    frame = f,
                    rootX = rig.rootX,
                    rootY = rig.rootY - 0.012f * (0.5f + 0.5f * sin(phase).toFloat()),
                    scale = rig.scale,
                )
                RootMotionPresetKind.JUMP_ARC -> RootMotionKeyframe(
                    frame = f,
                    rootX = rig.rootX + 0.04f * sin(phase * 0.5).toFloat(),
                    rootY = rig.rootY - kotlin.math.abs(sin(phase)).toFloat() * 0.08f,
                    scale = rig.scale,
                )
                RootMotionPresetKind.HOVER_FLOAT -> RootMotionKeyframe(
                    frame = f,
                    rootX = rig.rootX + 0.025f * cos(phase).toFloat(),
                    rootY = rig.rootY + 0.03f * sin(phase).toFloat(),
                    scale = rig.scale,
                )
            }
        }
        return rig.copy(rootMotionKeyframes = rootKeys.sortedBy { it.frame })
    }

    /**
     * Records a live finger-performance sample at [frame]: if [endBoneId] is provided, solves IK
     * for that limb; otherwise records root-motion trajectory directly from the user's touch.
     */
    fun recordFingerPerformanceSample(
        rig: CharacterRig,
        frame: Int,
        targetX: Float,
        targetY: Float,
        endBoneId: String? = null,
    ): CharacterRig {
        val safeFrame = frame.coerceAtLeast(0)
        if (endBoneId != null) {
            return solveChainIkAtFrame(rig, endBoneId, targetX, targetY, safeFrame)
        }
        val nextRootKeys = (rig.rootMotionKeyframes.filterNot { it.frame == safeFrame } +
            RootMotionKeyframe(safeFrame, targetX.coerceIn(0.05f, 0.95f), targetY.coerceIn(0.1f, 0.95f), rig.scale))
            .sortedBy { it.frame }
        return rig.copy(rootMotionKeyframes = nextRootKeys)
    }
}
