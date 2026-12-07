package com.shadow.ascend.ui.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.shadow.ascend.domain.Pace
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.TimeFormat
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.ui.BottomBar
import com.shadow.ascend.ui.Tab
import com.shadow.ascend.ui.alarm.AlarmDetailActions
import com.shadow.ascend.ui.alarm.AlarmDetailScreen
import com.shadow.ascend.ui.alarm.MissionAddScreen
import com.shadow.ascend.ui.alarm.MissionConfigScreen
import com.shadow.ascend.ui.missions.FrameState
import com.shadow.ascend.ui.missions.MathLayout
import com.shadow.ascend.ui.missions.MissionFrame
import com.shadow.ascend.ui.missions.MotionLayout
import com.shadow.ascend.ui.missions.ScanView
import com.shadow.ascend.ui.missions.TypingLayout
import com.shadow.ascend.ui.onboarding.OnboardingScreen
import com.shadow.ascend.ui.plan.PlanSetupActions
import com.shadow.ascend.ui.plan.PlanSetupScreen
import com.shadow.ascend.ui.plan.PlanTabActions
import com.shadow.ascend.ui.plan.PlanTabScreen
import com.shadow.ascend.ui.reliability.ReliabilityActions
import com.shadow.ascend.ui.reliability.ReliabilityScreen
import com.shadow.ascend.ui.ring.DawnBackground
import com.shadow.ascend.ui.ring.MorningScreen
import com.shadow.ascend.ui.ring.RingingScreen
import com.shadow.ascend.ui.ring.WakeCheckScreen
import com.shadow.ascend.ui.settings.SettingsActions
import com.shadow.ascend.ui.settings.SettingsScreen
import com.shadow.ascend.ui.stats.StatsActions
import com.shadow.ascend.ui.stats.StatsScreen
import com.shadow.ascend.ui.theme.AscendTheme
import com.shadow.ascend.ui.theme.LocalReduceMotion
import com.shadow.ascend.ui.today.TodayActions
import com.shadow.ascend.ui.today.TodayScreen

/** Theme + optional font scale + reduced motion (static frames for screenshots). */
@Composable
fun PreviewFrame(fontScale: Float = 1f, staticMotion: Boolean = true, content: @Composable () -> Unit) {
    AscendTheme(timeFormat = TimeFormat.H24) {
        val d = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(d.density, fontScale),
            LocalReduceMotion provides staticMotion,
        ) { content() }
    }
}

@Composable
fun WithTabs(tab: Tab, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f)) { content() }
        BottomBar(tab) {}
    }
}

/** The shared mission frame over the dimmed dawn, as RingActivity shows it. */
@Composable
fun MissionPreviewFrame(index: Int = 0, total: Int = 2, done: Int = 1, items: Int = 3, content: @Composable () -> Unit) {
    DawnBackground(0.7f, dim = 0.55f) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp)) {
            MissionFrame(index = index, total = total, itemsDone = done, itemsTotal = items, idleFraction = 0.62f) { content() }
        }
    }
}

// ----------------------------------------------------------------- screens (shared with tests)

object Screens {
    @Composable fun today() = WithTabs(Tab.TODAY) { TodayScreen(Samples.today(), TodayActions()) }

    @Composable fun todayFirstRun() = WithTabs(Tab.TODAY) {
        TodayScreen(Samples.today(settings = Samples.settings.copy(onboarded = false), progress = ProgressState(), records = emptyList()), TodayActions())
    }

    @Composable fun todayPausedIssue() = WithTabs(Tab.TODAY) {
        TodayScreen(Samples.today(settings = Samples.settings.copy(plan = Samples.plan.copy(paused = true)), issues = 1), TodayActions())
    }

    @Composable fun todayGoal() = WithTabs(Tab.TODAY) {
        TodayScreen(Samples.today(progress = Samples.progress.copy(advancedMinutes = 150)), TodayActions())
    }

    @Composable fun planTab() = WithTabs(Tab.PLAN) { PlanTabScreen(Samples.planTab(), PlanTabActions()) }

    @Composable fun planSetup() = PlanSetupScreen(Samples.planSetup(), PlanSetupActions(back = {}))

    @Composable fun planSetupAggressiveError() = PlanSetupScreen(
        Samples.planSetup(PlanConfig(startWakeMinute = 10 * 60 + 30, goalWakeMinute = 6 * 60, pace = Pace.AGGRESSIVE), edit = false),
        PlanSetupActions(),
    )

    @Composable fun stats() = WithTabs(Tab.STATS) { StatsScreen(Samples.stats(), StatsActions()) }

    @Composable fun statsEmpty() = WithTabs(Tab.STATS) { StatsScreen(Samples.stats(records = emptyList()), StatsActions()) }

    @Composable fun ringing(t: Float = 0.7f) = RingingScreen(
        date = Samples.today.plusDays(1),
        minute = 7 * 60 + 45,
        riseLine = "Rise. Step 3 of 10.",
        chainLine = "Maths, then scan Kettle",
        dawn = t,
        snoozeLabel = "Hold to snooze 7 min",
        snoozeLeft = "1 left",
        onStart = {},
        onSnooze = {},
    )

    @Composable fun ringingNoSnooze() = RingingScreen(
        date = Samples.today.plusDays(1),
        minute = 7 * 60 + 47,
        riseLine = "You went back to sleep. One more go.",
        chainLine = "Maths",
        dawn = 1f,
        snoozeLabel = null,
        snoozeLeft = null,
        onStart = {},
        onSnooze = {},
    )

    @Composable fun maths() = MissionPreviewFrame {
        MathLayout("37 + 48", "8", errorFlash = false, shakeOffset = 0f, onDigit = {}, onClear = {}, onDone = {})
    }

