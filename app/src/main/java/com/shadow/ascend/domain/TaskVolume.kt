package com.shadow.ascend.domain

/**
 * Decides when the alarm may be quiet while he works on a task, and when it must be at full volume.
 * Loud until he presses Start. Quiet only on real PROGRESS (a correct answer, a counted step, a scan), never on touches.
 * Back to loud, and latched, when the time limit runs out, 30 s pass with no progress, he leaves the screen
 * or he gets several answers wrong in a row. After that only Start and fresh progress earn quiet again.
 */
class TaskVolumeGovernor(
    private val quietOnFirstStart: Boolean,
    private val limitMs: Long,
    private val idleMs: Long = IDLE_MS,
    private val wrongLimit: Int = WRONG_LIMIT,
    private val extendMs: Long = EXTEND_MS,
) {
    enum class State { WAITING, STARTED_LOUD, QUIET, STALLED }

    var state: State = State.WAITING
        private set
    private var firstStartDone = false
    private var deadlineAt = 0L
    private var lastProgressAt = 0L
    private var wrongStreak = 0

    val started: Boolean get() = state == State.STARTED_LOUD || state == State.QUIET

    @Synchronized
    fun onStart(now: Long, limit: Long = limitMs) {
        if (state == State.STARTED_LOUD || state == State.QUIET) return
        deadlineAt = now + limit
        lastProgressAt = now
        wrongStreak = 0
        state = if (!firstStartDone && quietOnFirstStart) State.QUIET else State.STARTED_LOUD
        firstStartDone = true
    }

    /** A correct answer, a counted step or a successful scan. */
    @Synchronized
    fun onProgress(now: Long) {
        evaluate(now)
        if (state != State.STARTED_LOUD && state != State.QUIET) return
        lastProgressAt = now
        deadlineAt += extendMs
        wrongStreak = 0
        if (state == State.STARTED_LOUD) state = State.QUIET
    }

    /** The next task in a chain began: it gets its own time limit. */
    @Synchronized
    fun onNewTask(now: Long, newLimitMs: Long) {
        evaluate(now)
        if (started) deadlineAt = maxOf(deadlineAt, now + newLimitMs)
    }

    @Synchronized
    fun onWrong(now: Long) {
        evaluate(now)
        if (!started) return
        wrongStreak++
        if (wrongStreak >= wrongLimit) state = State.STALLED
    }

    /** He left the task, the screen went off, focus was lost or the app went to the background. */
    @Synchronized
    fun onLeave(now: Long) {
        evaluate(now)
        if (started) state = State.STALLED
    }

    /** True when the alarm may be quiet right now. */
    @Synchronized
    fun quiet(now: Long): Boolean {
        evaluate(now)
        return state == State.QUIET
    }

    private fun evaluate(now: Long) {
        if (!started) return
        if (now > deadlineAt || (state == State.QUIET && now - lastProgressAt > idleMs)) state = State.STALLED
    }

    companion object {
        const val IDLE_MS = 30_000L
        const val EXTEND_MS = 20_000L
        const val WRONG_LIMIT = 3
    }
}
