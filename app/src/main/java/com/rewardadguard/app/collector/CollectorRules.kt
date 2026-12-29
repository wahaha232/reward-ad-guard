package com.rewardadguard.app.collector

import com.rewardadguard.app.detector.AdActivityClassifier
import com.rewardadguard.app.detector.CloseButtonDetector
import com.rewardadguard.app.detector.NodeSnapshot

/** What the phone says is in front, sampled right before a screenshot. */
data class Foreground(val packageName: String?, val activity: String?)

/** A rectangle the collector has decided it may tap, and why. */
data class Target(val text: String, val bounds: Box, val score: Int, val source: String) {
    val centerX: Int get() = bounds.centerX
    val centerY: Int get() = bounds.centerY
}

/**
 * The decision half of pc-collector's `apps/base.py`, kept free of Android and
 * of side effects so every rule can be replayed against the 33 recorded
 * screens.
 *
 * The engine calls these; nothing here taps, waits or reads the phone. That
 * split is what makes "would the collector click the store?" answerable in a
 * unit test instead of during a rewarded-ad run.
 */
object CollectorRules {

    val STATUS_TERMS = listOf(
        "準備中", "距離下次", "還有", "分鐘", "小時", "剩餘", "已結束", "尚未開始",
        "活動期間", "今日已", "今天還可以", "明日再", "明天恢復", "下次抽獎"
    )

    /** Text that is never a reward target because it leads to a store page. */
    val UNSAFE_REWARD_TEXT = listOf(
        "立即下載", "下载", "下載", "立即安裝", "安裝", "安装", "前往商店",
        "前往 Google Play", "google play", "goog play", "skip to goog", "play store",
        "app store", "open in app", "在應用程式中開啟", "visit website", "立即購買",
        "購買", "了解更多", "learn more", "get it on",
        // English store pages (LINE's in-app browser showed Google Play on
        // 2026-11-12); "Install" must never be a reward or a next-ad target.
        "install", "more info", "moreinfo", "download"
    )

    val CONFIRM_TERMS = listOf("確定", "確認", "知道了", "OK", "Got it", "Continue", "繼續", "領取", "關閉")
    val DIALOG_TERMS = listOf("恭喜", "成功", "已獲得", "獲得獎勵", "已領取", "您獲得了")
    val DIALOG_STRONG_TERMS = listOf("恭喜", "已獲得", "獲得獎勵", "您獲得了")
    val INFO_CLOSE_TERMS = listOf("關閉", "知道了", "確定", "OK", "Close")

    val POPUP_SAFE_TERMS = listOf(
        "以後再說", "下次再說", "今日不再提醒", "不再提醒", "No thanks", "Not now"
    )
    val POPUP_CONTEXT_TERMS = listOf("知道了", "稍後", "不同意", "Later")
    val POPUP_GENERIC_TERMS = listOf("關閉", "略過", "跳過", "Close", "Skip")

    val AD_HARD_MARKERS = listOf(
        "Sponsored", "Skip Ad", "廣告剩餘", "to be rewarded", "rewarded in",
        "秒後獲得獎勵", "秒後可獲得獎勵", "秒後可領取獎勵"
    )
    val AD_MARKERS = listOf(
        "廣告", "觀看廣告", "觀看影片", "Sponsored", "Learn more", "LEARN MORE",
        "Skip Ad", "廣告剩餘", "[close]"
    )
    val CLOSE_GLYPHS = setOf("x", "×", "✕", "✖", "╳", "⨯", "✗", "✘")

    private val NEXT_EXACT = setOf(
        "next", "[>>]", "[->]", "[→]", ">>", ">>>", "->", "→", "➜", "➔", "▶",
        "»", "»»", "下一則", "下一個"
    )
    private val NEXT_SUBSTRINGS = listOf(
        "nextad", "watchnext", "下一則廣告", "下一個廣告", "下一部廣告", "觀看下一則",
        "觀看下一個", "繼續觀看", "看下一則", "看下一個", "看下一則廣告", "看下一個廣告",
        "下一則", "下一個"
    )
    private const val NEXT_MAX_LABEL_LEN = 14

    private val LAUNCHERS = setOf(
        "com.miui.home", "com.mi.android.globallauncher", "com.google.android.apps.nexuslauncher",
        "com.android.launcher", "com.android.launcher3", "com.sec.android.app.launcher",
        "com.huawei.android.launcher", "com.oppo.launcher", "com.bbk.launcher2"
    )

    private val SYSTEM_PACKAGES = setOf(
        "com.android.systemui", "android", "com.android.intentresolver",
        "com.google.android.permissioncontroller", "com.android.permissioncontroller",
        "com.android.settings", "com.google.android.packageinstaller", "com.android.packageinstaller",
        "com.miui.securitycenter", "com.google.android.inputmethod.latin",
        "com.miui.misound", "miui.systemui.plugin"
    ) + LAUNCHERS

    private val ATTEMPT_GRID = 60

    // ------------------------------------------------------------- text basics

    fun isUnsafeRewardText(text: String): Boolean {
        val value = TextMatch.normalizeLoose(text)
        if (value.isEmpty()) return false
        return UNSAFE_REWARD_TEXT.any { TextMatch.normalizeLoose(it).let { term -> term.isNotEmpty() && term in value } }
    }

    /**
     * Whether (x, y) is an X already tapped in this ad. OCR boxes and corner
     * matches move 1-3 px between frames, so an exact match tapped the same
     * dead X again (review 2026-11-12 #7).
     */
    fun alreadyTried(tried: Collection<Pair<Int, Int>>, x: Int, y: Int, tolerancePx: Int = TRIED_TOLERANCE_PX): Boolean =
        tried.any { (tx, ty) -> kotlin.math.abs(tx - x) <= tolerancePx && kotlin.math.abs(ty - y) <= tolerancePx }

    /**
     * Tracks close-button coordinates tapped during a single ad.
     *
     * Multi-stage and multi-ad flows (e.g. Meta Audience Network "Ad 1 of 2" ->
     * "Ad 2 of 2" on 2026-11-28) place the next-ad control and the final close X
     * at the exact same top-right spot. A spot that caused a redirect is banned
     * for the rest of the ad, whereas a spot that stayed in the ad only cools
     * down for [cooldownMillis] (up to [maxSameSpotTaps] taps) and is cleared
     * immediately when the ad sequence advances.
     *
     * [redirectsAllowed]: InMobi's real X opens the shop on its first press and
     * closes on the second (CASHZINE 2026-12-26 / 27, five of five; banned at
     * once, each cost 1-3 minutes). That many redirects only cool the spot down.
     */
    class TriedCloseSpots(
        private val tolerancePx: Int = TRIED_TOLERANCE_PX,
        private val cooldownMillis: Long = SAME_SPOT_COOLDOWN_MILLIS,
        private val maxSameSpotTaps: Int = MAX_SAME_SPOT_TAPS,
        private val redirectsAllowed: Int = 0
    ) {
        private data class Entry(
            val x: Int,
            val y: Int,
            var blockedUntil: Long,
            var taps: Int,
            var causedRedirect: Boolean,
            var redirects: Int = 0
        )

        private val entries = ArrayList<Entry>()

        fun isBlocked(x: Int, y: Int, nowMillis: Long): Boolean = entries.any { entry ->
            kotlin.math.abs(entry.x - x) <= tolerancePx &&
                kotlin.math.abs(entry.y - y) <= tolerancePx &&
                (entry.causedRedirect || entry.taps >= maxSameSpotTaps || nowMillis < entry.blockedUntil)
        }

        fun record(x: Int, y: Int, nowMillis: Long, causedRedirect: Boolean) {
            val entry = entries.firstOrNull { entry ->
                kotlin.math.abs(entry.x - x) <= tolerancePx &&
                    kotlin.math.abs(entry.y - y) <= tolerancePx
            } ?: Entry(x, y, blockedUntil = 0L, taps = 0, causedRedirect = false).also { entries.add(it) }
            entry.taps++
            if (causedRedirect) entry.redirects++
            if (entry.redirects > redirectsAllowed) {
                entry.causedRedirect = true
                entry.blockedUntil = Long.MAX_VALUE
            } else {
                entry.blockedUntil = nowMillis + if (causedRedirect) REDIRECT_COOLDOWN_MILLIS else cooldownMillis
            }
        }

        fun clearNonRedirect() {
            entries.removeAll { !it.causedRedirect && it.redirects == 0 }
        }
    }

