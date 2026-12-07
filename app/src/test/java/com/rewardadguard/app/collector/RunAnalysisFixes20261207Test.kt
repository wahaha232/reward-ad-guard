package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the 2026-12-07 run-analysis fixes:
 *  1. Cashzine Watch videos +60 dialog recognised as Invite page, closable, balance readable
 *  2. BitWalk InMobi "Skip to Google Play" end-card button found for single tap
 *  3. HAHAGO refusal confirm dialog never counted as reward; small circular grey 2k skipped
 *  4. AHEALTH top-right points balance confirms ad rewards without matching centre stats
 *  5. ShotPolicy always saves confirm_reward / stuck_no_tabs / not_ready screenshots
 */
class RunAnalysisFixes20261207Test {

    private fun snap(
        pkg: String,
        boxes: List<TextBox>,
        width: Int = 1220,
        height: Int = 2712,
        shade: ShadeMap? = null
    ) = Snapshot(
        width = width,
        height = height,
        capturedAt = 0L,
        foregroundPackage = pkg,
        foregroundActivity = null,
        boxes = boxes,
        shade = shade
    )

    @Test
    fun cashzineWatchVideosDialogCountsAsInvitePageAndParsesBalance() {
        val dialog = snap(
            CashzineRules.PACKAGE,
            listOf(
                TextBox("Watch videos to get rewards", Box(300, 900, 920, 970), TextSource.OCR),
                TextBox("Watch videos + 60 coins", Box(260, 1040, 960, 1140), TextSource.OCR),
                TextBox("My balance:10790Coins", Box(340, 1200, 880, 1260), TextSource.OCR)
            )
        )
        assertTrue(CashzineRules.isWatchVideosDialog(dialog))
        assertTrue(CashzineRules.onInvitePage(dialog))
        assertEquals(10790, CashzineRules.watchDialogBalance(dialog))

        val closeFallback = CashzineRules.watchDialogCloseButton(dialog)
        assertNotNull(closeFallback)
        assertEquals("watch_dialog_close_fallback", closeFallback!!.source)
        assertTrue(closeFallback.centerX > 900)
        assertTrue(closeFallback.centerY in 600..900)

        val dialogWithX = dialog.copy(
            boxes = dialog.boxes + TextBox("×", Box(1010, 710, 1070, 770), TextSource.OCR)
        )
        val closeGlyph = CashzineRules.watchDialogCloseButton(dialogWithX)
        assertNotNull(closeGlyph)
        assertEquals("watch_dialog_close", closeGlyph!!.source)
    }

    @Test
    fun bitwalkPlayStoreEndCardFindsSkipButton() {
        val card = snap(
            CollectorProfiles.BITWALK.packageName,
            listOf(
                TextBox("» Skip to Google Play", Box(760, 80, 1180, 150), TextSource.OCR)
            )
        )
        assertTrue(CollectorRules.isPlayStoreEndCard(card))
        val btn = CollectorRules.findPlayStoreEndCardButton(card)
        assertNotNull(btn)
        assertEquals(970, btn!!.bounds.centerX)
    }

    @Test
    fun hahagoRefusalDialogIsNeverTreatedAsRewardDialog() {
        val refusal = snap(
            CollectorProfiles.HAHAGO.packageName,
            listOf(
                TextBox("此里程碑已領取過", Box(300, 1200, 920, 1300), TextSource.OCR),
                TextBox("確認", Box(520, 1650, 700, 1730), TextSource.OCR)
            )
        )
        assertNotNull(CollectorRules.refusalText(refusal))
        assertNull(CollectorRules.dialogAnchor(refusal, CollectorProfiles.HAHAGO))
        assertFalse(CollectorRules.isDialog(refusal, CollectorProfiles.HAHAGO))
        assertNull(CollectorRules.findDialogConfirm(refusal, CollectorProfiles.HAHAGO))
    }

