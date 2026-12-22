package com.shadow.ascend.data

import android.content.Context
import com.shadow.ascend.domain.LightDay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** Everything the sleep science pack remembers. Small, device-protected, separate from the engine state. */
@Serializable
data class SleepLog(
    /** Wake epoch day to the moment he tapped Lights out. */
    val bedtimes: Map<Long, Long> = emptyMap(),
    val light: LightDay = LightDay(),
    /** Days the light step was completed. */
    val lightDoneDays: Set<Long> = emptySet(),
    /** Wake epoch day to when the morning finished (for the 20 minute nudge). */
    val finishedAt: Map<Long, Long> = emptyMap(),
)

class SleepLogStore private constructor(context: Context) {
    private val prefs = DeviceStorage.prefs(context, "ascend_sleep_log")
    private val state = MutableStateFlow(load())

    val log: StateFlow<SleepLog> = state.asStateFlow()
    val current: SleepLog get() = state.value

    @Synchronized
    fun update(transform: (SleepLog) -> SleepLog): SleepLog {
        val next = transform(state.value)
        prefs.edit().putString(KEY, AscendJson.encodeToString(SleepLog.serializer(), next)).commit()
        state.value = next
        return next
    }

    fun logLightsOut(wakeDay: Long, atMs: Long) = update { it.copy(bedtimes = (it.bedtimes + (wakeDay to atMs)).trimmed()) }

    /** The timer for [day], a fresh one if the stored timer belongs to another day. */
    fun lightFor(day: Long): LightDay = current.light.takeIf { it.epochDay == day } ?: LightDay(epochDay = day)

    fun changeLight(day: Long, now: Long, change: (LightDay) -> LightDay) = update { s ->
        val next = change(s.light.takeIf { it.epochDay == day } ?: LightDay(epochDay = day))
        val done = if (next.complete(now)) (s.lightDoneDays + day).toSortedSet().toList().takeLast(400).toSet() else s.lightDoneDays
        s.copy(light = next, lightDoneDays = done)
    }

    /** Days done including a timer that ran out while the app was closed. */
    fun doneDays(now: Long): Set<Long> {
        val s = current
        return if (s.light.epochDay != Long.MIN_VALUE && s.light.complete(now)) s.lightDoneDays + s.light.epochDay else s.lightDoneDays
    }

    fun markFinished(day: Long, atMs: Long) = update { s ->
        if (day in s.finishedAt) s else s.copy(finishedAt = (s.finishedAt + (day to atMs)).trimmedBy(14))
    }

    private fun Map<Long, Long>.trimmed(): Map<Long, Long> = trimmedBy(120)
    private fun Map<Long, Long>.trimmedBy(n: Int): Map<Long, Long> = entries.sortedBy { it.key }.takeLast(n).associate { it.key to it.value }

    private fun load(): SleepLog = prefs.getString(KEY, null)
        ?.let { runCatching { AscendJson.decodeFromString(SleepLog.serializer(), it) }.getOrNull() } ?: SleepLog()

    companion object {
        private const val KEY = "sleep_log_v1"

        @Volatile private var instance: SleepLogStore? = null

        fun get(context: Context): SleepLogStore =
            instance ?: synchronized(this) { instance ?: SleepLogStore(context.applicationContext).also { instance = it } }
    }
}
