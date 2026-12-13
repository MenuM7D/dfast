package dfast.app.util

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * One video's own metadata, read from the web client's watch answer.
 *
 * A pasted watch link used to be read with the extractor's StreamInfo, which asks a surface the service answers with
 * nothing on some networks: measured on 2026-12-13, the same emulator that returned "No results" for a watch link
 * filled a 36-row playlist through this app's own reader. So the link is read here first, the way the playlist page
 * already reads its own page, and the extractor stays behind it as the fallback.
 */
object YtVideoInfo {
    private const val CLIENT_VERSION = "2.20250120.01.00"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    data class Video(val id: String, val title: String, val author: String, val seconds: Long, val thumb: String) {
        val watchUrl: String get() = "https://www.youtube.com/watch?v=$id"
    }

    /** the video's own details, or null when the answer carries none. Blocking: call off the main thread. */
    fun load(videoId: String, language: String, timeoutMs: Int = 12_000): Video? = try {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) null else {
            val body = JSONObject()
                .put("context", JSONObject().put("client", JSONObject()
                    .put("clientName", "WEB").put("clientVersion", CLIENT_VERSION)
                    .put("hl", language.ifEmpty { "en" }).put("gl", "US")))
                .put("videoId", videoId)
            val c = (URL("https://www.youtube.com/youtubei/v1/next?prettyPrint=false").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; connectTimeout = timeoutMs; readTimeout = timeoutMs; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Origin", "https://www.youtube.com")
                setRequestProperty("User-Agent", UA)
            }
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299 || text.isEmpty()) null else parse(videoId, JSONObject(text))
        }
    } catch (t: Throwable) {
        null
    }

    fun parse(videoId: String, root: JSONObject): Video? {
        // the watch answer writes the title in videoPrimaryInfoRenderer and the channel in videoSecondaryInfoRenderer,
        // and a player answer writes them in videoDetails: both shapes are read so either surface fills the row
        val primary = find(root, "videoPrimaryInfoRenderer")
        val details = root.optJSONObject("videoDetails")
        val title = (primary?.optJSONObject("title")?.let { runs(it) } ?: details?.optString("title").orEmpty()).trim()
        if (title.isEmpty()) return null
        // the channel sits in a videoOwnerRenderer, sometimes wrapped in the secondary info's owner field
        val owner = find(root, "videoOwnerRenderer")
            ?: find(root, "videoSecondaryInfoRenderer")?.optJSONObject("owner")?.optJSONObject("videoOwnerRenderer")
        val author = (owner?.optJSONObject("title")?.let { runs(it) }?.takeIf { it.isNotBlank() }
            ?: details?.optString("author").orEmpty()).removeSuffix(" - Topic").trim()
        val thumbs = details?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumb = if (thumbs == null || thumbs.length() == 0) "" else thumbs.optJSONObject(thumbs.length() - 1)?.optString("url").orEmpty()
        return Video(videoId, title, author, details?.optString("lengthSeconds")?.toLongOrNull() ?: 0L, thumb)
    }

    private fun runs(o: JSONObject): String {
        val a = o.optJSONArray("runs") ?: return o.optString("simpleText")
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("text") }.joinToString("")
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
}
