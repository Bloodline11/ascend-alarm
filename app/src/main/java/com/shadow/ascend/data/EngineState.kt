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
}

@Serializable
enum class RingPhase {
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
)

/** What scheduleNext() last armed, used for missed-alarm detection and self-heal. */
@Serializable
data class ArmedAlarm(val epochDay: Long, val triggerAtMs: Long)

@Serializable
data class LogEvent(val atMs: Long, val type: String, val message: String)
