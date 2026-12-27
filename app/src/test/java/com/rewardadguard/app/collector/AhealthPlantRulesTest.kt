package com.rewardadguard.app.collector

import com.rewardadguard.app.collector.AhealthPlantRules.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The plant screens recorded on the phone on 2026-12-23, one decision each.
 * water_sheet animates and cannot be dumped; it is read off its screenshot.
 */
class AhealthPlantRulesTest {

    private val profile = CollectorProfiles.AHEALTH

    private val screens: Map<String, Snapshot> by lazy {
        val boxes = LinkedHashMap<String, MutableList<TextBox>>()
        var name = ""
        requireNotNull(javaClass.classLoader?.getResource("collector-fixtures/ahealth_plant.txt"))
            .readText().lines().forEach { line ->
                if (line.startsWith("== ")) {
                    name = line.removePrefix("== ")
                    boxes[name] = ArrayList()
                } else if (name.isNotEmpty() && "|" in line) {
                    val (l, t, r, b) = line.substringBefore("|").split(",").map { it.toInt() }
                    boxes.getValue(name) += TextBox(line.substringAfter("|"), Box(l, t, r, b), TextSource.NODE)
                }
            }
        boxes.mapValues { Snapshot(1220, 2712, 0L, profile.packageName, null, boxes = it.value) }
    }

    private fun screen(name: String) = screens.getValue(name)

    private fun Snapshot.relabel(from: String, to: String) =
        copy(boxes = boxes.map { if (it.text == from) it.copy(text = to) else it })

    private fun check(kind: Kind, text: String?, s: Snapshot, baseTaken: Boolean = true) {
        val step = AhealthPlantRules.next(s, baseTaken)
        assertEquals(kind, step?.kind)
        assertEquals(text, step?.target?.text)
    }

    @Test
    fun onlyThePlantCardsOwnButtonIsTheEntry() {
        val welfare = screen("welfare")
        assertEquals(3, welfare.boxes.count { it.text == "領取" })
        assertEquals(2103, AhealthPlantRules.entry(welfare)?.bounds?.centerY)
        assertFalse(AhealthPlantRules.onPlant(welfare))
        assertNull(AhealthPlantRules.entry(welfare.copy(boxes = welfare.boxes.filter { it.text != "培育植物" })))
    }

    @Test
    fun everyPlantScreenIsTheAppsOwnPageAndNoAd() {
        // The ad loop ends on these screens.
        for ((name, s) in screens.filterKeys { it != "welfare" }) {
            assertTrue(name, AhealthPlantRules.onPlant(s))
            assertTrue(name, CollectorRules.hasAppChrome(s, profile))
            assertFalse(name, CollectorRules.looksLikeAd(s, profile))
        }
    }

    @Test
    fun thePageItselfOffersWaterAndSheets() {
        val home = screen("home")
        check(Kind.HOME, null, home)
        assertEquals(5313, AhealthPlantRules.water(home))
        for (label in listOf("明天的獎勵", "簽到", "營養補充品", "收集水", "隨機獎勵", "喝水5次")) {
            assertNotNull(label, AhealthPlantRules.icon(home, label))
        }
        assertNull(AhealthPlantRules.surpriseAmount(home))
        assertEquals("30g", AhealthPlantRules.surpriseAmount(screen("surprise_icon")))
    }

    @Test
    fun waterSheetTakesBaseWaterOnceThenTheAds() {
        val sheet = screen("water_sheet")
        check(Kind.CLAIM_BASE, "獲得 28.14g", sheet, baseTaken = false)
        check(Kind.AD_UNLOCKS, "立即前往", sheet)
        // Greyed below 1g; without its decimal point 0.2g would read 2g.
        check(Kind.AD_UNLOCKS, "立即前往", sheet.relabel("獲得 28.14g", "獲得 0.2g"), baseTaken = false)
        // After the ad the row's button is 收水; the sheet's title says the same.
        val ready = sheet.relabel("立即前往", "收水")
        check(Kind.CLAIM, "收水", ready)
        assertTrue(AhealthPlantRules.next(ready, true)!!.target!!.bounds.centerX > 800)
        check(Kind.LEAVE, null, sheet.relabel("立即前往", "明天可用"))
    }

    @Test
    fun quizAndMealTasksAreLeftToTheUser() {
        val sheet = screen("water_sheet")
        val quizOpen = sheet.copy(boxes = sheet.boxes.map {
            when {
                it.text == "立即前往" -> it.copy(text = "明天可用")
                it.text == "明天可用" && it.bounds.top == 1658 -> it.copy(text = "立即前往")
                else -> it
            }
        })
        check(Kind.LEAVE, null, quizOpen)
    }

