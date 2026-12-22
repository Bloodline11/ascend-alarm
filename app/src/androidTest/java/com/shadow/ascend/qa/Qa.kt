package com.shadow.ascend.qa

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.shadow.ascend.AppContainer
import com.shadow.ascend.alarm.AlarmReceiver
import com.shadow.ascend.alarm.RingController
import com.shadow.ascend.alarm.RingService
import com.shadow.ascend.container
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.domain.AlarmConfig
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.WeekendMode
import com.shadow.ascend.domain.mission.MathDifficulty
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.ui.ring.RingActivity
import org.junit.Assert.assertTrue
import org.junit.Assert.fail

/** Shared helpers for the on-device QA suite. Everything runs inside the app process. */
object Qa {
    const val TAG = "AscendQA"
    val inst get() = InstrumentationRegistry.getInstrumentation()
    val ctx: Context get() = inst.targetContext
    val c: AppContainer get() = ctx.container
    val device: UiDevice by lazy {
        Configurator.getInstance().waitForIdleTimeout = 200
        Configurator.getInstance().actionAcknowledgmentTimeout = 200
        UiDevice.getInstance(inst)
    }
    val pkg: String get() = ctx.packageName
    val alarmManager: AlarmManager get() = ctx.getSystemService(AlarmManager::class.java)
    val audio: AudioManager get() = ctx.getSystemService(AudioManager::class.java)

    fun log(msg: String) = Log.i(TAG, msg)

