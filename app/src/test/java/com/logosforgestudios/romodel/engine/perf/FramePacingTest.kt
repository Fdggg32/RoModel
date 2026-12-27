package com.logosforgestudios.romodel.engine.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class FramePacingTest {
    /** Frames drawn in two seconds of display callbacks with up to 0.3 ms of jitter. */
    private fun drawnPerSecond(displayHz: Int, targetFps: Int): Int {
        val jitter = longArrayOf(0, -300_000, 200_000, -150_000, 300_000)
        var last = 0L
        var drawn = 0
        for (i in 0 until displayHz * 2) {
            val now = 1_000_000_000L + i * 1_000_000_000L / displayHz + jitter[i % jitter.size]
            if (FramePacing.shouldRender(now, last, targetFps)) {
                last = now
                drawn++
            }
        }
        return drawn / 2
    }

    @Test
    fun capsHoldDespiteJitter() {
        assertEquals(60, drawnPerSecond(60, 60))
        assertEquals(30, drawnPerSecond(60, 30))
        assertEquals(60, drawnPerSecond(120, 60))
        assertEquals(30, drawnPerSecond(120, 30))
        assertEquals(120, drawnPerSecond(120, 0))
    }
}
