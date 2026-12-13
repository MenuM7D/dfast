package dfast.app.util

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * A channel's home the way YouTube Music draws it.
 *
 * A Topic channel's albums and singles live only in the music client's answer. The same channel browsed the way a
 * video site browses it comes back with no shelf at all: measured on 2026-12-13, the video client answered 153,199
 * bytes with zero carousels and the music client answered 323,637 bytes with five, for the same channel id. The app's
 * channel page reads the video client through NewPipe, which is why a Topic channel's Home tab drew لا توجد نتائج
 * while its albums existed on the site.
 *
 * This asks the music client for that channel's home and hands back its carousels in the order the service sends
 * them, so Home can draw what the site draws instead of an empty tab.
 */
object ChanMusicHome {
    private const val HOST = "music.youtube.com"
    private const val CLIENT_VERSION = "1.20250120.01.00"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    /**
     * One carousel entry. A video plays, a playlist opens as a playlist, and an album has no page in this app, so it
     * opens as a music search for itself rather than a tap that does nothing.
     */
    data class Item(
        val title: String,
        val subtitle: String,
        val thumb: String,
        val videoId: String = "",
        val listId: String = "",
        val albumId: String = ""
    ) {
        val watchUrl: String get() = if (videoId.isEmpty()) "" else "https://www.youtube.com/watch?v=$videoId"
        val playlistUrl: String get() = if (listId.isEmpty()) "" else "https://music.youtube.com/playlist?list=$listId"
    }

    data class Shelf(val title: String, val items: List<Item>)

    /** the channel's carousels, or null when the request failed or the channel has none */
    fun browse(channelId: String, language: String, timeoutMs: Int = 12_000): List<Shelf>? = try {
        if (!channelId.startsWith("UC") || channelId.length < 20) null
        else {
            val body = JSONObject()
                .put("context", JSONObject().put("client", JSONObject()
                    .put("clientName", "WEB_REMIX").put("clientVersion", CLIENT_VERSION)
                    .put("hl", language).put("gl", "US")))
                .put("browseId", channelId)
            val c = (URL("https://$HOST/youtubei/v1/browse?prettyPrint=false").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = timeoutMs; readTimeout = timeoutMs; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Origin", "https://$HOST")
                setRequestProperty("User-Agent", UA)
            }
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299 || text.isEmpty()) null else parse(JSONObject(text)).ifEmpty { null }
        }
    } catch (t: Throwable) {
        null
    }

    fun parse(root: JSONObject): List<Shelf> {
        val out = ArrayList<Shelf>()
        walk(root, out)
        return out
    }

    private fun walk(o: Any?, out: ArrayList<Shelf>) {
        when (o) {
            is JSONObject -> {
                val carousel = o.optJSONObject("musicCarouselShelfRenderer")
                if (carousel != null) {
                    val shelf = shelfOf(carousel)
                    if (shelf != null) out.add(shelf)
                } else {
                    val keys = o.keys()
                    while (keys.hasNext()) walk(o.opt(keys.next()), out)
                }
            }
            is org.json.JSONArray -> for (i in 0 until o.length()) walk(o.opt(i), out)
        }
    }

    private fun shelfOf(carousel: JSONObject): Shelf? {
        val title = runs(carousel.optJSONObject("header")
            ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")?.optJSONObject("title"))
            .firstOrNull()?.optString("text")?.trim().orEmpty()
        val contents = carousel.optJSONArray("contents") ?: return null
        val items = ArrayList<Item>()
        for (i in 0 until contents.length()) {
            val row = contents.optJSONObject(i)?.optJSONObject("musicTwoRowItemRenderer") ?: continue
            val name = runs(row.optJSONObject("title")).firstOrNull()?.optString("text")?.trim().orEmpty()
            if (name.isEmpty()) continue
            // the service writes the subtitle as runs separated by its own bullet glyphs; keep the words, drop the bullets
            val sub = runs(row.optJSONObject("subtitle")).map { it.optString("text").trim() }
                .filter { it.isNotEmpty() && it != "\u2022" }.joinToString(" \u00B7 ")
            val thumb = row.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
                ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.let { t ->
                    if (t.length() == 0) "" else t.optJSONObject(t.length() - 1).optString("url")
                }.orEmpty()
            val nav = row.optJSONObject("navigationEndpoint")
            val videoId = nav?.optJSONObject("watchEndpoint")?.optString("videoId").orEmpty()
            val browseId = nav?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
            // a playlist comes back as VL + its own id; an album or single as MPREb_..., which has no page here
            val listId = if (browseId.startsWith("VL")) browseId.removePrefix("VL") else ""
            val albumId = if (browseId.isNotEmpty() && listId.isEmpty()) browseId else ""
            items.add(Item(name, sub, thumb, videoId, listId, albumId))
        }
        return if (items.isEmpty()) null else Shelf(title, items)
    }

    private fun runs(o: JSONObject?): List<JSONObject> {
        val a = o?.optJSONArray("runs") ?: return emptyList()
        val out = ArrayList<JSONObject>()
        for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }
        return out
    }
}
