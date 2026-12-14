package com.rewardadguard.app.guard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserGateTest {

    private val rewardApps = setOf("jp.paddleinc.walk", "com.tracerofficial")
    private val adHosts = setOf("com.facebook.katana")

    private fun decide(
        enabled: Boolean = true,
        referrer: String? = null,
        foreground: String? = null,
        session: String? = null
    ) = BrowserGate.decide(enabled, referrer, foreground, session, { it in rewardApps }, { it in adHosts })

    @Test
    fun `link from a reward app is dropped`() {
        val d = decide(referrer = "jp.paddleinc.walk")
        assertEquals(BrowserGate.Verdict.BLOCK, d.verdict)
        assertEquals("referrer_reward_app", d.reason)
    }

    @Test
    fun `switch off forwards everything`() {
        assertEquals(BrowserGate.Verdict.FORWARD, decide(enabled = false, referrer = "jp.paddleinc.walk").verdict)
    }

    @Test
    fun `link from another app is forwarded even while a reward app was in front`() {
        assertEquals(
            BrowserGate.Verdict.FORWARD,
            decide(referrer = "com.google.android.gm", foreground = "jp.paddleinc.walk").verdict
        )
    }

    @Test
    fun `meta ad link is dropped only during a reward app session`() {
        assertEquals(
            BrowserGate.Verdict.BLOCK,
            decide(referrer = "com.facebook.katana", session = "jp.paddleinc.walk").verdict
        )
        assertEquals(BrowserGate.Verdict.FORWARD, decide(referrer = "com.facebook.katana").verdict)
    }

    @Test
    fun `no referrer falls back to the foreground app`() {
        assertEquals(BrowserGate.Verdict.BLOCK, decide(foreground = "com.tracerofficial").verdict)
        assertEquals(BrowserGate.Verdict.FORWARD, decide(foreground = "com.android.settings").verdict)
        assertEquals(BrowserGate.Verdict.FORWARD, decide().verdict)
    }

    @Test
    fun `only http and https are judged`() {
        assertTrue(BrowserGate.isWebLink("https"))
        assertTrue(BrowserGate.isWebLink("HTTP"))
        assertFalse(BrowserGate.isWebLink("market"))
        assertFalse(BrowserGate.isWebLink(null))
    }

    @Test
    fun `forward browser prefers the user's pick, then chrome, never itself`() {
        val self = "com.rewardadguard.app"
        val installed = listOf(self, "org.mozilla.firefox", "com.android.chrome")
        assertEquals("org.mozilla.firefox", BrowserGate.pickForwardBrowser("org.mozilla.firefox", installed, self))
        assertEquals("com.android.chrome", BrowserGate.pickForwardBrowser(null, installed, self))
        assertEquals("com.android.chrome", BrowserGate.pickForwardBrowser("gone.browser", installed, self))
        assertEquals("org.example.b", BrowserGate.pickForwardBrowser(self, listOf(self, "org.example.b"), self))
        assertNull(BrowserGate.pickForwardBrowser(null, listOf(self), self))
    }
}
