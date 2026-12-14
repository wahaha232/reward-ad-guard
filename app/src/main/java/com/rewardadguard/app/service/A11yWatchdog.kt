package com.rewardadguard.app.service

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationCompat
import com.rewardadguard.app.RewardAdGuardApp
import com.rewardadguard.app.data.EventType
import com.rewardadguard.app.manager.EventLogger

/**
 * Brings the guard back after the system killed it (2026-12-11).
 *
 * 06:35 that morning HyperOS's camera memory optimisation
 * (`camopt_kill_event`) killed dozens of background processes when the camera
 * opened, the guard among them although it runs a foreground service. Android
 * then lists the accessibility service under "Crashed services" and never
 * binds it again: the switch stays ON, nothing runs, and opening the app does
 * not help. Only switching it off and on again rebinds it.
 *
 * A pending alarm survives the process, so every [INTERVAL_MILLIS] (and
 * [FIRST_CHECK_MILLIS] after any process start) this wakes the app and checks:
 * the user's switch is ON but the service is not connected. Then, if the user
 * granted WRITE_SECURE_SETTINGS once over adb
 * (`adb shell pm grant com.rewardadguard.app android.permission.WRITE_SECURE_SETTINGS`),
 * the guard switches its own entry off and on, which is what the user would do
 * by hand; without the grant it posts a notification that opens the settings.
 *
 * 2026-12-14: it also rebinds the user's Auto Scroll app ([PARTNERS]) the same
 * way, and Auto Scroll's own watchdog rebinds the guard. An app that was force
 * stopped loses its alarms too and cannot bring itself back; the other one can.
 * Only partners whose switch is ON but that the system has not bound are
 * touched, and only the entries removed are put back (never a full overwrite,
 * so the two watchdogs cannot undo each other's work).
 *
 * It never turns the service on when the user switched it off.
 */
object A11yWatchdog {

    private const val TAG = "A11yWatchdog"
    const val ACTION_CHECK = "com.rewardadguard.app.action.A11Y_WATCHDOG"
    const val INTERVAL_MILLIS = 15L * 60_000L
    const val FIRST_CHECK_MILLIS = 20_000L

    /** Time the system gets to bind a just-started service before we act. */
    const val GRACE_MILLIS = 6_000L

    /** Pause between switching the entry off and on, so both writes are seen. */
    const val TOGGLE_GAP_MILLIS = 1_500L

    private const val CHANNEL_ID = "a11y_watchdog"
    private const val NOTIFICATION_ID = 7311

    enum class Action { NONE, RETOGGLE, NOTIFY }

    /** What to do for a switch state; pure, for tests. */
    fun decide(enabled: Boolean, connected: Boolean, canWriteSettings: Boolean): Action = when {
        !enabled || connected -> Action.NONE
        canWriteSettings -> Action.RETOGGLE
        else -> Action.NOTIFY
    }

    /** Another of the user's accessibility apps, in full and short form. */
    data class Svc(val full: String, val short: String)

    /** Healed together with the guard (and they heal the guard). */
    val PARTNERS = listOf(
        Svc("com.eddie.autoscroll/com.eddie.autoscroll.AutoScrollService", "com.eddie.autoscroll/.AutoScrollService")
    )

    private fun entries(raw: String?): List<String> =
        raw.orEmpty().split(':').map { it.trim() }.filter { it.isNotEmpty() }

    private fun matches(entry: String, s: Svc) = entry.equals(s.full, true) || entry.equals(s.short, true)

    fun isListed(raw: String?, s: Svc): Boolean = entries(raw).any { matches(it, s) }

    /** [raw] (the colon list of enabled services) without [component] in either form. */
    fun withoutComponent(raw: String?, component: String, shortComponent: String): String =
        without(raw, listOf(Svc(component, shortComponent)))

    fun without(raw: String?, remove: Collection<Svc>): String =
        entries(raw).filter { e -> remove.none { matches(e, it) } }.joinToString(":")

    /** [raw] plus those of [add] that are missing; everything else kept as is. */
    fun withAdded(raw: String?, add: Collection<Svc>): String {
        val list = entries(raw).toMutableList()
        add.filter { s -> list.none { matches(it, s) } }.forEach { list += it.full }
        return list.joinToString(":")
    }

    /** Partners whose switch is ON ([raw]) but that are not bound. */
    fun stalledPartners(raw: String?, partners: Collection<Svc>, bound: (Svc) -> Boolean): List<Svc> =
        partners.filter { isListed(raw, it) && !bound(it) }

