package com.shadow.ascend.reliability

import android.Manifest
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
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
import com.shadow.ascend.domain.ProofCaps
import com.shadow.ascend.domain.ProofMode
import com.shadow.ascend.domain.ProofPolicy
import com.shadow.ascend.domain.mission.Capabilities
import com.shadow.ascend.domain.mission.MissionType

enum class CheckId {
    NOTIFICATIONS,
    EXACT_ALARM,
    FULL_SCREEN,
    BATTERY,
    BACKGROUND,
    ALARM_AUDIBLE,
    EARPHONES,
    CAMERA,
    ACTIVITY_RECOGNITION,
    OVERLAY,
    DND_ACCESS,
    ALARM_ARMED,
    AWAKE_PROOF,
}

/** How the UI fixes a row: ask for a runtime permission, open a settings screen, or re-arm. */
sealed interface Fix {
    data class Permission(val permission: String) : Fix
    data class OpenSettings(val intents: List<Intent>) : Fix
    data object Rearm : Fix

    /** Opens the code registration screen directly. */
    data object RegisterCode : Fix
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

    /** What awake proof this phone can do right now. Missing camera or activity-recognition permission shows up here. */
    fun proofCaps(): ProofCaps {
        val cap = capabilities()
        return ProofCaps(
            camera = cap.camera,
            codeRegistered = !settings.current.registeredCode.isNullOrBlank(),
            steps = cap.stepDetector || cap.accelerometer,
        )
    }

    fun check(): List<CheckRow> {
        val s = settings.current
        val proofMode = s.alarm.proofMode
        val usesQr = s.missions.any { it.type == MissionType.QR } || (s.alarm.safeWakeChecks > 0 || s.alarm.preAlarmEnabled) && proofMode != ProofMode.STEPS
        val usesSteps = s.missions.any { it.type == MissionType.STEPS } || (s.alarm.safeWakeChecks > 0 || s.alarm.preAlarmEnabled) && proofMode != ProofMode.SCAN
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
            volume == 0 -> "Alarm volume is 0. Ascend raises it while ringing, but turn it up so a failure is never silent."
            else -> "Alarm volume is above 0 and Do Not Disturb lets alarms through."
        }
        rows += CheckRow(
            CheckId.ALARM_AUDIBLE, "Alarm can be heard", audibleDetail, !dndBlocks && volume > 0, true,
            Fix.OpenSettings(listOf(Intent(Settings.ACTION_SOUND_SETTINGS), Intent(Settings.ACTION_SETTINGS))),
        )

        val outputs = externalOutputs()
        rows += CheckRow(
            CheckId.EARPHONES, "Headphones and Bluetooth",
            if (outputs.isEmpty()) "Nothing connected. The alarm will play from the phone speaker." else "${outputs.joinToString()} connected. Disconnect it before sleeping so the alarm uses the speaker.",
            outputs.isEmpty(), true,
            Fix.OpenSettings(listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS))),
        )

        rows += CheckRow(
            CheckId.CAMERA, "Camera",
            if (usesQr) "Needed to scan your code for the awake proof and missions." else "Only needed for the code scan.",
            granted(Manifest.permission.CAMERA), usesQr, Fix.Permission(Manifest.permission.CAMERA),
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            rows += CheckRow(
                CheckId.ACTIVITY_RECOGNITION, "Physical activity",
                if (usesSteps) "Lets the step proof use the step sensor. Without it a weaker motion sensor is used." else "Only used by the steps proof.",
                granted(Manifest.permission.ACTIVITY_RECOGNITION), usesSteps, Fix.Permission(Manifest.permission.ACTIVITY_RECOGNITION),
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

        val caps = proofCaps()
        rows += CheckRow(
            CheckId.AWAKE_PROOF, "Awake proof",
            ProofPolicy.describe(proofMode, caps) +
                if (!caps.codeRegistered && proofMode != ProofMode.STEPS) " Use any barcode or QR you can scan reliably in the kitchen or bathroom (the kettle, a tin), away from the bed." else "",
            !ProofPolicy.degraded(proofMode, caps) && (caps.scan || caps.steps), true,
            when {
                !caps.codeRegistered && proofMode != ProofMode.STEPS -> Fix.RegisterCode
                !caps.camera -> Fix.Permission(Manifest.permission.CAMERA)
                else -> Fix.OpenSettings(listOf(appDetails()))
            },
        )

        val armedOk = !s.plan.enabled || (state.armed.value != null && scheduler.isArmed(AlarmKind.MAIN))
        rows += CheckRow(
            CheckId.ALARM_ARMED, "Next alarm armed",
            if (s.plan.enabled) "The next alarm is registered with the system." else "Alarm is switched off.",
            armedOk, true, Fix.Rearm,
        )
        return rows
    }

    /** Names of earphone, headset or Bluetooth outputs currently connected (empty when only the speaker is). */
    fun externalOutputs(): List<String> {
        val audio = context.getSystemService(AudioManager::class.java) ?: return emptyList()
        return runCatching {
            audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { d ->
                when (d.type) {
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headphones"
                    AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth"
                    AudioDeviceInfo.TYPE_HEARING_AID -> "Hearing aid"
                    else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        (d.type == AudioDeviceInfo.TYPE_BLE_HEADSET || d.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
                    ) "Bluetooth LE" else null
                }
            }.distinct()
        }.getOrDefault(emptyList())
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
