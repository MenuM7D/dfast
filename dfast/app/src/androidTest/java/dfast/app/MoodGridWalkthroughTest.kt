package dfast.app

import android.graphics.Bitmap
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * A walkthrough for the CI emulator, not a shipped test: Music tab, the Explore entry, the moods and genres page,
 * one mood button, and a screenshot at every step so a person can read what the app actually drew.
 *
 * The labels are the service's own Arabic words, so a change in the app's copy would fail this test loudly instead
 * of quietly screenshotting the wrong screen.
 */
@RunWith(AndroidJUnit4::class)
class MoodGridWalkthroughTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = instrumentation.targetContext
    private val dir: File get() = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "shots").apply { mkdirs() }

    private fun shot(name: String) {
        val bmp: Bitmap = instrumentation.uiAutomation.takeScreenshot()
        val out = File(dir, "$name.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        // a screenshot that never reached the disk is worse than no screenshot: it makes a silent pass look like
        // evidence, so the file's own existence is asserted here
        assertTrue("the screenshot $name was not written to ${dir.absolutePath}", out.length() > 1000)
        // the test runner uninstalls the app when the run ends, which deletes its own external files dir: the copy
        // below lands in a plain sdcard folder through the shell, so it outlives the uninstall and can be pulled
        runCatching {
            val pfd = instrumentation.uiAutomation.executeShellCommand(
                "mkdir -p /sdcard/dfast-shots; cp '${out.absolutePath}' /sdcard/dfast-shots/$name.png; echo done"
            )
            // reading to the end of the command's output waits for it to finish; closing the descriptor alone does not,
            // which is why only the first screenshot ever reached the sdcard
            java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
            pfd.close()
        }
        android.util.Log.i("MoodGridShots", "wrote ${out.absolutePath} ${out.length()} bytes")
    }

    private fun waitFor(text: String, seconds: Int = 25) {
        val until = System.currentTimeMillis() + seconds * 1000L
        var found = false
        while (System.currentTimeMillis() < until) {
            found = try {
                onView(withText(text)).check { _, _ -> }.let { true }
            } catch (t: Throwable) { false }
            if (found) return
            Thread.sleep(500)
        }
        assertTrue("'$text' never appeared on screen", found)
    }

    @Test
    fun theMoodGridDrawsAndOneButtonOpensItsPage() {
        ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(4000)
            shot("01-home")

            onView(withText(ctx.getString(R.string.o_tab_music))).perform(click())
            Thread.sleep(6000)
            shot("02-music-tab")

            waitFor(ctx.getString(R.string.o_music_explore), 20)
            onView(withText(ctx.getString(R.string.o_music_explore))).perform(click())
            Thread.sleep(8000)
            shot("03-explore")

            waitFor("النوع الموسيقي والمزاج", 30)
            shot("04-explore-buttons")
            onView(withText("النوع الموسيقي والمزاج")).perform(click())
            Thread.sleep(8000)
            shot("05-moods-and-genres")

            waitFor("أثناء التنقل", 30)
            shot("06-mood-grid")
            onView(withText("أثناء التنقل")).perform(click())
            Thread.sleep(10000)
            shot("07-category-page")
        }
    }
}
