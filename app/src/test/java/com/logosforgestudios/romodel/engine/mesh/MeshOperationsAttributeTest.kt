package com.logosforgestudios.romodel.engine.mesh

import com.logosforgestudios.romodel.engine.scene.VertexWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshOperationsAttributeTest {

    @Test
    fun insetAndSubdivisionPreserveVertexColorsAndSkinWeights() {
        val source = PrimitiveGenerator.createBox(2f, 2f, 2f)
        val attributed = source.copy(
            vertexColors = FloatArray(source.vertexCount * 4) { index -> (index % 4 + 1) / 5f },
            weights = (0 until source.vertexCount).associateWith {
                listOf(VertexWeight("root", 0.6f), VertexWeight("arm", 0.4f))
            }
        )

        val inset = MeshOperations.insetFaces(attributed, setOf(0), 0.25f)
        val subdivided = MeshOperations.subdivideSimple(attributed)

        for (result in listOf(inset, subdivided)) {
            assertEquals(result.vertexCount * 4, result.vertexColors?.size)
            assertEquals(result.vertexCount, result.weights.size)
            assertTrue(result.vertexColors!!.all { it.isFinite() })
            for (vertexWeights in result.weights.values) {
                assertEquals(1f, vertexWeights.sumOf { it.weight.toDouble() }.toFloat(), 1e-5f)
                assertEquals(setOf("root", "arm"), vertexWeights.map { it.boneId }.toSet())
            }
        }
    }

    @Test
    fun extrudeFacesPreservesVertexColorsAndSkinWeights() {
        val source = PrimitiveGenerator.createBox(2f, 2f, 2f)
        val colored = source.copy(
            vertexColors = FloatArray(source.vertexCount * 4) { index ->
                ((index / 4) % 4 + 1) / 5f
            },
            weights = (0 until source.vertexCount).associateWith {
                listOf(VertexWeight("root", 0.75f), VertexWeight("arm", 0.25f))
            }
        )

        val result = MeshOperations.extrudeFaces(colored, setOf(0), 0.35f)

        assertEquals(result.vertexCount * 4, result.vertexColors?.size)
        assertEquals(result.vertexCount, result.weights.size)
        assertTrue(result.weights.keys.all { it in 0 until result.vertexCount })
        for (vertexWeights in result.weights.values) {
            assertEquals(1f, vertexWeights.sumOf { it.weight.toDouble() }.toFloat(), 1e-5f)
            assertEquals(setOf("root", "arm"), vertexWeights.map { it.boneId }.toSet())
        }
        assertNotNull(result.vertexColors)
        assertTrue(result.vertexColors!!.all { it.isFinite() })
    }
}
