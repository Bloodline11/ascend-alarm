package com.shadow.ascend.ui.ring

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.shadow.ascend.alarm.BackupClockAlarm
import com.shadow.ascend.alarm.RingController
import com.shadow.ascend.container
import com.shadow.ascend.data.RingPhase
import com.shadow.ascend.ui.theme.AscendTheme

/**
 * The alarm screen. Shows over the lock screen and turns the screen on (attributes are also in
 * the manifest for cold starts), keeps the screen on at full brightness, and swallows Back.
 * Missions run over the lock screen; keyguard is never dismissed. If he leaves, the ringing
 * service brings this back.
 */
class RingActivity : ComponentActivity() {
    private val vm: RingViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = RingViewModel(applicationContext.container) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        applicationContext.container.state.log("screen", "Ring screen shown")
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        // Deliberately NOT immersive: hiding the system bars makes Android (seen on API 36) show its
        // one-time "Viewing full screen" education dialog on top of the ringing screen, which dims
        // Start and swallows the first taps of a half-asleep user. Edge-to-edge dark bars instead.
        setContent {
            val settings by applicationContext.container.settings.settings.collectAsStateWithLifecycle()
            AscendTheme(timeFormat = settings.timeFormat, hapticsEnabled = settings.haptics) {
                RingRoute(
                    vm = vm,
                    onClose = { finishAndRemoveTask() },
                    onMorningDone = {
                        val c = applicationContext.container
                        BackupClockAlarm.dismissUpcoming(this, c)
                        BackupClockAlarm.sync(this, c)
                        finishAndRemoveTask()
                    },
                )
            }
        }
    }

    /** Volume keys are swallowed while ringing: they never silence the alarm. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) {
            val phase = applicationContext.container.state.session.value?.phase
            if (phase == RingPhase.RINGING || phase == RingPhase.WAKE_CHECK_ACTIVE || phase == RingPhase.PRE_RINGING) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** Losing focus (shade pulled down, another window, screen off) puts the alarm back to full volume at once. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        RingController.windowFocused = hasFocus
        if (!hasFocus) RingController.taskLeave()
    }

    private fun showOverLockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (applicationContext.container.settings.current.alarm.maxBrightness) {
            window.attributes = window.attributes.also { it.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        }
    }

    override fun onResume() {
        super.onResume()
        RingController.activityVisible = true
        // If the service could not be started from the alarm, start it now that we are visible.
        val phase = applicationContext.container.state.session.value?.phase
        if (!RingController.isServiceRunning && (phase == RingPhase.RINGING || phase == RingPhase.WAKE_CHECK_ACTIVE || phase == RingPhase.PRE_RINGING)) {
            RingController.sync(this)
        }
        // A force stop would wipe Ascend's own alarms, so put a second alarm in the Clock app right now.
        BackupClockAlarm.syncForRing(this, applicationContext.container)
    }

    override fun onPause() {
        RingController.activityVisible = false
        RingController.taskLeave()
        super.onPause()
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, RingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    }
}
