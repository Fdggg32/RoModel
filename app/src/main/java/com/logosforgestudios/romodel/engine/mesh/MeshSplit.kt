package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight

/** New vertices placed on existing edges, with every attribute interpolated. Used by loop cut and knife. */
internal class MeshSplit(private val mesh: MeshData, private val topology: HalfEdgeMesh) {

    private class Point(val from: Int, val to: Int, val t: Float)

    private val oldCount = mesh.vertexCount
    private val added = ArrayList<Point>()
    private val cache = HashMap<Triple<Int, Int, Int>, Int>()

    /** Vertex at fraction [t] of the way from [u] to [v]. Each side of a seam gets its own copy. */
    fun point(u: Int, v: Int, t: Float, slot: Int = 0): Int {
        // Same direction for every copy of an edge, so both sides of a seam land on one position.
        val flip = topology.vertexOf(u) > topology.vertexOf(v)
        val from = if (flip) v else u
        val to = if (flip) u else v
        return cache.getOrPut(Triple(from, to, slot)) {
            added.add(Point(from, to, if (flip) 1f - t else t))
            oldCount + added.size - 1
        }
    }

    /**
     * The mesh made of [triangles] (old vertices or ones returned by [point]) without unused
     * vertices, plus [edges] renumbered to match.
     */
    fun build(triangles: List<Int>, edges: List<Pair<Int, Int>>): Pair<MeshData, List<Pair<Int, Int>>> {
        // Retain the original order without sorting the full index buffer on every knife segment.
        val remap = IntArray(oldCount + added.size) { -1 }
        var count = 0
        for (v in triangles) if (remap[v] < 0) {
            remap[v] = 0
            count++
        }
        val used = IntArray(count)
        var next = 0
        for (v in remap.indices) if (remap[v] >= 0) {
            used[next] = v
            remap[v] = next++
        }

        fun blend(data: FloatArray, stride: Int) = FloatArray(used.size * stride) {
            val v = used[it / stride]
            val c = it % stride
            if (v < oldCount) {
                data.getOrElse(v * stride + c) { 0f }
            } else {
                val p = added[v - oldCount]
                val a = data.getOrElse(p.from * stride + c) { 0f }
                val b = data.getOrElse(p.to * stride + c) { 0f }
                a + (b - a) * p.t
            }
        }

        val normals = blend(mesh.normals, 3)
        val weights = LinkedHashMap<Int, List<VertexWeight>>()
        used.forEachIndexed { new, v ->
            if (v < oldCount) {
                mesh.weights[v]?.let { weights[new] = it }
                return@forEachIndexed
            }
            val n = Vec3(normals[new * 3], normals[new * 3 + 1], normals[new * 3 + 2]).normalized()
            normals[new * 3] = n.x
            normals[new * 3 + 1] = n.y
            normals[new * 3 + 2] = n.z
            val p = added[v - oldCount]
            val total = LinkedHashMap<String, Float>()
            for (w in mesh.weights[p.from].orEmpty()) total.merge(w.boneId, w.weight * (1f - p.t), Float::plus)
            for (w in mesh.weights[p.to].orEmpty()) total.merge(w.boneId, w.weight * p.t, Float::plus)
            val sum = total.values.sum()
            if (sum > 1e-6f) weights[new] = total.map { VertexWeight(it.key, it.value / sum) }
        }

        val result = MeshData(
            vertices = blend(mesh.vertices, 3),
            normals = normals,
            uvs = blend(mesh.uvs, 2),
            indices = IntArray(triangles.size) { remap[triangles[it]] },
            vertexColors = mesh.vertexColors?.let { blend(it, it.size / oldCount) },
            weights = weights
        )
        return result to edges.map { remap[it.first] to remap[it.second] }
    }
}
