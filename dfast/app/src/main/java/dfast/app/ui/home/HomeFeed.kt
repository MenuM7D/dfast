package dfast.app.ui.home

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import dfast.app.R
import dfast.app.database.models.ResultItem
import dfast.app.ui.play.PlayerActivity
import dfast.app.util.MediaRef
import dfast.app.util.OrbitColors
import dfast.app.util.PlayStore
import dfast.app.util.fadeEdges
import dfast.app.util.extractors.newpipe.NewPipeUtil
import com.squareup.picasso.Picasso
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** HB home: topic chips + shelves (Trending, Music for you, Recently watched). */
object HomeFeed {
    private val cache = HashMap<String, List<ResultItem>>()
    /** Music page shelves open in audio mode by default. */
    private val MUSIC_KEYS = setOf("g_music", "music", "mixes", "newrel")

    /** Safeguards: automatic retry, save the last good result, fall back to it when the live load is empty. Run off the main thread. */
    private fun loadSafe(ctx: Context, key: String, load: () -> List<ResultItem>): List<ResultItem> =
        loadSafeWith(ctx, key, load).first

    /** Same as [loadSafe], and it hands back the failure that stopped the network call, so the caller can say which one it was. */
    private fun loadSafeWith(ctx: Context, key: String, load: () -> List<ResultItem>): Pair<List<ResultItem>, Throwable?> {
        var items: List<ResultItem> = emptyList()
        var err: Throwable? = null
        for (attempt in 0..1) {
            val r = runCatching { load() }
            err = r.exceptionOrNull()
            items = r.getOrDefault(emptyList())
            if (items.isNotEmpty()) break
            if (attempt == 0) Thread.sleep(2000)
        }
        if (items.isNotEmpty()) { dfast.app.util.FeedCache.save(ctx, key, items); return items to null }
        return dfast.app.util.FeedCache.load(ctx, key) to err
    }

    fun clearCache() { cache.clear() }
    /** base position (fixed) adjusted by what the user opens most; see ShelfOrder */
    private fun rankOf(key: String, ctx: Context? = null): Int = dfast.app.util.ShelfOrder.rank(baseRank(key), if (ctx != null) dfast.app.util.ShelfOrder.hits(ctx, key) else 0.0)
    private fun baseRank(key: String) = when (key) { "g_music" -> 0; "g_subs" -> 1; "g_rec" -> 1; "g_wl" -> 2; "g_like" -> 3; "g_his" -> 4; "trending" -> 5; "music" -> 6; else -> 7 }

    fun build(ctx: Context, owner: LifecycleOwner, onTopic: (String) -> Unit, mode: String = "yt"): LinearLayout {
        val d = ctx.resources.displayMetrics.density
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(0, (4 * d).toInt(), 0, (160 * d).toInt()) }

