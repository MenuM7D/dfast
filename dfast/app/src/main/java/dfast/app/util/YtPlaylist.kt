package dfast.app.util

import org.json.JSONArray
import org.json.JSONObject

/** One row of a YouTube playlist page: everything a row needs to be drawn, played and downloaded. */
data class PlaylistRow(val title: String, val videoId: String, val owner: String, val duration: String, val thumb: String, val countText: String)

/**
 * A YouTube playlist page, read from InnerTube's own browse reply.
 *
 * The page stopped answering with playlistVideoRenderer rows and answers with lockupViewModel rows now, which the
 * bundled extractor does not know: its playlist parser looks for the old row type, finds none, and the app drew an
 * empty page. This reads the row type the page actually sends, and carries the continuation token so the list can go
 * on past the first page the way YouTube's own page does.
 */
object YtPlaylist {
    const val CLIENT = "WEB"
    const val CLIENT_VERSION = "2.20250101.00.00"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    /** the HTTP code of the last page call, so a log line can tell a refused request from an empty page */
    @Volatile var lastResponseCode: Int = 0

    /** the last reply body as text, so a page that parses to nothing can be read in the log instead of guessed at */
    @Volatile var lastBody: String = ""

    /** one page of the list: its rows and the token that asks for the next one (empty when the list ends here) */
    data class Page(val rows: List<PlaylistRow>, val next: String, val title: String = "")

    fun requestBody(language: String, browseId: String = "", continuation: String = ""): JSONObject = JSONObject()
        .put(
            "context",
            JSONObject().put(
                "client",
                JSONObject()
                    .put("clientName", CLIENT)
                    .put("clientVersion", CLIENT_VERSION)
                    .put("hl", language.ifEmpty { "en" })
                    .put("gl", "US")
            )
        )
        .apply {
            if (browseId.isNotEmpty()) put("browseId", browseId)
            if (continuation.isNotEmpty()) put("continuation", continuation)
        }

    /** Blocking: one page of the playlist, or null when the call itself failed. Call off the main thread. */
    fun page(playlistId: String, language: String, continuation: String = "", timeoutMs: Int = 12_000): Page? = try {
        val conn = java.net.URL("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://www.youtube.com")
        conn.setRequestProperty("User-Agent", UA)
        val body = if (continuation.isEmpty()) requestBody(language, "VL" + playlistId) else requestBody(language, continuation = continuation)
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        lastResponseCode = conn.responseCode
        lastBody = if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().readText() else ""
        if (lastBody.isEmpty()) null else parse(JSONObject(lastBody))
    } catch (e: Exception) {
        null
    }

    /** the rows this reply carries, in the order the page draws them, plus the token for the page after it */
    fun parse(root: JSONObject): Page {
        // The first page carries the playlist's name separately from the titles of its rows.
        val metadata = root.optJSONObject("metadata")?.optJSONObject("playlistMetadataRenderer")
        val title = (metadata?.opt("title") as? String)?.trim().orEmpty()
        return Page(rows(root), nextToken(root), title)
    }

    /**
     * The page answers in two row shapes depending on the client it thinks it is talking to: lockupViewModel on the first
     * page here, and the older playlistVideoRenderer on some continuation replies. Both are read, in document order, so
     * the list comes out the same whichever shape arrives.
     */
    fun rows(root: JSONObject): List<PlaylistRow> {
        val out = ArrayList<PlaylistRow>()
        for ((key, obj) in collectBoth(root)) {
            val r = if (key == "lockupViewModel") row(obj) else legacyRow(obj)
            if (r != null) out.add(r)
        }
        return out
    }

    /** the older row shape: playlistVideoRenderer */
    private fun legacyRow(it: JSONObject): PlaylistRow? {
        val id = it.optString("videoId")
        if (id.length != 11) return null
        val title = textOf(it.optJSONObject("title")).trim()
        if (title.isEmpty()) return null
        val owner = textOf(it.optJSONObject("shortBylineText")).trim()
        val duration = textOf(it.optJSONObject("lengthText")).trim().takeIf { durRe.matches(it) }.orEmpty()
        val info = textOf(it.optJSONObject("videoInfo")).replace('\u00A0', ' ').trim()
        val countText = info.takeIf { countRe.matches(it) }.orEmpty()
        val thumbs = it.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        return PlaylistRow(title, id, owner, duration, thumb, countText)
    }

    /** a text node in either of the two shapes the page writes it: {runs:[{text}]} or {simpleText} */
    private fun textOf(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val runs = o.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        return sb.toString()
    }

