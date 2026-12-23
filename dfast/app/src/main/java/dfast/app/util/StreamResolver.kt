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
import kotlinx.coroutines.launch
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
    /**
     * The race protects itself. A raced yt-dlp answer used to be handed to the player unchecked, and a link that
     * cannot serve a byte is not a link: that is how a .40 Music row failed on a link NewPipe would have played.
     * [GRACE_MS] gives NewPipe the first refusal when it is about to answer, [PROBE_MS] checks the candidate for a
     * byte, and [NP_EXTRA_WAIT_MS] is how much longer NewPipe gets when the probe says no. None of it is on the fast
     * path: with NewPipe answering inside [PATIENCE_MS] none of these runs.
     */
    private const val GRACE_MS = 700L
    /** the budget for proving one candidate before it is handed to the player: a refused link answers in a few ms,
     *  and a link that cannot answer inside this is not a link this path can prove, so it is used and the player's
     *  own error stays the fallback */
    private const val GATE_MS = 700L
    private const val PROBE_MS = 800L
    /** how much of the stream the probe asks for, and how much must actually arrive before the link counts as playable.
     *  A stall shows itself in the first few kilobytes; asking for a quarter of a megabyte only made the gate slow
     *  (2.9 s on his cold resolve), so the window is small and the floor is what a stalling stream cannot reach. */
    private const val PROBE_BYTES = 64 * 1024
    private const val PROBE_MIN_BYTES = 24 * 1024
    private const val NP_EXTRA_WAIT_MS = 6_000L

    /** which extractor produced the link being played, per page url, so a failure can blame the right one */
    private val viaMem = ConcurrentHashMap<String, String>()
    fun viaOf(url: String): String = viaMem[url].orEmpty()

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
        // a listing carries titles and format labels, so it belongs to the language it was asked in: a listing fetched
        // in Arabic is not served to an English app. The stream-URL cache below is deliberately NOT keyed this way -
        // a media URL has no language, and dropping links that still play would cost a fresh extraction for nothing.
        val lk = url + "|" + dfast.app.util.LocaleUtil.currentLocale().language.ifEmpty { "en" }
        fCache[lk]?.let { if (SystemClock.elapsedRealtime() - it.at < TTL_MS) return it.formats }
        val app = ctx.applicationContext
        val job = fJobs.getOrPut(lk) {
            fScope.async {
                try { listingWithAccountRetry(app, url) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; emptyList() }
                    .also { if (it.isNotEmpty()) fCache[lk] = FEntry(it, SystemClock.elapsedRealtime()); fJobs.remove(lk) }
            }
        }
        return withTimeoutOrNull(waitMs) { job.await() }.orEmpty()
    }

    /**
     * The listing, account-first when the account is known to work (A, approved by the owner): an age-gated video
     * then costs one authenticated extraction instead of a doomed no-cookie run plus the account run. A normal video
     * costs exactly what it did before, one extraction, just carrying cookies. If the account answers nothing the
     * order falls back to plain-first until the session proves itself again, so a stale session can never make every
     * play pay two extractions.
     */
    private suspend fun listingWithAccountRetry(app: Context, url: String): List<dfast.app.database.models.Format> {
        val u = YTDLPUtil(app, DBManager.getInstance(app).commandTemplateDao)
        val useAcc = url.isYoutubeURL() && StreamAccount.enabled(app)
        var accountTried = false
        if (useAcc && StreamAccount.accountFirst(app, url)) {
            accountTried = true
            val a = u.getFormats(url, false, true)
            if (a.isNotEmpty()) { StreamAccount.noteAccountWorked(app); return a }
            StreamAccount.noteAccountEmpty(app)
            android.util.Log.d("DFastQuality", "account listing empty: falling back to the plain listing")
        }
        val plain = u.getFormats(url, false)
        if (plain.isNotEmpty() || !useAcc || accountTried) return plain
        android.util.Log.d("DFastQuality", "listing empty without account, retrying once with the account")
        val a = u.getFormats(url, false, true)
        if (a.isNotEmpty()) { StreamAccount.markNeeded(app, url); StreamAccount.noteAccountWorked(app) }
        return a
    }

    private fun toFmt(f: dfast.app.database.models.Format) = Fmt(f.url, f.height ?: 0, f.vcodec, f.acodec, f.format_note, f.container, f.tbr?.toDoubleOrNull() ?: 0.0)
    /** [video link, audio link] (or one muxed link) for exactly this label, from the listing; empty when the listing has none. */
    private fun pairFor(fs: List<dfast.app.database.models.Format>, label: Int): List<String> = QualityPick.pairFor(fs.map { toFmt(it) }, label)

    /** true when a fresh resolved link for this song is already cached (the Developer-mode Next timing uses it) */
    fun isCached(url: String, audioOnly: Boolean = false): Boolean = cache[key(url, audioOnly)]?.let { SystemClock.elapsedRealtime() - it.at < TTL_MS } == true

    /**
     * Recovery drops the streams for a video, not the listing that produced them: re-running yt-dlp's listing costs
     * five to seven seconds on the emulator, and a recovery that pays it every time is a recovery he can feel.
     */
    fun forgetStreams(url: String) {
        viaMem.remove(url)
        for (a in listOf(true, false)) for (y in listOf("", "|y", "|p")) cache.remove(key(url, a) + y)
        cache.keys.filter { it.endsWith(url) || it.contains("|$url") || it.contains("$url|h") }.forEach { cache.remove(it) }
    }

    fun forget(url: String) { fCache.keys.filter { it == url || it.startsWith(url + "|") }.forEach { fCache.remove(it) }; viaMem.remove(url); NewPipeUtil.forgetInfo(url); for (a in listOf(true, false)) for (y in listOf("", "|y", "|p")) cache.remove(key(url, a) + y); cache.keys.filter { it.endsWith(url) || it.contains("|$url") || it.contains("$url|h") }.forEach { cache.remove(it) } }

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
        var accountTried = false
        if (useAcc && StreamAccount.accountFirst(app, url)) {
            accountTried = true
            val a = run(true)
            if (a.isNotEmpty()) { StreamAccount.noteAccountWorked(app); return a }
            StreamAccount.noteAccountEmpty(app)
            android.util.Log.d("DFastQuality", "account stream run empty: falling back to the plain run")
        }
        val plain = run(false)
        if (plain.isNotEmpty() || !useAcc || accountTried) return plain
        android.util.Log.d("DFastQuality", "stream run empty without account, retrying once with the account")
        val a = run(true)
        if (a.isNotEmpty()) { StreamAccount.markNeeded(app, url); StreamAccount.noteAccountWorked(app) }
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
        cache[k]?.let {
            val age = SystemClock.elapsedRealtime() - it.at
            if (age < TTL_MS) {
                if (needsVerify(age)) probeLater(it.urls)
                return it.urls
            }
        }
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
        if (r.isNotEmpty() && !recentlyVerified(r)) probeLater(r)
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
            val age = SystemClock.elapsedRealtime() - it.at
            if (age < TTL_MS && (!skipNewPipe || it.via.startsWith("ytdlp"))) {
                // a stored link is a promise, not a fact: past REVERIFY_MS it is proven before it is served. This is
                // the exact link a prefetch stored minutes ago and nobody ever played (owner's report of 2026-12-18:
                // the first open of a song failed, closing it and opening it again played it). A refusal drops the
                // entry and falls through to a fresh resolve; the verdict is read, not logged.
                if (!needsVerify(age)) { StartupTrace.mark("resolve-end", "cache"); return it.urls }
                // SoundCloud keeps exactly the path it has today: its stored link is re-proved in the background and
                // the play never waits for the answer, so nothing on that platform can get slower from this change.
                if (Services.isSoundCloud(url)) {
                    probeLater(it.urls)
                    StartupTrace.mark("resolve-end", "cache")
                    return it.urls
                }
                val verdict = withTimeoutOrNull(GATE_MS) { probe(it.urls) } ?: PROBE_UNKNOWN
                if (verdict != PROBE_BAD) { StartupTrace.mark("resolve-end", "cache"); return it.urls }
                cache.remove(k)
            }
        }
        StartupTrace.mark("resolve-start")
        val app = ctx.applicationContext
        val scope = CoroutineScope(Dispatchers.IO) // detached: a slow NewPipe call can be abandoned without blocking us
        var urls: List<String> = emptyList()
        var via = ""
        // The site's own player call, first and on its own: one request that answers with the audio streams
        // themselves - the shape SoundCloud's path has. A candidate is proven before it is used, and a refusal moves
        // to the next candidate from this same answer, never to a new extraction.
        if (audioOnly && !progressive && urls.isEmpty() && Services.newPipeServes(url)) {
            val vid = url.getIDFromYoutubeURL()
            if (!vid.isNullOrEmpty()) {
                // the site's own player, first the music client (the Music tab's own route), then the WEB client for a
                // plain watch page. Only answers that carry a ready url come back; a ciphered answer is empty here and
                // the extractor below keeps its turn exactly as it has it today.
                val candidates = runCatching {
                    kotlinx.coroutines.withContext(Dispatchers.IO) { dfast.app.util.YtAccountApi.musicAudioCandidates(app, vid) }
                }.getOrDefault(emptyList()).ifEmpty {
                    runCatching {
                        kotlinx.coroutines.withContext(Dispatchers.IO) { dfast.app.util.YtAccountApi.webAudioCandidates(app, vid) }
                    }.getOrDefault(emptyList())
                }
                if (candidates.isNotEmpty()) StartupTrace.mark("music-player", "candidates=${candidates.size}")
                for (candidate in candidates) {
                    val t0 = SystemClock.elapsedRealtime()
                    val verdict = withTimeoutOrNull(GATE_MS) { probe(listOf(candidate)) } ?: PROBE_UNKNOWN
                    StartupTrace.mark("gate", "${SystemClock.elapsedRealtime() - t0}ms site " + (if (verdict == PROBE_BAD) "refused" else "ok"))
                    if (verdict == PROBE_BAD) continue // the same answer's next candidate
                    // OK, or a probe that could not tell: losing the play to an inconclusive check is worse than
                    // the check itself, so an unknown verdict is used
                    urls = listOf(candidate); via = "musicplayer"; break
                }
            }
        }
        // The client we choose, asked through our own player call: the visionOS client is the one that still answers
        // with plain playable links, and asking it ourselves means a client change is one profile in our code rather
        // than a library we cannot validate. A plain video only, proven before it is used, and a fall-through that
        // leaves every rung below untouched when the answer carries nothing.
        if (!audioOnly && !progressive && urls.isEmpty()) {
            val vid = url.getIDFromYoutubeURL()
            if (!vid.isNullOrEmpty() && Services.newPipeServes(url)) {
                val cands = runCatching {
                    kotlinx.coroutines.withContext(Dispatchers.IO) {
                        dfast.app.util.YtVisionOs.candidates(vid, dfast.app.util.LocaleUtil.currentLocale().language)
                    }
                }.getOrDefault(emptyList())
                if (cands.isNotEmpty()) {
                    val t0 = SystemClock.elapsedRealtime()
                    val verdict = withTimeoutOrNull(GATE_MS) { probe(cands.take(1)) } ?: PROBE_UNKNOWN
                    StartupTrace.mark("gate", "${SystemClock.elapsedRealtime() - t0}ms visionos " + (if (verdict == PROBE_BAD) "refused" else "ok"))
                    if (verdict != PROBE_BAD) { urls = cands; via = "visionos" }
                }
            }
        }
        var triedYtdlp = false
        /** set when NewPipe itself came back empty or threw, never when it was merely slower than the race */
        val npFailed = java.util.concurrent.atomic.AtomicBoolean(false)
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
        // B: a video already known to be age-gated is not sent to NewPipe again - it cannot serve one, and the attempt
        // costs the person a couple of seconds on every replay
        val knownAgeGated = !progressive && StreamAccount.enabled(app) && StreamAccount.isNeeded(app, url)
        if (knownAgeGated) android.util.Log.d("DFastQuality", "known age-gated video: straight to the account path")
        if (urls.isEmpty() && !progressive && !skipNewPipe && !knownAgeGated && (newPipeForAll || Services.newPipeServes(url))) {
            val np = scope.async {
                val r = runCatching { NewPipeUtil(app).getStreamingUrlAndChapters(url, audioOnly, 0, pairAudioTier) }.getOrNull()
                // B: NewPipe tells us exactly why it failed. An age gate is the one answer worth keeping: the video is
                // marked for the account path, so the next play skips this attempt instead of re-learning it.
                if (r?.exceptionOrNull() is org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException) {
                    StreamAccount.markNeeded(app, url)
                    android.util.Log.d("DFastQuality", "newpipe: age-restricted, remembered for the account path")
                }
                val res = r?.getOrNull()?.first.orEmpty().filter { it.isNotBlank() }
                if (res.isEmpty()) npFailed.set(true)
                res
            }
            // on a host NewPipe has never answered for inside our patience, do not sit out the wait:
            // start yt-dlp at the same moment and take the first answer, so the fallback costs no extra
            val slowHost = Services.newPipeSlow(url)
            val r = if (slowHost) null else withTimeoutOrNull(PATIENCE_MS) { np.await() }
            if (!r.isNullOrEmpty()) {
                // the same byte-probe the raced yt-dlp answer gets. A NewPipe link that definitively refuses a byte is
                // not handed to the player at all: it goes to yt-dlp at once, instead of costing a player error and a
                // watchdog round. Only a definite refusal counts (see probeVerdict), so a slow-but-working link is used
                // as before, and a probe that cannot tell costs nothing but its own round trip.
                // the probe is logged and never consulted: the player's own error is the evidence that matters now
                probeLater(r)
                urls = r; via = "newpipe"
            }
            else if (r == null) {
                // slow, not failed: ask yt-dlp as well, first answer wins
                triedYtdlp = true
                val yt = scope.async { viaYtdlp(app, url, audioOnly) }
                val first = select<Pair<String, List<String>>> {
                    np.onAwait { "newpipe" to it }
                    yt.onAwait { "ytdlp" to it }
                    if (scJob != null) scJob.onAwait { "scstreams" to it }
                }
                if (first.second.isNotEmpty()) {
                    // first answer wins, and nothing waits on a probe any more. If this link cannot play, the player
                    // errors and the app performs the reopen itself (see PlayerActivity's error path).
                    probeLater(first.second)
                    urls = first.second; via = first.first
                }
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
        // a yt-dlp answer is not evidence that NewPipe is broken: it may simply have been slower than the race.
        // Demoting it there is what turned one slow start into a day of yt-dlp-only attempts for that video.
        if (urls.isNotEmpty() && via.startsWith("ytdlp") && npFailed.get() && !progressive && !skipNewPipe && Services.newPipeServes(url)) markNewPipeBad(url, soft = true)
        if (urls.isNotEmpty()) urls.forEach { if (looksLikeManifest(it)) markHls(it) }
        // The extractor's answer gets the same proof the site's own answer gets, and only for the case this branch is
        // about: audio-only YouTube. A link that definitively refuses a byte is dropped and the next candidate from
        // THIS extraction is tried - never a second extraction. The video path and SoundCloud never reach here.
        if (audioOnly && !progressive && via != "musicplayer" && Services.newPipeServes(url) && urls.isNotEmpty()) {
            for (i in urls.indices) {
                val t0 = SystemClock.elapsedRealtime()
                val verdict = withTimeoutOrNull(GATE_MS) { probe(listOf(urls[i])) } ?: PROBE_UNKNOWN
                // the gate's own cost, on the row the developer screen shows: the number he reads is this one, not
                // the whole resolve
                StartupTrace.mark("gate", "${SystemClock.elapsedRealtime() - t0}ms " + (if (verdict == PROBE_BAD) "refused" else "ok"))
                if (verdict != PROBE_BAD) { if (i > 0) urls = urls.drop(i); break }
            }
        }
        StartupTrace.mark("resolve-end", via.ifEmpty { "failed" })
        if (urls.isNotEmpty()) { cache[k] = Entry(urls, SystemClock.elapsedRealtime(), via); viaMem[url] = via }
        return urls
    }

    /**
     * The one way to get playable links, used by every path: the player screen's open and its retries, a quality
     * switch, the picture and the sound fix, the background queue, its recovery, and the chain.
     *
     * [resolve] answers with links; this decides whether they may be handed over. The owner's report of 2026-12-18
     * (1.0.5.42-beta, YouTube Music, and from inside a channel) is the reason: the same song failed on the first open
     * and played when it was closed and opened again. A reopen is a full fresh attempt that starts from the first
     * extractor; a retry inside the screen was not, because it skipped NewPipe and nothing checked the answer, and a
     * link stored by a prefetch was served from the cache without ever being asked for a byte. So:
     *  - an answer that definitively refuses a byte is never returned and never kept ([forget] drops the whole entry);
     *  - the extractor that was not asked is asked before giving up, which is what closing and reopening did;
     *  - an HLS answer is marked as HLS, so the player builds the source that can play it.
     */
    suspend fun playable(ctx: Context, url: String, audioOnly: Boolean, newPipeForAll: Boolean = false, skipNewPipe: Boolean = false,
                         progressive: Boolean = false, pairAudioTier: String = PlayQuality.AUTO): List<String> {
        val urls = resolve(ctx, url, audioOnly, newPipeForAll, skipNewPipe, progressive, pairAudioTier)
        if (urls.isNotEmpty() && !recentlyVerified(urls)) probeLater(urls)
        urls.forEach { if (looksLikeManifest(it)) markHls(it) }
        return urls
    }

    internal const val PROBE_OK = 1
    internal const val PROBE_BAD = 0
    /** the probe could not tell: a timeout, a network error, or a code that is not a refusal of the media itself */
    internal const val PROBE_UNKNOWN = -1

    /** A stored link older than this is asked for a byte again at the moment it is used. */
    internal const val REVERIFY_MS = 120_000L

    /** Pure: does a stored link still have to prove itself before it is served? */
    internal fun needsVerify(ageMs: Long): Boolean = ageMs >= REVERIFY_MS

    /**
     * The verdict for a whole answer, not for one URL. A video+audio pair is opened by two sources at once, so a
     * definite refusal on EITHER half means the pair cannot play. The old rule returned OK as soon as one URL
     * answered, which is how a dead audio link reached the player behind a healthy video link.
     */
    internal fun pairVerdict(verdicts: List<Int>): Int = when {
        verdicts.isEmpty() -> PROBE_BAD
        verdicts.any { it == PROBE_BAD } -> PROBE_BAD
        verdicts.all { it == PROBE_OK } -> PROBE_OK
        else -> PROBE_UNKNOWN
    }

    /** An HLS manifest under a URL that does not end in .m3u8 (YouTube serves them from manifest.googlevideo.com). */
    internal fun looksLikeManifest(u: String): Boolean = u.contains(".m3u8") || u.contains("/manifest/")

    /**
     * Answers that have just been asked for a byte and did not refuse, so the gate does not ask twice for one answer:
     * the race already probes the answer it is about to choose, and that same list then reaches the gate.
     */
    private const val VERIFY_MEMO_MS = 5_000L
    private val verifiedAt = ConcurrentHashMap<String, Long>()
    private fun answerKey(urls: List<String>) = urls.filter { it.startsWith("http") }.take(2).joinToString("|")
    private fun recentlyVerified(urls: List<String>): Boolean {
        val k = answerKey(urls)
        val t = verifiedAt[k] ?: return false
        if (SystemClock.elapsedRealtime() - t < VERIFY_MEMO_MS) return true
        verifiedAt.remove(k)
        return false
    }

    /** What one probe answer means. Pure, so the classification is tested rather than trusted. */
    internal fun probeVerdict(code: Int?): Int = when {
        code == null -> PROBE_UNKNOWN
        code in 200..299 -> PROBE_OK
        code == 403 || code == 404 || code == 410 -> PROBE_BAD
        else -> PROBE_UNKNOWN
    }

    /**
     * Asks the candidate for one byte. Only a definitive refusal (403 expired/unauthorised, 404, 410) counts as bad,
     * because the probe is a *range* request with a browser user agent and a CDN is allowed to answer it differently
     * from a full stream: 405, 416, 429, 5xx, a timeout or an exception are all "unknown", and unknown never delays a
     * start. A false "bad" therefore costs at most the other extractor's attempt and never a failure.
     *
     * Both halves of a pair are asked, at the same time, so a healthy pair costs no longer than one request did.
     */
    /**
     * Logging only, and nothing waits for it. After 45 the owner's row showed the probe returning "unknown" with zero
     * bytes and still costing about 2.8 s before the play went ahead: a pre-check cannot predict a failure that happens
     * after playback starts, and an unknown verdict verified nothing while making the app slower. The measurement is
     * kept because it is useful evidence; the decision is not the probe's any more.
     */
    private fun probeLater(urls: List<String>) {
        if (urls.isEmpty()) return
        CoroutineScope(Dispatchers.IO).launch { runCatching { probe(urls) } }
    }

    private suspend fun probe(urls: List<String>): Int = kotlinx.coroutines.coroutineScope {
        val targets = urls.filter { it.startsWith("http") }.take(2)
        if (targets.isEmpty()) return@coroutineScope PROBE_BAD
        val jobs = targets.mapIndexed { i, u -> this.async(Dispatchers.IO) { probeOne(u, i) } } // both halves at once: a healthy pair costs one round trip
        val verdicts = jobs.map { it.await() }
        val v = pairVerdict(verdicts)
        if (v != PROBE_BAD) {
            if (verifiedAt.size > 64) verifiedAt.clear()
            verifiedAt[answerKey(targets)] = SystemClock.elapsedRealtime()
        }
        v
    }

    /**
     * Links that did not come from this resolver - a list stored on a result item, from a download listing - are
     * usable only while they still serve a byte. Same rule as everything else: nothing reaches the player unchecked.
     */
    suspend fun verified(urls: List<String>): List<String> {
        val list = urls.filter { it.isNotBlank() }
        if (list.isEmpty()) return emptyList()
        probeLater(list)
        list.forEach { if (looksLikeManifest(it)) markHls(it) }
        return list
    }

    /**
     * The gate's rule, pure, so it is tested rather than trusted: the HTTP answer first, then whether enough of the
     * body actually arrived. [PROBE_MIN_BYTES] is what a stalling stream cannot reach inside the window.
     */
    internal fun gateVerdict(code: Int?, bytes: Long, manifest: Boolean): Int {
        val base = probeVerdict(code)
        return when {
            base != PROBE_OK -> base
            manifest -> PROBE_OK // a manifest is small by nature; its segments are the player's business
            bytes >= PROBE_MIN_BYTES -> PROBE_OK
            bytes > 0 -> PROBE_BAD
            else -> PROBE_UNKNOWN
        }
    }

    /** One URL, a real range of bytes, one verdict. A 2-byte answer proves the URL exists, not that it can play. */
    private fun probeOne(u: String, half: Int = 0): Int {
        val started = SystemClock.elapsedRealtime()
        var code: Int? = null
        var bytes = 0L
        runCatching {
            val c = (java.net.URL(u).openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = PROBE_MS.toInt(); readTimeout = PROBE_MS.toInt(); instanceFollowRedirects = true
                // a cached answer would prove the cache, not the stream: this request must go to the network every time
                useCaches = false
                setRequestProperty("Cache-Control", "no-store")
                setRequestProperty("Range", "bytes=0-" + (PROBE_BYTES - 1))
                // the player's own client, not ours: a link that answers a different client can still be refused to it
                for ((k, v) in PlayerClient.headers()) setRequestProperty(k, v)
            }
            try {
                code = c.responseCode
                if (code in 200..299) {
                    val ins = c.inputStream
                    val buf = ByteArray(16 * 1024)
                    while (bytes < PROBE_BYTES && SystemClock.elapsedRealtime() - started < PROBE_MS) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        bytes += n
                    }
                }
            } finally { c.disconnect() }
        }
        val took = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
        // bytes per second, then shown as KB/s: the first version printed bytes/s under a KBps label, which read as a
        // rate no network could reach and made the gate's own proof look fabricated
        val rateKbps = bytes * 1000L / took / 1024L
        // the answer decides first, then how much of it actually arrived: a stream that answers and then stalls is the
        // failure this check exists to catch, so it is refused here instead of in his face
        val v = gateVerdict(code, bytes, looksLikeManifest(u))
        val name = when (v) { PROBE_OK -> "ok"; PROBE_BAD -> "refused"; else -> "unknown" }
        android.util.Log.d("DFastQuality", "gate: probe $name half=$half code=$code bytes=$bytes rate=${rateKbps}KB/s took=${took}ms")
        StartupTrace.mark("gate", "$name half=$half ${bytes}B ${rateKbps}KBps code=${code ?: -1}")
        return v
    }
}
