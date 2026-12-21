package dfast.app

import android.content.Intent
import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * The light and dark theme audit for the CI emulator: every screen the app can open without a network, photographed
 * in both themes so a person can read what the app actually drew instead of taking a summary on trust.
 *
 * A step that fails is logged with its own name and the walk continues, because one slow screen must not cost the
 * later ones their picture. What is missing shows up as a missing picture and a warning line, never as a quiet pass.
 */
@RunWith(AndroidJUnit4::class)
class ThemeAuditTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext
    private val dir: File get() = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "shots").apply { mkdirs() }

    @Test fun lightTheme() = audit("light", "Light", AppCompatDelegate.MODE_NIGHT_NO)

    @Test fun darkTheme() = audit("dark", "Dark", AppCompatDelegate.MODE_NIGHT_YES)

    private fun audit(tag: String, theme: String, night: Int) {
        PreferenceManager.getDefaultSharedPreferences(ctx).edit()
            .putString("dfast_theme", theme)
            .putString("orbit_palette", "black")
            .putString("theme_accent", "dfast")
            .putBoolean("high_contrast", false)
            .commit()
        inst.runOnMainSync { AppCompatDelegate.setDefaultNightMode(night) }
        grantStorage()
        Thread.sleep(1500)

        scenario(MainActivity::class.java) { it, s ->
            dismissOverlays(s)
            s(5000)
            shot("$tag-01-home-open")
            // the tab strip is tapped the way a person taps it: on the tab's own node, by its name, because
            // selecting the tab in code does not move the strip and the picture then shows the old tab
            for ((i, label) in listOf("Search", "YouTube", "Music", "SoundCloud").withIndex()) {
                step("tab-$label") { tapTab(label) }
                s(9000)
                shot("$tag-0${i + 2}-home-${label.lowercase()}")
            }
        }

        screen("$tag-05-search-results-youtube") {
            Intent(ctx, dfast.app.ui.play.SearchResultsActivity::class.java)
                .putExtra("query", "lofi").putExtra("engine", "ytsearch")
        }
        screen("$tag-06-search-results-soundcloud") {
            Intent(ctx, dfast.app.ui.play.SearchResultsActivity::class.java)
                .putExtra("query", "lofi").putExtra("engine", "scsearch")
        }
        screen("$tag-07-channel-page") {
            Intent(ctx, dfast.app.ui.play.SearchResultsActivity::class.java)
                .putExtra("channel_url", "https://www.youtube.com/@YouTube")
                .putExtra("channel_name", "YouTube").putExtra("engine", "ytsearch")
        }
        screen("$tag-08-playlist-page") {
            Intent(ctx, dfast.app.ui.play.SearchResultsActivity::class.java)
                .putExtra("playlist_url", "https://music.youtube.com/playlist?list=PLBCF2DAC6FFB574DE")
                .putExtra("engine", "ytsearchmusic")
        }
        screen("$tag-09-album-page") {
            Intent(ctx, dfast.app.ui.play.MusicAlbumActivity::class.java)
                .putExtra("album_id", "MPREb_4pL8gzRtw1p")
                .putExtra("title", "Album").putExtra("artist", "Artist").putExtra("thumb", "")
        }
        screen("$tag-10-player-audio") {
            Intent(ctx, dfast.app.ui.play.PlayerActivity::class.java)
                .putExtra("url", "https://www.youtube.com/watch?v=dQw4w9WgXcQ")
                .putExtra("title", "Test song").putExtra("author", "Test channel")
                .putExtra("thumb", "").putExtra("duration", "3:32").putExtra("audio", true)
        }
        screen("$tag-11-library") { Intent(ctx, dfast.app.ui.play.LibraryHubActivity::class.java) }
        screen("$tag-12-settings") { Intent(ctx, dfast.app.ui.more.settings.SettingsActivity::class.java) }
        screen("$tag-13-sites") { Intent(ctx, dfast.app.ui.play.SitesActivity::class.java) }

        android.util.Log.i("ThemeAudit", "audit $tag finished, shots: " + dir.list()?.sorted()?.joinToString(" "))
    }

    /** launches one activity, waits for it to settle, and photographs it; a screen that will not open is named */
    private fun screen(name: String, wait: Long = 12000, intent: () -> Intent) {
        step(name) {
            ActivityScenario.launch<android.app.Activity>(intent()).use {
                Thread.sleep(wait)
                shot(name)
            }
        }
    }

    private fun scenario(cls: Class<out android.app.Activity>, body: (ActivityScenario<out android.app.Activity>, (Long) -> Unit) -> Unit) {
        step(cls.simpleName) {
            ActivityScenario.launch<android.app.Activity>(Intent(ctx, cls)).use { sc ->
                body(sc) { ms -> Thread.sleep(ms) }
            }
        }
    }

    private fun step(name: String, body: () -> Unit) {
        try {
            body()
        } catch (t: Throwable) {
            android.util.Log.w("ThemeAudit", "step $name did not happen: ${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun grantStorage() {
        runCatching {
            val pfd = inst.uiAutomation.executeShellCommand(
                "pm grant dfast.app android.permission.WRITE_EXTERNAL_STORAGE; " +
                    "pm grant dfast.app android.permission.READ_EXTERNAL_STORAGE; echo granted"
            )
            java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
            pfd.close()
        }
    }

    /** the storage dialog and the release-notes sheet both open over the home screen on a fresh install */
    private fun dismissOverlays(s: (Long) -> Unit) {
        step("dismiss-storage") { dismissSystemDialog() }
        s(1200)
        step("dismiss-notes") {
            clickAny(listOf("OK", "Ok", "حسناً", "حسنًا", "تم", "موافق", "Later", "لاحقًا", "Close", "إغلاق"))
        }
        s(1200)
        step("dismiss-storage-2") { dismissSystemDialog() }
        clickAny(listOf("OK", "Ok", "حسناً", "حسنًا", "تم", "موافق", "Later", "لاحقًا", "Close", "إغلاق"))
        s(1000)
    }

    /** taps a home tab by its own name, whether the strip shows it as a word or names it in its description */
    private fun tapTab(label: String): Boolean {
        val byDesc = clickByDesc(listOf(label))
        if (byDesc) return true
        return clickAny(listOf(label))
    }

    private fun clickByDesc(wanted: List<String>): Boolean {
        var clicked = false
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || clicked) return
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            if (d in wanted) {
                clicked = n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(inst.uiAutomation.rootInActiveWindow)
        return clicked
    }

    private fun dismissSystemDialog(): Boolean {
        val wanted = setOf("ALLOW", "Allow", "السماح", "سماح")
        var clicked = false
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || clicked) return
            val t = n.text?.toString()?.trim().orEmpty()
            if (t in wanted) {
                clicked = n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(inst.uiAutomation.rootInActiveWindow)
        return clicked
    }

    private fun clickAny(wanted: List<String>): Boolean {
        var clicked = false
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || clicked) return
            val t = n.text?.toString()?.trim().orEmpty()
            if (t in wanted) {
                clicked = n.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(inst.uiAutomation.rootInActiveWindow)
        return clicked
    }

    private fun shot(name: String) {
        val bmp: Bitmap = inst.uiAutomation.takeScreenshot()
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
        val out = File(dir, "$name.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        assertTrue("the screenshot $name was not written to ${dir.absolutePath}", out.length() > 1000)
        runCatching {
            val pfd = inst.uiAutomation.executeShellCommand(
                "mkdir -p /sdcard/dfast-shots; cp '${out.absolutePath}' /sdcard/dfast-shots/$name.png; echo done"
            )
            java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
            pfd.close()
        }
        post(name, copy)
        copy.recycle()
    }

    /** the picture also travels on logcat, wide enough to read a label and its contrast, split into whole lines */
    private fun post(name: String, src: Bitmap) {
        val width = 600
        val height = (src.height * width / src.width).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, width, height, true)
        val bos = java.io.ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 50, bos)
        small.recycle()
        val b64 = android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP)
        var i = 0
        var part = 0
        while (i < b64.length) {
            val end = minOf(i + 700, b64.length)
            android.util.Log.i("MoodGridShot", "$name $part ${b64.substring(i, end)}")
            i = end; part++
        }
        android.util.Log.i("MoodGridShot", "$name END $part")
    }
}
