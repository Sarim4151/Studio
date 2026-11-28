package com.sarim.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** A normalized influence from one rig bone to a mesh vertex. */
@Serializable
data class BoneInfluence(val boneId: String, val weight: Float) {
    init {
        require(boneId.isNotBlank())
        require(weight.isFinite() && weight > 0f && weight <= 1f)
    }
}

/** Bind-pose vertex in normalized composition coordinates, with up to four bone influences. */
@Serializable
data class CharacterMeshVertex(
    val x: Float,
    val y: Float,
    val influences: List<BoneInfluence>,
    val textureU: Float = x.coerceIn(0f, 1f),
    val textureV: Float = y.coerceIn(0f, 1f),
) {
    init {
        require(x.isFinite() && y.isFinite() && x in -2f..3f && y in -2f..3f)
        require(textureU.isFinite() && textureV.isFinite() && textureU in 0f..1f && textureV in 0f..1f)
        require(influences.isNotEmpty() && influences.size <= 4)
        require(influences.map { it.boneId }.distinct().size == influences.size)
        require(influences.sumOf { it.weight.toDouble() } > 0.0)
    }
}

/** Triangle mesh in the rig's bind pose. Triangle indices are stored as consecutive triples. */
@Serializable
data class CharacterMesh(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val vertices: List<CharacterMeshVertex>,
    val triangleIndices: List<Int>,
    val colorArgb: Int = 0xFFE9D8C5.toInt(),
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val textureRelativePath: String? = null,
    val zOrder: Int = 0,
) {
    init {
        require(name.isNotBlank())
        require(textureRelativePath == null || (textureRelativePath.isNotBlank() && !textureRelativePath.startsWith("/") && !textureRelativePath.contains("..") && !textureRelativePath.contains("\\")))
        require(vertices.size in 3..10_000)
        require(triangleIndices.isNotEmpty() && triangleIndices.size % 3 == 0)
        require(triangleIndices.size <= 30_000)
        require(triangleIndices.all { it in vertices.indices })
        require(opacity.isFinite() && opacity in 0f..1f)
    }
}
