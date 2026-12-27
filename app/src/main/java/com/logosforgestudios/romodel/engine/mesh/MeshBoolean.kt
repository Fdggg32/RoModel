package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sqrt

enum class BooleanOp { UNION, DIFFERENCE, INTERSECTION }

/**
 * Boolean operations on two closed meshes given in the same space. Only triangles that really
 * cross the other surface are split; every fragment is then kept or dropped by whether it lies
 * inside the other mesh. UVs, normals, colors and weights are interpolated from the source.
 */
object MeshBoolean {

    const val MAX_TRIANGLES = 5_000

    /** Null when an input is open or too dense, or the result is empty or not a closed surface. */
    fun apply(a: MeshData, b: MeshData, op: BooleanOp): MeshData? {
        if (a.triangleCount !in 1..MAX_TRIANGLES || b.triangleCount !in 1..MAX_TRIANGLES) return null
        if (!HalfEdgeMesh.fromMeshData(a).isClosedManifold || !HalfEdgeMesh.fromMeshData(b).isClosedManifold) return null
        val first = Solid(a)
        var second = Solid(b)
        val size = maxOf(first.size, second.size)
        val eps = size * 1e-6
        // A cut grazing an edge can leave a sliver that is impossible to classify. Moving the second
        // mesh by a hair (at most 0.03% of the size) puts the cut somewhere else.
        for (attempt in 0..3) {
            if (attempt > 0) {
                val step = size * 1e-4 * attempt
                second = Solid(b.copy(vertices = FloatArray(b.vertices.size) {
                    (b.vertices[it] + step * NUDGE[it % 3]).toFloat()
                }))
            }
            val pieces = first.pieces(second, op, isFirst = true, eps) + second.pieces(first, op, isFirst = false, eps)
            if (pieces.isEmpty()) return null
            assemble(pieces, listOf(first, second), eps * 8)?.let { return it }
        }
        return null
    }

    private val NUDGE = doubleArrayOf(0.7071, 0.5773, 0.4082)

    private class V(val x: Double, val y: Double, val z: Double) {
        operator fun plus(o: V) = V(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: V) = V(x - o.x, y - o.y, z - o.z)
        operator fun times(s: Double) = V(x * s, y * s, z * s)
        fun dot(o: V) = x * o.x + y * o.y + z * o.z
        fun cross(o: V) = V(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
        fun length() = sqrt(dot(this))
        fun unit() = length().let { if (it > 0.0) this * (1.0 / it) else this }
    }

    /** A convex fragment of triangle [triangle] of [solid]. */
    private class Piece(var points: List<V>, val solid: Solid, val triangle: Int, val flip: Boolean)

    private class Solid(val mesh: MeshData) {
        /** Triangle corners, rewound if the mesh is inside out (a mirrored transform does that). */
        val indices: IntArray
        val points = List(mesh.vertexCount) {
            V(mesh.vertices[it * 3].toDouble(), mesh.vertices[it * 3 + 1].toDouble(), mesh.vertices[it * 3 + 2].toDouble())
        }
        val size: Double

        init {
            var volume = 0.0
            for (t in mesh.indices.indices step 3) {
                volume += points[mesh.indices[t]].dot(points[mesh.indices[t + 1]].cross(points[mesh.indices[t + 2]]))
            }
            indices = mesh.indices.copyOf()
            if (volume < 0) {
                for (t in indices.indices step 3) indices[t + 1] = indices[t + 2].also { indices[t + 2] = indices[t + 1] }
            }
            val low = V(points.minOf { it.x }, points.minOf { it.y }, points.minOf { it.z })
            val high = V(points.maxOf { it.x }, points.maxOf { it.y }, points.maxOf { it.z })
            size = (high - low).length()
        }

        val count = indices.size / 3
        fun corner(t: Int, k: Int) = points[indices[t * 3 + k]]
        val normals = List(count) { (corner(it, 1) - corner(it, 0)).cross(corner(it, 2) - corner(it, 0)).unit() }
        val boxes = DoubleArray(count * 6).also { box ->
            for (t in 0 until count) {
                val p = List(3) { corner(t, it) }
                box[t * 6] = p.minOf { it.x }
                box[t * 6 + 1] = p.minOf { it.y }
                box[t * 6 + 2] = p.minOf { it.z }
                box[t * 6 + 3] = p.maxOf { it.x }
                box[t * 6 + 4] = p.maxOf { it.y }
                box[t * 6 + 5] = p.maxOf { it.z }
            }
        }

