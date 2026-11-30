package com.sarim.studio.model

import com.donnclab.kinetiframe.core.actor.rigging.ActorView
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class RigKeyframe(val frame: Int, val rotationDegrees: Float) {
    init { require(frame >= 0); require(rotationDegrees.isFinite()) }
}

@Serializable
enum class RigBoneRole {
    OTHER, BODY, HEAD, NECK,
    LEFT_ARM_UPPER, LEFT_ARM_LOWER, RIGHT_ARM_UPPER, RIGHT_ARM_LOWER,
    LEFT_LEG_UPPER, LEFT_LEG_LOWER, RIGHT_LEG_UPPER, RIGHT_LEG_LOWER,
    LEFT_FRONT_UPPER, LEFT_FRONT_LOWER, RIGHT_FRONT_UPPER, RIGHT_FRONT_LOWER,
    LEFT_HIND_UPPER, LEFT_HIND_LOWER, RIGHT_HIND_UPPER, RIGHT_HIND_LOWER,
    TAIL, LEFT_WING, RIGHT_WING,
}

@Serializable
data class RigBone(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val parentId: String? = null,
    val length: Float,
    val restRotationDegrees: Float = 0f,
    val thickness: Float = 0.018f,
    val colorArgb: Int = 0xFFE9D8C5.toInt(),
    val keyframes: List<RigKeyframe> = emptyList(),
    val role: RigBoneRole = RigBoneRole.OTHER,
) {
    init {
        require(name.isNotBlank())
        require(length.isFinite() && length in 0.001f..1.5f)
        require(restRotationDegrees.isFinite())
        require(thickness.isFinite() && thickness in 0.001f..0.15f)
        require(keyframes.map { it.frame }.distinct().size == keyframes.size)
        require(keyframes == keyframes.sortedBy { it.frame })
    }
}

@Serializable
data class CharacterIKConstraint(val id: String = UUID.randomUUID().toString(), val rootBoneId: String, val midBoneId: String, val targetX: Float, val targetY: Float, val bendDirection: Int = 1, val enabled: Boolean = true) {
    init { require(rootBoneId.isNotBlank() && midBoneId.isNotBlank() && rootBoneId != midBoneId); require(targetX.isFinite() && targetX in -0.5f..1.5f); require(targetY.isFinite() && targetY in -0.5f..1.5f); require(bendDirection == -1 || bendDirection == 1) }
}

@Serializable
enum class LipSyncViseme { X_REST, M_CLOSED, A_OPEN, E_WIDE, O_ROUND, F_TEETH }

@Serializable
enum class CharacterExpression { NEUTRAL, HAPPY, SURPRISED, SPEAKING, FOCUSED }

@Serializable
data class ActorViewKeyframe(
    val frame: Int,
    val view: ActorView,
) {
    init { require(frame >= 0) }
}

@Serializable
data class RootMotionKeyframe(
    val frame: Int,
    val rootX: Float,
    val rootY: Float,
    val scale: Float = 1f,
) {
    init {
        require(frame >= 0)
        require(rootX.isFinite() && rootY.isFinite())
        require(scale.isFinite() && scale in 0.1f..5f)
    }
}

@Serializable
data class FacialKeyframe(
    val frame: Int,
    val mouthOpen: Float = 0f,
    val eyeBlink: Float = 0f,
    val expression: CharacterExpression = CharacterExpression.NEUTRAL,
    val viseme: LipSyncViseme = LipSyncViseme.X_REST,
) {
    init {
        require(frame >= 0)
        require(mouthOpen.isFinite() && mouthOpen in 0f..1f)
        require(eyeBlink.isFinite() && eyeBlink in 0f..1f)
    }
}

