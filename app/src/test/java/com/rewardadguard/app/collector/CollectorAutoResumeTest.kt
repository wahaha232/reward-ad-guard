package com.rewardadguard.app.collector

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Review P1-3: an automatic pause ends by itself, a user pause does not. */
class CollectorAutoResumeTest {

    private val now = 1_000_000L

    @Test
    fun lockScreenPauseResumesAfterUnlockAndFiveQuietSeconds() {
        assertFalse(
            "still locked",
            CollectorInterruption.canAutoResume(CollectorInterruption.REASON_KEYGUARD, true, 0L, now)
        )
        assertTrue(
            "unlocked, never touched",
            CollectorInterruption.canAutoResume(CollectorInterruption.REASON_KEYGUARD, false, 0L, now)
        )
        assertFalse(
            "unlocked but touched 2 s ago",
            CollectorInterruption.canAutoResume(CollectorInterruption.REASON_KEYGUARD, false, now - 2_000L, now)
        )
        assertTrue(
            "unlocked, last touch 5 s ago",
            CollectorInterruption.canAutoResume(CollectorInterruption.REASON_KEYGUARD, false, now - 5_000L, now)
        )
    }

    @Test
    fun fingerPauseResumesOnlyAfterTheFingerIsGone() {
        val reason = CollectorInterruption.REASON_USER_INTERACTION
        assertFalse(CollectorInterruption.canAutoResume(reason, false, now - 1_000L, now))
        assertTrue(CollectorInterruption.canAutoResume(reason, false, now - 6_000L, now))
    }

    @Test
    fun aPauseTheUserAskedForNeverResumesByItself() {
        val reason = CollectorInterruption.REASON_USER_REQUESTED
        assertFalse(CollectorInterruption.canAutoResume(reason, false, 0L, now))
        assertFalse(CollectorInterruption.canAutoResume(reason, false, now - 3_600_000L, now))
        assertFalse(CollectorInterruption.canAutoResume(null, false, 0L, now))
    }

    @Test
    fun onlyAutomaticPausesTimeOut() {
        assertTrue(CollectorRunPolicy.pauseTimesOut(CollectorInterruption.REASON_KEYGUARD))
        assertTrue(CollectorRunPolicy.pauseTimesOut(CollectorInterruption.REASON_USER_INTERACTION))
        assertFalse(CollectorRunPolicy.pauseTimesOut(CollectorInterruption.REASON_USER_REQUESTED))
    }
}

/** 2026-11-12 21:59: touching 暫停 auto-paused first, so the user's pause never held. */
class ManualPauseTest {

    @Test
    fun aUserPauseTakesOverAPauseTheFingerCaused() {
        org.junit.Assert.assertEquals(
            CollectorInterruption.PauseTransition.UPGRADE,
            CollectorInterruption.pauseTransition(
                CollectorState.PAUSED,
                CollectorInterruption.REASON_USER_INTERACTION,
                CollectorInterruption.REASON_USER_REQUESTED
            )
        )
        // ...after which it no longer resumes by itself.
        assertFalse(
            CollectorInterruption.canAutoResume(CollectorInterruption.REASON_USER_REQUESTED, false, 0L, 1_000_000L)
        )
    }

    @Test
    fun runningPausesAndRepeatsAreIgnored() {
        org.junit.Assert.assertEquals(
            CollectorInterruption.PauseTransition.PAUSE,
            CollectorInterruption.pauseTransition(CollectorState.RUNNING, null, CollectorInterruption.REASON_USER_REQUESTED)
        )
        org.junit.Assert.assertEquals(
            CollectorInterruption.PauseTransition.IGNORE,
            CollectorInterruption.pauseTransition(
                CollectorState.PAUSED,
                CollectorInterruption.REASON_USER_REQUESTED,
                CollectorInterruption.REASON_USER_REQUESTED
            )
        )
        org.junit.Assert.assertEquals(
            CollectorInterruption.PauseTransition.IGNORE,
            CollectorInterruption.pauseTransition(
                CollectorState.PAUSED,
                CollectorInterruption.REASON_KEYGUARD,
                CollectorInterruption.REASON_USER_INTERACTION
            )
        )
        org.junit.Assert.assertEquals(
            CollectorInterruption.PauseTransition.IGNORE,
            CollectorInterruption.pauseTransition(CollectorState.IDLE, null, CollectorInterruption.REASON_USER_REQUESTED)
        )
    }
}

/** 2026-12-03：切到其他 App 的暫停，回到目標 App 或桌面閒置 3 分鐘會自動繼續。 */
class UserLeftAutoResumeTest {

    private val now = 10_000_000L
    private val target = "com.sky.sea.cashzine"
    private val left = now - 60_000L

    private fun check(
        locked: Boolean = false,
        inCall: Boolean = false,
        front: String? = target,
        home: Boolean = false,
        userLeftAt: Long = left,
        touch: Long = 0L
    ) = CollectorInterruption.userLeftResume(locked, inCall, front, target, home, userLeftAt, touch, now)

    @Test
    fun backInTargetAppResumesAfterFiveQuietSeconds() {
        org.junit.Assert.assertEquals("target_front", check(touch = now - 6_000L))
        org.junit.Assert.assertNull(check(touch = now - 2_000L))
    }

    @Test
    fun idleHomeResumesOnlyAfterThreeMinutes() {
        org.junit.Assert.assertNull(check(front = "com.miui.home", home = true, userLeftAt = now - 60_000L))
        org.junit.Assert.assertEquals(
            "idle_home",
            check(front = "com.miui.home", home = true, userLeftAt = now - 181_000L)
        )
        // 3 分鐘內碰過螢幕就重新計時
        org.junit.Assert.assertNull(
            check(front = "com.miui.home", home = true, userLeftAt = now - 600_000L, touch = now - 30_000L)
        )
    }

    @Test
    fun otherAppLockedOrCallNeverResumes() {
        org.junit.Assert.assertNull(check(front = "gogolook.callgogolook2", userLeftAt = now - 3_600_000L))
        org.junit.Assert.assertNull(check(locked = true))
        org.junit.Assert.assertNull(check(inCall = true))
        org.junit.Assert.assertNull(check(front = "com.miui.home", home = true, inCall = true, userLeftAt = now - 600_000L))
        org.junit.Assert.assertNull(check(front = null))
    }

    @Test
    fun oldRuleStillSaysNoForUserLeft() {
        org.junit.Assert.assertFalse(
            CollectorInterruption.canAutoResume(CollectorInterruption.REASON_USER_LEFT, false, 0L, now)
        )
    }
}
