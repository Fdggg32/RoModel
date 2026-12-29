package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BridgeTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun p(mesh: MeshData, v: Int) = ElementEditing.position(mesh.vertices, v)

    /** createBox lays out four vertices per face: front, back, right, left, top, bottom. */
    private fun face(index: Int, offset: Int = 0) = (offset + index * 4 until offset + index * 4 + 4).toList()
        .let { MeshElement(ElementKind.FACE, it, it.toSet()) }

    private fun join(a: MeshData, b: MeshData, shift: Vec3) = MeshData(
        vertices = a.vertices + FloatArray(b.vertices.size) {
            b.vertices[it] + floatArrayOf(shift.x, shift.y, shift.z)[it % 3]
        },
        normals = a.normals + b.normals,
        uvs = a.uvs + b.uvs,
        indices = a.indices + IntArray(b.indices.size) { b.indices[it] + a.vertexCount }
    )

    private fun check(mesh: MeshData?): HalfEdgeMesh {
        mesh!!
        assertEquals(mesh.vertices.size, mesh.normals.size)
        assertEquals(mesh.vertexCount * 2, mesh.uvs.size)
        assertTrue(mesh.indices.all { it in 0 until mesh.vertexCount })
        assertTrue(mesh.vertices.all { it.isFinite() } && mesh.normals.all { it.isFinite() })
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        assertTrue(topology.validate().isEmpty())
        assertEquals(0, topology.nonManifoldEdgeCount)
        assertEquals(0, topology.degenerateTriangleCount)
        // Every edge is matched by one running the opposite way, or lies on a border loop.
        val border = (0 until topology.halfEdgeCount).count { topology.isBoundary(it) }
        assertEquals(border, topology.boundaryLoops().sumOf { it.size })
        return topology
    }

    private fun euler(t: HalfEdgeMesh): Int {
        val border = (0 until t.halfEdgeCount).count { t.isBoundary(it) }
        return t.vertexCount - (t.halfEdgeCount + border) / 2 + t.faceCount
    }

    /** The triangle furthest along the direction, as a picked face. */
    private fun triangleFacing(mesh: MeshData, direction: Vec3): MeshElement {
        val best = (0 until mesh.triangleCount).maxByOrNull { t ->
            (0 until 3).sumOf { p(mesh, mesh.indices[t * 3 + it]).dot(direction).toDouble() }
        }!!
        val corners = (0 until 3).map { mesh.indices[best * 3 + it] }
        return MeshElement(ElementKind.FACE, corners, corners.toSet())
    }

    @Test
    fun bridgingOppositeSidesOfASphereMakesATunnel() {
        for (sphere in listOf(PrimitiveGenerator.createUVSphere(), PrimitiveGenerator.createIcoSphere())) {
            val result = Bridge.bridge(
                sphere, listOf(triangleFacing(sphere, Vec3(1f, 0f, 0f)), triangleFacing(sphere, Vec3(-1f, 0f, 0f)))
            )
            val topology = check(result)
            assertTrue(topology.isClosedManifold)
            assertEquals(0, euler(topology))
            assertEquals(sphere.triangleCount - 2 + 6, result!!.triangleCount)
        }
    }

    @Test
    fun oppositeCubeFacesAreRefusedBecauseTheStripWouldCoverTheSides() {
        assertNull(Bridge.bridge(box, listOf(face(0), face(1))))
    }

    @Test
    fun bridgingTwoSeparateBoxesJoinsThem() {
        val two = join(box, box, Vec3(5f, 0f, 0f))
        val result = Bridge.bridge(two, listOf(face(2), face(3, box.vertexCount)))
        val topology = check(result)
        assertTrue(topology.isClosedManifold)
        assertEquals(2, euler(topology))
        for (t in result!!.indices.indices step 3) {
            val (a, b, c) = (0 until 3).map { p(result, result.indices[t + it]) }
            assertTrue((b - a).cross(c - a).length() > 0.1f) // no slivers from a twisted strip
        }
    }

    @Test
    fun bridgesOpenBordersWithDifferentVertexCounts() {
        val low = PrimitiveGenerator.createCylinder(segments = 8, capped = false)
        val high = PrimitiveGenerator.createCylinder(segments = 13, capped = false)
        val two = join(low, high, Vec3(0f, 3f, 0f))
        fun rim(y: Float): MeshElement {
            for (i in two.indices.indices) {
                val a = two.indices[i]
                val b = two.indices[if (i % 3 == 2) i - 2 else i + 1]
                if (abs(p(two, a).y - y) < 1e-4f && abs(p(two, b).y - y) < 1e-4f) {
                    return MeshElement(ElementKind.EDGE, listOf(a, b), setOf(a, b))
                }
            }
            throw AssertionError("no rim at $y")
        }
        val rigged = two.copy(weights = (0 until two.vertexCount).associateWith { listOf(VertexWeight("b", 1f)) })
        val result = Bridge.bridge(rigged, listOf(rim(0.5f), rim(2.5f)))
        val topology = check(result)
        assertEquals(2, topology.boundaryLoops().size)
        assertEquals(two.triangleCount + 8 + 13, result!!.triangleCount)
        assertEquals(result.vertexCount, result.weights.size)
        assertEquals(0, euler(topology))
    }

    @Test
    fun refusesWhatCannotBeBridged() {
        assertNull(Bridge.bridge(box, listOf(face(0))))
        assertNull(Bridge.bridge(box, listOf(face(0), face(2)))) // they share an edge
        assertNull(Bridge.bridge(box, listOf(MeshElement(ElementKind.EDGE, listOf(0, 1), setOf(0, 1))))) // closed
        val tube = PrimitiveGenerator.createCylinder(segments = 8, capped = false)
        val rims = listOf(0.5f, -0.5f).map { y ->
            val ring = (0 until tube.vertexCount).filter { abs(p(tube, it).y - y) < 1e-4f }.take(2)
            MeshElement(ElementKind.EDGE, ring, ring.toSet())
        }
        assertNull(Bridge.bridge(tube, rims)) // would lie on top of the tube itself
    }

    @Test fun segmentedBridgeKeepsAClosedSurfaceAndInterpolatesSkin() {
        val joined = join(box, box, Vec3(5f, 0f, 0f))
        val weighted = joined.copy(weights = (0 until joined.vertexCount).associateWith {
            listOf(VertexWeight(if (it < box.vertexCount) "a" else "b", 1f))
        })
        val picked = listOf(face(2), face(3, box.vertexCount))
        val result = Bridge.bridge(weighted, picked, 4)!!
        assertTrue(check(result).isClosedManifold)
        assertTrue(result.weights.values.any { weights ->
            weights.size == 2 && weights.all { abs(it.weight - 0.5f) < 1e-5f }
        })
        assertNull(Bridge.bridge(box, listOf(face(0), face(1)), 3))
        assertNull(Bridge.bridge(weighted, picked, 0))
    }
}
