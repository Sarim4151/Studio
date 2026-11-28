package com.sarim.studio.editor

import com.sarim.studio.model.ArtworkMaskPoint
import com.sarim.studio.model.ArtworkPartDefinition
import com.sarim.studio.model.BoneInfluence
import com.sarim.studio.model.CharacterMesh
import com.sarim.studio.model.CharacterMeshVertex
import kotlin.math.abs

/** Geometry utilities for converting polygon masks into editable, deformable triangle meshes. */
object ArtworkDecomposer {
    fun triangulate(polygon: List<ArtworkMaskPoint>): List<Int> {
        validatePolygon(polygon)
        val area = signedArea(polygon)
        val orientation = if (area > 0f) 1f else -1f
        val remaining = polygon.indices.toMutableList()
        val result = mutableListOf<Int>()
        var guard = 0
        while (remaining.size > 3) {
            var earFound = false
            for (cursor in remaining.indices) {
                val previous = remaining[(cursor - 1 + remaining.size) % remaining.size]
                val current = remaining[cursor]
                val next = remaining[(cursor + 1) % remaining.size]
                if (cross(polygon[previous], polygon[current], polygon[next]) * orientation <= EPSILON) continue
                val containsOther = remaining.any { candidate ->
                    candidate != previous && candidate != current && candidate != next &&
                        pointInTriangle(polygon[candidate], polygon[previous], polygon[current], polygon[next])
                }
                if (containsOther) continue
                result += previous
                result += current
                result += next
                remaining.removeAt(cursor)
                earFound = true
                break
            }
            require(earFound) { "Polygon cannot be triangulated; check for self-intersections or overlapping points" }
            guard++
            require(guard <= polygon.size * polygon.size) { "Polygon triangulation exceeded safety limit" }
        }
        result += remaining
        return result
    }

    fun validatePolygon(polygon: List<ArtworkMaskPoint>) {
        require(polygon.size in 3..500) { "A part needs 3–500 polygon points" }
        require(polygon.distinct().size == polygon.size) { "Polygon points must be unique" }
        require(abs(signedArea(polygon)) > EPSILON) { "Polygon area is too small" }
        for (i in polygon.indices) {
            val a = polygon[i]
            val b = polygon[(i + 1) % polygon.size]
            require(distanceSquared(a, b) > EPSILON * EPSILON) { "Polygon has a zero-length edge" }
            for (j in i + 1 until polygon.size) {
                val cIndex = j
                val dIndex = (j + 1) % polygon.size
                if (i == j || (i + 1) % polygon.size == cIndex ||
                    i == dIndex || (i == 0 && dIndex == polygon.lastIndex)) continue
                val c = polygon[cIndex]
                val d = polygon[dIndex]
                require(!segmentsIntersect(a, b, c, d)) { "Polygon self-intersects" }
            }
        }
    }

    fun createMesh(part: ArtworkPartDefinition, colorArgb: Int = 0xFFE9D8C5.toInt()): CharacterMesh {
        val indices = triangulate(part.polygon)
        val influence = listOf(BoneInfluence(part.assignedBoneId, 1f))
        val vertices = part.polygon.map { point ->
            CharacterMeshVertex(point.x, point.y, influence, textureU = point.x, textureV = point.y)
        }
        return CharacterMesh(
            id = part.meshId,
            name = part.name,
            vertices = vertices,
            triangleIndices = indices,
            colorArgb = colorArgb,
            textureRelativePath = part.textureRelativePath,
            zOrder = part.zOrder,
        )
    }

    private fun signedArea(points: List<ArtworkMaskPoint>): Float {
        var area = 0f
        points.indices.forEach { index ->
            val a = points[index]
            val b = points[(index + 1) % points.size]
            area += a.x * b.y - b.x * a.y
        }
        return area * 0.5f
    }

    private fun cross(a: ArtworkMaskPoint, b: ArtworkMaskPoint, c: ArtworkMaskPoint): Float =
        (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)

    private fun pointInTriangle(
        p: ArtworkMaskPoint, a: ArtworkMaskPoint, b: ArtworkMaskPoint, c: ArtworkMaskPoint,
    ): Boolean {
        val d1 = cross(p, a, b)
        val d2 = cross(p, b, c)
        val d3 = cross(p, c, a)
        val hasNegative = d1 < -EPSILON || d2 < -EPSILON || d3 < -EPSILON
        val hasPositive = d1 > EPSILON || d2 > EPSILON || d3 > EPSILON
        return !(hasNegative && hasPositive)
    }

    private fun segmentsIntersect(
        a: ArtworkMaskPoint, b: ArtworkMaskPoint, c: ArtworkMaskPoint, d: ArtworkMaskPoint,
    ): Boolean {
        val abC = cross(a, b, c)
        val abD = cross(a, b, d)
        val cdA = cross(c, d, a)
        val cdB = cross(c, d, b)
        if (abC * abD < -EPSILON && cdA * cdB < -EPSILON) return true
        return (abs(abC) <= EPSILON && onSegment(a, b, c)) ||
            (abs(abD) <= EPSILON && onSegment(a, b, d)) ||
            (abs(cdA) <= EPSILON && onSegment(c, d, a)) ||
            (abs(cdB) <= EPSILON && onSegment(c, d, b))
    }

    private fun onSegment(a: ArtworkMaskPoint, b: ArtworkMaskPoint, p: ArtworkMaskPoint): Boolean =
        p.x >= minOf(a.x, b.x) - EPSILON && p.x <= maxOf(a.x, b.x) + EPSILON &&
            p.y >= minOf(a.y, b.y) - EPSILON && p.y <= maxOf(a.y, b.y) + EPSILON

    private fun distanceSquared(a: ArtworkMaskPoint, b: ArtworkMaskPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    private const val EPSILON = 0.000001f
}
