package com.logosforgestudios.romodel.engine.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class TextureBytesCacheTest {
    @Test
    fun loadsOnceRetriesFailuresAndStaysBounded() {
        TextureBytesCache.clear()
        var loads = 0
        fun load(key: String, size: Int) = TextureBytesCache.getOrPut(key) { loads++; ByteArray(size) }

        val first = load("a", 10)
        assertSame(first, load("a", 10))
        assertEquals(1, loads)

        assertNull(TextureBytesCache.getOrPut("missing") { null })
        load("missing", 1)
        assertEquals(2, loads)

        load("big1", 20 * 1024 * 1024)
        load("big2", 20 * 1024 * 1024) // evicts the older entries
        load("big1", 20 * 1024 * 1024)
        assertEquals(5, loads)
        TextureBytesCache.clear()
    }
}
