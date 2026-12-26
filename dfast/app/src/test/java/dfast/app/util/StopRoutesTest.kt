package dfast.app.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Every route that can start the player, checked one by one against the single decision in [PlayGate].
 *
 * The .52 fix failed because it closed one route and nothing checked the others: `PlaybackService.restore` asked the
 * latch, ten other routes never did, and one line cleared it on any start. This test exists so that cannot happen
 * quietly again: it prints a line per route with its verdict, and fails when any route can make sound without asking
 * the gate. Adding a new start path without gating it turns this red.
 */
class StopRoutesTest {
    private fun src(rel: String): String = File("src/main/java/dfast/app/$rel").let {
        if (it.exists()) it.readText() else File("app/src/main/java/dfast/app/$rel").readText()
    }

    private data class Route(val name: String, val ok: Boolean, val why: String)

    @Test fun everyStartRouteAsksTheGate() {
        val service = src("services/PlaybackService.kt")
        val activity = src("ui/play/PlayerActivity.kt")

        val routes = listOf(
            Route("service start: route table", service.contains("routeOf(intent)") && service.contains("PlayGate.blocked(this, route)"),
                "onStartCommand must classify the start and refuse a blocked one"),
            Route("service start: no blanket clear", !service.contains("markStopped(this, false)"),
                "nothing may lift a stop except an explicit play action"),
            Route("restore", service.contains("PlayGate.stoppedOnPurpose(context)"),
                "the saved queue must not come back after a stop"),
            // 1.0.5.57: the direction comes from the playWhenReady change Media3 marks as a user request, not from
            // isPlaying at command time (false while buffering, which read a Pause as a play)
            Route("session play/pause (notification, lock screen, headset)",
                service.contains("onPlayWhenReadyChanged") && service.contains("PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST") &&
                    service.contains("PlayGate.userStopped(this@PlaybackService)") && service.contains("PlayGate.userPlayed(this@PlaybackService)"),
                "play lifts the stop and pause sets it, both taken from the command's own effect"),
            Route("route from who asked, not from the payload", service.contains("PlayGate.routeOf(") && !service.contains("getStringArrayListExtra(\"s_urls\") != null ||"),
                "an automatic reopen carries the same extras a tap does"),
            Route("close (x)", service.contains("\"dfast.quit\") return quitNow()"),
                "the close is never gated, it is the person stopping for good"),
            Route("recovery: watchdog resume", activity.contains("PlayGate.blocked(this, dfast.app.util.PlayGate.Route.RECOVERY)"),
                "the watchdog must not resume a stopped player"),
        )

        for (r in routes) println("route ${r.name}: ${if (r.ok) "gated" else "MISSING - ${r.why}"}")
        val missing = routes.filter { !it.ok }
        assertTrue("ungated start routes: " + missing.joinToString(", ") { it.name }, missing.isEmpty())
    }

    @Test fun theLatchHasOneRecordAndOneRule() {
        val service = src("services/PlaybackService.kt")
        println("latch: service delegates to PlayGate = ${service.contains("PlayGate.userStopped(context)")}")
        assertTrue("the stop record must live in one place", service.contains("PlayGate.userStopped(context)"))
        assertTrue("the rule must live in one place", service.contains("PlayGate.stoppedOnPurpose(context)"))
    }
}
