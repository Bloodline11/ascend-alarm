package com.shadow.ascend.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.qa.Qa
import com.shadow.ascend.qa.RealAlarmDozeTest
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 1 of the out-of-process end-to-end test (qa/emulator-e2e.sh). Saves the plan with a one-off
 * alarm 3-4 minutes out and returns. The instrumentation then ends, which force-stops the app and
 * drops its alarms; the script cold-starts the app (which must re-arm from storage), sends the phone
 * to the lock screen and deep Doze, kills the process, and checks the alarm rings with no test code
 * running in the app at all.
 */
@RunWith(AndroidJUnit4::class)
class E2eSeed {
    @Test fun seedRealAlarm() {
        Qa.reset()
        val at = RealAlarmDozeTest.armRealAlarm(minutesAhead = 4)
        Qa.shell("mkdir -p /data/local/tmp/qa")
        Qa.shell("sh -c 'echo $at > /data/local/tmp/qa/e2e_target_ms'")
    }
}
