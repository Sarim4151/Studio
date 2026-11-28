package com.sarim.studio.render

import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.PI

data class SkinnedPoint(val x: Float, val y: Float)

private data class BonePoseTransform(
    val restStartX: Float,
    val restStartY: Float,
    val restAngle: Float,
    val currentStartX: Float,
    val currentStartY: Float,
    val currentAngle: Float,
)

/**
 * CPU linear-blend skinning. Vertices are stored in normalized composition coordinates;
 * each influence maps the vertex from a bone's bind transform into its sampled pose.
 */
object CharacterMeshSkinner {
    fun skin(
        mesh: CharacterMesh,
        rig: CharacterRig,
        frame: Float,
        width: Int,
        height: Int,
        ikTargetOverride: Pair<Float, Float>? = null,
    ): List<SkinnedPoint> {
        if (width <= 0 || height <= 0) return emptyList()
        val transforms = poseTransforms(rig, frame, width, height, ikTargetOverride)
        return mesh.vertices.map { vertex ->
            val px = vertex.x * width
            val py = vertex.y * height
            val total = vertex.influences.sumOf { it.weight.toDouble() }.toFloat()
            var x = 0f
            var y = 0f
            vertex.influences.forEach { influence ->
                val transform = transforms.getValue(influence.boneId)
                val dx = px - transform.restStartX
                val dy = py - transform.restStartY
                val rest = transform.restAngle * (PI / 180.0)
                val c0 = cos(rest).toFloat()
                val s0 = sin(rest).toFloat()
                val localX = c0 * dx + s0 * dy
                val localY = -s0 * dx + c0 * dy
                val current = transform.currentAngle * (PI / 180.0)
                val c1 = cos(current).toFloat()
                val s1 = sin(current).toFloat()
                val movedX = transform.currentStartX + c1 * localX - s1 * localY
                val movedY = transform.currentStartY + s1 * localX + c1 * localY
                val weight = influence.weight / total
                x += movedX * weight
                y += movedY * weight
            }
            SkinnedPoint(x / width, y / height)
        }
    }

    private fun poseTransforms(
        rig: CharacterRig,
        frame: Float,
        width: Int,
        height: Int,
        ikTargetOverride: Pair<Float, Float>?,
    ): Map<String, BonePoseTransform> {
        val children = rig.bones.groupBy { it.parentId }
        val constraintsByRoot = rig.ikConstraints.filter { it.enabled }.associateBy { it.rootBoneId }
        val constraintsByMid = rig.ikConstraints.filter { it.enabled }.associateBy { it.midBoneId }
        val solvedMid = mutableMapOf<String, Float>()
        val result = mutableMapOf<String, BonePoseTransform>()

        fun visit(parentId: String?, restX: Float, restY: Float, restParentAngle: Float,
                  currentX: Float, currentY: Float, currentParentAngle: Float) {
            children[parentId].orEmpty().forEach { bone ->
                val restAngle = restParentAngle + bone.restRotationDegrees
                val constraint = constraintsByRoot[bone.id]
                val currentLocal = when {
                    constraint != null -> {
                        val mid = rig.bones.first { it.id == constraint.midBoneId }
                        val targetX = ikTargetOverride?.first ?: constraint.targetX
                        val targetY = ikTargetOverride?.second ?: constraint.targetY
                        val solved = TwoBoneIkSolver.solve(
                            bone.length * rig.scale * height,
                            mid.length * rig.scale * height,
                            targetX * width - currentX,
                            targetY * height - currentY,
                            currentParentAngle,
                            constraint.bendDirection,
                        )
                        solvedMid[constraint.id] = solved.midLocalRotationDegrees
                        solved.rootLocalRotationDegrees
                    }
                    constraintsByMid[bone.id] != null ->
                        solvedMid[constraintsByMid.getValue(bone.id).id]
                            ?: CharacterRigSampler.rotationAt(bone, frame)
                    else -> CharacterRigSampler.rotationAt(bone, frame)
                }
                val currentAngle = currentParentAngle + currentLocal
                result[bone.id] = BonePoseTransform(
                    restX, restY, restAngle, currentX, currentY, currentAngle,
                )
                val length = bone.length * rig.scale * height
                val restRadians = restAngle * (PI / 180.0)
                val currentRadians = currentAngle * (PI / 180.0)
                val restEndX = restX + sin(restRadians).toFloat() * length
                val restEndY = restY - cos(restRadians).toFloat() * length
                val currentEndX = currentX + sin(currentRadians).toFloat() * length
                val currentEndY = currentY - cos(currentRadians).toFloat() * length
                visit(bone.id, restEndX, restEndY, restAngle,
                    currentEndX, currentEndY, currentAngle)
            }
        }

        visit(null, rig.rootX * width, rig.rootY * height, 0f,
            rig.rootX * width, rig.rootY * height, 0f)
        return result
    }
}

