package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * One gate in front of the player, on every path.
 *
 * The owner's report of 2026-12-18 (1.0.5.42-beta, YouTube Music, and from inside a channel): the same song failed on
 * the first open, and closing it and opening it again played it. A reopen was the only full fresh attempt - it started
 * from the first extractor, with an empty cache. Everything else either skipped an extractor for good, or was served a
 * link that a prefetch had stored minutes earlier and nothing had ever checked.
 *
 * These assertions name the rule that stops it coming back: an answer is judged as a whole, a stored link proves itself
 * again once it is old, an HLS manifest is marked as HLS, and no path reaches the player without going through the gate.
 */
class OneGateTest {

    private fun src(rel: String): String =
        listOf(File("src/main/java/dfast/app/$rel"), File("app/src/main/java/dfast/app/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("source $rel not found")

    /** A video+audio pair is opened by two sources at once, so a refusal on either half means it cannot play. */
    @Test fun aPairIsJudgedAsAPair() {
        assertEquals(StreamResolver.PROBE_BAD, StreamResolver.pairVerdict(listOf(StreamResolver.PROBE_OK, StreamResolver.PROBE_BAD)))
        assertEquals(StreamResolver.PROBE_BAD, StreamResolver.pairVerdict(listOf(StreamResolver.PROBE_BAD, StreamResolver.PROBE_OK)))
        assertEquals(StreamResolver.PROBE_OK, StreamResolver.pairVerdict(listOf(StreamResolver.PROBE_OK, StreamResolver.PROBE_OK)))
        assertEquals(StreamResolver.PROBE_UNKNOWN, StreamResolver.pairVerdict(listOf(StreamResolver.PROBE_OK, StreamResolver.PROBE_UNKNOWN)))
        assertEquals(StreamResolver.PROBE_BAD, StreamResolver.pairVerdict(emptyList()))
    }

    /** A link stored minutes ago by a prefetch is asked for a byte before it is served again. */
    @Test fun aStoredLinkProvesItselfAgainOnceItIsOld() {
        assertFalse(StreamResolver.needsVerify(0L))
        assertFalse(StreamResolver.needsVerify(StreamResolver.REVERIFY_MS - 1))
        assertTrue(StreamResolver.needsVerify(StreamResolver.REVERIFY_MS))
    }

    /** YouTube serves HLS from manifest.googlevideo.com, where the path carries no .m3u8. */
    @Test fun aManifestIsRecognisedWithoutItsExtension() {
        assertTrue(StreamResolver.looksLikeManifest("https://manifest.googlevideo.com/api/manifest/hls_variant/x"))
        assertTrue(StreamResolver.looksLikeManifest("https://rr1---sn-x.googlevideo.com/videoplayback/index.m3u8?x=1"))
        assertFalse(StreamResolver.looksLikeManifest("https://rr1---sn-x.googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm"))
    }

    /** Every path to the player goes through the gate: the screen, the queue and the chain may not build a player from a raw resolve answer. */
    @Test fun everyPathGoesThroughTheGate() {
        val player = src("ui/play/PlayerActivity.kt")
        assertFalse("PlayerActivity must not call resolve() directly", Regex("StreamResolver\\.resolve\\(").containsMatchIn(player))
        assertTrue("its first open and every retry use the gate", player.contains("StreamResolver.playable("))
        val queue = src("util/PlayQueue.kt")
        assertFalse("PlayQueue must not call resolve() directly", Regex("StreamResolver\\.resolve\\(").containsMatchIn(queue))
        val chain = src("util/PlayChain.kt")
        assertFalse("PlayChain must not call resolve() directly", Regex("StreamResolver\\.resolve\\(").containsMatchIn(chain))
    }

    /** The gate asks the extractor that was not asked, which is what closing and reopening the song did. */
    /** After the .46 pivot a refusal is the player's to handle: the gate measures, the player's error reopens. */
    @Test fun aRefusalIsHandledByThePlayerNotTheGate() {
        val r = src("util/StreamResolver.kt")
        assertTrue("the gate still exists as the one way to obtain links", r.contains("suspend fun playable("))
        assertTrue("the probe is measurement only", r.contains("private fun probeLater("))
        assertTrue("a stored link still goes through the gate", r.contains("suspend fun verified("))
    }

    /** A retry is a full fresh attempt: the ladder ends with the attempt a reopen makes, never with a one-way demotion. */
    @Test fun theLadderEndsWithAFullFreshAttempt() {
        val p = src("ui/play/PlayerActivity.kt")
        assertTrue("YouTube keeps four stages", p.contains("isSoundCloud(openedUrl)) 1 else 3"))
        assertTrue("the last stage clears the forced extractor", p.contains("if (stage >= 3) { forceYtdlp = false; progressiveMode = false }"))
    }

    /** The background queue's own recovery used to call yt-dlp directly and hand over whatever came back. */
    @Test fun theQueueRecoveryUsesTheGate() {
        val q = src("util/PlayQueue.kt")
        assertFalse("no private yt-dlp route in the queue", q.contains("YTDLPUtil("))
        assertTrue("it resolves through the gate", q.contains("StreamResolver.playable(app, id, !video, true, skipNewPipe = true)"))
    }
}
