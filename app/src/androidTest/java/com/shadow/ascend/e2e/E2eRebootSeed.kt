package com.shadow.ascend.e2e

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.qa.Qa
import com.shadow.ascend.qa.Qa.c
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 1 of the reboot end-to-end test: a real ringing morning (persisted in device-protected storage).
 * The script then runs `adb reboot` and asserts the ring service comes back before the first unlock.
 */
@RunWith(AndroidJUnit4::class)
class E2eRebootSeed {
    @Test fun ringingMorningBeforeReboot() {
        Qa.reset()
        c.scheduler.scheduleNext("qa")
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = false, label = "before reboot")
    }
}
