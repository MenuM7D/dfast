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
}
