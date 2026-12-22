package com.shadow.ascend.domain

import com.shadow.ascend.domain.mission.MissionSpec
import kotlinx.serialization.Serializable

/** Pace presets from the brief: minutes moved per step and clean days needed to hold each step. */
@Serializable
enum class Pace(val stepMinutes: Int, val holdDays: Int, val label: String) {
    GENTLE(10, 3, "Gentle"),
    STANDARD(15, 2, "Standard"),
    FAST(15, 1, "Fast"),
    AGGRESSIVE(30, 1, "Aggressive"),
    CUSTOM(15, 2, "Custom");

    /** Aggressive shifts faster than the evidence supports without light therapy. */
    val needsWarning: Boolean get() = this == AGGRESSIVE

    fun faster(): Pace? = when (this) {
        GENTLE -> STANDARD
        STANDARD -> FAST
        FAST -> AGGRESSIVE
        AGGRESSIVE, CUSTOM -> null
    }

    /** One notch gentler, for the "two rough mornings" suggestion. */
    fun slower(): Pace? = when (this) {
        AGGRESSIVE -> FAST
        FAST -> STANDARD
        STANDARD -> GENTLE
        GENTLE -> null
        CUSTOM -> GENTLE
    }
}

/** How the morning felt, picked on the Morning screen. Feeds the pace suggestions. */
@Serializable
enum class Feel(val label: String) {
    ROUGH("Rough"),
    FINE("Fine"),
    EASY("Easy"),
}

/** Display preference for times. SYSTEM follows the phone's 12/24-hour setting. */
@Serializable
enum class TimeFormat(val label: String) {
    SYSTEM("System"),
    H24("24-hour"),
    H12("12-hour"),
}

@Serializable
enum class WeekendMode(val label: String) {
    /** Same time as weekdays, the plan does not advance. */
    HOLD("Hold the step"),

    /** Later by [PlanConfig.sleepInMinutes] (capped at 60), the plan does not advance. */
    SLEEP_IN("Sleep in (capped)"),

    /** Weekends are ordinary plan days. */
    SAME_AS_WEEKDAYS("Same as weekdays"),
}

/**
 * The Rise Plan. Times are minutes after midnight (local wall clock); dates are epoch days.
 * Everything is stored as wall-clock time and turned into an instant only when scheduling,
 * so GMT/BST changes are handled by java.time.
 */
@Serializable
data class PlanConfig(
    val startWakeMinute: Int = 8 * 60,
    val goalWakeMinute: Int = 6 * 60,
    val pace: Pace = Pace.STANDARD,
    val customStepMinutes: Int = 15,
    val customHoldDays: Int = 2,
    val startEpochDay: Long = 0,
    val weekendMode: WeekendMode = WeekendMode.SLEEP_IN,
    val sleepInMinutes: Int = 30,
    val sleepNeedMinutes: Int = 7 * 60 + 45,
    val enabled: Boolean = true,
    val paused: Boolean = false,
) {
    val stepMinutes: Int get() = if (pace == Pace.CUSTOM) customStepMinutes.coerceIn(1, 120) else pace.stepMinutes
    val holdDays: Int get() = if (pace == Pace.CUSTOM) customHoldDays.coerceIn(1, 14) else pace.holdDays
    val cappedSleepInMinutes: Int get() = sleepInMinutes.coerceIn(0, MAX_SLEEP_IN_MINUTES)

    companion object {
        const val MAX_SLEEP_IN_MINUTES = 60
        /** A plan may move the wake time at most this far earlier. */
        const val MAX_SHIFT_MINUTES = 12 * 60
    }
}

@Serializable
enum class VibrationPattern(val label: String) {
    OFF("Off"),
    PULSE("Pulse"),
    HEARTBEAT("Heartbeat"),
    ESCALATING("Escalating"),
    CONTINUOUS("Continuous"),
}

/**
 * How loud the alarm is while you work on the task after pressing Start. It goes back to full when you stall, run out of
 * time, leave the screen or keep getting answers wrong (see [TaskVolumeGovernor]); touching the screen never keeps it quiet.
 * [factor] multiplies the playing volume (the phone's own alarm volume is left alone).
 */
@Serializable
enum class SolveVolume(val label: String, val factor: Float) {
    FULL("Full", 1f),
    LOWER("Lower", 0.35f),
    QUIET("Quiet", 0.15f),
    SILENT("Silent", 0f),
}

