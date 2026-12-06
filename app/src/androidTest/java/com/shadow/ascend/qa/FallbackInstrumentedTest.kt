package com.shadow.ascend.qa

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioAttributes
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shadow.ascend.alarm.Notifications
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.qa.Qa.c
import com.shadow.ascend.qa.Qa.ctx
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The backup alarm notification as the real system sees it, and the step-by-step log of a ring. */
@RunWith(AndroidJUnit4::class)
class FallbackInstrumentedTest {
    @Before fun setUp() = Qa.reset()

    @After fun tearDown() {
        ctx.getSystemService(NotificationManager::class.java).cancel(Notifications.ID_FALLBACK)
        Qa.reset()
    }

    @Test fun backupAlarmNotificationIsALoudAlarmTheSystemPlays() {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        Notifications.postRingFallback(ctx)
        Qa.waitUntil(5_000, "backup notification shown") { nm.activeNotifications.any { it.id == Notifications.ID_FALLBACK } }
        val n = nm.activeNotifications.first { it.id == Notifications.ID_FALLBACK }.notification
        assertEquals(Notification.CATEGORY_ALARM, n.category)
        assertNotNull(n.fullScreenIntent)
        val ch = nm.getNotificationChannel(Notifications.CH_BACKUP)
        assertTrue(ch.importance >= NotificationManager.IMPORTANCE_HIGH)
        assertEquals(AudioAttributes.USAGE_ALARM, ch.audioAttributes.usage)
        assertTrue(ch.shouldVibrate())
    }

    @Test fun everyStepOfARingIsInTheLastAlarmLog() {
        c.scheduler.scheduleNext("qa")
        Qa.fire(AlarmKind.MAIN)
        Qa.assertRinging(expectLocked = false, label = "log")
        val text = c.state.recentLog(80).joinToString("\n") { "${it.type}: ${it.message}" }
        listOf("Alarm received", "startForeground ok", "Ring started", "Ring screen shown").forEach {
            assertTrue("log should contain '$it' but was:\n$text", text.contains(it))
        }
    }
}
