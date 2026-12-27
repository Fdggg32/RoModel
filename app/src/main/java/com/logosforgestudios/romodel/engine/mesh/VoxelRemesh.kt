package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Rebuilds a closed mesh as evenly sized quads (surface nets over a voxel grid, pulled onto the
 * original surface). Overlapping parts are fused. UVs are box projected; colors and weights are
 * taken from the nearest point of the original. Sharp edges are slightly rounded.
 */
object VoxelRemesh {

    const val MAX_SOURCE_TRIANGLES = 50_000
    val RESOLUTIONS = listOf(16, 32, 48, 64)

    /** How far a new vertex moves towards the original; below 1 so two never land together. */
    private const val PULL = 0.9f

    /** [resolution] is the number of voxels along the longest side. Null for open or empty results. */
    fun remesh(mesh: MeshData, resolution: Int): MeshData? {
        if (resolution !in 8..96 || mesh.triangleCount !in 1..MAX_SOURCE_TRIANGLES) return null
        if (!HalfEdgeMesh.fromMeshData(mesh).isClosedManifold) return null
        return Grid(mesh, resolution).build()
    }

    private class Grid(val mesh: MeshData, resolution: Int) {
        val points = List(mesh.vertexCount) { ElementEditing.position(mesh.vertices, it) }
        val low = Vec3(points.minOf { it.x }, points.minOf { it.y }, points.minOf { it.z })
        val high = Vec3(points.maxOf { it.x }, points.maxOf { it.y }, points.maxOf { it.z })
        val step = max(high.x - low.x, max(high.y - low.y, high.z - low.z)) / resolution

        // Two empty samples on every side; the odd fractions keep rays off edges and vertices.
        val origin = low - Vec3(2.0131f, 2.0217f, 2.0159f) * step
        val size = intArrayOf(
            ceil((high.x - low.x) / step).toInt() + 5,
            ceil((high.y - low.y) / step).toInt() + 5,
            ceil((high.z - low.z) / step).toInt() + 5
        )
        val inside = BooleanArray(size[0] * size[1] * size[2])
        fun index(x: Int, y: Int, z: Int) = x + size[0] * (y + size[1] * z)
        fun corner(t: Int, k: Int) = points[mesh.indices[t * 3 + k]]

        fun build(): MeshData? {
            if (!(step > 0f)) return null
            sample()
            repair()
            return surface()
        }

        /** Marks samples with a non-zero winding number, counted along X. */
        private fun sample() {
            val hits = Array(size[1] * size[2]) { ArrayList<Pair<Float, Int>>() }
            for (t in 0 until mesh.triangleCount) {
                val a = corner(t, 0)
                val b = corner(t, 1)
                val c = corner(t, 2)
                val area = (b.y - a.y).toDouble() * (c.z - a.z) - (b.z - a.z).toDouble() * (c.y - a.y)
                if (area == 0.0) continue
                val fromY = max(0, ceil((minOf(a.y, b.y, c.y) - origin.y) / step).toInt())
                val toY = min(size[1] - 1, floor((maxOf(a.y, b.y, c.y) - origin.y) / step).toInt())
                val fromZ = max(0, ceil((minOf(a.z, b.z, c.z) - origin.z) / step).toInt())
                val toZ = min(size[2] - 1, floor((maxOf(a.z, b.z, c.z) - origin.z) / step).toInt())
                for (z in fromZ..toZ) for (y in fromY..toY) {
                    val py = origin.y + y * step
                    val pz = origin.z + z * step
                    val u = ((py - a.y).toDouble() * (c.z - a.z) - (pz - a.z).toDouble() * (c.y - a.y)) / area
                    val v = ((b.y - a.y).toDouble() * (pz - a.z) - (b.z - a.z).toDouble() * (py - a.y)) / area
                    if (u < 0 || v < 0 || u + v > 1) continue
                    val x = a.x + (u * (b.x - a.x) + v * (c.x - a.x)).toFloat()
                    hits[y + size[1] * z].add(x to if (area > 0) -1 else 1)
                }
            }
            for (z in 0 until size[2]) for (y in 0 until size[1]) {
                val column = hits[y + size[1] * z].sortedBy { it.first }
                var next = 0
                var winding = 0
                for (x in 0 until size[0]) {
                    val px = origin.x + x * step
                    while (next < column.size && column[next].first < px) winding += column[next++].second
                    inside[index(x, y, z)] = winding != 0
                }
            }
        }

