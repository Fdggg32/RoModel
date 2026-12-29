package com.logosforgestudios.romodel.engine.perf

/** Frame pacing and scene rebuild timings, shown with the stats overlay. Main thread only. */
object PerfStats {
    private const val CAPACITY = 600

    private val frames = FloatArray(CAPACITY)
    private var count = 0
    private var next = 0
    private var lastFrameNs = 0L

    var uploadedParts = 0
        private set
    var supersededParts = 0
        private set
    var preparationMs = 0f
        private set

    fun onPrepared(durationNs: Long, superseded: Int) {
        preparationMs = durationNs / 1e6f
        supersededParts += superseded
    }

    var rebuilds = 0
        private set
    var lastRebuildMs = 0f
        private set
    var worstRebuildMs = 0f
        private set

    var idle = false
        private set

    /** Only count rendered frames. Exclude deliberate idle pacing from interaction latency. */
    fun onFrame(timeNs: Long, resting: Boolean = false) {
        idle = resting
        if (idle) {
            lastFrameNs = 0L
            return
        }
        val delta = timeNs - lastFrameNs
        if (lastFrameNs != 0L && delta in 1L..1_000_000_000L) {
            frames[next] = delta / 1e6f
            next = (next + 1) % CAPACITY
            if (count < CAPACITY) count++
        }
        lastFrameNs = timeNs
    }

    fun onSceneRebuild(durationNs: Long, parts: Int = 1) {
        uploadedParts += parts
        rebuilds++
        lastRebuildMs = durationNs / 1e6f
        worstRebuildMs = maxOf(worstRebuildMs, lastRebuildMs)
    }

    fun averageFrameMs(): Float = if (count == 0) 0f else frames.take(count).average().toFloat()

    /** Mean of the slowest 1% of recent frames. */
    fun worstFrameMs(): Float {
        if (count == 0) return 0f
        val slowest = maxOf(count / 100, 1)
        return frames.copyOf(count).apply { sort() }.takeLast(slowest).average().toFloat()
    }

    fun reset() {
        idle = false
        count = 0
        next = 0
        lastFrameNs = 0L
        rebuilds = 0
        uploadedParts = 0
        supersededParts = 0
        preparationMs = 0f
        lastRebuildMs = 0f
        worstRebuildMs = 0f
    }
}
