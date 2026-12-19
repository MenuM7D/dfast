package dfast.app

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dfast.app.services.PlaybackService
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The foreground contract of PlaybackService, on whatever Android version the device runs.
 *
 * Android kills the app with a RemoteServiceException when a startForegroundService() is not followed by
 * startForeground() within about five seconds. v1.0.3 skipped startForeground whenever the player already held
 * media items and was not playing yet (a restored queue, or a stream still preparing), which is the state these
 * tests put the service in. A crash here kills the app process, and the test runs in that process, so a passing
 * run is the proof that the contract was satisfied.
 *
 * The media files are dummies: these tests check the foreground contract and that nothing crashes, not decoding.
 */
@RunWith(AndroidJUnit4::class)
class PlaybackForegroundTest {

    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private var scenario: ActivityScenario<MainActivity>? = null

    /**
     * The app asks for its runtime permissions when MainActivity starts, and the system dialog that follows pauses the
     * activity. ActivityScenario waits for an idle, resumed activity, so the dialog made the launch itself time out -
     * the harness measuring the dialog instead of the app. Granting everything the manifest declares, before the
     * activity is launched, is what makes this test measure the app. Nothing here weakens an assertion: the tests still
     * have to see the notification within 3 s and still keep it past the five-second window.
     */
    private fun grantDeclaredRuntimePermissions() {
        val pm = ctx.packageManager
        val info = pm.getPackageInfo(ctx.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        info.requestedPermissions?.forEach { name ->
            val dangerous = runCatching {
                (pm.getPermissionInfo(name, 0).protectionLevel and
                    android.content.pm.PermissionInfo.PROTECTION_MASK_BASE) == android.content.pm.PermissionInfo.PROTECTION_DANGEROUS
            }.getOrDefault(false)
            if (dangerous) runCatching { ui.executeShellCommand("pm grant ${ctx.packageName} $name").close() }
        }
    }

    private fun seedSavedQueue(): List<File> {
        val files = (1..2).map { i ->
            File(ctx.cacheDir, "fg_test_$i.mp3").apply { writeBytes(ByteArray(4096)) }
        }
        val items = JSONArray()
        files.forEachIndexed { i, f ->
            items.put(
                JSONObject()
                    .put("id", f.absolutePath)
                    .put("uri", Uri.fromFile(f).toString())
                    .put("title", "foreground test $i")
                    .put("artist", "foreground test")
                    .put("art", "")
            )
        }
        val root = JSONObject()
            .put("items", items)
            .put("index", 0)
            .put("pos", 0L)
            .put("shuffle", false)
            .put("repeat", 0)
        ctx.getSharedPreferences("dfast_queue", Context.MODE_PRIVATE)
            .edit().putString("queue_v1", root.toString()).commit()
        return files
    }

    private fun hasPlaybackNotification(): Boolean {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return nm.activeNotifications.any { it.id == 1001 }
    }

    private fun waitForPlaybackNotification(timeoutMs: Long): Boolean {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            if (hasPlaybackNotification()) return true
            Thread.sleep(100)
        }
        return hasPlaybackNotification()
    }

    private fun startQueue(files: List<File>) {
        PlaybackService.playQueue(
            ctx,
            files.mapIndexed { i, f ->
                PlaybackService.Companion.QueueItem(Uri.fromFile(f).toString(), "foreground test $i", "foreground test", "")
            },
            0
        )
    }

    @After
    fun tearDown() {
        runCatching { PlaybackService.stop(ctx) }
        runCatching { scenario?.close() }
    }

    /** A play that arrives while a saved queue is already in the player must still reach startForeground. */
    @Test
    fun playWithASavedQueueReachesForeground() {
        grantDeclaredRuntimePermissions()
        val files = seedSavedQueue()
        assertTrue("saved queue was not written", dfast.app.util.QueueStore.hasSaved(ctx))
        scenario = ActivityScenario.launch(MainActivity::class.java)
        startQueue(files)
        assertTrue("no playback notification within 3s: startForeground was never reached", waitForPlaybackNotification(3000))
        Thread.sleep(7000) // past the five-second window the system allows
        assertTrue("playback notification vanished inside the window", hasPlaybackNotification())
    }

    /** Tap a song then close: the close must not cut the start inside its five-second window, and must leave no card. */
    @Test
    fun closeRightAfterPlayDoesNotTripTheContract() {
        grantDeclaredRuntimePermissions()
        val files = seedSavedQueue()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        startQueue(files)
        PlaybackService.stop(ctx) // the close (x) button, immediately after the start
        Thread.sleep(7000)
        // reaching this line at all means the system did not kill the process for a missing startForeground
        assertFalse("the close left its notification behind", hasPlaybackNotification())
    }
}
