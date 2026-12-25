package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.scene.MeshData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HalfEdgeMeshTest {

    private fun mesh(positions: FloatArray, indices: IntArray) = MeshData(
        vertices = positions,
        normals = FloatArray(positions.size),
        uvs = FloatArray(positions.size / 3 * 2) { it.toFloat() },
        indices = indices
    )

    private val quad = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 1f, 1f, 0f, 0f, 1f, 0f)

    private fun checkRoundTrip(data: MeshData, topology: HalfEdgeMesh) {
        val back = topology.toMeshData()
        assertArrayEquals(data.vertices, back.vertices, 0f)
        assertArrayEquals(data.uvs, back.uvs, 0f)
        assertArrayEquals(data.normals, back.normals, 0f)
        assertEquals(data.indices.size, back.indices.size)
    }

    @Test
    fun boxWithSplitSeamsIsClosed() {
        val box = PrimitiveGenerator.createBox(1f, 2f, 3f)
        val t = HalfEdgeMesh.fromMeshData(box)
        assertTrue(t.validate().toString(), t.validate().isEmpty())
        assertEquals(8, t.vertexCount)
        assertEquals(12, t.faceCount)
        assertTrue(t.isClosedManifold)
        assertTrue(t.boundaryLoops().isEmpty())
        // Euler characteristic of a sphere-like solid: V - E + F = 2
        assertEquals(2, t.vertexCount - t.halfEdgeCount / 2 + t.faceCount)
        assertArrayEquals(box.indices, t.toMeshData().indices)
        checkRoundTrip(box, t)
    }

    @Test
    fun openQuadHasOneBoundaryLoop() {
        val t = HalfEdgeMesh.fromMeshData(mesh(quad, intArrayOf(0, 1, 2, 0, 2, 3)))
        assertTrue(t.validate().isEmpty())
        assertEquals(1, t.boundaryLoops().size)
        assertEquals(4, t.boundaryLoops()[0].size)
        assertEquals(listOf(1), t.adjacentFaces(0))
        assertEquals(setOf(1, 2, 3), t.neighbors(0))
        assertFalse(t.isClosedManifold)
    }

    @Test
    fun holesTouchingAtOneVertexStaySeparate() {
        val p = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, -1f, 0f, 0f, 0f, -1f, 0f)
        val t = HalfEdgeMesh.fromMeshData(mesh(p, intArrayOf(0, 1, 2, 0, 3, 4)))
        assertEquals(listOf(3, 3), t.boundaryLoops().map { it.size })
    }

    @Test
    fun edgeSharedByThreeFacesIsReportedNotPaired() {
        val p = floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 1f)
        val data = mesh(p, intArrayOf(0, 1, 2, 1, 0, 3, 0, 1, 4))
        val t = HalfEdgeMesh.fromMeshData(data)
        assertEquals(1, t.nonManifoldEdgeCount)
        assertTrue(t.validate().isEmpty())
        assertFalse(t.isClosedManifold)
        checkRoundTrip(data, t)
    }

    @Test
    fun inconsistentWindingIsReported() {
        val t = HalfEdgeMesh.fromMeshData(mesh(quad, intArrayOf(0, 1, 2, 0, 3, 2)))
        assertEquals(1, t.nonManifoldEdgeCount)
        assertTrue(t.validate().isEmpty())
    }

    @Test
    fun degenerateTrianglesAreKept() {
        val data = mesh(quad, intArrayOf(0, 0, 1, 0, 1, 2))
        val t = HalfEdgeMesh.fromMeshData(data)
        assertEquals(1, t.degenerateTriangleCount)
        assertEquals(1, t.faceCount)
        checkRoundTrip(data, t)
    }

    @Test
    fun badInputIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            HalfEdgeMesh.fromMeshData(mesh(quad, intArrayOf(0, 1, 9)))
        }
        val nan = quad.copyOf().also { it[0] = Float.NaN }
        assertThrows(IllegalArgumentException::class.java) {
            HalfEdgeMesh.fromMeshData(mesh(nan, intArrayOf(0, 1, 2)))
        }
    }

    @Test
    fun builtInPrimitivesProduceValidTopology() {
        val samples = listOf(
            PrimitiveGenerator.createCylinder(),
            PrimitiveGenerator.createTorus(),
            PrimitiveGenerator.createPlane()
        )
        for (data in samples) {
            val t = HalfEdgeMesh.fromMeshData(data)
            assertTrue(t.validate().take(3).toString(), t.validate().isEmpty())
            assertEquals(0, t.nonManifoldEdgeCount)
            checkRoundTrip(data, t)
        }
    }

    @Test
    fun largeGridBuildsCorrectly() {
        val n = 300
        val p = FloatArray((n + 1) * (n + 1) * 3)
        for (y in 0..n) for (x in 0..n) {
            val i = (y * (n + 1) + x) * 3
            p[i] = x * 0.01f
            p[i + 1] = y * 0.01f
        }
        val indices = IntArray(n * n * 6)
        var k = 0
        for (y in 0 until n) for (x in 0 until n) {
            val a = y * (n + 1) + x
            val c = a + n + 1
            for (i in intArrayOf(a, a + 1, c + 1, a, c + 1, c)) indices[k++] = i
        }
        val t = HalfEdgeMesh.fromMeshData(mesh(p, indices))
        assertEquals((n + 1) * (n + 1), t.vertexCount)
        assertEquals(n * n * 2, t.faceCount)
        assertEquals(0, t.nonManifoldEdgeCount)
        assertEquals(n * 4, t.boundaryLoops().single().size)
    }
}
