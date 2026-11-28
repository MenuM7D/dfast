package dfast.app.ui.downloadcard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.view.ViewCompat
import com.google.android.material.color.MaterialColors

/** Dots on a line, one per real quality, best at the start edge; the chosen one is large and filled. Display only: taps go to the card. */
class QualityScaleView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    private var labels: List<String> = emptyList()
    private var selected = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity

    /** Only the preferred-quality ladder (sources without real levels) sets this: lowest rung on the left in every language, fill from the lowest up to the pick. */
    private var ladder = false

    fun set(l: List<String>, sel: Int) { labels = l; selected = sel; val was = ladder; ladder = false; onPick = null; if (was) requestLayout(); invalidate() }

    private var onPick: ((Int) -> Unit)? = null

    fun setLadder(l: List<String>, sel: Int, pick: ((Int) -> Unit)? = null) { labels = l; selected = sel; startSelected = sel; ladder = true; onPick = pick; requestLayout(); invalidate() }

    /** Ladder only: a tap or a drag along the bar picks a rung (the dot follows the finger, the pick is reported once when the finger lifts). Every other scale stays display-only and lets the card take the tap. */
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        if (!ladder || onPick == null || labels.size < 2) return super.onTouchEvent(e)
        fun rung(): Int { val pad = 24 * d; val slot = (width - 2 * pad) / (labels.size - 1); return Math.round((e.x - pad) / slot).coerceIn(0, labels.size - 1) }
        when (e.action) {
            android.view.MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); picked = rung(); selected = picked; invalidate() }
            android.view.MotionEvent.ACTION_MOVE -> { val r = rung(); if (r != selected) { selected = r; picked = r; invalidate() } }
            android.view.MotionEvent.ACTION_UP -> { parent?.requestDisallowInterceptTouchEvent(false); val r = rung(); selected = r; invalidate(); onPick?.invoke(r) }
            android.view.MotionEvent.ACTION_CANCEL -> { parent?.requestDisallowInterceptTouchEvent(false); selected = startSelected; invalidate() }
        }
        return true
    }
    private var picked = 0
    private var startSelected = 0

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), ((if (ladder) 76 else 52) * d).toInt())
    }

    override fun onDraw(cv: Canvas) {
        if (ladder) { drawLadder(cv); return }
        val n = labels.size; if (n < 2) return
        val rtl = ViewCompat.getLayoutDirection(this) == LAYOUT_DIRECTION_RTL
        val pad = 24 * d; val slot = (width - 2 * pad) / (n - 1)
        val line = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
        val on = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary)
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
        val soft = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val y = 12 * d
        fun x(i: Int) = if (rtl) width - pad - i * slot else pad + i * slot
        p.color = line; p.strokeWidth = 3 * d; cv.drawLine(x(0), y, x(n - 1), y, p)
        p.color = on; cv.drawLine(x(0), y, x(selected), y, p)
        for (i in 0 until n) {
            p.style = Paint.Style.FILL; p.color = if (i == selected) on else line
            cv.drawCircle(x(i), y, if (i == selected) 8 * d else 5 * d, p)
            // text always fits its slot: the size shrinks instead of being cut
            p.color = if (i == selected) ink else soft; p.textAlign = Paint.Align.CENTER
            p.isFakeBoldText = i == selected
            var size = 13 * sp; p.textSize = size
            val maxW = if (n > 1) slot * 0.95f else width.toFloat()
            while (p.measureText(labels[i]) > maxW && size > 8 * sp) { size -= 0.5f * sp; p.textSize = size }
            cv.drawText(labels[i], x(i), y + 8 * d + 16 * d + 2 * d, p)
        }
        p.isFakeBoldText = false
    }

    private fun drawLadder(cv: Canvas) {
        val n = labels.size; if (n < 2) return
        val pad = 24 * d; val slot = (width - 2 * pad) / (n - 1)
        val line = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant)
        val on = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary)
        val ring = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimaryContainer)
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface)
        val soft = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val dot = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutline)
        val y = 14 * d
        fun x(i: Int) = pad + i * slot
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 4 * d
        p.color = line; cv.drawLine(x(0), y, x(n - 1), y, p)
        p.color = on; if (selected > 0) cv.drawLine(x(0), y, x(selected), y, p)
        p.style = Paint.Style.FILL
        for (i in 0 until n) {
            if (i == selected) { p.color = ring; cv.drawCircle(x(i), y, 13 * d, p); p.color = on; cv.drawCircle(x(i), y, 7 * d, p) }
            else { p.color = if (i < selected) on else dot; cv.drawCircle(x(i), y, 3.5f * d, p) }
            p.color = if (i == selected) on else soft; p.textAlign = Paint.Align.CENTER
            p.isFakeBoldText = i == selected
            val parts = labels[i].split("\n")
            var size = 13 * sp
            val maxW = slot * 0.95f
            p.textSize = size
            while (parts.any { p.measureText(it) > maxW } && size > 8 * sp) { size -= 0.5f * sp; p.textSize = size }
            parts.forEachIndexed { k, t -> cv.drawText(t, x(i), y + 13 * d + 16 * d + k * (size + 2 * d), p) }
        }
        p.isFakeBoldText = false
    }
}