        /**
         * Surface nets is only manifold when no cell or cell face holds two separate pieces, so
         * such places are filled in. Filling only ever adds samples, so this ends.
         */
        private fun repair() {
            val cell = IntArray(8)
            fun connected(mask: Int): Boolean {
                if (mask == 0) return true
                var seen = mask and -mask
                while (true) {
                    var grown = seen
                    for (i in 0 until 8) {
                        if (seen and (1 shl i) == 0) continue
                        for (bit in intArrayOf(1, 2, 4)) grown = grown or (mask and (1 shl (i xor bit)))
                    }
                    if (grown == seen) return seen == mask
                    seen = grown
                }
            }
            var changed = true
            while (changed) {
                changed = false
                for (z in 0 until size[2] - 1) for (y in 0 until size[1] - 1) for (x in 0 until size[0] - 1) {
                    var mask = 0
                    for (i in 0 until 8) {
                        cell[i] = index(x + (i and 1), y + (i shr 1 and 1), z + (i shr 2))
                        if (inside[cell[i]]) mask = mask or (1 shl i)
                    }
                    if (mask == 0 || mask == 255) continue
                    val crossedFace = FACES.any { (a, b, c, d) ->
                        inside[cell[a]] == inside[cell[d]] && inside[cell[b]] == inside[cell[c]] &&
                            inside[cell[a]] != inside[cell[b]]
                    }
                    if (crossedFace || !connected(mask) || !connected(255 - mask)) {
                        for (i in cell) inside[i] = true
                        changed = true
                    }
                }
            }
        }

        private fun surface(): MeshData? {
            // One vertex in every cell the surface passes through, at the middle of its crossings.
            val cellVertex = HashMap<Int, Int>()
            val vertices = ArrayList<Vec3>()
            fun vertex(x: Int, y: Int, z: Int) = cellVertex.getOrPut(index(x, y, z)) {
                var sum = Vec3.ZERO
                var count = 0
                for (i in 0 until 8) for (bit in intArrayOf(1, 2, 4)) {
                    if (i and bit != 0) continue
                    val j = i or bit
                    val a = inside[index(x + (i and 1), y + (i shr 1 and 1), z + (i shr 2))]
                    val b = inside[index(x + (j and 1), y + (j shr 1 and 1), z + (j shr 2))]
                    if (a == b) continue
                    sum += Vec3(
                        ((i and 1) + (j and 1)) * 0.5f,
                        ((i shr 1 and 1) + (j shr 1 and 1)) * 0.5f,
                        ((i shr 2) + (j shr 2)) * 0.5f
                    )
                    count++
                }
                vertices.add(origin + (Vec3(x.toFloat(), y.toFloat(), z.toFloat()) + sum / count.toFloat()) * step)
                vertices.size - 1
            }

            val indices = ArrayList<Int>()
            val at = IntArray(3)
            for (axis in 0 until 3) {
                val b = (axis + 1) % 3
                val c = (axis + 2) % 3
                for (z in 1 until size[2] - 1) for (y in 1 until size[1] - 1) for (x in 1 until size[0] - 1) {
                    at[0] = x
                    at[1] = y
                    at[2] = z
                    val here = inside[index(x, y, z)]
                    at[axis]++
                    if (inside[index(at[0], at[1], at[2])] == here) continue
                    at[axis]--
                    fun around(db: Int, dc: Int): Int {
                        val p = at.copyOf()
                        p[b] += db
                        p[c] += dc
                        return vertex(p[0], p[1], p[2])
                    }
                    var quad = intArrayOf(around(-1, -1), around(0, -1), around(0, 0), around(-1, 0))
                    if (!here) quad = quad.reversedArray()
                    for (k in intArrayOf(0, 1, 2, 0, 2, 3)) indices.add(quad[k])
                }
            }
            return if (indices.isEmpty()) null else finish(vertices, indices.toIntArray())
        }

