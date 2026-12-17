package dfast.app.util

import org.json.JSONArray
import org.json.JSONObject

/** One playable row of a YouTube Music search. plays is 0 when the row carried no count. */
data class MusicRow(val title: String, val videoId: String, val artist: String, val duration: String, val thumb: String, val plays: Long = 0, val wide: Boolean = false, val countText: String = "")

/**
 * The Music tab's search, read from InnerTube's music/search.
 *
 * The response carries its rows as musicResponsiveListItemRenderer inside itemSectionRenderer, and musicShelfRenderer is
 * absent even in the InnerTube response, which is why the extractor's own music search answers every query with
 * nothing. Search only: channels, playlists and related keep their own paths.
 *
 * A body that carries items but parses to no rows is a parser failure, not "no matches". [isParserFailure] tells the
 * two apart so the caller can log it and take the retry path instead of drawing an empty list.
 */
object MusicSearch {
    /** the HTTP code of the last search call, so a log line can tell a refused request from an empty answer */
    @Volatile var lastResponseCode: Int = 0
    const val CLIENT = "WEB_REMIX"
    const val CLIENT_VERSION = "1.20250120.01.00"

    /** the browser string every call sends: the music endpoints answer a bare client differently from a browser */
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"
    /** where the visitor id the service hands us is kept between runs */
    private const val SESSION_PREFS = "dfast_music_session"
    private const val KEY_VISITOR = "visitor_data"

    // Exact filter bytes captured on the signed-out Music site for these two chips.
    const val SONGS = "EgWKAQIIAWoSEAUQChADEAQQCRAOEBUQEBAR"
    const val ARTISTS = "EgWKAQIgAWoSEAUQChADEAQQCRAOEBUQEBAR"
    const val VIDEOS = "EgWKAQIQAWoOEAQQBRAKEAMQCRAOEBA="
    private const val FILTER_CLIENT_VERSION = "1.20261208.11.00"
    private const val FILTER_CLIENT_HEADER = "67"
    internal fun usesSiteFilter(params: String) = params == SONGS || params == ARTISTS

    data class ArtistAction(val label: String, val playlistId: String = "", val params: String = "")
    data class Artist(val name: String, val id: String, val thumb: String, val actions: List<ArtistAction> = emptyList())

    fun parseArtists(root: JSONObject): List<Artist> = renderers(root).mapNotNull { r ->
        val name = runs(r.optJSONArray("flexColumns")?.optJSONObject(0))?.firstOrNull()?.optString("text")?.trim().orEmpty()
        val browse = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        val type = browse?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType")
        val id = browse?.optString("browseId").orEmpty()
        // the artist row carries its avatar in the same thumbnail slot a song row uses; read it here or the row
        // draws an empty circle beside a name that came through fine
        val thumbs = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        if (type != "MUSIC_PAGE_TYPE_ARTIST" || name.isEmpty() || !id.startsWith("UC")) return@mapNotNull null
        val menu = r.optJSONObject("menu")?.optJSONObject("menuRenderer")?.optJSONArray("items")
        val actions = (0 until (menu?.length() ?: 0)).mapNotNull action@{ index ->
            val item = menu?.optJSONObject(index)?.optJSONObject("menuNavigationItemRenderer") ?: return@action null
            val label = item.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
            if (label.isBlank()) return@action null
            val nav = item.optJSONObject("navigationEndpoint") ?: return@action null
            val playlist = nav.optJSONObject("watchPlaylistEndpoint")
            val playlistId = playlist?.optString("playlistId").orEmpty()
            when {
                playlistId.isNotBlank() -> ArtistAction(label, playlistId, playlist?.optString("params").orEmpty())
                nav.has("shareEntityEndpoint") -> ArtistAction(label)
                else -> null
            }
        }
        Artist(name, id, thumb, actions)
    }

    private fun clientContext(language: String, visitor: String, siteFilter: Boolean = false): JSONObject = JSONObject().put(
        "client",
        JSONObject()
            .put("clientName", CLIENT)
            .put("clientVersion", if (siteFilter) FILTER_CLIENT_VERSION else CLIENT_VERSION)
            .put("hl", language.ifEmpty { "en" })
            .put("gl", "US")
            // the id the service issued us travels inside the client context, which is where InnerTube reads it. With
            // no id the field is left out entirely, so the first call of a fresh install stays the anonymous one
            .apply { if (visitor.isNotEmpty()) put("visitorData", visitor) }
    )

