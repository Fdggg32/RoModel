package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.math.Vec3
import com.logosforgestudios.romodel.engine.scene.MeshData
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ElementEditingTest {

    private val box = PrimitiveGenerator.createBox(2f, 2f, 2f)
    private val eye = Vec3(0f, 0f, 5f)

    /** Pinhole camera on +Z looking at the origin; 100 px per unit on the z = 1 plane. */
    private fun project(p: Vec3) = (400f * p.x / (eye.z - p.z)) to (-400f * p.y / (eye.z - p.z))

    private fun pick(mesh: MeshData, kind: ElementKind, x: Float, y: Float): MeshElement? {
        val world = List(mesh.vertexCount) { ElementEditing.position(mesh.vertices, it) }
        val direction = Vec3(x / 400f, -y / 400f, -1f).normalized()
        return ElementEditing.pick(mesh, kind, world, x, y, 20f, eye, direction, ::project)
    }

    private fun positions(element: MeshElement) =
        element.corners.map { ElementEditing.position(box.vertices, it) }

    @Test
    fun pickingAVertexTakesEverySplitCopy() {
        val element = pick(box, ElementKind.VERTEX, 100f, -100f)!!
        assertEquals(Vec3(1f, 1f, 1f), positions(element).single())
        assertEquals(3, element.indices.size) // one per face meeting at the corner
    }

    @Test
    fun edgesAndFacesArePickedOnTheNearSide() {
        val edge = pick(box, ElementKind.EDGE, 100f, -40f)!!
        assertTrue(positions(edge).all { it.x == 1f && it.z == 1f })
        val face = pick(box, ElementKind.FACE, 30f, 20f)!!
        assertEquals(4, face.corners.size)
        assertTrue(positions(face).all { it.z == 1f })
    }

    @Test
    fun tappingEmptySpacePicksNothing() {
        for (kind in ElementKind.values()) assertNull(kind.name, pick(box, kind, 500f, 500f))
    }

    @Test
    fun movingAVertexKeepsTheMeshClosedAndItsUvs() {
        val element = pick(box, ElementKind.VERTEX, 100f, -100f)!!
        val moved = ElementEditing.transform(box, element.indices) { it + Vec3(0.5f, 0.25f, 0f) }
        val topology = HalfEdgeMesh.fromMeshData(moved)
        assertTrue(topology.isClosedManifold)
        assertEquals(8, topology.vertexCount)
        assertEquals(Vec3(1.5f, 1.25f, 1f), ElementEditing.position(moved.vertices, element.corners[0]))
        assertArrayEquals(box.uvs, moved.uvs, 0f)
        assertArrayEquals(box.indices, moved.indices)
    }

    @Test
    fun aNonFiniteResultLeavesTheMeshAlone() {
        val moved = ElementEditing.transform(box, setOf(0)) { Vec3(Float.NaN, 0f, 0f) }
        assertEquals(box, moved)
    }

    @Test
    fun irregularOpenMeshCanBeEdited() {
        val data = MeshData(
            vertices = floatArrayOf(0f, 0f, 0f, 1.3f, 0.1f, 0f, 0.2f, 0.9f, 0.3f),
            normals = FloatArray(9),
            uvs = FloatArray(6),
            indices = intArrayOf(0, 1, 2)
        )
        val face = pick(data, ElementKind.FACE, 30f, -20f)!!
        assertEquals(3, face.corners.size)
        val moved = ElementEditing.transform(data, face.indices) { it * 2f }
        assertEquals(2.6f, moved.vertices[3], 1e-5f)
    }

    @Test fun pickIndexBelongsToOneMeshAndIsReleasedWithIt() {
        val cache = ElementEditing.PickCache()
        val first = cache.index(box)
        org.junit.Assert.assertSame(first, cache.index(box))
        cache.retain(com.logosforgestudios.romodel.engine.scene.StudioScene())
        org.junit.Assert.assertNotSame(first, cache.index(box))
        val other = box.copy(vertices = box.vertices.copyOf())
        org.junit.Assert.assertNotSame(cache.index(box), cache.index(other))
    }

    @Test fun smoothingUsesPackedNeighborsWithOriginalWeights() {
        val indices = intArrayOf(0, 1, 2, 0, 2, 3)
        val rows = SculptNeighbors.get(indices, 4)
        assertArrayEquals(intArrayOf(0, 4, 6, 10, 12), rows.offsets)
        assertArrayEquals(intArrayOf(1, 2, 2, 3, 0, 2, 0, 1, 0, 3, 0, 2), rows.neighbors)
        org.junit.Assert.assertSame(rows, SculptNeighbors.get(indices, 4))
        org.junit.Assert.assertNotSame(rows, SculptNeighbors.get(indices.copyOf(), 4))
        val brush = com.logosforgestudios.romodel.engine.scene.SculptBrush.SMOOTH
        org.junit.Assert.assertSame(box, MeshOperations.applySculptStroke(box, Vec3.ZERO, brush, 0.01f, 1f))
        val input = box.vertices.copyOf()
        val result = MeshOperations.applySculptStroke(box, Vec3.ZERO, brush, 10f, 1f, symmetryX = true)
        assertArrayEquals(input, box.vertices, 0f)
        assertTrue(!result.vertices.contentEquals(input))
    }
}