        // topic chips
        if (mode == "yt") {
        val chips = LinearLayout(ctx).apply { setPadding((14 * d).toInt(), (6 * d).toInt(), (14 * d).toInt(), (10 * d).toInt()) }
        listOf(
            R.string.o_topic_music to "music", R.string.o_topic_gaming to "gaming", R.string.o_topic_news to "news",
            R.string.o_topic_podcasts to "podcasts", R.string.o_topic_live to "live", R.string.o_topic_learning to "learn"
        ).forEach { (res, q) ->
            chips.addView(TextView(ctx).apply {
                text = ctx.getString(res); setTextColor(OrbitColors.ink(ctx)); textSize = 13f
                setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
                background = GradientDrawable().apply { cornerRadius = 1000f; setColor(OrbitColors.glass2(ctx)) }
                setOnClickListener { onTopic(ctx.getString(res)) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = (8 * d).toInt() })
        }
        root.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(chips) }.fadeEdges())
        }

        if (mode == "sc") { soundCloudHome(ctx, owner, root); return root }

        // subscribed channels row (Subscriptions tab)
        if (mode == "subs" && dfast.app.util.GoogleAccount.isSignedIn(ctx)) {
            val holder = LinearLayout(ctx).apply { tag = 0 }
            root.addView(holder)
            owner.lifecycleScope.launch {
                val chans = withContext(Dispatchers.IO) { runCatching { dfast.app.util.YtAccountApi.listSubscriptions(ctx) }.getOrDefault(emptyList()) }
                if (chans.isEmpty()) return@launch
                val row = LinearLayout(ctx).apply { setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt()) }
                chans.take(40).forEach { c ->
                    val img = ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(OrbitColors.glass2(ctx)) }
                        clipToOutline = true
                        outlineProvider = object : android.view.ViewOutlineProvider() {
                            override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) }
                        }
                        if (c.thumb.isNotEmpty()) runCatching { Picasso.get().load(c.thumb).resize(160, 0).onlyScaleDown().into(this) }
                        setOnClickListener { ctx.startActivity(dfast.app.ui.play.SearchResultsActivity.channelIntent(ctx, "https://www.youtube.com/channel/" + c.id, c.name)) }
                    }
                    row.addView(img, LinearLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt()).apply { marginEnd = (10 * d).toInt() })
                }
                holder.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) }.fadeEdges())
            }
        }

        // shelves
        val recents = PlayStore.recents(ctx).map { ResultItem(0, it.url, it.title, it.author, it.duration, it.thumb, "youtube", "", emptyList(), "", null) }
        // the الرائج shelf keeps its last good page and refreshes behind it, the same rule as Music and SoundCloud
        if (mode == "yt") shelf(ctx, owner, root, ctx.getString(R.string.o_shelf_trending), "trending", safe = true) { trendingItems(ctx) }
        // Music tab: Music's own home only. No YouTube searches wearing Music shelf titles; when Music returns nothing the tab says so and offers Retry (MusicTabStateGuardTest).
        if (mode == "music") musicShelves(ctx, owner, root)
        if (mode == "subs" && dfast.app.util.GoogleAccount.isSignedIn(ctx)) {
            val ck = dfast.app.util.GoogleAccount.shelfCookiesPath(ctx)
            feedList(ctx, owner, root, "g_subsfeed") {
                dfast.app.util.YtAccountApi.videos(ctx, "FEsubscriptions").ifEmpty {
                    if (ck == null) emptyList() else kotlinx.coroutines.runBlocking { dfast.app.util.extractors.ytdlp.YTDLPUtil(ctx, dfast.app.database.DBManager.getInstance(ctx).commandTemplateDao).getYoutubeSubscriptions(ck) }
                }
            }
        }
        if (mode == "yt") dfast.app.util.GoogleAccount.shelfCookiesPath(ctx)?.let { ck ->
            val yt = dfast.app.util.extractors.ytdlp.YTDLPUtil(ctx, dfast.app.database.DBManager.getInstance(ctx).commandTemplateDao)
            // safeguard: when every account shelf is empty, show a clear line instead of a silent gap
            var left = 4; var anyOk = false
            val done: (Boolean) -> Unit = { ok ->
                if (ok) anyOk = true
                if (--left == 0 && !anyOk) root.addView(TextView(ctx).apply {
                    text = ctx.getString(R.string.o_feed_empty); gravity = Gravity.CENTER; textSize = 13f; setTextColor(OrbitColors.ink(ctx))
                    val d2 = ctx.resources.displayMetrics.density
                    setPadding((24 * d2).toInt(), (20 * d2).toInt(), (24 * d2).toInt(), (20 * d2).toInt())
                }, minOf(1, root.childCount))
            }
            shelf(ctx, owner, root, ctx.getString(R.string.o_shelf_recommended), "g_rec", 1, true, done) { dfast.app.util.YtAccountApi.videos(ctx, "FEwhat_to_watch").ifEmpty { kotlinx.coroutines.runBlocking { yt.getYoutubeRecommendations(ck) } } }
            shelf(ctx, owner, root, ctx.getString(R.string.o_shelf_watch_later), "g_wl", 2, true, done) { dfast.app.util.YtAccountApi.videos(ctx, "VLWL").ifEmpty { kotlinx.coroutines.runBlocking { yt.getYoutubeWatchLater(ck) } } }
            shelf(ctx, owner, root, ctx.getString(R.string.o_shelf_liked), "g_like", 3, true, done) { dfast.app.util.YtAccountApi.videos(ctx, "VLLL").ifEmpty { kotlinx.coroutines.runBlocking { yt.getYoutubeLikedVideos(ck) } } }
            shelf(ctx, owner, root, ctx.getString(R.string.o_shelf_history), "g_his", 4, true, done) { dfast.app.util.YtAccountApi.videos(ctx, "FEhistory").ifEmpty { kotlinx.coroutines.runBlocking { yt.getYoutubeWatchHistory(ck) } } }
        }
        // videos left half-watched (2 min+ videos, saved by the player screen), newest first
        if (mode == "yt") {
            val cont = dfast.app.util.ResumeStore.list(ctx).filter { it.url.startsWith("http") }.map {
                ResultItem(0, it.url, it.title, it.author, it.duration, it.thumb, "youtube", "", emptyList(), "", null)
            }
            if (cont.isNotEmpty()) addShelf(ctx, owner, root, ctx.getString(R.string.o_shelf_continue), cont, -50, key = "continue")
        }
        if (mode == "yt" && recents.isNotEmpty()) addShelf(ctx, owner, root, ctx.getString(R.string.o_shelf_recent), recents, -100)
        return root
    }

    private val mCache = HashMap<String, dfast.app.util.YtAccountApi.MPage>()

    /**
     * The SoundCloud tab, in two parts and in this order: our charts list first, then SoundCloud's own sections
     * exactly as the service returns them. One source for the charts (api-v2 charts), one for the sections
     * (api-v2 mixed-selections), both with the client id the extractor resolves. A part that comes back empty says
     * so or keeps the page it already had, never filler.
     */
    private fun soundCloudHome(ctx: Context, owner: LifecycleOwner, root: LinearLayout) {
        val d = ctx.resources.displayMetrics.density
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body)
        // The charts list leads the tab, then SoundCloud's own sections follow in the service's own order.
        val chartsBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val selBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        body.addView(chartsBox); body.addView(selBox)
        fun heading(box: LinearLayout, title: String) {
            box.addView(TextView(ctx).apply {
                text = title; setTextColor(OrbitColors.ink(ctx)); textSize = 19f
                textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((16 * d).toInt(), (18 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
            })
        }
        fun load() {
            // Last good chart page first. This tab used to keep nothing at all between visits, so every return drew a
            // lone "..." and waited on the network: the same rule the account shelves follow (docs/FEED_SAFEGUARDS.md).
            val scKey = "sc_charts"
            val cached = dfast.app.util.FeedCache.load(ctx, scKey)
            chartsBox.removeAllViews()
            if (cached.isNotEmpty()) {
                heading(chartsBox, ctx.getString(R.string.o_charts))
                songRows(ctx, chartsBox, cached)
            } else {
                chartsBox.addView(TextView(ctx).apply {
                    text = "\u2026"; textSize = 22f; setTextColor(OrbitColors.inkSoft(ctx)); gravity = Gravity.CENTER
                    setPadding(0, (40 * d).toInt(), 0, 0)
                })
            }
            owner.lifecycleScope.launch {
                val rows = withContext(Dispatchers.IO) { runCatching { dfast.app.util.SoundCloudCharts.fetch(20) }.getOrNull() }
                // a failed refresh with a page already on screen says nothing and keeps the page: an empty tab is worse
                if (rows.isNullOrEmpty() && cached.isNotEmpty()) return@launch
                chartsBox.removeAllViews()
                if (rows.isNullOrEmpty()) {
                    // never tell the user to sign in from a page that has no sign-in: say what failed and name the action that works
                    chartsBox.addView(TextView(ctx).apply {
                        text = ctx.getString(R.string.o_sc_feed_off); gravity = Gravity.CENTER; textSize = 13f
                        setTextColor(OrbitColors.inkSoft(ctx)); setPadding((16 * d).toInt(), (30 * d).toInt(), (16 * d).toInt(), 0)
                    })
                    chartsBox.addView(TextView(ctx).apply {
                        text = ctx.getString(R.string.retry); textSize = 14f; gravity = Gravity.CENTER
                        setTextColor(OrbitColors.accentText(ctx))
                        setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
                        setOnClickListener { load() }
                    })
                    return@launch
                }
                dfast.app.util.FeedCache.save(ctx, scKey, rows ?: emptyList())
                heading(chartsBox, ctx.getString(R.string.o_charts))
                songRows(ctx, chartsBox, rows)
            }
        }
        load()
        // SoundCloud's own sections, exactly the order the service returns them in
        owner.lifecycleScope.launch {
            val sels = withContext(Dispatchers.IO) { runCatching { dfast.app.util.SoundCloudHome.fetch(12) }.getOrNull() }
            if (sels.isNullOrEmpty()) return@launch
            selBox.removeAllViews()
            sels.forEach { s -> heading(selBox, s.title); scCards(ctx, selBox, s.cards) }
        }
    }

    /** SoundCloud's own playlists as cards, the card geometry the Music tab already uses. */
    private fun scCards(ctx: Context, box: LinearLayout, cards: List<dfast.app.util.SoundCloudHome.Card>) {
        val d = ctx.resources.displayMetrics.density
        val side = 148
        val row = LinearLayout(ctx).apply { setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0) }
        cards.take(12).forEach { c ->
            val card = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0) }
            val img = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = 12 * d; setColor(OrbitColors.glass2(ctx)) }
                outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 12 * d) } }
            }
            if (c.thumb.isNotEmpty()) runCatching { Picasso.get().load(c.thumb).resize(420, 420).centerCrop().into(img) }
            card.addView(img, LinearLayout.LayoutParams((side * d).toInt(), (side * d).toInt()))
            card.addView(TextView(ctx).apply { text = c.title; textSize = 13f; setTextColor(OrbitColors.ink(ctx)); textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START; setPadding(0, (6 * d).toInt(), 0, 0) }, LinearLayout.LayoutParams((side * d).toInt(), -2))
            if (c.sub.isNotEmpty()) card.addView(TextView(ctx).apply { text = c.sub; textSize = 11f; setTextColor(OrbitColors.inkSoft(ctx)); textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START }, LinearLayout.LayoutParams((side * d).toInt(), -2))
            card.setOnClickListener {
                if (c.url.isNotEmpty()) runCatching { ctx.startActivity(dfast.app.ui.play.SearchResultsActivity.playlistIntent(ctx, c.url, c.title, audio = true)) }
            }
            row.addView(card)
        }
        box.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) }.fadeEdges())
    }

    /** YouTube Music style home: mood chips, then shelves (song shelves as 4-row pages, playlist shelves as cards). Works signed out. */
    private fun musicShelves(ctx: Context, owner: LifecycleOwner, root: LinearLayout) {
        val d = ctx.resources.displayMetrics.density
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; tag = 0 }
        root.addView(box, minOf(1, root.childCount))
        val chipRow = LinearLayout(ctx).apply { setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (2 * d).toInt()); gravity = Gravity.CENTER_VERTICAL }
        val chipScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(chipRow); visibility = View.GONE }.fadeEdges()
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        box.addView(chipScroll); box.addView(body)
        val signedIn = dfast.app.util.GoogleAccount.isSignedIn(ctx)
        var selected = ""
        var recentSongs: List<ResultItem> = emptyList()
        /** His own history: the one Music shelf that needs no network, so the tab is never empty for no reason. */
        fun localShelf() {
            if (recentSongs.isEmpty()) return
            body.addView(TextView(ctx).apply {
                text = ctx.getString(R.string.o_recently_played); setTextColor(OrbitColors.ink(ctx)); textSize = 19f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding((16 * d).toInt(), (18 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
            })
            songRows(ctx, body, recentSongs)
        }
        fun skeleton() {
            body.removeAllViews()
            repeat(4) { i ->
                body.addView(View(ctx).apply { background = GradientDrawable().apply { cornerRadius = 10 * d; setColor(OrbitColors.glass2(ctx)) }; alpha = if (i == 0) 0.5f else 0.7f },
                    LinearLayout.LayoutParams(if (i == 0) (140 * d).toInt() else -1, ((if (i == 0) 18 else 56) * d).toInt()).apply { setMargins((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), 0) })
            }
        }
        fun render(page: dfast.app.util.YtAccountApi.MPage, fresh: Boolean) {
            page.shelves.forEach { dfast.app.util.ArtistText.cleanAll(it.songs) } // artist line = name only (no play counts)
            body.removeAllViews()
            if (!signedIn) body.addView(TextView(ctx).apply {
                text = ctx.getString(R.string.o_music_signin_note); textSize = 12f; setTextColor(OrbitColors.inkSoft(ctx))
                setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), 0)
            })
            localShelf()
            val dev = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("developer_mode", false)
            page.shelves.forEach { sh ->
                if (dev) body.addView(TextView(ctx).apply { // Developer mode: what the parser made of this shelf (to read an empty or missing shelf from a screenshot)
                    text = "shelf: songs ${sh.songs.size} | cards ${sh.cards.size} | ${if (sh.list) "rows" else "cards"} | thumbs ${sh.songs.count { it.thumb.isNotEmpty() } + sh.cards.count { it.thumb.isNotEmpty() }}"
                    textSize = 11f; setTextColor(OrbitColors.inkSoft(ctx)); setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), 0)
                })
                // a page section that carries no title of its own (a history or library item section) keeps its rows
                // and drops the empty heading instead of drawing a blank line above them
                if (sh.title.isNotEmpty()) body.addView(TextView(ctx).apply {
                    text = sh.title; setTextColor(OrbitColors.ink(ctx)); textSize = 19f; setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding((16 * d).toInt(), (18 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
                })
                // one layout per shape the page actually used: a grid stays a grid, a list stays rows, and only a
                // carousel is a carousel. Text is bounded in every one of them, so a long album name cannot set the height
                when {
                    sh.list -> songRows(ctx, body, sh.songs.take(20))
                    sh.shape == dfast.app.util.YtAccountApi.SHAPE_GRID ->
                        gridCards(ctx, body, sh.songs.map { dfast.app.util.YtAccountApi.MCard(it.title, it.author, it.thumb, "") } + sh.cards, sh.songs, if (sh.columns > 0) sh.columns else 2)
                    sh.shape == dfast.app.util.YtAccountApi.SHAPE_LIST && sh.cards.isNotEmpty() -> cardRows(ctx, body, sh.cards)
                    sh.songs.isNotEmpty() -> addCards(ctx, body, sh.songs.map { dfast.app.util.YtAccountApi.MCard(it.title, it.author, it.thumb, "") } + sh.cards, sh.songs)
                    else -> addCards(ctx, body, sh.cards, emptyList())
                }
            }
        }
        fun buildChips(chips: List<dfast.app.util.YtAccountApi.MChip>, load: (String) -> Unit) {
            chipRow.removeAllViews()
            if (chips.isEmpty()) { chipScroll.visibility = View.GONE; return }
            chipScroll.visibility = View.VISIBLE
            chipRow.addView(dfast.app.util.OIcons.view(ctx, R.drawable.ic_o_sync, 20, OrbitColors.inkSoft(ctx), 8) { mCache.clear(); load(selected) })
            chips.forEach { c ->
                val on = c.params == selected
                chipRow.addView(TextView(ctx).apply {
                    text = c.title; textSize = 13f; setPadding((14 * d).toInt(), (7 * d).toInt(), (14 * d).toInt(), (7 * d).toInt())
                    setTextColor(if (on) 0xFF14102E.toInt() else OrbitColors.ink(ctx))
                    background = GradientDrawable().apply { cornerRadius = 1000f; setColor(if (on) 0xFF9D86FF.toInt() else OrbitColors.glass2(ctx)) }
                    setOnClickListener { selected = if (on) "" else c.params; load(selected) }
                }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = (8 * d).toInt() })
            }
        }
        var chipsCache: List<dfast.app.util.YtAccountApi.MChip> = emptyList()
        fun load(params: String) {
            val key = "m|$params"
            // A page we already hold is drawn in this same frame; the skeleton is only for the first visit to this tab.
            val held = mCache[key]?.takeIf { it.shelves.isNotEmpty() }
            if (held == null) skeleton() else {
                if (chipsCache.isNotEmpty()) buildChips(chipsCache) { p -> load(p) }
                render(held, false)
            }
            owner.lifecycleScope.launch {
                val res = withContext(Dispatchers.IO) { runCatching { dfast.app.util.YtAccountApi.musicPage(ctx, params.ifEmpty { null }) } }
                val fresh = res.getOrDefault(dfast.app.util.YtAccountApi.MPage(emptyList(), emptyList()))
                // fresh shelves win and are drawn in place; the held page is a fallback, not a shadow over a newer answer
                val page = if (fresh.shelves.isNotEmpty()) fresh else (held ?: fresh)
                if (recentSongs.isEmpty()) recentSongs = withContext(Dispatchers.IO) { runCatching {
                    dfast.app.database.DBManager.getInstance(ctx).historyDao.getAllHistoryList()
                        .filter { it.type == dfast.app.database.enums.DownloadType.audio }
                        .sortedByDescending { it.time }
                        .distinctBy { it.url }
                        .take(12)
                        .map { h -> ResultItem(id = 0, url = h.url, title = h.title, author = h.author, duration = h.duration,
                            thumb = h.thumb, website = h.website, playlistTitle = "", formats = emptyList(), urls = "", chapters = null) }
                }.getOrDefault(emptyList()) }
                val devMode = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("developer_mode", false)
                if (page.chips.isNotEmpty()) chipsCache = page.chips
                if (page.shelves.isEmpty()) {
                    // chips that came back are real navigation, so keep them reachable even when no shelf arrived
                    if (chipsCache.isNotEmpty()) buildChips(chipsCache) { p -> load(p) }
                    localShelf()
                    if (params.isEmpty()) {
                        // nothing came back from Music: say it plainly and let him retry, instead of filling the tab with YouTube search results
                        body.removeAllViews()
                        if (devMode) body.addView(TextView(ctx).apply { // developer mode: did the call throw, or did it return a page with nothing in it
                            text = "music: " + (res.exceptionOrNull()?.let { "threw " + it.javaClass.simpleName + ": " + it.message } ?: "shelves ${page.shelves.size}, chips ${page.chips.size}")
                            textSize = 11f; setTextColor(OrbitColors.inkSoft(ctx))
                            setPadding((16 * d).toInt(), (16 * d).toInt(), (16 * d).toInt(), 0)
                        })
                        // name the failure: a network failure, a page that answered with its own sentence, and an answer that
                        // carried no shelves at all are three different things to the user
                        val netFail = res.exceptionOrNull() is java.io.IOException
                        body.addView(TextView(ctx).apply {
                            text = if (!netFail && page.message.isNotBlank()) page.message
                                   else ctx.getString(if (netFail) R.string.o_music_offline else R.string.o_music_no_shelves)
                            gravity = Gravity.CENTER; textSize = 13f; setTextColor(OrbitColors.inkSoft(ctx))
                            setPadding((16 * d).toInt(), (30 * d).toInt(), (16 * d).toInt(), 0)
                        })
                        body.addView(TextView(ctx).apply {
                            text = ctx.getString(R.string.retry); textSize = 14f; gravity = Gravity.CENTER; setTextColor(OrbitColors.accentText(ctx))
                            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
                            setOnClickListener { mCache.clear(); load("") }
                        })
                    } else {
                        // a page opened from a chip: if it carried its own sentence, that is what the user reads; "no results"
                        // is only for a page that really answered with nothing to say
                        body.removeAllViews()
                        body.addView(TextView(ctx).apply {
                            text = page.message.ifBlank { ctx.getString(R.string.o_feed_empty) }
                            gravity = Gravity.CENTER; textSize = 13f; setTextColor(OrbitColors.inkSoft(ctx)); setPadding(0, (30 * d).toInt(), 0, 0)
                        })
                    }
                    return@launch
                }
                mCache[key] = page
                buildChips(chipsCache) { p -> load(p) }
                render(page, true)
            }
        }
        load("")
    }

    // Shared by Music and SoundCloud chart rows. Align each TextView to the view start;
    // positioning the text column alone does not align English text inside it in Arabic.
    private fun songRows(ctx: Context, box: LinearLayout, songs: List<ResultItem>) {
        val d = ctx.resources.displayMetrics.density
        val queue = songs.map { MediaRef(it.url, it.title, it.author, it.thumb, it.duration, true) }
        val pages = songs.chunked(4)
        val pager = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false }
        val strip = LinearLayout(ctx)
        val pw = ctx.resources.displayMetrics.widthPixels - (32 * d).toInt()
        pages.forEachIndexed { pi, page ->
            val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            page.forEachIndexed { ri, it ->
                val i = pi * 4 + ri
                val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt()) }
                val img = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = 8 * d; setColor(OrbitColors.glass2(ctx)) }
                    outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 8 * d) } }
                }
                if (it.thumb.isNotEmpty()) runCatching { Picasso.get().load(it.thumb).resize(160, 160).centerCrop().into(img) }
                row.addView(img, LinearLayout.LayoutParams((52 * d).toInt(), (52 * d).toInt()))
                val tx = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((12 * d).toInt(), 0, (4 * d).toInt(), 0) }
                tx.addView(TextView(ctx).apply { text = it.title; textSize = 15f; setTextColor(OrbitColors.ink(ctx)); textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START })
                if (it.author.isNotEmpty()) tx.addView(TextView(ctx).apply { text = it.author; textSize = 12f; setTextColor(OrbitColors.inkSoft(ctx)); textAlignment = android.view.View.TEXT_ALIGNMENT_VIEW_START })
                row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
                // the same three controls every YouTube result row carries, in the same order and with the same meanings
                row.addView(dfast.app.util.OIcons.view(ctx, R.drawable.ic_o_headphones, 22, OrbitColors.inkSoft(ctx), 6) {
                    dfast.app.util.PlayQueue.playNow(ctx, queue[i])
                })
                row.addView(dfast.app.util.OIcons.view(ctx, R.drawable.ic_o_download, 22, OrbitColors.inkSoft(ctx), 6) {
                    runCatching { ctx.startActivity(android.content.Intent(ctx, dfast.app.receiver.ShareActivity::class.java).setAction(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra("inapp", true).putExtra("TYPE", "audio").putExtra("pre_title", it.title).putExtra("pre_author", it.author).putExtra("pre_thumb", it.thumb).putExtra("pre_duration", it.duration).putExtra(android.content.Intent.EXTRA_TEXT, it.url).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                })
                row.addView(dfast.app.util.OIcons.view(ctx, R.drawable.ic_o_chevron, 22, OrbitColors.inkSoft(ctx), 6) { dfast.app.util.PlayQueue.menu(ctx, queue[i]) }.apply { rotation = 90f })
                row.setOnClickListener { ctx.startActivity(PlayerActivity.intent(ctx, queue[i], queue.drop(i + 1), songs[i])) }
                row.setOnLongClickListener { dfast.app.util.PlayQueue.menu(ctx, queue[i]); true }
                col.addView(row)
            }
            strip.addView(col, LinearLayout.LayoutParams(pw, -2).apply { marginStart = (16 * d).toInt() })
        }
        pager.addView(strip)
        box.addView(pager)
    }

    /** One tap target for a card: an album or playlist opens its page, a song opens the player with the row as queue. */
    private fun cardClick(ctx: Context, c: dfast.app.util.YtAccountApi.MCard, i: Int, queue: List<MediaRef>, songs: List<ResultItem>): () -> Unit = {
        if (c.playlistId.isNotEmpty()) ctx.startActivity(dfast.app.ui.play.SearchResultsActivity.playlistIntent(ctx, "https://www.youtube.com/playlist?list=" + c.playlistId, c.title, audio = true))
        else if (i >= 0 && i < queue.size) ctx.startActivity(PlayerActivity.intent(ctx, queue[i], queue.drop(i + 1), songs[i]))
    }

    /**
     * A grid section keeps its grid: the page said how many across, and every cell is the same width, the cover is
     * square, the title is two lines and the subtitle one, so the grid lines up in Arabic RTL and in English alike.
     */
    private fun gridCards(ctx: Context, box: LinearLayout, cards: List<dfast.app.util.YtAccountApi.MCard>, songs: List<ResultItem>, columns: Int) {
        val d = ctx.resources.displayMetrics.density
        val cols = columns.coerceIn(1, 4)
        val pad = (16 * d).toInt()
        val gap = (10 * d).toInt()
        val cell = (ctx.resources.displayMetrics.widthPixels - 2 * pad - gap * (cols - 1)) / cols
        val queue = songs.map { MediaRef(it.url, it.title, it.author, it.thumb, it.duration, true) }
        val grid = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, 0, pad, 0) }
        cards.take(30).withIndex().chunked(cols).forEach { line ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, (10 * d).toInt()) }
            line.forEachIndexed { j, idx ->
                val i = idx.index
                val c = idx.value
                val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                val img = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = 12 * d; setColor(OrbitColors.glass2(ctx)) }
                    outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 12 * d) } }
                }
                if (c.thumb.isNotEmpty()) runCatching { Picasso.get().load(c.thumb).resize(480, 480).centerCrop().into(img) }
                col.addView(img, LinearLayout.LayoutParams(cell, cell))
                col.addView(TextView(ctx).apply {
                    text = c.title; textSize = 13f; setTextColor(OrbitColors.ink(ctx)); setPadding(0, (6 * d).toInt(), 0, 0)
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLines(2)
                }, LinearLayout.LayoutParams(cell, -2))
                col.addView(TextView(ctx).apply {
                    text = c.sub; textSize = 11f; setTextColor(OrbitColors.inkSoft(ctx))
                    maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(cell, -2))
                col.setOnClickListener { cardClick(ctx, c, i, queue, songs).invoke() }
                row.addView(col, LinearLayout.LayoutParams(cell, -2).apply { if (j < cols - 1) marginEnd = gap })
            }
            // a short last line keeps its cells at the same width instead of stretching them
            repeat(cols - line.size) { row.addView(View(ctx), LinearLayout.LayoutParams(cell, 1).apply { if (it < cols - 1) marginEnd = gap }) }
            grid.addView(row)
        }
        box.addView(grid)
    }

    /**
     * A vertical list of albums or playlists keeps its rows: cover on the leading edge, title and subtitle beside it.
     * This is the shape YouTube Music uses for a "see all" page and for a list of singles, and it is not a carousel.
     */
    private fun cardRows(ctx: Context, box: LinearLayout, cards: List<dfast.app.util.YtAccountApi.MCard>) {
        val d = ctx.resources.displayMetrics.density
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * d).toInt(), 0, (16 * d).toInt(), 0) }
        cards.take(40).forEach { c ->
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt()); gravity = android.view.Gravity.CENTER_VERTICAL }
            val img = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = 8 * d; setColor(OrbitColors.glass2(ctx)) }
                outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 8 * d) } }
            }
            if (c.thumb.isNotEmpty()) runCatching { Picasso.get().load(c.thumb).resize(240, 240).centerCrop().into(img) }
            row.addView(img, LinearLayout.LayoutParams((56 * d).toInt(), (56 * d).toInt()))
            val text = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((12 * d).toInt(), 0, 0, 0) }
            text.addView(TextView(ctx).apply {
                text = c.title; textSize = 14f; setTextColor(OrbitColors.ink(ctx))
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            if (c.sub.isNotEmpty()) text.addView(TextView(ctx).apply {
                text = c.sub; textSize = 12f; setTextColor(OrbitColors.inkSoft(ctx))
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
            row.setOnClickListener { cardClick(ctx, c, -1, emptyList(), emptyList()).invoke() }
            list.addView(row)
        }
        box.addView(list)
    }

    private fun addCards(ctx: Context, box: LinearLayout, cards: List<dfast.app.util.YtAccountApi.MCard>, songs: List<ResultItem>) {
        val d = ctx.resources.displayMetrics.density
        val row = LinearLayout(ctx).apply { setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0) }
        val queue = songs.map { MediaRef(it.url, it.title, it.author, it.thumb, it.duration, true) }
        cards.take(20).forEachIndexed { i, c ->
            val card = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0) }
            val img = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = 12 * d; setColor(OrbitColors.glass2(ctx)) }
                outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 12 * d) } }
            }
            if (c.thumb.isNotEmpty()) runCatching { Picasso.get().load(c.thumb).resize(420, 420).centerCrop().into(img) }
            card.addView(img, LinearLayout.LayoutParams((148 * d).toInt(), (148 * d).toInt()))
            // two lines are always reserved for the title and one for the subtitle, so every card in the row is the
            // same height and a long name ellipsizes instead of pushing the row taller
            card.addView(TextView(ctx).apply {
                text = c.title; textSize = 13f; setTextColor(OrbitColors.ink(ctx)); setPadding(0, (6 * d).toInt(), 0, 0)
                maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END; setLines(2)
            }, LinearLayout.LayoutParams((148 * d).toInt(), -2))
            card.addView(TextView(ctx).apply {
                text = c.sub; textSize = 11f; setTextColor(OrbitColors.inkSoft(ctx))
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams((148 * d).toInt(), -2))
            card.setOnClickListener {
                if (c.playlistId.isNotEmpty()) ctx.startActivity(dfast.app.ui.play.SearchResultsActivity.playlistIntent(ctx, "https://www.youtube.com/playlist?list=" + c.playlistId, c.title, audio = true))
                else ctx.startActivity(PlayerActivity.intent(ctx, queue[i], queue.drop(i + 1), songs[i]))
            }
            row.addView(card)
        }
        box.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) }.fadeEdges())
    }

    private fun trendingItems(ctx: Context): List<ResultItem> {
        val a = runCatching { NewPipeUtil(ctx).getTrending() }.getOrDefault(emptyList())
        if (a.isNotEmpty()) return a
        val b = runCatching { dfast.app.util.YtAccountApi.videos(ctx, "FEwhat_to_watch", needAuth = false) }.getOrDefault(emptyList())
        if (b.isNotEmpty()) return b
        return runCatching { NewPipeUtil(ctx).search("trending").getOrNull() ?: arrayListOf() }.getOrDefault(emptyList())
    }

    /** Vertical feed of large video cards (Subscriptions tab). */
    private fun feedList(ctx: Context, owner: LifecycleOwner, root: LinearLayout, key: String, load: () -> List<ResultItem>) {
        val d = ctx.resources.displayMetrics.density
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; tag = 1 }
        root.addView(box)
        val status = TextView(ctx).apply { text = "…"; textSize = 20f; gravity = Gravity.CENTER; setTextColor(OrbitColors.inkSoft(ctx)); setPadding(0, (30 * d).toInt(), 0, 0) }
        box.addView(status)
        owner.lifecycleScope.launch {
            val items = cache[key]?.takeIf { it.isNotEmpty() } ?: withContext(Dispatchers.IO) { loadSafe(ctx, key, load) }
            box.removeView(status)
            if (items.isEmpty()) {
                box.addView(TextView(ctx).apply { text = ctx.getString(R.string.o_feed_empty); gravity = Gravity.CENTER; textSize = 14f; setTextColor(OrbitColors.ink(ctx)); setPadding((24 * d).toInt(), (30 * d).toInt(), (24 * d).toInt(), (30 * d).toInt())
                    setOnClickListener { root.removeView(box); feedList(ctx, owner, root, key, load) } })
                return@launch
            }
            cache[key] = items
            val shown = items.take(40)
            val queue = shown.map { MediaRef(it.url, it.title, it.author, it.thumb, it.duration) }
            val w = ctx.resources.displayMetrics.widthPixels - (32 * d).toInt()
            shown.forEachIndexed { i, it ->
                val card = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((16 * d).toInt(), (8 * d).toInt(), (16 * d).toInt(), (10 * d).toInt()) }
                val img = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
                    background = GradientDrawable().apply { cornerRadius = 16 * d; setColor(OrbitColors.glass2(ctx)) }
                    outlineProvider = object : android.view.ViewOutlineProvider() {
                        override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 16 * d) }
                    }
                }
                if (it.thumb.isNotEmpty()) runCatching { Picasso.get().load(it.thumb).resize(720, 0).onlyScaleDown().into(img) }
                card.addView(img, LinearLayout.LayoutParams(w, w * 9 / 16))
                card.addView(TextView(ctx).apply { text = it.title; textSize = 14f; setTextColor(OrbitColors.ink(ctx)); setPadding(0, (8 * d).toInt(), 0, 0) })
                if (it.author.isNotEmpty()) card.addView(TextView(ctx).apply { text = it.author; textSize = 12f; setTextColor(OrbitColors.inkSoft(ctx)) })
                card.setOnClickListener { ctx.startActivity(PlayerActivity.intent(ctx, queue[i], queue.drop(i + 1), items[i])) }
                dfast.app.util.Press.card(card)
            dfast.app.util.Press.card(card)
                card.setOnLongClickListener { dfast.app.util.PlayQueue.menu(ctx, queue[i]); true }
                box.addView(card)
            }
        }
    }

    private fun shelf(ctx: Context, owner: LifecycleOwner, root: LinearLayout, title: String, key: String, pos: Int = -1, safe: Boolean = false, done: ((Boolean) -> Unit)? = null, load: () -> List<ResultItem>) {
        cache[key]?.let { if (it.isNotEmpty()) { addShelf(ctx, owner, root, title, it, rank = rankOf(key, ctx), audio = key in MUSIC_KEYS, key = key); done?.invoke(true); return } }
        owner.lifecycleScope.launch {
            // Show the last good copy at once, then refresh from the network (safe feeds only).
            var shown: LinearLayout? = null
            var shownItems: List<ResultItem> = emptyList()
            if (safe) {
                val old = withContext(Dispatchers.IO) { dfast.app.util.FeedCache.load(ctx, key) }
                if (old.isNotEmpty()) { shownItems = old; shown = addShelf(ctx, owner, root, title, old, rank = rankOf(key, ctx), audio = key in MUSIC_KEYS, key = key) }
            }
            var err: Throwable? = null
            val items = withContext(Dispatchers.IO) {
                if (safe) loadSafeWith(ctx, key, load).let { err = it.second; it.first }
                else runCatching { load() }.getOrElse { err = it; emptyList() }
            }
            done?.invoke(items.isNotEmpty())
            // nothing to draw and nothing held: name the failure, a network failure or a reply that carried nothing
            if (items.isEmpty() && shown == null) {
                val netFail = err is java.io.IOException
                root.addView(TextView(ctx).apply {
                    text = ctx.getString(if (netFail) R.string.o_music_offline else R.string.o_music_no_shelves)
                    gravity = Gravity.CENTER; textSize = 13f; setTextColor(OrbitColors.inkSoft(ctx))
                    val dd = ctx.resources.displayMetrics.density
                    setPadding((16 * dd).toInt(), (18 * dd).toInt(), (16 * dd).toInt(), (6 * dd).toInt())
                })
            }
            if (items.isNotEmpty()) {
                cache[key] = items
                if (shown != null && shownItems.map { it.url } == items.map { it.url }) return@launch
                shown?.let { root.removeView(it) }
                addShelf(ctx, owner, root, title, items, rank = rankOf(key, ctx), audio = key in MUSIC_KEYS, key = key)
            }
        }
    }

    private fun addShelf(ctx: Context, owner: LifecycleOwner, root: LinearLayout, title: String, items: List<ResultItem>, rank: Int = 70, audio: Boolean = false, key: String = ""): LinearLayout {
        val d = ctx.resources.displayMetrics.density
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(ctx).apply {
            text = title; setTextColor(OrbitColors.ink(ctx)); textSize = 17f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding((16 * d).toInt(), (14 * d).toInt(), (16 * d).toInt(), (8 * d).toInt())
        })
        val row = LinearLayout(ctx).apply { setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0) }
        val queue = items.take(20).map { MediaRef(it.url, it.title, it.author, it.thumb, it.duration, audio) }
        items.take(20).forEachIndexed { i, it ->
            val card = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding((4 * d).toInt(), 0, (4 * d).toInt(), 0) }
            val img = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { cornerRadius = 14 * d; setColor(OrbitColors.glass2(ctx)) }
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, 14 * d) }
                }
            }
            if (it.thumb.isNotEmpty()) runCatching { Picasso.get().load(it.thumb).resize(480, 0).onlyScaleDown().into(img) }
            card.addView(img, LinearLayout.LayoutParams((176 * d).toInt(), (99 * d).toInt()))
            card.addView(TextView(ctx).apply {
                text = it.title; textSize = 13f; setTextColor(OrbitColors.ink(ctx))
                setPadding(0, (6 * d).toInt(), 0, 0)
            }, LinearLayout.LayoutParams((176 * d).toInt(), -2))
            card.addView(TextView(ctx).apply {
                text = it.author; textSize = 11f; setTextColor(OrbitColors.inkSoft(ctx))
            }, LinearLayout.LayoutParams((176 * d).toInt(), -2))
            card.setOnClickListener { dfast.app.util.ShelfOrder.hit(ctx, key); ctx.startActivity(PlayerActivity.intent(ctx, queue[i], queue.drop(i + 1), items[i])) }
            dfast.app.util.Press.card(card)
            card.setOnLongClickListener { dfast.app.util.PlayQueue.menu(ctx, queue[i]); true }
            row.addView(card)
        }
        box.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(row) }.fadeEdges())
        box.tag = rank
        var idx = root.childCount
        for (i in 1 until root.childCount) { if (((root.getChildAt(i).tag as? Int) ?: 999) > rank) { idx = i; break } }
        root.addView(box, idx)
        return box
    }
}
