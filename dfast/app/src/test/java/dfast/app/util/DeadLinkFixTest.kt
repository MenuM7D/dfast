package dfast.app.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A link that cannot serve a byte must not be waited out.
 *
 * Two things make that true, and the device trace of 2026-12-16 showed why both are needed: a NewPipe link came back
 * dead and was handed to the player, which then took 32.5 seconds to re-prepare anything, and about 30 seconds a round
 * after that. These assertions name the two places that stop it, so a later change cannot quietly remove them.
 */
class DeadLinkFixTest {

    private fun src(rel: String): String =
        listOf(File("src/main/java/dfast/app/$rel"), File("app/src/main/java/dfast/app/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("source $rel not found")

    /** The NewPipe answer is probed before it is handed over, and a refusal sends the video to yt-dlp. */
    @Test fun aNewPipeLinkIsProbedBeforeThePlayerGetsIt() {
        val s = src("util/StreamResolver.kt")
        assertTrue("the NewPipe answer must be probed", s.contains("if (probe(r) == PROBE_BAD)"))
        assertTrue("a refused NewPipe link must go to yt-dlp at once", s.contains("the NewPipe link refused a byte, asking yt-dlp instead"))
    }

    /** The first IO/HTTP error re-resolves immediately, once per video, and the ladder behind it still bounds attempts. */
    @Test fun theFirstIoErrorReResolvesAtOnceAndOnlyOnce() {
        val s = src("ui/play/PlayerActivity.kt")
        assertTrue("the io error must be recognised", s.contains("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertTrue("it must drop the cached links and re-resolve", s.contains("dropping the cached links and re-resolving now"))
        assertTrue("the immediate retry happens once per video", s.contains("ioRetried.add(openedUrl)"))
        assertTrue("and never past the end of the ladder", s.contains("ioError && stage < lastStage"))
    }
}