@Serializable
data class AlarmConfig(
    val preAlarmEnabled: Boolean = true,
    val preAlarmMinutes: Int = 15,
    val rampSeconds: Int = 20,
    val forceMaxAlarmVolume: Boolean = true,
    val vibration: VibrationPattern = VibrationPattern.ESCALATING,
    val maxSnoozes: Int = 1,
    val snoozeMinutes: Int = 7,
    val wakeChecks: Int = 3,
    /** True once the user changed the number of checks themselves. Lets the old default of 1 move to 2. */
    val wakeChecksUserSet: Boolean = false,
    val wakeCheckIntervalMinutes: Int = 5,
    val wakeCheckResponseSeconds: Int = 180,
    val soundUri: String? = null,
    val rotateSounds: Boolean = true,
    val backupClockAlarm: Boolean = false,
    val bedtimeReminder: Boolean = true,
    val bedtimeLeadMinutes: List<Int> = listOf(60, 15),
    val maxBrightness: Boolean = true,
    val autoStopMinutes: Int = 30,
    /** Id of a built-in tone (see Tones). Null means the default, Deep Sleeper, unless a custom sound is saved. */
    val toneId: String? = null,
    /** Loudness boost (+6 dB). Null means the default, which is on. */
    val loudnessBoost: Boolean? = null,
    /** Alarm volume while you are solving the mission. Lower is the old fixed behaviour (35 %). */
    val solveVolume: SolveVolume = SolveVolume.QUIET,
    /** Off by default: a check starts loud and ramps to full over about 15 s. */
    val quietWakeCheck: Boolean = false,
    /** What counts as proof he is awake for the pre-alarm and every Wake-Up Check. */
    val proofMode: ProofMode = ProofMode.AUTO,
    /** Minutes between checks after the first (5 to 10). */
    val checkSpacingMinutes: Int = 7,
    /** Total time for a task before the alarm goes back to full. 0 means the default for each task type (90 s or 3 min). */
    val taskLimitSeconds: Int = 0,
    /** Settings schema version, see [migrated]. */
    val configVersion: Int = 0,
) {
    /**
     * v1 (this release): the quiet-while-solving level is Quiet, the quiet Wake-Up Check is off, 3 checks (unless he chose
     * a number himself) and the check response window is at least 150 s, because a check now needs him out of bed.
     */
    fun migrated(): AlarmConfig {
        if (configVersion >= CONFIG_VERSION) return if (wakeChecks == 1 && !wakeChecksUserSet) copy(wakeChecks = 3) else this
        return copy(
            solveVolume = SolveVolume.QUIET,
            quietWakeCheck = false,
            wakeChecks = if (wakeChecksUserSet || wakeChecks == 0) wakeChecks else 3,
            wakeCheckResponseSeconds = wakeCheckResponseSeconds.coerceAtLeast(150),
            configVersion = CONFIG_VERSION,
        )
    }

    val safeMaxSnoozes: Int get() = maxSnoozes.coerceIn(0, 2)
    val safeSnoozeMinutes: Int get() = snoozeMinutes.coerceIn(5, 9)
    val safeWakeChecks: Int get() = wakeChecks.coerceIn(0, 4)
    val safeCheckSpacing: Int get() = checkSpacingMinutes.coerceIn(5, 10)
    /** Checks that run in a soft-wake morning: the final one at main time always exists. */
    val softWakeChecks: Int get() = safeWakeChecks.coerceAtLeast(1)
    val checkWindowSeconds: Int get() = wakeCheckResponseSeconds.coerceIn(30, 300)
    fun taskLimitMs(heavy: Boolean): Long = if (taskLimitSeconds <= 0) ProofRules.defaultTaskLimitMs(heavy) else taskLimitSeconds.coerceIn(30, 600) * 1000L
    val safeWakeCheckInterval: Int get() = wakeCheckIntervalMinutes.coerceIn(5, 15)
    val safePreAlarmMinutes: Int get() = preAlarmMinutes.coerceIn(10, 20)
    val safeRampSeconds: Int get() = rampSeconds.coerceIn(10, 30)

    companion object {
        const val CONFIG_VERSION = 1
    }
}

/** A one-off change for a single date. [minuteOfDay] null means no alarm that day. */
@Serializable
data class DayOverride(val epochDay: Long, val minuteOfDay: Int? = null)

@Serializable
data class AppSettings(
    val plan: PlanConfig = PlanConfig(),
    val alarm: AlarmConfig = AlarmConfig(),
    val missions: List<MissionSpec> = listOf(MissionSpec()),
    val registeredCode: String? = null,
    val registeredCodeLabel: String? = null,
    val overrides: List<DayOverride> = emptyList(),
    val onboarded: Boolean = false,
    val haptics: Boolean = true,
    val timeFormat: TimeFormat = TimeFormat.SYSTEM,
    /** OEM battery tips he has ticked as done (they cannot be verified automatically). */
    val oemTipsDone: List<String> = emptyList(),
    val sleep: SleepScienceConfig = SleepScienceConfig(),
)

/** Adaptive pacing state, updated once per day by [PacingEngine]. */
@Serializable
data class ProgressState(
    val advancedMinutes: Int = 0,
    val cleanStreak: Int = 0,
    val failDays: List<Long> = emptyList(),
    val easyStreak: Int = 0,
    val speedUpSuggested: Boolean = false,
    val lastAppliedDay: Long = Long.MIN_VALUE,
    /** Days rated Rough on the Morning screen, within the last [PacingEngine.ROUGH_WINDOW_DAYS]. */
    val roughDays: List<Long> = emptyList(),
    val slowDownSuggested: Boolean = false,
    val lastFeelDay: Long = Long.MIN_VALUE,
)

@Serializable
enum class WakeOutcome(val label: String) {
    /** Dismissed by mission, passed every Wake-Up Check, no snoozes. */
    CLEAN("Clean wake"),

    /** Snoozed at least once. Holds the step. */
    SOFT_FAIL("Snoozed"),

    /** Missed a Wake-Up Check, auto-stopped, killed or missed. Holds; two in three days roll back. */
    FAIL("Failed"),
}

/** How a date counts for pacing. */
@Serializable
enum class DayKind {
    /** Clean wakes advance the plan. */
    NORMAL,

    /** Weekend hold: clean wakes do not advance, fails still count. */
    HOLD,

    /** One-off override or paused plan: nothing changes. */
    NEUTRAL,
}

/** One finished morning, stored in the device-protected ledger and in Room. */
@Serializable
data class WakeRecord(
    val epochDay: Long,
    val outcome: WakeOutcome,
    val kind: DayKind,
    val scheduledAtMs: Long,
    val firstRingAtMs: Long? = null,
    val dismissedAtMs: Long? = null,
    val snoozes: Int = 0,
    val wakeChecksPassed: Int = 0,
    val wakeCheckMissed: Boolean = false,
    val reason: String = "",
    val checklistDone: Int = 0,
) {
    val secondsToDismiss: Long?
        get() = if (firstRingAtMs != null && dismissedAtMs != null) (dismissedAtMs - firstRingAtMs) / 1000 else null
}
