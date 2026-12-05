package dfast.app.util.extractors

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

object LrcLibUtil {
    private const val API = "https://lrclib.net/api"
    private const val APPLICATION_ID = "DzQSE74gVl7mtIo7csJ2ZkJhZXvr-8v3ilv7k9SB6SM"
    private const val MAX_ATTEMPTS = 4
    private const val MAX_RETRY_DELAY_MS = 10_000L
    private val RETRY_CODES = setOf(429, 500, 502, 503, 504)
    private val lrcStamp = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")
    private val junkBrackets = Regex(
        """\s*[(\[][^)\]]*(?:official|video|audio|lyric|visuali[sz]er|\bhd\b|\b4k\b|\bmv\b|remaster)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE
    )

    // ---- Matching rules ---------------------------------------------------
    // These rules are duplicated in the yt-dlp Lyrics plugin (lyrics.py, the
    // download path). The two must stay identical: change both in one commit.
    // 1. Only the video title can supply a track name. The artist name and
    //    bare years are never searched as titles.
    // 2. The artist must agree. When the request has an artist, a record by a
    //    different artist is rejected.
    // 3. The title must match strongly: equal after normalisation, or similar
    //    enough, or one inside the other with a long enough overlap.
    // 4. Duration is a real filter: 5 seconds, or 10 seconds only when the
    //    title and the artist match exactly.
    // 5. No match means no lyrics. Never fall back to a different song.
    private const val DURATION_TOLERANCE = 5
    private const val DURATION_TOLERANCE_EXACT = 10
    private const val TITLE_SIMILARITY = 0.85
    private const val TITLE_CONTAINS = 0.8
    private const val ARTIST_SIMILARITY = 0.75
    private const val ARTIST_CONTAINS = 0.8

    private val yearRe = Regex("""^(?:19|20)\d{2}$""")
    private val dashSplit = Regex("""\s+[-\u2013\u2014]\s+""")
    private val tashkeel = Regex("[\u0610-\u061a\u064b-\u065f\u0670\u06d6-\u06ed\u0640]")
    private val alefMap = mapOf(
        '\u0623' to '\u0627', '\u0625' to '\u0627', '\u0622' to '\u0627', '\u0671' to '\u0627',
        '\u0649' to '\u064a', '\u0626' to '\u064a', '\u0624' to '\u0648', '\u0629' to '\u0647'
    )
    private val artistSplit = Regex(
        """\s*(?:,|&|/|\bwith\b|\bfeat\.?\b|\bft\.?\b)\s*|\s+\u0648\s+""",
        RegexOption.IGNORE_CASE
    )
    private val anyBrackets = Regex("""[(\[{\u3010\u300c\u300e\uff08][^)\]}\u3011\u300d\u300f\uff09]*[)\]}\u3011\u300d\u300f\uff09]""")
    private val noise = Regex(
        """\b(official|music video|video|lyrics?|lyric video|video clip|audio|visuali[sz]er|hd|4k|mv|remaster(?:ed)?|karaoke)\b""" +
            """|\u0643\u0644\u0645\u0627\u062a|\u0641\u064a\u062f\u064a\u0648 \u0643\u0644\u064a\u0628|\u0627\u0644\u0645\u0648\u0633\u064a\u0642\u0649|\u0627\u0644\u0631\u0633\u0645\u064a""" +
            """|#\S+""",
        RegexOption.IGNORE_CASE
    )
    private val feat = Regex("""\s*[(\[]?\s*(?:feat\.?|ft\.?|featuring)\s+[^)\]]*[)\]]?""", RegexOption.IGNORE_CASE)
    private val separators = listOf(" - ", " \u2013 ", " \u2014 ", " | ", " : ", " \u2022 ")
    private val pieceSplit = Regex("""\s*[|\u2013\u2014]\s*|\s+-\s+""")
    private val emptyBrackets = Regex("""[(\[{]\s*[)\]}]""")
    private const val TRIM_CHARS = " -\u2013\u2014|:\u2022\"'"

    data class LrcLine(val timeMs: Long, val text: String)

    data class Lyrics(
        val id: Long,
        val trackName: String,
        val artistName: String,
        val albumName: String,
        val durationSec: Int,
        val synced: List<LrcLine>,
        val plain: String
    ) {
        val isSynced get() = synced.isNotEmpty()
    }

    private fun get(path: String, params: Map<String, String?> = emptyMap()): String? {
        val query = params.filterValues { !it.isNullOrBlank() }
            .map { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }
            .joinToString("&")
        val url = URL("$API/$path" + if (query.isNotEmpty()) "?$query" else "")
        var lastError: IOException? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            val conn = url.openConnection() as HttpURLConnection
            var delayMs = backoffMs(attempt)
            try {
                conn.setRequestProperty("User-Agent", "DFast (https://github.com/MenuM7D/dfast)")
                conn.setRequestProperty("Lrclib-App-Id", APPLICATION_ID)
                conn.connectTimeout = 8000
                conn.readTimeout = 10000
                val code = conn.responseCode
                when {
                    code == 404 -> return null
                    code in RETRY_CODES -> {
                        conn.getHeaderField("Retry-After")?.toDoubleOrNull()?.let {
                            delayMs = (it * 1000).toLong().coerceIn(0, MAX_RETRY_DELAY_MS)
                        }
                        lastError = IOException("HTTP $code")
                    }
                    else -> return conn.inputStream.bufferedReader().use { it.readText() }
                }
            } catch (e: IOException) {
                lastError = e
            } finally {
                conn.disconnect()
            }
            if (attempt < MAX_ATTEMPTS - 1) Thread.sleep(delayMs)
        }
        throw lastError ?: IOException("lrclib request failed")
    }

    private fun backoffMs(attempt: Int) = minOf(1000L shl attempt, MAX_RETRY_DELAY_MS)

    fun parseLrc(text: String?): List<LrcLine> {
        if (text.isNullOrBlank()) return emptyList()
        val lines = mutableListOf<LrcLine>()
        text.lines().forEach { raw ->
            val stamps = lrcStamp.findAll(raw).toList()
            if (stamps.isEmpty()) return@forEach
            val content = raw.substring(stamps.last().range.last + 1).trim()
            stamps.forEach {
                val ms = ((it.groupValues[1].toLong() * 60 + it.groupValues[2].toDouble()) * 1000).toLong()
                lines.add(LrcLine(ms, content))
            }
        }
        return lines.sortedBy { it.timeMs }
    }

    /** Letters and digits only: lower case, Arabic letter forms unified, tashkeel dropped. */
    internal fun norm(text: String?): String {
        val plain = tashkeel.replace((text ?: "").lowercase(), "")
        val sb = StringBuilder(plain.length)
        for (ch in plain) {
            val c = alefMap[ch] ?: ch
            if (c.isLetterOrDigit()) sb.append(c)
        }
        return sb.toString()
    }

    /** 2 * longest common subsequence / total length. Identical to _ratio() in lyrics.py. */
    internal fun ratio(a: String, b: String): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        var prev = IntArray(b.length + 1)
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = 0
            for (j in 1..b.length) {
                cur[j] = if (a[i - 1] == b[j - 1]) prev[j - 1] + 1 else maxOf(prev[j], cur[j - 1])
            }
            val swap = prev
            prev = cur
            cur = swap
        }
        return 2.0 * prev[b.length] / (a.length + b.length)
    }

    private fun contains(a: String, b: String, need: Double): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (!a.contains(b) && !b.contains(a)) return false
        return minOf(a.length, b.length).toDouble() / maxOf(a.length, b.length) >= need
    }

    internal fun titleMatches(name: String?, title: String?): Boolean {
        val a = norm(name)
        val b = norm(title)
        if (a.isEmpty() || b.isEmpty()) return false
        return a == b || contains(a, b, TITLE_CONTAINS) || ratio(a, b) >= TITLE_SIMILARITY
    }

    internal fun artistMatches(name: String?, artist: String?): Boolean {
        val req = artistSplit.split(artist ?: "").map { norm(it) }.filter { it.isNotEmpty() }
        if (req.isEmpty()) return true // no artist in the request, nothing to compare against
        val rec = artistSplit.split(name ?: "").map { norm(it) }.filter { it.isNotEmpty() }
        if (rec.isEmpty()) return false // a record with no artist is not a confirmed match
        return rec.any { r -> req.any { q -> r == q || contains(r, q, ARTIST_CONTAINS) || ratio(r, q) >= ARTIST_SIMILARITY } }
    }

    /** The artist's own names, so that none of them is ever searched as a title. */
    internal fun artistPieces(artist: String): Set<String> {
        val out = mutableSetOf<String>()
        val parts = mutableListOf(artist)
        parts.addAll(artistSplit.split(artist))
        for (part in parts) {
            var text = part
            for (sep in separators) text = text.replace(sep, "|")
            for (piece in text.split('|')) {
                val n = norm(piece)
                if (n.isNotEmpty()) out.add(n)
            }
        }
        return out
    }

    internal fun cleanTitle(text: String?): String {
        var t = feat.replace(text ?: "", "")
        t = junkBrackets.replace(t, "")
        t = t.replace(Regex("""[\u3010\u3011\u300c\u300d\u300e\u300f]"""), " ")
        t = noise.replace(t, " ")
        t = emptyBrackets.replace(t, " ")
        return t.replace(Regex("""\s+"""), " ").trim(*TRIM_CHARS.toCharArray())
    }

    /** The artist part of an "Artist - Track" video title, when the title has that shape. */
    internal fun titleArtist(track: String): String {
        val base = track.substringBefore('|')
        val parts = dashSplit.split(base)
        if (parts.size < 2) return ""
        val head = cleanTitle(parts[0])
        if (head.isEmpty() || yearRe.matches(head) || norm(head).length < 2) return ""
        return head
    }

    /**
     * The artist to compare against: the title's own artist when it has one, else the channel.
     * A label channel ("Free Music Nasr Mahrous") is the normal case for Arabic music, so the
     * artist in the title is the better name; the channel is still accepted as a fallback.
     */
    internal fun resolveArtist(track: String, artist: String?): String {
        val fromTitle = titleArtist(track)
        return if (fromTitle.isNotEmpty()) fromTitle else (artist ?: "").trim()
    }

    /**
     * The record's artist must agree with the title's artist or with the channel. When the title
     * names no artist and the channel is a label, only an exactly equal title carries the match.
     */
    internal fun artistOk(recordArtist: String?, resolved: String?, channel: String?, recordTrack: String, title: String): Boolean {
        if (artistMatches(recordArtist, resolved)) return true
        if (!channel.isNullOrBlank() && channel != resolved && artistMatches(recordArtist, channel)) return true
        // Only a title that names no artist of its own may lean on an exact title match, and only
        // on a channel: a record by a different artist is never accepted.
        if (titleArtist(title).isNotEmpty() || channel.isNullOrBlank()) return false
        // the fallback never carries a bare year, and never a title that is only similar
        return norm(title).isNotEmpty() && !yearRe.matches(title) && norm(recordTrack) == norm(title)
    }

    /**
     * A query a person can submit: the resolved artist and the track, without the noise a video
     * title carries (the "|" tail, the Arabic duplicate, the bracket junk).
     */
    internal fun searchQuery(title: String, artist: String?): String {
        val resolved = resolveArtist(title, artist)
        val parts = dashSplit.split(title.substringBefore('|'))
        val track = cleanTitle(if (titleArtist(title).isNotEmpty() && parts.size > 1) parts.last() else title)
        return listOf(resolved, track).filter { it.isNotBlank() }.joinToString(" ").trim()
    }

    /** The track a person reads on a card: the video title without the Arabic duplicate after the pipe, the noise, or the artist prefix in front of it. */
    internal fun trackName(title: String): String {
        val base = title.substringBefore('|')
        val parts = dashSplit.split(base)
        return cleanTitle(if (titleArtist(title).isNotEmpty() && parts.size > 1) parts.last() else base)
    }

    /** Candidate (title, artist) pairs, most specific first, built from the video title only. */
    internal fun variants(track: String, artist: String, also: String = "", allowNoArtist: Boolean = false): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        val art = artist.trim()
        val owned = artistPieces(art) + artistPieces(also)

        fun add(title: String, by: String) {
            val t = cleanTitle(title)
            val a = by.trim()
            if (t.isEmpty() || norm(t).length < 2) return
            if (owned.contains(norm(t)) || yearRe.matches(t)) return
            if (a.isEmpty() && art.isNotEmpty() && !allowNoArtist) return
            val pair = t to a
            if (!out.contains(pair)) out.add(pair)
        }

        val base = track
        val noBrackets = anyBrackets.replace(base, " ")
        add(base, art)
        add(noBrackets, art)
        if (allowNoArtist) {
            add(base, "")
            add(noBrackets, "")
        }
        for (source in listOf(base, noBrackets)) {
            for (sep in separators) {
                if (source.contains(sep)) {
                    add(source.substringAfter(sep), source.substringBefore(sep))
                    add(source.substringBefore(sep), source.substringAfter(sep))
                    add(source.substringAfter(sep), art)
                    add(source.substringBefore(sep), art)
                    break
                }
            }
        }
        for (source in listOf(noBrackets, base)) {
            pieceSplit.split(source).forEach { add(it, art) }
        }
        return out
    }

    private fun hasLyrics(o: JSONObject): Boolean {
        val synced = if (o.isNull("syncedLyrics")) "" else o.optString("syncedLyrics")
        val plain = if (o.isNull("plainLyrics")) "" else o.optString("plainLyrics")
        return synced.isNotBlank() || plain.isNotBlank()
    }

    /** True only for the same song: strong title, agreeing artist, real duration. */
    internal fun plausible(o: JSONObject, title: String, artist: String, durationSec: Int, channel: String = ""): Boolean {
        if (o.optBoolean("instrumental")) return false
        if (!hasLyrics(o)) return false
        val name = o.optString("trackName")
        val low = name.lowercase()
        val asked = title.lowercase()
        for (bad in listOf("inst", "karaoke", "instrumental")) {
            if (low.contains(bad) && !asked.contains(bad)) return false
        }
        if (!titleMatches(name, title)) return false
        if (!artistOk(o.optString("artistName"), artist, channel, name, title)) return false
        if (durationSec > 0) {
            val diff = abs(o.optDouble("duration", 0.0) - durationSec)
            if (diff > DURATION_TOLERANCE) {
                val exact = norm(name) == norm(title) && norm(o.optString("artistName")) == norm(artist)
                if (!(exact && diff <= DURATION_TOLERANCE_EXACT)) return false
            }
        }
        return true
    }

    private fun pickPlausible(results: JSONArray, title: String, artist: String, durationSec: Int, channel: String = ""): Lyrics? {
        var best: Lyrics? = null
        var bestSynced = 0
        var bestDiff = Double.MAX_VALUE
        for (i in 0 until results.length()) {
            val o = results.optJSONObject(i) ?: continue
            if (!plausible(o, title, artist, durationSec, channel)) continue
            val lyrics = toLyrics(o) ?: continue
            val synced = if (lyrics.isSynced) 0 else 1
            val diff = if (durationSec > 0) abs(o.optDouble("duration", 0.0) - durationSec) else 0.0
            if (best == null || synced < bestSynced || (synced == bestSynced && diff < bestDiff)) {
                best = lyrics
                bestSynced = synced
                bestDiff = diff
            }
        }
        return best
    }

    private fun toLyrics(o: JSONObject): Lyrics? {
        if (o.optBoolean("instrumental")) return null
        val synced = parseLrc(o.optString("syncedLyrics").takeIf { !o.isNull("syncedLyrics") })
        val plain = o.optString("plainLyrics").takeIf { !o.isNull("plainLyrics") && it.isNotBlank() }
            ?: synced.joinToString("\n") { it.text }
        if (synced.isEmpty() && plain.isBlank()) return null
        return Lyrics(o.optLong("id"), o.optString("trackName"), o.optString("artistName"),
            o.optString("albumName").takeIf { !o.isNull("albumName") } ?: "",
            o.optDouble("duration", 0.0).toInt(), synced, plain)
    }

    /**
     * Mirrors find_lyrics() in the Lyrics yt-dlp plugin so the preview is the same as the download.
     * Blocking, call from IO.
     */
    fun find(track: String, artist: String, album: String, durationSec: Int): Lyrics? {
        val resolved = resolveArtist(track, artist)
        // a title that names no artist leaves only a channel guess, so a title-only search may run;
        // artistOk then accepts it only when the title is exactly equal
        val candidates = variants(track, resolved, artist, allowNoArtist = titleArtist(track).isEmpty())
        candidates.take(3).forEach { (t, a) ->
            if (a.isEmpty()) return@forEach // the exact lookup needs an artist
            val body = get("get", mapOf(
                "track_name" to t,
                "artist_name" to a,
                "album_name" to album,
                "duration" to durationSec.takeIf { it > 0 }?.toString()
            )) ?: return@forEach
            val o = JSONObject(body)
            if (plausible(o, t, a, durationSec, artist)) toLyrics(o)?.let { return it }
        }
        candidates.forEach { (t, a) ->
            val searches = mutableListOf<Map<String, String?>>()
            if (a.isNotEmpty()) searches.add(mapOf("track_name" to t, "artist_name" to a))
            else searches.add(mapOf("track_name" to t))
            searches.add(mapOf("q" to "$a $t".trim()))
            for (params in searches) {
                val body = get("search", params) ?: continue
                val res = pickPlausible(JSONArray(body), t, a, durationSec, artist)
                if (res != null) return res
            }
        }
        return null
    }

    fun byId(id: Long): Lyrics? = get("get/$id")?.let { toLyrics(JSONObject(it)) }

    /** Free text search used by the manual "search again" option, no duration filter. */
    fun search(query: String): List<Lyrics> {
        val arr = JSONArray(get("search", mapOf("q" to query)) ?: return emptyList())
        return (0 until arr.length()).mapNotNull { toLyrics(arr.getJSONObject(it)) }
    }
}
