package com.rewardadguard.app.collector

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.roundToInt

/**
 * Loads pc-collector's three corner templates from `assets/templates` and runs
 * [CornerGlyphMatcher] on a screenshot.
 *
 * The images are the same files the PC script uses (`close_circle.png`,
 * `next_circle.png`, `back_arrow.png`), copied verbatim. Keeping one source of
 * truth means a template improved on the PC can be dropped in here without
 * retuning the threshold.
 *
 * Android-only because decoding a PNG needs `BitmapFactory`; the matching
 * itself stays in the pure Kotlin class so the tests do not need a device.
 */
class CornerGlyphDetector(private val context: Context) {

    private val templates: List<GlyphTemplate> by lazy { loadTemplates() }

    // Kept so their prepared templates are reused frame after frame.
    private val matcher by lazy { CornerGlyphMatcher(templates) }
    private val debugMatcher by lazy { CornerGlyphMatcher(templates, threshold = 0.0) }

    fun find(screenshot: Bitmap): List<GlyphHit> {
        if (screenshot.width <= 0 || screenshot.height <= 0) return emptyList()
        return matcher.find(grayImage(screenshot, cornerRows(screenshot)), screenshot.height)
    }

    /**
     * The corner search never reads below the corner regions (22-25% of the
     * height, plus the refinement pad), so only those rows are converted:
     * about a quarter of the full-screen pixel buffer (review 2026-11-23).
     */
    private fun cornerRows(bitmap: Bitmap): Int {
        val bottom = CornerGeometry.cornerRegions(bitmap.width, bitmap.height).maxOfOrNull { it.bottom }
            ?: bitmap.height
        return (bottom + CORNER_ROW_MARGIN).coerceAtMost(bitmap.height)
    }

    /**
     * Per corner region, the best score of every template, plus where it was.
     * The debug command reports this so a field run shows *why* nothing matched
     * (e.g. "best 0.61, below 0.78") instead of an empty list.
     */
    fun bestPerRegion(screenshot: Bitmap): List<RegionBest> {
        val gray = grayImage(screenshot, cornerRows(screenshot))
        val hits = debugMatcher.find(gray, screenshot.height)
        val regions = CornerGeometry.cornerRegions(gray.width, screenshot.height)
        return regions.mapIndexed { index, region ->
            val best = hits.filter { it.regionIndex == index }.maxByOrNull { it.score }
            RegionBest(regionIndex = index, region = region, hit = best)
        }
    }

    /** The install card's "←", searched only in the region above "Install". */
    fun findBackArrow(screenshot: Bitmap, region: Box): GlyphHit? {
        val template = templates.firstOrNull { it.kind == "back" } ?: return null
        // Only the rows down to the region are needed (the install card's
        // area); the rest of the screen is never read.
        val rows = (region.bottom + CORNER_ROW_MARGIN).coerceAtMost(screenshot.height)
        return matcher.findInRegion(grayImage(screenshot, rows), template, region, 0.85)
    }

    /** The X of LINE 散步趣's event popup; kept out of the ad templates. */
    fun findEventPopupClose(screenshot: Bitmap): GlyphHit? {
        val template = popupClose ?: return null
        val region = LineWalkRules.eventPopupCloseRegion(screenshot.width, screenshot.height)
        val rows = (region.bottom + CORNER_ROW_MARGIN).coerceAtMost(screenshot.height)
        return matcher.findInRegion(
            grayImage(screenshot, rows), template, region, LineWalkRules.EVENT_POPUP_CLOSE_SCORE
        )
    }

    private val popupClose: GlyphTemplate? by lazy {
        loadTemplates(listOf("popup_close" to "templates/popup_close.png")).firstOrNull()
    }

