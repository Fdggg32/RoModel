package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import kotlin.math.abs

/**
 * Merge and dissolve on a selection of render vertices. Both return null instead of producing an
 * empty mesh or adding a non-manifold edge, and keep UVs, colors and weights.
 */
object MergeDissolve {

    /** Collapses the selected vertices to their centre and removes the triangles that vanish. */
    fun mergeAtCenter(mesh: MeshData, selected: Set<Int>): MeshData? {
        if (selected.any { it !in 0 until mesh.vertexCount }) return null
        val distinct = selected.map { position(mesh, it) }.distinct()
        if (distinct.size < 2) return null
        var centre = Vec3.ZERO
        for (p in distinct) centre += p
        centre = centre / distinct.size.toFloat()

        val vertices = mesh.vertices.copyOf()
        for (v in selected) {
            vertices[v * 3] = centre.x
            vertices[v * 3 + 1] = centre.y
            vertices[v * 3 + 2] = centre.z
        }
        val moved = mesh.copy(vertices = vertices, weights = sharedWeights(mesh, selected))
        val topology = HalfEdgeMesh.fromMeshData(moved)

        // Drop collapsed triangles, and pairs folded flat onto each other.
        val byCorners = LinkedHashMap<List<Int>, MutableList<IntArray>>()
        for (t in 0 until mesh.triangleCount) {
            val corners = IntArray(3) { mesh.indices[t * 3 + it] }
            val ids = corners.map { topology.vertexOf(it) }
            if (ids.toSet().size < 3) continue
            byCorners.getOrPut(ids.sorted()) { ArrayList() }.add(corners)
        }
        val kept = byCorners.values.filter { it.size == 1 }.flatten()
        return finish(mesh, moved, kept, selected)
    }

    /**
     * Removes each selected vertex and fills the hole it leaves with new triangles. Fails as a
     * whole if any of them cannot be removed cleanly.
     */
    fun dissolveVertices(mesh: MeshData, selected: Set<Int>): MeshData? {
        if (selected.isEmpty() || selected.any { it !in 0 until mesh.vertexCount }) return null
        var result = mesh
        // Render indices change after every step, so find each vertex again by position.
        for (target in selected.map { position(mesh, it) }.distinct()) {
            val v = (0 until result.vertexCount).firstOrNull { position(result, it) == target } ?: continue
            result = dissolveOne(result, v) ?: return null
        }
        return result.takeIf { it !== mesh }
    }

    private class Corner(val render: Int, val id: Int)

    private fun dissolveOne(mesh: MeshData, vertex: Int): MeshData? {
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        val id = topology.vertexOf(vertex)
        val others = ArrayList<IntArray>()
        val fan = ArrayList<IntArray>()
        // The edge opposite the removed vertex in each fan triangle, keeping its winding.
        val next = HashMap<Int, Pair<Corner, Corner>>()
        val ends = HashSet<Int>()
        for (t in 0 until mesh.triangleCount) {
            val corners = IntArray(3) { mesh.indices[t * 3 + it] }
            val k = (0 until 3).firstOrNull { topology.vertexOf(corners[it]) == id }
            if (k == null) {
                others.add(corners)
                continue
            }
            fan.add(corners)
            val a = corners[(k + 1) % 3]
            val b = corners[(k + 2) % 3]
            val from = Corner(a, topology.vertexOf(a))
            val to = Corner(b, topology.vertexOf(b))
            if (next.put(from.id, from to to) != null || !ends.add(to.id)) return null
        }
        if (fan.isEmpty()) return null

        // One closed ring for an inner vertex, or one open chain for a vertex on a border.
        val starts = next.keys.filter { it !in ends }
        if (starts.size > 1) return null
        var at = starts.firstOrNull() ?: next.keys.first()
        val ring = ArrayList<Corner>()
        var steps = 0
        while (steps < next.size) {
            val (from, to) = next[at] ?: break
            ring.add(from)
            at = to.id
            steps++
            if (steps == next.size && starts.isNotEmpty()) ring.add(to)
        }
        if (steps != next.size || (starts.isEmpty() && at != ring.first().id)) return null

        val filled = if (ring.size < 3) emptyList() else
            triangulate(ring.map { position(mesh, it.render) }) ?: return null
        val triangles = filled.map { tri -> IntArray(3) { ring[tri[it]].render } }

        // A flat-shaded corner gets its own vertices, so neighbouring faces keep their normals.
        val copies = (0 until mesh.vertexCount).filter { topology.vertexOf(it) == id }
        val hard = copies.map { normal(mesh, it) }.distinct().size > 1
        val source = ArrayList<Int>()
        val flat = ArrayList<Vec3>()
        val added = if (!hard) triangles else triangles.map { tri ->
            val n = (position(mesh, tri[1]) - position(mesh, tri[0]))
                .cross(position(mesh, tri[2]) - position(mesh, tri[0])).normalized()
            IntArray(3) { i ->
                source.add(tri[i])
                flat.add(n)
                mesh.vertexCount + source.size - 1
            }
        }
        val extended = if (source.isEmpty()) mesh else append(mesh, source, flat)
        val touched = if (hard) emptySet() else ring.mapTo(HashSet()) { it.render }
        return finish(mesh, extended, others + added, touched)
    }

