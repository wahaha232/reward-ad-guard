package com.rewardadguard.app.collector

/**
 * An ad that the reward app asked for but another app draws.
 *
 * Meta Audience Network can render its ad inside the Facebook app's process:
 * the window in front is `com.facebook.katana`, activity
 * `com.facebook.ads.internal.ipc.AudienceNetworkRemoteActivity` ("Ads served
 * by Meta"). BITWALK 2026-11-25: six of these were taken for the user switching
 * to Facebook and paused the run until 繼續, and Back / relaunching BITWALK only
 * brought the ad back.
 *
 * Only the ad activity counts. Facebook's own screens (feed, Messenger) stay
 * the user's app, and the engine also checks that no finger touched the screen
 * since its own tap before treating the window as its ad.
 *
 * Pure Kotlin, unit tested directly.
 */
object RemoteAdHost {

    /** Apps known to host another app's Audience Network ad. */
    private val HOST_PACKAGES = setOf(
        "com.facebook.katana",
        "com.facebook.lite",
        "com.facebook.orca"
    )

    /** Audience Network's own activities; no Facebook screen lives here. */
    private const val AD_ACTIVITY_PREFIX = "com.facebook.ads."

    /** True for an app that may draw another app's ad (used by BrowserGate). */
    fun isHostPackage(packageName: String): Boolean = packageName.trim() in HOST_PACKAGES

    fun isAdSurface(packageName: String?, activity: String?): Boolean {
        val pkg = packageName?.trim().orEmpty()
        val cls = activity?.trim().orEmpty()
        return pkg in HOST_PACKAGES && cls.startsWith(AD_ACTIVITY_PREFIX)
    }

    /**
     * The Facebook window's own activity is often unknown (null) to the
     * guard, but the reward app's last activity is Audience Network's
     * launcher (`com.facebook.ads.AudienceNetworkActivity`, BITWALK
     * 2026-12-19 21:58-22:37: five ads taken for redirects, Back pressed, the
     * app relaunched and each reward lost). Then the Facebook window is the
     * ad too - unless it shows a real Facebook screen.
     */
    fun isHostedAd(packageName: String?, activity: String?, targetActivity: String?): Boolean {
        if (isAdSurface(packageName, activity)) return true
        val pkg = packageName?.trim().orEmpty()
        if (pkg !in HOST_PACKAGES) return false
        val cls = activity?.trim().orEmpty()
        val target = targetActivity?.trim().orEmpty()
        return cls.isEmpty() && target.startsWith(AD_ACTIVITY_PREFIX)
    }

    /**
     * Meta's own controls (▶| next ad, X close) sit in a thin bar at the top.
     * After ~13 s the video turns into the advertiser's web page ("Preview
     * of ihg.com"), and everything below that bar is the site: its translate
     * banner's ⊗ (1044,337) and 「是」 (1044,510) were taken for the ad's X,
     * the site then opened Chrome, and the ▶| tapped right after was blamed
     * and banned (LINE 散步趣 2026-12-10, every 步數/時間 ticket lost).
     * Untouched, ▶| leads to "Ad 2 of 2" and that ad's X pays the reward.
     */
    private const val CONTROL_BAND_RATIO = 0.10

    fun inControlBand(centerY: Int, screenHeight: Int): Boolean =
        screenHeight > 0 && centerY <= screenHeight * CONTROL_BAND_RATIO
}
