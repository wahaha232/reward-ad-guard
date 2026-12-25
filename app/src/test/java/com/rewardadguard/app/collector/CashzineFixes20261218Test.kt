package com.rewardadguard.app.collector

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CASHZINE 2026-12-18 (run_20261218_092650), screen text as on the phone
 * (portrait 1220x2712).
 */
class CashzineFixes20261218Test {

    private fun snap(vararg boxes: TextBox, activity: String = "com.google.android.gms.ads.AdActivity") = Snapshot(
        width = 1220, height = 2712, capturedAt = 0L,
        foregroundPackage = "com.sky.sea.cashzine",
        foregroundActivity = activity,
        boxes = boxes.toList()
    )

    private fun ocr(text: String, l: Int, t: Int, r: Int, b: Int) = TextBox(text, Box(l, t, r, b), TextSource.OCR)

    /** AdMob install card: 紅果短劇 / Google Play / 繼續觀看 (opened Play 7 times). */
    @Test
    fun installCardButtonIsNotANextAd() {
        val s = snap(
            ocr("紅果短劇", 270, 2475, 460, 2520),
            ocr("Google Play", 330, 2530, 500, 2580),
            ocr("繼續觀看", 870, 2490, 1065, 2550)
        )
        assertTrue(CollectorRules.isNextAdLabel("繼續觀看"))
        assertTrue(CollectorRules.findNextTargets(s, CollectorProfiles.CASHZINE, emptyList()).isEmpty())
    }

    @Test
    fun plainContinueWatchingIsStillANextAd() {
        val s = snap(ocr("繼續觀看", 870, 2490, 1065, 2550))
        assertFalse(CollectorRules.findNextTargets(s, CollectorProfiles.CASHZINE, emptyList()).isEmpty())
    }

    /** The guard's floating panel covered the "Awarded" ribbon. */
    @Test
    fun awardedDialogWithoutItsRibbonIsRecognised() {
        val s = snap(
            ocr("Invitation", 420, 170, 640, 230),
            ocr("Offer", 700, 170, 820, 230),
            ocr("+ 200 coins", 430, 760, 800, 830),
            ocr("Note: Go to the event page and", 290, 930, 930, 980),
            ocr("participate in other events to earn coins !", 190, 985, 1030, 1035),
            ocr("OK", 590, 1135, 640, 1190),
            ocr("My balance:80990Coins", 330, 1300, 900, 1360),
            activity = "com.novelah.page.home.HomeActivity"
        )
        assertTrue(CashzineRules.awarded(s))
    }

    /** 2026-12-25 00:33 and 00:38: ribbon covered again, an ad offer and no OK. */
    @Test
    fun awardedDialogWithAnAdOfferIsRecognisedWithoutItsRibbon() {
        for (offer in listOf("Win double rewards", "Watch videos + 7 coins", "Win 51 coins")) {
            val s = snap(
                ocr("+ 16 coins", 460, 870, 760, 940),
                ocr(offer, 380, 1050, 850, 1115),
                ocr("My balance:12345Coins", 320, 1190, 900, 1250),
                activity = "com.novelah.page.home.HomeActivity"
            )
            assertTrue(offer, CashzineRules.awarded(s))
            assertTrue(offer, CashzineRules.extraAdOffer(s) != null)
        }
        // The +60 sheet with its title covered has no amount of its own.
        assertFalse(CashzineRules.awarded(snap(
            ocr("Watch videos + 60 coins", 330, 1200, 900, 1260),
            ocr("My balance:10790Coins", 330, 1300, 900, 1360)
        )))
    }

    @Test
    fun floatingVideoIsMovedOnlyWhenItIsAtTheTop() {
        // BITWALK 2026-12-26: parked half off the right edge, over the X at (1129, 222).
        val drag = CollectorRules.floatingVideoDrag(Box(1110, 155, 1800, 555), 1220, 2712)!!
        assertTrue("$drag", drag.first in 1110..1219 && drag.second in 155..555 && drag.third > 1200)
        assertTrue(CollectorRules.floatingVideoDrag(Box(500, 1700, 1200, 2100), 1220, 2712) == null)
    }

    @Test
    fun watchVideosDialogIsNotAnAwardedDialog() {
        val s = snap(
            ocr("Watch videos to get rewards", 300, 900, 920, 960),
            ocr("Watch videos + 60 coins", 330, 1200, 900, 1260),
            ocr("My balance:10790Coins", 330, 1300, 900, 1360),
            activity = "com.novelah.page.home.HomeActivity"
        )
        assertFalse(CashzineRules.awarded(s))
    }
}

class RecentRedirectsTest {
    @Test
    fun sameAppBackWithinWindowIsTheAd() {
        val r = CollectorRules.RecentRedirects()
        r.record("com.shopee.tw", 1_000L)
        assertTrue(r.isRecent("com.shopee.tw", 15_000L))
        assertFalse(r.isRecent("com.shopee.tw", 1_000L + CollectorRules.RECENT_REDIRECT_WINDOW_MILLIS + 1))
        assertFalse(r.isRecent("com.android.chrome", 2_000L))
    }
}
