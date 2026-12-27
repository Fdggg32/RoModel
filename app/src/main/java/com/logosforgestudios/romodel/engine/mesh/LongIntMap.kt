package com.logosforgestudios.romodel.engine.mesh

/** Long to non-negative Int map without boxing, for topology tables built on every edit. */
internal class LongIntMap(expected: Int) {
    private var mask = Integer.highestOneBit(maxOf(expected, 8) * 2 - 1) * 2 - 1
    private var keys = LongArray(mask + 1)
    private var values = IntArray(mask + 1) { -1 }
    private var used = 0

    private fun slot(key: Long): Int {
        var h = ((key * -7046029254386353131L) ushr 32).toInt() and mask
        while (values[h] >= 0 && keys[h] != key) h = (h + 1) and mask
        return h
    }

    /** The value for [key], or -1. */
    operator fun get(key: Long): Int = values[slot(key)]

    /** Stores [value] and returns the one it replaced, or -1. */
    fun put(key: Long, value: Int): Int {
        val at = slot(key)
        val old = values[at]
        keys[at] = key
        values[at] = value
        if (old < 0 && ++used * 2 > mask) grow()
        return old
    }

    fun forEachValue(action: (Int) -> Unit) {
        for (v in values) if (v >= 0) action(v)
    }

    private fun grow() {
        val oldKeys = keys
        val oldValues = values
        mask = mask * 2 + 1
        keys = LongArray(mask + 1)
        values = IntArray(mask + 1) { -1 }
        for (i in oldValues.indices) {
            if (oldValues[i] < 0) continue
            val at = slot(oldKeys[i])
            keys[at] = oldKeys[i]
            values[at] = oldValues[i]
        }
    }
}
