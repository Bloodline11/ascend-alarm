package com.shadow.ascend.domain

/** When the Wake-Up Checks of one morning fall. Pure, so every transition can be unit tested. */
object CheckSchedule {
    /** Never plan a middle check closer than this to the final one at main alarm time. */
    const val FINAL_MARGIN_MS = 90_000L
    /** After passing a check the next one is never sooner than this, even if its planned time has gone. */
    const val MIN_GAP_MS = 60_000L

    /**
     * [startMs] is when he proved he was awake (pre-alarm or quiz). The first check is [firstDelayMin] later, the next ones every
     * [spacingMin]. If the main alarm time [mainMs] is still ahead, the LAST check is exactly at [mainMs]. If it has
     * gone, the checks simply run [count] times from the first.
     */
    fun plan(startMs: Long, mainMs: Long, count: Int, firstDelayMin: Int, spacingMin: Int): List<Long> {
        val n = count.coerceIn(1, 4)
        val first = startMs + firstDelayMin.coerceIn(1, 30) * 60_000L
        val spacing = spacingMin.coerceIn(3, 15) * 60_000L
        // Main alarm time already gone (or about to be): just run the checks from the first.
        if (mainMs <= startMs + MIN_GAP_MS) return List(n) { first + it * spacing }
        val times = mutableListOf<Long>()
        var t = first
        while (times.size < n - 1 && t <= mainMs - FINAL_MARGIN_MS) {
            times += t
            t += spacing
        }
        times += mainMs
        return times
    }

    /** Planned time of check [index], never in the past by more than a minute-gap from [nowMs]. */
    fun nextAt(plan: List<Long>, index: Int, nowMs: Long): Long = maxOf(plan.getOrElse(index) { nowMs }, nowMs + MIN_GAP_MS)
}