    /** Ear clipping in the plane of the polygon; returns corner triples or null. */
    internal fun triangulate(points: List<Vec3>): List<IntArray>? {
        var normal = Vec3.ZERO
        for (i in points.indices) normal += points[i].cross(points[(i + 1) % points.size])
        if (normal.length() < 1e-9f) return null
        normal = normal.normalized()
        fun turn(a: Vec3, b: Vec3, c: Vec3) = (b - a).cross(c - a).dot(normal)

        val left = points.indices.toMutableList()
        val result = ArrayList<IntArray>()
        while (left.size > 3) {
            var best = -1
            var bestShape = 0f
            for (i in left.indices) {
                val a = left[(i + left.size - 1) % left.size]
                val b = left[i]
                val c = left[(i + 1) % left.size]
                val area = turn(points[a], points[b], points[c])
                if (area <= 1e-9f) continue
                val blocked = left.any { p ->
                    p != a && p != b && p != c &&
                        turn(points[a], points[b], points[p]) >= -1e-9f &&
                        turn(points[b], points[c], points[p]) >= -1e-9f &&
                        turn(points[c], points[a], points[p]) >= -1e-9f
                }
                if (blocked) continue
                // Prefer the roundest ear, which avoids slivers.
                val edges = (points[b] - points[a]).lengthSquared() +
                    (points[c] - points[b]).lengthSquared() + (points[a] - points[c]).lengthSquared()
                val shape = area / edges
                if (shape > bestShape) {
                    bestShape = shape
                    best = i
                }
            }
            if (best < 0) return null
            result.add(intArrayOf(left[(best + left.size - 1) % left.size], left[best], left[(best + 1) % left.size]))
            left.removeAt(best)
        }
        result.add(intArrayOf(left[0], left[1], left[2]))
        return result
    }

    /** All copies of one position need the same skin weights, or the surface tears when posed. */
    private fun sharedWeights(mesh: MeshData, selected: Set<Int>): Map<Int, List<VertexWeight>> {
        if (selected.none { it in mesh.weights }) return mesh.weights
        val total = LinkedHashMap<String, Float>()
        for (v in selected) for (w in mesh.weights[v].orEmpty()) total.merge(w.boneId, w.weight, Float::plus)
        val sum = total.values.sum()
        if (abs(sum) < 1e-6f) return mesh.weights
        val average = total.map { VertexWeight(it.key, it.value / sum) }
        return mesh.weights + selected.associateWith { average }
    }

    internal fun append(mesh: MeshData, source: List<Int>, normals: List<Vec3>): MeshData {
        val count = mesh.vertexCount
        fun grow(data: FloatArray, stride: Int) = FloatArray((count + source.size) * stride) {
            if (it < data.size) data[it] else {
                val i = it / stride - count
                data.getOrElse(source[i] * stride + it % stride) { 0f }
            }
        }
        val grownNormals = grow(mesh.normals, 3)
        normals.forEachIndexed { i, n ->
            val at = (count + i) * 3
            grownNormals[at] = n.x
            grownNormals[at + 1] = n.y
            grownNormals[at + 2] = n.z
        }
        val weights = LinkedHashMap(mesh.weights)
        source.forEachIndexed { i, from -> mesh.weights[from]?.let { weights[count + i] = it } }
        val colors = mesh.vertexColors?.let { grow(it, it.size / count) }
        return mesh.copy(
            vertices = grow(mesh.vertices, 3),
            normals = grownNormals,
            uvs = grow(mesh.uvs, 2),
            vertexColors = colors,
            weights = weights
        )
    }

    /** Builds the result without unused vertices, or null if it would damage the surface. */
    internal fun finish(before: MeshData, mesh: MeshData, triangles: List<IntArray>, touched: Set<Int>): MeshData? {
        if (triangles.isEmpty()) return null
        val remap = LinkedHashMap<Int, Int>()
        val indices = IntArray(triangles.size * 3)
        var i = 0
        for (tri in triangles) for (v in tri) indices[i++] = remap.getOrPut(v) { remap.size }
        val used = remap.keys.toIntArray()

        fun pick(data: FloatArray, stride: Int) =
            FloatArray(used.size * stride) { data.getOrElse(used[it / stride] * stride + it % stride) { 0f } }

        val weights = LinkedHashMap<Int, List<VertexWeight>>()
        used.forEachIndexed { new, old -> mesh.weights[old]?.let { weights[new] = it } }
        val result = MeshData(
            vertices = pick(mesh.vertices, 3),
            normals = pick(mesh.normals, 3),
            uvs = pick(mesh.uvs, 2),
            indices = indices,
            vertexColors = mesh.vertexColors?.let { pick(it, it.size / mesh.vertexCount) },
            weights = weights
        )
        val old = HalfEdgeMesh.fromMeshData(before)
        val new = HalfEdgeMesh.fromMeshData(result)
        if (new.nonManifoldEdgeCount > old.nonManifoldEdgeCount) return null
        // Two faces on the same three points are a flattened, zero-volume surface.
        if (stackedFaces(result, new) > stackedFaces(before, old)) return null

        // Refresh normals only around the edit.
        val moved = touched.mapNotNullTo(HashSet()) { remap[it] }
        if (moved.isEmpty()) return result
        val recomputed = result.recomputeNormals().normals
        val normals = result.normals.copyOf()
        for (v in moved) for (c in 0 until 3) normals[v * 3 + c] = recomputed[v * 3 + c]
        return result.copy(normals = normals)
    }

    private fun stackedFaces(mesh: MeshData, topology: HalfEdgeMesh): Int {
        val seen = HashSet<List<Int>>()
        return (0 until mesh.triangleCount).count { t ->
            !seen.add((0 until 3).map { topology.vertexOf(mesh.indices[t * 3 + it]) }.sorted())
        }
    }

    private fun position(mesh: MeshData, v: Int) = ElementEditing.position(mesh.vertices, v)

    private fun normal(mesh: MeshData, v: Int) = ElementEditing.position(mesh.normals, v)
}
