package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import com.logosforgestudios.romodel.engine.math.Mat4
import kotlin.math.abs

/**
 * A straight stroke drawn across the view, as two world space rays from [eye]. The cut follows the
 * plane through both rays, only between them and only where the surface can be seen.
 */
data class KnifeStroke(val eye: Vec3, val from: Vec3, val to: Vec3, val bends: List<Vec3> = emptyList())

object Knife {

    /** [edges] holds the render vertex pairs of the new edges. */
    class Result(val mesh: MeshData, val edges: List<Pair<Int, Int>>)

    /** Cuts closer than this fraction of an edge to its end go through that vertex instead. */
    private const val SNAP = 0.02f

    /** A whole gesture is one edit. Insert visible bends before splitting the connecting segments. */
    fun path(mesh: MeshData, transform: Mat4, stroke: KnifeStroke): Result? {
        if (stroke.bends.size > 7) return null
        fun world(data: MeshData) = List(data.vertexCount) {
            transform.transformPoint(ElementEditing.position(data.vertices, it))
        }
        if (stroke.bends.isEmpty()) return cut(mesh, world(mesh), stroke)
        var current = mesh
        val start = HalfEdgeMesh.fromMeshData(mesh)
        for (ray in stroke.bends) {
            current = anchor(current, world(current), stroke.eye, ray)
        }
        val rays = listOf(stroke.from) + stroke.bends + stroke.to
        val selected = LinkedHashSet<Pair<Int, Int>>()
        for ((a, b) in rays.zipWithNext()) {
            val result = cut(current, world(current), KnifeStroke(stroke.eye, a, b)) ?: continue
            current = result.mesh
            selected.addAll(result.edges)
        }
        if (current === mesh || current.triangleCount > 200_000) return null
        val end = HalfEdgeMesh.fromMeshData(current)
        if (end.nonManifoldEdgeCount > start.nonManifoldEdgeCount ||
            end.degenerateTriangleCount > start.degenerateTriangleCount ||
            (start.isClosedManifold && !end.isClosedManifold)) return null
        // A later segment may split an earlier selected edge. Keep only real edges.
        val surviving = LinkedHashSet<Pair<Int, Int>>()
        for (i in current.indices.indices) {
            val a = current.indices[i]
            val b = current.indices[if (i % 3 == 2) i - 2 else i + 1]
            if ((a to b) in selected) surviving.add(a to b)
            else if ((b to a) in selected) surviving.add(b to a)
        }
        return Result(current, surviving.toList())
    }

    private fun anchor(mesh: MeshData, world: List<Vec3>, eye: Vec3, ray: Vec3): MeshData {
        val (triangle, distance) = ElementEditing.nearestTriangle(mesh, world, eye, ray) ?: return mesh
        val c = IntArray(3) { mesh.indices[3 * triangle + it] }
        val a = world[c[0]]
        val ab = world[c[1]] - a
        val ac = world[c[2]] - a
        val ap = eye + ray * distance - a
        val n = ab.cross(ac)
        if (n.lengthSquared() < 1e-18f) return mesh
        val y = ap.cross(ac).dot(n) / n.lengthSquared()
        val z = ab.cross(ap).dot(n) / n.lengthSquared()
        val weights = floatArrayOf(1f - y - z, y, z)
        if (weights.max() > 0.9999f || weights.any { !it.isFinite() }) return mesh
        val smallest = weights.indices.minBy { weights[it] }
        if (weights[smallest] < 1e-4f) {
            // Split both incident faces, preserving distinct UVs along a seam.
            val topo = HalfEdgeMesh.fromMeshData(mesh)
            val u = topo.vertexOf(c[(smallest + 1) % 3])
            val v = topo.vertexOf(c[(smallest + 2) % 3])
            val t = weights[(smallest + 2) % 3] / (1f - weights[smallest])
            if (t !in 0.0001f..0.9999f) return mesh
            val split = MeshSplit(mesh, topo)
            val indices = ArrayList<Int>()
            for (base in mesh.indices.indices step 3) {
                fun at(i: Int) = mesh.indices[base + i % 3]
                val k = (0..2).firstOrNull {
                    val first = topo.vertexOf(at(it))
                    val second = topo.vertexOf(at(it + 1))
                    (first == u && second == v) || (first == v && second == u)
                }
                if (k == null) repeat(3) { indices.add(at(it)) }
                else {
                    val x = at(k)
                    val other = at(k + 1)
                    val opposite = at(k + 2)
                    val mid = if (topo.vertexOf(x) == u) split.point(x, other, t) else split.point(other, x, t)
                    indices.addAll(listOf(x, mid, opposite, mid, other, opposite))
                }
            }
            return split.build(indices, emptyList()).first
        }

        fun interpolate(data: FloatArray, stride: Int): FloatArray {
            val out = data.copyOf((mesh.vertexCount + 1) * stride)
            for (ch in 0 until stride) for (i in 0..2) {
                out[mesh.vertexCount * stride + ch] += weights[i] * data.getOrElse(c[i] * stride + ch) { 0f }
            }
            return out
        }
        val mid = mesh.vertexCount
        val normals = interpolate(mesh.normals, 3)
        val normal = ElementEditing.position(normals, mid).normalized()
        normals[mid * 3] = normal.x
        normals[mid * 3 + 1] = normal.y
        normals[mid * 3 + 2] = normal.z
        val bones = LinkedHashMap<String, Float>()
        for (i in 0..2) for (w in mesh.weights[c[i]].orEmpty()) {
            bones.merge(w.boneId, weights[i] * w.weight, Float::plus)
        }
        val sum = bones.values.sum()
        val skin = if (sum > 1e-6f) mesh.weights + (mid to bones.map { VertexWeight(it.key, it.value / sum) }) else mesh.weights
        val indices = mesh.indices + intArrayOf(c[1], c[2], mid, c[2], c[0], mid)
        indices[triangle * 3 + 2] = mid
        return mesh.copy(vertices = interpolate(mesh.vertices, 3), normals = normals,
            uvs = interpolate(mesh.uvs, 2), indices = indices, weights = skin,
            vertexColors = mesh.vertexColors?.let { interpolate(it, it.size / mid) })
    }

