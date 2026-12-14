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

    private val scroll = A11yWatchdog.PARTNERS.first()

    @Test
    fun partnerStalledOnlyWhenSwitchOnAndNotBound() {
        val raw = "$full:${scroll.short}"
        assertEquals(listOf(scroll), A11yWatchdog.stalledPartners(raw, A11yWatchdog.PARTNERS) { false })
        assertEquals(emptyList<A11yWatchdog.Svc>(), A11yWatchdog.stalledPartners(raw, A11yWatchdog.PARTNERS) { true })
        // Switched off by the user: never touched.
        assertEquals(emptyList<A11yWatchdog.Svc>(), A11yWatchdog.stalledPartners(full, A11yWatchdog.PARTNERS) { false })
    }

    @Test
    fun putsBackOnlyWhatWasRemoved() {
        val guard = A11yWatchdog.Svc(full, short)
        val off = A11yWatchdog.without("a/b:$short:${scroll.full}", listOf(guard, scroll))
        assertEquals("a/b", off)
        assertEquals("a/b:$full:${scroll.full}", A11yWatchdog.withAdded(off, listOf(guard, scroll)))
        // Already there in short form: not added twice.
        assertEquals("$short:a/b", A11yWatchdog.withAdded("$short:a/b", listOf(guard)))
    }
}
