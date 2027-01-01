package com.rewardadguard.app.collector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** AHEALTH's new layout, positions from the run of 2027-01-01 13:44. */
class AhealthHomeRulesTest {

    private val profile = CollectorProfiles.AHEALTH

    private fun box(text: String, x: Int, y: Int) =
        TextBox(text, Box(x - 70, y - 30, x + 70, y + 30), TextSource.NODE)

    private val bar = listOf("首頁" to 197, "我的健康" to 472, "獎勵" to 747, "禮物商店" to 1022)
        .map { (t, x) -> box(t, x, 2366) }

    private fun screen(vararg boxes: TextBox) =
        Snapshot(1220, 2712, 0L, profile.packageName, null, boxes = boxes.toList() + bar)

    private fun taps(s: Snapshot, tab: String) =
        CollectorRules.eligibleRewards(s, profile, allowed = { t, screen -> AhealthHomeRules.allowed(t, screen, tab) })
            .map { it.centerX to it.centerY }.toList()

    private val top = screen(
        box("每 20 分鐘可賺點數", 550, 614), box("領取", 222, 735), box("隨機點數", 141, 1968),
        box("每走 500 步可得獎勵點數", 330, 2038), box("500步", 700, 2180), box("領取", 326, 2314), box("領取", 758, 2314)
    )
    private val scrolled = screen(
        box("每走 500 步可得獎勵點數", 330, 953), box("500步", 700, 1095),
        box("領取", 326, 1229), box("領取", 758, 1229), box("領取", 600, 1900), box("睡眠", 230, 2310)
    )

    @Test
    fun `a button behind the tab bar is never tapped`() {
        assertEquals(listOf(222 to 735), taps(top, "首頁"))
        assertTrue(AhealthHomeRules.covered(scrolled, box("睡眠", 230, 2310).bounds))
    }

    @Test
    fun `the step strip opens once it is clear and offers only its own coins`() {
        assertFalse(AhealthHomeRules.stepStripReady(top))
        assertTrue(AhealthHomeRules.stepStripReady(scrolled))
        assertEquals(listOf(326 to 1229, 758 to 1229), taps(scrolled, AhealthHomeRules.STEP_TAB))
        assertEquals(emptyList<Pair<Int, Int>>(), taps(top, AhealthHomeRules.STEP_TAB))
    }

    @Test
    fun `strips are slid at their own height`() {
        assertEquals(750, (AhealthHomeRules.stripAt(top, "首頁")!! * 2712).toInt(), 5)
        assertEquals(1156, (AhealthHomeRules.stripAt(scrolled, AhealthHomeRules.STEP_TAB)!! * 2712).toInt(), 5)
        assertNull(AhealthHomeRules.stripAt(scrolled, "睡眠"))
    }

    private fun assertEquals(expected: Int, actual: Int, slack: Int) =
        assertTrue("$actual is not near $expected", kotlin.math.abs(expected - actual) <= slack)

    @Test
    fun `獎勵 takes only the team walk`() {
        val rewards = screen(box("領取 1 項獎勵", 610, 1474), box("領取", 200, 2100))
        assertEquals(listOf(610 to 1474), taps(rewards, AhealthHomeRules.REWARD_TAB))
        assertNotNull(AhealthHomeRules.barTab(rewards, "獎勵"))
        assertNull(AhealthHomeRules.barTab(rewards, "福利"))
    }

    @Test
    fun `the first hidden point is claimed and the clue sheet is left alone`() {
        val found = top.copy(boxes = top.boxes + box("已找到第一個隱藏點！", 610, 1900) + box("領取", 646, 2397))
        assertEquals(listOf(646 to 2397), taps(found, "首頁"))
        val clue = top.copy(boxes = top.boxes + box("8p 已領取!", 610, 1560) + box("下一個隱藏點的線索", 610, 1730) +
            box("飲食, 記錄 1 餐並領取點數", 610, 2116) + box("前往下一個地點", 610, 2400))
        assertTrue(AhealthHomeRules.clueSheet(clue))
        assertFalse(AhealthHomeRules.foundSheet(clue))
        assertEquals(emptyList<Pair<Int, Int>>(), taps(clue, "首頁"))
    }

    @Test
    fun `the old tab bar still counts as one`() {
        val old = Snapshot(1220, 2712, 0L, profile.packageName, null, boxes =
            listOf("首頁", "健康年齡", "福利", "禮物商店").mapIndexed { i, t -> box(t, 230 + i * 250, 2510) })
        assertEquals(2510 - 135, AhealthHomeRules.barTop(old))
        assertNotNull(AhealthHomeRules.barTab(old, "福利"))
    }
}
