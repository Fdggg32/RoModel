package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.scene.MeshData
import kotlin.math.abs
import kotlin.math.floor

/**
 * Half-edge topology view over a triangle [MeshData].
 *
 * Render vertices that share a position (UV seams, hard edges) are welded into one topological
 * vertex, while each half-edge keeps the render vertex ("corner") it came from, so UVs, normals,
 * colors and weights are untouched.
 *
 * Half-edges `3f`, `3f+1`, `3f+2` belong to face `f`. An edge shared by anything other than two
 * opposite-facing triangles is never paired: its twins stay [NONE] and it is counted in
 * [nonManifoldEdgeCount].
 */
class HalfEdgeMesh private constructor(
    private val source: MeshData,
    /** Topological vertex of every render vertex. */
    private val weld: IntArray,
    val vertexCount: Int,
    /** Render vertex at the origin of every half-edge. */
    private val corner: IntArray,
    private val twin: IntArray,
    /** Triangles that collapse after welding; kept aside so conversion back loses nothing. */
    private val degenerate: IntArray,
    val nonManifoldEdgeCount: Int
) {
    val halfEdgeCount: Int get() = corner.size
    val faceCount: Int get() = corner.size / 3
    val degenerateTriangleCount: Int get() = degenerate.size / 3

    // Outgoing half-edges per vertex (compressed rows), so non-manifold vertices are handled too.
    private val outStart = IntArray(vertexCount + 1)
    private val outEdges = IntArray(corner.size)

    init {
        for (h in corner.indices) outStart[origin(h) + 1]++
        for (v in 0 until vertexCount) outStart[v + 1] += outStart[v]
        val fill = outStart.copyOf()
        for (h in corner.indices) outEdges[fill[origin(h)]++] = h
    }

    /** Topological vertex of a render vertex. */
    fun vertexOf(renderVertex: Int): Int = weld[renderVertex]

    fun next(h: Int): Int = if (h % 3 == 2) h - 2 else h + 1
    fun prev(h: Int): Int = if (h % 3 == 0) h + 2 else h - 1
    fun face(h: Int): Int = h / 3
    fun twin(h: Int): Int = twin[h]
    fun corner(h: Int): Int = corner[h]
    fun origin(h: Int): Int = weld[corner[h]]
    fun destination(h: Int): Int = origin(next(h))
    fun isBoundary(h: Int): Boolean = twin[h] == NONE

    fun outgoing(vertex: Int): IntArray = outEdges.copyOfRange(outStart[vertex], outStart[vertex + 1])

    fun neighbors(vertex: Int): Set<Int> {
        val result = LinkedHashSet<Int>()
        for (h in outgoing(vertex)) {
            result.add(destination(h))
            result.add(origin(prev(h)))
        }
        return result
    }

    fun adjacentFaces(face: Int): List<Int> =
        (face * 3 until face * 3 + 3).mapNotNull { h -> twin[h].takeIf { it != NONE }?.let { face(it) } }

    /**
     * Open borders as ordered loops of boundary half-edges. A chain that cannot be closed
     * (broken or inconsistently wound surface) is left out.
     */
    fun boundaryLoops(): List<IntArray> {
        val used = BooleanArray(halfEdgeCount)
        val loops = ArrayList<IntArray>()
        for (start in 0 until halfEdgeCount) {
            if (used[start] || !isBoundary(start)) continue
            val loop = ArrayList<Int>()
            var h = start
            while (h != NONE && !used[h]) {
                used[h] = true
                loop.add(h)
                if (destination(h) == origin(start)) break
                h = nextBoundary(h, used)
            }
            if (loop.isNotEmpty() && destination(loop.last()) == origin(start)) loops.add(loop.toIntArray())
        }
        return loops
    }

    private fun nextBoundary(h: Int, used: BooleanArray): Int {
        // Rotate through the face fan first, so two holes touching at a vertex stay separate.
        var candidate = next(h)
        var steps = 0
        while (twin[candidate] != NONE && steps++ < halfEdgeCount) candidate = next(twin[candidate])
        if (isBoundary(candidate) && !used[candidate]) return candidate
        val v = destination(h)
        for (i in outStart[v] until outStart[v + 1]) {
            val o = outEdges[i]
            if (isBoundary(o) && !used[o]) return o
        }
        return NONE
    }

    /** True when the surface is closed, manifold along every edge and has no collapsed triangles. */
    val isClosedManifold: Boolean
        get() = halfEdgeCount > 0 && nonManifoldEdgeCount == 0 && degenerate.isEmpty() &&
            twin.none { it == NONE }

    /** Returns every broken invariant; an empty list means the structure is consistent. */
    fun validate(): List<String> {
        val errors = ArrayList<String>()
        for (h in 0 until halfEdgeCount) {
            if (origin(h) !in 0 until vertexCount) errors.add("half-edge $h: bad origin")
            if (origin(h) == destination(h)) errors.add("half-edge $h: zero-length edge")
            val t = twin[h]
            if (t == NONE) continue
            if (t !in 0 until halfEdgeCount || t == h) errors.add("half-edge $h: bad twin $t")
            else if (twin[t] != h) errors.add("half-edge $h: twin not symmetric")
            else if (origin(t) != destination(h) || destination(t) != origin(h)) {
                errors.add("half-edge $h: twin does not run the opposite way")
            }
        }
        return errors
    }

    /** Rebuilds a [MeshData] with the same attributes and triangles (degenerate ones go last). */
    fun toMeshData(): MeshData {
        val indices = IntArray(corner.size + degenerate.size)
        corner.copyInto(indices)
        degenerate.copyInto(indices, corner.size)
        return source.deepCopy().copy(indices = indices)
    }

    companion object {
        const val NONE = -1

        /** Builds the topology. Throws [IllegalArgumentException] on out-of-range indices or bad arrays. */
        fun fromMeshData(mesh: MeshData, weldTolerance: Float = 1e-5f): HalfEdgeMesh {
            require(mesh.vertices.size % 3 == 0) { "vertex array size is not a multiple of 3" }
            require(mesh.indices.size % 3 == 0) { "index array size is not a multiple of 3" }
            require(mesh.indices.all { it in 0 until mesh.vertexCount }) { "triangle index out of range" }
            require(weldTolerance > 0f) { "weld tolerance must be positive" }

            val weld = IntArray(mesh.vertexCount)
            val vertexCount = weldPositions(mesh.vertices, weldTolerance, weld)

            val good = IntArray(mesh.indices.size)
            val bad = IntArray(mesh.indices.size)
            var goodSize = 0
            var badSize = 0
            for (i in mesh.indices.indices step 3) {
                val a = weld[mesh.indices[i]]
                val b = weld[mesh.indices[i + 1]]
                val c = weld[mesh.indices[i + 2]]
                if (a == b || b == c || c == a) {
                    mesh.indices.copyInto(bad, badSize, i, i + 3)
                    badSize += 3
                } else {
                    mesh.indices.copyInto(good, goodSize, i, i + 3)
                    goodSize += 3
                }
            }
            val corner = good.copyOf(goodSize)

            // Group half-edges by undirected edge; pair only clean two-sided edges.
            val first = LongIntMap(goodSize)
            val chain = IntArray(goodSize) { NONE }
            for (h in 0 until goodSize) {
                val a = weld[corner[h]]
                val b = weld[corner[if (h % 3 == 2) h - 2 else h + 1]]
                val key = (minOf(a, b).toLong() shl 32) or maxOf(a, b).toLong()
                chain[h] = first.put(key, h)
            }
            val twin = IntArray(goodSize) { NONE }
            var nonManifold = 0
            first.forEachValue { head ->
                val other = chain[head]
                if (other == NONE) return@forEachValue
                if (chain[other] == NONE && weld[corner[head]] != weld[corner[other]]) {
                    twin[head] = other
                    twin[other] = head
                } else {
                    nonManifold++
                }
            }

            return HalfEdgeMesh(mesh, weld, vertexCount, corner, twin, bad.copyOf(badSize), nonManifold)
        }

        /** Spatial hash; two cells sharing a hash only costs an extra comparison. */
        private fun cellKey(x: Long, y: Long, z: Long) = x * 73856093L xor (y * 19349663L) xor (z * 83492791L)

        private fun weldPositions(vertices: FloatArray, tolerance: Float, out: IntArray): Int {
            val size = tolerance.toDouble() * 4.0
            val heads = LongIntMap(out.size)
            val nextInCell = IntArray(out.size)
            val representative = IntArray(out.size)
            var count = 0
            for (v in out.indices) {
                val x = vertices[v * 3]
                val y = vertices[v * 3 + 1]
                val z = vertices[v * 3 + 2]
                require(x.isFinite() && y.isFinite() && z.isFinite()) { "non-finite vertex position" }
                fun low(p: Float) = floor((p - tolerance) / size).toLong()
                fun high(p: Float) = floor((p + tolerance) / size).toLong()
                var found = NONE
                var cx = low(x)
                val toX = high(x)
                val toY = high(y)
                val toZ = high(z)
                while (cx <= toX && found == NONE) {
                    var cy = low(y)
                    while (cy <= toY && found == NONE) {
                        var cz = low(z)
                        while (cz <= toZ && found == NONE) {
                            var id = heads[cellKey(cx, cy, cz)]
                            while (id >= 0) {
                                val r = representative[id] * 3
                                if (abs(vertices[r] - x) <= tolerance && abs(vertices[r + 1] - y) <= tolerance &&
                                    abs(vertices[r + 2] - z) <= tolerance
                                ) {
                                    found = id
                                    break
                                }
                                id = nextInCell[id]
                            }
                            cz++
                        }
                        cy++
                    }
                    cx++
                }
                if (found == NONE) {
                    found = count++
                    representative[found] = v
                    val key = cellKey(floor(x / size).toLong(), floor(y / size).toLong(), floor(z / size).toLong())
                    nextInCell[found] = heads.put(key, found)
                }
                out[v] = found
            }
            return count
        }
    }
}
