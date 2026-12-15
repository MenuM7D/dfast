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

    /**
     * The id lives in SoundCloud's own web bundle and is public, so it is kept on disk as well as in memory.
     *
     * Why: the scrape below is several HTTP calls (the home page, then up to 24 script chunks) and it used to run
     * lazily, inside the 4 s the resolver gives SoundCloud's streams call. On a cold start the charts tab paints from
     * its disk cache, so a tap in the first seconds reached the resolver with no id and paid for the whole scrape
     * inside that budget: the job was cancelled, the answer came back empty, and the play fell to yt-dlp at 6-7 s
     * instead of 1 s. Measured on the emulator 2026-12-15, same build and track, tap at 7 s after the tab opened:
     * via=ytdlp resolve 6515 ms; tap at 15 s: via=scstreams resolve 1070 ms. A stored id with a TTL, warmed at app
     * start, removes that window without touching the failure path: a track that offers no plain stream still answers
     * empty and still falls to the extractors exactly as before.
     */
    private const val PREF_ID = "sc_client_id"
    private const val PREF_AT = "sc_client_id_at"
    private const val ID_TTL_MS = 24 * 60 * 60 * 1000L

    @Volatile
    private var appCtx: android.content.Context? = null

    /** Called once from the application: picks up the stored id and lets [resolveClientId] read and write it. */
    fun attach(ctx: android.content.Context) {
        appCtx = ctx.applicationContext
        cachedId = storedId()
    }

    private fun prefs(): android.content.SharedPreferences? = appCtx?.let {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(it)
    }

    private fun storedId(): String? {
        val p = prefs() ?: return null
        val id = p.getString(PREF_ID, null) ?: return null
        if (id.length != 32) return null
        if (System.currentTimeMillis() - p.getLong(PREF_AT, 0L) > ID_TTL_MS) return null
        return id
    }

    private fun remember(id: String) {
        cachedId = id
        prefs()?.edit()?.putString(PREF_ID, id)?.putLong(PREF_AT, System.currentTimeMillis())?.apply()
    }

    /** A refused id (401/403/429) is forgotten here so the next call scrapes a fresh one. */
    fun invalidate() {
        cachedId = null
        prefs()?.edit()?.remove(PREF_ID)?.remove(PREF_AT)?.apply()
    }

    /** Resolve the id off the main thread, so a tap never pays for the scrape. Safe to call often: it returns at once. */
    fun warm() {
        if (cachedId != null) return
        Thread {
            runCatching { resolveClientId() }
        }.apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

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
        storedId()?.let { cachedId = it; return it }
        val html = try { get(HOME) } catch (e: Exception) { return null }
        // SoundCloud splits its bundle into numbered chunks and the id sits deep in the list
        // (today the ninth), so scan every script the page offers, not a fixed first few.
        val scripts = SCRIPT.findAll(html).map { it.value }.distinct().take(24).toList()
        for (s in scripts) {
            val js = try { get(s) } catch (e: Exception) { continue }
            val m = CLIENT.find(js) ?: continue
            val id = m.groupValues[1]
            if (id.isNotBlank()) {
                remember(id)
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
