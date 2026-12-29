package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData

/**
 * Joins two loops of one mesh with a strip of triangles. The loops may have different vertex counts.
 *
 * With two faces selected they are removed and their outlines joined. With edges selected, each
 * edge stands for the whole open border it lies on.
 */
object Bridge {

    /** Strip triangles bending more than this (about 40 degrees) keep a hard edge. */
    private const val SMOOTH_DOT = 0.76f

    /** A loop as render vertices, in the winding direction of the faces around it. */
    private class Loop(val render: IntArray, val ids: List<Int>)

    fun bridge(mesh: MeshData, elements: List<MeshElement>, segments: Int = 1): MeshData? {
        if (segments !in 1..8) return null
        if (elements.isEmpty() || elements.any { e -> e.corners.any { it !in 0 until mesh.vertexCount } }) return null
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        fun ids(element: MeshElement) = element.corners.mapTo(HashSet()) { topology.vertexOf(it) }

        val faces = elements.all { it.kind == ElementKind.FACE }
        var remaining = mesh
        if (faces) {
            if (elements.size != 2) return null
            val first = ids(elements[0])
            val second = ids(elements[1])
            if (first.any { it in second }) return null
            val indices = ArrayList<Int>()
            for (t in 0 until mesh.triangleCount) {
                val corners = IntArray(3) { mesh.indices[t * 3 + it] }
                val own = corners.map { topology.vertexOf(it) }
                if (!first.containsAll(own) && !second.containsAll(own)) corners.forEach { indices.add(it) }
            }
            remaining = mesh.copy(indices = indices.toIntArray())
        } else if (elements.any { it.kind != ElementKind.EDGE }) {
            return null
        }

        val open = HalfEdgeMesh.fromMeshData(remaining)
        // Vertex ids of the reduced mesh match the full one: welding depends on positions only.
        val borders = open.boundaryLoops().map { loop ->
            Loop(IntArray(loop.size) { open.corner(loop[it]) }, loop.map { open.origin(it) })
        }
        val chosen = elements.map { element ->
            val own = ids(element)
            borders.firstOrNull { loop ->
                if (faces) loop.ids.toSet() == own
                else loop.ids.indices.any { own == setOf(loop.ids[it], loop.ids[(it + 1) % loop.ids.size]) }
            } ?: return null
        }.distinct()
        if (chosen.size != 2) return null
        val (a, b) = chosen
        if (a.ids.any { it in b.ids } || a.ids.toSet().size < a.ids.size || b.ids.toSet().size < b.ids.size) return null

        return strip(mesh, remaining, topology, a.render, b.render.reversedArray(), segments)
    }

    private class Corner(val source: Int, val u: Float, val v: Float)

