package com.shadow.ascend.domain

import com.shadow.ascend.domain.RecoveryPolicy.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryPolicyTest {
    private val now = 10_000_000_000L
    private fun decide(heartbeatAgoMs: Long, startedAgoMs: Long, running: Boolean = false, autoStop: Int = 30) =
        RecoveryPolicy.forActiveRing(now, now - heartbeatAgoMs, now - startedAgoMs, running, autoStop)

    @Test fun liveServiceIsLeftAlone() = assertEquals(Action.NONE, decide(10 * 60_000L, 10 * 60_000L, running = true))

    @Test fun freshHeartbeatIsLeftAlone() = assertEquals(Action.NONE, decide(60_000L, 10 * 60_000L))

    @Test fun killedInsideWindowResumes() = assertEquals(Action.RESUME, decide(3 * 60_000L, 5 * 60_000L))

    @Test fun killedJustBeforeWindowEndResumes() = assertEquals(Action.RESUME, decide(25 * 60_000L, 29 * 60_000L))

    @Test fun killedForFortyMinutesStillResumes() = assertEquals(Action.RESUME, decide(40 * 60_000L, 45 * 60_000L))

    @Test fun killedForMoreThanFourHoursFails() = assertEquals(Action.FAIL, decide(4 * 3_600_000L + 60_000L, 5 * 3_600_000L))

    @Test fun windowIsClampedToAtLeastFiveMinutes() = assertEquals(Action.RESUME, decide(2 * 60_000L, 4 * 60_000L, autoStop = 0))

    @Test fun threeAndAHalfHoursOffStillResumes() = assertEquals(Action.RESUME, decide(210 * 60_000L, 215 * 60_000L, autoStop = 999))
}
