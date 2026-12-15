package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BitWalk 1.0.182 (2026-12-15 10:51) home page: the ad button reads
 * 「250步兌換BTCp【廣告5倍】」 and was vetoed by the bare 兌換 avoid term, so
 * four runs that day ended done with 0 taps. Text as on the phone at 15:4x.
 */
class BitWalk1182Test {

    private val profile = CollectorProfiles.BITWALK

    private fun home(source: TextSource, button: String = "250步兌換BTCp【廣告5倍】") = Snapshot(
        width = 1220, height = 2712, capturedAt = 0L,
        foregroundPackage = "jp.paddleinc.walk", foregroundActivity = null,
        boxes = listOf(
            TextBox("預計發放總額：0.000266 mBTC", Box(290, 140, 930, 200), source),
            TextBox("價格預測", Box(60, 350, 200, 390), source),
            TextBox("x5", Box(250, 1030, 320, 1070), source),
            TextBox("GET", Box(240, 1080, 330, 1130), source),
            TextBox("250步", Box(220, 1170, 350, 1220), source),
            TextBox("點擊！", Box(500, 1170, 620, 1220), source),
            TextBox("點擊！", Box(760, 1170, 880, 1220), source),
            TextBox(button, Box(160, 1300, 1060, 1440), source),
            TextBox("可兌換BTCp的印章：49個即將失效", Box(310, 1470, 910, 1520), source),
            TextBox("11:11:24", Box(480, 1525, 700, 1580), source),
            TextBox("獲得多量BTCp", Box(410, 1650, 760, 1720), source),
            TextBox("步驟歷史記錄", Box(60, 2510, 300, 2560), source),
            TextBox("步行", Box(410, 2510, 500, 2560), source),
            TextBox("賺取", Box(720, 2510, 800, 2560), source),
            TextBox("內容", Box(1030, 2510, 1110, 2560), source)
        )
    )

    @Test
    fun theNewAdButtonIsTheOnlyRewardOcr() {
        val picked = CollectorRules.eligibleRewards(home(TextSource.OCR), profile).toList()
        assertEquals(listOf("250步兌換BTCp【廣告5倍】"), picked.map { it.text })
    }

    @Test
    fun theNewAdButtonIsTheOnlyRewardNodes() {
        val picked = CollectorRules.eligibleRewards(home(TextSource.NODE), profile).toList()
        assertEquals(listOf("250步兌換BTCp【廣告5倍】"), picked.map { it.text })
    }

    @Test
    fun anOcrMisreadOfTheButtonIsStillTapped() {
        // 步兌換 is one Han character from the avoid term 可兌換 / 已兌換;
        // the reward term 兌換BTCp overlapping the window keeps it.
        val picked = CollectorRules.eligibleRewards(home(TextSource.OCR, "250步兌換BTCp[廣告5倍]"), profile).toList()
        assertEquals(1, picked.size)
    }

    @Test
    fun theButtonExpectsAnAd() {
        assertTrue(profile.adButtonWords.any { it in "250步兌換BTCp【廣告5倍】" })
    }
}
