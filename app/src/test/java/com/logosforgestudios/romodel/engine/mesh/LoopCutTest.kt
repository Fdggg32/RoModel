package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LoopCutTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun p(mesh: MeshData, v: Int) = ElementEditing.position(mesh.vertices, v)

    /** First triangle edge whose end points satisfy the test. */
    private fun edge(mesh: MeshData, test: (Vec3, Vec3) -> Boolean): Pair<Int, Int> {
        for (t in 0 until mesh.triangleCount) for (k in 0 until 3) {
            val a = mesh.indices[t * 3 + k]
            val b = mesh.indices[t * 3 + (k + 1) % 3]
            if (test(p(mesh, a), p(mesh, b))) return a to b
        }
        throw AssertionError("no such edge")
    }

    private fun cut(mesh: MeshData, e: Pair<Int, Int>) = LoopCut.cut(mesh, e.first, e.second)!!

    private fun area(mesh: MeshData): Float {
        var total = 0f
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = (0 until 3).map { p(mesh, mesh.indices[t * 3 + it]) }
            total += (b - a).cross(c - a).length() / 2f
        }
        return total
    }

    /** Same surface, sound topology, no cracks. */
    private fun check(before: MeshData, after: MeshData): HalfEdgeMesh {
        assertEquals(after.vertices.size, after.normals.size)
        assertEquals(after.vertexCount * 2, after.uvs.size)
        assertTrue(after.indices.all { it in 0 until after.vertexCount })
        val old = HalfEdgeMesh.fromMeshData(before)
        val new = HalfEdgeMesh.fromMeshData(after)
        assertTrue(new.validate().isEmpty())
        assertEquals(0, new.nonManifoldEdgeCount)
        assertEquals(old.degenerateTriangleCount, new.degenerateTriangleCount)
        assertEquals(old.boundaryLoops().size, new.boundaryLoops().size)
        if (old.isClosedManifold) assertTrue(new.isClosedManifold)
        assertEquals(area(before), area(after), area(before) * 1e-4f)
        return new
    }

    private fun vertical(a: Vec3, b: Vec3) = abs(a.x - b.x) < 1e-5f && abs(a.z - b.z) < 1e-5f && abs(a.y - b.y) > 1e-3f

    @Test
    fun cuttingABoxMakesAClosedLoopAroundIt() {
        val result = cut(box, edge(box, ::vertical))
        val topology = check(box, result.mesh)
        assertEquals(4, result.loop.size)
        assertEquals(12, topology.vertexCount)
        assertEquals(20, topology.faceCount)
        for ((a, b) in result.loop) {
            assertEquals(0f, p(result.mesh, a).y, 1e-5f)
            assertEquals(0f, p(result.mesh, b).y, 1e-5f)
        }
    }

    @Test
    fun aSecondCutGoesThroughTheNewQuads() {
        val once = cut(box, edge(box, ::vertical)).mesh
        val twice = cut(once, edge(once) { a, b -> vertical(a, b) && a.y >= 0f && b.y >= 0f })
        check(once, twice.mesh)
        assertEquals(4, twice.loop.size)
        for ((a, _) in twice.loop) assertEquals(0.5f, p(twice.mesh, a).y, 1e-5f)
    }

    @Test
    fun cuttingCylinderTorusAndSphere() {
        val cylinder = PrimitiveGenerator.createCylinder(segments = 24)
        val around = cut(cylinder, edge(cylinder, ::vertical))
        check(cylinder, around.mesh)
        assertEquals(24, around.loop.size)

        // Along the height the strip ends in one triangle of each cap.
        val rim = edge(cylinder) { a, b -> a.y > 0f && b.y > 0f && abs(a.x) + abs(a.z) > 0.1f && abs(b.x) + abs(b.z) > 0.1f }
        val down = cut(cylinder, rim)
        check(cylinder, down.mesh)
        assertEquals(1, down.loop.size)

        val torus = PrimitiveGenerator.createTorus()
        val ring = cut(torus, torus.indices[0] to torus.indices[1])
        check(torus, ring.mesh)
        assertTrue(ring.loop.size == 16 || ring.loop.size == 32)

        val sphere = PrimitiveGenerator.createUVSphere(segments = 12, rings = 8)
        val meridian = edge(sphere) { a, b -> abs(a.y) < 1e-4f && b.y > 0.1f }
        val latitude = cut(sphere, meridian)
        check(sphere, latitude.mesh)
        assertEquals(12, latitude.loop.size)
        val equator = edge(sphere) { a, b -> abs(a.y) < 1e-4f && abs(b.y) < 1e-4f }
        check(sphere, cut(sphere, equator).mesh)
    }

    @Test
    fun cuttingAnOpenStripAndAnUnweldedMesh() {
        // Every triangle with its own vertices, as STL import produces.
        val soup = MeshData(
            vertices = FloatArray(box.indices.size * 3) { box.vertices[box.indices[it / 3] * 3 + it % 3] },
            normals = FloatArray(box.indices.size * 3) { box.normals[box.indices[it / 3] * 3 + it % 3] },
            uvs = FloatArray(box.indices.size * 2),
            indices = IntArray(box.indices.size) { it }
        )
        val result = cut(soup, edge(soup, ::vertical))
        check(soup, result.mesh)
        assertEquals(4, result.loop.size)

        val plane = PrimitiveGenerator.createPlane()
        val (a, b) = edge(plane) { u, v -> (u - v).let { abs(it.x) < 1e-5f || abs(it.z) < 1e-5f } }
        check(plane, cut(plane, a to b).mesh)
    }

    @Test
    fun midpointsKeepUvAndSkinWeights() {
        val (a, b) = edge(box, ::vertical)
        val rigged = box.copy(
            weights = (0 until box.vertexCount).associateWith {
                listOf(VertexWeight(if (p(box, it).y > 0f) "up" else "down", 1f))
            }
        )
        val result = LoopCut.cut(rigged, a, b)!!
        for ((m, n) in result.loop) for (v in listOf(m, n)) {
            assertEquals(mapOf("up" to 0.5f, "down" to 0.5f), result.mesh.weights[v]!!.associate { it.boneId to it.weight })
            val uv = listOf(result.mesh.uvs[v * 2], result.mesh.uvs[v * 2 + 1])
            assertTrue(uv.any { abs(it - 0.5f) < 1e-5f })
        }
    }

    @Test
    fun cuttingATaperedBox() {
        val tapered = ElementEditing.transform(box, (0 until box.vertexCount).filter { p(box, it).y > 0f }.toSet()) {
            Vec3(it.x * 0.3f, it.y, it.z * 0.3f)
        }
        val result = cut(tapered, edge(tapered) { a, b -> abs(a.y - b.y) > 1f && (a - b).length() < 2.5f })
        check(tapered, result.mesh)
        assertEquals(4, result.loop.size)
    }

    @Test
    fun refusesDiagonalsAndTriangleMeshes() {
        val diagonal = edge(box) { a, b -> (b - a).length() > 2.5f }
        assertNull(LoopCut.cut(box, diagonal.first, diagonal.second))
        val ico = PrimitiveGenerator.createIcoSphere()
        assertNull(LoopCut.cut(ico, ico.indices[0], ico.indices[1]))
    }

    @Test fun parallelLoopsFollowPickedDirectionAcrossAllSeams() {
        val (a, b) = edge(box, ::vertical)
        for (count in listOf(1, 3, 8)) for (position in listOf(0.05f, 0.5f, 0.85f)) {
            val result = LoopCut.cut(box, a, b, count, position)!!
            val topology = check(box, result.mesh)
            assertEquals(4 * count, result.loop.size)
            assertEquals(8 + count * 4, topology.vertexCount)
            for (i in 0 until count) {
                val y = p(box, a).y + (p(box, b).y - p(box, a).y) * (i + 2 * position) / (count + 1)
                assertEquals(4, result.loop.count { (u, v) ->
                    abs(p(result.mesh, u).y - y) < 1e-5f && abs(p(result.mesh, v).y - y) < 1e-5f
                })
            }
        }
        assertNull(LoopCut.cut(box, a, b, 9))
        assertNull(LoopCut.cut(box, a, b, 1, Float.NaN))
    }
}
