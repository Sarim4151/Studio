package com.sarim.studio.editor

import com.sarim.studio.model.CharacterRig
import com.sarim.studio.model.RigBone
import com.sarim.studio.model.BoneInfluence
import com.sarim.studio.model.RigKeyframe

/** Immutable, deterministic edits for per-bone rotation animation. */
object CharacterRigEditor {
    fun setRotationKeyframe(bone: RigBone, frame: Int, rotationDegrees: Float): RigBone {
        require(frame >= 0) { "Keyframe frame cannot be negative" }
        require(rotationDegrees.isFinite()) { "Rotation must be finite" }
        val key = RigKeyframe(frame, rotationDegrees)
        return bone.copy(keyframes = (bone.keyframes.filterNot { it.frame == frame } + key).sortedBy { it.frame })
    }

    fun removeRotationKeyframe(bone: RigBone, frame: Int): RigBone {
        require(frame >= 0) { "Keyframe frame cannot be negative" }
        return bone.copy(keyframes = bone.keyframes.filterNot { it.frame == frame })
    }

    fun setRestPose(bone: RigBone, length: Float, rotationDegrees: Float): RigBone {
        require(length.isFinite() && length in 0.001f..1.5f)
        require(rotationDegrees.isFinite())
        return bone.copy(length = length, restRotationDegrees = rotationDegrees)
    }

    fun addBone(rig: CharacterRig, bone: RigBone): CharacterRig {
        require(rig.bones.none { it.id == bone.id }) { "Bone ID already exists" }
        require(bone.parentId == null || rig.bones.any { it.id == bone.parentId }) { "Parent bone does not exist" }
        return rig.copy(bones = rig.bones + bone)
    }

    /** Removes a leaf bone and safely rebinds its mesh weights/artwork parts to a surviving bone. */
    fun removeBone(rig: CharacterRig, boneId: String): CharacterRig {
        require(rig.bones.size > 1) { "A rig must keep at least one bone" }
        val bone = rig.bones.firstOrNull { it.id == boneId } ?: error("Bone not found")
        require(rig.bones.none { it.parentId == boneId }) { "Remove child bones before removing this bone" }
        val remaining = rig.bones.filterNot { it.id == boneId }
        val fallbackId = bone.parentId?.takeIf { parent -> remaining.any { it.id == parent } }
            ?: remaining.first().id
        val meshes = rig.meshes.map { mesh ->
            mesh.copy(vertices = mesh.vertices.map { vertex ->
                val merged = linkedMapOf<String, Float>()
                vertex.influences.forEach { influence ->
                    val id = if (influence.boneId == boneId) fallbackId else influence.boneId
                    merged[id] = (merged[id] ?: 0f) + influence.weight
                }
                val total = merged.values.sum().coerceAtLeast(0.000001f)
                vertex.copy(influences = merged.map { (id, weight) ->
                    BoneInfluence(id, (weight / total).coerceIn(0.000001f, 1f))
                })
            })
        }
        val parts = rig.artworkParts.map { part ->
            if (part.assignedBoneId == boneId) part.copy(assignedBoneId = fallbackId) else part
        }
        return rig.copy(
            bones = remaining,
            ikConstraints = rig.ikConstraints.filterNot { it.rootBoneId == boneId || it.midBoneId == boneId },
            meshes = meshes,
            artworkParts = parts,
        )
    }
}
