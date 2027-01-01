package com.rewardadguard.app.collector

/**
 * AHEALTH's layout since 2027-01-01: a floating tab bar (首頁 / 我的健康 / 獎勵 /
 * 禮物商店) lies over the page, the 步行 page is gone (its coins are the 隨機點數
 * strip on 首頁), and 福利 became 獎勵.
 *
 * The node tree keeps the buttons hidden behind the bar: that day 領取 at y=2314
 * was tapped 15 times, switched tabs instead, and was counted as a reward.
 */
object AhealthHomeRules {

    /** The coins per 500 steps, on 首頁. */
    const val STEP_TAB = "隨機點數"
    const val REWARD_TAB = "獎勵"

    private val BAR_TABS = listOf("首頁", "我的健康", "健康年齡", "福利", "獎勵", "禮物商店")
    private val TEAM_WALK = Regex("領取\\d+項獎勵")

    private fun loose(box: TextBox): String = TextMatch.normalizeLoose(box.text)

    private fun barBoxes(s: Snapshot): List<TextBox> {
        val labels = s.boxes.filter { it.bounds.centerY > s.height * 0.82 && loose(it) in BAR_TABS }
        val lowest = labels.maxOfOrNull { it.bounds.centerY } ?: return emptyList()
        val row = labels.filter { lowest - it.bounds.centerY < s.height * 0.04 }
        return if (row.map(::loose).distinct().size >= 2) row else emptyList()
    }

    /** Top edge of the floating tab bar, or null when none is on screen. */
    fun barTop(s: Snapshot): Int? =
        barBoxes(s).minOfOrNull { it.bounds.centerY }?.let { it - (s.height * 0.05).toInt() }

    /** [label]'s own button in the tab bar; the page repeats words like 獎勵. */
    fun barTab(s: Snapshot, label: String): TextBox? = barBoxes(s).firstOrNull { loose(it) == label }

    fun isBarTab(label: String): Boolean = label in BAR_TABS

    fun covered(s: Snapshot, bounds: Box): Boolean = barTop(s)?.let { bounds.centerY >= it } ?: false

    /** 「已找到第一個隱藏點！」: its 領取 pays (8 points, 2027-01-01) and lies over the tab bar. */
    fun foundSheet(s: Snapshot): Boolean = s.looseText.let { "已找到" in it && "隱藏點" in it }

    /** 「下一個隱藏點的線索」: pays nothing, its buttons lead to logging a meal. */
    fun clueSheet(s: Snapshot): Boolean = s.looseText.let { "隱藏點的線索" in it && "前往下一個地點" in it }

    /** Whether the collector may tap [target] while it works on [tab]. */
    fun allowed(target: Target, s: Snapshot, tab: String): Boolean {
        if (clueSheet(s)) return false
        if (foundSheet(s)) {
            return kotlin.math.abs(target.centerX - s.width / 2) < s.width / 10 && target.centerY > s.height * 0.6
        }
        if (covered(s, target.bounds)) return false
        return when (tab) {
            STEP_TAB -> {
                val title = stepTitle(s) ?: return false
                target.centerY - title.bounds.centerY in 0..(s.height * STEP_CARD_BOTTOM).toInt()
            }
            // The other 領取 on 獎勵 open games, invitations and the plant.
            REWARD_TAB -> TEAM_WALK.containsMatchIn(TextMatch.normalizeLoose(target.text))
            else -> true
        }
    }

    private fun stepTitle(s: Snapshot): TextBox? =
        s.boxes.firstOrNull { loose(it).let { t -> "每走500步" in t && "獎勵點數" in t } }

    /** The whole 隨機點數 strip, buttons included, is above the tab bar. */
    fun stepStripReady(s: Snapshot): Boolean {
        val title = stepTitle(s) ?: return false
        val bottom = title.bounds.centerY + (s.height * STEP_CARD_BOTTOM).toInt()
        return title.bounds.centerY > s.height * 0.08 && bottom < (barTop(s) ?: (s.height * 0.85).toInt())
    }

    /** Height (share of the screen) at which [tab]'s strip is slid sideways, when it is in view. */
    fun stripAt(s: Snapshot, tab: String): Double? {
        val y = when (tab) {
            STEP_TAB -> stepTitle(s)?.let { it.bounds.centerY + s.height * 0.075 }
            "首頁" -> s.boxes.firstOrNull { "分鐘可賺點數" in loose(it) }?.let { it.bounds.centerY + s.height * 0.05 }
            else -> null
        } ?: return null
        return (y / s.height).takeIf { y < (barTop(s) ?: s.height) }
    }

    /** From the 「每走 500 步…」 line to the lower edge of the cards under it. */
    private const val STEP_CARD_BOTTOM = 0.13
}
