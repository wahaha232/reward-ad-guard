package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * HAHAGO 365 > 全民365 (2026-12-07): the weekly 活動 shows a green 「參加」
 * until joined, and 個人 > 任務 rewards cannot be claimed before that.
 * Synthetic screens in the phone's 1220x2712 frame (no real screenshots in
 * this public repo).
 */
class HahagoJoinTest {

    private val profile = CollectorProfiles.HAHAGO

    private fun screen(vararg boxes: TextBox) = Snapshot(
        width = 1220,
        height = 2712,
        capturedAt = 0L,
        foregroundPackage = profile.packageName,
        foregroundActivity = null,
        boxes = boxes.toList()
    )

    private fun node(text: String, box: Box) = TextBox(text, box, TextSource.NODE)

    private val tabBar = arrayOf(
        node("首頁", Box(90, 2480, 190, 2540)),
        node("365", Box(280, 2480, 380, 2540)),
        node("個人", Box(1030, 2480, 1130, 2540))
    )

    @Test
    fun `join button on 365 is found and is not a reward`() {
        val s = screen(
            node("每日 2000 步賺積分 | 累積 7 分", Box(120, 630, 1100, 700)),
            node("活動統計期間", Box(460, 1640, 760, 1700)),
            node("2026/12/07 00:15 ~ 2026/12/13 23:45", Box(190, 1730, 1030, 1800)),
            node("參加", Box(355, 1825, 865, 1945)),
            *tabBar
        )
        val join = CollectorRules.findJoinButton(s, profile, "365")
        assertNotNull(join)
        assertEquals("參加", join!!.text)
        assertTrue(join.centerY in 1825..1945)
        // Never a reward candidate: joining must not be counted.
        assertTrue(CollectorRules.rewardCandidates(s, profile).none { it.text == "參加" })
    }

    @Test
    fun `no join button once joined or on other tabs`() {
        val joined = screen(
            node("活動統計期間", Box(460, 1640, 760, 1700)),
            node("已參加", Box(355, 1825, 865, 1945)),
            node("上傳步數", Box(355, 2000, 865, 2100)),
            *tabBar
        )
        assertNull(CollectorRules.findJoinButton(joined, profile, "365"))

        val other = screen(node("參加", Box(355, 1825, 865, 1945)), *tabBar)
        assertNull(CollectorRules.findJoinButton(other, profile, "任務"))
        assertNull(CollectorRules.findJoinButton(other, profile, "首頁"))
    }

    @Test
    fun `descriptive text containing 參加 is not a join button`() {
        val s = screen(
            node("參加活動即可抽 50 元現金券", Box(120, 1500, 1100, 1560)),
            *tabBar
        )
        assertNull(CollectorRules.findJoinButton(s, profile, "365"))
    }

    @Test
    fun `join confirm sheet answer is found`() {
        val s = screen(
            node("確定要參加本週活動嗎？", Box(200, 1200, 1020, 1270)),
            node("取消", Box(200, 1400, 560, 1480)),
            node("確定", Box(660, 1400, 1020, 1480))
        )
        assertEquals("確定", CollectorRules.findJoinConfirm(s)?.text)
    }

    @Test
    fun `only HAHAGO 365 has a join button`() {
        assertEquals(listOf("365"), profile.joinTerms.keys.toList())
        CollectorProfiles.builtIn.filter { it.key != "hahago" }.forEach {
            assertTrue(it.key, it.joinTerms.isEmpty())
        }
    }
}
