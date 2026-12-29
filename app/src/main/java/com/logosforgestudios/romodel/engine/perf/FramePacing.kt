package com.logosforgestudios.romodel.engine.perf

object FramePacing {
    /**
     * Whether this display callback should draw under a [targetFps] cap (0 = no cap). Callbacks
     * arrive with jitter, so one that is slightly early still counts; without that a 60 fps cap
     * on a 60 Hz screen drops every other frame.
     */
    fun shouldRender(nowNs: Long, lastRenderedNs: Long, targetFps: Int): Boolean {
        if (targetFps <= 0 || lastRenderedNs == 0L) return true
        val interval = 1_000_000_000L / targetFps
        val slack = minOf(interval / 10, 2_000_000L)
        return nowNs - lastRenderedNs >= interval - slack
    }

    /** Leave time for temporal effects to converge. Check for input at display rate even when idle. */
    class Activity {
        private var lastChangeNs = Long.MIN_VALUE
        var idle = false
            private set

        fun cap(nowNs: Long, target: Int, changed: Boolean): Int {
            if (changed || lastChangeNs == Long.MIN_VALUE) lastChangeNs = nowNs
            idle = nowNs - lastChangeNs >= 1_500_000_000L
            return if (idle && (target <= 0 || target > 15)) 15 else target
        }
    }
}