    /** [world] is the world position of every render vertex. Returns null when nothing is crossed. */
    fun cut(mesh: MeshData, world: List<Vec3>, stroke: KnifeStroke): Result? {
        if (world.size != mesh.vertexCount) return null
        val normal = stroke.from.cross(stroke.to)
        if (normal.length() < 1e-6f) return null
        val plane = normal.normalized()
        // Both point into the wedge between the two rays.
        val afterFrom = plane.cross(stroke.from)
        val beforeTo = stroke.to.cross(plane)

        val topology = HalfEdgeMesh.fromMeshData(mesh)
        // Signed distance to the plane per topological vertex; 0 means the cut runs through it.
        val side = FloatArray(topology.vertexCount)
        for (v in world.indices) {
            val offset = world[v] - stroke.eye
            val d = offset.dot(plane)
            side[topology.vertexOf(v)] = if (abs(d) <= offset.length() * 1e-5f) 0f else d
        }
        fun crosses(a: Int, b: Int) = side[a] * side[b] < 0f

        for (i in mesh.indices.indices) {
            val a = topology.vertexOf(mesh.indices[i])
            val b = topology.vertexOf(mesh.indices[if (i % 3 == 2) i - 2 else i + 1])
            if (!crosses(a, b)) continue
            val t = side[a] / (side[a] - side[b])
            if (t < SNAP) side[a] = 0f else if (t > 1f - SNAP) side[b] = 0f
        }

        val split = MeshSplit(mesh, topology)
        val decided = HashMap<Long, Float?>()

        /** The new vertex on the edge between two render vertices, or null if it is not cut there. */
        fun cutPoint(u: Int, v: Int): Int? {
            val a = topology.vertexOf(u)
            val b = topology.vertexOf(v)
            if (!crosses(a, b)) return null
            val low = minOf(a, b)
            val key = (low.toLong() shl 32) or maxOf(a, b).toLong()
            // Decided once per edge, so the triangles on both sides always agree.
            val fromLow = decided.getOrPut(key) {
                val first = if (a == low) u else v
                val second = if (a == low) v else u
                val t = side[low] / (side[low] - side[maxOf(a, b)])
                val point = world[first] + (world[second] - world[first]) * t
                val direction = point - stroke.eye
                t.takeIf {
                    direction.dot(afterFrom) >= 0f && direction.dot(beforeTo) >= 0f &&
                        ElementEditing.visible(mesh, world, stroke.eye, point)
                }
            } ?: return null
            return split.point(u, v, if (a == low) fromLow else 1f - fromLow)
        }

        val triangles = ArrayList<Int>(mesh.indices.size)
        fun emit(vararg v: Int) = v.forEach { triangles.add(it) }
        val edges = ArrayList<Pair<Int, Int>>()
        var cuts = 0
        for (t in 0 until mesh.triangleCount) {
            val c = IntArray(3) { mesh.indices[t * 3 + it] }
            val flat = c.map { topology.vertexOf(it) }.toSet().size < 3
            val m = Array(3) { if (flat) null else cutPoint(c[it], c[(it + 1) % 3]) }
            val count = m.count { it != null }
            when (count) {
                1 -> {
                    val k = m.indexOfFirst { it != null }
                    val mid = m[k]!!
                    val apex = c[(k + 2) % 3]
                    emit(c[k], mid, apex)
                    emit(mid, c[(k + 1) % 3], apex)
                    if (side[topology.vertexOf(apex)] == 0f) edges.add(mid to apex)
                }
                2 -> {
                    // k is the edge that stays whole.
                    val k = m.indexOfFirst { it == null }
                    val c0 = c[(k + 1) % 3]
                    val c1 = c[(k + 2) % 3]
                    val c2 = c[k]
                    val first = m[(k + 1) % 3]!!
                    val second = m[(k + 2) % 3]!!
                    emit(first, c1, second)
                    // The remaining quad is split along its shorter diagonal.
                    fun at(u: Int, v: Int) = world[u] + (world[v] - world[u]) *
                        (side[topology.vertexOf(u)] / (side[topology.vertexOf(u)] - side[topology.vertexOf(v)]))
                    if ((at(c0, c1) - world[c2]).length() <= (at(c1, c2) - world[c0]).length()) {
                        emit(c0, first, c2)
                        emit(first, second, c2)
                    } else {
                        emit(c0, first, second)
                        emit(c0, second, c2)
                    }
                    edges.add(first to second)
                }
                else -> emit(c[0], c[1], c[2])
            }
            if (count > 0) cuts++
        }
        if (cuts == 0) return null
        val (result, newEdges) = split.build(triangles, edges)
        return Result(result, newEdges)
    }
}
