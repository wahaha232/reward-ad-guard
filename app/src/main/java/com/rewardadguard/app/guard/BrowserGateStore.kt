package com.rewardadguard.app.guard

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.time.LocalDate

/**
 * Settings and counters of [BrowserGate], in plain SharedPreferences so
 * [BrowserSinkActivity] can read them synchronously before it finishes.
 */
object BrowserGateStore {

    private const val PREFS = "browser_gate"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_FORWARD = "forward_browser"
    private const val KEY_DAY = "blocked_day"
    private const val KEY_COUNT = "blocked_count"
    private const val KEY_TOTAL = "blocked_total"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun preferredBrowser(context: Context): String? = prefs(context).getString(KEY_FORWARD, null)

    fun setPreferredBrowser(context: Context, pkg: String) {
        prefs(context).edit().putString(KEY_FORWARD, pkg).apply()
    }

    /** Every installed web browser other than the guard itself. */
    fun installedBrowsers(context: Context): List<String> = runCatching {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PackageManager.MATCH_ALL else 0
        context.packageManager.queryIntentActivities(probe, flags)
            .mapNotNull { it.activityInfo?.packageName }
            .filter { it != context.packageName }
            .distinct()
    }.getOrDefault(emptyList())

    fun forwardBrowser(context: Context): String? =
        BrowserGate.pickForwardBrowser(preferredBrowser(context), installedBrowsers(context), context.packageName)

    fun label(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** Counts one dropped link; returns today's count. */
    @Synchronized
    fun recordBlocked(context: Context): Int {
        val p = prefs(context)
        val today = LocalDate.now().toString()
        val count = if (p.getString(KEY_DAY, null) == today) p.getInt(KEY_COUNT, 0) + 1 else 1
        p.edit()
            .putString(KEY_DAY, today)
            .putInt(KEY_COUNT, count)
            .putLong(KEY_TOTAL, p.getLong(KEY_TOTAL, 0L) + 1)
            .apply()
        return count
    }

    fun blockedToday(context: Context): Int {
        val p = prefs(context)
        return if (p.getString(KEY_DAY, null) == LocalDate.now().toString()) p.getInt(KEY_COUNT, 0) else 0
    }

    fun blockedTotal(context: Context): Long = prefs(context).getLong(KEY_TOTAL, 0L)

    /** True when web links reach the guard first (it is the default browser). */
    fun isDefaultBrowser(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roles = context.getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) {
                return roles.isRoleHeld(RoleManager.ROLE_BROWSER)
            }
        }
        return runCatching {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName == context.packageName
        }.getOrDefault(false)
    }

    /** The system's "make this the default browser" dialog, when the ROM offers it. */
    fun roleRequestIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val roles = context.getSystemService(RoleManager::class.java) ?: return null
        if (!roles.isRoleAvailable(RoleManager.ROLE_BROWSER)) return null
        return roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER)
    }

    /** Fallback: the system's default-apps screen. */
    fun openDefaultAppsSettings(context: Context) {
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in intents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
    }
}