    /**
     * Apps an ad redirected to and the run sent Back from. The same app coming
     * back within [windowMillis] is the ad again, not the user.
     */
    class RecentRedirects(private val windowMillis: Long = RECENT_REDIRECT_WINDOW_MILLIS) {
        private val blockedAt = HashMap<String, Long>()

        fun record(pkg: String, nowMillis: Long) {
            blockedAt[pkg] = nowMillis
        }

        fun isRecent(pkg: String, nowMillis: Long): Boolean {
            val at = blockedAt[pkg] ?: return false
            return nowMillis - at in 0..windowMillis
        }

        /** Blocked at any time in this run. */
        fun seenThisRun(pkg: String): Boolean = pkg in blockedAt
    }

    const val RECENT_REDIRECT_WINDOW_MILLIS = 30_000L

    /**
     * Close spots that opened another app, remembered per ad activity for the
     * whole run (2026-12-20). Only spots found by text (TEXT_KEYWORD,
     * TEXT_HINT ...) are banned: a corner template is the real X far more
     * often, and the same SDK can put its X where another ad had a link.
     */
    class RedirectingCloseSpots(private val tolerancePx: Int = TRIED_TOLERANCE_PX) {
        private val spots = HashMap<String, MutableList<Pair<Int, Int>>>()

        /** True when the spot was newly banned. */
        fun record(activity: String?, target: Target): Boolean {
            val key = activity?.trim().orEmpty()
            if (key.isEmpty() || !target.source.startsWith("close_text")) return false
            val list = spots.getOrPut(key) { ArrayList() }
            if (list.any { near(it, target) }) return false
            list.add(target.centerX to target.centerY)
            return true
        }

        fun isBlocked(activity: String?, target: Target): Boolean {
            val key = activity?.trim().orEmpty()
            if (key.isEmpty() || !target.source.startsWith("close_text")) return false
            return spots[key]?.any { near(it, target) } == true
        }

        private fun near(spot: Pair<Int, Int>, target: Target): Boolean =
            kotlin.math.abs(spot.first - target.centerX) <= tolerancePx &&
                kotlin.math.abs(spot.second - target.centerY) <= tolerancePx
    }

    private const val TRIED_TOLERANCE_PX = 16
    private const val SAME_SPOT_COOLDOWN_MILLIS = 15_000L
    private const val REDIRECT_COOLDOWN_MILLIS = 5_000L
    private const val MAX_SAME_SPOT_TAPS = 3

    /** The status bar's shade: the user is in it, so the collector waits. */
    fun isUserShade(packageName: String?): Boolean = packageName?.trim() == "com.android.systemui"

    const val SETTINGS_PACKAGE = "com.android.settings"

    /** Known home screens (the phone's own launcher is also resolved at run time). */
    /**
     * MIUI's 請選擇要使用的應用程式 sheet: an ad opens Facebook and the phone has
     * a dual (雙開) Facebook. 取消 lets the ad play (user, 2026-12-23).
     */
    fun isDualAppChooser(packageName: String?, activity: String?): Boolean =
        packageName?.trim() == DUAL_APP_PACKAGE && activity?.contains("XSpaceResolve") == true

    /** Draws the dual-app sheet; nothing an ad or the user opens on purpose. */
    const val DUAL_APP_PACKAGE = "com.miui.securitycore"

    /**
     * Drag (x, fromY, toY) that takes a floating video window (picture in
     * picture) off the band where ads draw their X and >>; null when it is not
     * there. Straight down: the window stays at the side the user put it.
     */
    fun floatingVideoDrag(window: Box, width: Int, height: Int): Triple<Int, Int, Int>? {
        val left = window.left.coerceIn(0, width)
        val right = window.right.coerceIn(0, width)
        if (right - left < 20 || window.top > height * 0.22 || window.bottom <= 0) return null
        val fromY = (window.top.coerceAtLeast(0) + window.bottom) / 2
        return Triple((left + right) / 2, fromY, (height * 0.6).toInt())
    }

    fun isLauncher(packageName: String?): Boolean = packageName?.trim() in LAUNCHERS


    fun isSystemPackage(packageName: String?): Boolean {
        val value = packageName?.trim().orEmpty()
        return value.isEmpty() || value in SYSTEM_PACKAGES
    }

    /** The app's bottom tab bar must be visible: only the bottom 18% counts. */
    /** On one of the app's own pages that has no tab bar (AHEALTH 步行). */
    fun onSubPage(snapshot: Snapshot, profile: AppProfile): Boolean =
        profile.altChromeTerms.isNotEmpty() && hasAppChrome(snapshot, profile) &&
            !hasAppChrome(snapshot, profile.copy(altChromeTerms = emptyList()))

    fun hasAppChrome(snapshot: Snapshot, profile: AppProfile): Boolean {
        if (profile.chromeTerms.isEmpty()) return true
        if (profile.altChromeTerms.isNotEmpty()) {
            val all = snapshot.looseText
            if (profile.altChromeTerms.any { TextMatch.normalizeLoose(it).let { t -> t.isNotEmpty() && t in all } }) return true
        }
        val bandTop = (snapshot.height * CHROME_BAND).toInt()
        val bandText = snapshot.boxes
            .filter { it.bounds.top >= bandTop }
            .map { TextMatch.normalizeLoose(it.text) }
        val terms = profile.chromeTerms.map { TextMatch.normalizeLoose(it) }.filter { it.isNotEmpty() }
        val hits = terms.count { term -> bandText.any { term in it } }
        return hits >= minOf(CHROME_MIN_TERMS, terms.size)
    }

    private const val CHROME_BAND = 0.82
    private const val CHROME_MIN_TERMS = 2

    // ----------------------------------------------------------- reward picking

    /**
     * Reward candidates in tap order. Mirrors `Snapshot.candidates` +
     * `_pick_reward`: node boxes win when any exist, then the terms' own
     * priority decides, not the match score.
     */
    fun rewardCandidates(snapshot: Snapshot, profile: AppProfile): List<TextBoxMatch> {
        val nodeMatches = snapshot.copy(boxes = snapshot.boxesFrom(TextSource.NODE))
            .matches(profile.rewardTerms, profile.avoidTerms, profile.exactTerms)
        val ocrBoxes = snapshot.boxesFrom(TextSource.OCR).let { boxes ->
            val pattern = profile.splitPattern
            if (pattern == null) boxes else boxes.flatMap { splitBox(it, pattern) }
        }
        val ocrMatches = snapshot.copy(boxes = ocrBoxes)
            .matches(profile.rewardTerms, profile.avoidTerms, profile.exactTerms)
        val chosen = when {
            !profile.useNodes -> ocrMatches
            nodeMatches.isNotEmpty() -> nodeMatches
            else -> ocrMatches
        }
        return dropSheetTitles(chosen, snapshot).sortedBy { termPriority(it.text, profile) }
    }