    @Test
    fun hahagoSmallCircularGreyMilestoneIsSkippedWhileColoredMilestoneIsKept() {
        val w = 400
        val h = 800
        val white = 0xFFFFFFFF.toInt()
        val grey = 0xFFA5A5A5.toInt()
        val green = 0xFF4CAF50.toInt()
        val pixels = IntArray(w * h) { white }

        fun drawCircle(cx: Int, cy: Int, r: Int, color: Int) {
            for (y in (cy - r)..(cy + r)) {
                for (x in (cx - r)..(cx + r)) {
                    if (x in 0 until w && y in 0 until h) {
                        val dx = x - cx
                        val dy = y - cy
                        if (dx * dx + dy * dy <= r * r) pixels[y * w + x] = color
                    }
                }
            }
        }
        // Grey done 2k circle (radius 30) and active green 4k circle (radius 30)
        drawCircle(80, 350, 30, grey)
        drawCircle(180, 350, 30, green)
        val shade = ShadeMap.fromArgb(w, h, ShadeMap.DEFAULT_STEP, pixels)

        // Tight OCR boxes around the white "2k" / "4k" glyphs (smaller than MIN_SAMPLES alone)
        val box2k = Box(66, 338, 94, 362)
        val box4k = Box(166, 338, 194, 362)
        val snapshot = snap(
            CollectorProfiles.HAHAGO.packageName,
            listOf(
                TextBox("首頁", Box(20, 740, 80, 780), TextSource.NODE),
                TextBox("365", Box(100, 740, 160, 780), TextSource.NODE),
                TextBox("2k", box2k, TextSource.OCR),
                TextBox("4k", box4k, TextSource.OCR)
            ),
            width = w,
            height = h,
            shade = shade
        )

        val verdict2k = GreyButtons.verdict(snapshot, box2k)
        assertNotNull(verdict2k)
        assertTrue("2k grey circle should be detected as grey", verdict2k!!.isGrey)

        val verdict4k = GreyButtons.verdict(snapshot, box4k)
        assertNotNull(verdict4k)
        assertFalse("4k green circle should not be grey", verdict4k!!.isGrey)

        val picked = CollectorRules.pickReward(snapshot, CollectorProfiles.HAHAGO, emptyMap())
        assertEquals("4k", picked?.text)
    }

    @Test
    fun ahealthBalanceReadsTopRightPointsAndConfirmsIncrease() {
        val before = snap(
            CollectorProfiles.AHEALTH.packageName,
            listOf(
                TextBox("235", Box(200, 440, 320, 500), TextSource.OCR),
                TextBox("107", Box(460, 720, 920, 960), TextSource.OCR),
                TextBox("80,983", Box(920, 170, 1140, 260), TextSource.OCR)
            )
        )
        val after = snap(
            CollectorProfiles.AHEALTH.packageName,
            listOf(
                TextBox("235", Box(200, 440, 320, 500), TextSource.OCR),
                TextBox("107", Box(460, 720, 920, 960), TextSource.OCR),
                TextBox("P 80,987", Box(860, 170, 1140, 260), TextSource.OCR)
            )
        )
        assertEquals(80983.0, RewardConfirmation.balance(before, CollectorProfiles.AHEALTH)!!, 1e-6)
        assertEquals(80987.0, RewardConfirmation.balance(after, CollectorProfiles.AHEALTH)!!, 1e-6)
        assertTrue(RewardConfirmation.confirmed(before, after, CollectorProfiles.AHEALTH))
        assertFalse(RewardConfirmation.confirmed(before, before, CollectorProfiles.AHEALTH))
    }

    @Test
    fun shotPolicyAlwaysSavesDiagnosticConfirmAndStuckShots() {
        val policy = ShotPolicy()
        assertTrue(policy.shouldSave("home_1_confirm_reward", 1_000L))
        assertTrue(policy.shouldSave("home_2_confirm_reward", 2_000L))
        assertTrue(policy.shouldSave("stuck_no_tabs", 3_000L))
        assertTrue(policy.shouldSave("not_ready_1", 4_000L))
    }
}
