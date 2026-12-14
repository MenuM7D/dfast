package dfast.app.util

import android.content.Context
import android.os.SystemClock
import dfast.app.database.DBManager
import dfast.app.util.Extensions.getIDFromYoutubeURL
import dfast.app.util.Extensions.isYoutubeURL
import dfast.app.util.extractors.newpipe.NewPipeUtil
import dfast.app.util.extractors.newpipe.Services
import dfast.app.util.extractors.ytdlp.YTDLPUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves the stream URL(s) to play a page URL.
 *  - audioOnly = true returns ONE audio url (no video stream is opened for music);
 *    audioOnly = false returns [video up to 720p, audio] as before.
 *  - results are remembered for 25 minutes (stream urls live for hours), so replaying or looping is instant.
 *  - NewPipe goes first as before. If it is only slow (no answer after 9 s) yt-dlp is asked too and the first
 *    answer wins, instead of waiting up to the 30 s network timeout. A NewPipe failure goes to yt-dlp at once, as before.
 */
object StreamResolver {
    private const val TTL_MS = 25 * 60_000L
    /**
     * How long NewPipe gets before yt-dlp is started as well. It used to be 9 s, which is what made starts bimodal:
     * a fast answer took about a second, and a slow one sat on this constant first. The race below takes the first
     * non-empty answer, so starting it earlier cannot make a start later - the only cost is one extraction started
     * and abandoned when NewPipe was merely slow. The recorder's rows measure that cost (via counts and playing_ms on
     * the fast path); if it turns out to be real, an adaptive value with the data behind it is the follow-up, not a guess.
     */
    private const val PATIENCE_MS = 3_000L
    /** how long SoundCloud's own streams call gets before the old path takes over */
    private const val SC_PATIENCE_MS = 4_000L

    /** URLs that are HLS manifests, so the player builds an HLS media source for them: their paths carry no .m3u8. */
    private val hlsUrls = java.util.Collections.synchronizedSet(HashSet<String>())

    fun markHls(url: String) {
        if (hlsUrls.size > 64) hlsUrls.clear()
        hlsUrls.add(url)
    }

    fun isHls(url: String): Boolean = hlsUrls.contains(url)
    private class Entry(val urls: List<String>, val at: Long, val via: String = "")
    private val cache = ConcurrentHashMap<String, Entry>()
    private fun key(url: String, audioOnly: Boolean) = (if (audioOnly) "a|" else "v|") + url

    // ---- videos whose NewPipe links did not play (age-restricted / login-required): go to yt-dlp directly next time ----
    private const val BAD_TTL_MS = 24 * 3_600_000L
    private fun badKey(url: String) = url.getIDFromYoutubeURL() ?: url
    private val badMem = ConcurrentHashMap<String, Long>()
    private const val SOFT_BAD_TTL_MS = 30 * 60_000L
    /** [soft] = NewPipe failed once and yt-dlp then answered: skip NewPipe for 30 minutes only (a one-off network error must not demote a video for a day). */
    fun markNewPipeBad(url: String, soft: Boolean = false) {
        if (!Services.newPipeServes(url)) return
        val until = System.currentTimeMillis() + (if (soft) SOFT_BAD_TTL_MS else BAD_TTL_MS)
        badMem.merge(badKey(url), until) { old, new -> maxOf(old, new) }
    }
    fun newPipeBad(url: String): Boolean { val t = badMem[badKey(url)] ?: return false; return System.currentTimeMillis() < t }

    // ---- one yt-dlp format listing per video (with the link of every format), shared by the quality labels and every pick ----
    private class FEntry(val formats: List<dfast.app.database.models.Format>, val at: Long)
    private val fCache = ConcurrentHashMap<String, FEntry>()
    private val fJobs = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<List<dfast.app.database.models.Format>>>()
    private val fScope = CoroutineScope(Dispatchers.IO)

