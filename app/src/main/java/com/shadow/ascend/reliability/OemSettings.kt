package com.shadow.ascend.reliability

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.shadow.ascend.domain.Oem
import com.shadow.ascend.domain.OemDetector

data class OemShortcut(val label: String, val intents: List<Intent>)

data class OemGuide(val oem: Oem, val steps: List<String>, val shortcuts: List<OemShortcut>)

/**
 * Manufacturer battery-killer guidance (dontkillmyapp.com) with deep links. Every shortcut falls
 * back to the app's settings page, then to Settings, so a missing OEM screen never dead-ends.
 */
object OemSettings {
    fun detect(): Oem = OemDetector.detect(Build.MANUFACTURER, Build.BRAND)

    private fun component(pkg: String, cls: String) = Intent().setComponent(ComponentName(pkg, cls))

    fun guide(context: Context, oem: Oem = detect()): OemGuide {
        val pkg = context.packageName
        val batteryUsage = Intent("android.settings.APP_BATTERY_SETTINGS").setData(Uri.parse("package:$pkg"))
        return when (oem) {
            Oem.SAMSUNG -> OemGuide(
                oem,
                listOf(
                    "Battery > Background usage limits > Never sleeping apps: add Ascend.",
                    "Apps > Ascend > Battery: Unrestricted.",
                    "Make sure Ascend is not in Sleeping or Deep sleeping apps.",
                ),
                listOf(
                    OemShortcut(
                        "Open background usage limits",
                        listOf(
                            component("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                            component("com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                            component("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
                        ),
                    ),
                    OemShortcut("Open Ascend battery setting", listOf(batteryUsage)),
                ),
            )
            Oem.XIAOMI -> OemGuide(
                oem,
                listOf(
                    "Security > Permissions > Autostart: turn on for Ascend.",
                    "App info > Battery saver: No restrictions.",
                    "Open Recents, long-press Ascend and lock it.",
                ),
                listOf(
                    OemShortcut(
                        "Open Autostart",
                        listOf(component("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                    ),
                    OemShortcut(
                        "Open battery saver for Ascend",
                        listOf(
                            component("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                                .putExtra("package_name", pkg)
                                .putExtra("package_label", "Ascend"),
                        ),
                    ),
                ),
            )
            Oem.ONEPLUS -> OemGuide(
                oem,
                listOf(
                    "Battery optimisation: Don't optimise for Ascend.",
                    "Allow auto-launch for Ascend.",
                    "Lock Ascend in Recents.",
                ),
                listOf(
                    OemShortcut(
                        "Open auto-launch",
                        listOf(
                            component("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
                            component("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                        ),
                    ),
                    OemShortcut("Open Ascend battery setting", listOf(batteryUsage)),
                ),
            )
            Oem.OPPO -> OemGuide(
                oem,
                listOf("Allow auto-launch for Ascend.", "Battery: Allow background activity.", "Lock Ascend in Recents."),
                listOf(
                    OemShortcut(
                        "Open auto-launch",
                        listOf(
                            component("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                            component("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                            component("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
                        ),
                    ),
                ),
            )
            Oem.HUAWEI -> OemGuide(
                oem,
                listOf(
                    "App launch: set Ascend to Manage manually and allow all three toggles.",
                    "Battery: allow Ascend to run in the background.",
                ),
                listOf(
                    OemShortcut(
                        "Open app launch",
                        listOf(
                            component("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                            component("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
                        ),
                    ),
                ),
            )
            Oem.PIXEL, Oem.OTHER -> OemGuide(
                oem,
                listOf("Apps > Ascend > App battery usage: Unrestricted."),
                listOf(OemShortcut("Open Ascend battery setting", listOf(batteryUsage))),
            )
        }
    }

    /** Tries each intent, then app details, then Settings. Returns the label of what opened. */
    fun launch(context: Context, shortcut: OemShortcut): Boolean {
        val fallbacks = listOf(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in shortcut.intents + fallbacks) {
            try {
                context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: Exception) {
                // ActivityNotFoundException or SecurityException: try the next one.
            }
        }
        return false
    }

    fun openFirst(context: Context, intents: List<Intent>): Boolean = launch(context, OemShortcut("", intents))
}
