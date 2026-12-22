package dfast.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dfast.app.services.PlaybackService
import dfast.app.util.MediaRef
import dfast.app.util.PlayQueue
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The owner's report of 2026-12-22: a song stopped while playing in the background came back on its own and would not
 * stay stopped until the app was force-stopped. Each test here drives the real service and then re-enters the app the
 * way a person does, and reads whether sound is playing afterwards. Nothing is asserted from reading the code.
 *
 * The notification and the lock screen both deliver `dfast.toggle` to the service, so these drive that same action;
 * the surfaces themselves are not tapped.
 */
@RunWith(AndroidJUnit4::class)
class StopStaysStoppedTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext

    private fun shell(cmd: String): String {
        val pfd = inst.uiAutomation.executeShellCommand(cmd)
        val out = java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }
        pfd.close()
        return out
    }

    private fun soundPlaying(): Boolean = PlaybackService.player?.isPlaying == true

    /** the case name goes to logcat so a reader outside the runner can see which cases actually ran, not just that
     *  the job was green - a green run full of skipped cases proves nothing */
    private fun done(case: String, passed: Boolean) =
        android.util.Log.i("StopAudit", "$case " + if (passed) "PASSED" else "FAILED")

    private fun waitUntil(seconds: Int, condition: () -> Boolean): Boolean {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            if (condition()) return true
            Thread.sleep(500)
        }
        return condition()
    }

    /** a two second sine written into the app's own cache, so nothing here depends on the network */
    private fun localTrack(): java.io.File {
        val f = java.io.File(ctx.cacheDir, "stop-audit.wav")
        if (f.exists() && f.length() > 1000) return f
        val rate = 44100
        val samples = rate * 2
        val data = java.io.ByteArrayOutputStream()
        val d = java.io.DataOutputStream(java.io.BufferedOutputStream(data))
        fun le16(v: Int) { d.write(v and 0xFF); d.write((v shr 8) and 0xFF) }
        fun le32(v: Int) { le16(v and 0xFFFF); le16((v shr 16) and 0xFFFF) }
        d.writeBytes("RIFF"); le32(36 + samples * 2); d.writeBytes("WAVEfmt "); le32(16); le16(1); le16(1)
        le32(rate); le32(rate * 2); le16(2); le16(16); d.writeBytes("data"); le32(samples * 2)
        for (i in 0 until samples) {
            val v = (Math.sin(2.0 * Math.PI * 440.0 * i / rate) * 8000).toInt()
            le16(v)
        }
        d.flush(); d.close()
        f.writeBytes(data.toByteArray())
        return f
    }

    /** starts playback through the same call a person's tap makes, from the local file */
    private fun startPlayback(): Boolean {
        val file = localTrack()
        val ref = MediaRef(file.absolutePath, "Stop audit", "audit", "", "0:02", true)
        inst.runOnMainSync { PlayQueue.playNow(ctx, ref) }
        return waitUntil(45) { soundPlaying() }
    }

    private fun action(name: String) {
        runCatching {
            val i = android.content.Intent(ctx, PlaybackService::class.java).setAction(name)
            androidx.core.content.ContextCompat.startForegroundService(ctx, i)
        }
        Thread.sleep(2500)
    }

    /** the app is re-entered the way a person re-enters it: the main screen comes back to the front */
    private fun reenter() {
        runCatching { ActivityScenario.launch(MainActivity::class.java).use { Thread.sleep(7000) } }
        Thread.sleep(2000)
    }

    private fun killService() {
        shell("am stop-service dfast.app/.services.PlaybackService")
        Thread.sleep(1500)
    }

    @Test
    fun pauseThenReenterStaysQuiet() {
        assumeTrue("playback never started on this runner", startPlayback())
        action("dfast.toggle")            // the notification's and the lock screen's pause
        assertTrue("the pause did not stop the sound", waitUntil(15) { !soundPlaying() })
        killService()                     // the service goes away, exactly what made it come back before
        reenter()
        val quiet = !soundPlaying()
        done("notification-pause", quiet)
        assertTrue("sound came back after a pause and a re-entry", quiet)
    }

    @Test
    fun inAppPauseThenReenterStaysQuiet() {
        assumeTrue("playback never started on this runner", startPlayback())
        inst.runOnMainSync { PlaybackService.player?.let { PlayQueue.togglePlay(it) } }
        assertTrue("the in-app pause did not stop the sound", waitUntil(15) { !soundPlaying() })
        killService()
        reenter()
        val quiet = !soundPlaying()
        done("in-app-pause", quiet)
        assertTrue("sound came back after an in-app pause and a re-entry", quiet)
    }

    @Test
    fun closeThenReenterStaysQuiet() {
        assumeTrue("playback never started on this runner", startPlayback())
        action("dfast.quit")              // the close (x): stop and forget the queue
        assertTrue("the close did not stop the sound", waitUntil(15) { !soundPlaying() })
        killService()
        reenter()
        val quiet = !soundPlaying()
        done("close-x", quiet)
        assertTrue("sound came back after the close and a re-entry", quiet)
    }

    @Test
    fun aKilledServiceWithNothingStoppedStillRestores() {
        assumeTrue("playback never started on this runner", startPlayback())
        killService()                     // killed while nothing was stopped: the case that must keep working
        reenter()
        val restored = waitUntil(30) { soundPlaying() }
        done("killed-service-restores", restored)
        assertTrue("a service killed while nothing was stopped did not restore", restored)
    }
}
