package dfast.app.util

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Real YouTube subscribe/unsubscribe and the list of subscribed channels, through the signed-in
 * session cookies (YouTube's own web requests, not an official API). Needs testing on a device.
 */
object YtAccountApi {
    /** The browse id the Music tab opens on, and the page a chip with no id of its own belongs to. */
    const val HOME_BROWSE = "FEmusic_home"

    data class Chan(val id: String, val name: String, val thumb: String)

    private var subs: List<Chan>? = null
    private val subIds = HashSet<String>()

    fun isSubscribed(id: String) = subIds.contains(id)
    fun cachedSubs(): List<Chan>? = subs
    fun clear() { subs = null; subIds.clear() }

    private fun cookies(c: Context): Map<String, String> {
        val f = GoogleAccount.sessionFile(c)
        val m = HashMap<String, String>()
        if (!f.exists()) return m
        val rows = f.readLines().map { it.removePrefix("#HttpOnly_") }.filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split("\t") }.filter { it.size >= 7 && (it[0].contains("youtube.com") || it[0].contains("google.com")) }
        // The file holds the youtube.com cookies and then the accounts.google.com ones. For a name in both, the youtube.com
        // value is the one YouTube accepts, so it is applied last.
        rows.filter { !it[0].contains("youtube.com") }.forEach { m[it[5]] = it[6] }
        rows.filter { it[0].contains("youtube.com") }.forEach { m[it[5]] = it[6] }
        return m
    }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun post(c: Context, path: String, extra: JSONObject, host: String = "www.youtube.com", client: String = "WEB",
                     ver: String = "2.20251120.01.00", needAuth: Boolean = true): JSONObject? = try {
        val ck = cookies(c)
        val sapisid = ck["SAPISID"] ?: ck["__Secure-3PAPISID"]
        if (sapisid == null && needAuth) null else {
            val ts = System.currentTimeMillis() / 1000
            val origin = "https://$host"
            val body = extra.put("context", JSONObject().put("client", JSONObject()
                .put("clientName", client).put("clientVersion", ver).put("hl", dfast.app.util.LocaleUtil.currentLocale().language.ifEmpty { "en" })))
            val conn = URL("$origin/youtubei/v1/$path?prettyPrint=false").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 15000; conn.readTimeout = 20000
            conn.setRequestProperty("Content-Type", "application/json")
            if (ck.isNotEmpty()) conn.setRequestProperty("Cookie", ck.entries.joinToString("; ") { "${it.key}=${it.value}" })
            if (sapisid != null) conn.setRequestProperty("Authorization", "SAPISIDHASH ${ts}_${sha1("$ts $sapisid $origin")}")
            conn.setRequestProperty("Origin", origin); conn.setRequestProperty("X-Origin", origin)
            conn.setRequestProperty("X-Goog-AuthUser", "0")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode in 200..299) JSONObject(conn.inputStream.bufferedReader().readText()) else null
        }
    } catch (e: Exception) { null }

    /** Returns true when YouTube accepted the change. */
    fun setSubscribed(c: Context, channelId: String, on: Boolean): Boolean {
        val r = post(c, if (on) "subscription/subscribe" else "subscription/unsubscribe", JSONObject().put("channelIds", JSONArray().put(channelId)))
        if (r != null) { if (on) subIds.add(channelId) else subIds.remove(channelId); subs = null }
        return r != null
    }

    private fun walk(o: Any?, out: MutableList<Chan>) {
        when (o) {
            is JSONObject -> {
                val cr = o.optJSONObject("channelRenderer")
                if (cr != null) {
                    val id = cr.optString("channelId")
                    val t = cr.optJSONObject("title")
                    val name = t?.optString("simpleText").orEmpty().ifEmpty { t?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty() }
                    val th = cr.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                    var u = th?.optJSONObject(th.length() - 1)?.optString("url").orEmpty()
                    if (u.startsWith("//")) u = "https:$u"
                    if (id.isNotEmpty()) out.add(Chan(id, name, u))
                }
                o.keys().forEach { walk(o.opt(it), out) }
            }
            is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), out)
        }
    }

    /** Subscribed channels of the signed-in account (first page). Call off the main thread. */
    fun listSubscriptions(c: Context, force: Boolean = false): List<Chan> {
        if (!force) subs?.let { return it }
        val r = post(c, "browse", JSONObject().put("browseId", "FEchannels")) ?: return emptyList()
        val out = ArrayList<Chan>()
        walk(r, out)
        val list = out.distinctBy { it.id }
        subs = list
        subIds.clear(); list.forEach { subIds.add(it.id) }
        return list
    }

    private fun txt(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val r = o.optJSONArray("runs") ?: return o.optString("content")
        return (0 until r.length()).joinToString("") { r.optJSONObject(it)?.optString("text").orEmpty() }
    }
    private fun lastThumb(o: JSONObject?): String {
        val th = o?.optJSONArray("thumbnails") ?: return ""
        var u = th.optJSONObject(th.length() - 1)?.optString("url").orEmpty()
        if (u.startsWith("//")) u = "https:$u"
        return u
    }

    private fun item(id: String, title: String, author: String, dur: String, thumb: String) =
        dfast.app.database.models.ResultItem(0, "https://www.youtube.com/watch?v=$id", title, author, dur,
            thumb.ifEmpty { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }, "youtube", "", emptyList(), "", null)

    /** Parser entry point, also used by the regression tests (src/test). See docs/FEED_SAFEGUARDS.md. */
    internal fun parseVideoItems(root: Any?): List<dfast.app.database.models.ResultItem> {
        val out = ArrayList<dfast.app.database.models.ResultItem>(); collect(root, out)
        return out.distinctBy { it.url }.filter { it.title.isNotBlank() }
    }

    private fun collect(o: Any?, out: MutableList<dfast.app.database.models.ResultItem>) {
        when (o) {
            is JSONObject -> {
                for (k in listOf("videoRenderer", "compactVideoRenderer", "gridVideoRenderer", "playlistVideoRenderer")) {
                    val v = o.optJSONObject(k) ?: continue
                    val id = v.optString("videoId")
                    if (id.isNotEmpty()) out.add(item(id, txt(v.optJSONObject("title")),
                        txt(v.optJSONObject("ownerText") ?: v.optJSONObject("longBylineText") ?: v.optJSONObject("shortBylineText")),
                        txt(v.optJSONObject("lengthText")), lastThumb(v.optJSONObject("thumbnail"))))
                }
                val lv = o.optJSONObject("lockupViewModel")
                if (lv != null && lv.optString("contentType").contains("VIDEO")) {
                    val id = lv.optString("contentId")
                    val md = lv.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
                    val title = md?.optJSONObject("title")?.optString("content").orEmpty()
                    val rows = md?.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")?.optJSONArray("metadataRows")
                    val author = rows?.optJSONObject(0)?.optJSONArray("metadataParts")?.optJSONObject(0)?.optJSONObject("text")?.optString("content").orEmpty()
                    if (id.isNotEmpty() && title.isNotEmpty()) out.add(item(id, title, author, "", "https://i.ytimg.com/vi/$id/hqdefault.jpg"))
                }
                for (k in listOf("videoWithContextRenderer", "reelItemRenderer", "playlistPanelVideoRenderer")) {
                    val v = o.optJSONObject(k) ?: continue
                    val id = v.optString("videoId")
                    if (id.isNotEmpty()) out.add(item(id, txt(v.optJSONObject("headline") ?: v.optJSONObject("title")),
                        txt(v.optJSONObject("shortBylineText") ?: v.optJSONObject("longBylineText")), txt(v.optJSONObject("lengthText")), lastThumb(v.optJSONObject("thumbnail"))))
                }
                val sl = o.optJSONObject("shortsLockupViewModel")
                if (sl != null) {
                    val id = sl.optJSONObject("onTap")?.optJSONObject("innertubeCommand")?.optJSONObject("reelWatchEndpoint")?.optString("videoId").orEmpty()
                    val t = sl.optJSONObject("overlayMetadata")?.optJSONObject("primaryText")?.optString("content").orEmpty()
                    if (id.isNotEmpty() && t.isNotEmpty()) out.add(item(id, t, "", "", "https://i.ytimg.com/vi/$id/hqdefault.jpg"))
                }
                val tr = o.optJSONObject("musicTwoRowItemRenderer")
                if (tr != null) {
                    val id = tr.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
                    if (id.isNotEmpty()) out.add(item(id, txt(tr.optJSONObject("title")), txt(tr.optJSONObject("subtitle")), "",
                        lastThumb(tr.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail"))))
                }
                val rl = o.optJSONObject("musicResponsiveListItemRenderer")
                if (rl != null) {
                    val id = rl.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                    val cols = rl.optJSONArray("flexColumns")
                    fun col(i: Int) = txt(cols?.optJSONObject(i)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
                    if (id.isNotEmpty()) out.add(item(id, col(0), col(1), "",
                        lastThumb(rl.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail"))))
                }
                o.keys().forEach { collect(o.opt(it), out) }
            }
            is JSONArray -> for (i in 0 until o.length()) collect(o.opt(i), out)
        }
    }

    /** Videos of a YouTube browse page (home, subscriptions, history...). Works signed out for the home feed. Call off the main thread. */
    fun videos(c: Context, browseId: String, needAuth: Boolean = true): List<dfast.app.database.models.ResultItem> {
        // safeguard 1: one automatic retry when the request fails or the page holds no videos
        var r: JSONObject? = null
        val out = ArrayList<dfast.app.database.models.ResultItem>()
        for (attempt in 0..1) {
            r = post(c, "browse", JSONObject().put("browseId", browseId), needAuth = needAuth)
            out.clear(); if (r != null) collect(r, out)
            if (out.isNotEmpty()) break
            if (attempt == 0) Thread.sleep(1500)
        }
        if (r == null) return emptyList()
        var tok = webCont(r)
        var pages = 0
        while (tok.isNotEmpty() && out.size < 30 && pages < 3) {
            val r2 = post(c, "browse", JSONObject().put("continuation", tok), needAuth = needAuth) ?: break
            collect(r2, out); tok = webCont(r2); pages++
        }
        return out.distinctBy { it.url }.filter { it.title.isNotBlank() }
    }

    private fun collectOwn(o: Any?, out: MutableList<dfast.app.database.models.ResultItem>) {
        when (o) {
            is JSONObject -> {
                val v = o.optJSONObject("playlistVideoRenderer")
                if (v != null) {
                    val id = v.optString("videoId")
                    if (id.isNotEmpty()) out.add(item(id, txt(v.optJSONObject("title")), txt(v.optJSONObject("shortBylineText") ?: v.optJSONObject("longBylineText")),
                        txt(v.optJSONObject("lengthText")), lastThumb(v.optJSONObject("thumbnail"))))
                }
                o.keys().forEach { collectOwn(o.opt(it), out) }
            }
            is JSONArray -> for (i in 0 until o.length()) collectOwn(o.opt(i), out)
        }
    }

    /** The playlist's own entries only (no suggested or related videos that the page also carries), every page. Falls back to videos() when the page has no playlist rows. Call off the main thread. */
    fun playlistItems(c: Context, playlistId: String): List<dfast.app.database.models.ResultItem> {
        val r = post(c, "browse", JSONObject().put("browseId", "VL$playlistId"))
        val own = ArrayList<dfast.app.database.models.ResultItem>()
        if (r != null) {
            collectOwn(r, own)
            var tok = webCont(r); var pages = 0
            while (tok.isNotEmpty() && pages < 30) {
                val r2 = post(c, "browse", JSONObject().put("continuation", tok)) ?: break
                collectOwn(r2, own); tok = webCont(r2); pages++
            }
        }
        val res = own.distinctBy { it.url }.filter { it.title.isNotBlank() }
        return if (res.isNotEmpty()) res else videos(c, "VL$playlistId")
    }

    /** Rows of a YouTube Music playlist shelf (the playlist's own songs only; suggestions live in other shelves). */
    internal fun musicRows(arr: JSONArray?, out: MutableList<dfast.app.database.models.ResultItem>) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val rl = arr.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
            val id = rl.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
            if (id.isEmpty()) continue
            val cols = rl.optJSONArray("flexColumns")
            fun col(k: Int) = txt(cols?.optJSONObject(k)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
            val dur = txt(rl.optJSONArray("fixedColumns")?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text"))
            out.add(item(id, col(0), col(1).substringBefore(" \u2022 "), dur, ""))
        }
    }

    /** The playlist exactly as YouTube Music shows it (same list and count as the Home card), including songs the web page leaves out. Empty when it fails. Call off the main thread. */
    fun musicPlaylistItems(c: Context, playlistId: String): List<dfast.app.database.models.ResultItem> {
        val r = post(c, "browse", JSONObject().put("browseId", "VL$playlistId"), host = "music.youtube.com", client = "WEB_REMIX", ver = "1.20250120.01.00", needAuth = false) ?: return emptyList()
        val shelf = findKey(r, "musicPlaylistShelfRenderer") ?: return emptyList()
        val out = ArrayList<dfast.app.database.models.ResultItem>()
        musicRows(shelf.optJSONArray("contents"), out)
        var tok = contToken(shelf.optJSONArray("continuations")).ifEmpty { webCont(shelf.optJSONArray("contents")) }
        var pages = 0
        while (tok.isNotEmpty() && pages < 30) {
            val r2 = post(c, "browse", JSONObject().put("continuation", tok), host = "music.youtube.com", client = "WEB_REMIX", ver = "1.20250120.01.00", needAuth = false) ?: break
            val sc = findKey(r2, "musicPlaylistShelfContinuation")
            if (sc != null) { musicRows(sc.optJSONArray("contents"), out); tok = contToken(sc.optJSONArray("continuations")).ifEmpty { webCont(sc.optJSONArray("contents")) } }
            else break // a shape this reader does not know: keep what was read, never guess
            pages++
        }
        return out.distinctBy { it.url }.filter { it.title.isNotBlank() }
    }

    internal fun webCont(o: Any?): String {
        when (o) {
            is JSONObject -> {
                o.optJSONObject("continuationItemRenderer")?.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotEmpty() }?.let { return it }
                o.keys().forEach { k -> val t = webCont(o.opt(k)); if (t.isNotEmpty()) return t }
            }
            is JSONArray -> for (i in 0 until o.length()) { val t = webCont(o.opt(i)); if (t.isNotEmpty()) return t }
        }
        return ""
    }


    /**
     * A card's target, kept as the kind it really is: [playlistId] is a playlist ("OLAK5uy_..." / "PL..."), [albumId] is
     * an album browse id ("MPREb_..."). Flattening the two into one string is what made an album open as a playlist
     * and come back empty: the playlist reader asks for "VL" + the id, and "VLMPREb_..." is not a playlist.
     */
    data class MCard(val title: String, val sub: String, val thumb: String, val playlistId: String, val albumId: String = "")
    data class MShelf(val title: String, val songs: List<dfast.app.database.models.ResultItem>, val cards: List<MCard>, val list: Boolean = false)
    /**
     * A chip carries the page it belongs to, not only its params. The moods and genres page hands out chips that only
     * make sense with the browse id they arrived with, and every chip read from the Music home keeps that id anyway.
     */
    data class MChip(val title: String, val params: String, val browseId: String = HOME_BROWSE)
    /** A mood or genre button: the service's own label and the category page it opens. */
    data class MButton(val label: String, val browseId: String, val params: String)
    /** One grid of navigation buttons under the service's own heading ("المزاج واللحظات المميزة", "الأنواع الموسيقية"). */
    data class MButtonGrid(val title: String, val buttons: List<MButton>)
    /** [message] is the page's own sentence when it has no shelves to show (a signed-out library page says so instead of being empty). */
    data class MPage(val chips: List<MChip>, val shelves: List<MShelf>, val message: String = "", val buttons: List<MButtonGrid> = emptyList())

    private fun mThumb(o: JSONObject?): String =
        lastThumb(o?.optJSONObject("musicThumbnailRenderer")?.optJSONObject("thumbnail") ?: o?.optJSONObject("croppedSquareThumbnailRenderer")?.optJSONObject("thumbnail"))

    internal fun parseShelf(sh: JSONObject): MShelf? {
        val title = txt(sh.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")?.optJSONObject("title"))
        val contents = sh.optJSONArray("contents") ?: return null
        return shelfOf(title, contents)
    }

    /**
     * One section of any shape YouTube Music answers with, mapped to the same shelf the carousels produce.
     *
     * A browse page is not always a row of carousels: "Moods and genres" is two grids, a library or history page is
     * one item section, a chart page opens on a vertical shelf. The parser used to read only
     * `musicCarouselShelfRenderer`, so those pages arrived as zero shelves and the tab said "no results" while the
     * page itself had content. The items inside are the same two renderers the carousels carry, so one mapper serves
     * every shape and the drawing code is untouched.
     */
    internal fun shelfOf(title: String, contents: JSONArray, titled: Boolean = true): MShelf? {
        val songs = ArrayList<dfast.app.database.models.ResultItem>()
        val cards = ArrayList<MCard>()
        for (i in 0 until contents.length()) {
            val e = contents.optJSONObject(i) ?: continue
            val rl = e.optJSONObject("musicResponsiveListItemRenderer")
            if (rl != null) {
                val id = rl.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                val cols = rl.optJSONArray("flexColumns")
                fun col(k: Int) = txt(cols?.optJSONObject(k)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
                if (id.isNotEmpty()) songs.add(item(id, col(0), col(1), "", mThumb(rl.optJSONObject("thumbnail"))))
                else {
                    // a list row that is a playlist or an album (no video id) used to be dropped, which made its whole shelf vanish: keep it as a card
                    val nav = rl.optJSONObject("navigationEndpoint")
                    var pl = nav?.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId").orEmpty()
                    var alb = ""
                    if (pl.isEmpty()) {
                        val b = nav?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                        if (b.startsWith("VL")) pl = b.substring(2) else if (b.startsWith("MPRE")) alb = b else if (b.startsWith("OLAK")) pl = b
                    }
                    if (pl.isNotEmpty() || alb.isNotEmpty()) cards.add(MCard(col(0), col(1), mThumb(rl.optJSONObject("thumbnail")), pl, alb))
                }
                continue
            }
            val tr = e.optJSONObject("musicTwoRowItemRenderer") ?: continue
            val nav = tr.optJSONObject("navigationEndpoint")
            val vid = nav?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
            val th = mThumb(tr.optJSONObject("thumbnailRenderer"))
            if (vid.isNotEmpty()) { songs.add(item(vid, txt(tr.optJSONObject("title")), txt(tr.optJSONObject("subtitle")), "", th)); continue }
            var pl = nav?.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId").orEmpty()
            var alb = ""
            if (pl.isEmpty()) {
                val b = nav?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                if (b.startsWith("VL")) pl = b.substring(2) else if (b.startsWith("MPRE")) alb = b else if (b.startsWith("OLAK")) pl = b
            }
            if (pl.isNotEmpty() || alb.isNotEmpty()) cards.add(MCard(txt(tr.optJSONObject("title")), txt(tr.optJSONObject("subtitle")), th, pl, alb))
        }
        if ((titled && title.isEmpty()) || (songs.isEmpty() && cards.isEmpty())) return null
        return MShelf(title, songs, cards, list = songs.size >= 3 && cards.isEmpty() && contents.optJSONObject(0)?.has("musicResponsiveListItemRenderer") == true)
    }

    /** Parser entry point for the browse shapes, also used by the regression tests (src/test). */
    internal fun parseShelves(root: Any?): List<MShelf> {
        val out = ArrayList<MShelf>()
        shelves(root, out)
        return out
    }

    internal fun parseChips(root: Any?): List<MChip> {
        val out = ArrayList<MChip>()
        chips(root, out)
        return out
    }

    /** Parser entry point for the button grids, also used by the regression tests (src/test). */
    internal fun parseButtonGrids(root: Any?): List<MButtonGrid> {
        val out = ArrayList<MButtonGrid>()
        buttonGrids(root, out)
        return out
    }

    /**
     * A page made of buttons instead of rows. "Moods and genres" is two grids of `musicNavigationButtonRenderer`, 39
     * buttons in all, and each button names its own category page. They are not shelves and not chip-cloud chips, so
     * before this they arrived as a page with nothing on it and the tab said so.
     */
    private fun buttonGrids(o: Any?, out: MutableList<MButtonGrid>) {
        when (o) {
            is JSONObject -> {
                val g = o.optJSONObject("gridRenderer")
                if (g != null) {
                    val items = g.optJSONArray("items")
                    if (items != null) {
                        val buttons = ArrayList<MButton>()
                        for (i in 0 until items.length()) {
                            val b = items.optJSONObject(i)?.optJSONObject("musicNavigationButtonRenderer") ?: continue
                            val label = txt(b.optJSONObject("buttonText"))
                            // the moods grid puts the endpoint under clickCommand; the Explore grid puts it on the
                            // button itself, so both shapes are read here
                            val be = b.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint")
                                ?: b.optJSONObject("browseEndpoint")
                            val bid = be?.optString("browseId").orEmpty()
                            if (label.isNotEmpty() && bid.isNotEmpty()) buttons.add(MButton(label, bid, be?.optString("params").orEmpty()))
                        }
                        if (buttons.isNotEmpty()) out.add(MButtonGrid(
                            txt(g.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")?.optJSONObject("title")), buttons))
                    }
                }
                o.keys().forEach { buttonGrids(o.opt(it), out) }
            }
            is JSONArray -> for (i in 0 until o.length()) buttonGrids(o.opt(i), out)
        }
    }

    /**
     * The sentence a page carries when it has nothing to list: a library page read without a session answers with a
     * message ("تسجيل الدخول لعرض سجلّك") and no rows. Read it so the tab can say what the page said instead of
     * claiming there are no results.
     */
    internal fun parseMessage(root: Any?): String {
        when (root) {
            is JSONObject -> {
                val m = root.optJSONObject("messageRenderer")
                if (m != null) {
                    val t = txt(m.optJSONObject("text")).ifEmpty { txt(m.optJSONObject("title")) }
                    if (t.isNotEmpty()) return t
                }
                root.keys().forEach { k -> val t = parseMessage(root.opt(k)); if (t.isNotEmpty()) return t }
            }
            is JSONArray -> for (i in 0 until root.length()) { val t = parseMessage(root.opt(i)); if (t.isNotEmpty()) return t }
        }
        return ""
    }

    private fun shelves(o: Any?, out: MutableList<MShelf>) {
        when (o) {
            is JSONObject -> {
                val sh = o.optJSONObject("musicCarouselShelfRenderer")
                if (sh != null) parseShelf(sh)?.let { out.add(it) }
                // a grid of albums or artists: the page shape behind "moods and genres" and the new-releases grid
                o.optJSONObject("gridRenderer")?.let { g ->
                    val items = g.optJSONArray("items")
                    if (items != null) shelfOf(txt(g.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")?.optJSONObject("title")), items)?.let { out.add(it) }
                }
                // a vertical shelf: a chart page opens on one, and its rows are the same row renderer a carousel holds
                o.optJSONObject("musicShelfRenderer")?.let { m ->
                    val items = m.optJSONArray("contents")
                    if (items != null) shelfOf(txt(m.optJSONObject("title")), items)?.let { out.add(it) }
                }
                // a plain item section: history and library pages are one of these and nothing else
                o.optJSONObject("itemSectionRenderer")?.let { m ->
                    val items = m.optJSONArray("contents")
                    if (items != null) shelfOf(txt(m.optJSONObject("header")?.optJSONObject("musicShelfHeaderRenderer")?.optJSONObject("title")), items)?.let { out.add(it) }
                }
                o.keys().forEach { shelves(o.opt(it), out) }
            }
            is JSONArray -> for (i in 0 until o.length()) shelves(o.opt(i), out)
        }
    }

    private fun contToken(o: Any?): String {
        when (o) {
            is JSONObject -> {
                o.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotEmpty() }?.let { return it }
                o.keys().forEach { k -> val t = contToken(o.opt(k)); if (t.isNotEmpty()) return t }
            }
            is JSONArray -> for (i in 0 until o.length()) { val t = contToken(o.opt(i)); if (t.isNotEmpty()) return t }
        }
        return ""
    }

    private fun chips(o: Any?, out: MutableList<MChip>) {
        when (o) {
            is JSONObject -> {
                val ch = o.optJSONObject("chipCloudChipRenderer")
                if (ch != null) {
                    val t = txt(ch.optJSONObject("text"))
                    val be = ch.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    val pr = be?.optString("params").orEmpty()
                    // the id the chip arrived with is the page it belongs to; a chip with no id is the home's own chip
                    val bid = be?.optString("browseId").orEmpty().ifEmpty { HOME_BROWSE }
                    if (t.isNotEmpty() && pr.isNotEmpty()) out.add(MChip(t, pr, bid))
                }
                o.keys().forEach { chips(o.opt(it), out) }
            }
            is JSONArray -> for (i in 0 until o.length()) chips(o.opt(i), out)
        }
    }

    /** YouTube Music home (signed in or not): mood chips plus personalised shelves in YouTube's order, one continuation page. Call off the main thread. */
    fun musicPage(c: Context, params: String? = null, browseId: String = HOME_BROWSE): MPage {
        val body = JSONObject().put("browseId", browseId)
        if (!params.isNullOrEmpty()) body.put("params", params)
        val r = post(c, "browse", body, host = "music.youtube.com", client = "WEB_REMIX", ver = "1.20250120.01.00", needAuth = false) ?: return MPage(emptyList(), emptyList())
        val out = ArrayList<MShelf>(); shelves(r, out)
        val ch = ArrayList<MChip>(); chips(r, ch)
        val tok = contToken(r)
        if (tok.isNotEmpty()) {
            val r2 = post(c, "browse", JSONObject().put("continuation", tok), host = "music.youtube.com", client = "WEB_REMIX", ver = "1.20250120.01.00", needAuth = false)
            if (r2 != null) shelves(r2, out)
        }
        return MPage(ch.distinctBy { it.title }, out, parseMessage(r), parseButtonGrids(r))
    }

    /**
     * The site's own player answer for one song: the audio streams themselves, best first, from a single request -
     * no page fetch, no signature transform and no format list. That is the shape SoundCloud's own path has, and it
     * is what the player call inside the site's own page does. The caller proves a candidate before it plays it, and
     * on a refusal takes the next one from this same answer instead of extracting again.
     */
    fun musicAudioCandidates(c: Context, videoId: String): List<String> {
        if (videoId.isEmpty()) return emptyList()
        val body = JSONObject().put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true)
        val r = post(c, "player", body, host = "music.youtube.com", client = "WEB_REMIX",
            ver = "1.20250120.01.00", needAuth = false) ?: return emptyList()
        val status = r.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        if (status.isNotEmpty() && status != "OK") return emptyList()
        val sd = r.optJSONObject("streamingData") ?: return emptyList()
        val found = ArrayList<Pair<Int, String>>()
        fun take(arr: org.json.JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                if (!f.optString("mimeType").startsWith("audio")) continue
                val u = f.optString("url")
                // a ciphered format carries no url here, and reading one is not this path's job
                if (u.isEmpty()) continue
                found.add(f.optInt("bitrate", 0) to u)
            }
        }
        take(sd.optJSONArray("adaptiveFormats"))
        take(sd.optJSONArray("formats"))
        return found.sortedByDescending { it.first }.map { it.second }.take(3)
    }

    /**
     * The site's own player answer for a plain YouTube watch page: the WEB client on www.youtube.com, which is what
     * the site itself calls. Only the audio formats that come back with a ready url are returned - a ciphered format
     * carries no url here, and reading one would mean running the site's player script, which this app does not do.
     * So this path is a gift when it answers and a no-op when it does not: the extractor keeps its turn either way.
     */
    fun webAudioCandidates(c: Context, videoId: String): List<String> {
        if (videoId.isEmpty()) return emptyList()
        val body = JSONObject().put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true)
        val r = post(c, "player", body, host = "www.youtube.com", client = "WEB", needAuth = false) ?: return emptyList()
        val status = r.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
        if (status.isNotEmpty() && status != "OK") return emptyList()
        val sd = r.optJSONObject("streamingData") ?: return emptyList()
        val found = ArrayList<Pair<Int, String>>()
        fun take(arr: org.json.JSONArray?) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                if (!f.optString("mimeType").startsWith("audio")) continue
                val u = f.optString("url")
                if (u.isEmpty()) continue          // ciphered: not this path's job
                found.add(f.optInt("bitrate", 0) to u)
            }
        }
        take(sd.optJSONArray("adaptiveFormats"))
        take(sd.optJSONArray("formats"))
        return found.sortedByDescending { it.first }.map { it.second }.take(3)
    }

    fun musicShelves(c: Context): List<MShelf> = musicPage(c).shelves

    /** Videos and songs of the signed-in YouTube Music home. */
    fun musicHome(c: Context): List<dfast.app.database.models.ResultItem> {
        val r = post(c, "browse", JSONObject().put("browseId", "FEmusic_home"), host = "music.youtube.com", client = "WEB_REMIX", ver = "1.20250120.01.00") ?: return emptyList()
        val out = ArrayList<dfast.app.database.models.ResultItem>()
        collect(r, out)
        return out.distinctBy { it.url }.filter { it.title.isNotBlank() }
    }

    private fun findKey(o: Any?, key: String): JSONObject? {
        when (o) {
            is JSONObject -> { o.optJSONObject(key)?.let { return it }; o.keys().forEach { k -> findKey(o.opt(k), key)?.let { return it } } }
            is JSONArray -> for (i in 0 until o.length()) findKey(o.opt(i), key)?.let { return it }
        }
        return null
    }

    /** Name and photo of the signed-in account, or null. Call off the main thread. */
    fun accountInfo(c: Context): Pair<String, String>? {
        val r = post(c, "account/account_menu", JSONObject()) ?: return null
        val name = txt(findKey(r, "accountName"))
        val photo = lastThumb(findKey(r, "accountPhoto"))
        return if (name.isNotBlank() || photo.isNotBlank()) name to photo else null
    }
}
