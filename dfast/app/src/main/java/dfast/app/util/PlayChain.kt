package dfast.app.util

import android.content.Context
import androidx.media3.common.Player
import dfast.app.services.PlaybackService
import dfast.app.ui.play.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The related chain, owned by the process and not by the player screen. The screen publishes what it is playing
 * (song, playlist, related pool, shuffle, mode); when the screen is closed the media card keeps walking the same chain
 * from this snapshot. It only applies while the service still plays exactly the published song (same media id) and holds
 * a single song: any other source (the background queue, the Music tab, another song) is left to the old behaviour.
 */
object PlayChain {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    @Volatile private var app: Context? = null
    @Volatile private var mediaId = ""
    @Volatile private var cur: MediaRef? = null
    @Volatile private var queue: List<MediaRef> = emptyList()
    @Volatile private var pool: List<MediaRef> = emptyList()
    @Volatile private var audio = false
    @Volatile private var source = PlaySource.SONGS
    @Volatile private var plContext = false
    private var nativePlaylist: NativePlaylistNext.Playlist? = null
    private var autoplayIds = hashSetOf<String>()
    private var mixPage: NativePlaylistNext.Result.Page? = null
    private var nativePreview: Pair<String, NativePlaylistNext.Result>? = null
    private var nativeFailure: Pair<String, Int>? = null
    private var nativeTicket: Pair<Int, String>? = null

    // Only the actual end and the separate Autoplay lane use the native provider. Middle-of-list Next is unchanged.
    private fun nativeMode(base: MediaRef): Boolean {
        val spec = nativePlaylist ?: return false
        if (base.url in autoplayIds) return source == PlaySource.AUTOPLAY
        val inPlaylist = source == PlaySource.PLAYLIST || (plContext && queue.size == 1 && source == PlaySource.defaultFor(audio))
        return inPlaylist && !shuffle && spec.id.isNotEmpty() && queue.indexOfFirst { it.url == base.url }.let { it >= 0 && it == queue.lastIndex }
    }

    fun atNativeTail(p: Player?): Boolean = owns(p) && cur?.let(::nativeMode) == true
    fun nativeLoading(p: Player?): Boolean = atNativeTail(p) && nativeTicket?.second == cur?.url
    fun nativeFailureFor(p: Player?): Int? = if (atNativeTail(p)) nativeFailure?.takeIf { it.first == cur?.url }?.second else null

    fun autoplayUpcoming(url: String): List<MediaRef> {
        if (nativePlaylist?.music != true || cur?.url != url || url !in autoplayIds || source != PlaySource.AUTOPLAY) return emptyList()
        val rows = mixPage?.rows.orEmpty()
        val index = rows.indexOfFirst { it.url == url }
        return if (index >= 0) rows.drop(index + 1).take(5) else emptyList()
    }

    private suspend fun nativeResult(base: MediaRef): NativePlaylistNext.Result {
        val spec = nativePlaylist ?: return NativePlaylistNext.Result.Unavailable
        nativePreview?.takeIf { it.first == base.url }?.let { return it.second }
        val inAutoplay = base.url in autoplayIds
        val index = queue.indexOfFirst { it.url == base.url }
        val installedPage = mixPage
        val next = withTimeoutOrNull(13_000) {
            withContext(Dispatchers.IO) {
                if (!inAutoplay) {
                    NativePlaylistNext.fetch(spec, UrlIds.of(base.url), index)
                } else if (!spec.music) {
                    NativePlaylistNext.followWeb(UrlIds.of(base.url))
                } else {
                    val page = installedPage ?: return@withContext NativePlaylistNext.Result.Unavailable
                    val i = page.rows.indexOfFirst { it.url == base.url }
                    if (i < 0) return@withContext NativePlaylistNext.Result.Unavailable
                    if (i < page.rows.lastIndex) page.copy(rows = page.rows.drop(i + 1))
                    else if (page.continuation.isNotBlank()) NativePlaylistNext.followMusic(page.continuation)
                    else NativePlaylistNext.Result.Empty
                }
            }
        } ?: NativePlaylistNext.Result.Unavailable
        if (nativePlaylist == spec && cur?.url == base.url && next is NativePlaylistNext.Result.Page) nativePreview = base.url to next
        return next
    }