    private fun loadTemplates(
        files: List<Pair<String, String>> = TEMPLATE_FILES
    ): List<GlyphTemplate> = files.mapNotNull { (kind, path) ->
        runCatching {
            context.assets.open(path).use { stream ->
                val bitmap = BitmapFactory.decodeStream(stream) ?: return@use null
                GlyphTemplate(kind, grayImage(bitmap), fromScreenTop = path in FROM_SCREEN_TOP, alsoLeft = path == SKIP_BAR)
            }
        }.getOrNull()
    }

    /** Gray copy of the top [rows] rows of [bitmap] (all of it by default). */
    private fun grayImage(bitmap: Bitmap, rows: Int = bitmap.height): GrayImage {
        val width = bitmap.width
        val height = rows.coerceIn(1, bitmap.height)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val gray = ByteArray(width * height)
        for (index in pixels.indices) {
            val color = pixels[index]
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            // ITU-R BT.601 weights, the same luminance OpenCV's IMREAD_GRAYSCALE
            // uses, so scores stay comparable with the PC recordings.
            val luma = (0.299 * r + 0.587 * g + 0.114 * b).roundToInt().coerceIn(0, 255)
            gray[index] = luma.toByte()
        }
        return GrayImage(width, height, gray)
    }

    companion object {
        /** Rows below the corner regions the refinement window may touch. */
        private const val CORNER_ROW_MARGIN = 32

        /**
         * Meta's ad in AppLovin has it in a pale disk at the top left, (83, 196)
         * (AHEALTH 2026-12-26: 5.5 minutes until the user pressed it). On 2163
         * recorded screens nothing else there scores above 0.73.
         */
        private const val SKIP_BAR = "templates/skip_bar.png"

        private val FROM_SCREEN_TOP = setOf(
            // Pangle's ">>" at y ~ 101 on its end card (AHEALTH, 2026-12-24).
            // The status bar scores 0.68 at most on 1321 recorded screens.
            "templates/next_circle.png",
            "templates/chevron_circle.png",
            "templates/thin_chevron.png",
            "templates/thin_close.png"
        )

        private val TEMPLATE_FILES = listOf(
            "next" to "templates/next_circle.png",
            // The bare "▶|" skip of InMobi / Fyber ads, cut from a BITWALK
            // screen (2026-11-13 14:55) where nothing else could close it.
            "next" to SKIP_BAR,
            // Mintegral's ">" in a dark circle, the only way out of its
            // playable "WI-FI 獎勵" ad (BITWALK, 2026-11-13 16:58).
            "next" to "templates/chevron_circle.png",
            // Mintegral's thin ">" and thin "X" with no circle, level with the
            // status bar (y ~ 88): BITWALK's MBRewardVideoActivity waited for
            // them until it timed out, again and again (2026-11-16 11:28).
            "next" to "templates/thin_chevron.png",
            "close" to "templates/close_circle.png",
            "close" to "templates/thin_close.png",
            // InMobi's "Ad 2 of 2" card: a dark X in a thin dark ring on white,
            // top left below the progress bars (BITWALK, 2026-11-17 09:20);
            // the white-on-dark close_circle scored nothing there.
            "close" to "templates/outline_close.png",
            // Fyber's bold X in a thin dark ring, top right below the ad's
            // black bar (~(1132, 421)); no other template scored above 0.25
            // there and the ad held BITWALK 60 s twice (2026-11-25 08:11, 08:23).
            "close" to "templates/ring_close.png",
            // InMobi's light, translucent disk with a dark X flush against the
            // top-left screen corner (centre ~(37, 37), half of it under the
            // status bar / rounded corner): every other template scored < 0.45
            // and the ad could not be closed by hand either (BITWALK,
            // 2026-11-25). Only the X is kept: the disk shows the ad through it.
            "close" to "templates/edge_close.png",
            "back" to "templates/back_arrow.png"
        )
    }
}

/** Best template match in one corner region; [hit] is null when none scored. */
data class RegionBest(val regionIndex: Int, val region: Box, val hit: GlyphHit?)
