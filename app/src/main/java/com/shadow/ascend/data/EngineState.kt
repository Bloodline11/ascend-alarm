package com.shadow.ascend.data

import kotlinx.serialization.Serializable

@Serializable
enum class AlarmKind(val requestCode: Int) {
    MAIN(100),
    PRE(101),
    SNOOZE(102),
    WAKE_CHECK(103),
    TEST(104),
    BEDTIME_1(105),
    BEDTIME_2(106),

    /** Armed ~2 min ahead and pushed back by every ringing heartbeat: fires only if the ring was killed. */
    RESCUE(107),

    /** Second, independent alarm 5 s after a test, in case the first was swallowed. Does nothing if the test already rang. */
    TEST_BACKUP(108),

    /** Second, independent alarm 45 s after the main alarm. Does nothing if the main alarm already rang. */
    MAIN_BACKUP(109),

    /** Sleep science: caffeine cut-off reminder (bedtime minus a few hours). Notification only. */
    CAFFEINE(110),

    /** Sleep science: morning light nudge 20 min after the morning finished. Notification only. */
    LIGHT_NUDGE(111),

    /** Exact alarm at the end of a Wake-Up Check response window: brings the full alarm back even if the ring service or screen is stuck. */
    CHECK_EXPIRY(112),
}

@Serializable
enum class RingPhase {
    /** Soft wake: the gentle pre-alarm is playing and "I'm up" (needs awake proof) is on screen. The main alarm stays armed. */
    PRE_RINGING,

    /** Full alarm with mission on screen. */
    RINGING,

    /** Snoozed; a SNOOZE alarm is armed for [RingSession.nextAtMs]. */
    SNOOZED,

    /** Dismissed; a WAKE_CHECK alarm is armed for [RingSession.nextAtMs]. */
    WAKE_CHECK_PENDING,

    /** Wake-Up Check notification is up; he has a short window to tap it. */
    WAKE_CHECK_ACTIVE,
}

/** The morning in progress. Persisted so it survives process death and reboots. */
@Serializable
data class RingSession(
    val id: Long,
    val epochDay: Long,
    val isTest: Boolean,
    val kind: com.shadow.ascend.domain.DayKind,
    val scheduledAtMs: Long,
    val phase: RingPhase,
    val firstRingAtMs: Long,
    val phaseStartedAtMs: Long,
    val ringSeq: Int = 1,
    val snoozesUsed: Int = 0,
    val wakeChecksPassed: Int = 0,
    val wakeCheckMissed: Boolean = false,
    val dismissedAtMs: Long? = null,
    val nextAtMs: Long? = null,
    val missionIndex: Int = 0,
    val heartbeatAtMs: Long = 0,
    val checklistDone: Int = 0,
    /** The ring was killed at some point this morning (resumed afterwards). Makes it a fail. */
    val killed: Boolean = false,
    /** When this Wake-Up Check's screen first showed. The response window and the 5 s minimum count from here. */
    val checkShownAtMs: Long? = null,
    /** False until the MAIN alarm time has fired for this morning. While false, the MAIN alarm stays armed and the day is not "handled". */
    val mainFired: Boolean = true,
    /** Planned times (epoch ms) of this morning's checks. The last one is the final check. Empty means the old quiz-then-checks flow is not planned yet. */
    val checkTimes: List<Long> = emptyList(),
    /** First time he proved he was awake this morning (pre-alarm proof or the quiz). This is the recorded wake time. */
    val awakeProvedAtMs: Long? = null,
    /** He proved he was up on the pre-alarm and skipped the quiz. */
    val softWake: Boolean = false,
) {
    /** The check he is on is the last one: passing it ends the morning. */
    val isFinalCheck: Boolean get() = checkTimes.isNotEmpty() && wakeChecksPassed >= checkTimes.size - 1
    /** The morning is not over: the service must keep watching (and a shutdown must be noted). */
    val isActiveMorning: Boolean get() = !isTest
}

/** What scheduleNext() last armed, used for missed-alarm detection and self-heal. */
@Serializable
data class ArmedAlarm(val epochDay: Long, val triggerAtMs: Long)

@Serializable
data class LogEvent(val atMs: Long, val type: String, val message: String)