    /**
     * A bottom sheet titled with its own button's words: AHEALTH's plant page
     * 簽到 sheet (2026-12-20 13:05) has 「簽到」 as its heading and as the black
     * button under it, then 「關閉」. The heading was tapped (no change) and
     * the day was never signed. When the same words stand twice, both centred,
     * one above the other, with 關閉 below, the upper one is the heading.
     */
    fun dropSheetTitles(matches: List<TextBoxMatch>, snapshot: Snapshot): List<TextBoxMatch> {
        if (matches.size < 2 || snapshot.width <= 0) return matches
        val mid = snapshot.width / 2
        val slack = snapshot.width / 10
        fun centred(m: TextBoxMatch) = kotlin.math.abs(m.centerX - mid) <= slack
        val close = snapshot.boxes.filter { TextMatch.normalizeLoose(it.text) in SHEET_CLOSE_WORDS }
        val titles = matches.filter { upper ->
            centred(upper) && matches.any { lower ->
                lower !== upper && centred(lower) &&
                    TextMatch.normalizeLoose(lower.text) == TextMatch.normalizeLoose(upper.text) &&
                    lower.bounds.top > upper.bounds.bottom &&
                    close.any { it.bounds.top > lower.bounds.bottom }
            }
        }
        return if (titles.isEmpty()) matches else matches.filter { m -> titles.none { it === m } }
    }

    private val SHEET_CLOSE_WORDS = setOf("關閉", "关闭", "close")

    /**
     * One OCR line holding several buttons, cut into one box per [pattern]
     * match, each placed by its share of the characters. HAHAGO 2026-12-09:
     * after 2k (grey, read alone) the orange 4k / 6k / 8k / 10k joined by the
     * bar were never tapped on 12-08 or 12-09 (each pays 20 H coins directly),
     * consistent with one merged line that no exact term matches.
     */
    fun splitBox(box: TextBox, pattern: Regex): List<TextBox> {
        val text = box.text
        if (text.isEmpty()) return listOf(box)
        val found = pattern.findAll(text).toList()
        if (found.isEmpty()) return listOf(box)
        // Each piece is the first capture group when there is one ("20" of
        // "20 H"), without spaces or case ("4 K" -> "4k").
        fun label(m: MatchResult): String =
            (m.groups.drop(1).firstOrNull { it != null }?.value ?: m.value)
                .filterNot { it.isWhitespace() }.lowercase()
        if (found.size == 1 && label(found[0]) == text.trim().lowercase()) return listOf(box)
        val w = box.bounds.width
        return found.map { m ->
            val left = box.bounds.left + w * m.range.first / text.length
            val right = box.bounds.left + w * (m.range.last + 1) / text.length
            TextBox(label(m), Box(left, box.bounds.top, right.coerceAtLeast(left + 1), box.bounds.bottom), box.source)
        }
    }

    fun termPriority(text: String, profile: AppProfile): Int {
        val label = TextMatch.normalizeLoose(text)
        val exact = profile.exactTerms.map { TextMatch.normalizeLoose(it) }.toSet()
        profile.rewardTerms.forEachIndexed { index, term ->
            val value = TextMatch.normalizeLoose(term)
            if (value.isEmpty()) return@forEachIndexed
            val matches = if (value in exact) label == value else value in label
            if (matches) return index
        }
        return profile.rewardTerms.size
    }

    /** Stable key for the per-button repeat limit; OCR jitter must not escape it. */
    /** A button's identity by its words alone (positions move a pixel or two). */
    fun dropKey(text: String): String = TextMatch.normalizeLoose(text)

    /**
     * The same button by where it sits, for when OCR reads its words a little
     * differently each time (禮物卡 / 搜物卡 / 澧物卡, 2026-11-16).
     */
    fun dropSpot(target: Target): String =
        "${Math.floorDiv(target.centerX, DROP_SPOT_GRID)},${Math.floorDiv(target.centerY, DROP_SPOT_GRID)}"

    const val DROP_SPOT_GRID = 120

    /** A not-enabled node larger than this share of the screen is a page container, not a greyed-out button. */
    const val MAX_DISABLED_AREA_RATIO = 0.10

    /** A non-ad button that left the app this many times in a row is not tapped again. */
    const val LEAD_OUTS_TO_DROP = 2

    fun attemptKey(target: Target): String {
        val prefix = TextMatch.normalizeLoose(target.text).take(6)
        return "$prefix@${Math.floorDiv(target.centerX, ATTEMPT_GRID)},${Math.floorDiv(target.centerY, ATTEMPT_GRID)}"
    }

    /**
     * Remembers buttons that produced no reward (no_change or changed with 0
     * reward) within a run, keyed by (tab, normalized text, center ±40 px).
     *
     * Used by HAHAGO (2026-11-26): completed grey 簽到 and 2k/4k milestone
     * buttons stay enabled in the accessibility tree and were tapped 15-20
     * times across sweeps. Keeping this per-run prevents re-tapping them
     * without affecting other apps.
     */
    class NoRewardTargetTracker(private val tolerancePx: Int = NO_REWARD_TOLERANCE_PX) {
        data class DeadSpot(val tab: String, val textKey: String, val x: Int, val y: Int)

        private val spots = ArrayList<DeadSpot>()

        fun record(tab: String, target: Target) {
            val key = TextMatch.normalizeLoose(target.text)
            if (key.isEmpty() || isSkipped(tab, target)) return
            spots.add(DeadSpot(tab, key, target.centerX, target.centerY))
        }

        fun isSkipped(tab: String, target: Target): Boolean {
            val key = TextMatch.normalizeLoose(target.text)
            if (key.isEmpty()) return false
            return spots.any {
                it.tab == tab &&
                    it.textKey == key &&
                    kotlin.math.abs(it.x - target.centerX) <= tolerancePx &&
                    kotlin.math.abs(it.y - target.centerY) <= tolerancePx
            }
        }

        fun size(): Int = spots.size

        companion object {
            const val NO_REWARD_TOLERANCE_PX = 40
        }
    }

    fun pickReward(
        snapshot: Snapshot,
        profile: AppProfile,
        attempts: Map<String, Int>,
        allowed: ((Target, Snapshot) -> Boolean)? = null,
        /** Called for each candidate [AppProfile.skipGreyButtons] rules out. */
        onGreySkipped: ((Target, GreyVerdict) -> Unit)? = null
    ): Target? = eligibleRewards(snapshot, profile, attempts, allowed, onGreySkipped).firstOrNull()

