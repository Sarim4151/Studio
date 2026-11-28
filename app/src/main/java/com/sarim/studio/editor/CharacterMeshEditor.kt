package com.sarim.studio.editor

import com.sarim.studio.model.BoneInfluence
import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.CharacterMeshVertex

/** Immutable topology and skin-weight editing operations for character meshes. */
object CharacterMeshEditor {
    fun moveVertex(mesh: CharacterMesh, index: Int, x: Float, y: Float): CharacterMesh {
        require(index in mesh.vertices.indices)
        require(x.isFinite() && y.isFinite() && x in -2f..3f && y in -2f..3f)
        return mesh.copy(vertices = mesh.vertices.mapIndexed { i, vertex ->
            if (i == index) vertex.copy(x = x, y = y) else vertex
        })
    }

    fun addVertex(mesh: CharacterMesh, x: Float, y: Float, influences: List<BoneInfluence>): CharacterMesh {
        require(mesh.vertices.size < 10_000)
        val normalized = normalizeInfluences(influences)
        return mesh.copy(vertices = mesh.vertices + CharacterMeshVertex(x, y, normalized))
    }

    fun removeVertex(mesh: CharacterMesh, index: Int): CharacterMesh {
        require(index in mesh.vertices.indices)
        require(mesh.vertices.size > 3) { "A mesh must retain at least three vertices" }
        val vertices = mesh.vertices.filterIndexed { i, _ -> i != index }
        val triangles = mesh.triangleIndices.chunked(3).filter { index !in it }
            .flatMap { triangle -> triangle.map { if (it > index) it - 1 else it } }
        require(triangles.isNotEmpty()) { "Removing this vertex would remove every triangle" }
        return mesh.copy(vertices = vertices, triangleIndices = triangles)
    }

    fun addTriangle(mesh: CharacterMesh, a: Int, b: Int, c: Int): CharacterMesh {
        require(a in mesh.vertices.indices && b in mesh.vertices.indices && c in mesh.vertices.indices)
        require(a != b && b != c && a != c) { "A triangle needs three distinct vertices" }
        require(mesh.triangleIndices.size / 3 < 10_000) { "Triangle limit reached" }
        val candidate = setOf(a, b, c)
        require(mesh.triangleIndices.chunked(3).none { it.toSet() == candidate }) { "Triangle already exists" }
        return mesh.copy(triangleIndices = mesh.triangleIndices + listOf(a, b, c))
    }

    fun removeTriangle(mesh: CharacterMesh, triangleIndex: Int): CharacterMesh {
        val triangles = mesh.triangleIndices.chunked(3)
        require(triangleIndex in triangles.indices)
        require(triangles.size > 1) { "A mesh must retain at least one triangle" }
        return mesh.copy(triangleIndices = triangles.filterIndexed { index, _ -> index != triangleIndex }.flatten())
    }

    /** Paints a soft radial influence around a selected vertex in bind-pose coordinates. */
    fun paintWeights(mesh: CharacterMesh, centerVertexIndex: Int, boneId: String, strength: Float, radius: Float): CharacterMesh {
        require(centerVertexIndex in mesh.vertices.indices)
        require(boneId.isNotBlank())
        require(strength.isFinite() && strength in 0.01f..1f)
        require(radius.isFinite() && radius in 0.001f..2f)
        val center = mesh.vertices[centerVertexIndex]
        return mesh.copy(vertices = mesh.vertices.map { vertex ->
            val dx = vertex.x - center.x
            val dy = vertex.y - center.y
            val distance = kotlin.math.sqrt(dx * dx + dy * dy)
            if (distance > radius) vertex
            else {
                val falloff = (1f - distance / radius).coerceAtLeast(0.01f)
                val painted = (strength * falloff).coerceIn(0.01f, 1f)
                val existing = vertex.influences.any { it.boneId == boneId }
                if (!existing && vertex.influences.size == 4) vertex
                else {
                    val influences = vertex.influences.filterNot { it.boneId == boneId } +
                        BoneInfluence(boneId, painted)
                    vertex.copy(influences = normalizeInfluences(influences))
                }
            }
        })
    }

    fun setInfluences(mesh: CharacterMesh, vertexIndex: Int, influences: List<BoneInfluence>): CharacterMesh {
        require(vertexIndex in mesh.vertices.indices)
        val normalized = normalizeInfluences(influences)
        return mesh.copy(vertices = mesh.vertices.mapIndexed { index, vertex ->
            if (index == vertexIndex) vertex.copy(influences = normalized) else vertex
        })
    }

    fun setBoneWeight(mesh: CharacterMesh, vertexIndex: Int, boneId: String, weight: Float): CharacterMesh {
        require(boneId.isNotBlank())
        require(weight.isFinite() && weight in 0f..1f)
        val current = mesh.vertices.getOrNull(vertexIndex) ?: throw IllegalArgumentException("Unknown vertex")
        val next = current.influences.filterNot { it.boneId == boneId }.toMutableList()
        if (weight > 0f) {
            require(next.size < 4 || current.influences.any { it.boneId == boneId }) { "A vertex supports at most four bone influences" }
            next += BoneInfluence(boneId, weight)
        }
        require(next.isNotEmpty()) { "A vertex must retain at least one bone influence" }
        return setInfluences(mesh, vertexIndex, next)
    }

    private fun normalizeInfluences(influences: List<BoneInfluence>): List<BoneInfluence> {
        require(influences.isNotEmpty() && influences.size <= 4)
        require(influences.map { it.boneId }.distinct().size == influences.size)
        val total = influences.sumOf { it.weight.toDouble() }.toFloat()
        require(total.isFinite() && total > 0f)
        return influences.map { it.copy(weight = it.weight / total) }
    }
}