    fun requestBody(query: String, language: String, params: String = "", visitor: String = ""): JSONObject = JSONObject()
        .put("context", searchContext(language, visitor, usesSiteFilter(params)))
        .put("query", query)
        .apply { if (params.isNotEmpty()) put("params", params) }
        .apply { if (usesSiteFilter(params)) put("inlineSettingStatus", "INLINE_SETTING_STATUS_ON") }

    private fun searchContext(language: String, visitor: String, siteFilter: Boolean) =
        clientContext(language, visitor, siteFilter).apply {
            if (siteFilter) put("request", JSONObject().put("useSsl", true))
        }

    private fun sendSearchBody(conn: java.net.HttpURLConnection, body: JSONObject, siteFilter: Boolean) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        if (siteFilter) java.util.zip.GZIPOutputStream(conn.outputStream).use { it.write(bytes) }
        else conn.outputStream.use { it.write(bytes) }
    }

    private fun setFilterHeaders(conn: java.net.HttpURLConnection, siteFilter: Boolean) {
        if (!siteFilter) return
        conn.setRequestProperty("X-YouTube-Client-Name", FILTER_CLIENT_HEADER)
        conn.setRequestProperty("X-YouTube-Client-Version", FILTER_CLIENT_VERSION)
        conn.setRequestProperty("Content-Encoding", "gzip")
    }

    /** every row container the body carries, playable or not: this is what separates "no matches" from "shape changed" */
    fun itemCount(root: JSONObject): Int = renderers(root).size

    fun isParserFailure(root: JSONObject): Boolean = itemCount(root) > 0 && parse(root).isEmpty()

    fun parse(root: JSONObject): List<MusicRow> = renderers(root).mapNotNull { row(it) }

    /**
     * The site's Top result card.
     *
     * YouTube Music's search page opens on a no-chip search that draws one card above a mixed list: the best match,
     * with its own artwork, a type line and its artist. The Songs shelf carries no such card, so this only answers for
     * the no-chip view, which is the view the tab opens on.
     */
    data class MusicCard(
        val title: String, val subtitle: String, val videoId: String, val thumb: String,
        val artistId: String = "", val actions: List<ArtistAction> = emptyList(), val preview: List<MusicRow> = emptyList()
    )

    fun parseCard(root: JSONObject): MusicCard? {
        var found: JSONObject? = null
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    val c = o.optJSONObject("musicCardShelfRenderer")
                    if (c != null) { if (found == null) found = c }
                    else { val k = o.keys(); while (k.hasNext()) walk(o.opt(k.next())) }
                }
                is org.json.JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(root)
        val card = found ?: return null
        val title = card.optJSONObject("title")?.optJSONArray("runs")?.let { r ->
            (0 until r.length()).mapNotNull { r.optJSONObject(it)?.optString("text") }.joinToString("").trim()
        }.orEmpty()
        if (title.isEmpty()) return null
        val sub = card.optJSONObject("subtitle")?.optJSONArray("runs")?.let { r ->
            (0 until r.length()).mapNotNull { r.optJSONObject(it)?.optString("text") }
                .filter { it.isNotBlank() && it.trim() != "\u2022" }.joinToString(" \u00B7 ").trim()
        }.orEmpty()
        val videoId = card.optJSONObject("onTap")?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
        val thumbs = card.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1).optString("url")
        val browse = card.optJSONObject("onTap")?.optJSONObject("browseEndpoint")
        val onTapArtist = browse?.takeIf {
            it.optJSONObject("browseEndpointContextSupportedConfigs")?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType") == "MUSIC_PAGE_TYPE_ARTIST"
        }?.optString("browseId")?.takeIf { it.startsWith("UC") }.orEmpty()
        // a card that has a video to play taps through to the video, so its own tap carries no artist page; the artist
        // link is already in the answer this card came from (the subtitle's artist run, or the card's own rows), so it
        // is read from there rather than asked for again
        fun artistIn(o: Any?): String {
            if (o is JSONObject) {
                val b = o.optJSONObject("browseEndpoint")
                if (b != null) {
                    val cfg = b.optJSONObject("browseEndpointContextSupportedConfigs")
                        ?.optJSONObject("browseEndpointContextMusicConfig")
                    val id = b.optString("browseId")
                    if (cfg?.optString("pageType") == "MUSIC_PAGE_TYPE_ARTIST" && id.startsWith("UC")) return id
                }
                val keys = o.keys()
                while (keys.hasNext()) { val v = artistIn(o.opt(keys.next())); if (v.isNotEmpty()) return v }
            } else if (o is org.json.JSONArray) {
                for (i in 0 until o.length()) { val v = artistIn(o.opt(i)); if (v.isNotEmpty()) return v }
            }
            return ""
        }
        val artistId = onTapArtist.ifEmpty { artistIn(card) }
        val buttons = card.optJSONArray("buttons")
        val actions = (0 until (buttons?.length() ?: 0)).mapNotNull { i ->
            val b = buttons?.optJSONObject(i)?.optJSONObject("buttonRenderer") ?: return@mapNotNull null
            val ep = b.optJSONObject("command")?.optJSONObject("watchPlaylistEndpoint") ?: return@mapNotNull null
            val label = b.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
            val id = ep.optString("playlistId")
            if (label.isBlank() || id.isBlank()) null else ArtistAction(label, id, ep.optString("params"))
        }
        val contents = card.optJSONArray("contents")
        val preview = (0 until (contents?.length() ?: 0)).mapNotNull { i ->
            contents?.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer")?.let(::row)
        }.take(3)
        return MusicCard(title, sub, videoId, thumb, artistId, actions, preview)
    }

    /**
     * The visitor id the service handed us, kept across runs.
     *
     * Every reply mints a fresh visitorData, which means the app presented none and each search looked like a brand new
     * client. The Songs filter is the one that answers such a client with nothing at all, so one browse call collects an
     * id, it is kept in preferences, and every search after that presents it.
     */
    fun visitor(): String = try {
        val sp = dfast.app.App.instance.getSharedPreferences(SESSION_PREFS, android.content.Context.MODE_PRIVATE)
        val kept = sp.getString(KEY_VISITOR, "").orEmpty()
        if (kept.isNotEmpty()) kept else fetchVisitor().also { fresh ->
            if (fresh.isNotEmpty()) sp.edit().putString(KEY_VISITOR, fresh).apply()
        }
    } catch (e: Exception) {
        ""
    }

    /** one browse call, read only for the visitorData its responseContext carries. Blocking: call off the main thread. */
    private fun fetchVisitor(timeoutMs: Int = 12_000): String = try {
        val conn = java.net.URL("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://music.youtube.com")
        conn.setRequestProperty("User-Agent", UA)
        val body = JSONObject().put("context", clientContext("en", "")).put("browseId", "FEmusic_home")
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        if (conn.responseCode !in 200..299) "" else JSONObject(conn.inputStream.bufferedReader().readText())
            .optJSONObject("responseContext")?.optString("visitorData").orEmpty()
    } catch (e: Exception) {
        ""
    }

    /** Blocking: POST the anonymous music search and return the body, or null when the call itself failed. Call off the main thread. */
    fun search(query: String, language: String, timeoutMs: Int = 12_000, params: String = "", visitor: String = "", trace: ((String) -> Unit)? = null): JSONObject? = try {
        val net = dfast.app.util.NetTiming.start("music-search")
        val conn = java.net.URL("https://music.youtube.com/youtubei/v1/search?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://music.youtube.com")
        conn.setRequestProperty("User-Agent", UA)
        // the same id travels in the header as well as in the client context: the web client sends both
        if (visitor.isNotEmpty()) conn.setRequestProperty("X-Goog-Visitor-Id", visitor)
        val siteFilter = usesSiteFilter(params)
        setFilterHeaders(conn, siteFilter)
        val description = trace?.let {
            val visitorMark = if (visitor.isEmpty()) "absent" else java.security.MessageDigest.getInstance("SHA-256")
                .digest(visitor.toByteArray(Charsets.UTF_8)).take(6).joinToString("") { byte -> "%02x".format(byte.toInt() and 255) }
            val headerFields = conn.requestProperties.entries.joinToString("; ") { (name, values) ->
                "$name=${if (name.equals("X-Goog-Visitor-Id", true)) "sha256:$visitorMark" else values.joinToString(", ")}"
            }
            "${conn.requestMethod} ${conn.url}\nHeaders set by app: $headerFields\n" +
                "Body client: $CLIENT ${if (siteFilter) FILTER_CLIENT_VERSION else CLIENT_VERSION} hl=${language.ifEmpty { "en" }} gl=US vis=$visitorMark"
        }
        if (description != null) trace?.invoke(description)
        sendSearchBody(conn, requestBody(query, language, params, visitor), siteFilter)
        val status = conn.responseCode
        lastResponseCode = status
        if (description != null) trace?.invoke("HTTP $status | $description")
        net.connected()
        if (status in 200..299) {
            val text = conn.inputStream.bufferedReader().readText()
            net.firstByte()
            dfast.app.util.NetTiming.done(net, text.length.toLong())
            JSONObject(text)
        } else {
            dfast.app.util.NetTiming.done(net, 0, true)
            null
        }
    } catch (e: Exception) {
        null
    }

    /**
     * The next page of the same search, or "" when the answer carries none.
     *
     * The site does not draw one 20-row window: it keeps asking for the next page while the list is on screen. The
     * token lives in a continuation item, and the service writes it in one of two shapes depending on the surface,
     * so both are read here.
     */
    fun nextToken(root: JSONObject): String {
        var found = ""
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    if (found.isNotEmpty()) return
                    o.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotEmpty() }?.let { found = it; return }
                    o.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotEmpty() }?.let { found = it; return }
                    o.optJSONObject("continuationEndpoint")?.let { walk(it) }
                    val k = o.keys()
                    while (k.hasNext()) walk(o.opt(k.next()))
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(root)
        return found
    }

    /** Blocking: ask for the page a continuation token names. Call off the main thread. */
    fun searchMore(token: String, language: String, visitor: String, timeoutMs: Int = 12_000, siteFilter: Boolean = false): JSONObject? = try {
        val conn = java.net.URL("https://music.youtube.com/youtubei/v1/search?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://music.youtube.com")
        conn.setRequestProperty("User-Agent", UA)
        if (visitor.isNotEmpty()) conn.setRequestProperty("X-Goog-Visitor-Id", visitor)
        setFilterHeaders(conn, siteFilter)
        val body = JSONObject().put("context", searchContext(language, visitor, siteFilter)).put("continuation", token)
        sendSearchBody(conn, body, siteFilter)
        if (conn.responseCode in 200..299) JSONObject(conn.inputStream.bufferedReader().readText()) else null
    } catch (e: Exception) {
        null
    }

    /**
     * One search, paged the way the site pages it: the first answer plus as many continuations as it takes to reach
     * [minRows] rows, in the service's own order, with no row repeated. A page that fails or carries nothing ends the
     * walk and keeps what already arrived, so a short list is drawn rather than an error.
     */
    fun searchPaged(first: JSONObject, language: String, params: String, visitor: String, minRows: Int = 60, maxPages: Int = 4): List<MusicRow> {
        val out = ArrayList<MusicRow>()
        val seen = HashSet<String>()
        fun take(body: JSONObject) {
            for (r in parse(body)) if (out.size < minRows && r.videoId.isNotEmpty() && seen.add(r.videoId)) out.add(r)
        }
        take(first)
        var token = nextToken(first)
        var pages = 0
        while (token.isNotEmpty() && out.size < minRows && pages < maxPages) {
            val more = searchMore(token, language, visitor, siteFilter = usesSiteFilter(params)) ?: break
            val before = out.size
            take(more)
            pages++
            token = nextToken(more)
            if (out.size == before) break
        }
        return out
    }

    private fun renderers(root: JSONObject): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k == "musicResponsiveListItemRenderer") out.add(o.getJSONObject(k)) else walk(o.opt(k))
                    }
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(root)
        return out
    }

    private val durRe = Regex("""^\d{1,2}(:\d{2}){1,2}$""")
    private val noiseRe = Regex("""(views|monthly audience|songs)$""", RegexOption.IGNORE_CASE)
    private val playsRe = Regex("""^([\d.,]+)\s*([KMB])?\s+(plays|views)$""", RegexOption.IGNORE_CASE)
    /** a count phrase in any language the reply may be written in: "682 views", "9.8K plays", "٦٨٢ مشاهدة", "9.8 ألف مشاهدة" */
    private val countRe = Regex("""^[\d\u0660-\u0669][\d\u0660-\u0669.,\u066B]*[\s\u00A0]*(K|M|B|ألف|مليون|مليار)?[\s\u00A0]*(plays|views|مشاهدة|مشاهدات|استماع|استماعات)$""", RegexOption.IGNORE_CASE)

    /** true when the text already ends in a count phrase, so a row does not print the same count twice */
    fun carriesCount(text: String): Boolean = text.split('\u00B7', '\u2022').any { countRe.matches(it.trim()) }

    /** "266K plays" -> 266000, "2.5K plays" -> 2500, "1.2M views" -> 1200000, anything else -> 0. */
    fun playsCount(text: String): Long {
        val m = playsRe.find(text.trim()) ?: return 0
        val n = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: return 0
        val mul = when (m.groupValues[2].uppercase()) { "K" -> 1_000.0; "M" -> 1_000_000.0; "B" -> 1_000_000_000.0; else -> 1.0 }
        return (n * mul).toLong()
    }

    private fun row(it: JSONObject): MusicRow? {
        val cols = it.optJSONArray("flexColumns") ?: return null
        if (cols.length() == 0) return null
        val titleRun = runs(cols.optJSONObject(0))?.firstOrNull() ?: return null
        val title = titleRun.optString("text").trim()
        // only a row that points at one video: a playlist row carries the id of its first song, and playing that would
        // open the song instead of the list the row names
        val videoId = titleRun.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
        // a playlist, an artist or an album is not a row this list can play
        if (title.isEmpty() || videoId.length != 11) return null
        // the row's other columns: kind, artist, and either a length or a play count. A songs row answers with plays,
        // a videos row carries its own length as well, so both are read here and the length is normalised for Arabic later.
        val parts = (1 until cols.length()).flatMap { i -> runs(cols.optJSONObject(i)).orEmpty() }
            // the reply separates the number from its word with a non-breaking space ("682\u00A0مشاهدة"), which trim()
            // and \s do not treat as a space: normalised here so a count phrase is recognised as one
            .map { it.optString("text").trim().replace('\u00A0', ' ') }
            .filter { it.isNotEmpty() && !it.startsWith("•") && it != "," && it != "&" }
        val duration = parts.firstOrNull { durRe.matches(it) }.orEmpty()
        val plays = playsCount(parts.firstOrNull { playsRe.matches(it) }.orEmpty())
        // the first part is the kind ("Song", "Video"); the next one that is neither a time nor a count is the artist
        // a count phrase is a number, not the artist: it is drawn through the Arabic converter instead of keeping the
        // service's Latin digits (the reply writes "682 مشاهدة" even when the whole screen is Arabic)
        val countText = parts.firstOrNull { countRe.matches(it) }.orEmpty()
        val artist = parts.drop(1).firstOrNull { !durRe.matches(it) && !noiseRe.containsMatchIn(it) && !countRe.matches(it) }.orEmpty()
        val thumbs = it.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        // a video row's picture is 16:9 and a song's is square: the row draws the shape the service sent instead of
        // squeezing a wide picture into a square and banding it with black bars
        val wide = thumbs != null && thumbs.length() > 0 && thumbs.optJSONObject(thumbs.length() - 1).let { it.optInt("width") > it.optInt("height") }
        return MusicRow(title, videoId, artist, duration, thumb, plays, wide, countText)
    }

    private fun runs(col: JSONObject?): List<JSONObject>? {
        val t = col?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text") ?: return null
        val arr = t.optJSONArray("runs") ?: return null
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }
}
