package com.rewardadguard.app.collector

/**
 * AHEALTH 福利 > 培育植物 (user, 2026-12-23): collect the water, water the plant
 * and take every reward on the way, all reset at midnight. [next] reads one
 * screen and says what to do on it; the engine only taps and watches ads.
 *
 * The node tree keeps the plant page's own labels under an open sheet, so the
 * sheets are always checked before the page itself.
 */
object AhealthPlantRules {

    /** Any of these proves the plant page or one of its sheets. */
    val MARKERS = listOf(
        "目前飲水量", "獲取額外水分", "收集營養品", "轉動轉盤", "轉動輪盤", "連續簽到",
        "觀看廣告領水", "領取隨機禮物", "請選擇要收到的禮物", "所有目標已達成",
        "達成今天的澆水目標", "給你的植物澆水", "明天再回來即可獲得"
    )

    enum class Kind {
        /** Closes or answers a sheet; pays nothing. */
        PRESS,
        /** The press brings the reward in. */
        CLAIM,
        /** The base water; it refills all the time, so once per run. */
        CLAIM_BASE,
        /** An ad after which the reward is in ([Kind.CLAIM] is not needed). */
        AD_PAYS,
        /** An ad that only unlocks a claim button. */
        AD_UNLOCKS,
        /** Nothing left on this sheet: Back. */
        LEAVE,
        /** The plant page with no sheet over it. */
        HOME
    }

    data class Step(val kind: Kind, val target: TextBox? = null)

    fun onPlant(s: Snapshot): Boolean = MARKERS.any { it in s.looseText }

    fun next(s: Snapshot, baseTaken: Boolean): Step? {
        val text = s.looseText
        fun has(value: String) = value in text
        fun press(kind: Kind, label: String) = exact(s, label)?.let { Step(kind, it) }

        // Reward and notice sheets first: they cover everything else.
        if (PAID_NOTICE.containsMatchIn(text)) press(Kind.CLAIM, "確認")?.let { return it }
        if (has("所有目標已達成") || has("明天再回來即可獲得")) press(Kind.PRESS, "確認")?.let { return it }
        if (YESTERDAY_WATER.containsMatchIn(text)) press(Kind.CLAIM, "關閉")?.let { return it }
        // 30g now or 300g tomorrow: the run comes back every day.
        if (has("請選擇要收到的禮物")) return press(Kind.PRESS, "明天領取")
        press(Kind.AD_PAYS, "觀看廣告領水")?.let { return it }
        press(Kind.PRESS, "領取隨機禮物")?.let { return it }
        press(Kind.PRESS, "去給你的植物澆水吧")?.let { return it }

        press(Kind.PRESS, "轉動轉盤並查看獎勵")?.let { return it }
        exact(s, "觀看廣告即可轉動輪盤")?.let { button ->
            return if (SPINS_LEFT.find(text)?.groupValues?.get(1) == "0") Step(Kind.LEAVE) else Step(Kind.AD_UNLOCKS, button)
        }
        if (has("今天還剩0次機會")) return Step(Kind.LEAVE)

        if (has("連續簽到")) {
            if (has("簽到成功")) return Step(Kind.LEAVE)
            // Icon label, title and button all read 簽到; the button is lowest.
            return s.boxes.filter { loose(it) == "簽到" && it.bounds.centerY > s.height * 0.7 }
                .maxByOrNull { it.bounds.centerY }?.let { Step(Kind.CLAIM, it) }
        }

        if (has("收集營養品")) {
            fertilizer(s)?.let { return Step(Kind.PRESS, it) }
            return adRow(s, "觀看30秒廣告")
        }

        if (has("獲取額外水分")) {
            // The sheet's title reads 收水 too, at the left.
            s.boxes.firstOrNull { loose(it) == "收水" && it.bounds.centerX > s.width * RIGHT_SIDE }
                ?.let { return Step(Kind.CLAIM, it) }
            if (!baseTaken) {
                s.boxes.firstOrNull { box ->
                    (BASE_WATER.matchEntire(TextMatch.normalize(box.text))?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0) >= 1.0
                }?.let { return Step(Kind.CLAIM_BASE, it) }
            }
            return adRow(s, "觀看廣告領取水")
        }

        // The turning wheel hides its own button: only its segments tell it from the page.
        if (has("優質補充品")) return null
        return if (has("目前飲水量") && has("喝水5次")) Step(Kind.HOME) else null
    }

    /** Water in grams on the plant page, or null when it cannot be read. */
    fun water(s: Snapshot): Int? =
        WATER.find(s.looseText)?.groupValues?.get(1)?.toIntOrNull()

    /** The counters on screen ("(3/10)", "剩下 1 次"): they move when a step worked. */
    fun progress(s: Snapshot): String = PROGRESS.findAll(s.text).joinToString { it.value }

