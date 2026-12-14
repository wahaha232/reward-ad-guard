package com.rewardadguard.app.guard

/**
 * "Ads may not open the browser" (2026-12-14, requested by the user).
 *
 * Android gives a non-root app no way to stop another app's VIEW intent, and
 * the guard's Back only arrives after Chrome has already opened a new tab:
 * BITWALK's Coupang ads did that every ~1.5 minutes and the tabs piled up.
 * The one supported hook is to be the browser: when the user makes the guard
 * the default browser, every plain web link lands in [BrowserSinkActivity]
 * first. A link that came from a reward app (or from the Meta ad the reward
 * app is showing) is dropped there, so no browser ever opens; every other link
 * is handed to the real browser untouched.
 *
 * Pure Kotlin, unit tested directly.
 */
object BrowserGate {

    enum class Verdict { BLOCK, FORWARD }

    data class Decision(val verdict: Verdict, val reason: String)

    /**
     * @param enabled the user's switch for this feature
     * @param referrer the app that sent the link (Activity.getReferrer), if known
     * @param foreground the app the guard last saw in front, if known
     * @param guardSessionSource the reward app of the guard's running session
     * @param isRewardApp true for a monitored reward app or a collector target
     * @param isAdHost true for an app that draws another app's ad (Meta)
     */
    fun decide(
        enabled: Boolean,
        referrer: String?,
        foreground: String?,
        guardSessionSource: String?,
        isRewardApp: (String) -> Boolean,
        isAdHost: (String) -> Boolean
    ): Decision {
        if (!enabled) return Decision(Verdict.FORWARD, "disabled")
        val from = referrer?.trim()?.takeIf { it.isNotEmpty() }
        val front = foreground?.trim()?.takeIf { it.isNotEmpty() }
        if (from != null) {
            if (isRewardApp(from)) return Decision(Verdict.BLOCK, "referrer_reward_app")
            // Meta draws the reward app's ad inside Facebook; its link is the
            // ad's only while a reward app's session is running.
            if (isAdHost(from) && guardSessionSource != null && isRewardApp(guardSessionSource)) {
                return Decision(Verdict.BLOCK, "referrer_ad_host")
            }
            return Decision(Verdict.FORWARD, "referrer_other")
        }
        // No referrer (some apps strip it): fall back to what was in front.
        if (front != null && isRewardApp(front)) return Decision(Verdict.BLOCK, "foreground_reward_app")
        return Decision(Verdict.FORWARD, "unknown_source")
    }

    /** Only plain web links are ours to judge; everything else goes on. */
    fun isWebLink(scheme: String?): Boolean =
        scheme.equals("http", ignoreCase = true) || scheme.equals("https", ignoreCase = true)

    /**
     * The browser links are forwarded to: the user's pick when it is still
     * installed, else Chrome, else the first other browser. Never ourselves.
     */
    fun pickForwardBrowser(preferred: String?, installed: List<String>, self: String): String? {
        val candidates = installed.filter { it != self }.distinct()
        if (preferred != null && preferred in candidates) return preferred
        PREFERRED_ORDER.firstOrNull { it in candidates }?.let { return it }
        return candidates.firstOrNull()
    }

    private val PREFERRED_ORDER = listOf(
        "com.android.chrome",
        "com.mi.globalbrowser",
        "com.miui.browser",
        "org.mozilla.firefox",
        "com.microsoft.emmx",
        "com.brave.browser",
        "com.sec.android.app.sbrowser"
    )
}