    @Test
    fun noticesAreAnsweredBeforeThePageBelow() {
        check(Kind.CLAIM, "關閉", screen("yesterday"))
        check(Kind.CLAIM, "確認", screen("wheel_won"))
        check(Kind.PRESS, "明天領取", screen("surprise"))
        check(Kind.PRESS, "領取隨機禮物", screen("random_gift"))
        val home = screen("home")
        fun over(vararg texts: String) = home.copy(
            boxes = home.boxes + texts.mapIndexed { i, t ->
                TextBox(t, Box(394, 900 + i * 200, 826, 966 + i * 200), TextSource.NODE)
            }
        )
        check(Kind.AD_PAYS, "觀看廣告領水", over("領取獎勵水量", "觀看 30 秒廣告可獲得 100g 水。", "觀看廣告領水"))
        check(Kind.PRESS, "去給你的植物澆水吧", over("已達成第 1 階段目標！", "去給你的植物澆水吧"))
        check(Kind.PRESS, "確認", over("所有目標已達成", "確認"))
        check(Kind.PRESS, "確認", over("明天再回來即可獲得 300g 的水", "確認"))
    }

    @Test
    fun aLabelOfThePageBelowIsNotTheRowsButton() {
        // 2026-12-26 19:40: the sheet lay over 首頁, whose "80 分鐘" is nearer to the row's title.
        val sheet = screen("water_sheet")
        val row = sheet.boxes.first { it.text == "觀看廣告領取水" }.bounds
        val below = TextBox("分鐘", Box(1080, row.top, 1170, row.bottom), TextSource.NODE)
        check(Kind.AD_UNLOCKS, "立即前往", sheet.copy(boxes = listOf(below) + sheet.boxes))
    }

    @Test
    fun checkInPressesTheButtonNotTheIcon() {
        val step = AhealthPlantRules.next(screen("checkin"), true)
        assertEquals(Kind.CLAIM, step?.kind)
        assertEquals(2247, step?.target?.bounds?.centerY)
        check(Kind.LEAVE, null, screen("checked_in"))
    }

    @Test
    fun nutritionUsesWhatIsLeftThenWatchesAdsAndNeverInvites() {
        check(Kind.PRESS, "一般肥料", screen("nutrition"))
        val used = screen("nutrition").relabel("剩下 1 次", "剩下 0 次")
        check(Kind.AD_UNLOCKS, "立即前往", used)
        check(Kind.LEAVE, null, used.relabel("立即前往", "明天可用"))
        // After the ad (2026-12-24): the title at the left says the same as the button.
        val ready = used.relabel("立即前往", "收集營養品")
        check(Kind.CLAIM, "收集營養品", ready)
        assertTrue(AhealthPlantRules.next(ready, true)!!.target!!.bounds.centerX > 800)
        // A label nobody has seen is not "finished".
        assertNull(AhealthPlantRules.next(used.relabel("立即前往", "新的字"), true))
    }

    @Test
    fun wheelSpinsUntilNoTurnIsLeft() {
        check(Kind.AD_UNLOCKS, "觀看廣告即可轉動輪盤", screen("wheel"))
        check(Kind.PRESS, "轉動轉盤並查看獎勵", screen("wheel_ready"))
        check(Kind.LEAVE, null, screen("wheel").relabel("今天還剩 5 次機會", "今天還剩 0 次機會"))
        // Turning: title and button are gone, the page's labels are still there.
        val turning = screen("wheel_ready")
        assertNull(AhealthPlantRules.next(turning.copy(boxes = turning.boxes.filter {
            "轉盤" !in it.text && "機會" !in it.text
        }), true))
    }

    @Test
    fun theLeaveDialogIsClosedByItsX() {
        val home = screen("welfare")
        assertNull(AhealthPlantRules.exitDialogClose(home))
        val dialog = home.copy(boxes = home.boxes + listOf(
            TextBox("今天還能更年輕", Box(430, 866, 790, 932), TextSource.NODE),
            TextBox("離開應用程式", Box(466, 2128, 754, 2194), TextSource.NODE)
        ))
        // Its X was at (185, 679) on 2026-12-24.
        val x = AhealthPlantRules.exitDialogClose(dialog)!!.bounds
        assertTrue("$x", kotlin.math.abs(x.centerX - 185) < 15 && kotlin.math.abs(x.centerY - 679) < 15)
    }

    @Test
    fun dualFacebookSheetIsToldFromOtherSystemScreens() {
        val chooser = "com.miui.xspace.ui.activity.XSpaceResolveActivity"
        assertTrue(CollectorRules.isDualAppChooser("com.miui.securitycore", chooser))
        assertFalse(CollectorRules.isDualAppChooser("com.miui.securitycore", null))
        assertFalse(CollectorRules.isDualAppChooser(profile.packageName, chooser))
    }
}