    /**
     * Every button on this screen the collector would tap, in tap order
     * ([pickReward] takes the first). The scan (2026-11-15) counts them.
     */
    fun eligibleRewards(
        snapshot: Snapshot,
        profile: AppProfile,
        attempts: Map<String, Int> = emptyMap(),
        allowed: ((Target, Snapshot) -> Boolean)? = null,
        onGreySkipped: ((Target, GreyVerdict) -> Unit)? = null
    ): Sequence<Target> = sequence {
        val pageText = snapshot.looseText
        val seen = HashSet<Pair<Int, Int>>()
        for (candidate in rewardCandidates(snapshot, profile)) {
            val label = TextMatch.normalizeLoose(candidate.text)
            if (label.isEmpty()) continue
            if (isUnsafeRewardText(candidate.text)) continue
            if (profile.statusTerms.any { term ->
                    val value = TextMatch.normalizeLoose(term)
                    value.isNotEmpty() && value in label
                }
            ) continue
            val unavailable = profile.unavailablePairs.any { (term, marker) ->
                val t = TextMatch.normalizeLoose(term)
                val m = TextMatch.normalizeLoose(marker)
                t.isNotEmpty() && m.isNotEmpty() && t in label && m in pageText
            }
            if (unavailable) continue
            val center = candidate.centerX to candidate.centerY
            if (!seen.add(center)) continue
            val target = Target(candidate.text, candidate.bounds, candidate.score, candidate.source.name.lowercase())
            if (allowed != null && !allowed(target, snapshot)) continue
            if ((attempts[attemptKey(target)] ?: 0) >= profile.maxRepeatPerTarget) continue
            if (candidate.bounds.top < (snapshot.height * 0.035).toInt()) continue
            if (candidate.bounds.bottom > snapshot.height * 0.99) continue
            if (!validTapBounds(candidate.bounds, snapshot.width, snapshot.height)) continue
            // A greyed-out button (the node says not enabled) is not a reward yet.
            // Only button-sized ones: AHEALTH's 睡眠 page marks its whole
            // scroll container (0,318)-(1220,2570) not enabled (2026-11-25),
            // which hid every 領取 on it.
            val maxDisabledArea = snapshot.width.toLong() * snapshot.height * MAX_DISABLED_AREA_RATIO
            if (snapshot.disabled.any {
                    it.area.toLong() <= maxDisabledArea && it.containsPoint(candidate.centerX, candidate.centerY)
                }
            ) continue
            // HAHAGO 每月任務 (2026-12-02): a completed 簽到 keeps its enabled
            // node and only turns grey, so the pixels are the proof.
            if (profile.skipGreyButtons) {
                val verdict = GreyButtons.verdict(snapshot, candidate.bounds)
                if (verdict != null && verdict.isGrey) {
                    onGreySkipped?.invoke(target, verdict)
                    continue
                }
            }
            yield(target)
        }
    }

    /**
     * Watches the couple of seconds after a tap that ended "changed": HAHAGO's
     * reward confirm sheet appears late (2026-11-29 14:27, 每月任務), and the
     * first look counted both claims as dead targets although the H balance rose.
     *
     * Only a reward dialog (an anchor such as 恭喜 plus a confirm button) is
     * taken as the reward; an ordinary popup (下次再說 / a plain 知道了) has no
     * anchor and is never counted. At most one confirm per instance.
     */
    class LateConfirmWatch(private val profile: AppProfile) {
        private var handled = false

        fun confirmOn(snapshot: Snapshot): Target? {
            if (handled) return null
            if (!isDialog(snapshot, profile)) return null
            val confirm = findDialogConfirm(snapshot, profile) ?: return null
            handled = true
            return confirm
        }
    }

    /**
     * How many rewards a scan saw on one tab, from the buttons of each page
     * it scrolled through. Pages overlap, so the same button may be seen
     * twice: each label counts as often as it appears on its fullest page
     * (a lower bound, never a double count).
     */
    fun scanCount(pages: List<List<Target>>): Int {
        val most = HashMap<String, Int>()
        for (page in pages) {
            page.groupingBy { TextMatch.normalizeLoose(it.text) }.eachCount().forEach { (label, n) ->
                if (n > (most[label] ?: 0)) most[label] = n
            }
        }
        return most.values.sum()
    }

    /**
     * Draws a lottery sheet still offers. The red badges are tickets, not
     * draws (2026-11-16: 24 + 240 was reported as 265 draws): BIG costs 50
     * tickets, a normal draw 5, plus a free draw that is not cooling down.
     */
    fun lotteryAvailable(sheet: LineWalkRules.LotterySheet): Int =
        (sheet.counts["big"] ?: 0) / LOTTERY_BIG_TICKETS +
            (sheet.counts["normal"] ?: 0) / LOTTERY_NORMAL_TICKETS +
            if (sheet.free != null && sheet.cooldowns["free"].isNullOrEmpty()) 1 else 0

    const val LOTTERY_BIG_TICKETS = 50
    const val LOTTERY_NORMAL_TICKETS = 5

    /**
     * A direct claim (no ad, no dialog) that worked: the app is still on its
     * own screen and the tapped button is gone (領取 -> 已領取 / 今日點數已領完).
     * AHEALTH's "領取 10 點數" on 2026-11-12 ended as "changed" and was never
     * counted although the points were taken. LINE is excluded: it only counts
     * a reward from its dialog or the coin counter.
     */
    fun isDirectClaim(candidate: Target, after: Snapshot, profile: AppProfile, expectAd: Boolean): Boolean =
        !expectAd && !profile.lineRules && hasAppChrome(after, profile) &&
            refusalText(after) == null &&
            !stillOffered(candidate, after, profile)

    /**
     * The app turning the tap down: already done today, nothing new. Such a
     * notice hides the button, which used to count as a direct claim
     * (HAHAGO 2026-11-14: "今日已上傳過相同的步數！").
     */
    fun refusalText(snapshot: Snapshot): String? {
        val text = snapshot.looseText
        return REFUSAL_TERMS.firstOrNull { TextMatch.normalizeLoose(it) in text }
    }

    val REFUSAL_TERMS = listOf(
        "已上傳過", "已上传过", "今日已簽到", "今天已簽到", "已經簽到", "您已簽到",
        "已經領取過", "已領取過", "已领取过", "今日已領取", "已達成過", "已經達成",
        "重複領取", "無法重複", "无法重复", "已經領過", "已領過", "今日已達", "已達上限",
        "明天再來", "明日再來",
        // HAHAGO 365 2026-12-09 11:17: "上傳成功 … 您已達每日可獲得積分上限 3 分
        // 所以無法獲得積分喔" - uploaded, but no points: not a reward.
        "無法獲得積分", "无法获得积分", "積分上限", "积分上限",
        "already claimed", "come back tomorrow"
    )
    val REFUSAL_CLOSE_TERMS = listOf("確認", "確定", "知道了", "關閉", "好的", "OK")

    /**
     * The app saying the tap worked ("簽到成功"), when [before] did not say it.
     * HAHAGO 每月任務 2026-12-09 08:02: the "簽到成功 / 確認" sheet faded in
     * half-transparent and away again; it was not taken for a dialog, the
     * tap ended "changed" and the 5 diamonds earned were never counted.
     */
    fun successText(snapshot: Snapshot, before: Snapshot?): String? {
        val text = snapshot.looseText
        val earlier = before?.looseText.orEmpty()
        return SUCCESS_TERMS.firstOrNull {
            val term = TextMatch.normalizeLoose(it)
            term in text && term !in earlier
        }
    }

    val SUCCESS_TERMS = listOf("簽到成功", "签到成功", "領取成功", "领取成功", "上傳成功", "上传成功", "補簽成功")

    /**
     * A question asking to confirm the claim before it happens ("您今日累計
     * 步數為 18,367 步 / 是否確認上傳？" with 稍候再試 / 上傳步數). Opening it
     * earned nothing; the claim is the dialog's own button, tapped next.
     * HAHAGO 2026-12-09 08:01 counted the opening tap as a claim as well.
     */
    fun isClaimQuestion(snapshot: Snapshot): Boolean {
        val text = snapshot.looseText
        return CLAIM_QUESTION_TERMS.any { TextMatch.normalizeLoose(it) in text }
    }

    val CLAIM_QUESTION_TERMS = listOf("是否確認上傳", "是否确认上传", "是否確認領取", "是否確認簽到")

