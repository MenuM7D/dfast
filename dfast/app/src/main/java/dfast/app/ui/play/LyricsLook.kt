package dfast.app.ui.play

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.util.AttributeSet
import android.util.LruCache
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.squareup.picasso.Picasso
import dfast.app.util.CoverGlass
import dfast.app.util.CoverStore

/**
 * What a cover gives a lyrics surface: the blurred wash and the colour the sung line fills with.
 * Both the player's lyrics page and the download card's lyrics sheet draw these, so the two look the same.
 */
class LyricsArt(val wash: Bitmap, val accent: Int)

/** Reads a song's cover into a wash and a colour, once per cover address. Never per frame. */
object LyricsCover {
    /** the accent the app already uses when a song has no cover colour to take */
    val ACCENT_DEFAULT = 0xFF9D86FF.toInt()

    private val cache = LruCache<String, LyricsArt>(6)

    /** Blocking: call it on an IO thread. Null when the song has no cover, or the cover cannot be read. */
    fun load(context: Context, url: String): LyricsArt? {
        if (url.isBlank()) return null
        cache.get(url)?.let { return it }
        val src = CoverStore.resolve(context, url)
        val cover = runCatching { Picasso.get().load(src).resize(256, 256).centerCrop().get() }.getOrNull() ?: return null
        val small = Bitmap.createScaledBitmap(cover, 64, 64, true)
        val px = IntArray(64 * 64)
        small.getPixels(px, 0, 64, 0, 0, 64, 64)
        val accent = CoverGlass.palette(px, ACCENT_DEFAULT)[0]
        // the blur: shrink the cover to almost nothing and let the screen stretch it back
        val wash = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(small, 8, 8, true), 48, 48, true)
        val art = LyricsArt(wash, accent)
        cache.put(url, art)
        return art
    }
}

/**
 * One lyric line. The words are drawn once in the line's own colour, then again in the cover's colour clipped to the
 * part already sung, with a dot riding the edge. The fill follows the line's own reading direction: Arabic fills from
 * the right, English from the left.
 */
class FillLine(context: Context, attrs: AttributeSet? = null) : TextView(context, attrs) {
    var progress = 0f
        set(v) { val c = v.coerceIn(0f, 1f); if (c != field) { field = c; invalidate() } }
    var fillColor = LyricsCover.ACCENT_DEFAULT
        set(v) { if (v != field) { field = v; invalidate() } }

    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val p = progress
        if (p <= 0f) return
        val lay = layout ?: return
        if (lay.lineCount <= 0) return
        var left = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        for (i in 0 until lay.lineCount) {
            left = minOf(left, lay.getLineLeft(i))
            right = maxOf(right, lay.getLineRight(i))
        }
        val w = right - left
        if (w <= 0f) return
        val fromRight = isRtl(text)
        val edge = if (fromRight) right - w * p else left + w * p
        val keep = paint.color
        paint.color = fillColor
        canvas.save()
        canvas.translate(compoundPaddingLeft.toFloat(), extendedPaddingTop.toFloat())
        canvas.clipRect(if (fromRight) edge else left, 0f, if (fromRight) right else edge, lay.height.toFloat())
        lay.draw(canvas)
        canvas.restore()
        paint.color = keep
        if (p < 0.995f) {
            dot.color = fillColor
            canvas.drawCircle(compoundPaddingLeft + edge, extendedPaddingTop + lay.height / 2f, 3f * resources.displayMetrics.density, dot)
        }
    }

    /** A line written in Arabic, Hebrew or another right-to-left script fills from the right. */
    private fun isRtl(s: CharSequence) = rtlChars.containsMatchIn(s)

    private companion object {
        val rtlChars = Regex("[\\u0590-\\u08FF\\uFB1D-\\uFDFF\\uFE70-\\uFEFF]")
    }
}

/**
 * The list of words with its foot dissolved into the page. The fade is a mask on the words themselves, not a strip of
 * colour drawn over them, so it fades into whatever is behind (the cover wash or the gradient) and cannot appear as a
 * band of its own.
 */
class FadeBox(context: Context, private val fadePx: Int) : FrameLayout(context) {
    private val mask = Paint(Paint.ANTI_ALIAS_FLAG)
    private val into = PorterDuffXfermode(PorterDuff.Mode.DST_IN)

    override fun dispatchDraw(canvas: Canvas) {
        val h = height.toFloat()
        if (h <= 0f || fadePx <= 0) { super.dispatchDraw(canvas); return }
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), h, null)
        super.dispatchDraw(canvas)
        mask.shader = android.graphics.LinearGradient(0f, h - fadePx, 0f, h, 0xFF000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        mask.xfermode = into
        canvas.drawRect(0f, 0f, width.toFloat(), h, mask)
        mask.xfermode = null
        canvas.restoreToCount(layer)
    }
}

/** A song's cover as a circle: the square thumbnail is clipped on the way to the screen, so no second bitmap is made. */
class CircleCover(context: Context, attrs: AttributeSet? = null) : ImageView(context, attrs) {
    private val clip = Path()

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) { super.onDraw(canvas); return }
        clip.reset()
        clip.addCircle(width / 2f, height / 2f, minOf(width, height) / 2f, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clip)
        super.onDraw(canvas)
        canvas.restoreToCount(save)
    }
}
