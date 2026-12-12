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

    /**
     * The chips YouTube Music draws on its search page carry the search filter in an InnerTube params string.
     * They were read off the live page (2026-12-12) from each chip's own navigationEndpoint, so a chip sends the
     * filter the service itself sends instead of a guess:
     *   Songs               EgWKAQIIAWoQEAUQBBADEAoQCRAVEA4QEA==
     *   Videos              EgWKAQIQAWoQEAUQBBADEAoQCRAVEA4QEA==
     *   Albums              EgWKAQIYAWoQEAUQBBADEAoQCRAVEA4QEA==
     *   Artists             EgWKAQIgAWoQEAUQBBADEAoQCRAVEA4QEA==
     *   Profiles            EgWKAQJYAWoQEAUQBBADEAoQCRAVEA4QEA==
     *   Episodes            EgWKAQJIAWoQEAUQBBADEAoQCRAVEA4QEA==
     *   Community playlists EgeKAQQoAEABahAQBRAEEAMQChAJEBUQDhAQ
     *   Featured playlists  EgeKAQQoADgBahAQBRAEEAMQChAJEBUQDhAQ
     * An empty [params] is the no-chip search, which is the baseline this was captured against.
     */
    /** The three chips the Music tab ships, with the filter each one really sends. */
    const val SONGS = "EgWKAQIIAWoQEAUQBBADEAoQCRAVEA4QEA=="
    const val VIDEOS = "EgWKAQIQAWoQEAUQBBADEAoQCRAVEA4QEA=="
    const val ARTISTS = "EgWKAQIgAWoQEAUQBBADEAoQCRAVEA4QEA=="

    /** name, channel id ("UC...") and avatar for the Artists chip; the channel page opens the id unchanged. */
    fun parseArtists(root: JSONObject): List<Triple<String, String, String>> = renderers(root).mapNotNull { r ->
        val name = runs(r.optJSONArray("flexColumns")?.optJSONObject(0))?.firstOrNull()?.optString("text")?.trim().orEmpty()
        val id = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
        // the artist row carries its avatar in the same thumbnail slot a song row uses; read it here or the row
        // draws an empty circle beside a name that came through fine
        val thumbs = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        if (name.isEmpty() || !id.startsWith("UC")) null else Triple(name, id, thumb)
    }

    fun requestBody(query: String, language: String, params: String = ""): JSONObject = JSONObject()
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
        .apply { if (params.isNotEmpty()) put("params", params) }

    /** every row container the body carries, playable or not: this is what separates "no matches" from "shape changed" */
    fun itemCount(root: JSONObject): Int = renderers(root).size

    fun isParserFailure(root: JSONObject): Boolean = itemCount(root) > 0 && parse(root).isEmpty()

    fun parse(root: JSONObject): List<MusicRow> = renderers(root).mapNotNull { row(it) }

    /** Blocking: POST the anonymous music search and return the body, or null when the call itself failed. Call off the main thread. */
    fun search(query: String, language: String, timeoutMs: Int = 12_000, params: String = ""): JSONObject? = try {
        val conn = java.net.URL("https://music.youtube.com/youtubei/v1/search?prettyPrint=false").openConnection() as java.net.HttpURLConnection
        conn.requestMethod = "POST"; conn.doOutput = true
        conn.connectTimeout = timeoutMs; conn.readTimeout = timeoutMs
        conn.setRequestProperty("Content-Type", "application/json")
        conn.setRequestProperty("Origin", "https://music.youtube.com")
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
        conn.outputStream.use { it.write(requestBody(query, language, params).toString().toByteArray()) }
        lastResponseCode = conn.responseCode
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
    /** a count phrase in any language the reply may be written in: "682 views", "9.8K plays", "٦٨٢ مشاهدة", "9.8 ألف مشاهدة" */
    private val countRe = Regex("""^[\d\u0660-\u0669][\d\u0660-\u0669.,\u066B]*[\s\u00A0]*(K|M|B|ألف|مليون|مليار)?[\s\u00A0]*(plays|views|مشاهدة|مشاهدات|استماع|استماعات)$""", RegexOption.IGNORE_CASE)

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
