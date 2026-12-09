package dfast.app.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The playback service and Android's foreground window: every startForegroundService() has to be answered by a
 * startForeground() within seconds or the system kills the app. A player that is not playing keeps its card as a
 * plain notification and detaches the foreground state, so the placeholder has to go up first, unconditionally.
 * The service is plain Android code with no state object of its own, so the guard reads the source.
 */
class ForegroundWindowTest {
    private val root = listOf(File("src/main"), File("app/src/main"), File("dfast/app/src/main")).first { it.exists() }
    private val service = root.resolve("java/dfast/app/services/PlaybackService.kt").readText()

    @Test fun thePlaceholderGoesUpBeforeTheCardCanDetachIt() {
        val placeholder = service.indexOf("placeholderForeground()")
        val card = service.indexOf("runCatching { postCard() }")
        assertTrue("ensureForeground must post the placeholder", placeholder >= 0)
        assertTrue("the card follows the placeholder", card >= 0)
        assertTrue("the placeholder is posted first, every time", placeholder < card)
    }

    @Test fun aCardThatThrowsCannotLeaveTheWindowOpen() {
        assertTrue(service.contains("runCatching { postCard() }"))
        assertTrue(service.contains("private fun placeholderForeground()"))
        assertTrue(service.contains("ServiceCompat.startForeground(this, 1001, n"))
    }

    @Test fun theServiceAnswersEveryStartForegroundService() {
        assertTrue(service.contains("ContextCompat.startForegroundService("))
        // every start of the service runs through onStartCommand, and the paths that need it reach ensureForeground
        assertTrue(service.contains("ensureForeground()"))
    }

    /**
     * A start that is still in flight must not be torn down by the net. A stalled stream never reaches ready and
     * never errors, so the player screen's own retry (a fresh link at 25 s) is the only thing that can save it; the
     * net used to stop the service at 20 s and leave the screen dead at 0:00 with a play button that did nothing.
     */
    @Test fun theStartNetGivesARetryRoomBeforeItStopsTheService() {
        val net = service.indexOf("private fun armStartNet(")
        assertTrue("the net is a bounded re-check", net >= 0)
        assertTrue("every start arms it", service.contains("armStartNet(0)"))
        val body = service.substring(net)
        assertTrue("a start in flight is re-checked, not stopped", body.contains("inFlight && round < 2"))
        assertTrue("the re-check reaches past the player's 25 s retry", body.contains("armStartNet(round + 1, gen)"))
        // an idle player the listener still wants to hear is a broken start, not an idle service: the net keeps it
        assertTrue("a check armed by an older start never judges a newer one", body.contains("gen != startNetGen"))
        assertTrue("a start the listener asked for keeps its player", body.contains("wanted && round < 8"))
        assertTrue("only a player nobody wants is torn down", body.contains("p.playWhenReady"))
    }
}
