package com.shadow.ascend.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.json.Json

/**
 * Everything the alarm engine needs lives in device-protected storage, so an alarm can be
 * scheduled after LOCKED_BOOT_COMPLETED and can ring before the first unlock.
 */
object DeviceStorage {
    fun prefs(context: Context, name: String): SharedPreferences =
        context.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE)
}

val AscendJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}
