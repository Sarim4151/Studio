package com.sarim.studio.editor

import com.sarim.studio.model.ArtworkMaskPoint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Offline, seed-based colour-region selection for artwork decomposition.
 *
 * This is a deterministic flood-fill assist, not semantic AI segmentation. It follows
 * connected pixels whose RGB distance from the tapped seed is within the selected tolerance.
 */
object ColorRegionSegmenter {
    data class Result(val polygon: List<ArtworkMaskPoint>, val selectedPixelCount: Int)

    private data class Edge(val sx: Int, val sy: Int, val ex: Int, val ey: Int) {
        val start: Int get() = sy * (widthForKey) + sx
        val end: Int get() = ey * (widthForKey) + ex
        var widthForKey: Int = 0
        val direction: Int get() = when {
            ex > sx -> 0 // east
            ey > sy -> 1 // south
            ex < sx -> 2 // west
            else -> 3 // north
        }
    }

    fun selectRegion(
        width: Int,
        height: Int,
        pixels: IntArray,
        seedX: Int,
        seedY: Int,
        tolerance: Int = 36,
        maxPixels: Int = 1_500_000,
    ): Result {
        require(width in 1..2048 && height in 1..2048)
        require(pixels.size == width * height)
        require(seedX in 0 until width && seedY in 0 until height)
        require(tolerance in 0..255)
        require(maxPixels in 1..(width * height))
        val seed = pixels[seedY * width + seedX]
        require((seed ushr 24) > 16) { "Choose a non-transparent pixel" }
        val selected = BooleanArray(pixels.size)
        val visited = BooleanArray(pixels.size)
        val queue = IntArray(pixels.size)
        var head = 0
        var tail = 0
        val threshold = tolerance.toLong() * tolerance * 3L
        val seedR = seed shr 16 and 0xff
        val seedG = seed shr 8 and 0xff
        val seedB = seed and 0xff

        fun matches(index: Int): Boolean {
            val color = pixels[index]
            if ((color ushr 24) <= 16) return false
            val dr = (color shr 16 and 0xff) - seedR
            val dg = (color shr 8 and 0xff) - seedG
            val db = (color and 0xff) - seedB
            return dr.toLong() * dr + dg.toLong() * dg + db.toLong() * db <= threshold
        }

        val seedIndex = seedY * width + seedX
        visited[seedIndex] = true
        queue[tail++] = seedIndex
        var count = 0
        while (head < tail) {
            val index = queue[head++]
            if (!matches(index)) continue
            selected[index] = true
            count++
            require(count <= maxPixels) {
                "Selected region is too large; lower the colour tolerance or trace manually"
            }
            val x = index % width
            val y = index / width
            fun enqueue(next: Int) {
                if (!visited[next] && matches(next)) {
                    visited[next] = true
                    queue[tail++] = next
                }
            }
            if (x > 0) enqueue(index - 1)
            if (x + 1 < width) enqueue(index + 1)
            if (y > 0) enqueue(index - width)
            if (y + 1 < height) enqueue(index + width)
        }
        require(count >= 3) { "No connected region was found at that point" }

        val edges = mutableListOf<Edge>()
        fun isSelected(x: Int, y: Int) = x in 0 until width && y in 0 until height && selected[y * width + x]
        for (y in 0 until height) for (x in 0 until width) {
            if (!isSelected(x, y)) continue
            if (!isSelected(x, y - 1)) edges += Edge(x, y, x + 1, y)
            if (!isSelected(x + 1, y)) edges += Edge(x + 1, y, x + 1, y + 1)
            if (!isSelected(x, y + 1)) edges += Edge(x + 1, y + 1, x, y + 1)
            if (!isSelected(x - 1, y)) edges += Edge(x, y + 1, x, y)
        }
        require(edges.size >= 3) { "Could not trace the selected boundary" }

        // Directed pixel edges keep the selected region on their right. Trace all loops and
        // retain the largest (outer) contour; internal holes remain part of the source texture.
        val outgoing = HashMap<Long, MutableList<Int>>()
        fun key(x: Int, y: Int) = (y.toLong() shl 32) or (x.toLong() and 0xffffffffL)
        edges.forEachIndexed { index, edge ->
            outgoing.getOrPut(key(edge.sx, edge.sy)) { mutableListOf() }.add(index)
        }
        val used = BooleanArray(edges.size)
        var best = emptyList<Pair<Int, Int>>()
        var bestArea = 0.0
        for (startIndex in edges.indices) {
            if (used[startIndex]) continue
            val contour = mutableListOf<Pair<Int, Int>>()
            var current = startIndex
            val startKey = key(edges[current].sx, edges[current].sy)
            var closed = false
            var steps = 0
            while (!used[current] && steps <= edges.size) {
                val edge = edges[current]
                used[current] = true
                contour += edge.sx to edge.sy
                val endKey = key(edge.ex, edge.ey)
                if (endKey == startKey) {
                    closed = true
                    break
                }
                val candidates = outgoing[endKey].orEmpty().filterNot { used[it] }
                if (candidates.isEmpty()) break
                val incoming = edge.direction
                current = candidates.minBy { candidate ->
                    val turn = (edges[candidate].direction - incoming + 4) % 4
                    when (turn) { 1 -> 0; 0 -> 1; 3 -> 2; else -> 3 }
                }
                steps++
            }
            if (closed && contour.size >= 3) {
                val area = abs(signedArea(contour))
                if (area > bestArea) {
                    bestArea = area
                    best = contour
                }
            }
        }
        require(best.size >= 3) { "Could not close the selected boundary; use manual tracing" }

        var simplified = simplifyClosed(best, 1.25)
        var epsilon = 1.25
        while (simplified.size > 500 && epsilon < 24.0) {
            epsilon *= 1.5
            simplified = simplifyClosed(best, epsilon)
        }
        if (simplified.size > 500) {
            val step = simplified.size.toDouble() / 500.0
            simplified = (0 until 500).map { simplified[(it * step).toInt()] }
        }
        val polygon = simplified.distinct().map { (x, y) ->
            ArtworkMaskPoint((x.toFloat() / width).coerceIn(0f, 1f), (y.toFloat() / height).coerceIn(0f, 1f))
        }
        require(polygon.size in 3..500) { "The selected boundary is too small to form a mesh" }
        return Result(polygon, count)
    }

