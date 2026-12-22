package com.shadow.ascend.qa

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.shadow.ascend.alarm.RingController
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.ProofType
import com.shadow.ascend.domain.WakeCheckRules
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.qa.Qa.c
import com.shadow.ascend.qa.Qa.device
import com.shadow.ascend.qa.Qa.pkg
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The soft wake: proof on the pre-alarm skips the quiz, a missed check brings the full alarm and quiz, MAIN stays armed. */
@RunWith(AndroidJUnit4::class)
class SoftWakeFlowTest {
    @Before fun setUp() {
        val base = Qa.testSettings()
        Qa.reset(base.copy(alarm = base.alarm.copy(preAlarmEnabled = true, wakeChecks = 2, wakeCheckResponseSeconds = 30)))
        c.scheduler.scheduleNext("qa")
        RingController.proofOverrideForTest = ProofType.TYPING
    }

    @After fun tearDown() {
        RingController.proofOverrideForTest = null
        Qa.reset()
    }

    private fun armedDay() = c.state.armed.value!!.epochDay

    @Test fun proofOnTheSoftWakeSkipsTheQuizAndAMissedCheckBringsTheFullAlarm() {
        val day = armedDay()
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        Qa.waitUntil(20_000, "soft wake ringing") { Qa.phase() == RingPhase.PRE_RINGING }
        Qa.waitUntil(20_000, "soft wake service in the foreground") { Qa.ringServiceIsForeground() }
        Qa.waitUntil(20_000, "soft wake screen with I'm up") { Qa.ringActivityResumed() && device.hasObject(By.pkg(pkg).text("I'm up")) }
        assertTrue("the MAIN alarm stays armed while the soft wake rings", c.scheduler.isArmed(AlarmKind.MAIN))
        Qa.screenshot("30_soft_wake")

        // "I'm up" opens the proof, not the maths quiz.
        Qa.find(By.pkg(pkg).text("I'm up")).click()
        Qa.waitUntil(15_000, "proof on screen") { device.hasObject(By.pkg(pkg).textStartsWith("Type this")) }
        Qa.screenshot("31_soft_wake_proof")
        // Too quick is refused; after a human-possible time it is accepted.
        c.state.updateSession { it.copy(checkShownAtMs = System.currentTimeMillis() - 1_000L) }
        assertFalse(c.wakeFlow.passPreAlarm(ProofType.TYPING))
        c.state.updateSession { it.copy(checkShownAtMs = System.currentTimeMillis() - 30_000L) }
        assertTrue(c.wakeFlow.passPreAlarm(ProofType.TYPING))

        val s = c.state.session.value!!
        assertEquals(RingPhase.WAKE_CHECK_PENDING, s.phase)
        assertTrue(s.softWake)
        assertFalse("main alarm has not fired", s.mainFired)
        assertEquals(2, s.checkTimes.size)
        assertEquals(s.scheduledAtMs, s.checkTimes.last())
        assertNotNull(s.dismissedAtMs)
        assertTrue("MAIN is still armed, so the proof can never cancel the safety net", c.scheduler.isArmed(AlarmKind.MAIN))
        assertEquals(s.scheduledAtMs, c.state.armed.value!!.triggerAtMs)

        // A check is missed: the full alarm and the quiz come at once.
        c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
        Qa.waitUntil(15_000, "check active") { Qa.phase() == RingPhase.WAKE_CHECK_ACTIVE }
        Qa.waitUntil(15_000, "check screen") { device.hasObject(By.pkg(pkg).text("Still up?")) }
        // The window counts from when the screen showed (just now) and the exact expiry alarm trails it by a second: window + margin, computed from the settings.
        val windowMs = c.settings.current.alarm.checkWindowSeconds * 1000L
        Qa.waitUntil(windowMs + WakeCheckRules.SHOW_GRACE_MS + 25_000L, "missed check escalates to the full alarm") { Qa.phase() == RingPhase.RINGING }
        assertTrue(c.state.session.value!!.wakeCheckMissed)
        Qa.assertRinging(expectLocked = false, label = "escalation")
        Qa.screenshot("32_escalated_full_alarm")

        // The quiz, then the sequence restarts from the first check.
        Qa.startAndSolveMission()
        Qa.waitUntil(10_000, "checks restart after the quiz") { Qa.phase() == RingPhase.WAKE_CHECK_PENDING }
        assertEquals(0, c.state.session.value!!.wakeChecksPassed)

        repeat(2) {
            c.wakeFlow.onAlarmFired(AlarmKind.WAKE_CHECK, day, 0)
            Qa.waitUntil(10_000, "check active again") { Qa.phase() == RingPhase.WAKE_CHECK_ACTIVE }
            Qa.passCheckAfterProof()
        }
        Qa.waitUntil(10_000, "morning finished") { c.state.session.value == null }
        assertEquals(WakeOutcome.FAIL, c.state.ledger.value.single().outcome)
    }

    @Test fun anUnansweredSoftWakeLeavesTheMainAlarmAndQuizUntouched() {
        val day = armedDay()
        c.wakeFlow.onAlarmFired(AlarmKind.PRE, day, 0)
        Qa.waitUntil(20_000, "soft wake ringing") { Qa.phase() == RingPhase.PRE_RINGING }
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = false, label = "main after an unanswered soft wake")
        assertFalse("no checks were skipped", c.state.session.value!!.softWake)
        Qa.startAndSolveMission()
        Qa.waitUntil(10_000, "quiz leads to checks") { Qa.phase() == RingPhase.WAKE_CHECK_PENDING }
    }
}
