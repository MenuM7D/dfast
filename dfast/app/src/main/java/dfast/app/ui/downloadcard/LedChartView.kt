package dfast.app.ui.downloadcard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max

/** DFast quality chart: one column of LED cells per quality. Lit cells encode the size. Solid colours only. */
class LedChartView @JvmOverloads constructor(private val ctx: Context, a: AttributeSet? = null) : View(ctx, a) {
    class Col(val label: String, val sizeText: String, val frac: Float, val tag: String = "")

    private var cols: List<Col> = emptyList()
    var index = 0
        private set
    var onChange: (Int) -> Unit = {}
    private val accent = 0xFF8E7CFF.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // The page ink is dark on a light page and white on a dark one, so a DARK ink means the light theme. This test was
    // inverted (> 0.5): the light theme took the dark-theme palette, which is white text on the light card.
    // Option A: the chart follows the theme. A dark theme keeps the exact LED palette it has today; a light
    // theme draws the same chart from the theme ink at low alpha, so columns, size labels and tags are readable
    // on the near-white card instead of white on white.
    private val lightTheme: Boolean by lazy {
        androidx.core.graphics.ColorUtils.calculateLuminance(dfast.app.util.OrbitColors.ink(ctx)) < 0.5
    }
    private fun a(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)
    private val ink get() = dfast.app.util.OrbitColors.ink(ctx)
    private val cellOff get() = if (lightTheme) a(ink, 0x16) else 0xFF23222F.toInt()
    private val cellOn get() = if (lightTheme) a(ink, 0x5C) else 0xFF5A5878.toInt()
    private val sizeSel get() = if (lightTheme) ink else 0xFFFFFFFF.toInt()
    private val sizeOff get() = if (lightTheme) a(ink, 0x99) else 0x99FFFFFF.toInt()
    private val labelSel get() = if (lightTheme) dfast.app.util.OrbitColors.accentText(ctx) else accent
    private val labelOff get() = if (lightTheme) a(ink, 0xB3) else 0xB3FFFFFF.toInt()
    private val tagBgSel get() = 0x558E7CFF
    private val tagBgOff get() = if (lightTheme) a(ink, 0x14) else 0x22FFFFFF
    private val tagTxtSel get() = if (lightTheme) ink else 0xEEFFFFFF.toInt()
    private val tagTxtOff get() = if (lightTheme) a(ink, 0x99) else 0x99FFFFFF.toInt()
    private fun d(n: Float) = n * resources.displayMetrics.density
    private val cells = 9

    fun setColumns(l: List<Col>, selected: Int) {
        cols = l; index = selected.coerceIn(0, max(0, l.size - 1)); invalidate()
    }

    /**
     * The extractor came back with nothing: the columns keep their sizes (they are real arithmetic) but they must stop
     * looking like something to tap. Dimmed and deaf, so the state lands at a glance instead of after a try.
     */
    var unavailable = false
        private set

    fun setUnavailable(v: Boolean) {
        if (unavailable == v) return
        unavailable = v; invalidate()
    }

    private fun slotW() = (width - d(8f)) / max(1, cols.size).coerceAtLeast(4)
    private fun colX(i: Int): Float {
        val n = max(cols.size, 1)
        val w = (width - d(8f)) / max(n, 4)
        val total = w * n
        return (width - total) / 2f + w * (i + 0.5f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (cols.isEmpty() || unavailable) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> parent.requestDisallowInterceptTouchEvent(false)
        }
        var best = 0; var bd = Float.MAX_VALUE
        for (i in cols.indices) { val dd = abs(e.x - colX(i)); if (dd < bd) { bd = dd; best = i } }
        if (best != index) { index = best; invalidate(); onChange(best); performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        if (cols.isEmpty()) return
        // dimmed as a whole when unavailable: the sizes stay readable, the tiles stop reading as buttons
        if (unavailable) canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), 0x66)
        val topText = d(28f)
        val hasTags = cols.any { it.tag.isNotEmpty() }
        val bottomText = if (hasTags) d(56f) else d(26f)
        val area = height - topText - bottomText
        val cellH = area / cells
        val gap = d(3f)
        val cw = (slotW() * 0.56f).coerceAtMost(d(40f))
        for (i in cols.indices) {
            val col = cols[i]
            val x = colX(i)
            val sel = i == index
            val lit = (col.frac * cells).toInt().coerceIn(1, cells)
            for (k in 0 until cells) {
                val top = topText + area - (k + 1) * cellH + gap / 2
                val bot = topText + area - k * cellH - gap / 2
                if (k < lit) {
                    if (sel) {
                        paint.color = 0x338E7CFF
                        canvas.drawRoundRect(x - cw / 2 - d(3f), top - d(2f), x + cw / 2 + d(3f), bot + d(2f), d(6f), d(6f), paint)
                    }
                    paint.color = if (sel) accent else cellOn
                } else paint.color = cellOff
                canvas.drawRoundRect(x - cw / 2, top, x + cw / 2, bot, d(4f), d(4f), paint)
            }
            paint.textAlign = Paint.Align.CENTER
            paint.isFakeBoldText = sel
            paint.textSize = d(if (sel) 13f else 11f)
            paint.color = if (sel) sizeSel else sizeOff
            // every size sits in one row above the columns, never on a cell: over the dark unlit cells it was cramped and, in the light theme, unreadable
            canvas.drawText(col.sizeText, x, topText - d(10f), paint)
            paint.textSize = d(if (sel) 14f else 12f)
            paint.color = if (sel) labelSel else labelOff
            canvas.drawText(col.label, x, if (hasTags) topText + area + d(20f) else height - d(6f), paint)
            paint.isFakeBoldText = false
            if (col.tag.isNotEmpty()) {
                paint.textSize = d(10.5f)
                val tw = paint.measureText(col.tag)
                val ty = topText + area + d(30f)
                paint.color = if (sel) tagBgSel else tagBgOff
                canvas.drawRoundRect(x - tw / 2 - d(7f), ty, x + tw / 2 + d(7f), ty + d(18f), d(9f), d(9f), paint)
                paint.color = if (sel) tagTxtSel else tagTxtOff
                canvas.drawText(col.tag, x, ty + d(13f), paint)
            }
        }
        if (unavailable) canvas.restore()
    }
}

/** Tiny 5-cell meter used in the "more formats" rows. */
class LedMeterView @JvmOverloads constructor(c: Context, a: AttributeSet? = null) : View(c, a) {
    var frac = 0.5f
    var on = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun d(n: Float) = n * resources.displayMetrics.density
    override fun onDraw(canvas: Canvas) {
        val n = 5
        val lit = (frac * n).toInt().coerceIn(1, n)
        val w = d(5f); val gap = d(3f)
        for (k in 0 until n) {
            val h = d(6f + k * 3f)
            val x = k * (w + gap)
            paint.color = if (k < lit) (if (on) 0xFF8E7CFF.toInt() else 0xFF5A5878.toInt()) else 0xFF23222F.toInt()
            canvas.drawRoundRect(x, height - h, x + w, height.toFloat(), d(2f), d(2f), paint)
        }
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(d(37f).toInt(), d(24f).toInt())
}
