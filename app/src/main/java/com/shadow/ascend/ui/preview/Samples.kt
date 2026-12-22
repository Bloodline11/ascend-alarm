package com.shadow.ascend.ui.preview

import com.shadow.ascend.data.ArmedAlarm
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.Pace
import com.shadow.ascend.domain.PacingEngine
import com.shadow.ascend.domain.PlanConfig
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.RisePlanner
import com.shadow.ascend.domain.WakeOutcome
import com.shadow.ascend.domain.WakeRecord
import com.shadow.ascend.domain.WeekendMode
import com.shadow.ascend.domain.mission.MathDifficulty
import com.shadow.ascend.domain.mission.MissionSpec
import com.shadow.ascend.domain.mission.MissionType
import com.shadow.ascend.reliability.CheckId
import com.shadow.ascend.ui.plan.PlanModel
import com.shadow.ascend.ui.plan.PlanSetupState
import com.shadow.ascend.ui.reliability.OemTip
import com.shadow.ascend.ui.reliability.RelRow
import com.shadow.ascend.ui.reliability.ReliabilityState
import com.shadow.ascend.ui.reliability.TestStatus
import com.shadow.ascend.ui.ring.MorningSnapshot
import com.shadow.ascend.ui.ring.StepChange
import com.shadow.ascend.ui.stats.StatsModel
import com.shadow.ascend.ui.stats.StatsRange
import com.shadow.ascend.ui.stats.StatsState
import com.shadow.ascend.ui.today.TodayModel
import com.shadow.ascend.ui.today.TodayState
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Deterministic sample data for @Preview functions and screenshot tests: Sunday 6 December 2026,
 * 22:33 in London, three weeks into an 08:30 to 06:00 Standard plan.
 */
object Samples {
    val zone: ZoneId = ZoneId.of("Europe/London")
    val now: ZonedDateTime = ZonedDateTime.of(LocalDateTime.of(2026, 12, 6, 22, 33), zone)
    val today: LocalDate = now.toLocalDate()
    private val start: LocalDate = LocalDate.of(2026, 11, 16)

    val plan = PlanConfig(
        startWakeMinute = 8 * 60 + 30,
        goalWakeMinute = 6 * 60,
        pace = Pace.STANDARD,
        startEpochDay = start.toEpochDay(),
        weekendMode = WeekendMode.HOLD,
        sleepNeedMinutes = 7 * 60 + 45,
    )

    val missions = listOf(
        MissionSpec(MissionType.MATH, MathDifficulty.HARD, count = 3),
        MissionSpec(MissionType.QR),
    )

    val settings = AppSettings(plan = plan, missions = missions, registeredCode = "5012345678900", registeredCodeLabel = "Kettle", onboarded = true)

    private val outcomes: Map<LocalDate, WakeOutcome> = buildMap {
        val pattern = "CCCCS.." + "CCFCC.." + "CCCSC.."
        pattern.forEachIndexed { i, c ->
            val d = start.plusDays(i.toLong())
            when (c) {
                'C' -> put(d, WakeOutcome.CLEAN)
                'S' -> put(d, WakeOutcome.SOFT_FAIL)
                'F' -> put(d, WakeOutcome.FAIL)
                else -> put(d, WakeOutcome.CLEAN) // weekend holds ring at the same time
            }
        }
    }

    /** Simulates the engine over three weeks so records and progress agree. */
    val history: Pair<List<WakeRecord>, ProgressState> by lazy {
        var p = ProgressState()
        val list = mutableListOf<WakeRecord>()
        outcomes.toSortedMap().forEach { (d, o) ->
            val kind = RisePlanner.dayKind(d, plan, emptyList())
            val at = RisePlanner.alarmDateTime(d, plan, emptyList(), p)!!.atZone(zone).toInstant().toEpochMilli()
            val took = 40_000L + (d.dayOfMonth * 7_919L % 100_000L)
            list += WakeRecord(
                epochDay = d.toEpochDay(),
                outcome = o,
                kind = kind,
                scheduledAtMs = at,
                firstRingAtMs = at,
                dismissedAtMs = if (o == WakeOutcome.FAIL) null else at + took + if (o == WakeOutcome.SOFT_FAIL) 7 * 60_000L else 0L,
                snoozes = if (o == WakeOutcome.SOFT_FAIL) 1 else 0,
                wakeChecksPassed = if (o == WakeOutcome.FAIL) 0 else 1,
                wakeCheckMissed = o == WakeOutcome.FAIL,
                checklistDone = 2,
            )
            p = PacingEngine.apply(p, plan, d, o, easy = false, kind = kind)
        }
        list to p
    }

    val records: List<WakeRecord> get() = history.first
    val progress: ProgressState get() = history.second

    val armed: ArmedAlarm
        get() {
            val t = RisePlanner.alarmDateTime(today.plusDays(1), plan, emptyList(), progress)!!.atZone(zone)
            return ArmedAlarm(today.plusDays(1).toEpochDay(), t.toInstant().toEpochMilli())
        }