@Serializable
data class CharacterRig(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Character Rig",
    val rootX: Float = 0.5f,
    val rootY: Float = 0.58f,
    val scale: Float = 1f,
    val visible: Boolean = true,
    val bones: List<RigBone>,
    val ikConstraints: List<CharacterIKConstraint> = emptyList(),
    val meshes: List<CharacterMesh> = emptyList(),
    val artworkParts: List<ArtworkPartDefinition> = emptyList(),
    val facialKeyframes: List<FacialKeyframe> = emptyList(),
    val activeView: ActorView = ActorView.FRONT,
    val viewKeyframes: List<ActorViewKeyframe> = emptyList(),
    val rootMotionKeyframes: List<RootMotionKeyframe> = emptyList(),
) {
    init {
        require(name.isNotBlank())
        require(rootX.isFinite() && rootY.isFinite())
        require(scale.isFinite() && scale in 0.1f..5f)
        require(bones.isNotEmpty())
        val byId = bones.associateBy { it.id }
        require(byId.size == bones.size) { "Bone IDs must be unique" }
        bones.forEach { bone ->
            require(bone.parentId != bone.id) { "A bone cannot parent itself" }
            require(bone.parentId == null || bone.parentId in byId) { "Unknown parent bone: ${bone.parentId}" }
        }
        ikConstraints.forEach { c ->
            val root = byId[c.rootBoneId] ?: error("IK root bone not found")
            val mid = byId[c.midBoneId] ?: error("IK mid bone not found")
            require(mid.parentId == root.id) { "IK mid bone must be a direct child of its root bone" }
        }
        require(ikConstraints.map { it.id }.distinct().size == ikConstraints.size)
        require(meshes.map { it.id }.distinct().size == meshes.size) { "Mesh IDs must be unique" }
        require(artworkParts.map { it.id }.distinct().size == artworkParts.size) { "Artwork part IDs must be unique" }
        require(artworkParts.map { it.meshId }.distinct().size == artworkParts.size) { "Artwork part mesh IDs must be unique" }
        artworkParts.forEach { part ->
            require(part.assignedBoneId in byId) { "Artwork part references unknown bone: ${part.assignedBoneId}" }
            val linkedMesh = meshes.firstOrNull { it.id == part.meshId }
                ?: error("Artwork part mesh is missing: ${part.meshId}")
            require(linkedMesh.textureRelativePath == part.textureRelativePath) {
                "Artwork part texture path does not match its mesh"
            }
            require(linkedMesh.zOrder == part.zOrder) { "Artwork part z-order does not match its mesh" }
        }
        meshes.forEach { mesh ->
            mesh.vertices.flatMap { it.influences }.forEach { influence ->
                require(influence.boneId in byId) { "Mesh references unknown bone: ${influence.boneId}" }
            }
        }
        bones.forEach { bone ->
            val seen = mutableSetOf<String>()
            var current: RigBone? = bone
            while (current != null) {
                require(seen.add(current.id)) { "Bone hierarchy contains a cycle" }
                current = current.parentId?.let(byId::get)
            }
        }
    }

    companion object {
        fun humanoidPreset(): CharacterRig {
            val torso = RigBone(id = "torso", name = "Torso", length = 0.22f, thickness = 0.045f, role = RigBoneRole.BODY)
            return CharacterRig(
                name = "Starter Humanoid",
                rootX = 0.5f,
                rootY = 0.58f,
                bones = listOf(
                    torso,
                    RigBone(id = "head", name = "Head", parentId = "torso", length = 0.105f,
                        thickness = 0.065f, colorArgb = 0xFFFFD7B5.toInt(), role = RigBoneRole.HEAD),
                    RigBone(id = "upper_arm_l", name = "Upper arm L", parentId = "torso",
                        length = 0.14f, restRotationDegrees = -125f, thickness = 0.026f, role = RigBoneRole.LEFT_ARM_UPPER),
                    RigBone(id = "forearm_l", name = "Forearm L", parentId = "upper_arm_l",
                        length = 0.13f, restRotationDegrees = -12f, thickness = 0.022f, role = RigBoneRole.LEFT_ARM_LOWER),
                    RigBone(id = "upper_arm_r", name = "Upper arm R", parentId = "torso",
                        length = 0.14f, restRotationDegrees = 125f, thickness = 0.026f, role = RigBoneRole.RIGHT_ARM_UPPER),
                    RigBone(id = "forearm_r", name = "Forearm R", parentId = "upper_arm_r",
                        length = 0.13f, restRotationDegrees = 12f, thickness = 0.022f, role = RigBoneRole.RIGHT_ARM_LOWER),
                    RigBone(id = "thigh_l", name = "Thigh L", length = 0.19f,
                        restRotationDegrees = -165f, thickness = 0.035f, role = RigBoneRole.LEFT_LEG_UPPER),
                    RigBone(id = "shin_l", name = "Shin L", parentId = "thigh_l",
                        length = 0.18f, restRotationDegrees = -5f, thickness = 0.028f, role = RigBoneRole.LEFT_LEG_LOWER),
                    RigBone(id = "thigh_r", name = "Thigh R", length = 0.19f,
                        restRotationDegrees = 165f, thickness = 0.035f, role = RigBoneRole.RIGHT_LEG_UPPER),
                    RigBone(id = "shin_r", name = "Shin R", parentId = "thigh_r",
                        length = 0.18f, restRotationDegrees = 5f, thickness = 0.028f, role = RigBoneRole.RIGHT_LEG_LOWER),
                ),
            )
        }

        fun quadrupedPreset(): CharacterRig {
            val body = RigBone(id = "quad_body", name = "Body", length = 0.34f, thickness = 0.075f, role = RigBoneRole.BODY)
            return CharacterRig(
                name = "Starter Quadruped",
                rootX = 0.5f,
                rootY = 0.66f,
                bones = listOf(
                    body,
                    RigBone(id = "quad_head", name = "Head", parentId = body.id, length = 0.13f,
                        restRotationDegrees = -25f, thickness = 0.045f, role = RigBoneRole.HEAD),
                    RigBone(id = "quad_front_l", name = "Front left upper", parentId = body.id, length = 0.16f,
                        restRotationDegrees = 145f, role = RigBoneRole.LEFT_FRONT_UPPER),
                    RigBone(id = "quad_front_l_low", name = "Front left lower", parentId = "quad_front_l", length = 0.14f,
                        restRotationDegrees = 8f, role = RigBoneRole.LEFT_FRONT_LOWER),
                    RigBone(id = "quad_front_r", name = "Front right upper", parentId = body.id, length = 0.16f,
                        restRotationDegrees = 35f, role = RigBoneRole.RIGHT_FRONT_UPPER),
                    RigBone(id = "quad_front_r_low", name = "Front right lower", parentId = "quad_front_r", length = 0.14f,
                        restRotationDegrees = -8f, role = RigBoneRole.RIGHT_FRONT_LOWER),
                    RigBone(id = "quad_hind_l", name = "Hind left upper", parentId = body.id, length = 0.18f,
                        restRotationDegrees = -145f, role = RigBoneRole.LEFT_HIND_UPPER),
                    RigBone(id = "quad_hind_l_low", name = "Hind left lower", parentId = "quad_hind_l", length = 0.15f,
                        restRotationDegrees = 12f, role = RigBoneRole.LEFT_HIND_LOWER),
                    RigBone(id = "quad_hind_r", name = "Hind right upper", parentId = body.id, length = 0.18f,
                        restRotationDegrees = -35f, role = RigBoneRole.RIGHT_HIND_UPPER),
                    RigBone(id = "quad_hind_r_low", name = "Hind right lower", parentId = "quad_hind_r", length = 0.15f,
                        restRotationDegrees = -12f, role = RigBoneRole.RIGHT_HIND_LOWER),
                    RigBone(id = "quad_tail", name = "Tail", parentId = body.id, length = 0.19f,
                        restRotationDegrees = 165f, thickness = 0.018f, role = RigBoneRole.TAIL),
                ),
            )
        }

        fun birdPreset(): CharacterRig {
            val body = RigBone(id = "bird_body", name = "Body", length = 0.28f, thickness = 0.06f, role = RigBoneRole.BODY)
            return CharacterRig(
                name = "Starter Bird",
                rootX = 0.5f,
                rootY = 0.55f,
                bones = listOf(
                    body,
                    RigBone(id = "bird_head", name = "Head", parentId = body.id, length = 0.1f,
                        restRotationDegrees = -15f, thickness = 0.04f, role = RigBoneRole.HEAD),
                    RigBone(id = "bird_wing_l", name = "Left wing", parentId = body.id, length = 0.25f,
                        restRotationDegrees = -155f, thickness = 0.025f, role = RigBoneRole.LEFT_WING),
                    RigBone(id = "bird_wing_r", name = "Right wing", parentId = body.id, length = 0.25f,
                        restRotationDegrees = 155f, thickness = 0.025f, role = RigBoneRole.RIGHT_WING),
                    RigBone(id = "bird_leg_l", name = "Left leg", parentId = body.id, length = 0.12f,
                        restRotationDegrees = 90f, thickness = 0.018f, role = RigBoneRole.LEFT_LEG_UPPER),
                    RigBone(id = "bird_leg_r", name = "Right leg", parentId = body.id, length = 0.12f,
                        restRotationDegrees = 90f, thickness = 0.018f, role = RigBoneRole.RIGHT_LEG_UPPER),
                ),
            )
        }
    }
}
