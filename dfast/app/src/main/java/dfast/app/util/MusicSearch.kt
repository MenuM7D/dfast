package dfast.app.util

import org.json.JSONArray
import org.json.JSONObject

/** One playable row of a YouTube Music search. plays is 0 when the row carried no count. */
data class MusicRow(val title: String, val videoId: String, val artist: String, val duration: String, val thumb: String, val plays: Long = 0)


/**
 * What a Music search row really is. A search answers with more than playable songs: artist rows, albums and playlists
 * sit in the same list, in the service's own order. [MusicSearch.parse] keeps only what it can play; this keeps all of
 * it, classified by where the row points rather than by its wording, so no row is dropped and none is played as
 * something it is not.
 */
enum class MusicKind { PLAYABLE, ARTIST, ALBUM, PLAYLIST, OTHER }

/** One row of a Music search, as the service gave it. [id] is a video id, a browse id or a playlist id, per [kind]. */
data class MusicItem(
    val kind: MusicKind,
    val title: String,
    val subtitle: String,
    val id: String,
    val thumb: String,
    val plays: Long = 0,
    val duration: String = ""
)

/** A Music search as the service structures it: one top-result card, then the list under it, in its own order. */
data class MusicShelf(
    val card: MusicItem? = null,
    val cardRows: List<MusicItem> = emptyList(),
    val items: List<MusicItem> = emptyList()
)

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
    const val CLIENT = "WEB_REMIX"
    const val CLIENT_VERSION = "1.20250120.01.00"

    fun requestBody(query: String, language: String): JSONObject = JSONObject()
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
        .put("query", query)

    /** every row container the body carries, playable or not: this is what separates "no matches" from "shape changed" */
    fun itemCount(root: JSONObject): Int = renderers(root).size

    fun isParserFailure(root: JSONObject): Boolean = itemCount(root) > 0 && parse(root).isEmpty()

    fun parse(root: JSONObject): List<MusicRow> = renderers(root).mapNotNull { row(it) }

    /** Blocking: POST the anonymous music search and return the body, or null when the call itself failed. Call off the main thread. */
    fun search(query: String, language: String, timeoutMs: Int = 12_000): JSONObject? = try {
        val conn = java.net.URL("https://music.youtube.com/youtubei/v1/search?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://music.youtube.com")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
        conn.outputStream.use { it.write(requestBody(query, language).toString().toByteArray()) }
        if (conn.responseCode in 200..299) JSONObject(conn.inputStream.bufferedReader().readText()) else null
    } catch (e: Exception) {
        null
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
        // the row's other columns: kind, artist, and either a length or a play count. A search row answers with plays,
        // never a length, so duration stays empty here and the play count is what the row can show.
        val parts = (1 until cols.length()).flatMap { i -> runs(cols.optJSONObject(i)).orEmpty() }
            .map { it.optString("text").trim() }
            .filter { it.isNotEmpty() && !it.startsWith("•") && it != "," && it != "&" }
        val duration = parts.firstOrNull { durRe.matches(it) }.orEmpty()
        val plays = playsCount(parts.firstOrNull { playsRe.matches(it) }.orEmpty())
        // the first part is the kind ("Song", "Video"); the next one that is neither a time nor a count is the artist
        val artist = parts.drop(1).firstOrNull { !durRe.matches(it) && !noiseRe.containsMatchIn(it) }.orEmpty()
        val thumbs = it.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        return MusicRow(title, videoId, artist, duration, thumb, plays)
    }

    private fun runs(col: JSONObject?): List<JSONObject>? {
        val t = col?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text") ?: return null
        val arr = t.optJSONArray("runs") ?: return null
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    // ---- container-aware read (additive: parse() above is untouched) -------------------------------------------

    /** The whole search as the service structures it: the top-result card, its rows, then every list row in order. */
    fun shelf(root: JSONObject): MusicShelf {
        val card = cardRenderer(root)
        val cardRows: List<MusicItem> = card?.let { c ->
            val arr = c.optJSONArray("contents") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i -> item(arr.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer")) }
        } ?: emptyList()
        val head: MusicItem? = card?.let {
            val t = text(it.optJSONObject("title"))
            if (t.isEmpty()) null else {
                val thumbs = it.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
                    ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
                val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
                val first = cardRows.firstOrNull()
                // the card is a result in its own right: when it carries no rows of its own it still has its own target
                // (the title run, or the play button), so read it instead of showing a card that cannot be acted on
                val own = cardTarget(it)
                MusicItem(first?.kind ?: own.first, t, text(it.optJSONObject("subtitle")), first?.id.orEmpty().ifEmpty { own.second }, thumb,
                    first?.plays ?: 0, first?.duration.orEmpty())
            }
        }
        val cardIds = cardRows.map { it.id }.toHashSet()
        val seen = HashSet<String>()
        val list = renderers(root).mapNotNull { item(it) }
            .filter { it.id.isEmpty() || (it.id !in cardIds && seen.add(it.id)) }
        return MusicShelf(head, cardRows, list)
    }

    /** The card's own target: its title run first, then its play button. Empty when the card opens nothing. */
    private fun cardTarget(card: JSONObject): Pair<MusicKind, String> {
        val eps = ArrayList<JSONObject>()
        card.optJSONObject("title")?.optJSONArray("runs")?.let { runs ->
            for (i in 0 until runs.length()) runs.optJSONObject(i)?.optJSONObject("navigationEndpoint")?.let { eps.add(it) }
        }
        card.optJSONArray("buttons")?.let { btns ->
            for (i in 0 until btns.length()) btns.optJSONObject(i)?.optJSONObject("buttonRenderer")?.optJSONObject("command")?.let { eps.add(it) }
        }
        card.optJSONObject("navigationEndpoint")?.let { eps.add(it) }
        for (e in eps) {
            val v = e.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
            if (v.length == 11) return MusicKind.PLAYABLE to v
            val pl = e.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId").orEmpty()
            if (pl.isNotEmpty()) return MusicKind.PLAYLIST to pl
            val b = e.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
            if (b.startsWith("UC") && b.length == 24) return MusicKind.ARTIST to b
            if (b.startsWith("MPREb")) return MusicKind.ALBUM to b
            if (b.isNotEmpty()) return MusicKind.PLAYLIST to b
        }
        return MusicKind.OTHER to ""
    }

    private fun cardRenderer(root: JSONObject): JSONObject? {
        var found: JSONObject? = null
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    val keys = o.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        if (k == "musicCardShelfRenderer") { if (found == null) found = o.getJSONObject(k) } else walk(o.opt(k))
                    }
                }
                is JSONArray -> for (i in 0 until o.length()) walk(o.opt(i))
            }
        }
        walk(root)
        return found
    }

    private fun text(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val arr = o.optJSONArray("runs") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until arr.length()) sb.append(arr.optJSONObject(i)?.optString("text").orEmpty())
        return sb.toString().trim()
    }

    /** Every row, classified by where it points; null only when the row carries no title at all. */
    fun item(it: JSONObject?): MusicItem? {
        if (it == null) return null
        val cols = it.optJSONArray("flexColumns") ?: return null
        val titleRuns = runs(cols.optJSONObject(0)) ?: return null
        val title = titleRuns.joinToString("") { r -> r.optString("text") }.trim()
        if (title.isEmpty()) return null
        val subtitle = (1 until cols.length()).joinToString(" \u00B7 ") { i ->
            (runs(cols.optJSONObject(i)) ?: emptyList()).joinToString("") { r -> r.optString("text") }.trim()
        }.trim()
        val eps = listOfNotNull(
            it.optJSONObject("navigationEndpoint"),
            titleRuns.firstOrNull()?.optJSONObject("navigationEndpoint"),
            it.optJSONObject("overlay")?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")?.optJSONObject("musicPlayButtonRenderer")?.optJSONObject("playNavigationEndpoint")
        )
        var kind = MusicKind.OTHER
        var id = ""
        for (e in eps) {
            val v = e.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
            if (v.length == 11) { kind = MusicKind.PLAYABLE; id = v; break }
            val b = e.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
            if (b.startsWith("UC") && b.length == 24) { kind = MusicKind.ARTIST; id = b; break }
            if (b.startsWith("MPREb")) { kind = MusicKind.ALBUM; id = b; break }
            val pl = e.optJSONObject("watchPlaylistEndpoint")?.optString("playlistId").orEmpty()
                .ifEmpty { e.optJSONObject("watchEndpoint")?.optString("playlistId").orEmpty() }
            if (pl.isNotEmpty()) { kind = MusicKind.PLAYLIST; id = pl; break }
            if (b.isNotEmpty()) { kind = MusicKind.PLAYLIST; id = b; break }
        }
        if (kind == MusicKind.OTHER) {
            val crop = it.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")?.optString("thumbnailCrop").orEmpty()
            if (crop.contains("CIRCLE")) kind = MusicKind.ARTIST
        }
        val thumbs = it.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        val parts = subtitle.split("\u00B7").map { it.trim() }.filter { it.isNotEmpty() }
        val duration = parts.firstOrNull { durRe.matches(it) }.orEmpty()
        val plays = playsCount(parts.firstOrNull { playsRe.matches(it) }.orEmpty())
        return MusicItem(kind, title, subtitle, id, thumb, plays, duration)
    }
}
