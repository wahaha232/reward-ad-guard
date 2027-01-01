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
        val scroll = CollectorProfiles.AHEALTH.tabScrolls["隨機點數"]!!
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

    @Test
    fun `an upload past the daily points cap is refused, not a reward`() {
        val capped = snap(
            hahago, null,
            b("上傳成功", 470, 940, 750, 1010),
            b("今日上傳步數： 18,655", 360, 1080, 860, 1130),
            b("您已達每日可獲得積分上限 3 分", 270, 1225, 950, 1280),
            b("所以無法獲得積分喔", 395, 1295, 825, 1350),
            b("確認", 560, 1480, 660, 1540)
        )
        assertNotNull(CollectorRules.refusalText(capped))
        // A real points upload stays a success.
        val paid = snap(hahago, null, b("上傳成功", 470, 940, 750, 1010), b("獲得積分 1 分", 420, 1080, 800, 1130))
        assertNull(CollectorRules.refusalText(paid))
        assertEquals("上傳成功", CollectorRules.successText(paid, snap(hahago, null)))
    }

    private val milestones = CollectorProfiles.HAHAGO.splitPattern!!

    @Test
    fun `one OCR line of milestones becomes one box each`() {
        val line = b("4k 6k 8k 10k", 250, 1150, 1100, 1215)
        val parts = CollectorRules.splitBox(line, milestones)
        assertEquals(listOf("4k", "6k", "8k", "10k"), parts.map { it.text })
        assertTrue(parts.zipWithNext().all { (a, c) -> a.bounds.centerX < c.bounds.centerX })
        assertTrue(parts.all { it.bounds.top == 1150 && it.bounds.bottom == 1215 })
        assertEquals(listOf("4k", "6k"), CollectorRules.splitBox(b("4K6K", 0, 0, 200, 50), milestones).map { it.text })
    }

    @Test
    fun `the 20 H bubble reads as 20`() {
        assertEquals(listOf("20"), CollectorRules.splitBox(b("20 H", 500, 1400, 720, 1500), milestones).map { it.text })
        assertEquals(listOf("20"), CollectorRules.splitBox(b("20Ⓗ", 500, 1400, 720, 1500), milestones).map { it.text })
    }

    @Test
    fun `row titles, dates and plain lines are left alone`() {
        for (text in listOf("2K步數任務", "獎勵：哈幣20點", "2026-12-08", "今日上傳步數：9,977 步", "12 / 7分", "2k")) {
            val box = b(text, 300, 1500, 900, 1560)
            assertEquals(text, listOf(box), CollectorRules.splitBox(box, milestones))
        }
    }

    @Test
    fun `the merged home milestones become reward candidates`() {
        val home = snap(
            hahago, null,
            b("2k", 120, 1150, 200, 1215),
            b("4k 6k 8k 10k", 250, 1150, 1100, 1215),
            b("首頁", 90, 2450, 190, 2510), b("365", 280, 2450, 380, 2510), b("個人", 1030, 2450, 1130, 2510)
        )
        val texts = CollectorRules.eligibleRewards(home, CollectorProfiles.HAHAGO).map { it.text }.toList()
        assertTrue(texts.toString(), texts.containsAll(listOf("4k", "6k", "8k", "10k")))
    }

    @Test
    fun `the make-up page taps 領取, never the K icons or 一鍵領取`() {
        val page = snap(
            hahago, null,
            b("點數紀錄", 50, 260, 400, 350),
            b("補領", 190, 520, 300, 580), b("收入", 560, 520, 660, 580), b("支出", 920, 520, 1030, 580),
            b("一鍵領取", 800, 820, 1080, 900),
            b("2K", 130, 1590, 230, 1690), b("2K步數任務", 310, 1560, 560, 1610),
            b("獎勵：哈幣20點", 310, 1620, 600, 1670), b("狀態：待領取", 310, 1670, 550, 1720),
            b("領取", 960, 1610, 1050, 1670),
            b("4K", 130, 1860, 230, 1960), b("4K步數任務", 310, 1830, 560, 1880),
            b("領取", 960, 1880, 1050, 1940)
        )
        val profile = CollectorProfiles.HAHAGO
        assertTrue(CollectorRules.onSubPage(page, profile))
        val picks = CollectorRules.eligibleRewards(page, profile).toList()
        assertEquals(listOf("領取", "領取"), picks.map { it.text })
        assertEquals(listOf("首頁", "補領"), profile.tabPaths["補領"])
        assertTrue("補領" in profile.collectionTabs)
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

    private fun survey(vararg extra: TextBox) = snap(
        CashzineRules.PACKAGE, gmsAd,
        b("由 Google 技術提供", 160, 50, 530, 120),
        b("回答問題以獲得獎勵", 50, 170, 480, 240),
        b("您最近看過下列哪些保險供應商的線上影片廣告？", 50, 290, 1100, 360),
        b("以上皆非", 160, 960, 330, 1030),
        b("完成", 1020, 1160, 1100, 1220),
        *extra
    )

    @Test
    fun `the Google survey ad is recognised and its skip found`() {
        assertTrue(CollectorRules.isAdSurvey(survey()))
        assertNull("no skip button on the question itself", CollectorRules.findSurveySkip(survey()))
        val withSkip = survey(b("略過", 700, 1500, 820, 1570), b("繼續作答", 300, 1500, 560, 1570))
        assertEquals("略過", CollectorRules.findSurveySkip(withSkip)?.text)
        // The survey's answers are never picked.
        assertNull(CollectorRules.findSurveySkip(wheel("0")))
        assertFalse(CollectorRules.isAdSurvey(wheel("0")))
    }

    @Test
    fun `the Invite page counts while the panel hides its Invitation tab`() {
        val home = "com.novelah.page.home.HomeActivity"
        // 12:10 screenshot: panel over the top left, only "Offer" readable.
        val covered = snap(
            CashzineRules.PACKAGE, home,
            b("Offer", 700, 160, 820, 230), b("+60", 1080, 160, 1170, 230),
            b("Each of your new friend invitation", 100, 330, 1120, 400),
            b("Click to Invite", 440, 720, 780, 790),
            b("My Invitation Code: 68521362", 190, 860, 820, 920),
            b("Home", 70, 2500, 175, 2560), b("Invite", 555, 2500, 665, 2560)
        )
        assertTrue(CashzineRules.onInvitePage(covered))
        // Home alone, without Offer at the top, is not the Invite page.
        val homePage = snap(CashzineRules.PACKAGE, home, b("Home", 70, 2500, 175, 2560), b("Click to Invite", 440, 1720, 780, 1790))
        assertFalse(CashzineRules.onInvitePage(homePage))
    }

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