    /** A label on the plant page itself; the topmost, as sheets repeat some below. */
    fun icon(s: Snapshot, label: String): TextBox? =
        s.boxes.filter { loose(it) == label }.minByOrNull { it.bounds.centerY }

    /**
     * The X of AHEALTH's leave dialog (今天還能更年輕 … 離開應用程式), which Back on
     * a tab opens. The X has no text: it is up and left of the title.
     */
    fun exitDialogClose(s: Snapshot): TextBox? {
        if ("離開應用程式" !in s.looseText) return null
        val title = s.boxes.firstOrNull { loose(it) == "今天還能更年輕" } ?: return null
        val x = (s.width * 0.152).toInt()
        val y = title.bounds.centerY - (s.height * 0.08).toInt()
        return TextBox("X", Box(x - 20, y - 20, x + 20, y + 20), title.source)
    }

    /** The amount on the 驚喜獎勵 icon ("30g" = choose a gift, "300g" = chosen). */
    fun surpriseAmount(s: Snapshot): String? {
        val icon = icon(s, "驚喜獎勵") ?: return null
        return s.boxes.filter {
            GRAMS.matches(loose(it)) && it.bounds.centerX < s.width * 0.25 &&
                it.bounds.centerY < icon.bounds.centerY && icon.bounds.centerY - it.bounds.centerY < s.height * 0.13
        }.maxByOrNull { it.bounds.centerY }?.let(::loose)
    }

    /**
     * 培育植物's own 領取 on the 福利 page. The cards above it (邊玩邊賺,
     * 好友邀請接力) have one too, which open games and invitations.
     */
    fun entry(s: Snapshot): TextBox? {
        val title = s.boxes.firstOrNull { loose(it) == "培育植物" } ?: return null
        return s.boxes.filter {
            loose(it) == "領取" && it.bounds.top > title.bounds.bottom &&
                it.bounds.centerY - title.bounds.centerY < s.height * 0.2
        }.minByOrNull { it.bounds.centerY }
    }

    /**
     * The ad task's row: 立即前往 starts the ad, 明天可用 means used up, and a
     * claim label follows the ad (收水, 收集營養品). Null for any other label:
     * an unknown one is not "finished".
     */
    private fun adRow(s: Snapshot, title: String): Step? {
        val row = s.boxes.firstOrNull { loose(it) == title } ?: return null
        val button = s.boxes.filter {
            it.bounds.centerX > s.width * RIGHT_SIDE &&
                kotlin.math.abs(it.bounds.centerY - row.bounds.centerY) < s.height * 0.04 &&
                // The sheet can lie over 首頁, whose labels stay in the node tree
                // ("80 分鐘" sat nearer to the row than its button, 2026-12-26).
                loose(it) in ROW_LABELS
        }.minByOrNull { kotlin.math.abs(it.bounds.centerY - row.bounds.centerY) } ?: return null
        return when (loose(button)) {
            "明天可用" -> Step(Kind.LEAVE)
            "立即前往" -> Step(Kind.AD_UNLOCKS, button)
            in CLAIM_LABELS -> Step(Kind.CLAIM, button)
            else -> null
        }
    }

    /** A fertilizer with some left ("剩下 1 次" under its name). */
    private fun fertilizer(s: Snapshot): TextBox? = listOf("高級肥料", "一般肥料").firstNotNullOfOrNull { name ->
        val label = s.boxes.firstOrNull { loose(it) == name } ?: return@firstNotNullOfOrNull null
        label.takeIf {
            s.boxes.any { box ->
                (LEFT_COUNT.matchEntire(loose(box))?.groupValues?.get(1)?.toIntOrNull() ?: 0) > 0 &&
                    kotlin.math.abs(box.bounds.centerX - label.bounds.centerX) < s.width * 0.1
            }
        }
    }

    private fun exact(s: Snapshot, label: String): TextBox? = s.boxes.firstOrNull { loose(it) == label }

    private fun loose(box: TextBox): String = TextMatch.normalizeLoose(box.text)

    private const val RIGHT_SIDE = 0.6
    private val CLAIM_LABELS = setOf("收水", "收集營養品", "領取", "收取", "獲得")
    private val ROW_LABELS = CLAIM_LABELS + setOf("明天可用", "立即前往")
    private val PAID_NOTICE = Regex("隨機獎勵獲得了?")
    private val YESTERDAY_WATER = Regex("已獲得\\d+克水分")
    private val SPINS_LEFT = Regex("今天還剩(\\d+)次機會")
    /** On [TextMatch.normalize]: the loose form drops the decimal point. */
    private val BASE_WATER = Regex("獲得(\\d+(?:\\.\\d+)?)g")
    private val PROGRESS = Regex("\\d+\\s*/\\s*\\d+|剩下?\\s*\\d+\\s*次")
    private val LEFT_COUNT = Regex("剩下(\\d+)次")
    private val GRAMS = Regex("\\d+g")
    private val WATER = Regex("目前飲水量(\\d+)g")
}
