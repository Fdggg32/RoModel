package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxelRemeshTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun volume(mesh: MeshData): Float {
        var total = 0f
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = (0 until 3).map { ElementEditing.position(mesh.vertices, mesh.indices[t * 3 + it]) }
            total += a.dot(b.cross(c)) / 6f
        }
        return total
    }

    private fun run(mesh: MeshData, resolution: Int): MeshData {
        val result = VoxelRemesh.remesh(mesh, resolution)
        assertNotNull("resolution $resolution failed", result)
        result!!
        assertEquals(result.vertices.size, result.normals.size)
        assertEquals(result.vertexCount * 2, result.uvs.size)
        assertTrue(result.vertices.all { it.isFinite() } && result.normals.all { it.isFinite() })
        val topology = HalfEdgeMesh.fromMeshData(result)
        assertTrue(topology.validate().isEmpty())
        assertTrue(topology.isClosedManifold)
        return result
    }

    private fun euler(mesh: MeshData): Int {
        val t = HalfEdgeMesh.fromMeshData(mesh)
        return t.vertexCount - t.halfEdgeCount / 2 + t.faceCount
    }

    @Test
    fun aBoxKeepsItsSizeAtEveryResolution() {
        var last = 0
        for (resolution in VoxelRemesh.RESOLUTIONS) {
            val result = run(box, resolution)
            assertEquals(8f, volume(result), if (resolution == 16) 0.3f else 0.15f)
            assertEquals(2, euler(result))
            assertTrue(result.triangleCount > last)
            last = result.triangleCount
        }
    }

    @Test
    fun curvedShapesKeepTheirTopology() {
        val sphere = PrimitiveGenerator.createUVSphere(radius = 1f)
        assertEquals(volume(sphere), volume(run(sphere, 32)), 0.1f)
        assertEquals(2, euler(run(sphere, 32)))
        assertEquals(0, euler(run(PrimitiveGenerator.createTorus(), 48)))
        for (mesh in listOf(
            PrimitiveGenerator.createCylinder(),
            PrimitiveGenerator.createPyramid(),
            PrimitiveGenerator.createWedge(),
            PrimitiveGenerator.createIcoSphere()
        )) {
            for (resolution in listOf(16, 32)) run(mesh, resolution)
        }
    }

    @Test
    fun partsThinnerThanAVoxelAreLostNotBroken() {
        val wire = PrimitiveGenerator.createTorus(1f, 0.05f)
        assertNull(VoxelRemesh.remesh(wire, 16))
        run(wire, 32) // whatever survives is still a closed surface
    }

    @Test
    fun overlappingPartsAreFused() {
        val two = MeshData(
            vertices = box.vertices + FloatArray(box.vertices.size) { box.vertices[it] + 1f },
            normals = box.normals + box.normals,
            uvs = box.uvs + box.uvs,
            indices = box.indices + IntArray(box.indices.size) { box.indices[it] + box.vertexCount }
        )
        val result = run(two, 48)
        assertEquals(15f, volume(result), 0.3f)
        assertEquals(2, euler(result))
    }

    @Test
    fun keepsWeightsAndColors() {
        val rigged = box.copy(
            weights = (0 until box.vertexCount).associateWith { listOf(VertexWeight("b", 1f)) },
            vertexColors = FloatArray(box.vertexCount * 4) { 0.5f }
        )
        val result = run(rigged, 16)
        assertEquals(result.vertexCount, result.weights.size)
        assertTrue(result.vertexColors!!.all { kotlin.math.abs(it - 0.5f) < 1e-4f })
    }

    @Test
    fun refusesOpenMeshes() {
        assertNull(VoxelRemesh.remesh(PrimitiveGenerator.createPlane(), 32))
        assertNull(VoxelRemesh.remesh(box, 4))
    }
}