        fun near(t: Int, other: Solid, u: Int, eps: Double) = (0 until 3).all {
            boxes[t * 6 + it] <= other.boxes[u * 6 + it + 3] + eps && other.boxes[u * 6 + it] <= boxes[t * 6 + it + 3] + eps
        }

        /** The fragments of this surface that belong to the result. */
        fun pieces(other: Solid, op: BooleanOp, isFirst: Boolean, eps: Double): List<Piece> {
            val result = ArrayList<Piece>()
            for (t in 0 until count) {
                if (normals[t].length() == 0.0) continue
                var fragments = listOf(List(3) { corner(t, it) })
                val nearby = (0 until other.count).filter { near(t, other, it, eps) }
                for (u in nearby) {
                    for ((normal, offset) in cutters(t, other, u, eps)) {
                        fragments = fragments.flatMap { split(it, normal, offset, eps) }
                    }
                }
                for (fragment in fragments) {
                    var centre = V(0.0, 0.0, 0.0)
                    for (p in fragment) centre += p
                    centre *= 1.0 / fragment.size
                    val facing = other.surfaceFacing(centre, normals[t], nearby, eps)
                    val keep = if (facing != null) {
                        // Shared surface is taken from the first mesh only.
                        isFirst && (facing > 0) == (op != BooleanOp.DIFFERENCE)
                    } else {
                        other.contains(centre) == when (op) {
                            BooleanOp.UNION -> false
                            BooleanOp.DIFFERENCE -> !isFirst
                            BooleanOp.INTERSECTION -> true
                        }
                    }
                    if (keep) result.add(Piece(fragment, this, t, op == BooleanOp.DIFFERENCE && !isFirst))
                }
            }
            return result
        }

        /** Planes (normal, offset) along which triangle [u] of [other] divides triangle [t]. */
        private fun cutters(t: Int, other: Solid, u: Int, eps: Double): List<Pair<V, Double>> {
            val n = other.normals[u]
            if (n.length() == 0.0) return emptyList()
            val offset = n.dot(other.corner(u, 0))
            val mine = DoubleArray(3) { n.dot(corner(t, it)) - offset }
            if (mine.all { it > eps } || mine.all { it < -eps }) return emptyList()
            if (mine.all { abs(it) <= eps }) {
                // Coplanar: cut along the outline of the other triangle.
                return (0 until 3).map { k ->
                    val edge = n.cross(other.corner(u, (k + 1) % 3) - other.corner(u, k)).unit()
                    edge to edge.dot(other.corner(u, k))
                }
            }
            val own = normals[t]
            val ownOffset = own.dot(corner(t, 0))
            val theirs = DoubleArray(3) { own.dot(other.corner(u, it)) - ownOffset }
            if (theirs.all { it > eps } || theirs.all { it < -eps }) return emptyList()
            // Both triangles reach the line where the planes meet; their spans on it must overlap.
            val line = own.cross(n).unit()
            fun span(solid: Solid, triangle: Int, distance: DoubleArray): Pair<Double, Double> {
                var low = Double.MAX_VALUE
                var high = -Double.MAX_VALUE
                for (k in 0 until 3) {
                    val j = (k + 1) % 3
                    val p = solid.corner(triangle, k)
                    val at = if (abs(distance[k]) <= eps) p
                    else if (distance[k] * distance[j] < 0 && abs(distance[j]) > eps) {
                        p + (solid.corner(triangle, j) - p) * (distance[k] / (distance[k] - distance[j]))
                    } else continue
                    low = minOf(low, line.dot(at))
                    high = maxOf(high, line.dot(at))
                }
                return low to high
            }
            val a = span(this, t, mine)
            val b = span(other, u, theirs)
            if (minOf(a.second, b.second) - maxOf(a.first, b.first) <= eps) return emptyList()
            return listOf(n to offset)
        }

        private fun split(polygon: List<V>, normal: V, offset: Double, eps: Double): List<List<V>> {
            val d = polygon.map { normal.dot(it) - offset }
            if (d.none { it > eps } || d.none { it < -eps }) return listOf(polygon)
            val front = ArrayList<V>()
            val back = ArrayList<V>()
            for (i in polygon.indices) {
                val j = (i + 1) % polygon.size
                if (d[i] >= -eps) front.add(polygon[i])
                if (d[i] <= eps) back.add(polygon[i])
                if ((d[i] > eps && d[j] < -eps) || (d[i] < -eps && d[j] > eps)) {
                    val p = polygon[i] + (polygon[j] - polygon[i]) * (d[i] / (d[i] - d[j]))
                    front.add(p)
                    back.add(p)
                }
            }
            return listOf(front, back).filter { it.size >= 3 }
        }

