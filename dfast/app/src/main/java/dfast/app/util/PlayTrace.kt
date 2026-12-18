package dfast.app.util

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One row per real playback run, on disk, so the numbers survive a restart and can be exported.
 *
 * [StartupTrace] already measured tap -> resolve -> player -> buffering -> ready -> playing, but only in
 * memory (the last 20 runs, read by long-pressing the title) and only in logcat. This writes the same run
 * as one CSV row instead: the app's ordinary use becomes the measurement, with no special test pass, and a
 * before/after comparison reads the file rather than a screenshot.
 *
 * Rules kept from [StartupTrace]: no URLs, no titles, no account data. The row carries the media id (or a
 * hash of the URL when there is no id) and durations only.
 *
 * Threading: [begin]/[mark]/[note] touch a map on the caller's thread (cheap, no I/O). [finish] appends the
 * row on [Dispatchers.IO], one write per run, never on the main thread.
 */
object PlayTrace {

    /** Exact CSV order. A new mark means a new column here, and the header is rewritten for the file. */
    val COLUMNS = listOf(
        "started_at", "app_uptime_ms", "mode", "engine", "via", "stage", "cold_start",
        "tap_to_activity_ms", "resolve_ms", "play_sent_ms", "service_ms", "player_ms",
        "buffering_ms", "ready_ms", "playing_ms", "first_frame_ms",
        "ttfb_ms", "bytes_first_10s", "rate_10s_kbps", "buffered_ms_at_ready",
        "outcome", "player_error", "watchdog", "retries", "height", "duration_s",
        "media_id", "ytdlp_version"
    ) + if (dfast.app.BuildConfig.DEBUG) listOf("stream8") else emptyList()

    private const val DIR = "playtrace"
    private const val FILE = "runs.csv"
    private const val MAX_LINES = 2_000
    private const val KEEP_LINES = 1_000
    private const val COLD_START_WINDOW_MS = 5_000L

    // ---- current run (guarded by this object) ----
    private val cur = LinkedHashMap<String, String>()
    private var t0 = 0L
    private var open = false
    /** When this process first asked for a run, so "cold start" means the app's age and not the phone's uptime. */
    private var processT0 = 0L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** Set once by the application so a run can be written even when the caller has no Context to hand. */
    @Volatile private var appCtx: Context? = null

    fun install(c: Context) { appCtx = c.applicationContext }

    /** Tap time of the intent that opened the player, so the gap before the screen exists is measured too. */
    @Volatile private var tapAt = 0L

    fun noteTap() { tapAt = SystemClock.elapsedRealtime() }

    /** The tap time carried by the player intent, so a run can measure the gap before the screen existed. */
    fun restoreTap(ms: Long) { if (ms > 0) tapAt = ms }
    fun tapAt(): Long = tapAt

    /** [processStartMs] is the app's own uptime at this moment (elapsedRealtime since boot is not the app's age). */
    @Synchronized fun begin(mode: String, mediaId: String) {
        cur.clear()
        t0 = SystemClock.elapsedRealtime()
        if (processT0 == 0L) processT0 = t0
        open = true
        cur["started_at"] = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
        cur["mode"] = mode
        cur["media_id"] = mediaId
        cur["cold_start"] = if (t0 - processT0 < COLD_START_WINDOW_MS) "1" else "0"
        val tap = tapAt
        if (tap > 0 && tap <= t0) cur["tap_to_activity_ms"] = (t0 - tap).toString()
        NetTrace.reset()
    }

    /** A named mark. Unknown names are kept as-is only when they are one of [COLUMNS], so a typo cannot invent a column. */
    @Synchronized fun mark(phase: String, ms: Long, extra: String = "") {
        if (!open) return
        val column = when (phase) {
            "resolve-end" -> "resolve_ms"
            "play-sent" -> "play_sent_ms"
            "service-start" -> "service_ms"
            "player-built" -> "player_ms"
            "buffering" -> "buffering_ms"
            "ready" -> "ready_ms"
            "playing" -> "playing_ms"
            "first-frame" -> "first_frame_ms"
            else -> phase
        }
        if (column in COLUMNS) cur[column] = ms.toString()
        if (phase == "resolve-end" && extra.isNotEmpty()) cur["via"] = extra
    }

    /** Any other field of the row (engine, stage, via, outcome, reason...). Ignored when it is not a column. */
    @Synchronized fun note(name: String, value: String) {
        if (!open) return
        if (name in COLUMNS) cur[name] = value
    }

    fun active(): Boolean = synchronized(this) { open }

    /** Ends the run and appends its row. [outcome] is one of playing / failed / retried / background. */
    fun finish(ctx: Context?, outcome: String, reason: String = "") {
        val row: String
        synchronized(this) {
            if (!open) return
            cur["outcome"] = outcome
            if (reason.isNotEmpty()) {
                if (cur["watchdog"].isNullOrEmpty()) cur["watchdog"] = reason else cur["player_error"] = reason
            }
            NetTrace.ttfbMs()?.let { cur["ttfb_ms"] = it.toString() }
            NetTrace.bytesFirst10s().let { b ->
                if (b > 0) {
                    cur["bytes_first_10s"] = b.toString()
                    NetTrace.rate10sKbps()?.let { cur["rate_10s_kbps"] = it.toString() }
                }
            }
            row = row(cur)
            open = false
            cur.clear()
        }
        val app = ctx?.applicationContext ?: appCtx ?: return
        append(app, row)
    }

    private fun append(app: Context, row: String) {
        scope.launch { write(app, row) }
    }

    private fun write(app: Context, row: String) {
        runCatching {
            val f = csvFile(app)
            f.parentFile?.mkdirs()
            val header = COLUMNS.joinToString(",")
            val lines = if (f.exists()) f.readLines() else emptyList()
            val body = if (lines.isEmpty() || lines.first() != header) listOf(header) + lines else lines
            val out = body + row
            val kept = if (out.size > MAX_LINES) listOf(out.first()) + out.takeLast(KEEP_LINES) else out
            f.writeText(kept.joinToString("\n", postfix = "\n"))
        }
    }

    // ---- pure helpers, unit tested ----

    /** One CSV line, exactly [COLUMNS] long, missing fields empty. Values are quoted when they carry a comma or quote. */
    fun row(values: Map<String, String>): String = COLUMNS.joinToString(",") { c -> csv(values[c].orEmpty()) }

    private fun csv(v: String): String =
        if (v.contains(',') || v.contains('"') || v.contains('\n')) "\"" + v.replace("\"", "\"\"") + "\"" else v

    /** 11-char YouTube id when the URL carries one; otherwise a stable 12-char hash. Never the URL itself. */
    /**
     * 8 hex characters of the stream link, for one question only: does a second open of the same song get the same
     * link (and therefore the same player-cache spans) as the first? Same link = same value, new link = new value.
     * A hash, not the first characters of the URL: every link starts with "https://", so a prefix could never tell two
     * opens apart, and this trace keeps no URLs.
     */
    fun streamId(url: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return d.take(4).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    fun safeMediaId(url: String): String {
        val id = Regex("(?:v=|/shorts/|youtu\\.be/|/watch/)([A-Za-z0-9_-]{11})").find(url)?.groupValues?.getOrNull(1)
        if (!id.isNullOrEmpty()) return id
        val d = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
        return d.take(6).joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    fun csvFile(ctx: Context): File = File(File(ctx.filesDir, DIR), FILE)

    fun header(): String = COLUMNS.joinToString(",")
}
