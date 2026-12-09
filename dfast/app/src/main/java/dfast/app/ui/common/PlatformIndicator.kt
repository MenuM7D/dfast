package dfast.app.ui.common

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import dfast.app.R
import dfast.app.util.OIcons
import dfast.app.util.OrbitColors

/**
 * The platform indicator that sits inside a search field on the right: the current platform's own brand mark
 * and a caret. Tapping it opens the three platforms as a menu anchored under the indicator, the current one
 * marked. One implementation, used by the Home search bar and by the results bar, so the two cannot drift.
 *
 * The menu is a vertical list rather than three labels in one row: a long locale then wraps inside its own row
 * instead of being squeezed, and no label is ever cut off.
 */
object PlatformIndicator {
    const val YT = "ytsearch"
    const val YTM = "ytsearchmusic"
    const val SC = "scsearch"
    val ALL = listOf(YT, YTM, SC)

    fun markRes(value: String): Int = when (value) {
        YTM -> R.drawable.ic_brand_youtubemusic
        SC -> R.drawable.ic_brand_soundcloud
        else -> R.drawable.ic_brand_youtube
    }

    /** The YouTube Music glyph is a ring drawn in the middle half of its viewport, so at the same size it reads about
     *  half as big as the YouTube and SoundCloud marks. Scaling the view (not the shared drawable) evens the three. */
    fun evenMark(img: ImageView, value: String) { val k = if (value == YTM) 1.7f else 1f; img.scaleX = k; img.scaleY = k }

    /** The platform's name as the app already spells it, from the same array the chips and settings read. */
    fun label(c: Context, value: String): String {
        val names = c.resources.getStringArray(R.array.search_engines)
        val vals = c.resources.getStringArray(R.array.search_engines_values)
        val i = vals.indexOf(value)
        return if (i in names.indices) names[i] else "YouTube"
    }

    /** The indicator itself: mark + caret. No new strings, so nothing to translate. */
    fun view(c: Context, value: String, onClick: () -> Unit): LinearLayout {
        val d = c.resources.displayMetrics.density
        val v = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((6 * d).toInt(), 0, (4 * d).toInt(), 0)
            isClickable = true
            isFocusable = true
            val tv = TypedValue()
            c.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
            if (tv.resourceId != 0) setBackgroundResource(tv.resourceId)
            setOnClickListener { onClick() }
            tag = value
            contentDescription = label(c, value)
        }
        v.addView(ImageView(c).apply {
            setImageResource(markRes(value)); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER
            // the brand glyphs ship white, which disappears inside the light pill. They follow the page ink through the
            // image tint, the same way the platform chips tinted theirs, so one theme drives every mark on the screen.
            setImageTintList(android.content.res.ColorStateList.valueOf(OrbitColors.ink(c)))
            evenMark(this, value)
        }, LinearLayout.LayoutParams((20 * d).toInt(), (20 * d).toInt()))
        val caret = OIcons.view(c, R.drawable.ic_o_chevron, 12, OrbitColors.inkSoft(c), 0) {}
        caret.rotation = 90f
        v.addView(caret, LinearLayout.LayoutParams((14 * d).toInt(), (14 * d).toInt()).apply { marginStart = (3 * d).toInt() })
        return v
    }

    fun refresh(v: LinearLayout, value: String) {
        v.tag = value
        v.contentDescription = label(v.context, value)
        (v.getChildAt(0) as? ImageView)?.let {
            it.setImageResource(markRes(value))
            it.setImageTintList(android.content.res.ColorStateList.valueOf(OrbitColors.ink(v.context)))
            evenMark(it, value)
        }
    }

    fun showMenu(anchor: View, current: String, onPick: (String) -> Unit) {
        val c = anchor.context
        val d = c.resources.displayMetrics.density
        val night = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val card = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 18 * d
                setColor(if (night) 0xFF1A1728.toInt() else 0xFFFFFFFF.toInt())
                setStroke((1 * d).toInt().coerceAtLeast(1), OrbitColors.stroke(c))
            }
        }
        val pop = PopupWindow(card, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            isFocusable = true
            elevation = 12 * d
        }
        pop.setBackgroundDrawable(GradientDrawable()) // so a touch outside the menu dismisses it
        ALL.forEach { value ->
            val on = value == current
            val row = LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((10 * d).toInt(), (11 * d).toInt(), (10 * d).toInt(), (11 * d).toInt())
                background = GradientDrawable().apply {
                    cornerRadius = 13 * d
                    setColor(if (on) OrbitColors.glass2(c) else 0x00000000)
                }
                setOnClickListener { pop.dismiss(); if (!on) onPick(value) }
            }
            row.addView(ImageView(c).apply {
                setImageResource(markRes(value))
                setImageTintList(android.content.res.ColorStateList.valueOf(OrbitColors.ink(c)))
                evenMark(this, value)
            }, LinearLayout.LayoutParams((18 * d).toInt(), (18 * d).toInt()))
            row.addView(TextView(c).apply {
                text = label(c, value)
                textSize = 14f
                setTextColor(OrbitColors.ink(c))
                if (on) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((10 * d).toInt(), 0, (14 * d).toInt(), 0)
            })
            if (on) row.addView(OIcons.view(c, R.drawable.ic_o_check, 16, OrbitColors.accentText(c), 0) {})
            card.addView(row)
        }
        // measured against the screen, never a fixed width: a long label wraps inside its row instead of clipping
        val max = c.resources.displayMetrics.widthPixels - (32 * d).toInt()
        card.measure(View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val w = card.measuredWidth
        card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        pop.width = w
        pop.height = card.measuredHeight
        // the menu's end edge lines up with the indicator's end edge, so it grows inward and never touches the screen edge
        pop.showAsDropDown(anchor, 0, (6 * d).toInt(), Gravity.END)
    }
}
