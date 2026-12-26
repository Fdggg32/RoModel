package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import kotlin.math.abs

/**
 * Cuts a loop through the middle of a ring of quads.
 *
 * Meshes are stored as triangles, so quads are inferred: two neighbouring triangles whose union is
 * close to a rectangle. The ring stops at a triangle (which is split, leaving no T-junction) or at
 * a border.
 */
object LoopCut {

    /** [loop] holds the render vertex pairs of the new edges. */
    class Result(val mesh: MeshData, val loop: List<Pair<Int, Int>>)

    /**
     * Largest |cos| allowed for a quad corner: about 41 to 139 degrees when both triangles lie in one
     * plane, 76 to 104 on a curved surface, where a looser limit would pair sphere triangles.
     */
    private const val MAX_FLAT_CORNER_COS = 0.75f
    private const val MAX_CURVED_CORNER_COS = 0.25f

    /** Smallest dot of the two triangle normals, about 40 degrees. */
    private const val MIN_NORMAL_DOT = 0.76f

    /** A quad (4 render corners, in winding order) or a lone triangle (3). */
    private class Face(val corners: IntArray, val triangles: IntArray)

    /** Returns null when the edge (given by two render vertices) has no ring to cut. */
    fun cut(mesh: MeshData, a: Int, b: Int): Result? {
        if (a !in 0 until mesh.vertexCount || b !in 0 until mesh.vertexCount) return null
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        fun id(v: Int) = topology.vertexOf(v)
        fun key(u: Int, v: Int): Long = (minOf(id(u), id(v)).toLong() shl 32) or maxOf(id(u), id(v)).toLong()

        val faces = faces(mesh, topology)
        val byEdge = HashMap<Long, MutableList<Face>>()
        for (face in faces) {
            val c = face.corners
            for (i in c.indices) byEdge.getOrPut(key(c[i], c[(i + 1) % c.size])) { ArrayList(2) }.add(face)
        }

        val start = key(a, b)
        val first = byEdge[start] ?: return null // also rejects quad diagonals
        if (first.size > 2 || first.none { it.corners.size == 4 }) return null

        // Each visited face with the position (k) of the edge the ring enters it through.
        val ring = LinkedHashMap<Face, Int>()
        var closed = false
        for (side in first) {
            if (closed) break
            var face: Face? = side
            var edge = start
            while (face != null) {
                val c = face.corners
                val k = c.indices.first { key(c[it], c[(it + 1) % c.size]) == edge }
                if (ring.put(face, k) != null) return null // the ring crosses itself
                if (c.size == 3) break
                edge = key(c[(k + 2) % 4], c[(k + 3) % 4])
                if (edge == start) {
                    closed = true
                    break
                }
                val around = byEdge.getValue(edge)
                if (around.size > 2) return null
                face = around.firstOrNull { it !== face }
            }
        }
        return build(mesh, faces, ring)
    }

