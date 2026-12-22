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

    /** starts a real track through the app's own path, from the service's own charts call - no taps, no fixed ids */
    private fun startPlayback(): Boolean {
        val tracks = runCatching {
            kotlinx.coroutines.runBlocking {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    dfast.app.util.SoundCloudCharts.fetch(5)
                }
            }
        }.getOrNull().orEmpty()
        val t = tracks.firstOrNull { it.url.isNotBlank() }
        assumeTrue("no track could be fetched on this runner", t != null)
        val ref = MediaRef(t!!.url, t.title, t.author, t.thumb, t.duration, true)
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