    fun today(
        settings: AppSettings = this.settings,
        progress: ProgressState = this.progress,
        issues: Int = 0,
        records: List<WakeRecord> = this.records,
    ): TodayState = TodayModel.build(settings, progress, if (settings.plan.enabled) armedFor(settings, progress) else null, records, now, issues)

    private fun armedFor(s: AppSettings, p: ProgressState): ArmedAlarm? =
        RisePlanner.nextAlarm(now, s.plan, s.overrides, p, records.map { it.epochDay }.toSet())?.let {
            ArmedAlarm(it.epochDay, it.trigger.toInstant().toEpochMilli())
        }

    fun stats(range: StatsRange = StatsRange.D30, records: List<WakeRecord> = this.records): StatsState =
        StatsModel.build(
            records, plan, progress, range, today, zone,
            bedtimes = records.mapNotNull { r -> r.dismissedAtMs?.let { r.epochDay to it - (7 * 60 + 20) * 60_000L } }.toMap(),
        )

    fun planSetup(draft: PlanConfig = plan, edit: Boolean = true): PlanSetupState {
        val projection = RisePlanner.project(draft, if (edit) progress else ProgressState(), today.plusDays(1))
        return PlanSetupState(
            draft = draft,
            title = if (edit) "Rise Plan" else "Your Rise Plan",
            error = PlanModel.validate(draft),
            primaryLabel = if (edit) "Save changes" else "Start plan",
            points = PlanModel.points(projection),
            finishDate = projection.finishDate,
            startsLine = "Tomorrow, Mon 7 Dec",
        )
    }

    fun planTab() = PlanModel.tab(plan, progress, RisePlanner.project(plan, progress, today, emptyList()))

    fun reliability(issues: Boolean = true, onboarding: Boolean = false) = ReliabilityState(
        title = if (onboarding) "Make sure it rings" else "Reliability",
        rows = listOf(
            RelRow(CheckId.EXACT_ALARM, "Exact alarms", "On time, even in battery saver.", true, true, true),
            RelRow(CheckId.FULL_SCREEN, "Full-screen alerts", "Shows over the lock screen.", true, true, true),
            RelRow(CheckId.NOTIFICATIONS, "Notifications", "Needed for the Wake-Up Check.", true, true, true),
            RelRow(CheckId.BATTERY, "Battery: unrestricted", if (issues) "May stop the alarm." else "Android won't put Ascend to sleep.", !issues, true, true),
            RelRow(CheckId.BACKGROUND, "Background activity", "Allowed.", true, true, true),
            RelRow(CheckId.ALARM_AUDIBLE, "Alarm volume", "Alarm volume is above 0 and Do Not Disturb lets alarms through.", true, true, true),
            RelRow(CheckId.ALARM_ARMED, "Next alarm is set", "System shows Mon 07:45.", true, true, true),
        ),
        optional = listOf(
            RelRow(CheckId.OVERLAY, "Display over other apps", "Optional. Lets Ascend bring the alarm screen back if you leave it while unlocked.", false, false, true),
            RelRow(CheckId.DND_ACCESS, "Do Not Disturb access", "Optional. Lets the alarm channel bypass Do Not Disturb.", true, false, true),
        ),
        oemName = "SAMSUNG",
        tips = listOf(
            OemTip("SAMSUNG:0", "Never sleeping apps", "Battery > Background usage limits > Never sleeping apps: add Ascend.", false, true),
            OemTip("SAMSUNG:1", "Battery", "Apps > Ascend > Battery: Unrestricted.", true, true),
        ),
        backupOn = false,
        test = TestStatus.Idle,
        nowMs = now.toInstant().toEpochMilli(),
        onboarding = onboarding,
        log = listOf(
            "6 Dec 07:44:58  arm: Arming TEST for 07:47:00 (exact allowed=true)",
            "6 Dec 07:47:00  fire: Alarm received: TEST",
            "6 Dec 07:47:00  service: Ring service start requested (com.shadow.ascend.ring.SYNC)",
            "6 Dec 07:47:00  service: startForeground ok (type 1073741824)",
            "6 Dec 07:47:01  player: Playing tone_deep_sleeper (playing=true)",
            "6 Dec 07:47:01  screen: Ring screen shown",
        ),
    )

    val morning = MorningSnapshot(
        epochDay = today.plusDays(1).toEpochDay(),
        isTest = false,
        wokeAtMs = ZonedDateTime.of(LocalDateTime.of(2026, 12, 7, 7, 46), zone).toInstant().toEpochMilli(),
        secondsToDismiss = 72,
        outcome = WakeOutcome.CLEAN,
        snoozes = 0,
        wakeCheckMissed = false,
        change = StepChange.ADVANCE,
        tomorrowMinute = 7 * 60 + 30,
        previousMinute = 7 * 60 + 45,
        stepsDone = 4,
        totalSteps = 10,
        streak = 4,
    )
}
