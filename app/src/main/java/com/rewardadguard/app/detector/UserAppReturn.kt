package com.rewardadguard.app.detector

/**
 * The user's own app coming back after a reward app's ad popped over it.
 *
 * 2026-12-22 16:48-16:50 (guard log + logcat): the user had left CASHZINE and
 * was in LINE when CASHZINE's app-open / InMobi ad moved CASHZINE to the front
 * by itself. When LINE came back a second later, "CASHZINE -> LINE" looked like
 * an ad redirect and the guard pressed Back in LINE - any app outside the list
 * could be "force closed" this way.
 *
 * If the destination is exactly the app that was in front right before the
 * reward app took the screen, and it returns within [WINDOW_MILLIS], it is the
 * user's app, not the ad's. A reward app opened from the launcher has the
 * launcher before it, so real redirects are still judged as before.
 *
 * Pure Kotlin, unit tested directly.
 */
object UserAppReturn {

    const val WINDOW_MILLIS = 20_000L

    fun isBackToUsersApp(destination: String, appBeforeSource: String?, sourceFrontAt: Long, now: Long): Boolean =
        appBeforeSource != null && destination == appBeforeSource && now - sourceFrontAt in 0..WINDOW_MILLIS
}