/** Creates a small, editable example skin for the starter humanoid's right arm. */
object CharacterMeshFactory {
    fun rightArmMesh(rig: CharacterRig, width: Int, height: Int): CharacterMesh? {
        if (width <= 0 || height <= 0) return null
        val upper = rig.bones.firstOrNull { it.id == "upper_arm_r" } ?: return null
        val forearm = rig.bones.firstOrNull { it.id == "forearm_r" && it.parentId == upper.id } ?: return null
        val torso = rig.bones.firstOrNull { it.id == upper.parentId } ?: return null

        val restEnds = mutableMapOf<String, Triple<Float, Float, Float>>()
        val starts = mutableMapOf<String, Pair<Float, Float>>()
        fun build(bone: RigBone, sx: Float, sy: Float, parentAngle: Float) {
            val angle = parentAngle + bone.restRotationDegrees
            starts[bone.id] = sx to sy
            val radians = angle * (PI / 180.0)
            val length = bone.length * rig.scale * height
            val ex = sx + sin(radians).toFloat() * length
            val ey = sy - cos(radians).toFloat() * length
            restEnds[bone.id] = Triple(ex, ey, angle)
            rig.bones.filter { it.parentId == bone.id }.forEach { child -> build(child, ex, ey, angle) }
        }
        build(torso, rig.rootX * width, rig.rootY * height, 0f)
        val (sx, sy) = starts[upper.id] ?: return null
        val upperEnd = restEnds[upper.id] ?: return null
        val elbowX = upperEnd.first
        val elbowY = upperEnd.second
        val upperAngle = upperEnd.third
        val foreEnd = restEnds[forearm.id] ?: return null
        val wristX = foreEnd.first
        val wristY = foreEnd.second
        val foreAngle = foreEnd.third

        fun side(x: Float, y: Float, angle: Float, halfWidth: Float, sign: Float): Pair<Float, Float> {
            val radians = angle * (PI / 180.0)
            return (x + cos(radians).toFloat() * halfWidth * sign) to
                (y + sin(radians).toFloat() * halfWidth * sign)
        }
        val upperHalf = upper.thickness * rig.scale * height * 0.55f
        val foreHalf = forearm.thickness * rig.scale * height * 0.55f
        val positions = listOf(
            side(sx, sy, upper.restRotationDegrees, upperHalf, -1f),
            side(sx, sy, upper.restRotationDegrees, upperHalf, 1f),
            side(elbowX, elbowY, upperAngle, upperHalf, -1f),
            side(elbowX, elbowY, upperAngle, upperHalf, 1f),
            side(elbowX, elbowY, foreAngle, foreHalf, -1f),
            side(elbowX, elbowY, foreAngle, foreHalf, 1f),
            side(wristX, wristY, foreAngle, foreHalf, -1f),
            side(wristX, wristY, foreAngle, foreHalf, 1f),
        )
        val vertices = positions.mapIndexed { index, point ->
            val influences = when (index) {
                0, 1 -> listOf(com.sarim.studio.model.BoneInfluence(upper.id, 1f))
                2, 3, 4, 5 -> listOf(
                    com.sarim.studio.model.BoneInfluence(upper.id, 0.5f),
                    com.sarim.studio.model.BoneInfluence(forearm.id, 0.5f),
                )
                else -> listOf(com.sarim.studio.model.BoneInfluence(forearm.id, 1f))
            }
            com.sarim.studio.model.CharacterMeshVertex(point.first / width, point.second / height, influences)
        }
        return CharacterMesh(
            name = "Right Arm Skin",
            vertices = vertices,
            triangleIndices = listOf(0, 1, 2, 1, 3, 2, 4, 5, 6, 5, 7, 6),
            colorArgb = 0xFFB78C70.toInt(),
        )
    }
}
