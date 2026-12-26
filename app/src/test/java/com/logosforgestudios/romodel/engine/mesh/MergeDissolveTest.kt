package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeDissolveTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun at(mesh: MeshData, p: Vec3) =
        (0 until mesh.vertexCount).filter { (ElementEditing.position(mesh.vertices, it) - p).length() < 1e-4f }.toSet()

    private fun check(mesh: MeshData?, closed: Boolean): HalfEdgeMesh {
        assertNotNull(mesh)
        mesh!!
        assertEquals(mesh.vertices.size, mesh.normals.size)
        assertEquals(mesh.vertexCount * 2, mesh.uvs.size)
        assertTrue(mesh.indices.all { it in 0 until mesh.vertexCount })
        assertTrue(mesh.vertices.all { it.isFinite() } && mesh.normals.all { it.isFinite() })
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        assertTrue(topology.validate().isEmpty())
        assertEquals(0, topology.nonManifoldEdgeCount)
        assertEquals(0, topology.degenerateTriangleCount)
        if (closed) assertTrue(topology.isClosedManifold)
        return topology
    }

    /** Flat n x n grid of unit squares in XY. */
    private fun grid(n: Int): MeshData {
        val p = FloatArray((n + 1) * (n + 1) * 3)
        for (y in 0..n) for (x in 0..n) {
            val i = (y * (n + 1) + x) * 3
            p[i] = x.toFloat()
            p[i + 1] = y.toFloat()
        }
        val indices = ArrayList<Int>()
        for (y in 0 until n) for (x in 0 until n) {
            val a = y * (n + 1) + x
            val c = a + n + 1
            indices.addAll(listOf(a, a + 1, c + 1, a, c + 1, c))
        }
        return MeshData(p, FloatArray(p.size), FloatArray((n + 1) * (n + 1) * 2), indices.toIntArray())
    }

    private fun area(mesh: MeshData): Float {
        var total = 0f
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = (0 until 3).map { ElementEditing.position(mesh.vertices, mesh.indices[t * 3 + it]) }
            total += (b - a).cross(c - a).length() / 2f
        }
        return total
    }

    @Test
    fun mergingABoxEdgeKeepsItClosed() {
        val merged = MergeDissolve.mergeAtCenter(box, at(box, Vec3(1f, 1f, 1f)) + at(box, Vec3(1f, -1f, 1f)))
        val topology = check(merged, closed = true)
        assertEquals(7, topology.vertexCount)
        assertEquals(10, topology.faceCount)
        assertTrue(at(merged!!, Vec3(1f, 0f, 1f)).isNotEmpty())
    }

    @Test
    fun mergeRefusesToDestroyTheMesh() {
        assertNull(MergeDissolve.mergeAtCenter(box, (0 until box.vertexCount).toSet()))
        assertNull(MergeDissolve.mergeAtCenter(box, at(box, Vec3(1f, 1f, 1f))))
    }

    @Test
    fun mergeAveragesSkinWeightsOfEveryCopy() {
        val a = at(box, Vec3(1f, 1f, 1f))
        val b = at(box, Vec3(1f, -1f, 1f))
        val rigged = box.copy(
            weights = a.associateWith { listOf(VertexWeight("x", 1f)) } +
                b.associateWith { listOf(VertexWeight("y", 1f)) }
        )
        val merged = MergeDissolve.mergeAtCenter(rigged, a + b)!!
        val copies = at(merged, Vec3(1f, 0f, 1f)).map { merged.weights[it]!! }.toSet()
        assertEquals(1, copies.size)
        assertEquals(listOf("x", "y"), copies.single().map { it.boneId }.sorted())
        assertEquals(1f, copies.single().sumOf { it.weight.toDouble() }.toFloat(), 1e-5f)
    }

    @Test
    fun dissolvingInnerAndBorderVerticesOfAFlatGridKeepsItsShape() {
        val data = grid(3)
        val inner = MergeDissolve.dissolveVertices(data, at(data, Vec3(1f, 1f, 0f)))
        check(inner, closed = false)
        assertEquals(data.vertexCount - 1, inner!!.vertexCount)
        assertEquals(9f, area(inner), 1e-4f)

        val border = MergeDissolve.dissolveVertices(data, at(data, Vec3(1f, 0f, 0f)))
        check(border, closed = false)
        assertEquals(data.vertexCount - 1, border!!.vertexCount)
        assertEquals(9f, area(border), 1e-4f)
    }

    @Test
    fun dissolvingSeveralVerticesAtOnce() {
        val data = grid(4)
        val result = MergeDissolve.dissolveVertices(data, at(data, Vec3(1f, 1f, 0f)) + at(data, Vec3(2f, 2f, 0f)))
        check(result, closed = false)
        assertEquals(data.vertexCount - 2, result!!.vertexCount)
        assertEquals(16f, area(result), 1e-4f)
    }

    @Test
    fun dissolvingABoxCornerClosesTheHole() {
        val result = MergeDissolve.dissolveVertices(box, at(box, Vec3(1f, 1f, 1f)))
        assertEquals(7, check(result, closed = true).vertexCount)
        assertTrue(at(result!!, Vec3(1f, 1f, 1f)).isEmpty())
    }

    @Test
    fun dissolvingOnCurvedAndIrregularSurfaces() {
        for (data in listOf(PrimitiveGenerator.createTorus(), PrimitiveGenerator.createIcoSphere())) {
            val before = HalfEdgeMesh.fromMeshData(data).vertexCount
            val target = ElementEditing.position(data.vertices, data.indices[0])
            val result = MergeDissolve.dissolveVertices(data, at(data, target))
            assertEquals(before - 1, check(result, closed = false).vertexCount)
        }
    }

    @Test
    fun dissolveRefusesToDamageATetrahedron() {
        val tetra = MeshData(
            vertices = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f),
            normals = FloatArray(12),
            uvs = FloatArray(8),
            indices = intArrayOf(0, 2, 1, 0, 1, 3, 0, 3, 2, 1, 2, 3)
        )
        assertNull(MergeDissolve.dissolveVertices(tetra, setOf(3)))
    }
}
