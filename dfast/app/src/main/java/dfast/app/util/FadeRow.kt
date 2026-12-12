package dfast.app.util

import android.widget.HorizontalScrollView

/**
 * A row that can run past the edge gets a fade on whichever side still has content beyond it, so the last chip or
 * pill reads as continuing instead of as a word chopped in half. The side follows the scroll position, so the fade
 * lands on the overflow side in a left to right layout and in a right to left one alike, and it ends fully
 * transparent at the edge so no band is left behind. A row whose content fits shows no fade at all.
 */
fun HorizontalScrollView.fadeEdges(lengthDp: Int = 40): HorizontalScrollView = apply {
    isHorizontalScrollBarEnabled = false
    isHorizontalFadingEdgeEnabled = true
    setFadingEdgeLength((lengthDp * resources.displayMetrics.density).toInt())
}