        /** Pulls the new vertices onto the original and reads its colors and weights there. */
        private fun finish(vertices: List<Vec3>, indices: IntArray): MeshData? {
            fun cellOf(value: Float, start: Float) = floor((value - start) / step).toInt()
            val buckets = HashMap<Int, ArrayList<Int>>()
            for (t in 0 until mesh.triangleCount) {
                val p = List(3) { corner(t, it) }
                val from = intArrayOf(
                    cellOf(p.minOf { it.x }, origin.x), cellOf(p.minOf { it.y }, origin.y), cellOf(p.minOf { it.z }, origin.z)
                )
                val to = intArrayOf(
                    cellOf(p.maxOf { it.x }, origin.x), cellOf(p.maxOf { it.y }, origin.y), cellOf(p.maxOf { it.z }, origin.z)
                )
                for (z in from[2] - 1..to[2] + 1) for (y in from[1] - 1..to[1] + 1) for (x in from[0] - 1..to[0] + 1) {
                    buckets.getOrPut(index(x.coerceIn(0, size[0] - 1), y.coerceIn(0, size[1] - 1), z.coerceIn(0, size[2] - 1))) {
                        ArrayList()
                    }.add(t)
                }
            }

            val stride = mesh.vertexColors?.let { it.size / mesh.vertexCount } ?: 0
            val colors = FloatArray(vertices.size * stride) { 1f }
            val weights = LinkedHashMap<Int, List<VertexWeight>>()
            val out = FloatArray(vertices.size * 3)
            vertices.forEachIndexed { v, p ->
                var best = -1
                var bestShare = Vec3.ZERO
                var target = p
                var distance = Float.MAX_VALUE
                val key = index(cellOf(p.x, origin.x), cellOf(p.y, origin.y), cellOf(p.z, origin.z))
                for (t in buckets[key].orEmpty()) {
                    val share = closest(p, corner(t, 0), corner(t, 1), corner(t, 2))
                    val q = corner(t, 0) * share.x + corner(t, 1) * share.y + corner(t, 2) * share.z
                    val d = (q - p).lengthSquared()
                    if (d < distance) {
                        distance = d
                        best = t
                        bestShare = share
                        target = q
                    }
                }
                val moved = if (distance <= step * step * 3f) p + (target - p) * PULL else p
                out[v * 3] = moved.x
                out[v * 3 + 1] = moved.y
                out[v * 3 + 2] = moved.z
                if (best < 0) return@forEachIndexed
                val share = floatArrayOf(bestShare.x, bestShare.y, bestShare.z)
                val source = IntArray(3) { mesh.indices[best * 3 + it] }
                for (c in 0 until stride) {
                    colors[v * stride + c] =
                        (0 until 3).sumOf { (mesh.vertexColors!![source[it] * stride + c] * share[it]).toDouble() }.toFloat()
                }
                val total = LinkedHashMap<String, Float>()
                for (k in 0 until 3) for (w in mesh.weights[source[k]].orEmpty()) {
                    total.merge(w.boneId, w.weight * share[k], Float::plus)
                }
                val sum = total.values.sum()
                if (sum > 1e-6f) weights[v] = total.map { VertexWeight(it.key, it.value / sum) }
            }

            val result = MeshData(
                vertices = out,
                normals = FloatArray(out.size),
                uvs = FloatArray(vertices.size * 2),
                indices = indices,
                vertexColors = if (stride > 0) colors else null,
                weights = weights
            ).recomputeNormals()
            if (!HalfEdgeMesh.fromMeshData(result).isClosedManifold) return null
            return MeshOperations.applyUvProjection(result, UvProjectionMode.BOX)
        }

        /** Barycentric coordinates of the point of triangle abc nearest to p (after Ericson). */
        private fun closest(p: Vec3, a: Vec3, b: Vec3, c: Vec3): Vec3 {
            val ab = b - a
            val ac = c - a
            val ap = p - a
            val d1 = ab.dot(ap)
            val d2 = ac.dot(ap)
            if (d1 <= 0f && d2 <= 0f) return Vec3(1f, 0f, 0f)
            val bp = p - b
            val d3 = ab.dot(bp)
            val d4 = ac.dot(bp)
            if (d3 >= 0f && d4 <= d3) return Vec3(0f, 1f, 0f)
            val vc = d1 * d4 - d3 * d2
            if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
                val v = d1 / (d1 - d3)
                return Vec3(1f - v, v, 0f)
            }
            val cp = p - c
            val d5 = ab.dot(cp)
            val d6 = ac.dot(cp)
            if (d6 >= 0f && d5 <= d6) return Vec3(0f, 0f, 1f)
            val vb = d5 * d2 - d1 * d6
            if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
                val w = d2 / (d2 - d6)
                return Vec3(1f - w, 0f, w)
            }
            val va = d3 * d6 - d5 * d4
            if (va <= 0f && d4 - d3 >= 0f && d5 - d6 >= 0f) {
                val w = (d4 - d3) / ((d4 - d3) + (d5 - d6))
                return Vec3(0f, 1f - w, w)
            }
            val scale = 1f / (va + vb + vc)
            return Vec3(va * scale, vb * scale, vc * scale).let { Vec3(1f - it.y - it.z, it.y, it.z) }
        }
    }

    /** Corner quadruples of the six cell faces; a and d are diagonal, as are b and c. */
    private val FACES = listOf(
        intArrayOf(0, 1, 2, 3), intArrayOf(4, 5, 6, 7), intArrayOf(0, 1, 4, 5),
        intArrayOf(2, 3, 6, 7), intArrayOf(0, 2, 4, 6), intArrayOf(1, 3, 5, 7)
    )

    private operator fun IntArray.component1() = this[0]
    private operator fun IntArray.component2() = this[1]
    private operator fun IntArray.component3() = this[2]
    private operator fun IntArray.component4() = this[3]
}
