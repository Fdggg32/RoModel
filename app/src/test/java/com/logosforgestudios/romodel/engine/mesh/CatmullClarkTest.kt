package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CatmullClarkTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun p(mesh: MeshData, v: Int) = ElementEditing.position(mesh.vertices, v)

    private fun check(mesh: MeshData?): HalfEdgeMesh {
        mesh!!
        assertEquals(mesh.vertices.size, mesh.normals.size)
        assertEquals(mesh.vertexCount * 2, mesh.uvs.size)
        assertTrue(mesh.indices.all { it in 0 until mesh.vertexCount })
        assertTrue(mesh.vertices.all { it.isFinite() } && mesh.normals.all { it.isFinite() })
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        assertTrue(topology.validate().isEmpty())
        assertEquals(0, topology.nonManifoldEdgeCount)
        return topology
    }

    @Test
    fun aCubeFollowsTheCatmullClarkRules() {
        val once = CatmullClark.subdivide(box)!!
        val topology = check(once)
        assertTrue(topology.isClosedManifold)
        assertEquals(8 + 12 + 6, topology.vertexCount)
        assertEquals(48, topology.faceCount)
        // Old corners move to 5/9, face points stay, edge points go to 3/4.
        fun has(q: Vec3) = (0 until once.vertexCount).any { (p(once, it) - q).length() < 1e-5f }
        assertTrue(has(Vec3(5f / 9f, 5f / 9f, 5f / 9f)))
        assertTrue(has(Vec3(1f, 0f, 0f)))
        assertTrue(has(Vec3(0.75f, 0.75f, 0f)))
        assertTrue(once.uvs.all { it in 0f..1f })

        val twice = check(CatmullClark.subdivide(once))
        assertTrue(twice.isClosedManifold)
        assertEquals(192, twice.faceCount)
    }

    @Test
    fun aPlaneStaysFlatAndKeepsItsCorners() {
        val plane = PrimitiveGenerator.createPlane(2f, 2f, 2, 2)
        val result = CatmullClark.subdivide(plane)!!
        val topology = check(result)
        assertEquals(1, topology.boundaryLoops().size)
        for (v in 0 until result.vertexCount) assertEquals(0f, p(result, v).y, 1e-6f)
        for (x in listOf(-1f, 1f)) for (z in listOf(-1f, 1f)) {
            assertTrue((0 until result.vertexCount).any { abs(p(result, it).x - x) < 1e-6f && abs(p(result, it).z - z) < 1e-6f })
        }
    }

    @Test
    fun closedShapesStayClosed() {
        for (mesh in listOf(
            PrimitiveGenerator.createIcoSphere(),
            PrimitiveGenerator.createUVSphere(),
            PrimitiveGenerator.createTorus(),
            PrimitiveGenerator.createCylinder(),
            PrimitiveGenerator.createPyramid(),
            PrimitiveGenerator.createWedge()
        )) {
            assertTrue(check(CatmullClark.subdivide(mesh)).isClosedManifold)
        }
    }

    @Test
    fun keepsSkinWeightsAndColors() {
        val rigged = box.copy(
            weights = (0 until box.vertexCount).associateWith {
                listOf(VertexWeight(if (p(box, it).y > 0f) "up" else "down", 1f))
            },
            vertexColors = FloatArray(box.vertexCount * 4) { 0.5f }
        )
        val result = CatmullClark.subdivide(rigged)!!
        assertEquals(result.vertexCount, result.weights.size)
        assertEquals(result.vertexCount * 4, result.vertexColors!!.size)
        assertTrue(result.weights.values.all { w -> abs(w.sumOf { it.weight.toDouble() } - 1.0) < 1e-5 })
    }

    @Test
    fun refusesMeshesThatAreTooDense() {
        assertNull(CatmullClark.subdivide(PrimitiveGenerator.createUVSphere(segments = 200, rings = 150)))
    }

    @Test fun multiLevelLimitAndTopology() {
        val two = CatmullClark.levels(box, 2)!!
        assertTrue(check(two).isClosedManifold)
        assertEquals(192, two.triangleCount)
        assertNull(CatmullClark.levels(box, 0))
        assertNull(CatmullClark.levels(box, 4))
        assertNull(CatmullClark.levels(box.copy(indices = IntArray(10_000)), 3))
    }
}
