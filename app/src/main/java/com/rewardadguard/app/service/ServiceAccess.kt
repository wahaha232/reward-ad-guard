package com.rewardadguard.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils

/**
 * High-level accessibility binding health.
 *
 * Distinguishes "not enabled by user" from the OEM / HyperOS dead-binding state
 * where the system toggle is still ON (`enabled == true`) yet the service
 * process was killed or unbound (`connected == false`).
 */
enum class ServiceHealth {
    CONNECTED,
    ENABLED_BUT_DISCONNECTED,
    DISABLED
}

/**
 * Helpers for the system Accessibility settings.
 *
 * The app never enables itself: an accessibility service can only be switched on
 * by the user, on purpose, in the system UI. These helpers open the right screen
 * and only *read* the current state. (The one exception, [A11yWatchdog], only
 * switches the guard off and on again while the user's switch is already ON
 * and the system killed the service, and only with an adb-granted permission.)
 */
object ServiceAccess {

    /** Pure health classification for UI and unit tests. */
    fun evaluateHealth(enabled: Boolean, connected: Boolean): ServiceHealth = when {
        connected -> ServiceHealth.CONNECTED
        enabled -> ServiceHealth.ENABLED_BUT_DISCONNECTED
        else -> ServiceHealth.DISABLED
    }

    /** True when the app is exempt from Doze / battery optimization restrictions. */
    fun isBatteryOptimizationIgnored(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(true)

    /**
     * Prompts the user to exempt this app from battery optimizations (or falls
     * back to the system battery optimization list / app details).
     */
    fun openBatteryOptimizationSettings(context: Context) {
        val request = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(request) }.isSuccess) return

        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(list) }.isSuccess) return

        runCatching {
            context.startActivity(appDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Component name of [RewardAdAccessibilityService] for this app. */
    fun component(context: Context): ComponentName =
        ComponentName(context, RewardAdAccessibilityService::class.java)

    /** Opens the Accessibility settings screen, falling back to app details. */
    fun openAccessibilitySettings(context: Context) {
        val direct = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(direct) }.isSuccess) return

        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /**
     * Opens this app's notification settings (ISS-15).
     *
     * Used when the status notification is missing on API 33+ because
     * POST_NOTIFICATIONS was denied; sending the user straight to the right toggle
     * is the only way for them to fix it. Falls back to the app-details screen.
     */
    fun openNotificationSettings(context: Context) {
        val intent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            } else {
                appDetailsIntent(context)
            }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(intent) }.isSuccess) return
        runCatching {
            context.startActivity(appDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.fromParts("package", context.packageName, null))

    /**
     * Reads the enabled-service list.
     *
     * This is a read of a system setting the app is allowed to see; it is used to
     * display a status badge only. [enabled] is false when the value cannot be
     * read (some OEM builds restrict it), which is why the UI always offers a
     * manual "open settings" button as well.
     */
    fun isServiceEnabled(context: Context): Boolean {
        val expected = component(context).flattenToString()
        val expectedShort = component(context).flattenToShortString()
        val enabled = readEnabledServices(context)
        return enabled.any { it.equals(expected, ignoreCase = true) || it.equals(expectedShort, ignoreCase = true) }
    }

    private fun readEnabledServices(context: Context): List<String> {
        val raw = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull() ?: return emptyList()
        if (raw.isEmpty()) return emptyList()
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(raw)
        return splitter.mapNotNull { it?.trim()?.takeIf { value -> value.isNotEmpty() } }
    }
}