        /** +1 or -1 if [point] lies on this surface facing with or against [normal], else null. */
        private fun surfaceFacing(point: V, normal: V, candidates: List<Int>, eps: Double): Int? {
            for (u in candidates) {
                val n = normals[u]
                if (abs(n.dot(normal)) < 0.999999 || abs(n.dot(point - corner(u, 0))) > eps * 4) continue
                val inside = (0 until 3).all { k ->
                    n.cross(corner(u, (k + 1) % 3) - corner(u, k)).unit().dot(point - corner(u, k)) >= -eps
                }
                if (inside) return if (n.dot(normal) > 0) 1 else -1
            }
            return null
        }

        /** Ray parity, retried in another direction whenever the ray grazes an edge. */
        private fun contains(point: V): Boolean {
            var direction = V(0.5377, 0.6931, 0.4802).unit()
            for (attempt in 0 until 8) {
                var hits = 0
                var grazed = false
                for (t in 0 until count) {
                    val a = corner(t, 0)
                    val e1 = corner(t, 1) - a
                    val e2 = corner(t, 2) - a
                    val p = direction.cross(e2)
                    val det = e1.dot(p)
                    if (abs(det) < 1e-14) continue
                    val s = point - a
                    val u = s.dot(p) / det
                    val q = s.cross(e1)
                    val v = direction.dot(q) / det
                    if (u < -1e-9 || v < -1e-9 || u + v > 1 + 1e-9) continue
                    if (e2.dot(q) / det <= 0) continue
                    if (u < 1e-9 || v < 1e-9 || u + v > 1 - 1e-9) {
                        grazed = true
                        break
                    }
                    hits++
                }
                if (!grazed) return hits % 2 == 1
                direction = V(direction.z + 0.137, -direction.x + 0.071, direction.y + 0.213).unit()
            }
            return false
        }
    }

    private fun assemble(pieces: List<Piece>, solids: List<Solid>, tolerance: Double): MeshData? {
        // Weld fragment corners computed from either side of a cut.
        val welded = ArrayList<V>()
        val cell = tolerance * 4
        val grid = HashMap<Triple<Long, Long, Long>, MutableList<Int>>()
        fun weld(p: V): Int {
            val x = floor(p.x / cell).toLong()
            val y = floor(p.y / cell).toLong()
            val z = floor(p.z / cell).toLong()
            for (i in -1L..1L) for (j in -1L..1L) for (k in -1L..1L) {
                for (id in grid[Triple(x + i, y + j, z + k)] ?: continue) {
                    if ((welded[id] - p).length() <= tolerance) return id
                }
            }
            welded.add(p)
            grid.getOrPut(Triple(x, y, z)) { ArrayList() }.add(welded.size - 1)
            return welded.size - 1
        }
        fun clean(ids: List<Int>) = ids.filterIndexed { i, id -> id != ids[(i + 1) % ids.size] }
        val polygons = pieces.map { piece -> clean(piece.points.map { weld(it) }).toMutableList() }

        // A cut adds points on one side of an edge only; give them to the neighbour too.
        for (pass in 0 until 3) {
            val directed = HashSet<Pair<Int, Int>>()
            for (p in polygons) for (i in p.indices) directed.add(p[i] to p[(i + 1) % p.size])
            val loose = directed.filter { (it.second to it.first) !in directed }
            if (loose.isEmpty()) break
            val candidates = loose.flatMapTo(HashSet()) { listOf(it.first, it.second) }
            val open = loose.toHashSet()
            var changed = false
            for (p in polygons) {
                var i = 0
                while (i < p.size) {
                    val a = p[i]
                    val b = p[(i + 1) % p.size]
                    if ((a to b) in open) {
                        val start = welded[a]
                        val along = welded[b] - start
                        val lengthSq = along.dot(along)
                        val between = candidates.mapNotNull { c ->
                            if (c == a || c == b || c in p) return@mapNotNull null
                            val s = (welded[c] - start).dot(along) / lengthSq
                            if (s <= 0 || s >= 1 || (welded[c] - start - along * s).length() > tolerance * 2) null
                            else s to c
                        }.sortedBy { it.first }
                        if (between.isNotEmpty()) {
                            p.addAll(i + 1, between.map { it.second })
                            i += between.size
                            changed = true
                        }
                    }
                    i++
                }
            }
            if (!changed) break
        }

        val stride = solids.maxOf { s -> s.mesh.vertexColors?.let { it.size / s.mesh.vertexCount } ?: 0 }
        val vertices = ArrayList<Float>()
        val normals = ArrayList<Float>()
        val uvs = ArrayList<Float>()
        val colors = ArrayList<Float>()
        val weights = LinkedHashMap<Int, List<VertexWeight>>()
        val made = HashMap<List<Any>, Int>()
        val indices = ArrayList<Int>()

        /** A render vertex at [point], with attributes read from the source triangle. */
        fun vertex(piece: Piece, id: Int, point: V): Int {
            val solid = piece.solid
            val mesh = solid.mesh
            val t = piece.triangle
            val a = solid.corner(t, 0)
            val e1 = solid.corner(t, 1) - a
            val e2 = solid.corner(t, 2) - a
            val d = point - a
            val d11 = e1.dot(e1)
            val d12 = e1.dot(e2)
            val d22 = e2.dot(e2)
            val det = d11 * d22 - d12 * d12
            val u = if (det == 0.0) 0.0 else (d22 * d.dot(e1) - d12 * d.dot(e2)) / det
            val v = if (det == 0.0) 0.0 else (d11 * d.dot(e2) - d12 * d.dot(e1)) / det
            val source = IntArray(3) { solid.indices[t * 3 + it] }
            val share = floatArrayOf((1 - u - v).toFloat(), u.toFloat(), v.toFloat())
            fun read(data: FloatArray, width: Int, c: Int, fallback: Float) =
                (0 until 3).sumOf { (data.getOrElse(source[it] * width + c) { fallback } * share[it]).toDouble() }.toFloat()

            val uv = FloatArray(2) { read(mesh.uvs, 2, it, 0f) }
            var normal = FloatArray(3) { read(mesh.normals, 3, it, 0f) }
            val length = sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2])
            val sign = if (piece.flip) -1f else 1f
            normal = FloatArray(3) { if (length > 0f) normal[it] / length * sign else 0f }
            val own = mesh.vertexColors?.let { it.size / mesh.vertexCount } ?: 0
            val color = FloatArray(stride) { if (it < own) read(mesh.vertexColors!!, own, it, 1f) else 1f }

