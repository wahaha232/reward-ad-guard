package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CASHZINE stopping halfway after a reward (phone 12-25 to 12-28, desktop 12-29). */
class CashzineContinue20261229Test {

    private fun snap(vararg texts: String) = Snapshot(
        width = 1220, height = 2712, capturedAt = 0L,
        foregroundPackage = "com.sky.sea.cashzine",
        foregroundActivity = "com.novelah.page.main.HomeActivity",
        boxes = texts.mapIndexed { i, t -> TextBox(t, Box(200, 700 + i * 90, 1000, 760 + i * 90), TextSource.OCR) }
    )

    /** Was counted as a win and never closed, nine times in a row. */
    @Test
    fun doubleChanceIsNoWinAndClosesByItsX() {
        val s = snap(
            "Remaining Chances: 7", "Congratulations, you have 1 chances to double",
            "the prize wheel reward", "Double Now"
        )
        val result = CashzineRules.drawResult(s) as CashzineRules.DrawResult.Shown
        assertFalse(result.won)
        assertEquals(1061, result.close!!.centerX)
        assertEquals(889, result.close!!.centerY)
        assertNull(CashzineRules.doubleChanceClose(snap("Awarded", "+ 25 coins", "Win double rewards")))
    }

    @Test
    fun wheelCountdownMeansNoSession() {
        assertTrue(CashzineRules.wheelBetweenSessions(snap("Spinning wheel", "For Next Session Starts: 00:04:14")))
        assertFalse(CashzineRules.wheelBetweenSessions(snap("Spinning wheel", "Remaining Chances: 3")))
    }

    @Test
    fun tapjoyPromoReadInPieces() {
        val s = snap("By Complete oy", "Game Tasks", "You get ca", "0 in 1 step", "CASH-OUT", "CLICKTO C E")
        assertTrue(CashzineRules.tapjoyPromo(s))
        assertNotNull(CashzineRules.tapjoyPromoClose(s))
        assertFalse(CashzineRules.tapjoyPromo(snap("Tapjoy", "Complete reading tasks to earn extra rewards")))
    }
}
