package dfast.app.util

/**
 * The stall condition, pure, so it is tested instead of observed.
 *
 * A stall raises no player error: the disc spins, nothing arrives and the position never moves. The rule is that a
 * stream is dead when BOTH signals are still for [WINDOW_MS] - no bytes buffered at all and no movement of the
 * position. Either signal moving restarts the window, so a slow-but-working stream is never thrown away and reopened.
 *
 * Six seconds because a healthy start on our own device numbers buffers inside one to five seconds; a stream that
 * has delivered nothing at all for six is not slow, it is dead.
 */
object StallWatch {
    const val WINDOW_MS = 6_000L

    class State {
        var position = 0L
        var since = 0L
        /** false before the first tick and again after a fire, so every window starts on a tick that is counted */
        var started = false
    }

    /** One watchdog tick. Returns true exactly once per stall, when the window has elapsed. */
    fun tick(s: State, nowMs: Long, bufferedMs: Long, positionMs: Long): Boolean {
        if (!s.started) {
            s.started = true; s.position = positionMs; s.since = nowMs
            return false
        }
        if (bufferedMs > 0L || positionMs != s.position) {
            s.position = positionMs
            s.since = nowMs // the window starts at the moment a signal moved, not at the next tick
            return false
        }
        if (nowMs - s.since >= WINDOW_MS) {
            s.started = false // fires once: a second stall has to earn a fresh window
            return true
        }
        return false
    }
}
