package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 2026-12-19/20 log analysis (scratch/raglogs_20261220/run-analysis_20261220.md). */
class Fixes20261220Test {

    private fun box(text: String, x: Int, y: Int, source: TextSource = TextSource.OCR) =
        TextBox(text, Box(x - 60, y - 30, x + 60, y + 30), source)

    @Test
    fun ahealthWalkPageWithNewWordingAndCoveredTitleIsStillTheSubPage() {
        // 2026-12-20 13:07: 「每走 500 步獲得隨機點數」, the 領取步數點數 title
        // under the floating panel (not read).
        val profile = CollectorProfiles.AHEALTH
        val walk = Snapshot(1220, 2712, 0L, profile.packageName, null, boxes = listOf(
            box("步行", 610, 235), box("健康年齡", 230, 470),
            box("每走 500 步獲得隨機點數", 365, 660), box("領取", 395, 950), box("領取", 920, 950),
            box("0 步", 362, 1243), box("500 步", 890, 1243), box("17,041", 330, 1475),
            box("7天步行報告", 250, 2000)
        ))
        assertTrue(CollectorRules.onSubPage(walk, profile))
        assertEquals(listOf("領取", "領取"), CollectorRules.rewardCandidates(walk, profile).map { it.text })

        // Only the report header left on screen is enough too.
        val reportOnly = walk.copy(boxes = walk.boxes.filterNot { it.text.startsWith("每走") })
        assertTrue(CollectorRules.onSubPage(reportOnly, profile))
    }

    @Test
    fun facebookWindowWithUnknownActivityIsTheAdWhenTheAppLaunchedAudienceNetwork() {
        val launcher = "com.facebook.ads.AudienceNetworkActivity"
        assertTrue(RemoteAdHost.isHostedAd("com.facebook.katana", null, launcher))
        assertTrue(RemoteAdHost.isHostedAd("com.facebook.katana", "", launcher))
        // A real Facebook screen stays the user's.
        assertFalse(RemoteAdHost.isHostedAd("com.facebook.katana", "com.facebook.katana.LoginActivity", launcher))
        // Without the reward app's launcher activity nothing changes.
        assertFalse(RemoteAdHost.isHostedAd("com.facebook.katana", null, "jp.paddleinc.walk.MainActivity"))
        assertFalse(RemoteAdHost.isHostedAd("com.facebook.katana", null, null))
        assertFalse(RemoteAdHost.isHostedAd("com.shopback.app", null, launcher))
        // The old rule still holds.
        assertTrue(RemoteAdHost.isHostedAd(
            "com.facebook.katana", "com.facebook.ads.internal.ipc.AudienceNetworkRemoteActivity", null
        ))
    }

    @Test
    fun blackFrameIsBlankButOurPanelAndAVideoAreNot() {
        val black = IntArray(144) { 5 }
        assertTrue(AdStuck.isBlank(black))
        // The floating panel lights a few samples of row 2.
        val withPanel = black.copyOf().also { for (i in 25..30) it[i] = 60 }
        assertTrue(AdStuck.isBlank(withPanel))
        val dimVideo = IntArray(144) { if (it % 3 == 0) 80 else 10 }
        assertFalse(AdStuck.isBlank(dimVideo))
        assertFalse(AdStuck.isBlank(null))
        assertFalse(AdStuck.isBlank(IntArray(0)))
    }

    @Test
    fun closeTextThatOpenedAnotherAppIsBannedForThatAdActivityOnly() {
        val moloco = "com.moloco.sdk.xenoss.sdkdevkit.android.adrenderer.internal.templates.renderer.fullscreen.FullscreenWebviewActivity"
        val spots = CollectorRules.RedirectingCloseSpots()
        val link = Target("x", Box(970, 95, 1030, 135), 75, "close_text:TEXT_KEYWORD")
        assertTrue(spots.record(moloco, link))
        assertFalse(spots.record(moloco, link))
        assertTrue(spots.isBlocked(moloco, Target("x", Box(975, 100, 1035, 140), 75, "close_text:TEXT_KEYWORD")))
        // The real X a bit further right is still tried.
        assertFalse(spots.isBlocked(moloco, Target("x", Box(1111, 95, 1171, 135), 85, "close_text:TEXT_KEYWORD")))
        // Another ad activity is not affected.
        assertFalse(spots.isBlocked("com.vungle.ads.internal.ui.VungleActivity", link))
        // Corner templates are never banned.
        val corner = Target("x", Box(970, 95, 1030, 135), 109, "corner_close")
        assertFalse(spots.record(moloco, corner))
        assertFalse(spots.isBlocked(moloco, corner))
        assertFalse(spots.record(null, link))
    }

    @Test
    fun redirectSeenOnceInTheRunIsRemembered() {
        val recent = CollectorRules.RecentRedirects()
        assertFalse(recent.seenThisRun("com.shopback.app"))
        recent.record("com.shopback.app", 1_000L)
        assertFalse(recent.isRecent("com.shopback.app", 1_000L + 90_000L))
        assertTrue(recent.seenThisRun("com.shopback.app"))
    }

    @Test
    fun ahealthSignInSheetTapsTheButtonNotItsHeading() {
        // 2026-12-20 13:05: plant page 簽到 sheet.
        val profile = CollectorProfiles.AHEALTH
        val sheet = Snapshot(1220, 2712, 0L, profile.packageName, null, boxes = listOf(
            box("隨機獎勵", 614, 416, TextSource.NODE), box("簽到", 842, 414, TextSource.NODE),
            box("邀請朋友", 1070, 416, TextSource.NODE),
            box("簽到", 610, 1625, TextSource.NODE), box("連續簽到 4 天即可獲得 40g 的水。", 610, 1722, TextSource.NODE),
            box("簽到", 612, 2253, TextSource.NODE), box("關閉", 610, 2425, TextSource.NODE)
        ))
        val picks = CollectorRules.rewardCandidates(sheet, profile)
        assertFalse(picks.any { it.centerY == 1625 })
        assertTrue(picks.any { it.centerY == 2253 })

        // Two rows of 領取 coins (no 關閉 sheet) keep both rows.
        val rows = Snapshot(1220, 2712, 0L, profile.packageName, null, boxes = listOf(
            box("領取", 610, 1400, TextSource.NODE), box("領取", 610, 2028, TextSource.NODE)
        ))
        assertEquals(2, CollectorRules.rewardCandidates(rows, profile).size)
    }
}
