package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HAHAGO 每月任務 (2026-12-02): completed 簽到 pills are grey although their
 * accessibility nodes stay enabled, and the reward confirm sheet shows up a
 * moment after 領取. Both are decided from synthetic screens here; real
 * screenshots are personal and never go into this public repo.
 */
class HahagoGreyButtonTest {

    private val white = 0xFFFFFFFF.toInt()
    private val grey = 0xFFCCCCCC.toInt()
    private val orange = 0xFFFF9800.toInt()

    /** A white page with solid rectangles for two buttons. */
    private fun page(
        width: Int = 400,
        height: Int = 800,
        rects: List<Pair<Box, Int>>
    ): ShadeMap {
        val pixels = IntArray(width * height) { white }
        for ((box, colour) in rects) {
            for (y in box.top until box.bottom) {
                for (x in box.left until box.right) {
                    pixels[y * width + x] = colour
                }
            }
        }
        return ShadeMap.fromArgb(width, height, ShadeMap.DEFAULT_STEP, pixels)
    }

    private fun text(text: String, box: Box, source: TextSource = TextSource.NODE) =
        TextBox(text, box, source)

    private val greySignInBounds = Box(250, 120, 380, 180)
    private val orangeClaimBounds = Box(250, 300, 380, 360)

    private fun taskPage(
        shade: ShadeMap?,
        withClaim: Boolean
    ): Snapshot {
        val boxes = ArrayList<TextBox>()
        boxes.add(text("每月任務", Box(60, 40, 200, 90)))
        boxes.add(text("每日簽到", Box(60, 60, 220, 110)))
        boxes.add(text("簽到", greySignInBounds))
        // White glyphs inside the pill must not be read as grey background.
        boxes.add(text("簽到", Box(290, 135, 340, 165), TextSource.OCR))
        if (withClaim) {
            boxes.add(text("每日7500步簽到", Box(60, 240, 240, 290)))
            boxes.add(text("領取", orangeClaimBounds))
            boxes.add(text("領取", Box(290, 315, 340, 345), TextSource.OCR))
        }
        return Snapshot(
            width = 400,
            height = 800,
            capturedAt = 0L,
            foregroundPackage = CollectorProfiles.HAHAGO.packageName,
            foregroundActivity = null,
            boxes = boxes,
            shade = shade
        )
    }

    @Test
    fun hahagoSkipsTheGreyDonePillAndStillPicksTheOrangeClaim() {
        val shade = page(
            rects = listOf(greySignInBounds to grey, orangeClaimBounds to orange)
        )
        val snapshot = taskPage(shade, withClaim = true)
        val skipped = ArrayList<Pair<String, GreyVerdict>>()

        val picked = CollectorRules.pickReward(
            snapshot,
            CollectorProfiles.HAHAGO,
            emptyMap(),
            onGreySkipped = { target, verdict -> skipped.add(target.text to verdict) }
        )

        assertNotNull(picked)
        assertEquals("領取", picked!!.text)
        assertEquals(listOf("簽到"), skipped.map { it.first })
        assertTrue(skipped.single().second.isGrey)
        // Only the grey pill was ruled out; the orange 領取 stayed a candidate.
        assertTrue(
            CollectorRules.eligibleRewards(snapshot, CollectorProfiles.HAHAGO).map { it.text }.contains("領取")
        )
    }

    @Test
    fun aProfileWithoutTheFlagKeepsTappingTheGreyPill() {
        val shade = page(rects = listOf(greySignInBounds to grey))
        val snapshot = taskPage(shade, withClaim = false)

        // HAHAGO opts in and skips it.
        assertNull(CollectorRules.pickReward(snapshot, CollectorProfiles.HAHAGO, emptyMap()))

        // AHEALTH's own grey handling is untouched (no flag).
        val ahealth = snapshot.copy(
            foregroundPackage = CollectorProfiles.AHEALTH.packageName,
            boxes = listOf(text("簽到", greySignInBounds))
        )
        assertEquals("簽到", CollectorRules.pickReward(ahealth, CollectorProfiles.AHEALTH, emptyMap())?.text)
    }

    @Test
    fun withoutScreenshotPixelsTheGreyRuleDoesNotApply() {
        // An Android 10 device cannot take screenshots: the node rules stay as before.
        val snapshot = taskPage(shade = null, withClaim = false)
        assertEquals("簽到", CollectorRules.pickReward(snapshot, CollectorProfiles.HAHAGO, emptyMap())?.text)
    }

    @Test
    fun greyVerdictIgnoresTheWhiteTextInsideTheGreyPill() {
        val shade = page(rects = listOf(greySignInBounds to grey))
        val snapshot = taskPage(shade, withClaim = false)
        val verdict = GreyButtons.verdict(snapshot, greySignInBounds)
        assertNotNull(verdict)
        assertTrue(verdict!!.isGrey)
        assertTrue(verdict.greyFraction > 0.9)
        assertTrue(verdict.medianSaturation < 0.05)
    }

    private fun rewardDialog(): Snapshot = Snapshot(
        width = 400,
        height = 800,
        capturedAt = 0L,
        foregroundPackage = CollectorProfiles.HAHAGO.packageName,
        foregroundActivity = null,
        boxes = listOf(
            TextBox("恭喜獲得 15 H 幣", Box(90, 300, 310, 360), TextSource.OCR),
            // OCR also sees the button; an off-screen node is never pressed.
            TextBox("確認", Box(160, 400, 240, 450), TextSource.OCR)
        )
    )

    private fun startupPopup(): Snapshot = Snapshot(
        width = 400,
        height = 800,
        capturedAt = 0L,
        foregroundPackage = CollectorProfiles.HAHAGO.packageName,
        foregroundActivity = null,
        boxes = listOf(
            TextBox("開啟通知，掌握最新任務", Box(70, 300, 330, 360), TextSource.OCR),
            TextBox("下次再說", Box(110, 420, 290, 480), TextSource.NODE)
        )
    )

    @Test
    fun changedTapCountsTheLateRewardConfirmOnce() {
        val watch = CollectorRules.LateConfirmWatch(CollectorProfiles.HAHAGO)
        val confirm = watch.confirmOn(rewardDialog())
        assertNotNull(confirm)
        assertEquals("確認", confirm!!.text)
        // A second look at the same sheet must not count the reward twice.
        assertNull(watch.confirmOn(rewardDialog()))
    }

    @Test
    fun ordinaryPopupAfterAChangedTapIsNotAReward() {
        val watch = CollectorRules.LateConfirmWatch(CollectorProfiles.HAHAGO)
        assertNull(watch.confirmOn(startupPopup()))
        // The ordinary popup does not consume the watch either.
        assertNotNull(watch.confirmOn(rewardDialog()))
    }

    @Test
    fun blankScreenDuringThePollIsNotAConfirm() {
        val watch = CollectorRules.LateConfirmWatch(CollectorProfiles.HAHAGO)
        assertNull(watch.confirmOn(taskPage(shade = null, withClaim = true)))
        assertFalse(CollectorRules.isDialog(taskPage(shade = null, withClaim = true), CollectorProfiles.HAHAGO))
    }
}
