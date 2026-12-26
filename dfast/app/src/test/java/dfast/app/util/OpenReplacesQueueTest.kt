package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.0.3: a song opened from outside the player screen starts its own session (old queue replaced); everything else keeps joining a queue as before. */
class OpenReplacesQueueTest {
    private val j = File("src/main/java").let { if (it.exists()) it else File("app/src/main/java") }
    private fun src(p: String) = File(j, "dfast/app/$p").readText()

    @Test fun serviceReplacesOnlyWhenAskedAndKeepsTheQueueJoinOtherwise() {
        val s = src("services/PlaybackService.kt")
        assertTrue(s.contains("val fresh = intent.getBooleanExtra(\"s_fresh\", false)"))
        assertTrue(s.contains("if (!fresh && (p.mediaItemCount >= 2 ||"))
        assertTrue(s.contains("fresh: Boolean = false") && s.contains(".putExtra(\"s_fresh\", fresh)"))
        // the replace path is the single-song path: the shared shuffle/repeat state is mirrored, then the one source is set
        assertTrue(s.indexOf("dfast.app.util.PlayState.mirror()") > s.indexOf("if (!fresh &&"))
    }

    @Test fun onlyTheFirstOpenOfAScreenIsFresh() {
        val a = src("ui/play/PlayerActivity.kt")
        assertEquals(1, Regex("\\bfresh = ").findAll(a).count())
        assertTrue(a.contains("ref.url, viewer = true,"))
        // a silent recovery is a reopen of the same song, not a new session: it replaces the item in place so the
        // queue and the index behind it survive. That is the one non-fresh path this guard now allows.
        // 1.0.5.57: the same line now also says WHO asked. A silent recovery is automatic, so it carries
        // user = false and the play gate refuses it after the person stopped the sound (was:
        // "fresh = !intent.getBooleanExtra(\"chain\", false) && !reopeningNow)" - the extra argument is the change).
        assertTrue(a.contains("fresh = !intent.getBooleanExtra(\"chain\", false) && !reopeningNow, user = !reopeningNow)"))
        // retries and quality switches (same song, a position to keep) and the chain's own Next never ask for a fresh session
        assertTrue(!Regex("\\bfresh = |s_fresh").containsMatchIn(src("util/PlayChain.kt")))
    }

    @Test fun queueAddsAndBackgroundPlayKeepTheirPath() {
        val q = src("util/PlayQueue.kt")
        assertTrue(!Regex("\\bfresh = |s_fresh").containsMatchIn(q))
    }

    @Test fun nextFollowsYouTubesOrder() {
        val p = src("util/AutoplayPick.kt")
        assertTrue(p.contains("else pool.first()"))
        assertTrue(!p.contains("nearDuplicate(c.title, ctx.title)") && !p.contains("author !in avoid"))
    }

    /** 1.0.3 beta 2: background play of another song keeps the song the player screen had opened (audio or video) and puts it in Next. */
    @Test fun backgroundPlayKeepsThePlayerScreensSongInNext() {
        val s = src("services/PlaybackService.kt")
        assertTrue(s.contains("val keep = intent.getBooleanExtra(\"s_keep\", false)"))
        assertTrue(s.contains("(keep || (it != prevViewer && it != page))"))
        assertTrue(s.contains("keep: Boolean = false") && s.contains(".putExtra(\"s_keep\", keep)"))
        // the kept song becomes a normal placeholder (audio, resolved when next up)
        assertTrue(s.contains("exo.replaceMediaItem(oi,") && s.contains("PlayQueue.PENDING"))
        // only the background play action asks for it; the player screen, chain, retries and quality switch never do
        assertTrue(src("util/PlayQueue.kt").contains("ref.url, keep = true)"))
        assertTrue(!Regex("keep = |s_keep").containsMatchIn(src("util/PlayChain.kt")))
        assertTrue(!Regex("keep = |s_keep").containsMatchIn(src("ui/play/PlayerActivity.kt")))
    }
}
