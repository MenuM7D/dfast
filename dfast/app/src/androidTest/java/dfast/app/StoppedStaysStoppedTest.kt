package dfast.app

import android.content.Intent
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dfast.app.services.PlaybackService
import dfast.app.util.PlayGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The bug itself, driven: after a person stops the sound, every automatic route must stay silent, and a real play
 * action must still work.
 *
 * No network: the item is a silent WAV written to the app's own cache, so a route that starts playback really does
 * start it and a route that is refused really is refused. Each case prints its own line, because a suite that reports
 * nothing and a suite that passes look identical in CI - that trap has cost this bug twice.
 */
@RunWith(AndroidJUnit4::class)
class StoppedStaysStoppedTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext

    private fun silentWav(): File {
        val f = File(ctx.cacheDir, "silence.wav")
        if (f.exists() && f.length() > 44) return f
        val seconds = 5; val rate = 8000; val samples = seconds * rate
        val data = ByteArray(samples * 2)
        val out = java.io.ByteArrayOutputStream()
        fun le32(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte())
        fun le16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
        out.write("RIFF".toByteArray()); out.write(le32(36 + data.size)); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); out.write(le32(16)); out.write(le16(1)); out.write(le16(1))
        out.write(le32(rate)); out.write(le32(rate * 2)); out.write(le16(2)); out.write(le16(16))
        out.write("data".toByteArray()); out.write(le32(data.size)); out.write(data)
        f.writeBytes(out.toByteArray())
        return f
    }

    private fun waitUntil(ms: Long, cond: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (SystemClock.elapsedRealtime() < end) { if (cond()) return true; SystemClock.sleep(200) }
        return cond()
    }

    @Before fun reset() {
        println("case setup: reset")
        // a clean record before each case: the gate is the thing under test, not the previous case's state
        PlayGate.userPlayed(ctx)
        ctx.stopService(Intent(ctx, PlaybackService::class.java))
        SystemClock.sleep(500)
    }

    /** Stop by hand, exactly as the app does when he pauses or closes. */
    private fun stopByHand() {
        println("case step: stopping by hand")
        runCatching { PlaybackService.stop(ctx) }.onFailure { println("case step: stop threw ${it.javaClass.simpleName}: ${it.message}") }
        SystemClock.sleep(800)
        println("case setup: stopped by hand, stoppedOnPurpose=${PlayGate.stoppedOnPurpose(ctx)}")
    }

    /** The study's first hole, driven: the silent reopen carries the same extras a tap does, and must stay silent. */
    @Test fun aSilentReopenAfterAStopStaysSilent() {
        stopByHand()
        println("case step: silent reopen (user = false)")
        PlaybackService.playStream(ctx, listOf(silentWav().toURI().toString()), "silence", "", "", user = false)
        SystemClock.sleep(2_500)
        val playing = PlaybackService.player?.playWhenReady == true
        println("case silent reopen after a stop: playing=$playing")
        assertFalse("an automatic reopen must not restart a stopped track", playing)
    }

    /** The study's second hole, driven: a pause from a controller (lock screen, notification, headset) is a stop. */
    @Test fun aControllerPauseLeavesTheGateSet() {
        println("case step: controller connect")
        val token = androidx.media3.session.SessionToken(ctx, android.content.ComponentName(ctx, PlaybackService::class.java))
        val ctrl = androidx.media3.session.MediaController.Builder(ctx, token).buildAsync().get(15, java.util.concurrent.TimeUnit.SECONDS)
        try {
            PlayGate.userPlayed(ctx)
            PlaybackService.play(ctx, silentWav().toURI().toString(), "silence")
            waitUntil(8_000) { ctrl.isPlaying }
            println("case step: controller pause (playing=${ctrl.isPlaying}, stoppedOnPurpose=${PlayGate.stoppedOnPurpose(ctx)})")
            ctrl.pause()
            SystemClock.sleep(1_500)
            val stopped = PlayGate.stoppedOnPurpose(ctx)
            println("case controller pause: gate set=$stopped")
            assertTrue("a controller pause is the person stopping, so the gate must be set", stopped)
        } finally {
            runCatching { ctrl.release() }
        }
    }

    @Test fun aRealPlayActionStillStartsSound() {
        stopByHand()
        println("case step: play after a stop")
        runCatching { PlaybackService.play(ctx, silentWav().toURI().toString(), "silence") }
            .onFailure { println("case step: play threw ${it.javaClass.simpleName}: ${it.message}") }
        val played = waitUntil(8_000) { PlaybackService.player?.playWhenReady == true }
        println("case user play after a stop: started=$played")
        assertTrue("a person's play must still start the sound", played)
    }

    @Test fun restoreStaysSilentAfterAStop() {
        PlaybackService.play(ctx, silentWav().toURI().toString(), "silence")
        waitUntil(8_000) { PlaybackService.player != null }
        stopByHand()
        PlaybackService.restore(ctx)
        SystemClock.sleep(2_000)
        val playing = PlaybackService.player?.playWhenReady == true
        println("case restore after a stop: playing=$playing")
        assertFalse("the saved queue must not come back after a stop", playing)
    }

    @Test fun aBareServiceStartStaysSilentAfterAStop() {
        stopByHand()
        println("case step: bare service start")
        runCatching { androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, PlaybackService::class.java)) }
            .onFailure { println("case step: bare start threw ${it.javaClass.simpleName}: ${it.message}") }
        SystemClock.sleep(2_000)
        val playing = PlaybackService.player?.playWhenReady == true
        println("case bare service start after a stop: playing=$playing")
        assertFalse("a service start nobody asked for must not make sound", playing)
    }

    @Test fun nextStaysSilentWhenNothingIsPlayingAfterAStop() {
        PlaybackService.play(ctx, silentWav().toURI().toString(), "silence")
        waitUntil(8_000) { PlaybackService.player != null }
        stopByHand()
        println("case step: next after a stop")
        runCatching { androidx.core.content.ContextCompat.startForegroundService(ctx, Intent(ctx, PlaybackService::class.java).setAction("dfast.next")) }
            .onFailure { println("case step: next threw ${it.javaClass.simpleName}: ${it.message}") }
        SystemClock.sleep(2_000)
        val playing = PlaybackService.player?.playWhenReady == true
        println("case next after a stop: playing=$playing")
        assertFalse("advancing a stopped queue must not start it", playing)
    }
}
