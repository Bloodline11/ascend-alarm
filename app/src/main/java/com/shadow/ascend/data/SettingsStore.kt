package com.shadow.ascend.data

import android.content.Context
import com.shadow.ascend.domain.AppSettings
import com.shadow.ascend.domain.PlanConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Single source of truth for the plan and alarm settings (device-protected, JSON). */
class SettingsStore(context: Context) {
    private val prefs = DeviceStorage.prefs(context, "ascend_settings")
    private val state = MutableStateFlow(load())

    val settings: StateFlow<AppSettings> = state.asStateFlow()
    val current: AppSettings get() = state.value

    @Synchronized
    fun update(transform: (AppSettings) -> AppSettings): AppSettings {
        val next = transform(state.value)
        prefs.edit().putString(KEY, AscendJson.encodeToString(AppSettings.serializer(), next)).commit()
        state.value = next
        return next
    }

    private fun load(): AppSettings {
        val raw = prefs.getString(KEY, null)
        val parsed = raw?.let { runCatching { AscendJson.decodeFromString(AppSettings.serializer(), it) }.getOrNull() }
        return parsed?.let { it.copy(alarm = it.alarm.migrated()) } ?: AppSettings(plan = PlanConfig(startEpochDay = LocalDate.now().toEpochDay()))
    }

    private companion object {
        const val KEY = "settings_v1"
    }
}