    /** [p] runs with its border, [q] against its own, so both turn the same way. */
    private fun strip(before: MeshData, mesh: MeshData, topology: HalfEdgeMesh, p: IntArray, q: IntArray, segments: Int): MeshData? {
        if (mesh.triangleCount + (p.size + q.size).toLong() * (2 * segments - 1) > 200_000) return null
        fun at(v: Int) = ElementEditing.position(mesh.vertices, v)

        /** Fraction of the loop's length at each vertex, ending with 1. */
        fun fractions(loop: IntArray): FloatArray {
            val result = FloatArray(loop.size + 1)
            for (i in loop.indices) result[i + 1] = result[i] + (at(loop[(i + 1) % loop.size]) - at(loop[i])).length()
            val total = result[loop.size]
            for (i in result.indices) result[i] /= total
            return result
        }
        val pf = fractions(p)

        // Start the second loop where the two line up best, so the strip does not twist.
        fun nearest(values: FloatArray, target: Float): Int {
            val result = values.binarySearch(target)
            if (result >= 0) return result
            val hi = -result - 1
            return if (hi == 0 || (hi < values.size && values[hi] - target < target - values[hi - 1])) hi else hi - 1
        }
        var turned = q
        var best = Float.MAX_VALUE
        val shifts = if (q.size.toLong() * (p.size + q.size) <= 200_000L) q.indices.toList()
            else q.indices.sortedBy { (at(q[it]) - at(p[0])).lengthSquared() }.take(12)
        for (shift in shifts) {
            val candidate = IntArray(q.size) { q[(it + shift) % q.size] }
            val qf = fractions(candidate)
            var cost = 0f
            for (i in p.indices) {
                val j = nearest(qf, pf[i]) % q.size
                cost += (at(candidate[j]) - at(p[i])).lengthSquared()
            }
            for (j in q.indices) {
                val i = nearest(pf, qf[j]) % p.size
                cost += (at(p[i]) - at(candidate[j])).lengthSquared()
            }
            if (cost < best) {
                best = cost
                turned = candidate
            }
        }
        val qf = fractions(turned)

        // Walk both loops together, advancing whichever is behind.
        val triangles = ArrayList<Array<Corner>>()
        var i = 0
        var j = 0
        fun first(k: Int) = Corner(p[k % p.size], pf[k], 0f)
        fun second(k: Int) = Corner(turned[k % q.size], qf[k], 1f)
        while (i < p.size || j < q.size) {
            if (j >= q.size || (i < p.size && pf[i + 1] <= qf[j + 1])) {
                triangles.add(arrayOf(first(i + 1), first(i), second(j)))
                i++
            } else {
                triangles.add(arrayOf(first(i), second(j), second(j + 1)))
                j++
            }
        }

        val normals = triangles.map { t ->
            (at(t[1].source) - at(t[0].source)).cross(at(t[2].source) - at(t[0].source)).normalized()
        }
        if (normals.any { it.lengthSquared() < 0.5f }) return null
        val around = HashMap<Int, MutableList<Int>>()
        triangles.forEachIndexed { t, corners ->
            for (c in corners) around.getOrPut(topology.vertexOf(c.source)) { ArrayList() }.add(t)
        }

        val source = ArrayList<Int>()
        val smooth = ArrayList<Vec3>()
        val uvs = ArrayList<Float>()
        val made = HashMap<List<Any>, Int>()
        val strip = triangles.mapIndexed { t, corners ->
            IntArray(3) { k ->
                val c = corners[k]
                var sum = Vec3.ZERO
                for (other in around.getValue(topology.vertexOf(c.source))) {
                    if (normals[other].dot(normals[t]) >= SMOOTH_DOT) sum += normals[other]
                }
                val normal = sum.normalized()
                made.getOrPut(listOf(c.source, c.u, c.v, normal)) {
                    source.add(c.source)
                    smooth.add(normal)
                    uvs.add(c.u)
                    uvs.add(c.v)
                    mesh.vertexCount + source.size - 1
                }
            }
        }

        val extended = MergeDissolve.append(mesh, source, smooth)
        val allUvs = extended.uvs.copyOf()
        uvs.forEachIndexed { k, value -> allUvs[mesh.vertexCount * 2 + k] = value }
        val kept = (0 until mesh.triangleCount).map { t -> IntArray(3) { mesh.indices[t * 3 + it] } }
        val surface = extended.copy(uvs = allUvs)
        // Reject overlapping borders before subdividing, while matching triangles are detectable.
        val plain = MergeDissolve.finish(before, surface, kept + strip, emptySet()) ?: return null
        if (segments == 1) return plain

        // Slice the ruled strip at constant V. Each shared edge gets the same slot on both sides.
        val split = MeshSplit(surface, HalfEdgeMesh.fromMeshData(surface))
        val indices = ArrayList<Int>()
        mesh.indices.forEach { indices.add(it) }
        for (tri in strip) {
            val k = (0..2).first { allUvs[2 * tri[it] + 1] == allUvs[2 * tri[(it + 1) % 3] + 1] }
            val a = tri[k]
            val b = tri[(k + 1) % 3]
            val tip = tri[(k + 2) % 3]
            var left = a
            var right = b
            for (i in 1 until segments) {
                val forward = allUvs[2 * a + 1] == 0f
                val slot = if (forward) i else segments - i
                fun sample(v: Int) = if (forward) split.point(v, tip, slot.toFloat() / segments, slot)
                    else split.point(tip, v, slot.toFloat() / segments, slot)
                val nextLeft = sample(a)
                val nextRight = sample(b)
                indices.addAll(listOf(left, right, nextRight, left, nextRight, nextLeft))
                left = nextLeft
                right = nextRight
            }
            indices.addAll(listOf(left, right, tip))
        }
        val result = split.build(indices, emptyList()).first
        val checked = HalfEdgeMesh.fromMeshData(result)
        val reference = HalfEdgeMesh.fromMeshData(plain)
        return result.takeIf { checked.degenerateTriangleCount <= reference.degenerateTriangleCount &&
            checked.nonManifoldEdgeCount <= reference.nonManifoldEdgeCount &&
            checked.boundaryLoops().size == reference.boundaryLoops().size }
    }
}
