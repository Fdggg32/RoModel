package com.logosforgestudios.romodel.engine.mesh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerformanceTest {

    @Test
    fun longIntMapMatchesAHashMap() {
        val random = java.util.Random(7)
        val expected = HashMap<Long, Int>()
        val map = LongIntMap(4)
        repeat(20_000) { i ->
            val key = (random.nextInt(3000) - 1500L) * 0x1_0000_0001L
            assertEquals(expected.put(key, i) ?: -1, map.put(key, i))
        }
        for ((k, v) in expected) assertEquals(v, map[k])
        assertEquals(-1, map[Long.MAX_VALUE])
        var count = 0
        map.forEachValue { count++ }
        assertEquals(expected.size, count)
    }

    @Test
    fun topologyOfADenseMeshIsStillExact() {
        val mesh = PrimitiveGenerator.createUVSphere(segments = 320, rings = 160)
        val topology = HalfEdgeMesh.fromMeshData(mesh)
        assertEquals(320 * 159 + 2, topology.vertexCount)
        assertTrue(topology.isClosedManifold)
    }
}