    /**
     * InMobi's end card whose only control is "» Skip to Google Play".
     * Seen on BITWALK 2026-11-13/14 and 2026-12-07 (18/36 ad_stuck cases):
     * after waiting [CollectorEngine.PLAY_ENDCARD_GRACE_MILLIS] with no X,
     * tapping it once opens the store so Back can return to the ad and reveal X.
     */
    fun isPlayStoreEndCard(snapshot: Snapshot): Boolean =
        TextMatch.normalizeLoose("skip to goog").let { it in snapshot.looseText }

    /**
     * Google Play's inline install sheet (app name, "923K reviews", "10M
     * Downloads", "Install") laid over an InMobi end card. CASHZINE
     * 2026-12-15/16: the sheet came up by itself; tapping "Skip to Google
     * Play" behind it only dismissed the sheet, used up the one Skip tap, and
     * the ad was given up as stuck (7 of 13 end cards). Dismissing the sheet
     * is not a Skip tap.
     */
    fun hasPlayInstallSheet(snapshot: Snapshot): Boolean {
        val loose = snapshot.looseText
        val install = PLAY_SHEET_INSTALL.any { TextMatch.normalizeLoose(it) in loose }
        val stats = PLAY_SHEET_STATS.any { TextMatch.normalizeLoose(it) in loose }
        return install && stats
    }

    private val PLAY_SHEET_INSTALL = listOf("Install", "安裝", "安装")
    private val PLAY_SHEET_STATS = listOf("reviews", "Downloads", "則評論", "条评价", "次下載", "次下载")

    /** The "Skip to Google Play" button on an InMobi play-store end card, or null. */
    fun findPlayStoreEndCardButton(snapshot: Snapshot): TextBox? {
        val needle = TextMatch.normalizeLoose("skip to goog")
        return snapshot.boxes.firstOrNull { box ->
            needle in TextMatch.normalizeLoose(box.text) &&
                validTapBounds(box.bounds, snapshot.width, snapshot.height, 0.15)
        }
    }

    /**
     * True when the screen shows Mintegral's reward video countdown
     * ("12s left to be rewarded" / "9s left"). Once seen in an ad, a later
     * "Click now for details" screen is the finished ad's end-card, never a
     * no-fill placeholder (BITWALK 2026-11-28 21:18).
     */
    fun hasMintegralRewardCountdown(snapshot: Snapshot): Boolean {
        val loose = snapshot.looseText
        return "lefttoberewarded" in loose || MINTEGRAL_SECONDS_LEFT.containsMatchIn(snapshot.text)
    }

    /**
     * Mintegral's grey no-fill placeholder screen (2026-11-25 21:30 BITWALK:
     * 16/22 Mintegral ads never loaded video, showing only "In-Stream Video" /
     * "Click now for details" / "install" with no reward countdown and paying
     * nothing). Normal Mintegral rewarded videos show "Ns left to be rewarded"
     * or a corner countdown.
     */
    fun isMintegralPlaceholder(snapshot: Snapshot, sawRewardCountdown: Boolean = false): Boolean {
        if (sawRewardCountdown) return false
        val activity = snapshot.foregroundActivity?.lowercase().orEmpty()
        if ("com.mbridge.msdk" !in activity) return false
        val loose = snapshot.looseText
        val hasPlaceholderMarker = MINTEGRAL_PLACEHOLDER_MARKERS.any { it in loose }
        if (!hasPlaceholderMarker) return false
        if (hasMintegralRewardCountdown(snapshot)) return false
        if (hasAdCountdown(snapshot)) return false
        return true
    }

    private val MINTEGRAL_PLACEHOLDER_MARKERS = listOf("instreamvideo", "clicknowfordetails")
    private val MINTEGRAL_SECONDS_LEFT = Regex("\\d{1,2}\\s*(?:s|sec|秒)\\s*(?:left|後)", RegexOption.IGNORE_CASE)

    fun stillOffered(candidate: Target, after: Snapshot, profile: AppProfile): Boolean {
        val key = attemptKey(candidate)
        return rewardCandidates(after, profile).any {
            attemptKey(Target(it.text, it.bounds, it.score, it.source.name.lowercase())) == key
        }
    }

    fun validTapBounds(
        bounds: Box,
        screenWidth: Int,
        screenHeight: Int,
        maxAreaRatio: Double = 0.35
    ): Boolean =
        bounds.width > 0 && bounds.height > 0 &&
            bounds.left >= 0 && bounds.top >= 0 &&
            bounds.right <= screenWidth && bounds.bottom <= screenHeight &&
            bounds.area <= (screenWidth.toLong() * screenHeight * maxAreaRatio).toLong()

    // ------------------------------------------------------------ join buttons

    /** Labels that say the activity is already joined: never a join button. */
    val JOIN_DONE_TERMS = listOf("已參加", "參加中", "已報名", "已加入")

    /** Short answers of a "join this activity?" confirm sheet. */
    val JOIN_CONFIRM_TERMS = listOf("確定", "確認", "好", "好的", "OK", "我知道了")

    /**
     * The [AppProfile.joinTerms] button of [tab] (HAHAGO 365's 「參加」), or
     * null. Exact labels only and inside the page, never the status bar or
     * the bottom tab bar.
     */
    fun findJoinButton(snapshot: Snapshot, profile: AppProfile, tab: String): TextBoxMatch? {
        val terms = profile.joinTerms[tab].orEmpty()
        if (terms.isEmpty()) return null
        return snapshot.matches(terms, JOIN_DONE_TERMS, terms).firstOrNull { match ->
            val cy = match.centerY
            validTapBounds(match.bounds, snapshot.width, snapshot.height) &&
                cy > snapshot.height * 0.1 && cy < snapshot.height * 0.88
        }
    }

    /** An exact confirm button ([JOIN_CONFIRM_TERMS]) in the page area, or null. */
    fun findJoinConfirm(snapshot: Snapshot): TextBoxMatch? =
        snapshot.matches(JOIN_CONFIRM_TERMS, emptyList(), JOIN_CONFIRM_TERMS).firstOrNull { match ->
            val cy = match.centerY
            validTapBounds(match.bounds, snapshot.width, snapshot.height) &&
                cy > snapshot.height * 0.15 && cy < snapshot.height * 0.88
        }

    // ------------------------------------------------------------ dialogs

    /** The central text line that proves a dialog ("恭喜", "您獲得了"). */
    fun dialogAnchor(snapshot: Snapshot, profile: AppProfile): TextBox? {
        // A refusal notice ("已領取過", "已達成過", ...) is never a reward dialog
        // even though it may contain "已領取" and a "確認" button (HAHAGO 2026-12-04/07).
        if (refusalText(snapshot) != null) return null
        val extra = profile.dialogTermsExtra
        val terms = if (hasAppChrome(snapshot, profile)) {
            DIALOG_STRONG_TERMS + extra
        } else {
            DIALOG_TERMS + extra
        }
        val wanted = terms.map { TextMatch.normalizeLoose(it) }.filter { it.isNotEmpty() }
        for (box in snapshot.boxes) {
            val cx = (box.bounds.left + box.bounds.right) / 2
            val cy = (box.bounds.top + box.bounds.bottom) / 2
            if (cx < snapshot.width * 0.1 || cx > snapshot.width * 0.9) continue
            if (cy < snapshot.height * 0.15 || cy > snapshot.height * 0.8) continue
            val value = TextMatch.normalizeLoose(box.text)
            if (wanted.any { it in value }) return box
        }
        return null
    }

    fun isDialog(snapshot: Snapshot, profile: AppProfile): Boolean =
        dialogAnchor(snapshot, profile) != null

