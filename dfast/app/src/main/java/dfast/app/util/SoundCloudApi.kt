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

    /** one answer: the status code (0 when the call never got one) and the body only when it was a 2xx */
    private data class Resp(val code: Int, val body: String?)

    private fun fetch(url: String, timeout: Int = 12_000): Resp = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json,*/*")
        try {
            val code = c.responseCode
            val body = if (code !in 200..299) null
            else BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { it.readText() }
            Resp(code, body)
        } finally {
            c.disconnect()
        }
    } catch (t: Throwable) {
        Resp(0, null)
    }

    private fun get(url: String, timeout: Int = 12_000): String? = fetch(url, timeout).body

    /**
     * The last call's status, for the developer line. 0 means the call never got an answer (timeout, no network).
     * This is what the streams lane used to hide: an empty answer looked identical whether SoundCloud refused the
     * id or the network never replied, which is why a cold-start scrape timing out read as a server refusal.
     */
    @Volatile
    var lastStatus: Int = 0
        private set

    /**
     * True when a 401/403 came from a step that depends on the client id itself, rather than from the track's own
     * media. A track SoundCloud refuses to stream is a fact about the track: dropping the stored id for it made the
     * next cold start scrape again and fall back to yt-dlp (measured 2026-12-15: a DRM attempt, then the very next
     * cold start on a playable track went via=ytdlp 6114ms where it had been scstreams 943ms).
     */
    @Volatile
    private var refusedId = false

    private fun note(msg: String) {
        val app = runCatching { dfast.app.App.instance }.getOrNull() ?: return
        val dev = runCatching {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
                .getBoolean("developer_mode", false)
        }.getOrDefault(false)
        if (!dev) return
        android.util.Log.d("DFastSC", msg)
    }

    /**
     * Records what a call got and whether it says anything about the id. Nothing is dropped here: [streamUrls] retries
     * once with a freshly scraped id and only forgets the stored one when that retry is refused too, so a refused
     * track never costs the next start its fast lane.
     */
    private fun sawCode(step: String, code: Int, idDependent: Boolean = false) {
        lastStatus = code
        note("$step -> ${if (code == 0) "no answer" else "HTTP $code"}${if (idDependent) " (id-dependent)" else ""}")
        if (code == 429) refusedId = true
        else if (idDependent && (code == 401 || code == 403)) refusedId = true
    }

    /** the id, resolved outside any caller's budget: a cold scrape is the scrape's cost, not the streams call's */
    fun ensureClientId(): String? = SoundCloudCharts.resolveClientId()

    /** the track object SoundCloud itself serves for a track page; null when the page is not a track or the call fails */
    fun track(url: String): JSONObject? {
        val cid = ensureClientId() ?: return null
        val u = "$API/resolve?url=" + URLEncoder.encode(url, "UTF-8") + "&client_id=$cid"
        val r = fetch(u)
        if (r.body == null) { sawCode("resolve", r.code, idDependent = true); return null }
        return runCatching { JSONObject(r.body) }.getOrNull()
    }

    /**
     * SoundCloud's own related list for a track. No fallback on purpose: when this answers nothing the caller gets
     * nothing, which is the behaviour asked for.
     */
    fun related(url: String, limit: Int = 20): List<AutoCand> {
        val cid = ensureClientId() ?: return emptyList()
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
     *
     * [known] is the id the caller already resolved; when it is null the id is resolved here, which is the old
     * behaviour and is still correct for callers that are not racing a budget.
     */
    fun streamUrls(url: String, known: String? = null, timeout: Int = 8_000): List<String> {
        val cid = known ?: ensureClientId() ?: run { note("streams: no client id"); return emptyList() }
        refusedId = false
        val first = readStreams(url, cid, timeout)
        if (first.isNotEmpty()) return first
        // a refusal that implicates the id gets one retry with a fresh scrape, never a loop
        if (refusedId) {
            SoundCloudCharts.invalidate()
            val fresh = ensureClientId()
            if (fresh != null && fresh != cid) {
                note("streams: retrying with a fresh id")
                refusedId = false
                return readStreams(url, fresh, timeout)
            }
        }
        return first
    }

    private fun readStreams(url: String, cid: String, timeout: Int): List<String> {
        val t = fetch("$API/resolve?url=" + URLEncoder.encode(url, "UTF-8") + "&client_id=$cid")
        if (t.body == null) { sawCode("streams/resolve", t.code, idDependent = true); return emptyList() }
        val jo = runCatching { JSONObject(t.body) }.getOrNull() ?: run { note("streams/resolve: not JSON"); return emptyList() }
        val media = jo.optJSONObject("media") ?: run { note("streams: no media object"); return emptyList() }
        val transcodings = media.optJSONArray("transcodings") ?: run { note("streams: no transcodings"); return emptyList() }
        // Plain answers only: a progressive file, or an HLS variant. Measured on the emulator 2026-12-14: a trending
        // track offered aac_160k and aac_96k as protocol "hls" with mime audio/mp4, and abr_sq as an audio/mpegurl
        // master; Media3 plays those manifests once the item is marked as HLS, and the protocol lives at
        // format.protocol, not on the transcoding itself. A DRM track offers no plain entry at all: this stays empty
        // and the extractors keep their turn, so the failure those tracks show today does not change.
        var progressive: String? = null
        var hls: String? = null
        var hlsRank = -1
        for (i in 0 until transcodings.length()) {
            val tr = transcodings.optJSONObject(i) ?: continue
            val u = tr.optString("url").orEmpty()
            if (u.isEmpty()) continue
            val f = tr.optJSONObject("format")
            val proto = f?.optString("protocol").orEmpty().ifEmpty { tr.optString("protocol") }
            val mime = f?.optString("mime_type").orEmpty()
            val preset = tr.optString("preset")
            when {
                proto.equals("progressive", true) -> if (progressive == null) progressive = u
                proto.equals("hls", true) && !mime.contains("mpegurl") -> {
                    // best available audio by name, never a fixed one: a track may offer only aac_96k
                    val rank = when {
                        preset.startsWith("aac_160") -> 3
                        preset.startsWith("aac_96") -> 2
                        else -> 1
                    }
                    if (rank > hlsRank) { hlsRank = rank; hls = u }
                }
            }
        }
        val chosen = progressive ?: hls ?: run { note("streams: no plain transcoding (${transcodings.length()} offered)"); return emptyList() }
        val joiner = if (chosen.contains("?")) "&" else "?"
        val r = fetch("$chosen${joiner}client_id=$cid", timeout)
        if (r.body == null) { sawCode("streams/transcoding", r.code); return emptyList() }
        val direct = runCatching { JSONObject(r.body).optString("url") }.getOrNull().orEmpty()
        if (direct.isEmpty()) { note("streams/transcoding: no url"); return emptyList() }
        lastStatus = 200
        if (progressive == null) StreamResolver.markHls(direct)
        return listOf(direct)
    }
}
