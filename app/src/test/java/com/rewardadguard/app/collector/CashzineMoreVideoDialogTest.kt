package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Watch another video to earn extra 6 coins / AD Claim rewards / Insist on
 * exiting / My balance:12561Coins" over the shorts player (2026-12-07 16:02,
 * 1220x2712, boxes as logged by cz_shorts_screen).
 */
class CashzineMoreVideoDialogTest {

    private fun b(text: String, cx: Int, cy: Int) = TextBox(text, Box(cx - 150, cy - 30, cx + 150, cy + 30), TextSource.NODE)

    private fun snap(vararg boxes: TextBox) = Snapshot(
        width = 1220, height = 2712, capturedAt = 0L,
        foregroundPackage = CashzineRules.PACKAGE, foregroundActivity = "com.novelah.page.video.VideoActivity",
        boxes = boxes.toList(), disabled = emptyList()
    )

    private val dialog = snap(
        b("Watch another video to earn extra", 610, 717),
        b("6", 538, 883), b("coins", 648, 883),
        b("AD Claim rewards", 608, 1065),
        b("Insist on exiting", 610, 1208),
        b("My balance:12561Coins", 610, 1317),
        b("X", 1040, 647),
        b("30", 180, 1817), b("Claimed", 179, 1886), b("90/600", 338, 2335), b("Watch Now", 990, 2336)
    )

    @Test
    fun recognisesTheDialogAndItsButtons() {
        assertTrue(CashzineRules.moreVideoDialog(dialog))
        val claim = CashzineRules.moreVideoClaim(dialog)
        assertNotNull(claim)
        assertEquals(1065, claim!!.centerY)
        assertEquals(1208, CashzineRules.moreVideoExit(dialog)!!.centerY)
        assertEquals(12561, CashzineRules.watchDialogBalance(dialog))
        // Not an Awarded dialog: the old code never saw it.
        assertFalse(CashzineRules.awarded(dialog))
    }

    @Test
    fun withoutTheTitleClaimPlusExitStillCounts() {
        val s = snap(b("Claim rewards", 610, 1064), b("Insist on exiting", 610, 1208))
        assertTrue(CashzineRules.moreVideoDialog(s))
        assertNotNull(CashzineRules.moreVideoClaim(s))
    }

    @Test
    fun thePanelAloneIsNotTheDialog() {
        val panel = snap(
            b("Earn coins daily", 450, 697), b("Earned by Watching Shorts", 450, 1010),
            b("Watch Now", 742, 1094), b("Claim", 179, 1886), b("Coin Redemption", 672, 848)
        )
        assertFalse(CashzineRules.moreVideoDialog(panel))
        assertNull(CashzineRules.moreVideoClaim(panel))
        assertNull(CashzineRules.moreVideoExit(panel))
    }
}