    @Composable fun typing() = MissionPreviewFrame(done = 0, items = 1) {
        TypingLayout("Discipline today buys freedom tomorrow", "discipline todya", onInput = {}, autoFocus = false)
    }

    @Composable fun scan() = DawnBackground(0.7f, dim = 0.55f) {
        ScanView("Scan Kettle", "Walk to it and hold the code in the frame.", FrameState.IDLE, {}, {}, preview = false)
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp)) {
            MissionFrame(index = 1, total = 2, itemsDone = 0, itemsTotal = 1, idleFraction = 0.62f) { }
        }
    }

    @Composable fun steps() = MissionPreviewFrame(done = 0, items = 1) {
        MotionLayout(count = 23, target = 40, steps = true, idleWarning = true, magnitude = null, threshold = 2.2f)
    }

    @Composable fun shake() = MissionPreviewFrame(done = 0, items = 1) {
        MotionLayout(count = 31, target = 50, steps = false, idleWarning = false, magnitude = 2.6f, threshold = 2.2f)
    }

    @Composable fun wakeCheck() = WakeCheckScreen(secondsLeft = 54, totalSeconds = 60, onUp = { true })

    @Composable fun morning() = MorningScreen(
        m = Samples.morning,
        lightMinutesLeft = 28,
        ticked = listOf(true, false, false),
        onTick = {},
        feel = com.shadow.ascend.domain.Feel.FINE,
        onFeel = {},
        onDone = {},
    )

    @Composable fun reliability() = ReliabilityScreen(Samples.reliability(), ReliabilityActions(back = {}))

    @Composable fun reliabilityOnboarding() = ReliabilityScreen(Samples.reliability(issues = false, onboarding = true), ReliabilityActions())

    @Composable fun settings() = SettingsScreen(Samples.settings, issues = 0, version = "1.0.42", actions = SettingsActions())

    @Composable fun alarmDetail() = AlarmDetailScreen(Samples.settings, 7 * 60 + 45, "Ascend, rotating", AlarmDetailActions())

    @Composable fun missionAdd() = MissionAddScreen(onBack = {}, onPick = {})

    @Composable fun missionConfig() = MissionConfigScreen(
        spec = MissionSpec(MissionType.MATH),
        settings = Samples.settings,
        onBack = {},
        onChange = {},
        onRegister = {},
        onRename = {},
    )

    @Composable fun onboarding(page: Int) = OnboardingScreen(onFinish = {}, initialPage = page)
}

// ----------------------------------------------------------------- @Preview

private const val W = 360
private const val H = 780

@Preview(name = "Today", widthDp = W, heightDp = H) @Composable private fun PToday() = PreviewFrame { Screens.today() }
@Preview(name = "Today, first run", widthDp = W, heightDp = H) @Composable private fun PTodayFirst() = PreviewFrame { Screens.todayFirstRun() }
@Preview(name = "Today, paused + issue, 1.3x", widthDp = W, heightDp = H) @Composable private fun PTodayPaused() = PreviewFrame(fontScale = 1.3f) { Screens.todayPausedIssue() }
@Preview(name = "Plan", widthDp = W, heightDp = H) @Composable private fun PPlan() = PreviewFrame { Screens.planTab() }
@Preview(name = "Rise Plan setup", widthDp = W, heightDp = H) @Composable private fun PSetup() = PreviewFrame { Screens.planSetup() }
@Preview(name = "Stats", widthDp = W, heightDp = H) @Composable private fun PStats() = PreviewFrame { Screens.stats() }
@Preview(name = "Stats, empty", widthDp = W, heightDp = H) @Composable private fun PStatsEmpty() = PreviewFrame { Screens.statsEmpty() }
@Preview(name = "Ringing", widthDp = W, heightDp = H) @Composable private fun PRinging() = PreviewFrame { Screens.ringing() }
@Preview(name = "Maths", widthDp = W, heightDp = H) @Composable private fun PMaths() = PreviewFrame { Screens.maths() }
@Preview(name = "Typing", widthDp = W, heightDp = H) @Composable private fun PTyping() = PreviewFrame { Screens.typing() }
@Preview(name = "Scan", widthDp = W, heightDp = H) @Composable private fun PScan() = PreviewFrame { Screens.scan() }
@Preview(name = "Steps", widthDp = W, heightDp = H) @Composable private fun PSteps() = PreviewFrame { Screens.steps() }
@Preview(name = "Shake", widthDp = W, heightDp = H) @Composable private fun PShake() = PreviewFrame { Screens.shake() }
@Preview(name = "Wake-Up Check", widthDp = W, heightDp = H) @Composable private fun PCheck() = PreviewFrame { Screens.wakeCheck() }
@Preview(name = "Morning", widthDp = W, heightDp = H) @Composable private fun PMorning() = PreviewFrame { Screens.morning() }
@Preview(name = "Reliability", widthDp = W, heightDp = H) @Composable private fun PReliability() = PreviewFrame { Screens.reliability() }
@Preview(name = "Settings", widthDp = W, heightDp = H) @Composable private fun PSettings() = PreviewFrame { Screens.settings() }
@Preview(name = "Alarm detail", widthDp = W, heightDp = H) @Composable private fun PAlarm() = PreviewFrame { Screens.alarmDetail() }
@Preview(name = "Add mission", widthDp = W, heightDp = H) @Composable private fun PAdd() = PreviewFrame { Screens.missionAdd() }
@Preview(name = "Onboarding", widthDp = W, heightDp = H) @Composable private fun POnboarding() = PreviewFrame { Screens.onboarding(0) }