    suspend fun ytdlpFormats(ctx: Context, url: String, waitMs: Long = 45_000): List<dfast.app.database.models.Format> {
        fCache[url]?.let { if (SystemClock.elapsedRealtime() - it.at < TTL_MS) return it.formats }
        val app = ctx.applicationContext
        val job = fJobs.getOrPut(url) {
            fScope.async {
                try { listingWithAccountRetry(app, url) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; emptyList() }
                    .also { if (it.isNotEmpty()) fCache[url] = FEntry(it, SystemClock.elapsedRealtime()); fJobs.remove(url) }
            }
        }
        return withTimeoutOrNull(waitMs) { job.await() }.orEmpty()
    }

    /** The normal listing; if it comes back empty for a YouTube video (age-restricted videos do), one retry with the account, when allowed. */
    private suspend fun listingWithAccountRetry(app: Context, url: String): List<dfast.app.database.models.Format> {
        val u = YTDLPUtil(app, DBManager.getInstance(app).commandTemplateDao)
        val useAcc = url.isYoutubeURL() && StreamAccount.enabled(app)
        if (useAcc && StreamAccount.isNeeded(app, url)) { val a = u.getFormats(url, false, true); if (a.isNotEmpty()) return a }
        val plain = u.getFormats(url, false)
        if (plain.isNotEmpty() || !useAcc) return plain
        android.util.Log.d("DFastQuality", "listing empty without account, retrying once with the account")
        val a = u.getFormats(url, false, true)
        if (a.isNotEmpty()) StreamAccount.markNeeded(app, url)
        return a
    }

    private fun toFmt(f: dfast.app.database.models.Format) = Fmt(f.url, f.height ?: 0, f.vcodec, f.acodec, f.format_note, f.container, f.tbr?.toDoubleOrNull() ?: 0.0)
    /** [video link, audio link] (or one muxed link) for exactly this label, from the listing; empty when the listing has none. */
    private fun pairFor(fs: List<dfast.app.database.models.Format>, label: Int): List<String> = QualityPick.pairFor(fs.map { toFmt(it) }, label)

    /** true when a fresh resolved link for this song is already cached (the Developer-mode Next timing uses it) */
    fun isCached(url: String, audioOnly: Boolean = false): Boolean = cache[key(url, audioOnly)]?.let { SystemClock.elapsedRealtime() - it.at < TTL_MS } == true

    fun forget(url: String) { fCache.remove(url);  NewPipeUtil.forgetInfo(url); for (a in listOf(true, false)) for (y in listOf("", "|y", "|p")) cache.remove(key(url, a) + y); cache.keys.filter { it.endsWith(url) || it.contains("|$url") || it.contains("$url|h") }.forEach { cache.remove(it) } }

    /** yt-dlp for the first play of a video: the ONE shared listing (it also feeds the quality list and every pick), and only if that gives nothing the old single-pick run. */
    private suspend fun viaYtdlp(app: Context, url: String, audioOnly: Boolean, progressive: Boolean = false): List<String> {
        if (!audioOnly && !progressive && url.isYoutubeURL()) {
            val pair = QualityPick.defaultPair(ytdlpFormats(app, url, 90_000).map { toFmt(it) })
            android.util.Log.d("DFastQuality", "first play from the shared yt-dlp listing: urls=${pair.size}")
            if (pair.isNotEmpty()) return pair
        }
        return viaYtdlpOld(app, url, audioOnly, progressive)
    }

    private suspend fun streamRun(app: Context, url: String, audioOnly: Boolean, progressive: Boolean, height: Int): List<String> {
        val u = YTDLPUtil(app, DBManager.getInstance(app).commandTemplateDao)
        val useAcc = url.isYoutubeURL() && StreamAccount.enabled(app)
        suspend fun run(acc: Boolean): List<String> = (u.getStreamingUrlAndChapters(url, audioOnly, progressive, height, acc).getOrNull()?.first.orEmpty()).filter { it.isNotBlank() }
        if (useAcc && StreamAccount.isNeeded(app, url)) { val a = run(true); if (a.isNotEmpty()) return a }
        val plain = run(false)
        if (plain.isNotEmpty() || !useAcc) return plain
        android.util.Log.d("DFastQuality", "stream run empty without account, retrying once with the account")
        val a = run(true)
        if (a.isNotEmpty()) StreamAccount.markNeeded(app, url)
        return a
    }

