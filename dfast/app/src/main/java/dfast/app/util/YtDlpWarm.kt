package dfast.app.util

import android.content.Context
import android.os.PowerManager
import dfast.app.core.RuntimeManager
import dfast.app.core.models.YTDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 1.0.4: one tiny yt-dlp run a few seconds after the app starts (never in battery saver), so the Python runtime and yt-dlp's files are
 * already loaded by the system when the first song is opened. It touches no network, writes nothing and never fails start-up.
 */
object YtDlpWarm {
    const val DELAY_MS = 6_000L
    @Volatile private var done = false

    /** battery saver means no extra background work at all */
    fun allowed(powerSave: Boolean) = !powerSave

    suspend fun run(ctx: Context) {
        if (done) return
        done = true
        delay(DELAY_MS)
        val saver = runCatching { (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode }.getOrDefault(false)
        if (!allowed(saver)) return
        withContext(Dispatchers.IO) {
            runCatching {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                val t0 = android.os.SystemClock.elapsedRealtime()
                val req = YTDLRequest(emptyList())
                req.addOption("--version")
                val out = RuntimeManager.getInstance().execute(req, usingCacheDir = true).out.trim()
                android.util.Log.d("DFastWarm", "yt-dlp warm-up $out took=${android.os.SystemClock.elapsedRealtime() - t0}ms")
            }
        }
    }
}