    private fun signedArea(points: List<Pair<Int, Int>>): Double {
        var area = 0.0
        points.indices.forEach { i ->
            val a = points[i]
            val b = points[(i + 1) % points.size]
            area += a.first.toDouble() * b.second - b.first.toDouble() * a.second
        }
        return area * 0.5
    }

    private fun simplifyClosed(points: List<Pair<Int, Int>>, epsilon: Double): List<Pair<Int, Int>> {
        if (points.size <= 4) return points
        var farA = 0
        var farB = 1
        var maxDistance = -1.0
        for (i in points.indices) for (j in i + 1 until points.size) {
            val dx = (points[i].first - points[j].first).toDouble()
            val dy = (points[i].second - points[j].second).toDouble()
            val distance = dx * dx + dy * dy
            if (distance > maxDistance) { maxDistance = distance; farA = i; farB = j }
        }
        fun chain(from: Int, to: Int): List<Pair<Int, Int>> {
            val result = mutableListOf<Pair<Int, Int>>()
            var index = from
            result += points[index]
            while (index != to) {
                index = (index + 1) % points.size
                result += points[index]
            }
            return result
        }
        val first = rdp(chain(farA, farB), epsilon)
        val second = rdp(chain(farB, farA), epsilon)
        return (first.dropLast(1) + second.dropLast(1)).distinct()
    }

    private fun rdp(points: List<Pair<Int, Int>>, epsilon: Double): List<Pair<Int, Int>> {
        if (points.size <= 2) return points
        val first = points.first()
        val last = points.last()
        val dx = (last.first - first.first).toDouble()
        val dy = (last.second - first.second).toDouble()
        val lengthSquared = dx * dx + dy * dy
        var maxDistance = -1.0
        var index = -1
        for (i in 1 until points.lastIndex) {
            val point = points[i]
            val t = if (lengthSquared == 0.0) 0.0 else (
                ((point.first - first.first) * dx + (point.second - first.second) * dy) / lengthSquared
            ).coerceIn(0.0, 1.0)
            val px = first.first + t * dx
            val py = first.second + t * dy
            val x = point.first - px
            val y = point.second - py
            val distance = sqrt(x * x + y * y)
            if (distance > maxDistance) { maxDistance = distance; index = i }
        }
        return if (maxDistance > epsilon && index > 0) {
            val left = rdp(points.subList(0, index + 1), epsilon)
            val right = rdp(points.subList(index, points.size), epsilon)
            left.dropLast(1) + right
        } else listOf(first, last)
    }
}
