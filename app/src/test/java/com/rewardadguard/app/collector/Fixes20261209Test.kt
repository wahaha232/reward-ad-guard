package com.rewardadguard.app.collector

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixes from the 2026-12-07 ~ 12-09 run analysis (1220x2712 screens). */
class Fixes20261209Test {

    @After
    fun clear() {
        FloatingControls.bounds = null
    }

    private fun b(text: String, l: Int, t: Int, r: Int, bt: Int, source: TextSource = TextSource.OCR) =
        TextBox(text, Box(l, t, r, bt), source)

    private fun snap(pkg: String, activity: String?, vararg boxes: TextBox) = Snapshot(
        width = 1220, height = 2712, capturedAt = 0L,
        foregroundPackage = pkg, foregroundActivity = activity,
        boxes = boxes.toList(), disabled = emptyList()
    )

    // ---------------------------------------------------- AHEALTH 步行 strip

    private fun touchesPanel(p: ScrollPlanner.Path): Boolean =
        FloatingControls.covers(p.x1, p.y1) || FloatingControls.covers(p.x2, p.y2)

    @Test
    fun `the 12-08 panel spot no longer blocks the sideways swipe`() {
        // Panel as on the 12-08 13:29 screenshot: left edge, y 877..1258.
        val panel = Box(100, 877, 345, 1258)
        FloatingControls.bounds = panel
        // The old fixed path (1037,976)->(183,976) ended on it.
        assertTrue(FloatingControls.covers(183, 976))
        val path = ScrollPlanner.horizontal(1220, 2712, 0.36, panel)
        assertNotNull(path)
        assertFalse(touchesPanel(path!!))
        assertTrue("moves the content left", path.x1 > path.x2)
        assertTrue("long enough", path.x1 - path.x2 >= 366)
    }

    @Test
    fun `no panel keeps the old path`() {
        val path = ScrollPlanner.horizontal(1220, 2712, 0.36, null)!!
        assertEquals(ScrollPlanner.Path(1037, 976, 183, 976), path)
    }

    @Test
    fun `a panel across the whole row moves the swipe to another height`() {
        val panel = Box(0, 930, 1220, 1020)
        FloatingControls.bounds = panel
        val path = ScrollPlanner.horizontal(1220, 2712, 0.36, panel)!!
        assertFalse(touchesPanel(path))
    }

    @Test
    fun `the vertical swipe steps aside from a panel on its column`() {
        val panel = Box(780, 1200, 900, 1500)
        FloatingControls.bounds = panel
        val path = ScrollPlanner.vertical(1220, 2712, panel)!!
        assertFalse(touchesPanel(path))
        assertTrue(path.y1 > path.y2)
    }

    @Test
    fun `the step strip is scrolled far enough for 20000 steps`() {
        val scroll = CollectorProfiles.AHEALTH.tabScrolls["步行"]!!
        assertTrue(scroll.horizontal)
        assertTrue(scroll.pages >= 20)
    }

    // ------------------------------------------------------- overlay package

    @Test
    fun `the HyperOS sound window is a system package for the run`() {
        assertTrue(CollectorRules.isSystemPackage("com.miui.misound"))
    }

    // ------------------------------------------------------------ HAHAGO

    private val hahago = "com.gimmatek.hahago.aha"

    @Test
    fun `the upload question is not a claim`() {
        val question = snap(
            hahago, null,
            b("上傳步數賺積分", 300, 760, 920, 840),
            b("您今日累計步數為 18,367 步", 220, 1560, 1000, 1620),
            b("是否確認上傳？", 400, 1640, 820, 1700),
            b("稍候再試", 300, 1820, 520, 1880),
            b("上傳步數", 720, 1820, 940, 1880)
        )
        assertTrue(CollectorRules.isClaimQuestion(question))
        val page = snap(hahago, null, b("今天還沒上傳步數喔！", 480, 2140, 1080, 2210))
        assertFalse(CollectorRules.isClaimQuestion(page))
    }

    @Test
    fun `a new sign-in success line proves the claim`() {
        val before = snap(hahago, null, b("每日簽到", 300, 2230, 560, 2300), b("簽到", 880, 2450, 1040, 2520))
        val after = snap(
            hahago, null,
            b("每日簽到", 300, 2230, 560, 2300),
            b("簽到成功", 470, 1230, 750, 1310),
            b("確認", 560, 1400, 660, 1460)
        )
        assertEquals("簽到成功", CollectorRules.successText(after, before))
        // Already on screen before the tap: not this tap's proof.
        assertNull(CollectorRules.successText(after, after))
    }

    // ---------------------------------------------------------- CASHZINE

    private val gmsAd = "com.google.android.gms.ads.AdActivity"

    private fun wheel(doubling: String) = snap(
        CashzineRules.PACKAGE, gmsAd,
        b("Spinning Wheel", 380, 160, 840, 230),
        b("TataLand", 350, 330, 530, 390),
        b("Remaining Chances: 4", 380, 870, 840, 930),
        b("Remaining Chances for Doubling: $doubling", 250, 930, 970, 990),
        b("GO", 570, 1600, 650, 1660)
    )

    @Test
    fun `doubling chances are read off the wheel`() {
        assertEquals(0, CashzineRules.doublingChances(wheel("0")))
        assertEquals(2, CashzineRules.doublingChances(wheel("2")))
        assertEquals(4, CashzineRules.remainingChances(wheel("0")))
        assertNull(CashzineRules.doublingChances(snap(CashzineRules.PACKAGE, null, b("GO", 570, 1600, 650, 1660))))
    }

    @Test
    fun `the wheel is Cashzine's own screen even with a stale ad activity`() {
        val s = wheel("0")
        assertFalse(CashzineRules.isOwnPage(s.foregroundPackage, s.foregroundActivity))
        assertTrue(CashzineRules.isOwnScreen(s))
    }

    @Test
    fun `a real ad page is not taken for Cashzine's own screen`() {
        val ad = snap(CashzineRules.PACKAGE, gmsAd, b("Install", 500, 2200, 720, 2280), b("Ad", 20, 2600, 80, 2650))
        assertFalse(CashzineRules.isOwnScreen(ad))
        val other = wheel("0").copy(foregroundPackage = "com.android.vending")
        assertFalse(CashzineRules.isOwnScreen(other))
    }
}
