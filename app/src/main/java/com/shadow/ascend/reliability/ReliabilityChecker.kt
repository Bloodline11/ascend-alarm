package com.shadow.ascend.reliability

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.shadow.ascend.alarm.AlarmScheduler
import com.shadow.ascend.alarm.Notifications
import com.shadow.ascend.data.AlarmKind
import com.shadow.ascend.data.EngineStateStore
import com.shadow.ascend.data.SettingsStore
import com.shadow.ascend.domain.mission.Capabilities
import com.shadow.ascend.domain.mission.MissionType

enum class CheckId {
    NOTIFICATIONS,
    EXACT_ALARM,
    FULL_SCREEN,
    BATTERY,
    BACKGROUND,
    ALARM_AUDIBLE,
    CAMERA,
    ACTIVITY_RECOGNITION,
    OVERLAY,
    DND_ACCESS,
    ALARM_ARMED,
}

/** How the UI fixes a row: ask for a runtime permission, open a settings screen, or re-arm. */
sealed interface Fix {
    data class Permission(val permission: String) : Fix
    data class OpenSettings(val intents: List<Intent>) : Fix
    data object Rearm : Fix
}

data class CheckRow(
    val id: CheckId,
    val title: String,
    val detail: String,
    val ok: Boolean,
    val required: Boolean,
    val fix: Fix?,
)

class ReliabilityChecker(
    private val context: Context,
    private val settings: SettingsStore,
    private val state: EngineStateStore,
    private val scheduler: AlarmScheduler,
) {
    private val pkg = context.packageName
    private val packageUri = Uri.parse("package:$pkg")
    private val nm = context.getSystemService(NotificationManager::class.java)

    private fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    private fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun capabilities(): Capabilities {
        val sm = context.getSystemService(SensorManager::class.java)
        val stepPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(Manifest.permission.ACTIVITY_RECOGNITION)
        return Capabilities(
            camera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) && granted(Manifest.permission.CAMERA),
            stepDetector = stepPermission && sm?.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null,
            accelerometer = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null,
        )
    }

    fun check(): List<CheckRow> {
        val s = settings.current
        val usesQr = s.missions.any { it.type == MissionType.QR }
        val usesSteps = s.missions.any { it.type == MissionType.STEPS }
        val rows = mutableListOf<CheckRow>()

        val notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (nm?.getNotificationChannel(Notifications.CH_RING)?.importance ?: NotificationManager.IMPORTANCE_HIGH) !=
            NotificationManager.IMPORTANCE_NONE
        rows += CheckRow(
            CheckId.NOTIFICATIONS, "Notifications",
            "Needed to show the alarm screen and Wake-Up Checks.", notificationsOn, true,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
                Fix.Permission(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                Fix.OpenSettings(listOf(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg), appDetails()))
            },
        )

        rows += CheckRow(
            CheckId.EXACT_ALARM, "Exact alarms",
            "Lets the alarm ring at the exact minute, even in Doze.", scheduler.canScheduleExact(), true,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Fix.OpenSettings(listOf(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri), appDetails()))
            } else {
                null
            },
        )

        val fsi = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || nm?.canUseFullScreenIntent() == true
        rows += CheckRow(
            CheckId.FULL_SCREEN, "Full-screen alarm",
            "Turns the screen on and shows the mission over the lock screen.", fsi, true,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                Fix.OpenSettings(listOf(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri), appDetails()))
            } else {
                null
            },
        )

        val pm = context.getSystemService(PowerManager::class.java)
        rows += CheckRow(
            CheckId.BATTERY, "Battery: unrestricted",
            "Stops the system putting Ascend to sleep overnight.", pm?.isIgnoringBatteryOptimizations(pkg) == true, true,
            Fix.OpenSettings(
                listOf(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    appDetails(),
                ),
            ),
        )

        val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
        rows += CheckRow(
            CheckId.BACKGROUND, "Background activity allowed",
            "Background restriction can stop alarms. Set battery to Unrestricted.", !restricted, true,
            Fix.OpenSettings(listOf(appDetails())),
        )

        val audio = context.getSystemService(AudioManager::class.java)
        val volume = runCatching { audio.getStreamVolume(AudioManager.STREAM_ALARM) }.getOrDefault(1)
        val dndBlocks = dndBlocksAlarms()
        val audibleDetail = when {
            dndBlocks -> "Do Not Disturb is blocking alarms. Allow alarms in its settings."
            volume == 0 && s.alarm.forceMaxAlarmVolume -> "Alarm volume is 0. Ascend raises it at ring time, but turn it up to be safe."
            volume == 0 -> "Alarm volume is 0."
            else -> "Alarm volume is above 0 and Do Not Disturb lets alarms through."
        }
        rows += CheckRow(
            CheckId.ALARM_AUDIBLE, "Alarm can be heard", audibleDetail, !dndBlocks && volume > 0, true,
            Fix.OpenSettings(listOf(Intent(Settings.ACTION_SOUND_SETTINGS), Intent(Settings.ACTION_SETTINGS))),
        )

        rows += CheckRow(
            CheckId.CAMERA, "Camera",
            if (usesQr) "Needed for your QR / barcode mission." else "Only needed for the QR / barcode mission.",
            granted(Manifest.permission.CAMERA), usesQr, Fix.Permission(Manifest.permission.CAMERA),
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            rows += CheckRow(
                CheckId.ACTIVITY_RECOGNITION, "Physical activity",
                if (usesSteps) "Lets the steps mission use the step sensor (motion fallback otherwise)." else "Only used by the steps mission.",
                granted(Manifest.permission.ACTIVITY_RECOGNITION), false, Fix.Permission(Manifest.permission.ACTIVITY_RECOGNITION),
            )
        }

        rows += CheckRow(
            CheckId.OVERLAY, "Display over other apps",
            "Optional. Lets Ascend bring the alarm screen back if you leave it while unlocked.",
            Settings.canDrawOverlays(context), false,
            Fix.OpenSettings(listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri), appDetails())),
        )

        rows += CheckRow(
            CheckId.DND_ACCESS, "Do Not Disturb access",
            "Optional. Lets the alarm channel bypass Do Not Disturb.",
            nm?.isNotificationPolicyAccessGranted == true, false,
            Fix.OpenSettings(listOf(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))),
        )

        val armedOk = !s.plan.enabled || (state.armed.value != null && scheduler.isArmed(AlarmKind.MAIN))
        rows += CheckRow(
            CheckId.ALARM_ARMED, "Next alarm armed",
            if (s.plan.enabled) "The next alarm is registered with the system." else "Alarm is switched off.",
            armedOk, true, Fix.Rearm,
        )
        return rows
    }

    private fun dndBlocksAlarms(): Boolean {
        val manager = nm ?: return false
        return when (manager.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE -> true
            NotificationManager.INTERRUPTION_FILTER_PRIORITY ->
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && runCatching {
                    (manager.notificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS) == 0
                }.getOrDefault(false)
            else -> false
        }
    }
}
