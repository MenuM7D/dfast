package dfast.app.ui.home

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.LifecycleOwner
import androidx.preference.PreferenceManager
import androidx.core.content.edit
import dfast.app.R
import dfast.app.util.GoogleAccount
import dfast.app.util.OrbitColors
import dfast.app.util.fadeEdges

/** Home top tabs: Search, YouTube, Music, Subscriptions (signed in only), More. */
object HomeTabs {
    private var selected = "search"
    /** the tab that was open before the current one, so the slide knows which way to go */
    private var lastShown = "search"
    private val order = listOf("search", "yt", "music", "sc", "subs", "more")
    /** told which tab is now open, so the search bar's platform mark can follow it */
    var onSelect: ((String) -> Unit)? = null
    fun select(tab: String) { selected = tab; onSelect?.invoke(tab) }

    /**
     * Whether animations should run. [android.animation.ValueAnimator.areAnimatorsEnabled] is API 26 and the app
     * supports API 24, where calling it throws NoSuchMethodError - on Android 7 that took the home screen down on
     * its very first attach. Below 26 the same question is answered by the animator duration scale, which is
     * exactly what that method reports: zero means animations are off.
     */
    private fun animatorsOn(c: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 26) android.animation.ValueAnimator.areAnimatorsEnabled()
        else android.provider.Settings.Global.getFloat(c.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    /** the tab he is on, so a search started from it can use that platform */
    val active: String get() = selected

    // the three platforms search offers; the rest are gone from search and from this list
    private val platforms = listOf("YouTube" to true, "YouTube Music" to true, "SoundCloud" to true)

    /** steps a value from 0 to 1 on the main looper, so a press can follow its own curve */
    private fun runOn(dur: Long, step: (Float) -> Unit, done: () -> Unit) {
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        val t0 = android.os.SystemClock.uptimeMillis()
        val tick = object : Runnable {
            override fun run() {
                val t = ((android.os.SystemClock.uptimeMillis() - t0).toFloat() / dur).coerceIn(0f, 1f)
                step(t)
                if (t < 1f) h.postDelayed(this, 16L) else done()
            }
        }
        h.post(tick)
    }
    /** P-C: a spring settle, the pill overshooting a little and coming back, 240 ms in total. */
    private fun pressSpring(v: View) = runOn(240L, { t ->
        val k = 1f + 0.05f * kotlin.math.sin(Math.PI * t).toFloat() * (1f - t)
        v.scaleX = k; v.scaleY = k
    }, { v.scaleX = 1f; v.scaleY = 1f })

    private const val WIDTH_MS = 240L
    /**
     * Shared by all three press variants: the width the pill settles at, measured from the real label in its
     * final state instead of computed from font metrics, so Arabic text cannot clip at the end of the change.
     */
    private fun targetWidth(pill: View, word: View): Int {
        val keep = word.alpha
        word.alpha = 1f
        val ws = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        pill.measure(ws, ws)
        val w = pill.measuredWidth
        word.alpha = keep
        return if (w > 0) w else pill.width
    }
    /**
     * The pill's own width animates instead of jumping, so the outline never pops. Width only: the strip's own
     * layout direction decides which edge moves, so this stays RTL-correct without any left/right arithmetic.
     */
    private fun widthTo(pill: View, from: Int, to: Int, done: () -> Unit) {
        runOn(WIDTH_MS, { t ->
            val e = 1f - (1f - t) * (1f - t)
            val lp = pill.layoutParams as LinearLayout.LayoutParams
            lp.width = (from + (to - from) * e).toInt()
            pill.layoutParams = lp
        }, done)
    }

    fun build(ctx: Context, owner: LifecycleOwner, onTopic: (String) -> Unit): LinearLayout {
        val d = ctx.resources.displayMetrics.density
        val signed = GoogleAccount.isSignedIn(ctx)
        val tabs = arrayListOf("search" to ctx.getString(R.string.o_tab_search), "yt" to "YouTube", "music" to ctx.getString(R.string.o_tab_music), "sc" to "SoundCloud")
        if (signed) tabs.add("subs" to ctx.getString(R.string.o_tab_subs))
        tabs.add("more" to ctx.getString(R.string.o_tab_more))
        if (tabs.none { it.first == selected }) selected = "search"

        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val content = FrameLayout(ctx)
        val strip = LinearLayout(ctx).apply { setPadding((12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt(), (8 * d).toInt()) }
        // option C: every tab is its mark alone; the open one carries its label beside it.
        // Spacing, in dp: pill edge -> mark 11, mark 18, mark -> word 8, word -> far edge 14 (only while open).
        val pills = LinkedHashMap<String, Triple<LinearLayout, ImageView, TextView>>()

        fun paint() {
            pills.forEach { (k, p) ->
                val on = k == selected
                val pill = p.first
                pill.background = GradientDrawable().apply { cornerRadius = 1000f; setColor(if (on) 0xFF9D86FF.toInt() else OrbitColors.glass2(ctx)) }
                pill.setPadding(
                    ((if (on) 11 else 8) * d).toInt(), 0,
                    ((if (on) 14 else 8) * d).toInt(), 0)
                p.third.visibility = if (on) View.VISIBLE else View.GONE
                // P-C: the word waits for the width to land, then fades in over 120 ms, so the pill settles first.
                if (on && p.third.alpha < 1f) {
                    p.third.alpha = 0f
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        runOn(120L, { t -> p.third.alpha = t }, { p.third.alpha = 1f })
                    }, 240L)
                } else if (!on) p.third.alpha = 0f
                p.third.setTextColor(0xFF14102E.toInt())
                // The word is laid out at its final single-line width for the whole change, so it cannot reflow
                // while the pill is still narrow: the pill grows over it and clips it instead.
                val tw = p.third.layoutParams as LinearLayout.LayoutParams
                if (on) {
                    val wpx = kotlin.math.ceil(p.third.paint.measureText(p.third.text.toString())).toInt() + 2
                    if (tw.width != wpx) { tw.width = wpx; p.third.layoutParams = tw }
                } else if (tw.width != LinearLayout.LayoutParams.WRAP_CONTENT) {
                    tw.width = LinearLayout.LayoutParams.WRAP_CONTENT
                    p.third.layoutParams = tw
                }
                pill.clipChildren = true
                val lp = pill.layoutParams as LinearLayout.LayoutParams
                // the pill's width animates to exactly the value the layout would produce, then hands back to WRAP_CONTENT
                val target = if (on) targetWidth(pill, p.third) else (34 * d).toInt()
                val fromW = if (lp.width > 0) lp.width else pill.width
                if (fromW <= 0 || fromW == target) {
                    lp.width = if (on) LinearLayout.LayoutParams.WRAP_CONTENT else (34 * d).toInt()
                    pill.layoutParams = lp
                    pill.requestLayout()
                } else {
                    lp.width = fromW
                    pill.layoutParams = lp
                    widthTo(pill, fromW, target) {
                        val l2 = pill.layoutParams as LinearLayout.LayoutParams
                        l2.width = if (on) LinearLayout.LayoutParams.WRAP_CONTENT else (34 * d).toInt()
                        pill.layoutParams = l2
                        pill.requestLayout()
                    }
                }
            }
        }
        // Keep only the YouTube page for this home view. Pull-to-refresh and recreation build a new HomeTabs.
        var youtubePage: View? = null
        fun page(): View = when (selected) {
            "search" -> searchPage(ctx)
            "yt" -> youtubePage ?: HomeFeed.build(ctx, owner, onTopic, "yt").also { youtubePage = it }
            "music" -> HomeFeed.build(ctx, owner, onTopic, "music")
            "sc" -> HomeFeed.build(ctx, owner, onTopic, "sc")
            "subs" -> HomeFeed.build(ctx, owner, onTopic, "subs")
            else -> morePage(ctx)
        }
        fun resetPage(view: View) {
            view.animate().withEndAction(null).cancel()
            view.translationX = 0f
            view.alpha = 1f
        }
        fun swap() {
            val next = page()
            resetPage(next)
            content.removeAllViews()
            content.addView(next)
        }
        fun still(): Boolean = animatorsOn(ctx)
        // OPTION B, directional slide. The pages move sideways the way the strip runs: the incoming
        // page comes in from the side its own tab sits on and the outgoing one leaves the other way, each
        // over a third of the width, both fading at the same time. Direction is the point: he always knows
        // whether he went right or left.
        fun show() {
            val from = lastShown
            lastShown = selected
            // A second tap can land while a cross-fade is still running. Keep only the page on top and drop
            // anything an earlier animation left behind, so a stranded page tree can never stack up here.
            while (content.childCount > 1) {
                val obsolete = content.getChildAt(0)
                resetPage(obsolete)
                content.removeView(obsolete)
            }
            val old = if (content.childCount > 0) content.getChildAt(0) else null
            val w = content.width
            if (old == null || w <= 0 || !still()) { swap(); paint(); return }
            val dir = if (order.indexOf(selected) >= order.indexOf(from)) 1 else -1
            val span = w * 0.30f
            val ease = android.view.animation.DecelerateInterpolator()
            // The two pages overlap instead of taking turns: the incoming one is attached above the outgoing one
            // and starts moving in the same frame, so the area is never empty, and the outgoing view is removed
            // when its own slide ends. Durations, distance and direction are the ones already approved.
            val fresh = page()
            if (fresh === old) { resetPage(fresh); paint(); return }
            resetPage(fresh)
            content.addView(fresh)
            fresh.translationX = dir * span
            fresh.alpha = 0f
            old.animate().translationX(-dir * span).alpha(0f).setDuration(140).setInterpolator(ease).withEndAction {
                content.removeView(old)
                resetPage(old)
            }.start()
            fresh.animate().translationX(0f).alpha(1f).setDuration(200).setInterpolator(ease).start()
            paint()
        }
        tabs.forEach { (k, label) ->
            val pill = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            // the brand marks keep their own colours; the plain glyphs are drawn through OIcons so the
            // repo's one-icon-colour rule holds (no code-side tint of our own)
            val mark: ImageView = when (k) {
                "yt" -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageResource(R.drawable.ic_brand_youtube_color) }
                "music" -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageResource(R.drawable.ic_brand_youtubemusic_color) }
                "sc" -> ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageResource(R.drawable.ic_brand_soundcloud_color) }
                "subs" -> dfast.app.util.OIcons.view(ctx, R.drawable.ti_rss, 18, OrbitColors.ink(ctx), 0)
                "more" -> dfast.app.util.OIcons.view(ctx, R.drawable.ti_dots, 18, OrbitColors.ink(ctx), 0)
                else -> dfast.app.util.OIcons.view(ctx, R.drawable.ti_search, 18, OrbitColors.ink(ctx), 0)
            }
            val tv = TextView(ctx).apply {
                text = label; textSize = 13f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, 0, 0, 0)
            }
            pill.addView(mark, LinearLayout.LayoutParams((18 * d).toInt(), (18 * d).toInt()))
            pill.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { marginStart = (8 * d).toInt() })
            pill.setOnClickListener { select(k); show() }
            pill.setOnTouchListener { v, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) pressSpring(v)
                false
            }
            pills[k] = Triple(pill, mark, tv)
            strip.addView(pill, LinearLayout.LayoutParams(-2, (34 * d).toInt()).apply { marginEnd = (8 * d).toInt() })
        }
        root.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(strip) }.fadeEdges())
        root.addView(content, LinearLayout.LayoutParams(-1, -2))
        show()
        return root
    }

    /** Search hero: wordmark, tagline and three depth layers of site tiles with a slow, cheap parallax drift. */
    private class HeroLayout(ctx: Context) : FrameLayout(ctx) {
        val layers = ArrayList<View>()
        var glow: View? = null
        private var anim: android.animation.ValueAnimator? = null
        private val amps = floatArrayOf(3f, 5f, 8f)

        private fun allowed(): Boolean {
            val pm = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
            return !pm.isPowerSaveMode && animatorsOn(context) && isShown && windowVisibility == VISIBLE
        }
        fun refresh() {
            if (allowed()) {
                if (anim == null) {
                    val d = resources.displayMetrics.density
                    anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = 14000; repeatCount = android.animation.ValueAnimator.INFINITE; repeatMode = android.animation.ValueAnimator.REVERSE
                        interpolator = android.view.animation.AccelerateDecelerateInterpolator()
                        addUpdateListener {
                            val f = it.animatedValue as Float - 0.5f
                            layers.forEachIndexed { i, v -> v.translationY = f * 2f * amps[i % 3] * d }
                            glow?.alpha = 0.75f + 0.25f * (f + 0.5f)
                        }
                        start()
                    }
                }
            } else { anim?.cancel(); anim = null }
        }
        override fun onAttachedToWindow() { super.onAttachedToWindow(); refresh() }
        override fun onDetachedFromWindow() { anim?.cancel(); anim = null; super.onDetachedFromWindow() }
        override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); refresh() }
        override fun onVisibilityChanged(changedView: View, v: Int) { super.onVisibilityChanged(changedView, v); refresh() }
    }

    private fun searchPage(ctx: Context): View {
        val d = ctx.resources.displayMetrics.density
        val box = HeroLayout(ctx)
        val w = ctx.resources.displayMetrics.widthPixels
        box.minimumHeight = (600 * d).toInt()
        // The hero's glow, kept but held inside the wordmark's own band. It used to start 10dp below the top of the
        // hero, which is the empty strip right under the chips row, so its wash read as a grey band on the light page
        // and a halo with a bright bottom edge on the dark one. It now starts below that strip and is clipped to the
        // hero, so the halo still sits around the wordmark and never reaches the chips.
        box.clipChildren = true
        val glow = View(ctx).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x00000000)).apply { gradientType = GradientDrawable.RADIAL_GRADIENT; gradientRadius = 115 * d; colors = intArrayOf(0x596E5AFF, 0x00000000); setGradientCenter(0.5f, 0.5f) } }
        // radius = half the view's height, so the gradient reaches full transparency exactly at the view's own top
        // and bottom edges: a radial parked 56dp in with a 190dp radius cut off mid-fade and left a straight edge
        // across the page where the wash began.
        box.addView(glow, FrameLayout.LayoutParams(-1, (230 * d).toInt()).apply { topMargin = (56 * d).toInt() })
        box.glow = glow
        box.addView(ImageView(ctx).apply { setImageResource(R.drawable.ic_wordmark_h2); adjustViewBounds = true; contentDescription = ctx.getString(R.string.app_name) },
            FrameLayout.LayoutParams((300 * d).toInt().coerceAtMost(w - (40 * d).toInt()), -2, Gravity.CENTER_HORIZONTAL).apply { topMargin = (60 * d).toInt() })
        box.addView(TextView(ctx).apply { text = ctx.getString(R.string.welcome_title); textSize = 17f; setTypeface(typeface, android.graphics.Typeface.BOLD); setTextColor(OrbitColors.ink(ctx)); gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, -2).apply { topMargin = (172 * d).toInt() })
        box.addView(TextView(ctx).apply { text = ctx.getString(R.string.search_hint); textSize = 12f; setTextColor(OrbitColors.inkSoft(ctx)); gravity = Gravity.CENTER },
            FrameLayout.LayoutParams(-1, -2).apply { topMargin = (200 * d).toInt() })
        val sites = dfast.app.util.SitesStore.all(ctx)
        // Light page: the tile gradient keeps the brand stop at full alpha. On the dark page the 40% stop
        // composites over black and stays saturated; over the light page the same value turns to mud and the
        // white glyph on it all but disappears. Dark keeps the exact array it shipped with.
        val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val brandAlpha = if (night) 0x66000000 else 0xFF000000.toInt()
        // back, mid, front layers: dx = tile centre offset from the exact screen centre (dp), y in dp, size in dp, alpha. Symmetric pyramid 5/3/2.
        data class T(val dx: Int, val y: Int, val sz: Int, val a: Float, val rot: Float)
        val layersDef = listOf(
            listOf(T(-112, 294, 42, .32f, -8f), T(-56, 286, 44, .36f, 6f), T(0, 296, 46, .4f, -4f), T(56, 286, 44, .36f, -6f), T(112, 294, 42, .32f, 8f)),
            listOf(T(-72, 344, 62, .7f, -6f), T(0, 352, 68, .85f, 0f), T(72, 344, 62, .7f, 6f)),
            listOf(T(-48, 426, 82, .95f, -5f), T(48, 426, 82, .95f, 5f)))
        var n = 0
        layersDef.forEach { defs ->
            val layer = FrameLayout(ctx)
            defs.forEach { t ->
                val st = if (sites.isNotEmpty()) sites[n % sites.size] else null
                val tile = FrameLayout(ctx).apply {
                    alpha = t.a; rotation = t.rot; elevation = 6 * d
                    background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf((st?.color ?: 0xFF4C6EF5.toInt()) and 0x00FFFFFF or brandAlpha, 0xFF0B0A14.toInt())).apply { cornerRadius = 22 * d; setStroke((1 * d).toInt().coerceAtLeast(1), 0x14FFFFFF) }
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                }
                if (st != null) {
                    tile.addView(ImageView(ctx).apply { setImageResource(dfast.app.util.SitesStore.iconRes(ctx, st)); setColorFilter(0x99FFFFFF.toInt()) },
                        FrameLayout.LayoutParams((t.sz * 0.45f * d).toInt(), (t.sz * 0.45f * d).toInt(), Gravity.CENTER))
                    tile.setOnClickListener { ctx.startActivity(dfast.app.ui.play.SiteBrowserActivity.intent(ctx, st.name, st.url)) }
                }
                layer.addView(tile, FrameLayout.LayoutParams((t.sz * d).toInt(), (t.sz * d).toInt(), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { if (t.dx >= 0) leftMargin = (t.dx * d).toInt() else rightMargin = (-t.dx * d).toInt(); topMargin = (t.y * d).toInt() })
                n++
            }
            box.addView(layer, FrameLayout.LayoutParams(-1, -1))
            box.layers.add(layer)
        }
        return box
    }

    private fun morePage(ctx: Context): View {
        val d = ctx.resources.displayMetrics.density
        val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((14 * d).toInt(), 0, (14 * d).toInt(), (120 * d).toInt()) }
        col.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.o_sites); textSize = 15f; textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START; androidx.core.content.ContextCompat.getDrawable(ctx, R.drawable.ti_chevron_right)?.mutate()?.let { cv -> cv.setBounds(0, 0, (18 * d).toInt(), (18 * d).toInt()); cv.setTint(OrbitColors.inkSoft(ctx)); setCompoundDrawablesRelative(null, null, cv, null); compoundDrawablePadding = (8 * d).toInt() }; setTextColor(OrbitColors.ink(ctx)); setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(OrbitColors.glass2(ctx)) }
            setOnClickListener { ctx.startActivity(android.content.Intent(ctx, dfast.app.ui.play.SitesActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (10 * d).toInt() })
        col.addView(TextView(ctx).apply { text = ctx.getString(R.string.o_platforms_hint); textSize = 12f; setTextColor(OrbitColors.inkSoft(ctx)); setPadding(0, 0, 0, (8 * d).toInt()) })
        platforms.forEach { (name, def) ->
            val row = LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
                background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(OrbitColors.glass2(ctx)) }
            }
            val t = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            t.addView(TextView(ctx).apply { text = name; textSize = 15f; textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START; setTextColor(OrbitColors.ink(ctx)); setTypeface(typeface, android.graphics.Typeface.BOLD) })
            t.addView(TextView(ctx).apply { text = ctx.getString(R.string.o_how_to_start) + " ›"; textSize = 12f; textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START; setTextColor(OrbitColors.inkSoft(ctx)) })
            row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(SwitchCompat(ctx).apply {
                isChecked = prefs.getBoolean("platform_$name", def)
                setOnCheckedChangeListener { _, on -> prefs.edit { putBoolean("platform_$name", on) } }
            })
            t.setOnClickListener {
                AlertDialog.Builder(ctx).setTitle(name)
                    .setMessage(ctx.getString(R.string.o_howto_1, name) + "\n\n" + ctx.getString(R.string.o_howto_2) + "\n\n" + ctx.getString(R.string.o_howto_3))
                    .setPositiveButton(android.R.string.ok, null).show()
            }
            col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (8 * d).toInt() })
        }
        return col
    }
}