    /** The short confirm button below the dialog text. */
    fun findDialogConfirm(snapshot: Snapshot, profile: AppProfile): Target? {
        val anchor = dialogAnchor(snapshot, profile) ?: return null
        val confirm = CONFIRM_TERMS.map { TextMatch.normalizeLoose(it) }.toSet()
        val adBlock = dialogAdBlock(snapshot, anchor)
        val hasOcr = snapshot.ocrCount() > 0
        var best: Target? = null
        for (box in snapshot.boxes) {
            val value = TextMatch.normalizeLoose(box.text)
            if (value.isEmpty() || value.length > 8) continue
            // LINE's reward dialog embeds an ad between its text and 關閉.
            // A "確認" node inside that ad (invisible on screen) was tapped on
            // 2026-11-12 20:12 and opened Google Play. Nothing inside the ad
            // block is a dialog button.
            if (adBlock != null && adBlock.containsPoint(box.bounds.centerX, box.bounds.centerY)) continue
            // A button the screenshot cannot see is not a button the user
            // could press; when OCR ran, the text must be on screen.
            if (hasOcr && box.source == TextSource.NODE && !visibleOnScreen(snapshot, box, value)) continue
            if ("取消" in value || "cancel" in value) continue
            if (isUnsafeRewardText(box.text)) continue
            if (!confirm.any { value == it || value.startsWith(it) }) continue
            val cx = (box.bounds.left + box.bounds.right) / 2
            val cy = (box.bounds.top + box.bounds.bottom) / 2
            if (cx < snapshot.width * 0.1 || cx > snapshot.width * 0.9) continue
            if (cy < anchor.bounds.top || cy > anchor.bounds.bottom + snapshot.height * 0.45) continue
            if (!validTapBounds(box.bounds, snapshot.width, snapshot.height, 0.1)) continue
            val target = Target(box.text, box.bounds, 100, "dialog_confirm")
            if (best == null || target.centerY < best.centerY) best = target
        }
        return best
    }

    /**
     * The ad embedded in a dialog: from its "AD" label down to the dialog's
     * own 關閉/確認 below it (or 35% of the screen when none is found).
     */
    fun dialogAdBlock(snapshot: Snapshot, anchor: TextBox): Box? {
        val label = snapshot.boxes.firstOrNull { box ->
            TextMatch.normalizeLoose(box.text) == "ad" && box.bounds.top >= anchor.bounds.top
        } ?: return null
        val closeTerms = setOf("關閉", "close")
        val closeBelow = snapshot.boxes
            .filter { box ->
                TextMatch.normalizeLoose(box.text) in closeTerms &&
                    box.bounds.top > label.bounds.bottom
            }
            .minByOrNull { it.bounds.top }
        val bottom = closeBelow?.bounds?.top ?: (label.bounds.bottom + (snapshot.height * 0.35).toInt())
        return Box(0, label.bounds.top, snapshot.width, bottom)
    }

    private fun visibleOnScreen(snapshot: Snapshot, node: TextBox, value: String): Boolean {
        val cx = node.bounds.centerX
        val cy = node.bounds.centerY
        return snapshot.boxes.any { box ->
            box.source == TextSource.OCR &&
                TextMatch.normalizeLoose(box.text).contains(value) &&
                kotlin.math.abs(box.bounds.centerX - cx) < VISIBLE_MATCH_PX &&
                kotlin.math.abs(box.bounds.centerY - cy) < VISIBLE_MATCH_PX
        }
    }

    private const val VISIBLE_MATCH_PX = 120

    /**
     * The close button of the app's own help dialog ("什麼時候可以收到BTC？").
     * It means no ad is available right now; it is never a reward.
     */
    fun findInfoDialogClose(snapshot: Snapshot, profile: AppProfile): Target? {
        if (profile.infoDialogTerms.isEmpty()) return null
        val wanted = profile.infoDialogTerms.map { TextMatch.normalizeLoose(it) }.filter { it.isNotEmpty() }
        val anchor = snapshot.boxes.firstOrNull { box ->
            val value = TextMatch.normalizeLoose(box.text)
            wanted.any { it.isNotEmpty() && it in value }
        } ?: return null
        val closers = INFO_CLOSE_TERMS.map { TextMatch.normalizeLoose(it) }.toSet()
        for (box in snapshot.boxes) {
            val value = TextMatch.normalizeLoose(box.text)
            if (value !in closers) continue
            val cx = (box.bounds.left + box.bounds.right) / 2
            val cy = (box.bounds.top + box.bounds.bottom) / 2
            if (cx < snapshot.width * 0.2 || cx > snapshot.width * 0.8) continue
            if (cy <= anchor.bounds.top || cy > anchor.bounds.bottom + snapshot.height * 0.6) continue
            return Target(box.text, box.bounds, 100, "info_dialog_close")
        }
        return null
    }

    // ------------------------------------------------------------ ad handling

    /**
     * Positive evidence that an ad is on screen. Close words alone are not
     * enough (the app's own pages have dismiss icons), which is why every branch
     * below names the evidence.
     */
    fun adEvidence(snapshot: Snapshot, profile: AppProfile): Pair<Boolean, String> {
        if (AdActivityClassifier.classify(snapshot.foregroundActivity, profile.packageName) ==
            AdActivityClassifier.Kind.AD &&
            // The activity name can be stale: closing an ad back to the app does
            // not always raise a new window event. A full-screen ad never shows
            // the app's own bottom bar, so the bar on screen means the ad is gone
            // (LINE 2026-11-17 10:16: Back after the X left LINE altogether).
            !(profile.chromeTerms.isNotEmpty() && hasAppChrome(snapshot, profile))
        ) {
            return true to "ad_activity"
        }
        val pkg = snapshot.foregroundPackage?.trim().orEmpty()
        if (pkg.isNotEmpty() && pkg != profile.packageName && !isSystemPackage(pkg)) {
            return true to "external_package"
        }

        val loose = snapshot.looseText
        if ((AD_HARD_MARKERS + profile.adHardMarkersExtra).any {
                val marker = TextMatch.normalizeLoose(it)
                marker.isNotEmpty() && marker in loose
            }
        ) {
            return true to "hard_ad_marker"
        }
        if (hasAppChrome(snapshot, profile)) return false to "app_chrome"

        // 2026-11-13 19:58: WALK EARN's Lucky box / Claim opened an in-app
        // interstitial whose first frames are only a Google Play card with
        // "安裝" over a video - no countdown or X yet. Read as a risky web
        // page, Back cut the ad off and no reward came, so the same button was
        // tapped again and again. Inside the reward app with its tab bar gone,
        // a store card is an ad; the ad loop never taps "安裝".
        if (!profile.lineRules && (pkg.isEmpty() || pkg == profile.packageName) && hasStoreCard(loose)) {
            return true to "store_card_ad"
        }

        val countdown = hasAdCountdown(snapshot)
        val closeGlyph = hasCloseGlyph(snapshot)
        val raw = snapshot.text
        val hasAdWord = AD_WORD.containsMatchIn(raw)
        val hasMarker = AD_MARKERS.any {
            val marker = TextMatch.normalizeLoose(it)
            marker.isNotEmpty() && marker in loose
        }
        if ((hasAdWord || hasMarker) && (countdown || closeGlyph)) {
            return true to "ad_marker_with_geometry"
        }
        if (countdown && closeGlyph) return true to "ad_timer_with_close"
        return false to "insufficient_evidence"
    }

    private val STORE_NAMES = listOf("google play", "googleplay", "app store")
    private val INSTALL_WORDS = listOf("安裝", "安装", "install", "下載", "download")

