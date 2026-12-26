package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import kotlin.math.abs

/**
 * A straight stroke drawn across the view, as two world space rays from [eye]. The cut follows the
 * plane through both rays, only between them and only where the surface can be seen.
 */
data class KnifeStroke(val eye: Vec3, val from: Vec3, val to: Vec3)

object Knife {

    /** [edges] holds the render vertex pairs of the new edges. */
    class Result(val mesh: MeshData, val edges: List<Pair<Int, Int>>)

    /** Cuts closer than this fraction of an edge to its end go through that vertex instead. */
    private const val SNAP = 0.02f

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