            fun rounded(value: Float) = Math.round(value * 10000f)
            val key = listOf<Any>(
                id, solid === solids[0], uv.map(::rounded), normal.map(::rounded), color.map(::rounded)
            )
            return made.getOrPut(key) {
                val index = vertices.size / 3
                vertices.add(point.x.toFloat())
                vertices.add(point.y.toFloat())
                vertices.add(point.z.toFloat())
                normal.forEach { normals.add(it) }
                uv.forEach { uvs.add(it) }
                color.forEach { colors.add(it) }
                val total = LinkedHashMap<String, Float>()
                for (k in 0 until 3) for (w in mesh.weights[source[k]].orEmpty()) {
                    total.merge(w.boneId, w.weight * maxOf(share[k], 0f), Float::plus)
                }
                val sum = total.values.sum()
                if (sum > 1e-6f) weights[index] = total.map { VertexWeight(it.key, it.value / sum) }
                index
            }
        }

        polygons.forEachIndexed { index, ids ->
            if (ids.size < 3 || ids.toSet().size < ids.size) return@forEachIndexed
            val piece = pieces[index]
            val points = ids.map { welded[it] }
            val straight = points.indices.any { i ->
                val before = points[(i + points.size - 1) % points.size]
                val into = points[i] - before
                val out = points[(i + 1) % points.size] - points[i]
                into.cross(out).length() <= tolerance * maxOf(into.length(), out.length())
            }
            val render = ids.map { vertex(piece, it, welded[it]) }
            fun emit(a: Int, b: Int, c: Int) {
                indices.add(a)
                indices.add(if (piece.flip) c else b)
                indices.add(if (piece.flip) b else c)
            }
            if (ids.size == 3) {
                emit(render[0], render[1], render[2])
            } else if (!straight) {
                for (i in 1 until ids.size - 1) emit(render[0], render[i], render[i + 1])
            } else {
                // Points along a straight side need a fan from the middle to stay connected.
                var centre = V(0.0, 0.0, 0.0)
                for (p in points) centre += p
                centre *= 1.0 / points.size
                val middle = vertex(piece, weld(centre), centre)
                for (i in ids.indices) emit(middle, render[i], render[(i + 1) % ids.size])
            }
        }
        if (indices.isEmpty()) return null
        val result = MeshData(
            vertices = vertices.toFloatArray(),
            normals = normals.toFloatArray(),
            uvs = uvs.toFloatArray(),
            indices = indices.toIntArray(),
            vertexColors = if (stride > 0) colors.toFloatArray() else null,
            weights = weights
        )
        val topology = HalfEdgeMesh.fromMeshData(result)
        return result.takeIf { topology.isClosedManifold }
    }
}
