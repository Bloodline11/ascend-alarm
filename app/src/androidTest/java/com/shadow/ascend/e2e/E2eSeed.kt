package com.shadow.ascend.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.qa.Qa
import com.shadow.ascend.qa.RealAlarmDozeTest
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 1 of the out-of-process end-to-end test (qa/emulator-e2e.sh). Saves the plan with a one-off
 * alarm 3-4 minutes out (not armed) and returns. The script then locks the phone, forces deep Doze,
 * cold-starts the app with a boot-style broadcast (it must arm from device storage), kills the
 * process, and checks the alarm rings with no test code running in the app at all.
 */
@RunWith(AndroidJUnit4::class)
class E2eSeed {
    @Test fun seedRealAlarm() {
        Qa.reset()
        // Saved, not armed: the script arms it from storage via a cold start while the phone dozes.
        val at = RealAlarmDozeTest.armRealAlarm(minutesAhead = 4, arm = false)
        java.io.File(Qa.ctx.filesDir, "e2e_target_ms").writeText(at.toString())
    }
}