    fun shell(cmd: String): String {
        val pfd = inst.uiAutomation.executeShellCommand(cmd)
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }.also {
            log("$ $cmd -> ${it.trim().take(300)}")
        }
    }

    fun silent(): Boolean = RingController.service?.isSounding != true

    fun waitUntil(timeoutMs: Long, what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (runCatching(condition).getOrDefault(false)) return
            Thread.sleep(250)
        }
        fail("Timed out after ${timeoutMs}ms waiting for: $what. ${diagnostics()}")
    }

    fun diagnostics(): String {
        val s = c.state.session.value
        return "session=${s?.phase} seq=${s?.ringSeq} service=${RingController.service != null} " +
            "interactive=${isInteractive()} keyguard=${isKeyguardLocked()} sdk=${Build.VERSION.SDK_INT}" +
            (s?.let { " now=${System.currentTimeMillis()} phaseStarted=${it.phaseStartedAtMs} shownAt=${it.checkShownAtMs} heartbeat=${it.heartbeatAtMs}" } ?: "") +
            "\nENGINE EVENT LOG (last 40):\n" + runCatching { c.state.recentLog(40).joinToString("\n") { e -> "  ${e.atMs} [${e.type}] ${e.message}" } }.getOrElse { "  unavailable: $it" }
    }

    val testMissions = listOf(MissionSpec(MissionType.MATH, MathDifficulty.EASY, count = 1))

    fun testSettings(plan: PlanConfig = PlanConfig(startWakeMinute = 7 * 60, goalWakeMinute = 6 * 60, weekendMode = WeekendMode.SAME_AS_WEEKDAYS)) =
        AppSettings(
            plan = plan,
            alarm = AlarmConfig(
                preAlarmEnabled = false,
                bedtimeReminder = false,
                maxSnoozes = 1,
                snoozeMinutes = 5,
                wakeChecks = 1,
                wakeCheckIntervalMinutes = 5,
                wakeCheckResponseSeconds = 30,
                forceMaxAlarmVolume = true,
                backupClockAlarm = false,
            ),
            missions = testMissions,
            onboarded = true,
            haptics = false,
        )

    /** Stops any ring, wipes engine state, cancels every alarm, and installs the test settings. */
    fun reset(settings: AppSettings = testSettings()) {
        c.state.clearAllForTest()
        inst.runOnMainSync { RingController.service?.requestRefresh() }
        waitUntil(10_000, "ring service stopped") { RingController.service == null }
        AlarmKind.entries.forEach { c.scheduler.cancel(it) }
        c.settings.update { settings }
        inst.runOnMainSync {
            val reg = ActivityLifecycleMonitorRegistry.getInstance()
            listOf(Stage.RESUMED, Stage.PAUSED, Stage.STOPPED, Stage.STARTED, Stage.CREATED)
                .flatMap { reg.getActivitiesInStage(it) }
                .filterIsInstance<RingActivity>()
                .forEach { it.finishAndRemoveTask() }
        }
        waitUntil(10_000, "ring screen closed") { !ringActivityResumed() }
    }

    /** Sends the exact PendingIntent that AlarmManager holds for [kind], as AlarmManager would. */
    fun fire(kind: AlarmKind) {
        val pi = PendingIntent.getBroadcast(
            ctx, kind.requestCode, Intent(ctx, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        assertTrue("$kind is not armed with AlarmManager", pi != null)
        pi!!.send()
    }

    fun isInteractive() = ctx.getSystemService(PowerManager::class.java).isInteractive
    fun isKeyguardLocked() = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked

    fun sleepScreen() {
        device.sleep()
        waitUntil(10_000, "screen off") { !isInteractive() }
    }

    @Suppress("DEPRECATION")
    fun ringServiceIsForeground(): Boolean =
        ctx.getSystemService(ActivityManager::class.java).getRunningServices(100)
            .any { it.service.className == RingService::class.java.name && it.foreground }

    /** An active player with USAGE_ALARM, which routes to the alarm stream. */
    fun alarmAudioActive(): Boolean = audio.activePlaybackConfigurations.any {
        it.audioAttributes.usage == AudioAttributes.USAGE_ALARM &&
            it.audioAttributes.volumeControlStream == AudioManager.STREAM_ALARM
    }

    fun ringActivityResumed(): Boolean {
        var found = false
        inst.runOnMainSync {
            found = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).any { it is RingActivity }
        }
        return found
    }

    fun phase(): RingPhase? = c.state.session.value?.phase

    /** Full ringing proof: foreground service, alarm-stream audio, ring screen on a lit, locked screen. */
    fun assertRinging(expectLocked: Boolean, label: String) {
        waitUntil(20_000, "$label: session RINGING") { phase() == RingPhase.RINGING }
        waitUntil(20_000, "$label: ring service in the foreground") { ringServiceIsForeground() }
        waitUntil(20_000, "$label: alarm audio playing") { RingController.service?.isPlayingAlarm == true && alarmAudioActive() }
        waitUntil(20_000, "$label: ring screen visible") {
            ringActivityResumed() && device.hasObject(By.pkg(pkg).text("Start"))
        }
        waitUntil(10_000, "$label: screen turned on") { isInteractive() }
        if (expectLocked) assertTrue("$label: keyguard should still be locked (shown over it)", isKeyguardLocked())
        val type = RingController.service!!.activeForegroundType
        when {
            Build.VERSION.SDK_INT >= 34 -> assertTrue("FGS type on 34+ should be systemExempted, was $type", type == android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            Build.VERSION.SDK_INT >= 29 -> assertTrue("FGS type should be mediaPlayback, was $type", type == android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }
        assertTrue(
            "alarm stream should be at max",
            audio.getStreamVolume(AudioManager.STREAM_ALARM) == audio.getStreamMaxVolume(AudioManager.STREAM_ALARM),
        )
    }

    fun screenshot(name: String) {
        shell("mkdir -p /data/local/tmp/qa")
        Thread.sleep(600)
        shell("screencap -p /data/local/tmp/qa/api${Build.VERSION.SDK_INT}_$name.png")
    }

    fun find(selector: androidx.test.uiautomator.BySelector, timeoutMs: Long = 10_000): UiObject2 =
        device.wait(Until.findObject(selector), timeoutMs) ?: run {
            fail("UI element not found: $selector. ${diagnostics()}")
            error("unreachable")
        }

    private val problemPattern = java.util.regex.Pattern.compile("^\\d+( [+×−] \\d+)+$")

    /** Reads "a + b" / "a × b + c" from the screen and answers it on the keypad. */
    fun solveOneMathProblem() {
        val end = System.currentTimeMillis() + 15_000
        var text: String? = null
        while (text == null && System.currentTimeMillis() < end) {
            text = try {
                device.findObject(By.pkg(pkg).text(problemPattern))?.text
                    ?: device.findObject(By.pkg(pkg).descStartsWith("Solve "))?.contentDescription?.removePrefix("Solve ")
            } catch (e: androidx.test.uiautomator.StaleObjectException) { null }
            if (text == null) Thread.sleep(250)
        }
        if (text == null) fail("No maths problem on screen. ${diagnostics()}")
        val answer = evaluate(text!!.trim())
        log("solving '$text' = $answer")
        for (d in answer.toString()) {
            // The typed answer also shows digits; the keypad key is the lowest match on screen.
            var clicked = false
            repeat(3) {
                if (!clicked) try {
                    val key = device.findObjects(By.pkg(pkg).text(d.toString())).maxByOrNull { it.visibleBounds.centerY() }
                        ?: run { fail("Keypad key $d not found. ${diagnostics()}"); error("unreachable") }
                    key.click()
                    clicked = true
                } catch (e: androidx.test.uiautomator.StaleObjectException) { Thread.sleep(200) }
            }
            Thread.sleep(150)
        }
        Thread.sleep(400)
    }

    fun evaluate(expr: String): Int = expr.replace("×", "*").replace("−", "-").split("+").sumOf { term ->
        term.split("*").map { it.trim().toInt() }.fold(1) { a, b -> a * b }
    }

    /**
     * The emulator cannot walk or scan, so the in-process test completes a check the way the proof screen does: after the
     * human-minimum time has passed on the check screen. A check that was not shown long enough is still refused.
     */
    fun passCheckAfterProof(type: com.shadow.ascend.domain.ProofType = com.shadow.ascend.domain.ProofType.TYPING) {
        c.state.updateSession { it.copy(checkShownAtMs = System.currentTimeMillis() - 30_000L) }
        assertTrue("check should pass", c.wakeFlow.passWakeCheck(type))
    }

    fun startAndSolveMission(problems: Int = 1) {
        find(By.pkg(pkg).text("Start")).click()
        repeat(problems) { solveOneMathProblem() }
    }
}
