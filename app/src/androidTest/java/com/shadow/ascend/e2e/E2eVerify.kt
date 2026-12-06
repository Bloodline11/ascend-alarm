package com.shadow.ascend.e2e

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.alarm.RingController
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.qa.Qa
import com.shadow.ascend.qa.Qa.c
import com.shadow.ascend.ui.ring.RingActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 3: a fresh process (am instrument force-stops the app first) still has the morning that
 * rang and was killed, and it can be finished from the ring screen.
 */
@RunWith(AndroidJUnit4::class)
class E2eVerify {
    @Test fun morningSurvivesProcessDeathAndCanBeFinished() {
        val s = c.state.session.value
        assertNotNull("the ringing morning must survive process death", s)
        assertEquals(RingPhase.RINGING, s!!.phase)
        assertTrue("settings survive", c.settings.current.onboarded)
        // The ring screen (what the full-screen intent opens) restarts the service and the mission ends it.
        Qa.ctx.startActivity(RingActivity.intent(Qa.ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Qa.assertRinging(expectLocked = false, label = "after cold start")
        Qa.screenshot("21_cold_start_ring")
        Qa.startAndSolveMission()
        Qa.waitUntil(10_000, "mission finished after cold start") { Qa.phase() == RingPhase.WAKE_CHECK_PENDING }
        Qa.waitUntil(10_000, "service stopped") { RingController.service == null }
        Qa.reset()
    }
}
