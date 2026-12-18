package dfast.app.util

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * One album page, the way YouTube Music draws it.
 *
 * The album page is a single browse call on the album id the service itself hands out (MPREb...), and its answer
 * carries two things: a musicResponsiveHeaderRenderer with the cover, the title, the artist, the year and the
 * service's own count line ("13 songs • 1 hour, 2 minutes"), and the track list, which is the same
 * musicResponsiveListItemRenderer rows a search shelf is made of.
 *
 * The rows are read with [MusicSearch.parse] on purpose: it is the same renderer, already parsed and already proven
 * against the live service, so the album page cannot drift from the search rows it sits next to.
 */
object MusicAlbum {
    private const val HOST = "music.youtube.com"
    private const val CLIENT_VERSION = "1.20250120.01.00"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    /** the service's own header, plus the tracks under it */
    data class Album(
        val id: String,
        val title: String,
        val artist: String,
        val artistId: String,
        val kind: String,
        val year: String,
        val counts: String,
        val thumb: String,
        val description: String,
        val playlistId: String,
        val tracks: List<MusicRow>,
        val tracksComplete: Boolean = false
    )

    /** the album page, or null when the call failed or the answer carried no header. Blocking: call off the main thread. */
    fun load(albumId: String, language: String, timeoutMs: Int = 12_000): Album? = try {
        if (!albumId.startsWith("MPREb")) null else browse(albumId, language, timeoutMs)?.let { parse(albumId, it) }
    } catch (t: Throwable) {
        null
    }

    private fun browse(albumId: String, language: String, timeoutMs: Int): JSONObject? {
        val body = JSONObject()
            .put("context", JSONObject().put("client", JSONObject()
                .put("clientName", "WEB_REMIX").put("clientVersion", CLIENT_VERSION)
                .put("hl", language.ifEmpty { "en" }).put("gl", "US")))
            .put("browseId", albumId)
        val c = (URL("https://$HOST/youtubei/v1/browse?prettyPrint=false").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; connectTimeout = timeoutMs; readTimeout = timeoutMs; doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Origin", "https://$HOST")
            setRequestProperty("User-Agent", UA)
        }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        return if (code !in 200..299 || text.isEmpty()) null else JSONObject(text)
    }

    fun parse(albumId: String, root: JSONObject): Album? {
        val header = find(root, "musicResponsiveHeaderRenderer") ?: return null
        val title = joined(header.optJSONObject("title"))
        if (title.isEmpty()) return null
        // the header's two subtitle lines: "Album • 2005" and the service's own count line
        val sub = runsOf(header.optJSONObject("subtitle")).map { it.trim() }.filter { it.isNotEmpty() && it != "•" }
        val counts = runsOf(header.optJSONObject("secondSubtitle")).map { it.trim() }.filter { it.isNotEmpty() && it != "•" }.joinToString(" • ")
        val thumbs = header.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        val strap = header.optJSONObject("straplineTextOne")?.optJSONArray("runs")
        val artist = if (strap == null || strap.length() == 0) "" else strap.optJSONObject(0)?.optString("text").orEmpty().trim()
        val artistId = if (strap == null || strap.length() == 0) "" else strap.optJSONObject(0)
            ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
        // the description is a plain string on some answers and a runs block on others
        val description = header.opt("description").let { d ->
            when (d) {
                is String -> d
                is JSONObject -> joined(d)
                else -> ""
            }
        }.trim()
        return Album(
            id = albumId, title = title,
            artist = artist, artistId = artistId,
            kind = sub.firstOrNull().orEmpty(), year = sub.drop(1).firstOrNull().orEmpty(),
            counts = counts, thumb = thumb, description = description,
            // the album's own list id: the first play endpoint in the answer carries it, and the downloader needs it
            // to take the album as one list instead of one track at a time
            playlistId = firstPlaylistId(root),
            tracks = MusicSearch.parse(root),
            tracksComplete = find(root, "continuationItemRenderer") == null && find(root, "nextContinuationData") == null
        )
    }

    private fun firstPlaylistId(o: Any?): String {
        when (o) {
            is JSONObject -> {
                val id = o.optJSONObject("watchEndpoint")?.optString("playlistId").orEmpty()
                if (id.startsWith("OLAK5uy")) return id
                val k = o.keys()
                while (k.hasNext()) {
                    val found = firstPlaylistId(o.opt(k.next()))
                    if (found.isNotEmpty()) return found
                }
            }
            is org.json.JSONArray -> for (i in 0 until o.length()) {
                val found = firstPlaylistId(o.opt(i))
                if (found.isNotEmpty()) return found
            }
        }
        return ""
    }

    private fun find(o: Any?, key: String): JSONObject? {
        when (o) {
            is JSONObject -> {
                o.optJSONObject(key)?.let { return it }
                val k = o.keys()
                while (k.hasNext()) find(o.opt(k.next()), key)?.let { return it }
            }
            is org.json.JSONArray -> for (i in 0 until o.length()) find(o.opt(i), key)?.let { return it }
        }
        return null
    }

    private fun runsOf(o: JSONObject?): List<String> {
        val arr = o?.optJSONArray("runs") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("text") }
    }

    private fun joined(o: JSONObject?): String = runsOf(o).joinToString("").trim()
}