    /** An ad's store card: a store name and an install button together. */
    internal fun hasStoreCard(looseText: String): Boolean =
        STORE_NAMES.any { TextMatch.normalizeLoose(it) in looseText } &&
            INSTALL_WORDS.any { TextMatch.normalizeLoose(it) in looseText }

    /**
     * A box that is only an ad label ("Ad", "AD", "廣告", "Sponsored"). Used
     * at app start, where an app-open ad shows that label and a drawn X but
     * no countdown yet (WALK EARN, 2026-11-13 23:56).
     */
    fun hasAdBadge(snapshot: Snapshot): Boolean = snapshot.boxes.any {
        TextMatch.normalizeLoose(it.text) in AD_BADGES
    }

    private val AD_BADGES = setOf("ad", "廣告", "广告", "sponsored", "ads")

    /**
     * Unity's "▶| 開啟商店" at the top of an ad that offers no X. The user
     * found it is the way on (2026-11-14 22:38, BITWALK held seven minutes):
     * it opens the store, Back returns to the ad, and the ad goes on.
     * Only this short label near the top counts; "Install" and "Skip to
     * Google Play" are still never tapped.
     */
    fun findOpenStoreSkip(snapshot: Snapshot): TextBox? = snapshot.boxes.firstOrNull { box ->
        val value = TextMatch.normalizeLoose(box.text).filter { it.isLetterOrDigit() }
        value == "開啟商店" && box.bounds.centerY < snapshot.height * 0.12 &&
            validTapBounds(box.bounds, snapshot.width, snapshot.height, 0.05)
    }

    /** "2p 已領取!": the reward sheet that proves points were credited. */
    /**
     * What a "Np 已領取" sheet seen after a tap proves: a direct tap whose
     * outcome only "changed" the screen is a claim ("claimed"); an ad counted
     * unconfirmed is now confirmed ("ad_confirmed_late"); anything else was
     * counted already (null).
     */
    fun receivedSheetRecount(outcome: String): String? = when (outcome) {
        "changed" -> "claimed"
        "ad_unconfirmed" -> "ad_confirmed_late"
        else -> null
    }

    fun isRewardReceivedSheet(snapshot: Snapshot): Boolean =
        snapshot.boxes.any { RECEIVED_SHEET.containsMatchIn(it.text) }

    /**
     * "確定要停止觀看健康短影音嗎？ 否 / 是": the app asking whether to leave a
     * page. Yes is what Back meant (the run held here on 2026-11-14 21:01).
     */
    fun findLeaveConfirm(snapshot: Snapshot): Target? {
        val text = snapshot.looseText
        if (LEAVE_PROMPTS.none { TextMatch.normalizeLoose(it) in text }) return null
        val yes = snapshot.boxes.firstOrNull { TextMatch.normalizeLoose(it.text) in setOf("是", "確定離開", "離開") }
            ?: return null
        return Target(yes.text, yes.bounds, 100, "leave_confirm")
    }

    private val LEAVE_PROMPTS = listOf("確定要停止觀看", "確定要離開", "確定離開")

    /**
     * The ad SDK asking whether to give up the reward after an early X
     * (Mintegral 2026-12-03: 「确认关闭？关闭后您将不会获得任何奖励 确认关闭 / 继续观看」).
     * Keep watching is the only way to the reward; the frozen dialog was
     * called ad_stuck six times in a row.
     */
    fun findKeepWatching(snapshot: Snapshot): Target? {
        findSwitchAd(snapshot)?.let { return it }
        val text = snapshot.looseText
        if (KEEP_WATCHING_PROMPTS.none { TextMatch.normalizeLoose(it) in text }) return null
        val keep = snapshot.boxes.firstOrNull { TextMatch.normalizeLoose(it.text) in KEEP_WATCHING_BUTTONS }
            ?: return null
        return Target(keep.text, keep.bounds, 100, "keep_watching")
    }

    /**
     * Pangle's "換個新廣告 / 您在這裡停留有一會兒啦，要看看新推薦嗎？ 保持當前 /
     * 看看新的" over its own ad: the countdown stands still under it (CASHZINE
     * 2026-12-29: at least 6 of 11 stuck ads, 3 minutes each). A new ad moved
     * on every time the user stepped in, so that is the button to press.
     */
    private fun findSwitchAd(snapshot: Snapshot): Target? {
        val text = snapshot.looseText
        if (SWITCH_AD_PROMPTS.none { it in text }) return null
        val button = snapshot.boxes.firstOrNull { TextMatch.normalizeLoose(it.text) in SWITCH_AD_BUTTONS } ?: return null
        return Target(button.text, button.bounds, 100, SWITCH_AD_SOURCE)
    }

    const val SWITCH_AD_SOURCE = "switch_ad"
    private val SWITCH_AD_PROMPTS = listOf("換個新廣告", "换个新广告", "要看看新推薦", "要看看新推荐")
        .map { TextMatch.normalizeLoose(it) }
    private val SWITCH_AD_BUTTONS = setOf("看看新的")

    private val KEEP_WATCHING_PROMPTS = listOf(
        "确认关闭", "確認關閉", "不会获得任何奖励", "不會獲得任何獎勵", "将不会获得", "將不會獲得",
        "放弃奖励", "放棄獎勵", "lose the reward", "lose your reward"
    )
    private val KEEP_WATCHING_BUTTONS = listOf(
        "继续观看", "繼續觀看", "继续观看视频", "繼續觀看影片", "继续", "繼續",
        "resume video", "keep watching", "continue watching"
    ).map { TextMatch.normalizeLoose(it) }.toSet()

    /**
     * Google's "回答問題以獲得獎勵" survey shown in place of a rewarded video
     * (CASHZINE 2026-12-08 08:26): a question with checkboxes and 完成, and an
     * X at the top left. Five X taps over 90 seconds left it on screen. The
     * survey is never answered; it is skipped (user, 2026-12-09: 略過 then X).
     */
    fun isAdSurvey(snapshot: Snapshot): Boolean {
        val text = snapshot.looseText
        return SURVEY_PROMPTS.any { TextMatch.normalizeLoose(it) in text }
    }

    /** The survey's own skip button, exact label only. */
    fun findSurveySkip(snapshot: Snapshot): Target? {
        if (!isAdSurvey(snapshot)) return null
        val skip = snapshot.boxes.firstOrNull { box ->
            TextMatch.normalizeLoose(box.text) in SURVEY_SKIP_BUTTONS &&
                validTapBounds(box.bounds, snapshot.width, snapshot.height, 0.02)
        } ?: return null
        return Target(skip.text, skip.bounds, 100, "survey_skip")
    }

    private val SURVEY_PROMPTS = listOf(
        "回答問題以獲得獎勵", "回答问题以获得奖励", "回答問題即可獲得獎勵", "問卷調查", "问卷调查",
        "answer a question to get", "answer questions to get", "answer a question to earn", "survey"
    )
    private val SURVEY_SKIP_BUTTONS = listOf(
        "略過", "略过", "跳過", "跳过", "略過問卷", "跳過問卷", "略過問卷調查", "skip", "skip survey"
    ).map { TextMatch.normalizeLoose(it) }.toSet()

    // Compiled once instead of on every screen reading (review 2026-11-23).
    private val AD_WORD = Regex("\\bAD\\b", RegexOption.IGNORE_CASE)
    private val RECEIVED_SHEET = Regex("\\d+\\s*[pP]\\s*已領取")
    private val AD_SEQUENCE = Regex("(?:第(\\d+))?則廣告共(\\d+)則")
    private val AD_SEQUENCE_EN = Regex("ad(\\d+)of(\\d+)")
    private val AD_COUNTDOWN = Regex("\\d{1,2}(?:s|sec|秒)?")

