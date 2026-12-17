package dfast.app.util

import android.os.SystemClock
import android.util.Log

/**
 * How long the network itself takes, beside the phase timings [StartupTrace] already prints.
 *
 * One line per request on tag DFastNet: connect (the call to the response headers), ttfb (the call to the first
 * byte of the body), total, the body size and the resulting bytes per second. Nothing else is recorded: no URL,
 * no headers, no title, no id. The label is the only thing the caller supplies, and it names the surface
 * (feed, feed-array, music-search, resolve) so a slow run can be read instead of felt.
 *
 * This measures and never changes behaviour: every call site keeps its own timeouts, retries and errors.
 */
object NetTiming {
    private const val TAG = "DFastNet"

    class Mark internal constructor(val label: String) {
        internal val t0 = SystemClock.elapsedRealtime()
        var connectMs = -1L
        var ttfbMs = -1L

        fun connected() {
            if (connectMs < 0) connectMs = SystemClock.elapsedRealtime() - t0
        }

        fun firstByte() {
            if (ttfbMs < 0) ttfbMs = SystemClock.elapsedRealtime() - t0
        }
    }

    fun start(label: String): Mark = Mark(label)

    fun done(m: Mark, bytes: Long, failed: Boolean = false) {
        val total = SystemClock.elapsedRealtime() - m.t0
        val rate = if (total > 0) bytes * 1000L / total else 0L
        Log.d(TAG, "${m.label} connect=${m.connectMs}ms ttfb=${m.ttfbMs}ms total=${total}ms bytes=$bytes rate=${rate}B/s" + if (failed) " failed" else "")
    }
}
