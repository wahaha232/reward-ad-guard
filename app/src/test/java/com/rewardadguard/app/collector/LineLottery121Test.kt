package com.rewardadguard.app.collector

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * LINE 散步趣 1.21.0 (2026-12-14 16:13): the 抽抽樂 sheet was open but never
 * recognised, and the "抽抽樂" printed on its BIG prize box was re-tapped as
 * if it were the home page's entry.
 */
class LineLottery121Test {

    private fun box(text: String, x: Int, y: Int) =
        TextBox(text, Box(x - 80, y - 25, x + 80, y + 25), TextSource.OCR)

    private fun snap(vararg boxes: TextBox) =
        Snapshot(1220, 2712, 0L, "com.linecorp.LGWKTW", null, boxes = boxes.toList())

    private val sheet = snap(
        box("抽抽樂 ⊗", 610, 385),
        box("查看獎項一覽", 210, 530),
        box("BIG", 365, 1000),
        box("抽抽樂", 356, 1074),
        box("抽抽樂", 862, 1027),
        box("50張", 430, 1255),
        box("抽1次", 380, 1312),
        box("5張", 900, 1195),
        box("抽1次", 900, 1250),
        box("免費抽1次", 925, 1402),
        box("Lords Mobile", 610, 1895),
        box("安裝", 610, 2045),
        box("集點", 152, 2530)
    )

    private val home = snap(
        box("獲得金幣", 650, 895),
        box("賓果", 200, 1224),
        box("抽抽樂", 475, 1224),
        box("糖果", 750, 1224),
        box("任務", 1025, 1224),
        box("集點", 152, 2530)
    )

    @Test
    fun theNewSheetIsRecognised() {
        assertNotNull(LineWalkRules.lotterySheet(sheet))
    }

    @Test
    fun aMisreadTitleStillLeavesTheSheetRecognised() {
        val noTitle = snap(*sheet.boxes.filterNot { it.bounds.centerY < 500 }.toTypedArray())
        assertNotNull(LineWalkRules.lotterySheet(noTitle))
    }

    @Test
    fun thePrizeBoxLabelIsNotTheHomeEntry() {
        assertNull(LineWalkRules.lotteryEntry(sheet))
    }

    @Test
    fun theHomeEntryIsStillFoundAndHomeIsNoSheet() {
        assertNotNull(LineWalkRules.lotteryEntry(home))
        assertNull(LineWalkRules.lotterySheet(home))
    }
}