    private suspend fun viaYtdlpOld(app: Context, url: String, audioOnly: Boolean, progressive: Boolean = false): List<String> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        streamRun(app, url, audioOnly, progressive, 0)
    }

    /** A chosen quality (standard label > 0): NewPipe first, exactly that label; if NewPipe has none, yt-dlp is asked for it. Empty when neither has it; the caller then keeps/returns to the normal pick. */
    suspend fun resolveHeight(ctx: Context, url: String, height: Int, skipNewPipe: Boolean = false, newPipeOnly: Boolean = false): List<String> =
        resolveHeightImpl(ctx, url, height, skipNewPipe || newPipeBad(url), newPipeOnly) // a video NewPipe already failed on goes straight to the listing

    private suspend fun resolveHeightImpl(ctx: Context, url: String, height: Int, skipNewPipe: Boolean, newPipeOnly: Boolean): List<String> {
        val k = key(url, false) + "|h" + height + (if (skipNewPipe) "|y" else "")
        cache[k]?.let { if (SystemClock.elapsedRealtime() - it.at < TTL_MS) return it.urls }
        val app = ctx.applicationContext
        var r = if (skipNewPipe) emptyList() else withTimeoutOrNull(PATIENCE_MS + 6_000) {
            kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { NewPipeUtil(app).getStreamingUrlAndChapters(url, false, height) }.getOrNull()?.getOrNull()?.first.orEmpty().filter { it.isNotBlank() } }
        }.orEmpty()
        android.util.Log.d("DFastQuality", "pick ${height}p: newpipe urls=${r.size}")
        if (r.size < 2 && (skipNewPipe || !newPipeOnly)) {
            // the listing yt-dlp gave for the labels already holds every link: no second extraction
            val l = pairFor(ytdlpFormats(ctx, url), height)
            android.util.Log.d("DFastQuality", "pick ${height}p: yt-dlp listing urls=${l.size}")
            if (l.size > r.size) r = l
        }
        if (r.size < 2 && !newPipeOnly) {
            val again = withTimeoutOrNull(25_000) {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    streamRun(app, url, false, false, height)
                }
            }.orEmpty()
            if (again.size > r.size) r = again
            android.util.Log.d("DFastQuality", "pick ${height}p: yt-dlp urls=${again.size}")
        }
        if (r.size >= 2 || (r.isNotEmpty() && !newPipeOnly)) cache[k] = Entry(r, SystemClock.elapsedRealtime())
        return r
    }

    /** Quality labels yt-dlp knows for this video; empty on any failure. */
    suspend fun ytdlpLabels(ctx: Context, url: String): List<Int> {
        val fs = ytdlpFormats(ctx, url)
        return QualityLabels.ascending(fs.filter { it.vcodec.isNotBlank() && it.vcodec != "none" && (it.height ?: 0) > 0 }.map { QualityLabels.standard(it.height ?: 0, it.format_note) })
    }

    /** [pairAudioTier]: the song quality for the audio of a video+audio pair, used by the player screen while it is in song mode (audioOnly = false here). */
    suspend fun resolve(ctx: Context, url: String, audioOnly: Boolean, newPipeForAll: Boolean, skipNewPipe: Boolean = false, progressive: Boolean = false, pairAudioTier: String = PlayQuality.AUTO): List<String> {
        // a song opened at a chosen quality is cached apart from the auto pick, so changing the setting or the network never serves the wrong stream
        val tq = if (audioOnly) PlayQuality.audioTier(ctx) else pairAudioTier
        val k = (if (tq != PlayQuality.AUTO) "q$tq" else "") + key(url, audioOnly) + (if (progressive) "|p" else "")
        cache[k]?.let {
            // one entry per stream, not one per path: a play that must skip NewPipe may reuse an entry only
            // when yt-dlp produced it, so a NewPipe link that did not play is never served to it
            if (SystemClock.elapsedRealtime() - it.at < TTL_MS && (!skipNewPipe || it.via.startsWith("ytdlp"))) {
                StartupTrace.mark("resolve-end", "cache"); return it.urls
            }
        }
        StartupTrace.mark("resolve-start")
        val app = ctx.applicationContext
        val scope = CoroutineScope(Dispatchers.IO) // detached: a slow NewPipe call can be abandoned without blocking us
        var urls: List<String> = emptyList()
        var via = ""
        var triedYtdlp = false
        // SoundCloud's own answer, first and in parallel: two small JSON calls give a plain progressive file or an HLS
        // variant, and Media3 plays the variant once the item is marked as HLS. It races the extractors rather than
        // standing in front of them, so a track with no plain answer (the DRM ones) costs nothing and the extractors
        // keep their turn exactly as they did.
        val scJob = if (!progressive && Services.isSoundCloud(url)) scope.async {
            withTimeoutOrNull(SC_PATIENCE_MS) {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    runCatching { SoundCloudApi.streamUrls(url) }.getOrNull().orEmpty()
                }
            }.orEmpty()
        } else null
        if (urls.isEmpty() && !progressive && !skipNewPipe && (newPipeForAll || Services.newPipeServes(url))) {
            val np = scope.async {
                runCatching { NewPipeUtil(app).getStreamingUrlAndChapters(url, audioOnly, 0, pairAudioTier) }.getOrNull()?.getOrNull()?.first.orEmpty().filter { it.isNotBlank() }
            }
            // on a host NewPipe has never answered for inside our patience, do not sit out the wait:
            // start yt-dlp at the same moment and take the first answer, so the fallback costs no extra
            val slowHost = Services.newPipeSlow(url)
            val r = if (slowHost) null else withTimeoutOrNull(PATIENCE_MS) { np.await() }
            if (!r.isNullOrEmpty()) { urls = r; via = "newpipe" }
            else if (r == null) {
                // slow, not failed: ask yt-dlp as well, first answer wins
                triedYtdlp = true
                val yt = scope.async { viaYtdlp(app, url, audioOnly) }
                val first = select<Pair<String, List<String>>> {
                    np.onAwait { "newpipe" to it }
                    yt.onAwait { "ytdlp" to it }
                    if (scJob != null) scJob.onAwait { "scstreams" to it }
                }
                if (first.second.isNotEmpty()) { urls = first.second; via = first.first }
                else {
                    val rest = ArrayList<Pair<String, Deferred<List<String>>>>()
                    if (first.first != "newpipe") rest.add("newpipe" to np)
                    if (first.first != "ytdlp") rest.add("ytdlp" to yt)
                    if (scJob != null && first.first != "scstreams") rest.add("scstreams" to scJob)
                    for ((name, d) in rest) {
                        val u = d.await()
                        if (u.isNotEmpty()) { urls = u; via = name; break }
                    }
                }
            }
        }
        // the extractor block above can be skipped (skipNewPipe); SoundCloud's answer is still ours to take, and by
        // now it has had the same wall time, so this costs only whatever is left of its own budget.
        if (urls.isEmpty() && scJob != null) {
            val sc = scJob.await()
            if (sc.isNotEmpty()) { urls = sc; via = "scstreams" }
        }
        if (urls.isEmpty() && !triedYtdlp) {
            val y = viaYtdlp(app, url, audioOnly, progressive)
            if (y.isNotEmpty()) { urls = y; via = if (progressive) "ytdlp-progressive" else "ytdlp" }
        }
        if (urls.isNotEmpty() && via.startsWith("ytdlp") && !progressive && !skipNewPipe && Services.newPipeServes(url)) markNewPipeBad(url, soft = true)
        StartupTrace.mark("resolve-end", via.ifEmpty { "failed" })
        if (urls.isNotEmpty()) cache[k] = Entry(urls, SystemClock.elapsedRealtime(), via)
        return urls
    }
}
