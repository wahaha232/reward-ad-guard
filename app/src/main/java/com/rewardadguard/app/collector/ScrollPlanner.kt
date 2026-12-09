package com.rewardadguard.app.collector

/**
 * Where to swipe a page sideways or up without touching the floating panel.
 *
 * 2026-12-09: AHEALTH's 步行 coin strip (領取步數點數, one coin per 500
 * steps) was never scrolled. The fixed sideways swipe ended at 15% of the
 * width and 36% of the height, right on the floating panel parked on the
 * left edge; [Actor.swipe] refused it ("path touches the floating controls")
 * and the tab was given up as empty after the first screen. With 22,778
 * steps (about 45 coins) only the 11 already on screen were collected.
 *
 * Pure so it can be tested: the panel box comes in as an argument.
 */
object ScrollPlanner {

    data class Path(val x1: Int, val y1: Int, val x2: Int, val y2: Int)

    /** Margin kept around the panel; matches [FloatingControls.covers]. */
    const val PANEL_MARGIN = 24

    /** Extra gap so the finger never lands on the margin's edge. */
    private const val GAP = 16

    /**
     * A right-to-left swipe at [atY] (fraction of [h]) moving the content
     * left, or null when no path of at least 30% of the width avoids [panel].
     * Tries the asked height first, then a little above and below it.
     */
    fun horizontal(w: Int, h: Int, atY: Double, panel: Box?): Path? {
        val minLength = (w * 0.30).toInt()
        for (offset in Y_OFFSETS) {
            val y = (h * (atY + offset)).toInt()
            if (y <= 0 || y >= h) continue
            var startX = (w * 0.85).toInt()
            var endX = (w * 0.15).toInt()
            if (panel != null && y in (panel.top - PANEL_MARGIN)..(panel.bottom + PANEL_MARGIN)) {
                val left = panel.left - PANEL_MARGIN
                val right = panel.right + PANEL_MARGIN
                if (right in endX..startX || left in endX..startX || (left <= endX && right >= startX)) {
                    // Keep to the wider free side of the panel.
                    val freeRight = startX - (right + GAP)
                    val freeLeft = (left - GAP) - endX
                    if (freeRight >= freeLeft) {
                        endX = maxOf(endX, right + GAP)
                    } else {
                        startX = minOf(startX, left - GAP)
                    }
                }
            }
            if (startX - endX >= minLength) return Path(startX, y, endX, y)
        }
        return null
    }

    /**
     * A bottom-to-top swipe (content moves up) right of centre, moved to the
     * other side when the panel sits on that column.
     */
    fun vertical(w: Int, h: Int, panel: Box?): Path? {
        val y1 = (h * 0.72).toInt()
        val y2 = (h * 0.32).toInt()
        for (fx in X_FRACTIONS) {
            val x = (w * fx).toInt()
            val blocked = panel != null &&
                x in (panel.left - PANEL_MARGIN)..(panel.right + PANEL_MARGIN) &&
                (panel.bottom + PANEL_MARGIN) >= y2 && (panel.top - PANEL_MARGIN) <= y1
            if (!blocked) return Path(x, y1, x, y2)
        }
        return null
    }

    private val Y_OFFSETS = listOf(0.0, -0.03, 0.03, -0.06, 0.06)
    private val X_FRACTIONS = listOf(0.7, 0.85, 0.5, 0.3)
}
