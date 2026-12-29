package com.logosforgestudios.romodel.engine.mesh

import java.util.WeakHashMap

/** Packed adjacency retains triangle order and multiplicity, including shared edges. */
internal class SculptNeighbors private constructor(val offsets: IntArray, val neighbors: IntArray) {
    companion object {
        // Indices are immutable across brush samples. An edit to topology replaces the array.
        private val cache = WeakHashMap<IntArray, SculptNeighbors>()

        @Synchronized
        fun get(indices: IntArray, vertexCount: Int): SculptNeighbors {
            cache[indices]?.let { if (it.offsets.size == vertexCount + 1) return it }
            cache.clear()
            val offsets = IntArray(vertexCount + 1)
            val size = indices.size - indices.size % 3
            for (i in 0 until size) offsets[indices[i] + 1] += 2
            for (v in 0 until vertexCount) offsets[v + 1] += offsets[v]
            val next = offsets.copyOf()
            val neighbors = IntArray(size * 2)
            fun add(v: Int, a: Int, b: Int) {
                neighbors[next[v]++] = a
                neighbors[next[v]++] = b
            }
            for (i in 0 until size step 3) {
                val a = indices[i]
                val b = indices[i + 1]
                val c = indices[i + 2]
                add(a, b, c)
                add(b, a, c)
                add(c, a, b)
            }
            return SculptNeighbors(offsets, neighbors).also { cache[indices] = it }
        }
    }
}
