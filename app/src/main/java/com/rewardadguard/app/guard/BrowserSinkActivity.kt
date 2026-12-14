package com.rewardadguard.app.guard

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.rewardadguard.app.RewardAdGuardApp
import com.rewardadguard.app.collector.CollectorProfiles
import com.rewardadguard.app.collector.RemoteAdHost
import com.rewardadguard.app.data.EventType
import com.rewardadguard.app.manager.EventLogger
import com.rewardadguard.app.manager.MonitoringState

/**
 * The guard's "browser" (see [BrowserGate]). Invisible (Theme.NoDisplay): it
 * decides, drops or forwards the link, and finishes inside onCreate, so the
 * reward app the ad came from never leaves the screen.
 */
class BrowserSinkActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { handle(intent) }.onFailure { Log.w(TAG, "link handling failed", it) }
        finish()
    }

    private fun handle(intent: Intent?) {
        val uri = intent?.data ?: return
        if (!BrowserGate.isWebLink(uri.scheme)) {
            forward(intent, uri, null)
            return
        }
        val referrer = referrer?.takeIf { it.scheme == "android-app" }?.host
            ?.takeIf { it != packageName }
        val snapshot = MonitoringState.snapshot.value
        val sessionSource = snapshot.sourcePackage?.takeIf { snapshot.sessionState.isActive() }
        val decision = BrowserGate.decide(
            enabled = BrowserGateStore.isEnabled(this),
            referrer = referrer,
            foreground = snapshot.currentForegroundPackage,
            guardSessionSource = sessionSource,
            isRewardApp = ::isRewardApp,
            isAdHost = RemoteAdHost::isHostPackage
        )
        if (decision.verdict == BrowserGate.Verdict.FORWARD) {
            forward(intent, uri, referrer)
            return
        }
        val today = BrowserGateStore.recordBlocked(this)
        val source = referrer ?: snapshot.currentForegroundPackage
        runCatching {
            RewardAdGuardApp.Container.logger.log(
                eventType = EventType.BLOCK,
                sessionId = snapshot.sessionId ?: EventLogger.NO_SESSION,
                sourcePackage = source,
                destinationPackage = "browser:${uri.host.orEmpty()}",
                detectionMethod = "BROWSER_GATE",
                action = "BLOCK_BROWSER_LINK",
                result = "SUCCESS",
                message = "reason=${decision.reason} today=$today"
            )
        }
        notifyBlocked(this, uri, today)
    }

    private fun isRewardApp(pkg: String): Boolean {
        if (runCatching { RewardAdGuardApp.Container.rewardAppStore.isMonitored(pkg) }.getOrDefault(false)) {
            return true
        }
        return runCatching {
            CollectorProfiles.builtIn.any { it.packageName == pkg } ||
                CollectorProfiles.all.any { it.packageName == pkg }
        }.getOrDefault(false)
    }

    /** Hands the link, extras and all, to the real browser. */
    private fun forward(original: Intent, uri: Uri, referrer: String?) {
        val target = BrowserGateStore.forwardBrowser(this)
        if (target == null) {
            Toast.makeText(this, "找不到其他瀏覽器可以開啟連結", Toast.LENGTH_SHORT).show()
            return
        }
        val out = browserIntent(uri, target, referrer).apply {
            original.extras?.let { putExtras(it) }
        }
        runCatching { startActivity(out) }
            .onFailure { Log.w(TAG, "forward to $target failed", it) }
    }

    companion object {
        private const val TAG = "BrowserSink"
        private const val CHANNEL_ID = "browser_gate"
        private const val NOTIFICATION_ID = 4310

        fun browserIntent(uri: Uri, target: String, referrer: String?): Intent =
            Intent(Intent.ACTION_VIEW, uri)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .setPackage(target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .apply {
                    // Chrome reuses one tab per sending app with this extra.
                    if (referrer != null) {
                        putExtra("com.android.browser.application_id", referrer)
                        putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://$referrer"))
                    }
                }

        /**
         * One quiet notification, updated in place: nothing pops up over the
         * reward app, and a wrongly dropped link can still be opened from it.
         */
        private fun notifyBlocked(context: Context, uri: Uri, today: Int) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "廣告開啟瀏覽器", NotificationManager.IMPORTANCE_MIN).apply {
                        description = "廣告想開瀏覽器時被擋下的紀錄"
                        setShowBadge(false)
                    }
                )
            }
            val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_close_clear_cancel)
                .setContentTitle("已擋下廣告開啟瀏覽器（今天 $today 次）")
                .setContentText(uri.host ?: uri.toString())
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
            BrowserGateStore.forwardBrowser(context)?.let { target ->
                val open = PendingIntent.getActivity(
                    context,
                    NOTIFICATION_ID,
                    browserIntent(uri, target, null),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "仍要用瀏覽器開啟", open)
            }
            runCatching { manager.notify(NOTIFICATION_ID, builder.build()) }
        }
    }
}
