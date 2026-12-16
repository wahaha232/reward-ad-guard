package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CASHZINE 2026-12-15/16: InMobi end cards ("» Skip to Google Play") with
 * Google Play's inline install sheet over them. The one Skip tap only
 * dismissed the sheet and the ad was given up; afterwards Play stayed in
 * front of every recover_to_app. Screen text as captured on the phone
 * (landscape 2712x1220).
 */
class CashzinePlaySheetTest {

    private fun endCard(withSheet: Boolean) = Snapshot(
        width = 2712, height = 1220, capturedAt = 0L,
        foregroundPackage = "com.sky.sea.cashzine",
        foregroundActivity = "com.inmobi.ads.rendering.InMobiAdActivity",
        boxes = buildList {
            add(TextBox("» Skip to Google Play", Box(2080, 50, 2595, 140), TextSource.OCR))
            if (withSheet) {
                add(TextBox("OKX: Buy Bitcoin BTC & Cr", Box(760, 450, 1740, 540), TextSource.OCR))
                add(TextBox("4.3 ★", Box(820, 760, 960, 820), TextSource.OCR))
                add(TextBox("923K reviews", Box(730, 850, 1060, 910), TextSource.OCR))
                add(TextBox("10M", Box(1760, 760, 1870, 820), TextSource.OCR))
                add(TextBox("Downloads", Box(1680, 850, 1950, 910), TextSource.OCR))
                add(TextBox("Install", Box(1240, 1070, 1460, 1115), TextSource.OCR))
            } else {
                add(TextBox("e Bitcoin & Crypto", Box(1560, 480, 2020, 560), TextSource.OCR))
                add(TextBox("Download on the", Box(1820, 680, 2080, 720), TextSource.OCR))
                add(TextBox("App Store", Box(1820, 720, 2090, 780), TextSource.OCR))
            }
        }
    )

    @Test
    fun theInstallSheetIsRecognised() {
        val snapshot = endCard(withSheet = true)
        assertTrue(CollectorRules.isPlayStoreEndCard(snapshot))
        assertTrue(CollectorRules.hasPlayInstallSheet(snapshot))
        assertNotNull(CollectorRules.findPlayStoreEndCardButton(snapshot))
    }

    @Test
    fun theBareEndCardHasNoSheet() {
        val snapshot = endCard(withSheet = false)
        assertTrue(CollectorRules.isPlayStoreEndCard(snapshot))
        assertFalse(CollectorRules.hasPlayInstallSheet(snapshot))
    }

    @Test
    fun anInstallButtonAloneIsNotTheSheet() {
        val snapshot = Snapshot(
            width = 1220, height = 2712, capturedAt = 0L,
            foregroundPackage = "com.sky.sea.cashzine", foregroundActivity = null,
            boxes = listOf(TextBox("Install", Box(400, 2200, 820, 2300), TextSource.OCR))
        )
        assertFalse(CollectorRules.hasPlayInstallSheet(snapshot))
    }

    @Test
    fun storesAndBrowsersAreLeftWithBack() {
        assertTrue(RedirectJudge.isStoreOrBrowser("com.android.vending"))
        assertTrue(RedirectJudge.isStoreOrBrowser(" com.android.chrome "))
        assertFalse(RedirectJudge.isStoreOrBrowser("com.sky.sea.cashzine"))
        assertFalse(RedirectJudge.isStoreOrBrowser(null))
        assertEquals(false, RedirectJudge.isStoreOrBrowser(""))
    }
}
