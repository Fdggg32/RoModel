package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshBooleanTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun at(mesh: MeshData, x: Float, y: Float, z: Float) = mesh.copy(
        vertices = FloatArray(mesh.vertices.size) { mesh.vertices[it] + floatArrayOf(x, y, z)[it % 3] }
    )

    private fun volume(mesh: MeshData): Float {
        var total = 0f
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = (0 until 3).map { ElementEditing.position(mesh.vertices, mesh.indices[t * 3 + it]) }
            total += a.dot(b.cross(c)) / 6f
        }
        return total
    }

    private fun run(a: MeshData, b: MeshData, op: BooleanOp): MeshData {
        val result = MeshBoolean.apply(a, b, op)
        assertNotNull("$op failed", result)
        result!!
        assertEquals(result.vertices.size, result.normals.size)
        assertEquals(result.vertexCount * 2, result.uvs.size)
        assertTrue(result.vertices.all { it.isFinite() } && result.normals.all { it.isFinite() })
        val topology = HalfEdgeMesh.fromMeshData(result)
        assertTrue(topology.validate().isEmpty())
        assertTrue("$op is not closed", topology.isClosedManifold)
        return result
    }

    private fun volumes(a: MeshData, b: MeshData) = BooleanOp.values().map { volume(run(a, b, it)) }

    private fun assertVolumes(union: Float, difference: Float, intersection: Float, a: MeshData, b: MeshData) {
        val (u, d, i) = volumes(a, b)
        assertEquals(union, u, 1e-3f)
        assertEquals(difference, d, 1e-3f)
        assertEquals(intersection, i, 1e-3f)
    }

    @Test
    fun overlappingBoxes() = assertVolumes(15f, 7f, 1f, box, at(box, 1f, 1f, 1f))

    @Test
    fun boxesWithSharedCoplanarFaces() = assertVolumes(12f, 4f, 4f, box, at(box, 1f, 0f, 0f))

    @Test
    fun drillingAHoleThroughABox() {
        val drill = PrimitiveGenerator.createCylinder(radius = 0.4f, height = 4f, segments = 24)
        val section = 0.5f * 24 * 0.16f * kotlin.math.sin(2 * Math.PI / 24).toFloat()
        assertVolumes(8f + section * 2f, 8f - section * 2f, section * 2f, box, drill)
    }

    @Test
    fun separateAndNestedSolids() {
        val far = at(box, 5f, 0f, 0f)
        assertEquals(16f, volume(run(box, far, BooleanOp.UNION)), 1e-3f)
        assertNull(MeshBoolean.apply(box, far, BooleanOp.INTERSECTION))
        val small = PrimitiveGenerator.createBox(1f, 1f, 1f)
        assertEquals(7f, volume(run(box, small, BooleanOp.DIFFERENCE)), 1e-3f) // a hollow box
    }

    @Test
    fun curvedAndIrregularShapes() {
        val sphere = PrimitiveGenerator.createUVSphere(radius = 1.2f)
        for (other in listOf(
            at(sphere, 0.9f, 0.31f, 0.17f),
            at(box, 0.83f, 0.47f, 0.29f),
            at(PrimitiveGenerator.createTorus(1f, 0.3f), 0.2f, 0.45f, 0.1f),
            at(PrimitiveGenerator.createIcoSphere(1f), -0.6f, 0.5f, 0.4f),
            at(PrimitiveGenerator.createPyramid(2f, 2f), 0.3f, 0.6f, -0.2f)
        )) {
            val (union, difference, intersection) = volumes(sphere, other)
            assertEquals(volume(sphere) + volume(other), union + intersection, 0.01f)
            assertEquals(volume(sphere), difference + intersection, 0.01f)
        }
    }

    @Test
    fun keepsWeightsAndHandlesAMirroredMesh() {
        val rigged = box.copy(weights = (0 until box.vertexCount).associateWith { listOf(VertexWeight("b", 1f)) })
        val moved = at(box, 1f, 1f, 1f)
        val mirrored = moved.copy(indices = MeshOperations.flipNormals(moved).indices)
        val result = run(rigged, mirrored, BooleanOp.UNION)
        assertEquals(15f, volume(result), 1e-3f)
        assertTrue(result.weights.isNotEmpty())
    }

    @Test
    fun refusesOpenMeshes() {
        assertNull(MeshBoolean.apply(box, PrimitiveGenerator.createPlane(), BooleanOp.UNION))
    }
}
