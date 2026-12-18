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
    /**
     * Since the .46 pivot the probe measures and never decides: his .45 row showed it returning unknown with zero
     * bytes and still costing 2.8 s before the play went ahead, so nothing waits on it and nothing is refused by it.
     */
    @Test fun theProbeNeverDecidesForThePlayer() {
        val s = src("util/StreamResolver.kt")
        assertTrue("the probe is kept as measurement", s.contains("private fun probeLater("))
        assertTrue("no branch refuses an answer on a probe verdict", !s.contains("if (probe(r) == PROBE_BAD)"))
        assertTrue("and the playable path does not wait on one", s.contains("if (urls.isNotEmpty() && !recentlyVerified(urls)) probeLater(urls)"))
    }

    /** First retry uses the same installed sources. Only a second failure goes back to the resolver. */
    @Test fun aPlayerErrorReopensTheSameSourceBeforeResolvingAndIsBounded() {
        val s = src("ui/play/PlayerActivity.kt")
        val reopen = s.substringAfter("private fun reopenSilently(").substringBefore("private fun updateSpinner(")
        assertTrue("the first attempt re-prepares the same timeline", reopen.contains("val reuse = tries == 0") && reopen.contains("StreamReplay.at(p, pos)"))
        assertTrue("only the fresh branch drops the links", reopen.indexOf("StreamResolver.forgetStreams(url)") > reopen.indexOf("StreamReplay.at(p, pos)"))
        assertTrue("it resets the ladder to the top", s.contains("stage = 0; forceYtdlp = false; progressiveMode = false"))
        assertTrue("and his quality choice survives it", !s.contains("stage = 0; forceYtdlp = false; progressiveMode = false; qChosen = 0"))
        assertTrue("it keeps the preparing state instead of showing the box", s.contains("retryingNow = true; loadFailed = false"))
        assertTrue("and the attempts are bounded", s.contains("tries >= MAX_AUTO_RETRIES"))
    }
}