    /** every row object of either shape, in document order, with its key */
    private fun collectBoth(root: JSONObject): List<Pair<String, JSONObject>> {
        val out = ArrayList<Pair<String, JSONObject>>()
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k == "lockupViewModel" || k == "playlistVideoRenderer") out.add(k to o.getJSONObject(k)) else walk(o.opt(k))
                    }
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(root)
        return out
    }

    /** the continuation the page hands out: the list ends when it is absent or empty */
    fun nextToken(root: JSONObject): String {
        // the next page is the continuation that sits in the same array as the rows, right after them. Anything else on
        // the page (a recommendations shelf) hands out a token that answers with playlists, not with this list's videos
        val inRows = tokenBesideRows(root)
        if (inRows.isNotEmpty()) return inRows
        return tokenIn(root) ?: ""
    }

    /** the continuation stored in the same array as the row objects, if there is one */
    private fun tokenBesideRows(root: JSONObject): String {
        var found = ""
        fun walk(o: Any?) {
            if (found.isNotEmpty()) return
            when (o) {
                is JSONArray -> {
                    var rows = 0
                    var token = ""
                    for (i in 0 until o.length()) {
                        val item = o.optJSONObject(i) ?: continue
                        if (item.has("lockupViewModel") || item.has("playlistVideoRenderer")) rows++
                        tokenFromItem(item)?.let { token = it }
                    }
                    if (rows > 0 && token.isNotEmpty()) { found = token; return }
                    for (i in 0 until o.length()) walk(o.opt(i))
                }
                is JSONObject -> {
                    val keys = o.keys()
                    while (keys.hasNext()) walk(o.opt(keys.next()))
                }
            }
        }
        walk(root)
        return found
    }

    /** a continuation token carried by one array element */
    private fun tokenFromItem(item: JSONObject): String? {
        item.optJSONObject("continuationItemViewModel")?.let { h ->
            val t = h.optJSONObject("continuationCommand")?.optJSONObject("innertubeCommand")
                ?.optJSONObject("continuationCommand")?.optString("token").orEmpty()
            if (t.isNotEmpty()) return t
        }
        item.optJSONObject("continuationItemRenderer")?.let { h ->
            val t = h.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")?.optString("token").orEmpty()
            if (t.isNotEmpty()) return t
        }
        return null
    }

    /** the first continuation token inside [o], in either shape */
    private fun tokenIn(o: JSONObject): String? {
        for (h in collect(o, "continuationItemViewModel")) {
            val t = h.optJSONObject("continuationCommand")?.optJSONObject("innertubeCommand")
                ?.optJSONObject("continuationCommand")?.optString("token").orEmpty()
            if (t.isNotEmpty()) return t
        }
        for (h in collect(o, "continuationItemRenderer")) {
            val t = h.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")?.optString("token").orEmpty()
            if (t.isNotEmpty()) return t
        }
        return null
    }

    private val durRe = Regex("""^\d{1,2}(:\d{2}){1,2}$""")
    /** a count phrase the page writes under a row: "33K views", "1.2M views", "٢٬٤٦٨ مشاهدة" */
    private val countRe = Regex("""^[\d\u0660-\u0669][\d\u0660-\u0669.,\u066B\u066C]*[\s\u00A0]*(K|M|B|ألف|مليون|مليار)?[\s\u00A0]*(views|plays|مشاهدة|مشاهدات|استماع|استماعات)$""", RegexOption.IGNORE_CASE)

    private fun row(it: JSONObject): PlaylistRow? {
        val id = it.optString("contentId")
        if (id.length != 11) return null
        // a playlist card on a recommendations shelf is not one of this playlist's videos: the page can answer a
        // continuation with a shelf of recommended playlists, and those lockups must not be drawn as rows here
        val kind = it.optString("contentType")
        if (kind.isNotEmpty() && kind != "LOCKUP_CONTENT_TYPE_VIDEO") return null
        val md = it.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel") ?: return null
        val title = md.optJSONObject("title")?.optString("content").orEmpty().trim()
        if (title.isEmpty()) return null
        val parts = ArrayList<String>()
        val metaRows = md.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")?.optJSONArray("metadataRows")
        if (metaRows != null) for (i in 0 until metaRows.length()) {
            val ps = metaRows.optJSONObject(i)?.optJSONArray("metadataParts") ?: continue
            for (j in 0 until ps.length()) {
                val t = ps.optJSONObject(j)?.optJSONObject("text")?.optString("content").orEmpty().replace('\u00A0', ' ').trim()
                if (t.isNotEmpty()) parts.add(t)
            }
        }
        val owner = parts.firstOrNull { !countRe.matches(it) }.orEmpty()
        val countText = parts.firstOrNull { countRe.matches(it) }.orEmpty()
        // the length rides on the picture as a badge, the same place the service puts it
        val badges = collect(it.optJSONObject("contentImage") ?: JSONObject(), "thumbnailBadgeViewModel")
        val duration = badges.mapNotNull { b -> b.optString("text").takeIf { durRe.matches(it) } }.firstOrNull().orEmpty()
        val sources = it.optJSONObject("contentImage")?.optJSONObject("thumbnailViewModel")?.optJSONObject("image")?.optJSONArray("sources")
        val thumb = if (sources == null || sources.length() == 0) "" else sources.optJSONObject(sources.length() - 1)?.optString("url").orEmpty()
        return PlaylistRow(title, id, owner, duration, thumb, countText)
    }

    /** every object stored under [key], in document order */
    private fun collect(root: JSONObject, key: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k == key) out.add(o.getJSONObject(k)) else walk(o.opt(k))
                    }
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(root)
        return out
    }
}