    private fun build(mesh: MeshData, faces: List<Face>, ring: Map<Face, Int>): Result {
        val oldCount = mesh.vertexCount
        val added = ArrayList<Pair<Int, Int>>()
        val cache = HashMap<Pair<Int, Int>, Int>()
        fun middle(u: Int, v: Int): Int {
            val pair = minOf(u, v) to maxOf(u, v)
            return cache.getOrPut(pair) {
                added.add(pair)
                oldCount + added.size - 1
            }
        }

        val triangles = ArrayList<Int>()
        fun emit(vararg v: Int) = v.forEach { triangles.add(it) }
        val loop = ArrayList<Pair<Int, Int>>()
        val replaced = HashSet<Int>()
        for ((face, k) in ring) {
            face.triangles.forEach { replaced.add(it) }
            val c = face.corners
            fun at(i: Int) = c[(k + i) % c.size]
            val m = middle(at(0), at(1))
            if (c.size == 3) {
                emit(at(0), m, at(2))
                emit(m, at(1), at(2))
            } else {
                val n = middle(at(2), at(3))
                emit(at(0), m, n)
                emit(at(0), n, at(3))
                emit(m, at(1), at(2))
                emit(m, at(2), n)
                loop.add(m to n)
            }
        }
        for (t in 0 until mesh.triangleCount) {
            if (t !in replaced) for (i in 0 until 3) triangles.add(mesh.indices[t * 3 + i])
        }

        // Append the midpoints, then drop vertices no triangle uses any more.
        val remap = LinkedHashMap<Int, Int>()
        for (v in triangles.sorted()) remap.getOrPut(v) { remap.size }
        val used = remap.keys.toIntArray()

        fun blend(data: FloatArray, stride: Int) = FloatArray(used.size * stride) {
            val v = used[it / stride]
            val c = it % stride
            if (v < oldCount) {
                data.getOrElse(v * stride + c) { 0f }
            } else {
                val (p, q) = added[v - oldCount]
                (data.getOrElse(p * stride + c) { 0f } + data.getOrElse(q * stride + c) { 0f }) * 0.5f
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
            val (p, q) = added[v - oldCount]
            val total = LinkedHashMap<String, Float>()
            for (w in mesh.weights[p].orEmpty() + mesh.weights[q].orEmpty()) {
                total.merge(w.boneId, w.weight, Float::plus)
            }
            val sum = total.values.sum()
            if (sum > 1e-6f) weights[new] = total.map { VertexWeight(it.key, it.value / sum) }
        }

        val result = MeshData(
            vertices = blend(mesh.vertices, 3),
            normals = normals,
            uvs = blend(mesh.uvs, 2),
            indices = IntArray(triangles.size) { remap.getValue(triangles[it]) },
            vertexColors = mesh.vertexColors?.let { blend(it, it.size / oldCount) },
            weights = weights
        )
        return Result(result, loop.map { remap.getValue(it.first) to remap.getValue(it.second) })
    }

    /** Pairs triangles into quads, best shaped first; the rest stay triangles. */
    private fun faces(mesh: MeshData, topology: HalfEdgeMesh): List<Face> {
        fun corner(t: Int, k: Int) = mesh.indices[t * 3 + k % 3]
        fun id(v: Int) = topology.vertexOf(v)
        fun position(v: Int) = ElementEditing.position(mesh.vertices, v)
        fun normal(t: Int) = (position(corner(t, 1)) - position(corner(t, 0)))
            .cross(position(corner(t, 2)) - position(corner(t, 0))).normalized()

        val valid = (0 until mesh.triangleCount).filter { t ->
            (0 until 3).map { id(corner(t, it)) }.toSet().size == 3
        }
        val sides = HashMap<Pair<Int, Int>, Pair<Int, Int>>() // directed edge to (triangle, k)
        for (t in valid) for (k in 0 until 3) sides[id(corner(t, k)) to id(corner(t, k + 1))] = t to k

        class Candidate(val score: Float, val face: Face)
        val candidates = ArrayList<Candidate>()
        for (t in valid) for (k in 0 until 3) {
            val (other, j) = sides[id(corner(t, k + 1)) to id(corner(t, k))] ?: continue
            if (other <= t) continue
            // A UV seam or hard edge along the diagonal keeps the triangles apart.
            if (!sameAttributes(mesh, corner(t, k), corner(other, j + 1)) ||
                !sameAttributes(mesh, corner(t, k + 1), corner(other, j))
            ) continue
            val bend = normal(t).dot(normal(other))
            if (bend < MIN_NORMAL_DOT) continue
            val quad = intArrayOf(corner(t, k + 1), corner(t, k + 2), corner(t, k), corner(other, j + 2))
            if (quad.map { id(it) }.toSet().size < 4) continue
            var worst = 0f
            var total = 0f
            for (i in 0 until 4) {
                val p = position(quad[i])
                val cos = abs(
                    (position(quad[(i + 1) % 4]) - p).normalized().dot((position(quad[(i + 3) % 4]) - p).normalized())
                )
                worst = maxOf(worst, cos)
                total += cos
            }
            if (worst > if (bend > 0.999f) MAX_FLAT_CORNER_COS else MAX_CURVED_CORNER_COS) continue
            candidates.add(Candidate(total, Face(quad, intArrayOf(t, other))))
        }

        val taken = HashSet<Int>()
        val faces = ArrayList<Face>()
        for (candidate in candidates.sortedBy { it.score }) {
            val pair = candidate.face.triangles
            if (pair.any { it in taken }) continue
            pair.forEach { taken.add(it) }
            faces.add(candidate.face)
        }
        for (t in valid) {
            if (t !in taken) faces.add(Face(IntArray(3) { corner(t, it) }, intArrayOf(t)))
        }
        return faces
    }

    private fun sameAttributes(mesh: MeshData, u: Int, v: Int): Boolean {
        if (u == v) return true
        fun same(data: FloatArray, stride: Int) = (0 until stride).all {
            abs(data.getOrElse(u * stride + it) { 0f } - data.getOrElse(v * stride + it) { 0f }) < 1e-4f
        }
        val colors = mesh.vertexColors
        return same(mesh.normals, 3) && same(mesh.uvs, 2) &&
            (colors == null || same(colors, colors.size / mesh.vertexCount)) &&
            mesh.weights[u] == mesh.weights[v]
    }
}
