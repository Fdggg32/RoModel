package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import kotlin.random.Random

/** The faster paths must give the same results as the full ones they replaced. */
class ElementPerformanceTest {

    @Test
    fun localNormalsMatchAFullRecompute() {
        val random = Random(7)
        val meshes = listOf(
            PrimitiveGenerator.createCube(), PrimitiveGenerator.createUVSphere(0.5f, 32, 17),
            PrimitiveGenerator.createIcoSphere(0.5f, 2)
        )
        for (mesh in meshes) repeat(20) {
            val picked = List(1 + random.nextInt(5)) { random.nextInt(mesh.vertexCount) }.toSet()
            val moved = ElementEditing.transform(mesh, picked) { it + Vec3(0.07f, -0.03f, 0.05f) }
            val full = MeshData.computeSmoothNormalsKotlin(moved.vertices, moved.indices)
            val expected = mesh.normals.copyOf()
            for (t in 0 until mesh.triangleCount) {
                val corners = IntArray(3) { mesh.indices[t * 3 + it] }
                if (corners.none { it in picked }) continue
                for (v in corners) for (c in 0 until 3) expected[v * 3 + c] = full[v * 3 + c]
            }
            assertArrayEquals(expected, moved.normals, 1e-5f)
        }
    }

    @Test
    fun aRepeatedPickAndAPickAfterAnEditUseTheRightTopology() {
        val cube = PrimitiveGenerator.createCube()
        fun pick(mesh: MeshData, at: Vec3) = ElementEditing.pick(
            mesh, ElementKind.VERTEX, List(mesh.vertexCount) { ElementEditing.position(mesh.vertices, it) },
            at.x * 100f, at.y * 100f, 10f, Vec3(3f, 3f, 3f), Vec3(-1f, -1f, -1f).normalized()
        ) { it.x * 100f to it.y * 100f }

        val corner = cube.computeAABB().max
        val first = pick(cube, corner)
        assertNotNull(first)
        assertEquals(first, pick(cube, corner))

        val moved = ElementEditing.transform(cube, first!!.indices) { it + Vec3(1f, 0f, 0f) }
        val again = pick(moved, corner + Vec3(1f, 0f, 0f))
        assertEquals(first.indices, again!!.indices)
    }
}
