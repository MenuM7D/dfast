package dfast.app.util

import org.json.JSONArray
import org.json.JSONObject

/**
 * The Related list exactly as YouTube returns it, for display only (autoplay and Next keep reading [YtRelated]).
 *  - songs: the YouTube Music radio of the video (music.youtube.com watch-next, playlist id RDAMVM<id>), songs in YouTube's order
 *  - mixes: the YouTube watch page sidebar plus its continuation (more items), in YouTube's order
 * Nothing is re-ranked or filtered here. The only items left out are the video itself (it is the one playing) and rows that
 * are not a playable video (playlist cards have no video id). Anonymous: no account, no cookies. A visitor id returned by
 * YouTube is kept for the session and sent back, as a browser tab does.
 */
object YtRelatedFeed {
    class Feed(val songs: List<AutoCand>, val mixes: List<AutoCand>, val sidebarRows: Int)

    private val cache = LinkedHashMap<String, Pair<Long, Feed>>()
    const val PIN_MAX = 16
    fun complete(f: Feed) = f.songs.isNotEmpty() && f.mixes.isNotEmpty()
    private const val TTL_MS = 10 * 60 * 1000L
    @Volatile var visitor: String = ""

    fun parseRadio(root: JSONObject, selfId: String = ""): List<AutoCand> {
        val out = ArrayList<AutoCand>()
        val seen = HashSet<String>()
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = o.opt(k)
                        if (k == "playlistPanelVideoRenderer" && v is JSONObject) panel(v, selfId, seen, out)
                        else if (k != "counterpart") walk(v) // the "counterpart" is the other version of the same song: YouTube shows only the main one
                    }
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(root)
        return out
    }

    private fun runs(o: JSONObject?): String {
        val r = o?.optJSONArray("runs")
        if (r != null) { val sb = StringBuilder(); for (i in 0 until r.length()) sb.append(r.optJSONObject(i)?.optString("text").orEmpty()); return sb.toString() }
        return o?.optString("simpleText").orEmpty()
    }

    private fun panel(v: JSONObject, selfId: String, seen: HashSet<String>, out: MutableList<AutoCand>) {
        val id = v.optString("videoId")
        val title = runs(v.optJSONObject("title"))
        if (id.length != 11 || id == selfId || title.isBlank() || !seen.add(id)) return
        val byline = v.optJSONObject("longBylineText") ?: v.optJSONObject("shortBylineText")
        val author = byline?.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty().removeSuffix(" - Topic")
        val th = v.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = th?.optJSONObject((th.length() - 1).coerceAtLeast(0))?.optString("url").orEmpty()
        val len = runs(v.optJSONObject("lengthText"))
        out.add(AutoCand("https://www.youtube.com/watch?v=$id", title, author, thumb, YtRelated.clock(len), false))
    }

    /** the "more items" token of a watch-next sidebar (or of its continuation), empty when there is none */
    fun continuationToken(root: JSONObject): String {
        fun walk(o: Any?): String {
            when (o) {
                is JSONObject -> {
                    val t = o.optJSONObject("continuationItemRenderer")?.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")?.optString("token").orEmpty()
                    if (t.isNotEmpty()) return t
                    val keys = o.keys()
                    while (keys.hasNext()) { val r = walk(o.opt(keys.next())); if (r.isNotEmpty()) return r }
                }
                is JSONArray -> for (i in 0 until o.length()) { val r = walk(o.opt(i)); if (r.isNotEmpty()) return r }
            }
            return ""
        }
        val side = root.optJSONObject("contents")?.optJSONObject("twoColumnWatchNextResults")?.optJSONObject("secondaryResults")
        return walk(side ?: root)
    }

    fun visitorOf(root: JSONObject): String = root.optJSONObject("responseContext")?.optString("visitorData").orEmpty()

    /** sidebar page + continuation page, in order, the same video once */
    fun mergePages(first: List<AutoCand>, more: List<AutoCand>): List<AutoCand> {
        val seen = HashSet<String>(); val out = ArrayList<AutoCand>()
        for (c in first + more) if (seen.add(c.url)) out.add(c)
        return out
    }

    internal fun post(host: String, body: JSONObject, client: String, ver: String, timeoutMs: Int? = null, reuseVisitor: Boolean = true): JSONObject? = try {
        val origin = "https://$host"
        val cl = JSONObject().put("clientName", client).put("clientVersion", ver).put("hl", dfast.app.util.LocaleUtil.currentLocale().language.ifEmpty { "en" })
        if (reuseVisitor && visitor.isNotEmpty()) cl.put("visitorData", visitor)
        body.put("context", JSONObject().put("client", cl))
        val conn = java.net.URL("$origin/youtubei/v1/next?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = timeoutMs ?: 8000; conn.readTimeout = timeoutMs ?: 10000
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", origin)
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        if (conn.responseCode in 200..299) JSONObject(conn.inputStream.bufferedReader().readText()).also { r -> if (reuseVisitor && visitor.isEmpty()) visitorOf(r).let { if (it.isNotEmpty()) visitor = it } } else null
    } catch (e: Exception) { null }

    /** Start the queue the site's artist action actually named, preserving its returned order. */
    fun artistQueue(playlistId: String, params: String): List<AutoCand> {
        if (playlistId.isBlank()) return emptyList()
        val body = JSONObject().put("playlistId", playlistId).put("isAudioOnly", true)
        if (params.isNotEmpty()) body.put("params", params)
        return post("music.youtube.com", body, "WEB_REMIX", "1.20250120.01.00")?.let { parseRadio(it) }.orEmpty()
    }

    /** blocking; call off the main thread. null when both reads fail or come back empty (the caller then keeps the current list). */
    fun load(videoId: String): Feed? {
        if (videoId.length != 11) return null
        // PINNED: the list of a song is fetched once and is the one that is SHOWN and the one Next / autoplay / the chain pick from, for as long as the song is among the last [PIN_MAX]
        // (a second fetch returns another radio, which is how Next played a song that was not in the list on screen). A list missing its songs or its sidebar part expires after the old ten minutes.
        synchronized(cache) { cache[videoId]?.let { if (complete(it.second) || System.currentTimeMillis() - it.first < TTL_MS) return it.second } }
        val radio = post("music.youtube.com", JSONObject().put("videoId", videoId).put("playlistId", "RDAMVM$videoId").put("isAudioOnly", true), "WEB_REMIX", "1.20250120.01.00")
            ?.let { parseRadio(it, videoId) }.orEmpty()
        val side = post("www.youtube.com", JSONObject().put("videoId", videoId), "WEB", "2.20250120.01.00")
        val first = side?.let { YtRelated.parse(it, videoId) }.orEmpty()
        val tok = side?.let { continuationToken(it) }.orEmpty()
        val more = if (tok.isNotEmpty()) post("www.youtube.com", JSONObject().put("continuation", tok), "WEB", "2.20250120.01.00")?.let { YtRelated.parse(it, videoId) }.orEmpty() else emptyList()
        val feed = Feed(radio, mergePages(first, more), first.size)
        if (feed.songs.isEmpty() && feed.mixes.isEmpty()) return null
        synchronized(cache) { cache.remove(videoId); cache[videoId] = System.currentTimeMillis() to feed; while (cache.size > PIN_MAX) cache.remove(cache.keys.first()) }
        return feed
    }
}
