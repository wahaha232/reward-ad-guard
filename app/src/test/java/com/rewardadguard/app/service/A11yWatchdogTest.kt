package com.rewardadguard.app.service

import org.junit.Assert.assertEquals
import org.junit.Test

/** 2026-12-11: HyperOS killed the guard when the camera opened; the switch stayed ON. */
class A11yWatchdogTest {

    private val full = "com.rewardadguard.app/com.rewardadguard.app.service.RewardAdAccessibilityService"
    private val short = "com.rewardadguard.app/.service.RewardAdAccessibilityService"

    @Test
    fun onlyActsWhenSwitchIsOnButNothingIsBound() {
        assertEquals(A11yWatchdog.Action.NONE, A11yWatchdog.decide(enabled = false, connected = false, canWriteSettings = true))
        assertEquals(A11yWatchdog.Action.NONE, A11yWatchdog.decide(enabled = true, connected = true, canWriteSettings = true))
        assertEquals(A11yWatchdog.Action.RETOGGLE, A11yWatchdog.decide(enabled = true, connected = false, canWriteSettings = true))
        assertEquals(A11yWatchdog.Action.NOTIFY, A11yWatchdog.decide(enabled = true, connected = false, canWriteSettings = false))
    }

    @Test
    fun removesOnlyTheGuardAndKeepsOtherServicesInOrder() {
        val raw = "$full:com.sand.remotesupportaddon/com.sand.remotesupportaddon.SmartService:com.eddie.autoscroll/com.eddie.autoscroll.AutoScrollService"
        assertEquals(
            "com.sand.remotesupportaddon/com.sand.remotesupportaddon.SmartService:com.eddie.autoscroll/com.eddie.autoscroll.AutoScrollService",
            A11yWatchdog.withoutComponent(raw, full, short)
        )
        assertEquals("a/b", A11yWatchdog.withoutComponent("a/b:$short", full, short))
        assertEquals("", A11yWatchdog.withoutComponent(full, full, short))
        assertEquals("", A11yWatchdog.withoutComponent(null, full, short))
    }
}
