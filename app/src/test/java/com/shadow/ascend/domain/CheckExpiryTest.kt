package com.shadow.ascend.domain

import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.data.RingSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckExpiryTest {
    private fun session(shown: Long?) = RingSession(
        id = 1L, epochDay = 1L, isTest = false, kind = DayKind.NORMAL, scheduledAtMs = 0L, phase = RingPhase.WAKE_CHECK_ACTIVE,
        firstRingAtMs = 0L, phaseStartedAtMs = 1_000_000L, checkShownAtMs = shown,
    )

    @Test fun neverShownCountsFromTheGraceLimit() {
        assertEquals(1_000_000L + 20_000L + 30_000L, WakeCheckRules.deadlineMs(session(null), 30))
    }

    @Test fun shownCountsFromShown() {
        assertEquals(1_005_000L + 30_000L, WakeCheckRules.deadlineMs(session(1_005_000L), 30))
    }

    @Test fun windowIsClamped() {
        assertEquals(1_000_000L + 20_000L + 30_000L, WakeCheckRules.deadlineMs(session(null), 5))
        assertEquals(1_000_000L + 20_000L + 300_000L, WakeCheckRules.deadlineMs(session(null), 9_999))
    }

    @Test fun theExactAlarmFiresAfterTheDeadlineAndTightensOnceShown() {
        val unseen = WakeCheckRules.expiryAlarmAtMs(session(null), 30)
        val seen = WakeCheckRules.expiryAlarmAtMs(session(1_002_000L), 30)
        assertTrue(unseen > WakeCheckRules.deadlineMs(session(null), 30))
        assertTrue("showing the screen can only bring the expiry sooner, never push it out", seen < unseen)
        assertEquals(WakeCheckRules.deadlineMs(session(1_002_000L), 30) + WakeCheckRules.EXPIRY_ALARM_SLACK_MS, seen)
    }
}
