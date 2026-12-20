package dfast.app

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dfast.app.util.extractors.newpipe.NewPipeUtil
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A bounded spike, not a gate: can real playback be proven on a GitHub Actions emulator, on the runner's own
 * network, instead of on the local emulator?
 *
 * It asks the app's own extractor for a known public video, hands the resolved stream to the same Media3 player
 * the app uses, and waits for the two things that mean a picture is actually being decoded: the player reaching
 * READY and the first rendered frame. It then asserts the position moved, which a paused or failed stream cannot do.
 * Nothing is written to the app's state, and no product code is touched.
 *
 * The video is a long-lived public one; the test is read-only and needs no account.
 */
@RunWith(AndroidJUnit4::class)
class CiPlaybackSpikeTest {
    private val watchUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"

    @Test
    fun aKnownPublicVideoResolvesAndPlaysOnTheRunner() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val instrumentation = InstrumentationRegistry.getInstrumentation()

        // the extractor's downloader is a singleton the app installs on its own path; without it every extractor
        // call throws "downloader is null", which is what the first run of this spike hit
        NewPipeUtil(ctx)

        // 1. resolve, through the app's own extractor, exactly as the player does
        val tResolve = SystemClock.elapsedRealtime()
        val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)
        val resolveMs = SystemClock.elapsedRealtime() - tResolve
        // a progressive file, not the HLS manifest: the first run reached READY on HLS and never rendered a frame,
        // so this run asks whether the missing picture was the HLS path rather than the runner
        val muxed = info.videoStreams.firstOrNull { !it.isVideoOnly && it.content.isNotBlank() }
            ?: throw AssertionError("no progressive stream resolved in ${resolveMs}ms")
        val url = muxed.content

        // 2. play it with the app's player, on the runner
        var player: ExoPlayer? = null
        val ready = CountDownLatch(1)
        val firstFrame = CountDownLatch(1)
        val tPlay = SystemClock.elapsedRealtime()
        instrumentation.runOnMainSync {
            val p = ExoPlayer.Builder(ctx).build()
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_READY) ready.countDown()
                }
                override fun onRenderedFirstFrame() { firstFrame.countDown() }
            })
            p.setMediaItem(MediaItem.fromUri(url))
            p.prepare()
            p.play()
            player = p
        }
        val p = player ?: throw AssertionError("the player was not built")
        try {
            assertTrue("the player never reached READY on the runner", ready.await(90, TimeUnit.SECONDS))
            val readyMs = SystemClock.elapsedRealtime() - tPlay
            assertTrue("no frame was rendered on the runner", firstFrame.await(90, TimeUnit.SECONDS))
            val frameMs = SystemClock.elapsedRealtime() - tPlay
            Thread.sleep(3_000)
            val position = p.currentPosition
            val size = p.videoSize
            val state = p.playbackState
            android.util.Log.i(
                "CiPlaybackSpike",
                "resolve=${resolveMs}ms ready=${readyMs}ms firstFrame=${frameMs}ms position=${position}ms " +
                    "size=${size.width}x${size.height} state=$state"
            )
            assertTrue("the position never moved: nothing was decoded", position > 0)
            assertTrue("the stream carries no picture", size.width > 0 && size.height > 0)
            assertTrue("the player is not playing after three seconds", state == Player.STATE_READY)
        } finally {
            instrumentation.runOnMainSync { p.release() }
        }
    }
}
