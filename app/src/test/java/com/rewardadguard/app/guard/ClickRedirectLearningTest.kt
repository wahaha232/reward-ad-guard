package com.rewardadguard.app.guard

import com.rewardadguard.app.data.AppSettings
import com.rewardadguard.app.data.AssistAction
import com.rewardadguard.app.detector.CloseButtonDetector
import com.rewardadguard.app.detector.CloseMatch
import com.rewardadguard.app.detector.NodeSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Field 2026-12-18: BitWalk's ShopBack ad has a top-right `skip_img` that the
 * guard tapped 144 times; 82 of those taps opened ShopBack within 2.5 s. A
 * target whose assisted tap is followed by a redirect must not be tapped again.
 */
class ClickRedirectLearningTest {

    private val settings = AppSettings(closeButtonAssistance = true, assistAction = AssistAction.ASSIST_CLICK)

    private fun node(id: String? = "jp.paddleinc.walk:id/skip_img", left: Int = 1035, top: Int = 165) =
        NodeSnapshot(
            text = null, contentDescription = null, viewIdResourceName = id,
            className = "android.widget.Image", clickable = true,
            left = left, top = top, right = left + 87, bottom = top + 84, visible = true
        )

    private fun match(n: NodeSnapshot) = CloseMatch(matched = true, score = 95, method = "TEXT_HINT", node = n)

    private fun decide(g: CloseButtonGuard, n: NodeSnapshot, now: Long, pkg: String = PKG) =
        g.decide(match(n), settings, isAdWindow = true, now = now, screenWidth = 1220, screenHeight = 2712, ownerPackage = pkg)

    @Test
    fun `tap followed by a redirect blocks the same target across ad sessions`() {
        val g = CloseButtonGuard(null, null)
        val t0 = 1_000_000L
        assertEquals(AssistDecision.ALLOW, decide(g, node(), t0))
        g.onAssisted(match(node()), clicked = true, destinationPackage = PKG, now = t0)
        assertTrue(g.onRedirectDetected("com.shopback.app", t0 + 950))

        g.reset() // next ad session
        // Slightly different bounds (234x234 vs 260x252 in the field), same id.
        assertEquals(AssistDecision.CAUSED_REDIRECT, decide(g, node(left = 1041, top = 168), t0 + 60_000))
        // Another package with the same id is unaffected.
        assertEquals(AssistDecision.ALLOW, decide(g, node(), t0 + 60_000, pkg = "com.sky.sea.cashzine"))
    }

    @Test
    fun `block expires`() {
        val g = CloseButtonGuard(null, null)
        val t0 = 1_000_000L
        g.onAssisted(match(node()), clicked = true, destinationPackage = PKG, now = t0)
        g.onRedirectDetected("com.shopback.app", t0 + 500)
        g.reset()
        assertEquals(AssistDecision.ALLOW, decide(g, node(), t0 + CloseButtonGuard.REDIRECT_BLOCK_MILLIS + 1_000))
    }

    @Test
    fun `a late redirect is not blamed on the tap`() {
        val g = CloseButtonGuard(null, null)
        val t0 = 1_000_000L
        g.onAssisted(match(node()), clicked = true, destinationPackage = PKG, now = t0)
        assertFalse(g.onRedirectDetected("com.shopback.app", t0 + CloseButtonGuard.REDIRECT_AFTER_ASSIST_MILLIS + 1))
        g.reset()
        assertEquals(AssistDecision.ALLOW, decide(g, node(), t0 + 10_000))
    }

    @Test
    fun `a failed dispatch is never blamed`() {
        val g = CloseButtonGuard(null, null)
        g.onAssisted(match(node()), clicked = false, destinationPackage = PKG, now = 1_000L)
        assertFalse(g.onRedirectDetected("com.shopback.app", 1_500L))
    }

    @Test
    fun `targets without an id are compared by position`() {
        val g = CloseButtonGuard(null, null)
        val t0 = 1_000_000L
        g.onAssisted(match(node(id = null)), clicked = true, destinationPackage = PKG, now = t0)
        g.onRedirectDetected("com.android.vending", t0 + 800)
        g.reset()
        assertEquals(AssistDecision.CAUSED_REDIRECT, decide(g, node(id = null, left = 1050), t0 + 5_000))
        assertEquals(AssistDecision.ALLOW, decide(g, node(id = null, left = 60, top = 160), t0 + 5_000))
    }

    @Test
    fun `data uri text is not a label`() {
        assertTrue(CloseButtonDetector.isDataUri("svg+xml;base64,PHN2ZyB3aWR0aD"))
        assertTrue(CloseButtonDetector.isDataUri("data:image/png;base64,AAAA"))
        assertFalse(CloseButtonDetector.isDataUri("Skip"))
        val scored = CloseButtonDetector.score(
            node(id = null).copy(text = "data:image/svg+xml;base64,c2tpcCBjbG9zZQ=="), 1220, 2712
        )
        assertEquals(false, scored.method == "TEXT_HINT")
    }

    private companion object {
        const val PKG = "jp.paddleinc.walk"
    }
}
