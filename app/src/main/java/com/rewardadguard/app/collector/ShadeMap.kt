package com.rewardadguard.app.collector

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A coarse HSV sample of the screen, kept beside the text boxes of a
 * [Snapshot].
 *
 * The collector decides whether a reward button is greyed out from pixels, not
 * from the accessibility tree: HAHAGO's completed 簽到 / 前往 buttons stay
 * enabled as nodes and are only told apart by their grey background (2026-12-02).
 * Samples are taken every [step] pixels so a full screen costs a few tens of
 * kilobytes, not another bitmap.
 */
class ShadeMap(
    val width: Int,
    val height: Int,
    val step: Int,
    private val saturation: ByteArray,
    private val value: ByteArray
) {

    val columns: Int get() = (width + step - 1) / step
    val rows: Int get() = (height + step - 1) / step

    /** HSV saturation, 0.0 (grey) to 1.0 (pure colour). */
    fun saturationAt(column: Int, row: Int): Double =
        (saturation[row * columns + column].toInt() and 0xFF) / 255.0

    /** HSV value (brightness), 0.0 (black) to 1.0 (white). */
    fun valueAt(column: Int, row: Int): Double =
        (value[row * columns + column].toInt() and 0xFF) / 255.0

    companion object {
        /** The default sampling distance: small enough for a button, cheap enough per frame. */
        const val DEFAULT_STEP = 8

        /** Builds a map from full-resolution ARGB pixels (tests and fixtures). */
        fun fromArgb(width: Int, height: Int, step: Int, pixels: IntArray): ShadeMap {
            require(width > 0 && height > 0 && step > 0)
            require(pixels.size >= width * height)
            val columns = (width + step - 1) / step
            val rows = (height + step - 1) / step
            val saturation = ByteArray(columns * rows)
            val value = ByteArray(columns * rows)
            for (row in 0 until rows) {
                val y = min(row * step, height - 1)
                for (column in 0 until columns) {
                    val x = min(column * step, width - 1)
                    val color = pixels[y * width + x]
                    val r = (color shr 16) and 0xFF
                    val g = (color shr 8) and 0xFF
                    val b = color and 0xFF
                    val hi = max(r, max(g, b))
                    val lo = min(r, min(g, b))
                    val hsvSaturation = if (hi == 0) 0.0 else (hi - lo).toDouble() / hi
                    val index = row * columns + column
                    saturation[index] = (hsvSaturation * 255.0).roundToInt().toByte()
                    value[index] = hi.toByte()
                }
            }
            return ShadeMap(width, height, step, saturation, value)
        }
    }
}

/** How many of a button's background pixels are mid-grey, and how saturated they are. */
data class GreyVerdict(
    val samples: Int,
    val greyFraction: Double,
    val medianSaturation: Double
) {
    val isGrey: Boolean
        get() = samples >= GreyButtons.MIN_SAMPLES &&
            greyFraction >= GreyButtons.MIN_GREY_FRACTION &&
            medianSaturation <= GreyButtons.MAX_SATURATION
}

/**
 * Decides whether a reward label sits on a greyed-out (done) button.
 *
 * Only the button's background is sampled: text pixels (the OCR boxes inside
 * the button) and near-white page pixels are skipped, because white text on a
 * grey pill and a white page around an orange pill would otherwise both read as
 * low saturation. HAHAGO's orange 領取 must keep being tapped.
 */
object GreyButtons {

    /** Saturation at or below this is a grey/done button. */
    const val MAX_SATURATION = 0.15

    /** At least this share of the sampled background must be mid-grey. */
    const val MIN_GREY_FRACTION = 0.5

    /** Fewer background pixels than this prove nothing. */
    const val MIN_SAMPLES = 20

    /** Page white: both low saturation and near-full brightness. */
    private const val WHITE_SATURATION = 0.08
    private const val WHITE_VALUE = 0.94

    /** Below this brightness a pixel is dark text or a border, not a grey button. */
    private const val DARK_VALUE = 0.35

    /** An "OCR text" box larger than this share of the button is the button, not its glyphs. */
    private const val MAX_TEXT_AREA_SHARE = 0.6

    /**
     * Padding applied when a tight OCR label box (e.g. HAHAGO home's circular
     * 2k/4k/10k milestones) has fewer than [MIN_SAMPLES] background pixels
     * inside the text box itself (2026-12-07). White page background outside
     * the circle is still skipped by [WHITE_SATURATION]/[WHITE_VALUE].
     */
    private const val SMALL_BOX_EXPAND_PX = 20

    fun verdict(snapshot: Snapshot, bounds: Box): GreyVerdict? {
        val shade = snapshot.shade ?: return null
        if (shade.width != snapshot.width || shade.height != snapshot.height) return null
        val direct = sampleVerdict(snapshot, shade, bounds) ?: return null
        if (direct.samples >= MIN_SAMPLES) return direct
        val expanded = Box(
            left = (bounds.left - SMALL_BOX_EXPAND_PX).coerceAtLeast(0),
            top = (bounds.top - SMALL_BOX_EXPAND_PX).coerceAtLeast(0),
            right = (bounds.right + SMALL_BOX_EXPAND_PX).coerceAtMost(snapshot.width),
            bottom = (bounds.bottom + SMALL_BOX_EXPAND_PX).coerceAtMost(snapshot.height)
        )
        return sampleVerdict(snapshot, shade, expanded) ?: direct
    }

    private fun sampleVerdict(snapshot: Snapshot, shade: ShadeMap, bounds: Box): GreyVerdict? {
        // Exclude the glyphs, not a box that happens to cover the whole button
        // (OCR sometimes returns the button rectangle; excluding it would leave
        // no background to judge).
        val buttonArea = bounds.area.toLong()
        val textBounds = snapshot.boxesFrom(TextSource.OCR)
            .map { it.bounds }
            .filter { it.area.toLong() <= buttonArea * MAX_TEXT_AREA_SHARE }
        val firstColumn = (bounds.left.coerceAtLeast(0)) / shade.step
        val lastColumn = ((bounds.right - 1).coerceAtMost(shade.width - 1)) / shade.step
        val firstRow = (bounds.top.coerceAtLeast(0)) / shade.step
        val lastRow = ((bounds.bottom - 1).coerceAtMost(shade.height - 1)) / shade.step
        if (firstColumn > lastColumn || firstRow > lastRow) return null
        val saturations = ArrayList<Double>()
        var grey = 0
        for (row in firstRow..lastRow) {
            val y = min(row * shade.step, shade.height - 1)
            for (column in firstColumn..lastColumn) {
                val x = min(column * shade.step, shade.width - 1)
                if (!bounds.contains(x, y)) continue
                if (textBounds.any { it.contains(x, y) }) continue
                val saturation = shade.saturationAt(column, row)
                val value = shade.valueAt(column, row)
                if (saturation < WHITE_SATURATION && value >= WHITE_VALUE) continue
                saturations.add(saturation)
                if (saturation <= MAX_SATURATION && value >= DARK_VALUE) grey++
            }
        }
        if (saturations.isEmpty()) return GreyVerdict(0, 0.0, 1.0)
        saturations.sort()
        val median = saturations[saturations.size / 2]
        return GreyVerdict(saturations.size, grey.toDouble() / saturations.size, median)
    }
}
