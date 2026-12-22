package com.shadow.ascend.data

import android.content.Context
import com.shadow.ascend.domain.ProgressState
import com.shadow.ascend.domain.WakeRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/**
 * Engine state in device-protected storage: pacing progress, the morning in progress, a short
 * ledger of recent mornings (for handled-day checks and locked-boot use), and queues that are
 * flushed into Room once the user has unlocked.
 */
class EngineStateStore(context: Context) {
    private val prefs = DeviceStorage.prefs(context, "ascend_engine")

    private val progressState = MutableStateFlow(read(K_PROGRESS, ProgressState.serializer()) ?: ProgressState())
    private val sessionState = MutableStateFlow(read(K_SESSION, RingSession.serializer()))
    private val armedState = MutableStateFlow(read(K_ARMED, ArmedAlarm.serializer()))
    private val ledgerState = MutableStateFlow(read(K_LEDGER, RECORDS) ?: emptyList())

    val progress: StateFlow<ProgressState> = progressState.asStateFlow()
    val session: StateFlow<RingSession?> = sessionState.asStateFlow()
    val armed: StateFlow<ArmedAlarm?> = armedState.asStateFlow()
    val ledger: StateFlow<List<WakeRecord>> = ledgerState.asStateFlow()

    @Synchronized
    fun setProgress(value: ProgressState) {
        write(K_PROGRESS, ProgressState.serializer(), value)
        progressState.value = value
    }

    @Synchronized
    fun setSession(value: RingSession?) {
        write(K_SESSION, RingSession.serializer(), value)
        sessionState.value = value
    }

    @Synchronized
    fun updateSession(transform: (RingSession) -> RingSession): RingSession? {
        val s = sessionState.value ?: return null
        val next = transform(s)
        setSession(next)
        return next
    }

    @Synchronized
    fun setArmed(value: ArmedAlarm?) {
        write(K_ARMED, ArmedAlarm.serializer(), value)
        armedState.value = value
    }

    /** Adds or replaces the record for its day, keeping the newest [LEDGER_SIZE]. Also queues it for Room. */
    @Synchronized
    fun putRecord(record: WakeRecord) {
        val next = (ledgerState.value.filter { it.epochDay != record.epochDay } + record)
            .sortedBy { it.epochDay }
            .takeLast(LEDGER_SIZE)
        write(K_LEDGER, RECORDS, next)
        ledgerState.value = next
        val pending = (read(K_PENDING_RECORDS, RECORDS) ?: emptyList()).filter { it.epochDay != record.epochDay } + record
        write(K_PENDING_RECORDS, RECORDS, pending)
    }

    fun handledDays(): Set<Long> {
        val days = ledgerState.value.map { it.epochDay }.toMutableSet()
        // A morning whose MAIN alarm has not fired yet (soft wake in progress) is NOT handled: the MAIN alarm must stay armed.
        sessionState.value?.takeIf { !it.isTest && it.mainFired }?.let { days += it.epochDay }
        return days
    }

    @Synchronized
    fun takePendingRecords(): List<WakeRecord> {
        val pending = read(K_PENDING_RECORDS, RECORDS) ?: emptyList()
        prefs.edit().remove(K_PENDING_RECORDS).commit()
        return pending
    }

    @Synchronized
    fun requeueRecords(records: List<WakeRecord>) {
        val pending = (read(K_PENDING_RECORDS, RECORDS) ?: emptyList()) + records
        write(K_PENDING_RECORDS, RECORDS, pending.distinctBy { it.epochDay })
    }

    @Synchronized
    fun log(type: String, message: String, atMs: Long = System.currentTimeMillis()) {
        val event = LogEvent(atMs, type, message)
        runCatching {
            write(K_PENDING_EVENTS, EVENTS, ((read(K_PENDING_EVENTS, EVENTS) ?: emptyList()) + event).takeLast(200))
        }
        // A separate rolling copy that is never flushed: the Reliability screen's "Last alarm" card reads it.
        runCatching {
            write(K_DIAG, EVENTS, ((read(K_DIAG, EVENTS) ?: emptyList()) + event).takeLast(DIAG_SIZE))
        }
    }

    /** The newest [count] engine log lines, oldest first. Survives restarts; not cleared by the Room flush. */
    @Synchronized
    fun recentLog(count: Int = 20): List<LogEvent> = (read(K_DIAG, EVENTS) ?: emptyList()).takeLast(count)

    @Synchronized
    fun takePendingEvents(): List<LogEvent> {
        val events = read(K_PENDING_EVENTS, EVENTS) ?: emptyList()
        prefs.edit().remove(K_PENDING_EVENTS).commit()
        return events
    }

    /** When the last "Test alarm in 2 min" was armed for, and when a test last rang through to the end. */
    var testScheduledAtMs: Long
        get() = prefs.getLong(K_TEST_AT, 0L)
        set(value) {
            prefs.edit().putLong(K_TEST_AT, value).commit()
        }

    var testFinishedAtMs: Long
        get() = prefs.getLong(K_TEST_DONE, 0L)
        set(value) {
            prefs.edit().putLong(K_TEST_DONE, value).commit()
        }

    /**
     * Set synchronously (commit) by the ring service's SHUTDOWN receiver while a morning is active: the phone was switched off
     * or restarted mid-morning at this time. Read at boot to ring immediately.
     */
    var shutdownMidMorningAtMs: Long
        get() = prefs.getLong(K_SHUTDOWN, 0L)
        set(value) {
            prefs.edit().putLong(K_SHUTDOWN, value).commit()
        }

    /** A MAIN alarm that passed unhandled while nothing rang (phone off, app stopped). reconcile() rings for it within 4 hours. */
    var pendingMissed: ArmedAlarm?
        get() = read(K_MISSED, ArmedAlarm.serializer())
        @Synchronized set(value) = write(K_MISSED, ArmedAlarm.serializer(), value)

    var backupAlarmKey: String?
        get() = prefs.getString(K_BACKUP, null)
        set(value) {
            prefs.edit().putString(K_BACKUP, value).commit()
        }

    /** Wipes all engine state. Used by tests only; the app never calls it. */
    @androidx.annotation.VisibleForTesting
    @Synchronized
    fun clearAllForTest() {
        prefs.edit().clear().commit()
        progressState.value = ProgressState()
        sessionState.value = null
        armedState.value = null
        ledgerState.value = emptyList()
    }

    private fun <T> read(key: String, serializer: KSerializer<T>): T? =
        prefs.getString(key, null)?.let { runCatching { AscendJson.decodeFromString(serializer, it) }.getOrNull() }

    private fun <T> write(key: String, serializer: KSerializer<T>, value: T?) {
        val editor = prefs.edit()
        if (value == null) editor.remove(key) else editor.putString(key, AscendJson.encodeToString(serializer, value))
        editor.commit()
    }

    private companion object {
        const val LEDGER_SIZE = 60
        const val DIAG_SIZE = 80
        const val K_DIAG = "diag_log"
        const val K_PROGRESS = "progress"
        const val K_SESSION = "session"
        const val K_ARMED = "armed"
        const val K_LEDGER = "ledger"
        const val K_PENDING_RECORDS = "pending_records"
        const val K_PENDING_EVENTS = "pending_events"
        const val K_BACKUP = "backup_key"
        const val K_SHUTDOWN = "shutdown_mid_morning"
        const val K_MISSED = "pending_missed"
        const val K_TEST_AT = "test_at"
        const val K_TEST_DONE = "test_done"
        val RECORDS = ListSerializer(WakeRecord.serializer())
        val EVENTS = ListSerializer(LogEvent.serializer())
    }
}
