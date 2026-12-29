package com.logosforgestudios.romodel.engine.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class PerfStatsTest {
    @Test
    fun averagesFramesKeepsTheSlowOnesAndSkipsPauses() {
        PerfStats.reset()
        var time = 1_000_000L
        PerfStats.onFrame(time)
        repeat(99) { time += 10_000_000L; PerfStats.onFrame(time) }
        time += 110_000_000L
        PerfStats.onFrame(time)
        time += 5_000_000_000L // the app was in the background
        PerfStats.onFrame(time)

        assertEquals(11f, PerfStats.averageFrameMs(), 0.01f)
        assertEquals(110f, PerfStats.worstFrameMs(), 0.01f)

        PerfStats.onSceneRebuild(30_000_000L)
        PerfStats.onSceneRebuild(20_000_000L)
        assertEquals(2, PerfStats.rebuilds)
        assertEquals(20f, PerfStats.lastRebuildMs, 0.01f)
        assertEquals(30f, PerfStats.worstRebuildMs, 0.01f)
        PerfStats.reset()
        assertEquals(0f, PerfStats.averageFrameMs(), 0f)
    }

    @Test fun idleIntervalsAndUploadWorkAreCountedSeparately() {
        PerfStats.reset()
        PerfStats.onFrame(1_000_000L)
        PerfStats.onFrame(67_000_000L, resting = true)
        PerfStats.onFrame(134_000_000L)
        PerfStats.onFrame(144_000_000L)
        PerfStats.onPrepared(30_000_000L, 2)
        PerfStats.onSceneRebuild(2_000_000L, 3)
        assertEquals(10f, PerfStats.averageFrameMs(), 0.01f)
        assertEquals(2, PerfStats.supersededParts)
        assertEquals(3, PerfStats.uploadedParts)
        assertEquals(30f, PerfStats.preparationMs, 0.01f)
        PerfStats.reset()
        assertEquals(0, PerfStats.uploadedParts)
        assertEquals(0, PerfStats.supersededParts)
    }
}
