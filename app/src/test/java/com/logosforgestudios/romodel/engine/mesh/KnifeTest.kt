package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class KnifeTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)

    private fun p(mesh: MeshData, v: Int) = ElementEditing.position(mesh.vertices, v)

    private fun world(mesh: MeshData) = List(mesh.vertexCount) { p(mesh, it) }

    /** A line seen from [eye] running between two points. */
    private fun stroke(eye: Vec3, a: Vec3, b: Vec3) = KnifeStroke(eye, (a - eye).normalized(), (b - eye).normalized())

    private fun cut(mesh: MeshData, s: KnifeStroke) = Knife.cut(mesh, world(mesh), s)

    private fun area(mesh: MeshData): Float {
        var total = 0f
        for (t in 0 until mesh.triangleCount) {
            val (a, b, c) = (0 until 3).map { p(mesh, mesh.indices[t * 3 + it]) }
            total += (b - a).cross(c - a).length() / 2f
        }
        return total
    }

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

    private val front = Vec3(0f, 0f, 6f)

    @Test
    fun cutsOnlyTheFaceInSight() {
        val result = cut(box, stroke(front, Vec3(-2f, 0.3f, 1f), Vec3(2f, 0.3f, 1f)))!!
        check(box, result.mesh)
        assertTrue(result.edges.isNotEmpty())
        for ((a, b) in result.edges) for (v in listOf(a, b)) {
            assertEquals(0.3f, p(result.mesh, v).y, 1e-4f)
            assertEquals(1f, p(result.mesh, v).z, 1e-4f) // the back face is untouched
        }
        assertEquals(2f, result.edges.sumOf { (a, b) -> (p(result.mesh, a) - p(result.mesh, b)).length().toDouble() }.toFloat(), 1e-4f)
    }

    @Test
    fun aShortStrokeCutsOnlyWhereItPasses() {
        val result = cut(box, stroke(front, Vec3(-0.5f, 0.3f, 1f), Vec3(0.5f, 0.3f, 1f)))!!
        check(box, result.mesh)
        // Only the face diagonal lies between the two ends.
        assertEquals(box.triangleCount + 2, result.mesh.triangleCount)
    }

    @Test
    fun cutsTwoFacesSeenAtAnAngle() {
        val eye = Vec3(4f, 0f, 4f)
        val result = cut(box, stroke(eye, Vec3(-1.5f, 0.25f, 1.5f), Vec3(1.5f, 0.25f, -1.5f)))!!
        check(box, result.mesh)
        val points = result.edges.flatMap { listOf(p(result.mesh, it.first), p(result.mesh, it.second)) }
        assertTrue(points.any { abs(it.z - 1f) < 1e-4f && it.x < 0.5f })
        assertTrue(points.any { abs(it.x - 1f) < 1e-4f && it.z < 0.5f })
    }

    @Test
    fun cutsCurvedAndUnweldedMeshesWithoutCracks() {
        val eye = Vec3(1f, 1.5f, 4f)
        val soup = MeshData(
            vertices = FloatArray(box.indices.size * 3) { box.vertices[box.indices[it / 3] * 3 + it % 3] },
            normals = FloatArray(box.indices.size * 3) { box.normals[box.indices[it / 3] * 3 + it % 3] },
            uvs = FloatArray(box.indices.size * 2),
            indices = IntArray(box.indices.size) { it }
        )
        for (mesh in listOf(
            soup,
            PrimitiveGenerator.createUVSphere(),
            PrimitiveGenerator.createIcoSphere(),
            PrimitiveGenerator.createTorus(),
            PrimitiveGenerator.createCylinder()
        )) {
            val result = cut(mesh, stroke(eye, Vec3(-2f, 0.07f, 0f), Vec3(2f, 0.13f, 0f)))!!
            check(mesh, result.mesh)
            assertTrue(result.mesh.triangleCount > mesh.triangleCount)
        }
    }

    @Test
    fun keepsUvAndSkinWeightsAlongTheCut() {
        val rigged = box.copy(
            weights = (0 until box.vertexCount).associateWith {
                listOf(VertexWeight(if (p(box, it).y > 0f) "up" else "down", 1f))
            }
        )
        val result = cut(rigged, stroke(front, Vec3(-2f, 0.5f, 1f), Vec3(2f, 0.5f, 1f)))!!
        for ((a, b) in result.edges) for (v in listOf(a, b)) {
            val weights = result.mesh.weights[v]!!.associate { it.boneId to it.weight }
            assertEquals(0.75f, weights.getValue("up"), 1e-3f)
            assertEquals(0.75f, result.mesh.uvs[v * 2 + 1], 1e-3f)
        }
    }

    @Test
    fun aStrokeThatMissesChangesNothing() {
        assertNull(cut(box, stroke(front, Vec3(-2f, 3f, 1f), Vec3(2f, 3f, 1f))))
        assertNull(cut(box, KnifeStroke(front, Vec3(0f, 0f, -1f), Vec3(0f, 0f, -1f))))
    }

    @Test fun bentGestureInsertsTheCornerOnlyOnTheVisibleFace() {
        val source = box.copy(vertexColors = FloatArray(box.vertexCount * 4) { 0.7f },
            weights = (0 until box.vertexCount).associateWith { listOf(VertexWeight("bone", 1f)) })
        val bend = Vec3(0.1f, 0.42f, 1f)
        val gesture = stroke(front, Vec3(-2f, -0.4f, 1f), Vec3(2f, -0.4f, 1f))
            .copy(bends = listOf((bend - front).normalized()))
        val result = Knife.path(source, com.logosforgestudios.romodel.engine.math.Mat4.identity(), gesture)!!
        check(source, result.mesh)
        val points = world(result.mesh)
        assertTrue(points.any { (it - bend).length() < 1e-4f })
        assertTrue(result.edges.size >= 2)
        assertTrue(result.mesh.vertexColors!!.all { abs(it - 0.7f) < 1e-5f })
        assertEquals(result.mesh.vertexCount, result.mesh.weights.size)
        assertTrue(result.edges.all { (a, b) -> points[a].z > 0.999f && points[b].z > 0.999f })
    }
}
