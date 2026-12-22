package com.shadow.ascend.screenshots

import android.app.Application
import androidx.compose.runtime.Composable
import com.github.takahirom.roborazzi.captureRoboImage
import com.shadow.ascend.ui.preview.PreviewFrame
import com.shadow.ascend.ui.preview.Screens
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders every main screen on the JVM (Robolectric native graphics + Roborazzi) at 360 x 780 dp,
 * plus tall full-length frames and 1.3x font scale variants. CI commits the PNGs to screenshots/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w360dp-h780dp-xhdpi")
class ScreenshotTest {
    private val dir = File(System.getProperty("ascend.screenshots") ?: "build/screenshots").also { it.mkdirs() }

    private fun shot(name: String, fontScale: Float = 1f, content: @Composable () -> Unit) {
        val file = File(dir, "$name.png")
        captureRoboImage(file.absolutePath) { PreviewFrame(fontScale = fontScale) { content() } }
        assertTrue("$name.png was not written", file.exists())
    }

    @Test fun today() = shot("01_today") { Screens.today() }
    @Test fun todayFirstRun() = shot("01b_today_first_run") { Screens.todayFirstRun() }
    @Test fun todayPausedIssue130() = shot("01c_today_paused_issue_font130", fontScale = 1.3f) { Screens.todayPausedIssue() }
    @Test fun todayGoal() = shot("01d_today_goal_reached") { Screens.todayGoal() }

    @Test fun planSetup() = shot("02_rise_plan") { Screens.planSetup() }
    @Test fun planSetupError() = shot("02b_rise_plan_aggressive_error") { Screens.planSetupAggressiveError() }

    @Config(qualifiers = "w360dp-h1700dp-xhdpi")
    @Test fun planSetupFull() = shot("02c_rise_plan_full") { Screens.planSetup() }

    @Test fun ringing() = shot("03_ringing") { Screens.ringing() }
    @Test fun ringingEarly() = shot("03b_ringing_early_dawn") { Screens.ringing(0.05f) }
    @Test fun ringingNoSnooze() = shot("03c_ringing_full_no_snooze") { Screens.ringingNoSnooze() }

    @Test fun maths() = shot("04_mission_maths") { Screens.maths() }
    @Test fun typing() = shot("04b_mission_typing") { Screens.typing() }
    @Test fun scan() = shot("04c_mission_scan") { Screens.scan() }
    @Test fun steps() = shot("04d_mission_steps") { Screens.steps() }
    @Test fun shake() = shot("04e_mission_shake") { Screens.shake() }
    @Test fun wakeCheck() = shot("04f_wake_check") { Screens.wakeCheck() }
    @Test fun awakeProof() = shot("04g_awake_proof") { Screens.proof() }
    @Test fun taskStalled() = shot("04h_task_alarm_back_to_full") { Screens.taskStalled() }

    @Test fun morning() = shot("05_morning") { Screens.morning() }

    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    @Test fun morningFull() = shot("05b_morning_full") { Screens.morning() }

    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    @Test fun morningLightRunning() = shot("05c_morning_light_running") { Screens.morningLightRunning() }

    @Test fun stats() = shot("06_stats") { Screens.stats() }
    @Test fun statsEmpty() = shot("06b_stats_empty") { Screens.statsEmpty() }

    @Config(qualifiers = "w360dp-h2100dp-xhdpi")
    @Test fun statsFull() = shot("06c_stats_full") { Screens.stats() }

    @Test fun reliability() = shot("07_reliability") { Screens.reliability() }

    @Config(qualifiers = "w360dp-h2600dp-xhdpi")
     @Test fun reliabilityFull() = shot("07b_reliability_full") { Screens.reliability() }

    @Test fun reliabilityOnboarding() = shot("07c_reliability_onboarding") { Screens.reliabilityOnboarding() }

    @Test fun planTab() = shot("08_plan_tab") { Screens.planTab() }

    @Config(qualifiers = "w360dp-h1600dp-xhdpi")
    @Test fun planTabFull() = shot("08b_plan_tab_full") { Screens.planTab() }

    @Config(qualifiers = "w360dp-h4400dp-xhdpi")
    @Test fun alarmDetailFull() = shot("09_alarm_detail_full") { Screens.alarmDetail() }

    @Test fun missionAdd() = shot("09b_mission_add") { Screens.missionAdd() }
    @Test fun missionConfig() = shot("09c_mission_config_maths") { Screens.missionConfig() }

    @Config(qualifiers = "w360dp-h2300dp-xhdpi")
    @Test fun settingsFull() = shot("10_settings_full") { Screens.settings() }

    @Test fun onboarding1() = shot("11_onboarding_1") { Screens.onboarding(0) }
    @Test fun onboarding2() = shot("11b_onboarding_2") { Screens.onboarding(1) }
    @Test fun onboarding3() = shot("11c_onboarding_3") { Screens.onboarding(2) }

    @Test fun planSetup130() = shot("12_rise_plan_font130", fontScale = 1.3f) { Screens.planSetup() }
    @Test fun stats130() = shot("12b_stats_font130", fontScale = 1.3f) { Screens.stats() }
    @Test fun ringing130() = shot("12c_ringing_font130", fontScale = 1.3f) { Screens.ringing() }
    @Test fun morning130() = shot("12d_morning_font130", fontScale = 1.3f) { Screens.morning() }
}