    private fun nativeCandidate(base: MediaRef, result: NativePlaylistNext.Result): MediaRef? =
        (result as? NativePlaylistNext.Result.Page)?.rows?.firstOrNull { it.url != base.url }

    private fun nativeProblem(ctx: Context, result: NativePlaylistNext.Result) {
        val msg = when (result) {
            NativePlaylistNext.Result.Empty -> dfast.app.R.string.o_autoplay_empty
            NativePlaylistNext.Result.MorePlaylist -> dfast.app.R.string.o_playlist_more_unloaded
            else -> dfast.app.R.string.o_autoplay_retry
        }
        cur?.url?.let { nativeFailure = it to msg }
        android.widget.Toast.makeText(ctx, ctx.getString(msg), android.widget.Toast.LENGTH_SHORT).show()
    }

    suspend fun previewNative(p: Player?, feedback: Boolean): MediaRef? {
        if (!atNativeTail(p)) return null
        val base = cur ?: return null
        val result = nativeResult(base)
        if (cur != base || !atNativeTail(p)) return null
        return nativeCandidate(base, result).also { if (feedback && it == null) app?.let { nativeProblem(it, result) } }
    }

    /** The service sent no queue and the app's own chain has nothing either: the player says so instead of going quiet. */
    fun reportTailUnavailable() {
        val url = cur?.url ?: return
        nativeFailure = url to dfast.app.R.string.o_autoplay_retry
        app?.let { android.widget.Toast.makeText(it, it.getString(dfast.app.R.string.o_autoplay_retry), android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun clearNative() { nativePlaylist = null; autoplayIds.clear(); mixPage = null; nativePreview = null; nativeFailure = null; nativeTicket = null }

    private val shuffle: Boolean get() = PlayState.shuffleOn() // one shared state, never a copy held by a screen

    fun publish(ctx: Context, playing: String, ref: MediaRef, q: List<MediaRef>, relatedPool: List<MediaRef>, audioOnly: Boolean, shuffleOn: Boolean, src: String = PlaySource.defaultFor(audioOnly), playlistContext: Boolean = false) {
        app = ctx.applicationContext; mediaId = playing; cur = ref; queue = q; pool = relatedPool; audio = audioOnly; source = src; plContext = playlistContext
    }

    /** the session snapshot a screen opened from the media card or the mini player must start with, so the mode and the list in use survive the screen closing */
    fun setNativePlaylist(playlist: NativePlaylistNext.Playlist?) {
        if (playlist != nativePlaylist) { clearNative(); nativePlaylist = playlist }
    }

    fun sourceNow() = source
    fun playlistContextNow() = plContext
    fun audioNow() = audio
    fun clear() { mediaId = ""; cur = null; queue = emptyList(); pool = emptyList(); clearNative() }

    /** true when the snapshot describes exactly what the service is playing now */
    fun owns(p: Player?): Boolean {
        val c = cur ?: return false
        val item = p?.currentMediaItem ?: return false
        return app != null && mediaId.isNotEmpty() && item.mediaId == mediaId && c.url.startsWith("http") && p.mediaItemCount <= 1
    }

    fun next(p: Player?): Boolean {
        if (!owns(p)) return false
        go(true); return true
    }
    fun prev(p: Player?): Boolean {
        if (!owns(p)) return false
        val c = cur ?: return false
        val back = PlayerActivity.history.canBack() || queue.indexOfFirst { it.url == c.url } > 0
        if (!back) return false
        go(false); return true
    }

    /**
     * End of a song with no player screen in front (screen closed, app in background, phone locked): continue the chain the way
     * a music app does. Same rules as the screen: switch on, repeat off, not idle past the limit. Returns true when it took over.
     */
    fun onSongEnded(p: Player?): Boolean {
        val ctx = app ?: return false
        if (PlayNavHook.screenFront || !owns(p) || p?.repeatMode != Player.REPEAT_MODE_OFF) return false
        val on = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("autoplay_next", true)
        // background: no limit by default (the user's choice); Settings > Player can set one, counted from the last touch
        val limitMin = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx).getString("bg_autoplay_limit", "0")?.toLongOrNull() ?: 0L
        val ok = if (limitMin <= 0L) on else AutoplayPick.allowed(on, false, System.currentTimeMillis(), AutoplayState.lastTouchMs, limitMin * 60_000L)
        if (!ok) return false
        go(true); return true
    }

    @Volatile private var warming = ""

    /** songs whose stream could not be resolved: the pick is deterministic, so without this memory every Next picked the same unplayable song again and the player seemed stuck */
    private val failed: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    fun markFailed(url: String) { if (failed.size > 200) failed.clear(); failed.add(url) }
    fun isFailed(url: String) = url in failed

    /** Songs prepared ahead (links and picks), on every network. Only the NEXT one also gets its first bytes loaded. The pick for a song further on is made with the autoplay memory as it will be once the songs in between have played ([AutoplayState.after]), so it is the pick the live algorithm makes then. */
    const val AHEAD = 3
    fun aheadFor(@Suppress("UNUSED_PARAMETER") metered: Boolean) = AHEAD

    /** While the song plays: keep the next [AHEAD] songs picked and their streams resolved, so Next (even tapped repeatedly) only has to switch. Safe to call often. */
    fun warm() {
        // video with the screen in front: nothing is prepared ahead (it would compete with the picture and costs data). Once the screen is left (background playback) it is prepared like audio
        if (!audio && PlayNavHook.screenFront) return
        val c = cur ?: return
        if (nativeMode(c) || warming == c.url) return
        warming = c.url
        scope.launch { try { rollAhead(c, shuffle) } finally { if (warming == c.url) warming = "" } }
    }

    /** Walks the chain from [from]: an entry already stored is skipped (re-resolved when it is getting old), a missing one is picked from the previous song's Related and resolved. Stops at a repeat or a failure. */
    suspend fun rollAhead(from: MediaRef, sh: Boolean) {
        val ctx = app ?: return
        var x = from
        val seen = hashSetOf(from.url)
        var mem = AutoplayState.memNow()
        for (i in 0 until AHEAD) {
            if (nativeMode(x)) return
            val stamp = NextPrefetch.stampOf(mem)
            val have = NextPrefetch.take(x.url, sh, stamp)
            val n: MediaRef
            if (have != null) {
                n = have
                if (!seen.add(n.url)) return
                if (NextPrefetch.ageMs(x.url) < NextPrefetch.REFRESH_MS) { mem = AutoplayState.after(mem, n.url, n.author, n.title); x = n; continue }
                StreamResolver.forget(n.url) // the link is getting old (they last about 25 minutes): resolve it again while the screen still has time
            } else {
                // the first step is the live pick; further steps are made with the memory as it will be after the songs in between
                n = (if (i == 0) pickNext(x) else pickNext(x, mem, durOf(x))) ?: return
                if (!seen.add(n.url)) return
            }
            val urls = withContext(Dispatchers.IO) { runCatching { StreamResolver.playable(ctx, n.url, false, false) }.getOrDefault(emptyList()) }
            if (urls.none { it.isNotBlank() }) return
            NextPrefetch.store(x.url, n, sh, stamp)
            // A/B (2026-12-09): the warm is off while the stall count is measured - see StreamWarm.WARM_NEXT
            if (i == 0 && StreamWarm.WARM_NEXT) StreamWarm.warm(ctx, urls) // first bytes of the next song only; the ones after it are links only
            mem = AutoplayState.after(mem, n.url, n.author, n.title)
            x = n
        }
    }

    /** lengths the picks saw (seconds), so a song further ahead is picked with the same length context the live pick will have */
    private val durMemo = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun durOf(c: MediaRef): Long = durMemo[c.url] ?: AutoplayPick.parseDuration(c.duration).coerceAtLeast(0L)

    /** the prepared pick for [base]: made under the live memory, or (a quick second tap while the first switch is still on its way) under the memory after the song that tap is heading to */
    private fun prepared(base: MediaRef, forward: Boolean): MediaRef? {
        if (!forward) return null
        return NextPrefetch.take(base.url, shuffle)
            ?: NextPrefetch.take(base.url, shuffle, NextPrefetch.stampOf(AutoplayState.after(AutoplayState.memNow(), base.url, base.author, base.title)))
    }

    /**
     * Next / Previous. The latest tap wins: this one supersedes any navigation still resolving, and starts from the song the last tap
     * was heading to. The song that plays keeps playing until the new one is resolved; then the switch is one call (its first bytes are
     * already in the disk cache when it was prepared ahead).
     */
    private fun go(forward: Boolean) {
        val base = NavGate.pending ?: cur ?: return
        val atNativeTail = forward && nativeMode(base)
        if (atNativeTail && nativeTicket?.second == base.url) return
        val t = NavGate.begin()
        val t0 = android.os.SystemClock.elapsedRealtime()
        if (atNativeTail) {
            // Media3 can deliver READY-with-end-hold and ENDED for one item before the coroutine starts.
            nativeTicket = t to base.url
            nativeFailure = null
        }
        scope.launch {
            try {
                val ctx = app ?: return@launch
                val pickPrepared = forward && (isQueueNext(base) || prepared(base, true) != null)
                if (atNativeTail) TailDebug.d("handoff begin music=${nativePlaylist?.music == true}")
                val answer = if (atNativeTail) nativeResult(base) else null
                if (answer != null) TailDebug.d("metadata=${answer.javaClass.simpleName}")
                if (!NavGate.isLatest(t)) return@launch
                // The service did not hand us its Autoplay queue for this song: keep the playlist going on the app's own
                // Related chain, exactly as an ordinary Next does, and never label that Autoplay. The message is only for
                // the case where nothing at all can be played.
                val fellBack = answer == NativePlaylistNext.Result.Unavailable
                if (fellBack) TailDebug.d("fallback=related")
                val native = if (fellBack) null else answer
                var target: MediaRef? = if (native == null) pickFor(base, forward) else nativeCandidate(base, native)
                val linkCached = target?.let { StreamResolver.isCached(it.url) } == true
                var urls = target?.let {
                    if (native == null) resolveUrls(ctx, it.url)
                    else withTimeoutOrNull(45_000) { resolveUrls(ctx, it.url, audio = audio) }.orEmpty().also { urls ->
                        TailDebug.d("stream=${if (urls.isEmpty()) "unavailable" else "ready"}")
                    }
                }.orEmpty()
                if (native != null && (target == null || urls.isEmpty())) {
                    if (target != null) nativePreview = null
                    NavGate.settle(t)
                    if (NavGate.isLatest(t)) nativeProblem(ctx, if (target == null) native else NativePlaylistNext.Result.Unavailable)
                    return@launch
                }
                if (target != null && urls.isEmpty() && forward) { // one retry with a fresh resolve, then the picks after it (up to 3 songs are skipped, each remembered as unplayable)
                    StreamResolver.forget(target.url)
                    urls = resolveUrls(ctx, target.url)
                    var skips = 0
                    while (urls.isEmpty() && target != null && skips < 3) {
                        val skipped = target; markFailed(skipped.url); skips++
                        target = pickNext(skipped); urls = target?.let { resolveUrls(ctx, it.url) }.orEmpty()
                    }
                }
                if (target == null || urls.isEmpty()) {
                    target?.let { markFailed(it.url) }
                    NavGate.settle(t)
                    // nothing to play at all: say what happened on the player. A silent stop reads as a freeze.
                    if (NavGate.isLatest(t)) {
                        if (fellBack) nativeProblem(ctx, NativePlaylistNext.Result.Unavailable)
                        else withContext(Dispatchers.Main) { android.widget.Toast.makeText(ctx, ctx.getString(dfast.app.R.string.o_no_related), android.widget.Toast.LENGTH_SHORT).show() }
                    }
                    return@launch
                }
                if (!NavGate.isLatest(t)) return@launch // a later tap took over
                NavGate.pending = target
                if (forward) PlayerActivity.history.push(base)
                val tt = target.copy(audio = audio)
                if (native is NativePlaylistNext.Result.Page) {
                    val previous = mixPage
                    mixPage = native.copy(rows = (previous?.rows.orEmpty() + native.rows).distinctBy { it.url }.takeLast(500))
                    autoplayIds.add(tt.url)
                    nativePreview = null
                }
                val fromAutoplay = native != null || (!forward && nativePlaylist != null && tt.url in autoplayIds)
                if (fromAutoplay) source = PlaySource.AUTOPLAY
                else if (source == PlaySource.AUTOPLAY || (!forward && base.url in autoplayIds && queue.any { it.url == tt.url }))
                    source = if (queue.any { it.url == tt.url }) PlaySource.PLAYLIST else PlaySource.defaultFor(audio)
                cur = tt; mediaId = tt.url; pool = emptyList()
                PlaybackService.playStream(ctx, urls, tt.title, tt.author, tt.thumb, tt.url, viewer = true, autoplay = fromAutoplay)
                // Developer mode: how long this Next took to reach the switch, and what was ready
                if (androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("developer_mode", false))
                    android.widget.Toast.makeText(ctx, "Next: ${android.os.SystemClock.elapsedRealtime() - t0} ms | pick: ${if (pickPrepared) "prepared" else "live"} | link: ${if (linkCached) "cache" else "network"} | prep ahead: ${if (audio || !PlayNavHook.screenFront) "on" else "off (video on screen)"}", android.widget.Toast.LENGTH_SHORT).show()
                // the autoplay memory follows every switch, exactly as the player screen records a song it opens; without it A->B->C from the notification forgot B and bounced back to it
                AutoplayState.played(tt.url); AutoplayState.playedMeta(tt.author, tt.title)
                NavGate.settle(t)
                warm() // refill the window at once (screen or not), so the songs ahead stay ready while he keeps tapping Next
            } catch (e: kotlinx.coroutines.CancellationException) { NavGate.settle(t); throw e
            } catch (e: Exception) {
                NavGate.settle(t)
                if (forward && NavGate.isLatest(t) && nativeMode(base)) {
                    TailDebug.d("handoff failed type=${e.javaClass.simpleName}")
                    app?.let { nativeProblem(it, NativePlaylistNext.Result.Unavailable) }
                }
            } finally {
                if (nativeTicket?.first == t) nativeTicket = null
            }
        }
    }

    private suspend fun resolveUrls(ctx: Context, url: String, audio: Boolean = false): List<String> =
        try { StreamResolver.playable(ctx, url, audio, false).filter { it.isNotBlank() } }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { emptyList() }

    private suspend fun pickFor(base: MediaRef, forward: Boolean): MediaRef? =
        if (forward) (if (isQueueNext(base)) pickNext(base) else (prepared(base, true) ?: pickNext(base)))
        else (if (PlayerActivity.history.canBack()) PlayerActivity.history.pop() else if (PlaySource.usesQueue(plContext, source)) queue.getOrNull(queue.indexOfFirst { it.url == base.url } - 1) else null)

    private fun isQueueNext(base: MediaRef) = queue.indexOfFirst { it.url == base.url } >= 0 && queue.size > 1 && PlaySource.usesQueue(plContext, source)

    private val retried = hashSetOf<String>()

    /** A playback error with no screen in front: one retry of the same song with a fresh link, then on to the next song. false = not ours. */
    fun recover(p: Player?): Boolean {
        if (PlayNavHook.screenFront || !owns(p)) return false
        val c = cur ?: return false
        val ctx = app ?: return false
        val pos = (p?.currentPosition ?: 0L).coerceAtLeast(0L)
        scope.launch {
            if (retried.add(c.url)) {
                StreamResolver.forget(c.url)
                val urls = withContext(Dispatchers.IO) { runCatching { StreamResolver.playable(ctx, c.url, false, false, skipNewPipe = true) }.getOrDefault(emptyList()) }.filter { it.isNotBlank() }
                    .ifEmpty { resolveUrls(ctx, c.url) }
                if (urls.isNotEmpty()) { PlaybackService.playStream(ctx, urls, c.title, c.author, c.thumb, c.url, viewer = true, startMs = pos); return@launch }
            }
            if (retried.size > 50) retried.clear()
            go(true)
        }
        return true
    }

    /** a Next/Previous is still working: the service must not shut down meanwhile */
    fun navigating() = NavGate.active()

    private suspend fun pickNext(c: MediaRef, mem: AutoplayState.Mem? = null, durSec: Long? = null): MediaRef? {
        val idx = queue.indexOfFirst { it.url == c.url }
        if (idx >= 0 && queue.size > 1) return if (shuffle) queue.filter { it.url != c.url }.randomOrNull() else queue.getOrNull(idx + 1)
        // the candidates come from the list of the chip in use (what the screen shows): Music radio, YouTube sidebar or same channel; the old list only when that one is empty
        val fsrc = PlaySource.feedSource(source, audio)
        val relatedAll: List<AutoCand> = withTimeoutOrNull(9000) {
            withContext(Dispatchers.IO) {
                // the provider decides where candidates come from per source: YouTube radio for a video id,
                // the item's own related list from SoundCloud for anything else
                val vid = UrlIds.of(c.url)
                runCatching { RelatedCandidates.fetch(c.url, fsrc, c.author) }.getOrNull()
                    ?: if (vid.isEmpty()) emptyList() else runCatching { YtRelated.fetch(vid) }.getOrDefault(emptyList())
            }
        }.orEmpty()
        val related = relatedAll.filter { it.url !in failed }
        val local = pool.map { AutoCand(it.url, it.title, it.author, it.thumb, AutoplayPick.parseDuration(it.duration), false) }.filter { it.url !in failed }
        val dur = durSec ?: (PlaybackService.player?.duration ?: 0L).let { if (it > 0) it / 1000 else 0L }
        val pick = AutoplayPick.pick(related, local, c.url, mem?.recent ?: AutoplayState.recent(), AutoplayPick.Ctx(c.title, c.author, dur),
            AutoplayPick.Opts(music = audio || c.author.endsWith("- Topic"), recentAuthors = mem?.authors ?: AutoplayState.recentAuthors(),
                recentTitles = mem?.titles ?: AutoplayState.recentTitles(), shuffle = shuffle))
        if (pick != null) { if (pick.durationSec > 0) durMemo[pick.url] = pick.durationSec; return MediaRef(pick.url, pick.title, pick.author, pick.thumb, "") }
        // every candidate was filtered out (all played lately): look in YouTube's other lists for this song, then take the one played longest ago, never one of the last two (no A -> B -> A loop)
        val recent = mem?.recent ?: AutoplayState.recent()
        broaden(c.url, c.title, c.author, dur, audio, shuffle, fsrc, recent, mem?.authors, mem?.titles)?.let { return it }
        val all = pool.map { MediaRef(it.url, it.title, it.author, it.thumb, "") } + queue + related.map { MediaRef(it.url, it.title, it.author, it.thumb, "") }
        return AutoplayPick.lastResort(all.filter { it.url !in failed }, c.url, recent) { it.url }
    }

    /** the same pick over the OTHER feed lists of this song (Music radio, YouTube sidebar, same channel), used only when the list in use gave nothing; blocking network, call off the main thread */
    suspend fun broaden(url: String, title: String, author: String, durSec: Long, music: Boolean, sh: Boolean, used: String, recent: List<String>, authors: List<String>?, titles: List<String>?): MediaRef? {
        // the same provider the candidate fetch uses: a YouTube id asks YouTube's other lists, anything else asks the
        // service the item came from, so no source gets a shorter fallback than another
        for (src in listOf(PlaySource.SONGS, PlaySource.MIXES, PlaySource.SAME)) {
            if (src == used) continue
            val l = withTimeoutOrNull(9000) { withContext(Dispatchers.IO) { runCatching { RelatedCandidates.fetch(url, src, author) }.getOrNull() } }.orEmpty().filter { it.url !in failed }
            val p = AutoplayPick.pick(l, emptyList(), url, recent, AutoplayPick.Ctx(title, author, durSec),
                AutoplayPick.Opts(music = music || author.endsWith("- Topic"), recentAuthors = authors ?: AutoplayState.recentAuthors(), recentTitles = titles ?: AutoplayState.recentTitles(), shuffle = sh)) ?: continue
            return MediaRef(p.url, p.title, p.author, p.thumb, "")
        }
        return null
    }
}
