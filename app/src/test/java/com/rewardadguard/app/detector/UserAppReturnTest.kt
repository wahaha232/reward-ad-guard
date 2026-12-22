package com.rewardadguard.app.detector

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-22 16:48-16:50: CASHZINE's ad popped over LINE, LINE came back and the
 * guard pressed Back in it (guard log + logcat in scratch/guardlog_1222).
 */
class UserAppReturnTest {

    private val t0 = 1_000_000L

    @Test
    fun `the app that was in front before the ad popped up is the user's`() {
        // CASHZINE took the screen at t0 over LINE; LINE back 3 s later.
        assertTrue(UserAppReturn.isBackToUsersApp("jp.naver.line.android", "jp.naver.line.android", t0, t0 + 3_000))
    }

    @Test
    fun `another app is still judged as a redirect`() {
        assertFalse(UserAppReturn.isBackToUsersApp("com.android.vending", "jp.naver.line.android", t0, t0 + 3_000))
    }

    @Test
    fun `opened from the launcher there is no app before`() {
        assertFalse(UserAppReturn.isBackToUsersApp("com.android.vending", null, t0, t0 + 1_000))
    }

    @Test
    fun `only shortly after the reward app came to the front`() {
        val late = t0 + UserAppReturn.WINDOW_MILLIS + 1
        assertFalse(UserAppReturn.isBackToUsersApp("jp.naver.line.android", "jp.naver.line.android", t0, late))
        assertTrue(
            UserAppReturn.isBackToUsersApp("jp.naver.line.android", "jp.naver.line.android", t0, t0 + UserAppReturn.WINDOW_MILLIS)
        )
    }
}
