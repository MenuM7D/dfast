package dfast.app.util

import android.content.Context
import androidx.preference.PreferenceManager

/**
 * ONE decision about whether the player may make sound, asked by every route that can start it.
 *
 * Why this exists: 1.0.5.52 added a stop latch and it did not hold. The latch was read in exactly one place
 * (`PlaybackService.restore`), ten other routes never asked it, and `PlaybackService.onStartCommand` cleared it for
 * every start that was not the restore or the close - so any passing start wiped "he stopped this" and the next
 * restore, queue advance or recovery played on its own (owner's report 2026-12-26, the third time).
 *
 * The rule is deliberately small: a stop is a decision, and after it only a person may start the sound again. Every
 * automatic route - a restore, a queue advance, a stall recovery, a service start nobody asked for - is refused
 * until an explicit play action arrives.
 */
object PlayGate {
    private const val PREF = "playback_stopped_on_purpose"

    /** Every way the player can be asked to start. The route decides whether a stop may be lifted. */
    enum class Route(val explicitUserAction: Boolean) {
        /** a tap on a song, a video, a queue the person started, the play button, the notification or headset play */
        USER_PLAY(true),
        /** putting the saved queue back behind the person's back */
        RESTORE(false),
        /** the queue moving on by itself (end of track, prefetch hand-off) */
        QUEUE_ADVANCE(false),
        /** the stall watchdog or the failure ladder re-starting the same item */
        RECOVERY(false),
        /** a service start that carries no play intent of its own */
        SERVICE_START(false),
        ;

        companion object
    }

    /** The extra only a real user action sets. The intent's payload says nothing about who asked: an automatic reopen
     *  carries exactly the same stream extras a tap does, which is how a silent reopen was being read as his play. */
    const val EXTRA_USER = "gate_user"

    /**
     * Which playback attempt this is. A stop (pause or close) bumps it, so work that was queued before the stop - a
     * resolver finishing, an auto-next, an error listener choosing the next track, an intent already posted - can tell
     * that it is stale and must not start anything. A boolean latch cannot do this: the work was already in flight.
     */
    private val generation = java.util.concurrent.atomic.AtomicInteger(0)
    fun gen(): Int = generation.get()
    fun bumpGeneration(): Int = generation.incrementAndGet()
    /** true while the caller's work still belongs to the current playback attempt */
    fun current(gen: Int): Boolean = gen == generation.get()

    /** Which route a start command is, decided by who asked - the action name or the extra a user action sets - never by
     *  what the intent carries. */
    fun routeOf(action: String?, userExtra: Boolean): Route = when {
        action == "dfast.restore" -> Route.RESTORE
        action == "dfast.toggle" || action == "dfast.next" || action == "dfast.prev" -> Route.USER_PLAY
        action == "dfast.quit" -> Route.SERVICE_START
        userExtra -> Route.USER_PLAY
        else -> Route.SERVICE_START
    }

    /** The decision, with no Android in it so it can be tested directly: only an explicit user action lifts a stop. */
    fun mayStart(stopped: Boolean, route: Route): Boolean = !stopped || route.explicitUserAction

    /** True when this route must not make sound right now. */
    fun blocked(context: Context, route: Route): Boolean {
        val stopped = stoppedOnPurpose(context)
        val allowed = mayStart(stopped, route)
        if (!allowed) android.util.Log.d("DFastPlay", "play gate: refused ${route.name} (stopped on purpose)")
        return !allowed
    }

    /** A person asked for sound: the stop is over, and every route may work again. */
    fun userPlayed(context: Context) = set(context, false)

    /** The person stopped the sound themselves (pause, or the close): only an explicit play may undo this. */
    fun userStopped(context: Context) {
        set(context, true)
        bumpGeneration()
    }

    fun stoppedOnPurpose(context: Context): Boolean =
        runCatching { PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF, false) }.getOrDefault(false)

    private fun set(context: Context, stopped: Boolean) {
        runCatching { PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF, stopped).apply() }
    }
}
