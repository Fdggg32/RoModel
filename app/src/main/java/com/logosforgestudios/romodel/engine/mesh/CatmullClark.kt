package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight

/**
 * One level of Catmull-Clark subdivision surface over the quads and triangles [LoopCut] infers.
 * Positions follow the smooth surface; UVs, colors and weights are interpolated inside each face,
 * so seams stay where they were. Open borders follow the border curve and keep sharp corners.
 */
object CatmullClark {

    const val MAX_TRIANGLES = 200_000

    /** Each valid triangle yields at least four triangles per level. Check before allocating. */
    fun levels(mesh: MeshData, count: Int): MeshData? {
        if (count !in 1..3 || mesh.triangleCount.toLong() * (1 shl (2 * count)) > MAX_TRIANGLES) return null
        var current = mesh
        repeat(count) { current = subdivide(current) ?: return null }
        return current
    }

    /** Returns null for non-manifold meshes and results over [MAX_TRIANGLES]. */
    fun subdivide(mesh: MeshData): MeshData? {
        if (mesh.triangleCount == 0) return null
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        if (topology.nonManifoldEdgeCount > 0) return null
        val faces = LoopCut.faces(mesh, topology)
        if (faces.sumOf { it.corners.size * 2L } > MAX_TRIANGLES) return null
        fun id(v: Int) = topology.vertexOf(v)
        fun key(a: Int, b: Int): Long = (minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()

        val old = arrayOfNulls<Vec3>(topology.vertexCount)
        for (v in 0 until mesh.vertexCount) if (old[id(v)] == null) old[id(v)] = ElementEditing.position(mesh.vertices, v)
        fun at(vertex: Int) = old[vertex]!!

        class Edge(val a: Int, val b: Int) {
            val faces = ArrayList<Int>(2)
            val middle get() = (at(a) + at(b)) * 0.5f
        }

        val facePoints = faces.map { face ->
            face.corners.fold(Vec3.ZERO) { sum, v -> sum + at(id(v)) } / face.corners.size.toFloat()
        }
        val edges = LinkedHashMap<Long, Edge>()
        val facesAt = Array(topology.vertexCount) { ArrayList<Int>() }
        faces.forEachIndexed { f, face ->
            val c = face.corners
            for (i in c.indices) {
                val a = id(c[i])
                val b = id(c[(i + 1) % c.size])
                edges.getOrPut(key(a, b)) { Edge(a, b) }.faces.add(f)
                facesAt[a].add(f)
            }
        }
        val edgesAt = Array(topology.vertexCount) { ArrayList<Edge>() }
        for (edge in edges.values) {
            edgesAt[edge.a].add(edge)
            edgesAt[edge.b].add(edge)
        }

        fun edgePoint(edge: Edge): Vec3 =
            if (edge.faces.size != 2) edge.middle
            else (at(edge.a) + at(edge.b) + facePoints[edge.faces[0]] + facePoints[edge.faces[1]]) * 0.25f

        val moved = Array(topology.vertexCount) { v ->
            val around = edgesAt[v]
            if (around.isEmpty()) return@Array old[v] ?: Vec3.ZERO
            val p = at(v)
            val border = around.filter { it.faces.size != 2 }
            if (border.isNotEmpty()) {
                // A border vertex only one face touches is a corner and stays.
                if (border.size != 2 || facesAt[v].size < 2) p
                else {
                    val ends = border.fold(Vec3.ZERO) { sum, e -> sum + at(if (e.a == v) e.b else e.a) }
                    p * 0.75f + ends * 0.125f
                }
            } else {
                val n = around.size.toFloat()
                val f = facesAt[v].fold(Vec3.ZERO) { sum, face -> sum + facePoints[face] } / facesAt[v].size.toFloat()
                val r = around.fold(Vec3.ZERO) { sum, e -> sum + e.middle } / n
                (f + r * 2f + p * (n - 3f)) / n
            }
        }

        // Render vertices: a position ("spot") plus the old vertices whose attributes they average.
        val spots = ArrayList<Vec3>()
        val spotOf = ArrayList<Int>()
        val sources = ArrayList<IntArray>()
        val vertexSpot = HashMap<Int, Int>()
        val edgeSpot = HashMap<Long, Int>()
        val made = HashMap<List<Int>, Int>()
        fun spot(point: Vec3): Int {
            spots.add(point)
            return spots.size - 1
        }
        fun vertex(identity: List<Int>, spot: Int, from: IntArray) = made.getOrPut(identity) {
            spotOf.add(spot)
            sources.add(from)
            spotOf.size - 1
        }

        val indices = ArrayList<Int>()
        faces.forEachIndexed { f, face ->
            val c = face.corners
            val n = c.size
            val centre = vertex(listOf(2, f), spot(facePoints[f]), c)
            val corners = IntArray(n) { i ->
                val v = id(c[i])
                vertex(listOf(0, c[i]), vertexSpot.getOrPut(v) { spot(moved[v]) }, intArrayOf(c[i]))
            }
            val middles = IntArray(n) { i ->
                val u = c[i]
                val w = c[(i + 1) % n]
                val k = key(id(u), id(w))
                val s = edgeSpot.getOrPut(k) { spot(edgePoint(edges.getValue(k))) }
                vertex(listOf(1, minOf(u, w), maxOf(u, w)), s, intArrayOf(u, w))
            }
            for (i in 0 until n) {
                val quad = intArrayOf(corners[i], middles[i], centre, middles[(i + n - 1) % n])
                for (k in intArrayOf(0, 1, 2, 0, 2, 3)) indices.add(quad[k])
            }
        }

        // Smooth normals across every copy of a position, including UV seams.
        val spotNormals = Array(spots.size) { Vec3.ZERO }
        for (t in indices.indices step 3) {
            val (a, b, d) = Triple(spotOf[indices[t]], spotOf[indices[t + 1]], spotOf[indices[t + 2]])
            val normal = (spots[b] - spots[a]).cross(spots[d] - spots[a])
            for (s in intArrayOf(a, b, d)) spotNormals[s] += normal
        }

        val count = spotOf.size
        fun average(data: FloatArray, stride: Int) = FloatArray(count * stride) {
            val from = sources[it / stride]
            val c = it % stride
            var sum = 0f
            for (v in from) sum += data.getOrElse(v * stride + c) { 0f }
            sum / from.size
        }
        val vertices = FloatArray(count * 3)
        val normals = FloatArray(count * 3)
        val weights = LinkedHashMap<Int, List<VertexWeight>>()
        for (v in 0 until count) {
            val p = spots[spotOf[v]]
            val normal = spotNormals[spotOf[v]].normalized()
            vertices[v * 3] = p.x
            vertices[v * 3 + 1] = p.y
            vertices[v * 3 + 2] = p.z
            normals[v * 3] = normal.x
            normals[v * 3 + 1] = normal.y
            normals[v * 3 + 2] = normal.z
            val total = LinkedHashMap<String, Float>()
            for (from in sources[v]) for (w in mesh.weights[from].orEmpty()) total.merge(w.boneId, w.weight, Float::plus)
            val sum = total.values.sum()
            if (sum > 1e-6f) weights[v] = total.map { VertexWeight(it.key, it.value / sum) }
        }
        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = average(mesh.uvs, 2),
            indices = indices.toIntArray(),
            vertexColors = mesh.vertexColors?.let { average(it, it.size / mesh.vertexCount) },
            weights = weights
        )
    }
}
