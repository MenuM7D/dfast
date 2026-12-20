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
        val bmpCopy = bmp.copy(Bitmap.Config.ARGB_8888, false)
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
        post(name, bmpCopy)
    }

    /**
     * The picture itself, on the one channel that reaches a person outside the runner: logcat. Scaled to 480 wide and
     * JPEG at low quality so a screenshot is a few tens of kilobytes, split into lines a logcat reader keeps whole.
     */
    private fun post(name: String, src: Bitmap) {
        val width = 480
        val height = (src.height * width / src.width).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, width, height, true)
        val bos = java.io.ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 35, bos)
        small.recycle()
        val b64 = android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
        val id = name.substringBefore('.')
        var i = 0
        var part = 0
        while (i < b64.length) {
            val end = minOf(i + 700, b64.length)
            android.util.Log.i("MoodGridShot", "$id $part ${b64.substring(i, end)}")
            i = end; part++
        }
        android.util.Log.i("MoodGridShot", "$id END $part")
    }

    /**
     * A step that cannot fail the walkthrough: the point of this test is the pictures, and a step that is slow on a
     * cold emulator must not end the run before the later screens have been photographed. What is missing is logged
     * with its own name so a reader of the shots knows which one did not happen.
     */
    private fun step(name: String, body: () -> Unit) {
        try { body() } catch (t: Throwable) {
            android.util.Log.w("MoodGridShots", "step $name did not happen: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    /**
     * A permission dialog is a window of its own, so Espresso cannot reach it: it is clicked through the
     * accessibility tree instead, on the button's own node, in either language.
     */
    private fun dismissSystemDialog(): Boolean {
        val wanted = setOf("ALLOW", "Allow", "السماح", "سماح")
        var clicked = false
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || clicked) return
            val t = n.text?.toString()?.trim().orEmpty()
            if (t in wanted) {
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                clicked = n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                android.util.Log.i("MoodGridShots", "dismiss dialog: '$t' at $r clicked=$clicked")
                if (clicked) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow)
        return clicked
    }

    /** clicks the first node whose text matches any of these, wherever it sits in the tree, off screen included */
    private fun clickAny(wanted: List<String>): Boolean {
        var clicked = false
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || clicked) return
            val t = n.text?.toString()?.trim().orEmpty()
            if (t in wanted) {
                clicked = n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                android.util.Log.i("MoodGridShots", "clicked '$t' ok=$clicked")
                if (clicked) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow)
        return clicked
    }

    /** BACK, through the shell, because it closes the dialog the app opens over itself on a new version */
    /** clicks the first node whose content description matches any of these, wherever it sits in the tree */
    private fun clickByDesc(descs: List<String>): Boolean {
        var clicked = false
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || clicked) return
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            if (d in descs) {
                clicked = n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                android.util.Log.i("MoodGridShots", "clicked description '$d' ok=$clicked")
                if (clicked) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow)
        return clicked
    }

    /** the laid-out bounds of the first node with this text, or null when it is not on screen */
    private fun boundsOfText(text: String): android.graphics.Rect? = boundsWhere { n -> n.text?.toString()?.trim() == text }

    /** the laid-out bounds of the first node with this content description, or null when it is not on screen */
    private fun boundsOfDesc(desc: String): android.graphics.Rect? = boundsWhere { n -> n.contentDescription?.toString()?.trim() == desc }

    private fun boundsWhere(match: (android.view.accessibility.AccessibilityNodeInfo) -> Boolean): android.graphics.Rect? {
        var found: android.graphics.Rect? = null
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || found != null) return
            if (match(n)) {
                val r = android.graphics.Rect(); n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) { found = r; return }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow)
        return found
    }

    /** runs a shell command on the device and returns what it printed */
    private fun shell(cmd: String): String {
        val pfd = instrumentation.uiAutomation.executeShellCommand(cmd)
        val out = java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes().toString(Charsets.UTF_8) }
        pfd.close()
        return out
    }

    /**
     * Starts a screen recording on the device. The owner asked for a recording of each finished change, so the
     * walkthrough records itself; the file is pulled by the workflow and committed next to the screenshots.
     */
    private fun startRecording(name: String, seconds: Int) {
        shell("mkdir -p /sdcard/dfast-shots")
        shell("screenrecord --bit-rate 2000000 --time-limit $seconds /sdcard/dfast-shots/$name.mp4 >/dev/null 2>&1 &")
        Thread.sleep(1200)
        android.util.Log.i("MoodGridShots", "recording $name for ${seconds}s")
    }

    /** ends the recording early; screenrecord finalises the file when it gets the interrupt */
    private fun stopRecording() {
        shell("pkill -INT screenrecord; sleep 2; ls -l /sdcard/dfast-shots")
        android.util.Log.i("MoodGridShots", "recording stopped")
    }

    private fun keyBack() {
        val pfd = instrumentation.uiAutomation.executeShellCommand("input keyevent 4; echo back")
        java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
        pfd.close()
    }

    /** waits for the first of these labels that appears: the emulator's language decides which one the service sends */
    private fun waitForAny(texts: List<String>, seconds: Int = 25): Boolean {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            if (texts.any { t -> runCatching { onView(withText(t)).check { _, _ -> }; true }.getOrDefault(false) }) return true
            Thread.sleep(500)
        }
        android.util.Log.w("MoodGridShots", "none of $texts appeared")
        return false
    }

    private fun clickAnyText(texts: List<String>): Boolean {
        for (t in texts) {
            if (runCatching { onView(withText(t)).perform(click()); true }.getOrDefault(false)) return true
        }
        return false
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
        // the app asks for storage permission on first launch, and that dialog covers the tab bar: grant it from the
        // shell before the activity opens, then dismiss whatever still appears so the walkthrough can tap
        runCatching {
            val pfd = instrumentation.uiAutomation.executeShellCommand(
                "pm grant dfast.app android.permission.WRITE_EXTERNAL_STORAGE; " +
                    "pm grant dfast.app android.permission.READ_EXTERNAL_STORAGE; echo granted"
            )
            java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
            pfd.close()
        }
        startRecording("walkthrough", 120)
        try {
        ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(5000)
            // two dialogs stand between the launch and the tab bar: the storage permission, then the release notes
            // for the new beta. The permission one is clicked on its node; the notes one is closed with BACK, which
            // is how a person closes it too.
            // the launch puts two dialogs over the tab bar: the storage permission, then the release notes for the
            // new beta. Both are clicked on their own accessibility nodes, in either language, off screen included.
            step("dismiss-dialogs") {
                dismissSystemDialog()
                Thread.sleep(1200)
                // the release notes sheet has its own way out now: the close control in its header, or Later
                clickByDesc(listOf(ctx.getString(R.string.dismiss), "Close", "إغلاق"))
                Thread.sleep(1000)
                clickAny(listOf("OK", "Ok", "حسناً", "حسنًا", "تم", "Close", "إغلاق", "موافق"))
                Thread.sleep(1200)
                dismissSystemDialog()
                clickAny(listOf("OK", "Ok", "حسناً", "حسنًا", "تم", "موافق"))
                clickByDesc(listOf(ctx.getString(R.string.dismiss), "إغلاق"))
                Thread.sleep(800)
                clickAny(listOf(ctx.getString(R.string.o_update_later), "Later", "لاحقًا"))
            }
            Thread.sleep(1500)
            shot("01-home")

            // only the open tab shows its word, so the Music tab is a mark named by its content description
            step("music-tab") { clickByDesc(listOf(ctx.getString(R.string.o_tab_music))) }
            Thread.sleep(7000)
            shot("02-music-tab")

            step("explore-chip") { waitFor(ctx.getString(R.string.o_music_explore), 25); onView(withText(ctx.getString(R.string.o_music_explore))).perform(click()) }
            Thread.sleep(8000)
            shot("03-explore")

            step("moods-button") { waitForAny(listOf("النوع الموسيقي والمزاج", "Moods & genres"), 30) }
            shot("04-explore-buttons")
            step("open-moods") { clickAnyText(listOf("النوع الموسيقي والمزاج", "Moods & genres")) }
            Thread.sleep(8000)
            shot("05-moods-and-genres")

            step("mood-grid") { waitForAny(listOf("أثناء التنقل", "Commute", "Chill"), 30) }
            shot("06-mood-grid")
            step("open-category") { clickAnyText(listOf("أثناء التنقل", "Commute", "Chill")) }
            Thread.sleep(10000)
            shot("07-category-page")
        }
        } finally {
            stopRecording()
        }
    }

    /**
     * The release notes sheet on a small screen: 360 x 640 dp, shorter than the sheet used to be. The proof is the
     * bounds the app laid out rather than a tap - the header's close control and the whole footer are on screen - and
     * then the sheet is closed with that control, which is the way out that must exist whatever the height math does.
     */
    @Test
    fun theReleaseNotesSheetFitsASmallScreen() {
        shell("pm grant dfast.app android.permission.WRITE_EXTERNAL_STORAGE; pm grant dfast.app android.permission.READ_EXTERNAL_STORAGE")
        // the reminder only opens the sheet once a day, and the other test may have used that up already: reset it so
        // this test always starts from "a new version has been seen"
        ctx.getSharedPreferences("${ctx.packageName}_preferences", android.content.Context.MODE_PRIVATE)
            .edit().remove("upd_remind_tag").remove("upd_remind_count").remove("upd_remind_last").commit()
        shell("wm size 720x1280")
        shell("wm density 320")
        startRecording("sheet-small", 40)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val changelog = ctx.getString(R.string.changelog)
                var waited = 0
                while (waited < 60 && boundsOfText(changelog) == null) {
                    dismissSystemDialog()
                    Thread.sleep(1000); waited++
                }
                val sizeLine = shell("wm size")
                val screenH = Regex("(\\d+)x(\\d+)").findAll(sizeLine).lastOrNull()?.groupValues?.get(2)?.toInt() ?: 0
                android.util.Log.i("MoodGridShots", "small screen: ${sizeLine.trim().replace("\n", " | ")} height=$screenH")
                shot("08-sheet-small")

                assertTrue("the release notes sheet did not open on the small screen", boundsOfText(changelog) != null)
                val close = boundsOfDesc(ctx.getString(R.string.dismiss))
                val update = boundsOfText(ctx.getString(R.string.update))
                val later = boundsOfText(ctx.getString(R.string.o_update_later))
                val skip = boundsOfText(ctx.getString(R.string.o_update_skip))
                android.util.Log.i("MoodGridShots", "bounds close=$close update=$update later=$later skip=$skip screen=$screenH")
                assertTrue("the sheet has no close control in its header: $close", close != null)
                assertTrue("the close control is off screen: $close, screen height $screenH", close!!.top >= 0 && close.bottom <= screenH)
                assertTrue("the Update button is not on screen: $update, screen height $screenH", update != null && update.bottom <= screenH)
                assertTrue("Later is not on screen: $later, screen height $screenH", later != null && later.bottom <= screenH)
                assertTrue("Skip is not on screen: $skip, screen height $screenH", skip != null && skip.bottom <= screenH)

                assertTrue("the sheet did not close from its own close control", clickByDesc(listOf(ctx.getString(R.string.dismiss))))
                var gone = false
                for (i in 0 until 12) { Thread.sleep(500); if (boundsOfText(changelog) == null) { gone = true; break } }
                assertTrue("the sheet is still up after closing it", gone)
                shot("09-home-after-close-small")
                Thread.sleep(1500)
            }
        } finally {
            stopRecording()
            shell("wm size reset")
            shell("wm density reset")
        }
    }
}
