package dfast.app.util

import android.os.SystemClock
import android.util.Log

/**
 * Start-up timing of a play request, so we can SEE where the seconds go on a real phone:
 * tap -> resolve start -> resolve end (cache / newpipe / ytdlp) -> player attached -> buffering -> ready -> playing.
 * Only durations and the extractor name are kept (no URLs, titles or personal data).
 * Logcat tag: DFastStartup. The last 20 runs can be read in the player screen (long-press the title).
 *
 * Since the .40 playback work every run is also written to disk as one CSV row by [PlayTrace], so the numbers
 * survive a restart and can be exported instead of read off a screenshot. This object keeps its logcat lines and
 * its 20-entry list exactly as they were: it is the same instrument, now with a recorder behind it.
 */
object StartupTrace {
    private const val TAG = "DFastStartup"
    private var t0 = 0L
    private var kind = ""
    private val phases = ArrayList<String>()
    private var engine = ""
    private var via = ""
    private var resolveMs = -1L
    private val done = ArrayDeque<String>()

    @Synchronized fun begin(what: String) {
        t0 = SystemClock.elapsedRealtime(); kind = what; phases.clear(); engine = ""; via = ""; resolveMs = -1L
        Log.d(TAG, "$what begin")
        // a cold-start run is not a playback: it only times the app itself, so it is not recorded as a playback row
        if (what != "cold-start") PlayTrace.begin(what, "")
    }

    @Synchronized fun mark(phase: String, extra: String = "") {
        if (t0 == 0L) return
        val ms = SystemClock.elapsedRealtime() - t0
        phases.add(if (extra.isEmpty()) "$phase ${ms}ms" else "$phase($extra) ${ms}ms")
        if (phase == "resolve-end") { via = extra; resolveMs = ms }
        Log.d(TAG, "$kind $phase $extra ${ms}ms")
        PlayTrace.mark(phase, ms, extra)
    }

    /** Which engine the song belongs to (youtube, ytmusic, soundcloud), for the one summary line. */
    @Synchronized fun engine(url: String) {
        engine = when {
            url.contains("music.youtube.com") -> "ytmusic"
            url.contains("soundcloud.com") -> "soundcloud"
            url.contains("youtu") -> "youtube"
            else -> "other"
        }
        PlayTrace.note("engine", engine)
        PlayTrace.note("media_id", PlayTrace.safeMediaId(url))
    }

    /** Finishes the run when the sound or picture is really going. */
    @Synchronized fun end(phase: String = "playing") {
        if (t0 == 0L) return
        mark(phase)
        if (phase == "playing" && engine.isNotEmpty()) Log.d(TAG, "summary engine=$engine via=${via.ifEmpty { "none" }} resolve=${resolveMs}ms to-sound=${SystemClock.elapsedRealtime() - t0}ms")
        done.addFirst("$kind: " + phases.joinToString(" > "))
        while (done.size > 20) done.removeLast()
        t0 = 0L
    }

    /** Ends the run on disk without touching the logcat list (a run that failed, or a retry that replaced it). */
    @Synchronized fun close(outcome: String, reason: String = "") { PlayTrace.finish(null, outcome, reason) }

    @Synchronized fun active() = t0 != 0L

    @Synchronized fun lines(): List<String> = done.toList()
}
