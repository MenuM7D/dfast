package dfast.app.util

import dfast.app.database.models.ResultItem
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * SoundCloud charts, resolved the way the extractor resolves a client id:
 * read the id out of SoundCloud's own web bundle, then call api-v2 charts.
 *
 * Additive on purpose. Nothing here touches NewPipeExtractor, the existing
 * extraction/parsing paths or the shipped SoundcloudChartsExtractor; this is a
 * separate, self-contained source we can call or drop.
 */
object SoundCloudCharts {

    const val CHARTS = "https://api-v2.soundcloud.com/charts"
    const val ALL_MUSIC = "soundcloud:genres:all-music"

    /** api-v2 charts 404s without kind=trending, 400s without kind at all. */
    const val KIND = "trending"

    private const val HOME = "https://soundcloud.com/"
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val SCRIPT = Regex("https://a-v2\\.sndcdn\\.com/assets/[A-Za-z0-9._-]+\\.js")
    private val CLIENT = Regex("client_id\\s*:\\s*\"([A-Za-z0-9]{32})\"")

    @Volatile
    private var cachedId: String? = null

    /** Pure: the one URL shape that was proven to return rows. */
    fun chartsUrl(clientId: String, genre: String = ALL_MUSIC, limit: Int = 20): String {
        val g = URLEncoder.encode(genre, "UTF-8")
        return "$CHARTS?kind=$KIND&genre=$g&limit=$limit&client_id=$clientId"
    }

    private fun get(url: String, timeout: Int = 15000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "text/html,application/json,*/*")
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode} for $url")
            return BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Resolve the public client id from SoundCloud's own scripts. Null if it cannot be found. */
    fun resolveClientId(): String? {
        cachedId?.let { return it }
        val html = try { get(HOME) } catch (e: Exception) { return null }
        // SoundCloud splits its bundle into numbered chunks and the id sits deep in the list
        // (today the ninth), so scan every script the page offers, not a fixed first few.
        val scripts = SCRIPT.findAll(html).map { it.value }.distinct().take(24).toList()
        for (s in scripts) {
            val js = try { get(s) } catch (e: Exception) { continue }
            val m = CLIENT.find(js) ?: continue
            val id = m.groupValues[1]
            if (id.isNotBlank()) {
                cachedId = id
                return id
            }
        }
        return null
    }

    /** Pure: parse an api-v2 charts body into rows. Entries without a track are skipped. */
    fun parse(body: String, limit: Int = 20): List<ResultItem> {
        val out = ArrayList<ResultItem>()
        val arr = JSONObject(body).optJSONArray("collection") ?: return out
        for (i in 0 until arr.length()) {
            if (out.size >= limit) break
            val t = arr.optJSONObject(i)?.optJSONObject("track") ?: continue
            val permalink = t.optString("permalink_url")
            val title = t.optString("title")
            if (permalink.isBlank() || title.isBlank()) continue
            val author = t.optJSONObject("user")?.optString("username").orEmpty()
            val thumb = t.optString("artwork_url").replace("-large.", "-t500x500.")
            val ms = t.optLong("duration", 0L)
            out.add(
                ResultItem(
                    id = 0,
                    url = permalink,
                    title = title,
                    author = author,
                    duration = clock(ms),
                    thumb = thumb,
                    website = "soundcloud",
                    playlistTitle = "",
                    formats = emptyList(),
                    urls = "",
                    chapters = null
                )
            )
        }
        return out
    }

    fun clock(ms: Long): String {
        if (ms <= 0L) return ""
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }

    /** Resolve an id if needed, then read the charts. Null on any failure, never a fake row. */
    fun fetch(limit: Int = 20, genre: String = ALL_MUSIC): List<ResultItem>? {
        val id = resolveClientId() ?: return null
        val body = try { get(chartsUrl(id, genre, limit)) } catch (e: Exception) { return null }
        val rows = try { parse(body, limit) } catch (e: Exception) { return emptyList() }
        return rows.ifEmpty { null }
    }
}
