package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import kotlin.math.abs

/**
 * Cuts parallel loops through a ring of quads. Position is measured from the picked first corner.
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

    /** A quad stored as (a,b,c)(a,c,d), as primitives and subdivision write them, may be more skewed. */
    private const val MAX_STORED_CORNER_COS = 0.9f
    private const val MIN_STORED_NORMAL_DOT = 0.5f

    /** Smallest dot of the two triangle normals, about 40 degrees. */
    private const val MIN_NORMAL_DOT = 0.76f

    /** A quad (4 render corners, in winding order) or a lone triangle (3). */
    internal class Face(val corners: IntArray, val triangles: IntArray)

    /** Returns null when the edge (given by two render vertices) has no ring to cut. */
    fun cut(mesh: MeshData, a: Int, b: Int, count: Int = 1, position: Float = 0.5f): Result? {
        if (count !in 1..8 || position !in 0.05f..0.95f) return null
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
        // Carry the origin of the first edge around both sides, including across UV seams.
        val origins = hashMapOf(start to id(a))
        val reversed = HashSet<Face>()
        var closed = false
        for (side in first) {
            if (closed) break
            var face: Face? = side
            var edge = start
            while (face != null) {
                val c = face.corners
                val k = c.indices.first { key(c[it], c[(it + 1) % c.size]) == edge }
                if (ring.put(face, k) != null) return null // the ring crosses itself
                val flip = origins.getValue(edge) != id(c[k])
                if (flip) reversed.add(face)
                if (c.size == 3) break
                edge = key(c[(k + 2) % 4], c[(k + 3) % 4])
                val origin = id(c[(k + if (flip) 2 else 3) % 4])
                if (origins.getOrPut(edge) { origin } != origin) return null
                if (edge == start) {
                    closed = true
                    break
                }
                val around = byEdge.getValue(edge)
                if (around.size > 2) return null
                face = around.firstOrNull { it !== face }
            }
        }
        val output = mesh.triangleCount.toLong() + count * ring.keys.sumOf { it.triangles.size.toLong() }
        if (output > 200_000) return null
        val split = MeshSplit(mesh, topology)
        // At centre, spacing is exactly 1 / (count + 1). The handle translates the whole band.
        val gap = 1f / (count + 1)
        fun point(u: Int, v: Int, step: Int, flip: Boolean): Int {
            if (step == 0) return u
            if (step == count + 1) return v
            val slot = if (flip) count + 1 - step else step
            val t = (slot - 1 + 2f * position) * gap
            return if (flip) split.point(v, u, t, slot) else split.point(u, v, t, slot)
        }

        val triangles = ArrayList<Int>()
        fun emit(vararg v: Int) = v.forEach { triangles.add(it) }
        val loop = ArrayList<Pair<Int, Int>>()
        val replaced = HashSet<Int>()
        for ((face, k) in ring) {
            face.triangles.forEach { replaced.add(it) }
            val c = face.corners
            fun at(i: Int) = c[(k + i) % c.size]
            val flip = face in reversed
            var left = at(0)
            var right = at(c.size - 1)
            for (step in 1..count + 1) {
                val next = point(at(0), at(1), step, flip)
                if (c.size == 3) {
                    emit(left, next, at(2))
                } else {
                    val other = point(at(3), at(2), step, flip)
                    emit(left, next, other, left, other, right)
                    if (step <= count) loop.add(next to other)
                    right = other
                }
                left = next
            }
        }
        for (t in 0 until mesh.triangleCount) {
            if (t !in replaced) for (i in 0 until 3) triangles.add(mesh.indices[t * 3 + i])
        }

        val (result, edges) = split.build(triangles, loop)
        return Result(result, edges)
    }

    /** Pairs triangles into quads, best shaped first; the rest stay triangles. */
    internal fun faces(mesh: MeshData, topology: HalfEdgeMesh): List<Face> {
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
            // The shared edge has to be a real diagonal: no shorter than any side.
            val diagonal = (position(corner(t, k + 1)) - position(corner(t, k))).length()
            val stored = other == t + 1 && mesh.indices[t * 3] == mesh.indices[other * 3] &&
                mesh.indices[t * 3 + 2] == mesh.indices[other * 3 + 1] &&
                listOf(corner(t, k + 1) to corner(t, k + 2), corner(t, k + 2) to corner(t, k),
                    corner(t, k) to corner(other, j + 2), corner(other, j + 2) to corner(t, k + 1))
                    .all { (position(it.first) - position(it.second)).length() <= diagonal * 1.001f }
            val bend = normal(t).dot(normal(other))
            if (bend < if (stored) MIN_STORED_NORMAL_DOT else MIN_NORMAL_DOT) continue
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
            val limit = when {
                stored -> MAX_STORED_CORNER_COS
                bend > 0.999f -> MAX_FLAT_CORNER_COS
                else -> MAX_CURVED_CORNER_COS
            }
            if (worst > limit) continue
            // Stored quads come before any guessed one.
            candidates.add(Candidate(if (stored) total - 10f else total, Face(quad, intArrayOf(t, other))))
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
