package dfast.app.ui.play

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.Player
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import dfast.app.R
import dfast.app.util.LocalLyrics
import dfast.app.util.MediaRef
import dfast.app.util.OrbitColors
import dfast.app.util.extractors.LrcLibUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The full lyrics page of the player (the owner's pick): the song card on top, the lyrics filling
 * the screen with the current line held near the middle, and the player's own controls at the
 * bottom. Lyrics come from the file on the phone first (a same-name .lrc, or the lyrics tag the
 * download wrote), then from lrclib with the strict matcher; when nothing matches, the page says
 * so and offers the manual search instead of showing another song's words.
 */
class LyricsPage(private val activity: Activity) : FrameLayout(activity) {
    private companion object {
        // the page is always dark: white words over DFast's Orbit gradient
        val INK = 0xFFFFFFFF.toInt()
        val INK_SOFT = 0xB3FFFFFF.toInt()
        val PILL = 0xFFFFFFFF.toInt()
        val PILL_TEXT = 0xFF1B1470.toInt()
    }

    var onClose: (() -> Unit)? = null
    var onPrev: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var playerProvider: () -> Player? = { null }

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val handler = Handler(Looper.getMainLooper())
    private var loadJob: Job? = null

    private lateinit var songTitle: TextView
    private lateinit var songArtist: TextView
    private lateinit var kindPill: TextView
    private lateinit var list: RecyclerView
    private lateinit var layout: LinearLayoutManager
    private lateinit var adapter: LinesAdapter
    private lateinit var seek: SeekBar
    private lateinit var posText: TextView
    private lateinit var durText: TextView
    private lateinit var playBtn: ImageButton
    private lateinit var loadingBox: LinearLayout
    private lateinit var emptyBox: LinearLayout
    private lateinit var plainNote: TextView
    private lateinit var searchField: EditText
    private lateinit var contentBox: LinearLayout

    private var ref: MediaRef? = null
    private var fileUri: String? = null
    private var durationSec = 0
    private var lyrics: LrcLibUtil.Lyrics? = null
    private var lines: List<LrcLibUtil.LrcLine> = emptyList()
    private var current = -1
    private var lastUserScroll = 0L
    private var seeking = false

    private val ticker = object : Runnable {
        override fun run() {
            if (visibility != View.VISIBLE) return
            tick()
            handler.postDelayed(this, 200)
        }
    }

    init {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1B1470.toInt(), 0xFF4A3FE0.toInt(), 0xFFA06BFF.toInt()))
        addView(View(activity).apply {
            // a soft scrim so the white words stay readable over the gradient, never a grey wash
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x26000000, 0x4D000000, 0x66000000))
        }, LayoutParams(-1, -1))
        build()
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            val b = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, b.top, 0, b.bottom)
            insets
        }
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun glassCard(radiusDp: Int = 22) = GradientDrawable().apply {
        cornerRadius = radiusDp * resources.displayMetrics.density
        setColor(0x26FFFFFF)
    }

    private fun icon(res: Int, size: Int, tint: Int = INK, onClick: (() -> Unit)? = null) = ImageButton(activity).apply {
        setImageResource(res)
        setColorFilter(tint)
        background = null
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(size / 5), dp(size / 5), dp(size / 5), dp(size / 5))
        if (onClick != null) {
            setOnClickListener { onClick() }
            dfast.app.util.Press.icon(this)
        }
    }

    private fun build() {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        addView(column, LayoutParams(-1, -1))

        // top bar: back, title, manual search
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(2))
        }
        bar.addView(icon(R.drawable.ic_pl_back, 44) { close() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addView(TextView(activity).apply {
            text = activity.getString(R.string.lyrics)
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(INK)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(icon(R.drawable.ic_search, 44) { manualSearch() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        column.addView(bar)

        // the song card: thumbnail, title, artist, and whether the lyrics are synced
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassCard()
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        songTitle = TextView(activity).apply {
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(INK)
            maxLines = 2
        }
        songArtist = TextView(activity).apply {
            textSize = 12f
            setTextColor(INK_SOFT)
            maxLines = 1
            setPadding(0, dp(2), 0, dp(6))
        }
        kindPill = TextView(activity).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setTextColor(PILL_TEXT)
            background = GradientDrawable().apply { cornerRadius = 1000f; setColor(PILL) }
            visibility = View.GONE
        }
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(songTitle)
            addView(songArtist)
            addView(kindPill, LinearLayout.LayoutParams(-2, -2))
        }
        card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(card, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(6), dp(12), dp(6)) })

        plainNote = TextView(activity).apply {
            text = activity.getString(R.string.lyrics_unsynced)
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(INK_SOFT)
            setPadding(dp(20), dp(4), dp(20), dp(4))
            visibility = View.GONE
        }
        column.addView(plainNote)

        contentBox = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        column.addView(contentBox, LinearLayout.LayoutParams(-1, 0, 1f))

        adapter = LinesAdapter()
        layout = LinearLayoutManager(activity)
        list = RecyclerView(activity).apply {
            layoutManager = layout
            adapter = this@LyricsPage.adapter
            // room under the last line: it has to be able to scroll clear of the transport and the fade
            setPadding(dp(18), dp(8), dp(18), dp(72))
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(0x00000000)
        }
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) lastUserScroll = SystemClock.uptimeMillis()
            }
        })
        // a soft fade at the foot of the words: a line scrolling out is dimmed instead of being cut off
        // against the seek bar
        val listBox = FrameLayout(activity)
        listBox.addView(list, FrameLayout.LayoutParams(-1, -1))
        // Option C: the fade at the foot is the page's own colour, not black, so the list no longer ends on a
        // dark band. A line scrolling out dissolves into the page instead of being cut against a strip.
        listBox.addView(FootFade(activity, 0xFF2E278E.toInt(), 0xFF362D9C.toInt()).apply {
            isClickable = false
            isFocusable = false
        }, FrameLayout.LayoutParams(-1, dp(56), Gravity.BOTTOM))
        contentBox.addView(listBox, LinearLayout.LayoutParams(-1, 0, 1f))

        loadingBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            addView(ProgressBar(activity).apply {
                isIndeterminate = true
                indeterminateTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            }, LinearLayout.LayoutParams(dp(36), dp(36)))
            addView(TextView(activity).apply {
                text = activity.getString(R.string.lyrics_searching)
                textSize = 14f
                setTextColor(INK_SOFT)
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, 0)
            })
        }
        contentBox.addView(loadingBox, LinearLayout.LayoutParams(-1, 0, 1f))

        emptyBox = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(24), dp(10), dp(24), dp(10))
        }
        emptyBox.addView(icon(R.drawable.ic_lyrics, 56, 0xCCFFFFFF.toInt()), LinearLayout.LayoutParams(dp(56), dp(56)).apply { gravity = Gravity.CENTER })
        emptyBox.addView(TextView(activity).apply {
            text = activity.getString(R.string.lyrics_not_found)
            textSize = 17f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(INK)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
        })
        val searchRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        searchField = EditText(activity).apply {
            hint = activity.getString(R.string.lyrics_search_hint)
            textSize = 14f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(INK)
            setHintTextColor(INK_SOFT)
            setBackgroundColor(0x00000000)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        searchRow.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassCard(24)
            addView(searchField, LinearLayout.LayoutParams(0, -2, 1f))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        searchRow.addView(TextView(activity).apply {
            text = activity.getString(R.string.search)
            textSize = 13f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(PILL_TEXT)
            background = GradientDrawable().apply { cornerRadius = 1000f; setColor(PILL) }
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setOnClickListener { runSearch(searchField.text.toString()) }
            dfast.app.util.Press.pill(this)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        emptyBox.addView(searchRow, LinearLayout.LayoutParams(-1, -2))
        contentBox.addView(emptyBox, LinearLayout.LayoutParams(-1, 0, 1f))

        // the player's own controls, at the bottom, under the words
        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(18))
        }
        seek = SeekBar(activity).apply {
            max = 1000
            progressTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFFFFFFFF.toInt())
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x40FFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val p = playerProvider() ?: return
                    val dur = p.duration
                    if (dur > 0) posText.text = fmt((dur * progress) / 1000)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    seeking = false
                    val p = playerProvider() ?: return
                    val dur = p.duration
                    if (dur > 0 && sb != null) {
                        p.seekTo((dur * sb.progress) / 1000)
                        lastUserScroll = 0
                    }
                }
            })
        }
        footer.addView(seek, LinearLayout.LayoutParams(-1, -2))
        val times = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        posText = TextView(activity).apply { textSize = 11f; setTextColor(INK_SOFT); text = "0:00" }
        durText = TextView(activity).apply { textSize = 11f; setTextColor(INK_SOFT); text = "0:00"; gravity = Gravity.END }
        times.addView(posText, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(durText, LinearLayout.LayoutParams(0, -2, 1f))
        footer.addView(times)
        val transport = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        transport.addView(icon(R.drawable.ic_pd_skip_back, 44) { onPrev?.invoke() }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { gravity = Gravity.CENTER })
        playBtn = icon(R.drawable.ic_pd_pause, 56) { togglePlay() }
        transport.addView(playBtn, LinearLayout.LayoutParams(dp(64), dp(64)).apply { gravity = Gravity.CENTER; marginStart = dp(18); marginEnd = dp(18) })
        transport.addView(icon(R.drawable.ic_pd_skip_forward, 44) { onNext?.invoke() }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { gravity = Gravity.CENTER })
        footer.addView(transport)
        footer.addView(TextView(activity).apply {
            text = activity.getString(R.string.lyrics_source)
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(INK_SOFT)
            setPadding(0, dp(6), 0, 0)
        })
        column.addView(footer, LinearLayout.LayoutParams(-1, -2))

        visibility = View.GONE
    }

    private fun fmt(ms: Long): String {
        val sec = (ms / 1000).coerceAtLeast(0)
        return if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60)
        else "%d:%02d".format(sec / 60, sec % 60)
    }

    fun open(item: MediaRef, localFile: String?, seconds: Int) {
        ref = item
        fileUri = localFile
        durationSec = seconds
        // the card shows what a person reads, not the raw video title: the resolved track without the
        // pipe duplicate or the artist prefix, and the artist the matcher resolved (title first, then channel)
        songTitle.text = LrcLibUtil.trackName(item.title).ifBlank { item.title.ifBlank { item.url } }
        songArtist.text = LrcLibUtil.resolveArtist(item.title, item.author).ifBlank { item.author }
        searchField.setText(LrcLibUtil.searchQuery(item.title, item.author))
        current = -1
        lastUserScroll = 0
        showLoading(true)
        loadJob?.cancel()
        loadJob = scope.launch {
            val local = withContext(Dispatchers.IO) { runCatching { LocalLyrics.read(activity, localFile) }.getOrNull() }
            val found = if (local != null) fromFile(local) else withContext(Dispatchers.IO) {
                runCatching { LrcLibUtil.find(item.title, item.author, "", seconds) }.getOrNull()
            }
            render(found)
        }
        visibility = View.VISIBLE
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    private fun fromFile(local: LocalLyrics.Found): LrcLibUtil.Lyrics {
        val synced = LrcLibUtil.parseLrc(local.text)
        val plain = if (synced.isEmpty()) local.text else synced.joinToString("\n") { it.text }
        return LrcLibUtil.Lyrics(0, ref?.title.orEmpty(), ref?.author.orEmpty(), "", durationSec, synced, plain)
    }

    fun close() {
        visibility = View.GONE
        handler.removeCallbacks(ticker)
        loadJob?.cancel()
        onClose?.invoke()
    }

    fun onTick() = tick()

    private fun tick() {
        val p = playerProvider() ?: return
        val dur = p.duration.coerceAtLeast(0)
        val pos = p.currentPosition.coerceAtLeast(0)
        durText.text = fmt(dur)
        if (!seeking) {
            posText.text = fmt(pos)
            if (dur > 0) seek.progress = ((pos * 1000) / dur).toInt().coerceIn(0, 1000)
        }
        playBtn.setImageResource(if (p.isPlaying) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
        if (lines.isNotEmpty()) {
            val i = indexAt(pos)
            if (i != current) {
                current = i
                adapter.setCurrent(i)
                if (i >= 0) follow(i)
            }
        }
    }

    private fun indexAt(pos: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].timeMs <= pos) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    /** keeps the current line near the middle, unless the reader is scrolling the page himself */
    private fun follow(index: Int) {
        if (SystemClock.uptimeMillis() - lastUserScroll < 4000) return
        if (list.height == 0) return
        val scroller = object : LinearSmoothScroller(activity) {
            override fun calculateDtToFit(viewStart: Int, viewEnd: Int, boxStart: Int, boxEnd: Int, snapPreference: Int): Int =
                (boxStart + (boxEnd - boxStart) / 2) - (viewStart + (viewEnd - viewStart) / 2)
        }
        scroller.targetPosition = index
        layout.startSmoothScroll(scroller)
    }

    private fun togglePlay() {
        val p = playerProvider() ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    private fun showLoading(loading: Boolean) {
        loadingBox.visibility = if (loading) View.VISIBLE else View.GONE
        list.visibility = if (loading) View.GONE else View.VISIBLE
        emptyBox.visibility = View.GONE
        if (loading) {
            plainNote.visibility = View.GONE
            kindPill.visibility = View.GONE
        }
    }

    private fun render(found: LrcLibUtil.Lyrics?) {
        lyrics = found
        loadingBox.visibility = View.GONE
        if (found == null) {
            lines = emptyList()
            current = -1
            adapter.setLines(emptyList(), emptyList())
            list.visibility = View.GONE
            emptyBox.visibility = View.VISIBLE
            plainNote.visibility = View.GONE
            kindPill.visibility = View.GONE
            return
        }
        emptyBox.visibility = View.GONE
        list.visibility = View.VISIBLE
        lines = found.synced
        if (lines.isEmpty()) {
            val plain = found.plain.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            adapter.setLines(plain, emptyList())
            plainNote.visibility = View.VISIBLE
            kindPill.text = activity.getString(R.string.lyrics_plain)
        } else {
            adapter.setLines(lines.map { it.text }, lines.map { it.timeMs })
            plainNote.visibility = View.GONE
            kindPill.text = activity.getString(R.string.lyrics_synced)
        }
        kindPill.visibility = View.VISIBLE
        current = -1
        tick()
    }

    private fun manualSearch() {
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.lyrics_search_hint)
            textSize = 15f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setText(searchField.text)
            setSelection(text.length)
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.lyrics))
            .setView(input)
            .setPositiveButton(activity.getString(R.string.search)) { _, _ -> runSearch(input.text.toString()) }
            .setNegativeButton(activity.getString(R.string.cancel), null)
            .show()
    }

    private fun runSearch(query: String) {
        if (query.isBlank()) return
        val previous = lyrics
        showLoading(true)
        loadJob?.cancel()
        loadJob = scope.launch {
            val results = withContext(Dispatchers.IO) { runCatching { LrcLibUtil.search(query) }.getOrDefault(emptyList()) }
            if (results.isEmpty()) {
                render(null)
                return@launch
            }
            if (results.size == 1) {
                render(results[0])
                return@launch
            }
            val labels = results.map { "${it.trackName} · ${it.artistName}" }.toTypedArray()
            val dialog = AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.lyrics))
                .setItems(labels) { _, which -> render(results[which]) }
                .setNegativeButton(activity.getString(R.string.cancel)) { _, _ -> render(previous) }
                .setOnCancelListener { render(previous) }
                .create()
            dialog.show()
            loadingBox.visibility = View.GONE
        }
    }

    /** One lyric line: plain text that wraps, never clipped, highlighted while it is being sung. */
    private inner class LinesAdapter : RecyclerView.Adapter<LineHolder>() {
        private var texts: List<String> = emptyList()
        private var times: List<Long> = emptyList()
        private var onIndex = -1

        fun setLines(newTexts: List<String>, newTimes: List<Long>) {
            texts = newTexts
            times = newTimes
            onIndex = -1
            notifyDataSetChanged()
        }

        fun setCurrent(index: Int) {
            val old = onIndex
            onIndex = index
            if (old >= 0 && old < texts.size) notifyItemChanged(old)
            if (index >= 0 && index < texts.size) notifyItemChanged(index)
        }

        override fun getItemCount() = texts.size

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): LineHolder =
            LineHolder(TextView(activity).apply {
                // a row as wide as the list, so gravity CENTER has something to centre in: a wrap_content row
                // is only as wide as its own words and every line sat at the left edge
                layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
                setPadding(dp(6), dp(9), dp(6), dp(9))
                gravity = Gravity.CENTER
                setLineSpacing(dp(4).toFloat(), 1f)
            })

        override fun onBindViewHolder(holder: LineHolder, position: Int) {
            val on = position == onIndex
            holder.text.text = texts[position]
            holder.text.textSize = if (on) 20f else 15.5f
            holder.text.setTypeface(holder.text.typeface, if (on) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            holder.text.setTextColor(if (on) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt())
            holder.text.setOnClickListener {
                val ms = times.getOrNull(position) ?: return@setOnClickListener
                playerProvider()?.let { p ->
                    p.seekTo(ms)
                    lastUserScroll = 0
                    current = position
                    adapter.setCurrent(position)
                    follow(position)
                }
            }
        }

    }
}

/** One row of the lyrics list: a text view that the adapter styles and colours. */
private class LineHolder(val text: TextView) : RecyclerView.ViewHolder(text)

/** Foot fade that is invisible over the page: the page's own bottom colours with an alpha ramp on top. */
private class FootFade(context: android.content.Context, private val left: Int, private val right: Int) : View(context) {
    private val colour = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val mask = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val into = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)

    override fun onDraw(canvas: android.graphics.Canvas) {
        if (width == 0 || height == 0) return
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        colour.shader = android.graphics.LinearGradient(0f, 0f, width.toFloat(), 0f, left, right, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), colour)
        mask.shader = android.graphics.LinearGradient(0f, 0f, 0f, height.toFloat(), 0x00000000, 0xFF000000.toInt(), android.graphics.Shader.TileMode.CLAMP)
        mask.xfermode = into
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        canvas.restoreToCount(layer)
    }
}