    fun canWriteSecureSettings(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    /** Sets the next check; replaces any earlier one. */
    fun schedule(context: Context, delayMillis: Long = INTERVAL_MILLIS) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val operation = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, A11yWatchdogReceiver::class.java).setAction(ACTION_CHECK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        runCatching {
            alarms.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMillis,
                operation
            )
        }.onFailure { Log.w(TAG, "watchdog alarm not set", it) }
    }

    private fun enabledRaw(context: Context): String? = runCatching {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
    }.getOrNull()

    /**
     * Partners the system has not bound although their switch is ON. Crashed
     * services are missing from getEnabledAccessibilityServiceList. When that
     * list cannot be read, nothing counts as stalled: better not to heal than to
     * switch a working service off and on.
     */
    private fun stalledPartners(context: Context): List<Svc> {
        val bound = runCatching {
            context.getSystemService(AccessibilityManager::class.java)
                ?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.mapNotNull { it.resolveInfo?.serviceInfo?.let { si -> "${si.packageName}/${si.name}" } }
                ?.toSet()
        }.getOrNull() ?: return emptyList()
        return stalledPartners(enabledRaw(context), PARTNERS) { it.full in bound }
    }

    /** Blocking; runs off the main thread inside the receiver's goAsync window. */
    internal fun check(context: Context) {
        val ownStalled = RewardAdAccessibilityService.instance == null && ServiceAccess.isServiceEnabled(context)
        if (!ownStalled && stalledPartners(context).isEmpty()) return
        // A process just started for this alarm: let the system bind first.
        Thread.sleep(GRACE_MILLIS)
        val action = decide(
            enabled = ServiceAccess.isServiceEnabled(context),
            connected = RewardAdAccessibilityService.instance != null,
            canWriteSettings = canWriteSecureSettings(context)
        )
        val partners = stalledPartners(context)
        val ownStuck = action != Action.NONE
        if (!ownStuck && partners.isEmpty()) return
        if (canWriteSecureSettings(context)) {
            val component = ServiceAccess.component(context)
            val targets = partners +
                if (ownStuck) listOf(Svc(component.flattenToString(), component.flattenToShortString())) else emptyList()
            retoggle(context, targets, ownStuck)
        } else if (ownStuck) {
            log(context, "NOTIFY", "enabled but not connected; WRITE_SECURE_SETTINGS not granted")
            notifyUser(context)
        }
    }

    private fun retoggle(context: Context, targets: List<Svc>, ownStuck: Boolean) {
        val resolver = context.contentResolver
        val key = Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val names = targets.joinToString { it.short }
        val result = runCatching {
            Settings.Secure.putString(resolver, key, without(Settings.Secure.getString(resolver, key), targets))
            Thread.sleep(TOGGLE_GAP_MILLIS)
            // Put back only what was removed, on top of the current value, so a
            // partner's watchdog writing at the same time is not undone; check
            // and add again if the two writes crossed.
            repeat(3) {
                val now = Settings.Secure.getString(resolver, key)
                if (targets.all { isListed(now, it) }) return@runCatching
                Settings.Secure.putString(resolver, key, withAdded(now, targets))
                Thread.sleep(300)
            }
            if (!targets.all { isListed(Settings.Secure.getString(resolver, key), it) }) error("entries not restored")
        }
        if (result.isSuccess) {
            log(context, "RETOGGLE", "enabled but not connected (killed by the system); switched off and on: $names")
        } else {
            log(context, "RETOGGLE_FAILED", "$names: ${result.exceptionOrNull()}")
            if (ownStuck) notifyUser(context)
        }
    }

    private fun log(context: Context, result: String, message: String?) {
        Log.w(TAG, "$result $message")
        runCatching {
            RewardAdGuardApp.Container.logger.log(
                eventType = EventType.SERVICE_DISCONNECTED,
                sessionId = EventLogger.NO_SESSION,
                detectionMethod = "A11Y_WATCHDOG",
                action = "WATCHDOG",
                result = result,
                message = message
            )
        }
    }

    private fun notifyUser(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "無障礙服務中斷", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "守衛被系統關掉、無障礙服務沒連上時通知"
                }
            )
        }
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = "無障礙開關是開的，但服務被系統關掉了。請到無障礙設定把獎勵廣告守衛關掉再打開。"
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("獎勵廣告守衛已停止運作")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
        runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
    }

    /** Clears the reminder once the service is connected again. */
    fun clearNotice(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }
}

/** The watchdog's alarm: checks, then sets the next one. */
class A11yWatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != A11yWatchdog.ACTION_CHECK) return
        val app = context.applicationContext
        A11yWatchdog.schedule(app)
        val pending = goAsync()
        Thread {
            try {
                A11yWatchdog.check(app)
            } catch (t: Throwable) {
                Log.w("A11yWatchdog", "check failed", t)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
