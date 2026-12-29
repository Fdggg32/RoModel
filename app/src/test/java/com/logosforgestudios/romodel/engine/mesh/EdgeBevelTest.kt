package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class EdgeBevelTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun p(mesh: MeshData, v: Int) = ElementEditing.position(mesh.vertices, v)

    private fun edge(mesh: MeshData, test: (Vec3, Vec3) -> Boolean): Pair<Int, Int> {
        for (i in mesh.indices.indices) {
            val a = mesh.indices[i]
            val b = mesh.indices[if (i % 3 == 2) i - 2 else i + 1]
            if (test(p(mesh, a), p(mesh, b))) return a to b
        }
        throw AssertionError("no such edge")
    }

    /** Signed volume; positive while the surface faces outward. */
    private fun volume(mesh: MeshData): Float {
        var total = 0f
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = (0 until 3).map { p(mesh, mesh.indices[t * 3 + it]) }
            total += a.dot(b.cross(c)) / 6f
        }
        return total
    }

    private fun check(before: MeshData, after: MeshData?): HalfEdgeMesh {
        assertNotNull(after)
        after!!
        assertEquals(after.vertices.size, after.normals.size)
        assertEquals(after.vertexCount * 2, after.uvs.size)
        assertTrue(after.indices.all { it in 0 until after.vertexCount })
        assertTrue(after.vertices.all { it.isFinite() } && after.normals.all { it.isFinite() })
        val old = HalfEdgeMesh.fromMeshData(before)
        val new = HalfEdgeMesh.fromMeshData(after)
        assertTrue(new.validate().isEmpty())
        assertEquals(0, new.nonManifoldEdgeCount)
        assertEquals(old.degenerateTriangleCount, new.degenerateTriangleCount)
        assertEquals(old.boundaryLoops().size, new.boundaryLoops().size)
        if (old.isClosedManifold) assertTrue(new.isClosedManifold)
        return new
    }

    @Test
    fun chamferingEveryEdgeOfABox() {
        val result = EdgeBevel.bevel(box, emptyList(), 1)
        val topology = check(box, result)
        assertEquals(24, topology.vertexCount)
        assertEquals(12 + 24 + 8, topology.faceCount)
        assertTrue(volume(result!!) in 7f..7.95f)
    }

    @Test
    fun moreSegmentsGiveARounderBox() {
        var last = volume(EdgeBevel.bevel(box, emptyList(), 1)!!)
        for (segments in listOf(2, 3, 4, 6)) {
            val result = EdgeBevel.bevel(box, emptyList(), segments)!!
            check(box, result)
            assertTrue("$segments", volume(result) > last && volume(result) < 8f)
            last = volume(result)
        }
        // Radius 0.3: corner vertices lie on the sphere around (0.7, 0.7, 0.7).
        val result = EdgeBevel.bevel(box, emptyList(), 4)!!
        for (v in 0 until result.vertexCount) {
            val q = p(result, v).let { Vec3(abs(it.x), abs(it.y), abs(it.z)) }
            if (q.x > 0.7001f && q.y > 0.7001f && q.z > 0.7001f) {
                assertEquals(0.3f, (q - Vec3(0.7f, 0.7f, 0.7f)).length(), 0.02f)
            }
        }
    }

    @Test
    fun bevellingOneEdgeLeavesTheRestSharp() {
        val one = edge(box) { a, b -> a.x > 0f && b.x > 0f && a.z > 0f && b.z > 0f && abs(a.y - b.y) > 1f }
        for (segments in listOf(1, 3)) {
            val result = EdgeBevel.bevel(box, listOf(one), segments)
            val topology = check(box, result)
            // Both ends of the edge are replaced by a profile of segments + 1 points.
            assertEquals(8 - 2 + 2 * (segments + 1), topology.vertexCount)
        }
    }

    @Test
    fun bevellingALoopAndACylinderRim() {
        val cut = LoopCut.cut(box, edge(box) { a, b -> abs(a.y - b.y) > 1f && abs(a.x - b.x) + abs(a.z - b.z) < 1e-4f }.first,
            edge(box) { a, b -> abs(a.y - b.y) > 1f && abs(a.x - b.x) + abs(a.z - b.z) < 1e-4f }.second)!!
        check(cut.mesh, EdgeBevel.bevel(cut.mesh, cut.loop, 2))

        val cylinder = PrimitiveGenerator.createCylinder(segments = 16)
        val result = EdgeBevel.bevel(cylinder, emptyList(), 3)
        check(cylinder, result)
        assertTrue(result!!.triangleCount > cylinder.triangleCount + 16 * 3 * 2 * 2 - 1)
    }

    @Test
    fun keepsSkinWeightsAndWorksOnOtherShapes() {
        val rigged = box.copy(weights = (0 until box.vertexCount).associateWith { listOf(VertexWeight("b", 1f)) })
        val result = EdgeBevel.bevel(rigged, emptyList(), 2)!!
        assertEquals(result.vertexCount, result.weights.size)

        val tetra = MeshData(
            vertices = floatArrayOf(1f, 1f, 1f, -1f, -1f, 1f, -1f, 1f, -1f, 1f, -1f, -1f),
            normals = FloatArray(12),
            uvs = FloatArray(8),
            indices = intArrayOf(0, 1, 3, 0, 2, 1, 0, 3, 2, 1, 2, 3)
        )
        check(tetra, EdgeBevel.bevel(tetra, emptyList(), 2))
        for (mesh in listOf(PrimitiveGenerator.createPyramid(), PrimitiveGenerator.createWedge())) {
            check(mesh, EdgeBevel.bevel(mesh, emptyList(), 2))
        }
    }

    @Test
    fun refusesDiagonalsBordersAndSmoothMeshes() {
        val diagonal = edge(box) { a, b -> (b - a).length() > 2.5f }
        assertNull(EdgeBevel.bevel(box, listOf(diagonal), 2))
        val plane = PrimitiveGenerator.createPlane()
        assertNull(EdgeBevel.bevel(plane, listOf(edge(plane) { a, b -> (a - b).length() < 2.5f }), 2))
        assertNull(EdgeBevel.bevel(PrimitiveGenerator.createUVSphere(), emptyList(), 2))
        assertNull(EdgeBevel.bevel(box, emptyList(), 0))
    }

    @Test fun widthChangesVolumeWithoutChangingSegmentCount() {
        val narrow = EdgeBevel.bevel(box, emptyList(), 3, 0.05f)!!
        val wide = EdgeBevel.bevel(box, emptyList(), 3, 0.25f)!!
        check(box, narrow)
        check(box, wide)
        assertEquals(narrow.triangleCount, wide.triangleCount)
        assertTrue(volume(narrow) > volume(wide))
        assertNull(EdgeBevel.bevel(box, emptyList(), 3, Float.NaN))
    }
}
