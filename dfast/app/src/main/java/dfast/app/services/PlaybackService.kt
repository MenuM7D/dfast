package dfast.app.services

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dfast.app.util.VideoPlayerUtil

/** Background audio playback with a system media notification. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    /**
     * The system card, lock screen and headset buttons talk to the session player. This wrapper sends next/previous to the
     * related chain only while the screen owns a single song (PlayNavHook.takes); in every other case each call goes straight
     * to the real player, exactly as before.
     */
    private fun chainPlayer(p: Player): Player = object : androidx.media3.common.ForwardingPlayer(p) {
        private fun chain() = dfast.app.util.PlayNavHook.takes(p)
        override fun seekToNext() { if (!dfast.app.util.PlayNavHook.next(p)) super.seekToNext() }
        override fun seekToNextMediaItem() { if (!dfast.app.util.PlayNavHook.next(p)) super.seekToNextMediaItem() }
        override fun seekToPrevious() { if (!dfast.app.util.PlayNavHook.prev(p)) super.seekToPrevious() }
        override fun seekToPreviousMediaItem() { if (!dfast.app.util.PlayNavHook.prev(p)) super.seekToPreviousMediaItem() }
        override fun hasNextMediaItem(): Boolean = chain() || super.hasNextMediaItem()
        override fun hasPreviousMediaItem(): Boolean = chain() || super.hasPreviousMediaItem()
        override fun getAvailableCommands(): Player.Commands {
            val b = super.getAvailableCommands().buildUpon()
            if (chain()) b.addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            return b.build()
        }
        override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
    }

    override fun onCreate() {
        super.onCreate()
        val tService = android.os.SystemClock.elapsedRealtime()
        dfast.app.util.PlayTrace.mark("service-start", tService)
        val p = VideoPlayerUtil.buildPlayer(this)
        dfast.app.util.PlayTrace.mark("player-built", android.os.SystemClock.elapsedRealtime() - tService)
        p.setAudioAttributes(
            androidx.media3.common.AudioAttributes.Builder()
                .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true
        )
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // tap to first sound, recorded only: the tap time is already noted where the person taps, so this is
                // one subtraction at the moment sound begins - no state, no behaviour, nothing about the start moves
                if (isPlaying) {
                    val tapped = dfast.app.util.PlayTrace.tapAt()
                    if (tapped > 0) dfast.app.util.StartupTrace.mark("first-sound", "${android.os.SystemClock.elapsedRealtime() - tapped}ms")
                }
                // screen closed, related chain owns the song: get the next one ready now
                if (isPlaying && !dfast.app.util.PlayNavHook.screenFront && dfast.app.util.PlayChain.owns(p)) dfast.app.util.PlayChain.warm()
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && !p.hasNextMediaItem()) dfast.app.util.PlayChain.onSongEnded(p)
            }
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // skip a broken track instead of leaving the notification stuck
                if (dfast.app.util.PlayQueue.isPending(p.currentMediaItem)) return
                if (dfast.app.util.PlayQueue.willRecover(p.currentMediaItem)) return
                if (p.hasNextMediaItem()) { p.seekToNextMediaItem(); p.prepare(); p.play() }
                else if (dfast.app.util.PlayChain.recover(p)) { /* retry once, then the next song */ }
                else android.widget.Toast.makeText(applicationContext, "Playback failed", android.widget.Toast.LENGTH_SHORT).show()
            }
        })
        player = p
        dfast.app.util.PlayQueue.stateListeners.add(cardRefresh)
        dfast.app.util.PlayQueue.attach(applicationContext, p)
        dfast.app.util.QueueStore.track(applicationContext, p)
        val open = android.app.PendingIntent.getActivity(
            this, 0, Intent(this, dfast.app.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
        val cbk = object : MediaSession.Callback {
            override fun onConnect(s: MediaSession, c: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(CMD_SHUFFLE).add(CMD_REPEAT).build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(s).setAvailableSessionCommands(cmds).build()
            }
            override fun onPlayerCommandRequest(s: MediaSession, c: MediaSession.ControllerInfo, playerCommand: Int): Int {
                // play pressed on the notification, the lock screen or a headset is the person's own hand, not the app
                // starting on its own: it lifts a stop, exactly like a tap inside the app
                // the direction is read from the command's own effect in the player listener below, never from
                // isPlaying here: while the track is buffering isPlaying is false, so a Pause pressed during loading
                // would have been read as a play
                return androidx.media3.session.SessionResult.RESULT_SUCCESS
            }
            override fun onCustomCommand(s: MediaSession, c: MediaSession.ControllerInfo, cmd: androidx.media3.session.SessionCommand, args: android.os.Bundle): com.google.common.util.concurrent.ListenableFuture<androidx.media3.session.SessionResult> {
                when (cmd.customAction) {
                    "dfast_shuffle" -> dfast.app.util.PlayState.setShuffle(!dfast.app.util.PlayState.shuffleOn())
                    "dfast_repeat" -> dfast.app.util.PlayState.setRepeat(dfast.app.util.PlayState.idxOf(p.repeatMode) + 1)
                }
                return com.google.common.util.concurrent.Futures.immediateFuture(androidx.media3.session.SessionResult(androidx.media3.session.SessionResult.RESULT_SUCCESS))
            }
        }
        session = MediaSession.Builder(this, chainPlayer(p)).setSessionActivity(open).setCallback(cbk).build()
        fun refreshButtons() {
            val sh = androidx.media3.session.CommandButton.Builder(if (p.shuffleModeEnabled) androidx.media3.session.CommandButton.ICON_SHUFFLE_ON else androidx.media3.session.CommandButton.ICON_SHUFFLE_OFF)
                .setSessionCommand(CMD_SHUFFLE).setDisplayName("Shuffle").build()
            val rp = androidx.media3.session.CommandButton.Builder(when (p.repeatMode) {
                Player.REPEAT_MODE_ONE -> androidx.media3.session.CommandButton.ICON_REPEAT_ONE
                Player.REPEAT_MODE_ALL -> androidx.media3.session.CommandButton.ICON_REPEAT_ALL
                else -> androidx.media3.session.CommandButton.ICON_REPEAT_OFF })
                .setSessionCommand(CMD_REPEAT).setDisplayName("Repeat").build()
            session?.setCustomLayout(com.google.common.collect.ImmutableList.of(sh, rp))
        }
        // Own media notification (see postCard). Media3's built-in notification manager is switched off below,
        // so one code path owns notification id 1001 and nothing can overwrite it with the placeholder.
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { postCard() }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { postCard() }
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) { postCard() }
            override fun onPlaybackStateChanged(playbackState: Int) { postCard() }
        })
        p.addListener(object : Player.Listener {
            // the person's own play/pause, from the notification, the lock screen or a headset: Media3 says the change
            // came from a user request, and the direction is the new state - play lifts the stop, pause sets it
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    if (playWhenReady) dfast.app.util.PlayGate.userPlayed(this@PlaybackService)
                    else dfast.app.util.PlayGate.userStopped(this@PlaybackService)
                }
            }
            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { refreshButtons() }
            override fun onRepeatModeChanged(repeatMode: Int) { refreshButtons() }
        })
        refreshButtons()
        // register the session with the service so the media card is posted without any controller attached
        session?.let { addSession(it) }
        setMediaNotificationProvider(
            androidx.media3.session.DefaultMediaNotificationProvider.Builder(this)
                .setChannelId("dfast_playback")
                .setChannelName(dfast.app.R.string.o_playback_channel)
                .build()
        )
        listeners.forEach { it() }
    }

    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        // intentionally empty: postCard() builds the notification
    }

    private var artUri: String? = null
    private var artBmp: android.graphics.Bitmap? = null

    private fun action(icon: Int, label: String, act: String, code: Int) = androidx.core.app.NotificationCompat.Action.Builder(
        icon, label, android.app.PendingIntent.getService(this, code, Intent(this, PlaybackService::class.java).setAction(act),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)).build()

    /** Posts the media notification (title, artist, artwork, previous / play-pause / next) from the player's own state. */
    private fun postCard() {
        runCatching {
            val p = player ?: return
            val s = session ?: return
            if (p.mediaItemCount == 0) return
            val md = p.mediaMetadata
            val art = md.artworkUri?.toString()
            if (art.isNullOrBlank() && artUri != null) { artUri = null; artBmp = null } // no stale picture from the previous song
            if (!art.isNullOrBlank() && art != artUri) {
                artUri = art; artBmp = null
                Thread { runCatching { com.squareup.picasso.Picasso.get().load(dfast.app.util.CoverStore.resolve(this, art)).resize(256, 256).centerCrop().get() }.getOrNull()?.let { bmp ->
                    android.os.Handler(android.os.Looper.getMainLooper()).post { if (artUri == art) { artBmp = bmp; postCard() } } } }.start()
            }
            val open = android.app.PendingIntent.getActivity(this, 0, Intent(this, dfast.app.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            val waiting = dfast.app.util.PlayQueue.starting && !p.isPlaying
            val playing = p.isPlaying || waiting || p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE
            val b = androidx.core.app.NotificationCompat.Builder(this, "dfast_playback")
                .setSmallIcon(dfast.app.R.drawable.ic_stat_music)
                .setContentTitle(dfast.app.util.CardText.oneLine(md.title) ?: getString(dfast.app.R.string.app_name))
                .setContentText(dfast.app.util.CardText.oneLine(dfast.app.util.ArtistText.clean(md.artist?.toString())))
                .setContentIntent(open).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
                .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(playing)
                .addAction(action(dfast.app.R.drawable.ic_mini_prev, "Previous", "dfast.prev", 1))
                .addAction(if (playing) action(dfast.app.R.drawable.ic_mini_pause, "Pause", "dfast.toggle", 2) else action(dfast.app.R.drawable.ic_mini_play, "Play", "dfast.toggle", 2))
                .addAction(action(dfast.app.R.drawable.ic_mini_next, "Next", "dfast.next", 3))
                .setStyle(androidx.media3.session.MediaStyleNotificationHelper.MediaStyle(s).setShowActionsInCompactView(0, 1, 2))
            artBmp?.let { b.setLargeIcon(it) }
            if (waiting) b.setProgress(0, 0, true) // loading: indeterminate bar on the card until sound starts
            val n = b.build()
            if (playing) {
                androidx.core.app.ServiceCompat.startForeground(this, 1001, n,
                    if (android.os.Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
            } else {
                // paused: keep the card but let the user swipe it away
                stopForeground(STOP_FOREGROUND_DETACH)
                androidx.core.app.NotificationManagerCompat.from(this).notify(1001, n)
            }
        }
    }

    /**
     * Android requires startForeground() within seconds of every startForegroundService(), and the system kills
     * the app when that window closes without one. postCard() cannot be trusted for it: a player that is not
     * playing (paused, or the next song has not started yet because its stream failed or is still preparing) keeps
     * its card as a plain notification and calls stopForeground(DETACH), which left the window open. So the
     * placeholder goes up first, every time, and the real card replaces it straight after.
     */
    private fun ensureForeground() {
        placeholderForeground()
        if ((player?.mediaItemCount ?: 0) > 0) {
            runCatching { postCard() }.onFailure { android.util.Log.w("DFastPlay", "card after foreground failed: $it") }
        }
        // if nothing starts playing (error, no focus), do not leave the service hanging. A start that is still in
        // flight is not "nothing": a stream that stalls never reaches ready and never errors either, so the player
        // screen's own retry (a fresh link at 25 s) is the only thing that can save it - and this check used to stop
        // the service under it at 20 s, leaving the screen dead at 0:00 with a play button that did nothing. The net
        // now re-checks twice (20 s, 40 s, 60 s) while a start is in flight, then applies the same rule as before.
        startNetGen++ // a newer start owns the net: checks armed by an older start must not judge this one
        armStartNet(0)
    }

    /**
     * The start net, bounded: two re-checks for a start that is still in flight, then the original decision.
     * A start the listener asked for is not "nothing is playing": an idle player with play still wanted is a
     * broken start that the player screen is reviving, so the net keeps the player alive (a bounded number of
     * re-checks) instead of releasing it under the screen and leaving a play button with nothing behind it.
     * Only a player nobody wants to hear - paused, stopped, or finished - is torn down.
     */
    private var startNetGen = 0
    private fun armStartNet(round: Int, gen: Int = startNetGen) {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (gen != startNetGen) return@postDelayed
            val p = player
            val inFlight = p != null && p.mediaItemCount > 0 && !p.isPlaying && p.playbackState != Player.STATE_ENDED
            if (inFlight && round < 2) { armStartNet(round + 1, gen); return@postDelayed }
            val wanted = p != null && p.mediaItemCount > 0 && p.playWhenReady && p.playbackState != Player.STATE_ENDED
            if (wanted && round < 8) { armStartNet(round + 1, gen); return@postDelayed }
            if ((p == null || p.playbackState == Player.STATE_IDLE) && !dfast.app.util.PlayChain.navigating()) {
                // says which decision tore the player down: a start the listener asked for must never reach here
                android.util.Log.d("DFastPlay", "start net: stopping (state=${p?.playbackState} pwr=${p?.playWhenReady} items=${p?.mediaItemCount} round=$round)")
                stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
            }
        }, 20000)
    }

    /** The smallest notification that satisfies startForeground() before anything is playing. */
    private fun placeholderForeground() {
        // Hardening (not a proven root cause): this used to swallow every failure silently, and a failed
        // startForeground leaves the 5-second window open - the app is then killed with a RemoteServiceException
        // and nothing in the app says why. Now the failure is recorded and the call is retried once.
        runCatching { startForegroundPlaceholder() }.onFailure { first ->
            android.util.Log.e("DFastPlay", "placeholder foreground failed: $first")
            runCatching { dfast.app.util.CrashRecorder.record(this, Thread.currentThread(), first) }
            runCatching { startForegroundPlaceholder() }.onFailure { second ->
                android.util.Log.e("DFastPlay", "placeholder foreground failed twice: $second")
            }
        }
    }

    private fun startForegroundPlaceholder() {
        // throws on failure on purpose: placeholderForeground() decides what to do with it
        val nm = androidx.core.app.NotificationManagerCompat.from(this)
            nm.createNotificationChannel(
                androidx.core.app.NotificationChannelCompat.Builder("dfast_playback", androidx.core.app.NotificationManagerCompat.IMPORTANCE_LOW)
                    .setName(getString(dfast.app.R.string.o_playback_channel)).build()
            )
            val n = androidx.core.app.NotificationCompat.Builder(this, "dfast_playback")
                .setSmallIcon(dfast.app.R.drawable.ic_stat_music)
                .setContentTitle(getString(dfast.app.R.string.app_name))
                .setOngoing(true).setSilent(true).build()
            androidx.core.app.ServiceCompat.startForeground(this, 1001, n,
                if (android.os.Build.VERSION.SDK_INT >= 29) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // ONE decision for every start: a person asking for sound lifts a stop, and nothing else does. This used to
        // clear the record for any start that was not the restore or the close, so a bubble refresh or a queue push
        // wiped "he stopped this" and the next automatic route played on its own (owner's report 2026-12-26).
        if (intent?.action == "dfast.quit") return quitNow()
        val route = routeOf(intent)
        if (route == dfast.app.util.PlayGate.Route.USER_PLAY) dfast.app.util.PlayGate.userPlayed(this)
        if (dfast.app.util.PlayGate.blocked(this, route)) return START_NOT_STICKY
        when (intent?.action) {
            // Hardening (not a proven root cause): the close (x) arrives as an action instead of a stopService from
            // outside, so the service is the one that stops itself - after it has put the foreground notification
            // up. A stopService that landed inside the 5-second window of a startForegroundService killed the app
            // with "did not then call Service.startForeground()".
            "dfast.prev" -> { if (dfast.app.util.PlayNavHook.prev(player)) return START_NOT_STICKY; player?.let { dfast.app.util.PlayQueue.previous(it) }; postCard(); return START_NOT_STICKY }
            "dfast.next" -> { if (dfast.app.util.PlayNavHook.next(player)) return START_NOT_STICKY; player?.seekToNextMediaItem(); postCard(); return START_NOT_STICKY }
            "dfast.toggle" -> {
                player?.let { dfast.app.util.PlayQueue.togglePlay(it) }
                // a pause is the person stopping the sound, so it must not be undone by a later restore
                if (player?.isPlaying != true) dfast.app.util.PlayGate.userStopped(this) else dfast.app.util.PlayGate.userPlayed(this)
                postCard(); return START_NOT_STICKY
            }
            "dfast.restore" -> {
                // put the saved queue back, paused. Nothing is prepared or resolved until the user presses play.
                val p = player
                val saved = if (p != null && p.mediaItemCount == 0) dfast.app.util.QueueStore.load(applicationContext) else null
                if (p != null && saved != null) {
                    dfast.app.util.PlayQueue.markRestored(saved.items[saved.index].mediaId, saved.positionMs)
                    p.shuffleModeEnabled = saved.shuffle
                    p.repeatMode = saved.repeat
                    dfast.app.util.PlayState.shuffle.set(saved.shuffle)
                    p.playWhenReady = false
                    p.setMediaItems(saved.items, saved.index, saved.positionMs)
                    dfast.app.util.PlayQueue.rotateToFront()
                    postCard()
                    dfast.app.util.PlayQueue.warmCurrent(applicationContext)
                } else if (p == null || p.mediaItemCount == 0) stopSelf()
                return START_NOT_STICKY
            }
        }
        ensureForeground()
        dfast.app.util.PlayQueue.suspended = false
        val queue = intent?.getStringArrayListExtra("q_uris")
        if (queue != null && queue.isNotEmpty()) {
            val titles = intent.getStringArrayListExtra("q_titles") ?: arrayListOf()
            val authors = intent.getStringArrayListExtra("q_authors") ?: arrayListOf()
            val arts = intent.getStringArrayListExtra("q_arts") ?: arrayListOf()
            val items = queue.mapIndexed { i, u ->
                MediaItem.Builder().setUri(Uri.parse(u)).apply { if (dfast.app.util.StreamResolver.isHls(u)) setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8) }.setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(titles.getOrNull(i).orEmpty())
                        .setArtist(authors.getOrNull(i).orEmpty())
                        .apply { arts.getOrNull(i)?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) } }
                        .build()
                ).build()
            }
            val cur = player
            if (items.size == 1 && cur != null && cur.mediaItemCount >= 2 && !intent.getBooleanExtra("q_shuffle", false)) {
                // opening one local song while a queue exists: it joins the queue as the current song, the rest stays
                val u = items[0].localConfiguration?.uri
                var at = (0 until cur.mediaItemCount).firstOrNull { cur.getMediaItemAt(it).localConfiguration?.uri == u } ?: -1
                if (at >= 0) cur.removeMediaItem(at) else at = (cur.currentMediaItemIndex + 1).coerceIn(0, cur.mediaItemCount)
                cur.addMediaItem(at, items[0]); cur.seekTo(at, 0L); cur.prepare(); cur.play()
                return super.onStartCommand(intent, flags, startId)
            }
            dfast.app.util.PlayState.shuffle.set(intent.getBooleanExtra("q_shuffle", false)) // a queue started from the app says shuffle or not: that is the shared state now
            player?.apply {
                shuffleModeEnabled = intent.getBooleanExtra("q_shuffle", false)
                setMediaItems(items, intent.getIntExtra("q_start", 0).coerceIn(0, items.size - 1), 0L)
                repeatMode = Player.REPEAT_MODE_ALL
                prepare()
                play()
            }
            return super.onStartCommand(intent, flags, startId)
        }
        val streams = intent?.getStringArrayListExtra("s_urls")
        if (streams != null && streams.isNotEmpty()) {
            val meta = MediaMetadata.Builder()
                .setTitle(intent.getStringExtra("title").orEmpty())
                .setArtist(intent.getStringExtra("author").orEmpty())
                .apply { intent.getStringExtra("art")?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) } }
                .build()
            val factory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dfast.app.util.VideoPlayerUtil.cacheFactory(this))
            val first = factory.createMediaSource(MediaItem.Builder().setMediaId(intent.getStringExtra("page").orEmpty().ifBlank { streams[0] }).setUri(Uri.parse(streams[0])).setMediaMetadata(meta).apply { if (dfast.app.util.StreamResolver.isHls(streams[0])) setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8) }.build())
            player?.let { p ->
                val exo = p as androidx.media3.exoplayer.ExoPlayer
                val src = if (streams.size >= 2) androidx.media3.exoplayer.source.MergingMediaSource(first, factory.createMediaSource(MediaItem.fromUri(Uri.parse(streams[1])))) else first
                val page = intent.getStringExtra("page").orEmpty()
                val startMs = intent.getLongExtra("s_start", 0L).coerceAtLeast(0L) // 0 = from the beginning, exactly as before
                val prevViewer = lastViewer
                if (intent.getBooleanExtra("viewer", false)) lastViewer = page
                // a song the user opened himself from outside the player screen (search, home, a list) starts its own session and replaces an old queue: without this the old queue (often saved offline songs) went on after it and YouTube's Related never took over
                val fresh = intent.getBooleanExtra("s_fresh", false)
                // background play (headphone) of another song: the song the player screen had opened (audio or video, alone in the player) is kept and goes to Next instead of being replaced
                val keep = intent.getBooleanExtra("s_keep", false)
                android.util.Log.d("DFastPlay", "stream open: items=${p.mediaItemCount} fresh=$fresh viewer=${intent.getBooleanExtra("viewer", false)}")
                if (!fresh && (p.mediaItemCount >= 2 || (p.mediaItemCount == 1 && p.currentMediaItem?.mediaId.orEmpty().let { it.isNotBlank() && (keep || (it != prevViewer && it != page)) }))) {
                    // a queue (or a single song somebody queued, not a video the player screen opened) exists: the opened video/song joins it as the current item and the rest stays (shuffle/repeat untouched)
                    val oldItem = p.currentMediaItem
                    var at = if (page.isBlank()) -1 else (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == page } ?: -1
                    if (at >= 0) exo.removeMediaItem(at) else at = (p.currentMediaItemIndex + 1).coerceIn(0, p.mediaItemCount)
                    exo.addMediaSource(at, src); exo.seekTo(at, startMs); exo.prepare(); exo.play()
                    if (keep && oldItem != null && oldItem.mediaId != page && oldItem.mediaId == prevViewer && oldItem.mediaId.startsWith("http") && !dfast.app.util.PlayQueue.isPending(oldItem)) {
                        // the kept song becomes a normal queue placeholder (audio, resolved when it is next up), not the screen's video stream whose link may expire
                        val oi = (0 until p.mediaItemCount).firstOrNull { it != at && p.getMediaItemAt(it).mediaId == oldItem.mediaId }
                        if (oi != null) exo.replaceMediaItem(oi, MediaItem.Builder().setMediaId(oldItem.mediaId).setUri(Uri.parse("${dfast.app.util.PlayQueue.PENDING}://item")).setMediaMetadata(oldItem.mediaMetadata).build())
                    }
                    return super.onStartCommand(intent, flags, startId)
                }
                dfast.app.util.PlayState.mirror() // the one shared shuffle / repeat state, not a reset
                if (streams.size >= 2) exo.setMediaSource(androidx.media3.exoplayer.source.MergingMediaSource(first, factory.createMediaSource(MediaItem.fromUri(Uri.parse(streams[1])))), startMs)
                else exo.setMediaSource(first, startMs)
                exo.prepare(); exo.play()
            }
            return super.onStartCommand(intent, flags, startId)
        }
        val uri = intent?.getStringExtra("uri")
        if (uri != null) {
            val title = intent.getStringExtra("title") ?: ""
            val art = intent.getStringExtra("art")
            player?.apply {
                setMediaItem(
                    MediaItem.Builder().setUri(Uri.parse(uri))
                        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).apply { if (!art.isNullOrBlank()) setArtworkUri(Uri.parse(art)) }.build()).build()
                )
                prepare()
                play()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    /** Which kind of start this is: the gate needs to know whether a person asked right now. */
    private fun routeOf(intent: Intent?): dfast.app.util.PlayGate.Route {
        // who asked, not what the intent carries: an automatic reopen carries the same stream extras a tap does
        return dfast.app.util.PlayGate.routeOf(intent?.action, intent?.getBooleanExtra(dfast.app.util.PlayGate.EXTRA_USER, false) == true)
    }

    /** The close (x): always honoured, never gated - it is the person telling the app to stop for good. */
    private fun quitNow(): Int {
        dfast.app.util.PlayGate.userStopped(this)
        player?.clearMediaItems()
        dfast.app.util.QueueStore.clear(this)
        player?.stop()
        placeholderForeground()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        player?.let { dfast.app.util.QueueStore.saveNow(applicationContext, it) }
        if (player?.playWhenReady != true) stopSelf()
    }

    private val cardRefresh: () -> Unit = { postCard() }

    override fun onDestroy() {
        dfast.app.util.PlayQueue.stateListeners.remove(cardRefresh)
        // keep the queue for the next launch (the close button clears it before stopping the service)
        player?.let { dfast.app.util.QueueStore.saveNow(applicationContext, it) }
        dfast.app.util.QueueStore.untrack()
        dfast.app.util.PlayChain.clear()
        session?.release()
        player?.release()
        session = null
        player = null
        listeners.forEach { it() }
        super.onDestroy()
    }

    companion object {
        private val CMD_SHUFFLE = androidx.media3.session.SessionCommand("dfast_shuffle", android.os.Bundle.EMPTY)
        private val CMD_REPEAT = androidx.media3.session.SessionCommand("dfast_repeat", android.os.Bundle.EMPTY)
        @Volatile var player: Player? = null
        val listeners = mutableListOf<() -> Unit>()

        fun play(context: Context, uri: String, title: String, art: String? = null, user: Boolean = true) {
            val i = Intent(context, PlaybackService::class.java).putExtra("uri", uri).putExtra("title", title).putExtra("art", art).putExtra(dfast.app.util.PlayGate.EXTRA_USER, user)
            androidx.core.content.ContextCompat.startForegroundService(context, i)
        }

        data class QueueItem(val uri: String, val title: String, val author: String, val art: String)

        fun playQueue(context: Context, items: List<QueueItem>, start: Int = 0, shuffle: Boolean = false, user: Boolean = true) {
            if (items.isEmpty()) return
            val i = Intent(context, PlaybackService::class.java)
                .putStringArrayListExtra("q_uris", ArrayList(items.map { it.uri }))
                .putStringArrayListExtra("q_titles", ArrayList(items.map { it.title }))
                .putStringArrayListExtra("q_authors", ArrayList(items.map { it.author }))
                .putStringArrayListExtra("q_arts", ArrayList(items.map { it.art }))
                .putExtra("q_start", start).putExtra("q_shuffle", shuffle).putExtra(dfast.app.util.PlayGate.EXTRA_USER, user)
            androidx.core.content.ContextCompat.startForegroundService(context, i)
        }

        /** The song the player screen itself opened last. Alone in the player it is replaced by the next one; next to a real queue it is kept. */
        @Volatile var lastViewer: String = ""

        fun playStream(context: Context, urls: List<String>, title: String, author: String, art: String, page: String = "", viewer: Boolean = false, startMs: Long = 0L, fresh: Boolean = false, keep: Boolean = false, user: Boolean = true) {
            if (urls.isEmpty()) return
            val i = Intent(context, PlaybackService::class.java)
                .putStringArrayListExtra("s_urls", ArrayList(urls)).putExtra("viewer", viewer).putExtra("title", title).putExtra("author", author).putExtra("art", art).putExtra("page", page).putExtra("s_start", startMs).putExtra("s_fresh", fresh).putExtra("s_keep", keep).putExtra(dfast.app.util.PlayGate.EXTRA_USER, user)
            androidx.core.content.ContextCompat.startForegroundService(context, i)
        }

        /** Starts the service just to put the saved queue back (paused). Does nothing when there is no saved queue or a player already exists. */
        /** true when the person stopped the sound themselves: nothing may bring it back on its own after that */
        private const val PREF_STOPPED = "playback_stopped_on_purpose"
        fun markStopped(context: Context, stopped: Boolean) {
            if (stopped) dfast.app.util.PlayGate.userStopped(context) else dfast.app.util.PlayGate.userPlayed(context)
        }
        fun stoppedOnPurpose(context: Context): Boolean = dfast.app.util.PlayGate.stoppedOnPurpose(context)

        fun restore(context: Context) {
            // a stop is a decision, not a gap to fill: after the person stops the sound, the saved queue is never
            // restored behind their back (owner's report 2026-12-22: it came back on its own and would not stay off)
            if (player != null || stoppedOnPurpose(context) || !dfast.app.util.QueueStore.hasSaved(context)) return
            runCatching { context.startService(Intent(context, PlaybackService::class.java).setAction("dfast.restore")) }
        }

        /** The close (x) button: stops playback AND forgets the saved queue. */
        fun stop(context: Context) {
            markStopped(context, true)
            // Hardening (not a proven root cause): never stopService() while a startForegroundService() start may
            // still be inside its 5-second window (tap a song, then X). The close is delivered as an action and the
            // service stops itself after satisfying the foreground contract.
            val i = Intent(context, PlaybackService::class.java).setAction("dfast.quit")
            runCatching { androidx.core.content.ContextCompat.startForegroundService(context, i) }
                .onFailure { context.stopService(Intent(context, PlaybackService::class.java)) }
        }
    }
}
