package dfast.app.util

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * SoundCloud's own API, the way the site itself talks to it.
 *
 * The app already scrapes the public client id out of SoundCloud's web bundle for charts (SoundCloudCharts), so the
 * same id opens the two endpoints the site uses for the things the app was doing through a full page extraction:
 *
 *  - /tracks/{id}/related is the list SoundCloud shows as "related tracks", one small JSON answer instead of parsing
 *    a page, and it is the candidate source Next uses now.
 *  - /tracks/{id}/streams is the track's own media, one small JSON answer plus one redirect, instead of handing the
 *    URL to yt-dlp and waiting for a full extraction. yt-dlp stays behind it as the fallback, so a change on
 *    SoundCloud's side costs the old wait, not the playback.
 *
 * Blocking: call on an IO dispatcher.
 */
object SoundCloudApi {

    private const val API = "https://api-v2.soundcloud.com"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private fun get(url: String, timeout: Int = 12_000): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json,*/*")
        try {
            if (c.responseCode !in 200..299) null
            else BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            c.disconnect()
        }
    } catch (t: Throwable) {
        null
    }

    private fun id(): String? = SoundCloudCharts.resolveClientId()

    /** the track object SoundCloud itself serves for a track page; null when the page is not a track or the call fails */
    fun track(url: String): JSONObject? {
        val cid = id() ?: return null
        val u = "$API/resolve?url=" + URLEncoder.encode(url, "UTF-8") + "&client_id=$cid"
        return get(u)?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    /**
     * SoundCloud's own related list for a track. No fallback on purpose: when this answers nothing the caller gets
     * nothing, which is the behaviour asked for.
     */
    fun related(url: String, limit: Int = 20): List<AutoCand> {
        val cid = id() ?: return emptyList()
        val t = track(url) ?: return emptyList()
        val tid = t.optLong("id", 0L)
        if (tid <= 0L) return emptyList()
        val raw = get("$API/tracks/$tid/related?client_id=$cid&limit=$limit") ?: return emptyList()
        val arr = runCatching { JSONObject(raw).optJSONArray("collection") }.getOrNull() ?: return emptyList()
        val out = ArrayList<AutoCand>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            // SoundCloud marks the ones that cannot be streamed; a row that cannot play is not a candidate
            if (o.optBoolean("streamable", true).not()) continue
            if (o.optString("policy").equals("BLOCK", true)) continue
            val permalink = o.optString("permalink_url").orEmpty()
            if (permalink.isEmpty() || permalink == url) continue
            val artist = o.optJSONObject("user")?.optString("username").orEmpty()
            out.add(
                AutoCand(
                    permalink,
                    o.optString("title").orEmpty(),
                    artist,
                    o.optString("artwork_url").orEmpty().ifEmpty { o.optJSONObject("user")?.optString("avatar_url").orEmpty() },
                    (o.optLong("duration", 0L) / 1000L),
                    false
                )
            )
        }
        return out
    }

    /**
     * The track's own progressive stream, from /tracks/{id}/streams and the transcoding it points at. Empty when
     * SoundCloud does not offer a progressive one or either call fails, which is the signal to fall back to yt-dlp.
     */
    fun streamUrls(url: String, timeout: Int = 8_000): List<String> {
        val cid = id() ?: return emptyList()
        val t = track(url) ?: return emptyList()
        val media = t.optJSONObject("media") ?: return emptyList()
        val transcodings = media.optJSONArray("transcodings") ?: return emptyList()
        // Only a progressive transcoding is a file the player can open directly. Measured on 2026-12-13: every
        // transcoding SoundCloud offered for a trending track was an encrypted HLS manifest (SAMPLE-AES), and the
        // legacy /tracks/{id}/stream endpoint answers 404. Handing the player that manifest would look like a fix and
        // fail at play time, so anything that is not progressive leaves this empty and yt-dlp takes the track.
        var progressive: String? = null
        for (i in 0 until transcodings.length()) {
            val tr = transcodings.optJSONObject(i) ?: continue
            val u = tr.optString("url").orEmpty()
            if (u.isEmpty()) continue
            if (tr.optString("protocol").equals("progressive", true)) { progressive = u; break }
        }
        val chosen = progressive ?: return emptyList()
        val joiner = if (chosen.contains("?")) "&" else "?"
        val raw = get("$chosen${joiner}client_id=$cid", timeout) ?: return emptyList()
        val direct = runCatching { JSONObject(raw).optString("url") }.getOrNull().orEmpty()
        return if (direct.isEmpty()) emptyList() else listOf(direct)
    }
}