    /** The app's own "done" button on its reward sheet, exact label only. */
    fun findDone(snapshot: Snapshot, profile: AppProfile): TextBox? {
        if (profile.doneTerms.isEmpty()) return null
        val terms = profile.doneTerms.map { TextMatch.normalizeLoose(it) }.toSet()
        return snapshot.boxes.firstOrNull { box ->
            TextMatch.normalizeLoose(box.text) in terms &&
                validTapBounds(box.bounds, snapshot.width, snapshot.height, 0.2)
        }
    }

    /** The doubling ad offer, only on a "Np 已領取!" sheet. */
    fun findDouble(snapshot: Snapshot, profile: AppProfile): TextBox? {
        if (profile.doubleTerms.isEmpty() || !isRewardReceivedSheet(snapshot)) return null
        val terms = profile.doubleTerms.map { TextMatch.normalizeLoose(it) }
        return snapshot.boxes.firstOrNull { box ->
            val text = TextMatch.normalizeLoose(box.text)
            terms.any { it in text } && validTapBounds(box.bounds, snapshot.width, snapshot.height, 0.2)
        }
    }

    fun looksLikeAd(snapshot: Snapshot, profile: AppProfile): Boolean =
        adEvidence(snapshot, profile).first

    /** "第 3 則廣告，共 5 則" or Meta's "Ad 1 of 2" -> (current, total). */
    fun adSequence(snapshot: Snapshot): Pair<Int?, Int?> {
        for (box in snapshot.boxes) {
            val value = TextMatch.normalizeLoose(box.text)
            val match = AD_SEQUENCE.find(value) ?: AD_SEQUENCE_EN.find(value) ?: continue
            return match.groupValues[1].toIntOrNull() to match.groupValues[2].toIntOrNull()
        }
        return null to null
    }

    fun hasAdCountdown(snapshot: Snapshot): Boolean {
        val pattern = AD_COUNTDOWN
        for (box in snapshot.boxes) {
            if (!pattern.matches(TextMatch.normalizeLoose(box.text))) continue
            if (box.bounds.left >= snapshot.width * 0.6 && box.bounds.top <= snapshot.height * 0.35) {
                return true
            }
        }
        return false
    }

    fun hasCloseGlyph(snapshot: Snapshot): Boolean =
        snapshot.boxes.any { TextMatch.normalizeLoose(it.text) in CLOSE_GLYPHS }

    fun isNextAdLabel(text: String, contentDescription: String = ""): Boolean {
        // Symbols such as ">>" lose their meaning under the loose normalisation
        // (punctuation is dropped), so the exact list uses the compact form.
        val compact = listOf(TextMatch.normalize(text), TextMatch.normalize(contentDescription))
        if (compact.any { it in NEXT_EXACT }) return true
        if (isUnsafeRewardText(text) || isUnsafeRewardText(contentDescription)) return false
        val normalized = listOf(TextMatch.normalizeLoose(text), TextMatch.normalizeLoose(contentDescription))
        return normalized.any { value ->
            value.isNotEmpty() && value.length <= NEXT_MAX_LABEL_LEN &&
                NEXT_SUBSTRINGS.any { it in value }
        }
    }

    // ------------------------------------------------------------ close / next

    /**
     * Close controls from text plus the corner templates.
     *
     * The text side uses the guard's own detector, so the collector inherits the
     * store-CTA rejection and the edge/centre rules the guard already proved.
     */
    fun findCloseTargets(
        snapshot: Snapshot,
        profile: AppProfile,
        cornerHits: List<GlyphHit>
    ): List<Target> {
        val targets = ArrayList<Target>()
        for (box in snapshot.boxes) {
            // LINE's own overlays (e.g. the 「載入中…」 ad-loading dialog and
            // choice sheet) use 「取消」 to cancel the user's draw/claim, never to
            // close a rewarded ad (2026-11-27). Keep 「取消」 in CloseButtonDetector
            // for other apps, and filter it out for LINE profiles here.
            if (profile.lineRules && TextMatch.normalizeLoose(box.text) == "取消") continue
            val node = NodeSnapshot(
                text = box.text,
                contentDescription = null,
                viewIdResourceName = null,
                className = null,
                clickable = false,
                left = box.bounds.left,
                top = box.bounds.top,
                right = box.bounds.right,
                bottom = box.bounds.bottom
            )
            val score = CloseButtonDetector.score(node, snapshot.width, snapshot.height)
            if (!score.matched) continue
            targets.add(Target(box.text, box.bounds, score.score, "close_text:${score.method}"))
        }
        for (hit in cornerHits) {
            if (hit.kind != "close") continue
            targets.add(Target("[X]", hit.bounds, 100 + (hit.score * 10).toInt(), "corner_close"))
        }
        // With the app's own bar visible, image matches low in the band are
        // usually app artwork (BITWALK's banner), so only the top 15% is trusted.
        val filtered = if (hasAppChrome(snapshot, profile)) {
            targets.filter {
                it.source != "corner_close" || it.centerY <= snapshot.height * 0.15
            }
        } else {
            targets
        }
        return dedupeByScore(filtered)
    }

    fun findNextTargets(
        snapshot: Snapshot,
        profile: AppProfile,
        cornerHits: List<GlyphHit>
    ): List<Target> {
        val targets = ArrayList<Target>()
        for (box in snapshot.boxes) {
            if (!isNextAdLabel(box.text)) continue
            if (isStoreCardButton(snapshot, box.bounds)) continue
            targets.add(Target(box.text, box.bounds, 100, "next_text"))
        }
        if (!hasAppChrome(snapshot, profile)) {
            for (hit in cornerHits) {
                if (hit.kind != "next") continue
                // An icon-only >> is trusted only top-right; a chevron in ad
                // artwork opened Chrome on 2026-11-11.
                // The left corner only has hits of the "▶|" template (alsoLeft).
                val side = hit.regionIndex == 1 || hit.bounds.centerX >= snapshot.width * 0.75
                if (!side || hit.bounds.centerY > snapshot.height * 0.2) continue
                targets.add(Target("[>>]", hit.bounds, (hit.score * 100).toInt(), "corner_next"))
            }
        }
        return dedupeByScore(targets)
    }

    /**
     * True when [bounds] is the button of an app-install card: "Google Play"
     * sits in the same row. AdMob labels that install button 「繼續觀看」
     * (2026-12-18 CASHZINE, 紅果短劇): tapped as a next-ad seven times in a
     * row, it opened the Play Store every time.
     */
    fun isStoreCardButton(snapshot: Snapshot, bounds: Box): Boolean {
        val band = (snapshot.height * STORE_CARD_BAND).toInt()
        return snapshot.boxes.any { other ->
            other.bounds != bounds &&
                kotlin.math.abs(other.bounds.centerY - bounds.centerY) <= band &&
                TextMatch.normalizeLoose(other.text).let { t -> STORE_CARD_WORDS.any { it in t } }
        }
    }

    private val STORE_CARD_WORDS = listOf("googleplay", "playstore", "appstore")
    private const val STORE_CARD_BAND = 0.05

        private fun dedupeByScore(targets: List<Target>): List<Target> {
        val result = ArrayList<Target>()
        for (target in targets.sortedByDescending { it.score }) {
            val duplicate = result.any {
                kotlin.math.abs(it.centerX - target.centerX) < 40 &&
                    kotlin.math.abs(it.centerY - target.centerY) < 40
            }
            if (!duplicate) result.add(target)
        }
        return result
    }
}
