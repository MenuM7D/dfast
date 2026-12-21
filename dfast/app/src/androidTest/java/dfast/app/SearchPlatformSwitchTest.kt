package dfast.app

import android.content.Intent
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Reproduction for the search platform switch, in both directions. A results page is opened with a query in the box,
 * the platform is changed from the search bar, and the page is photographed before, during and after so the query box
 * and the rows can be read from the frames. Nothing here is a product change: this is the harness branch.
 */
@RunWith(AndroidJUnit4::class)
class SearchPlatformSwitchTest {
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = instr.targetContext
    private val dir: File get() = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "shots").apply { mkdirs() }

    private fun shot(name: String) {
        val bmp = instr.uiAutomation.takeScreenshot()
        val copy = bmp.copy(Bitmap.Config.ARGB_8888, false)
        val out = File(dir, "$name.png")
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        post(name, copy)
    }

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

    private fun walk(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        fun visit(n: AccessibilityNodeInfo?) {
            if (n == null || found != null) return
            if (match(n)) { found = n; return }
            for (i in 0 until n.childCount) visit(n.getChild(i))
        }
        visit(instr.uiAutomation.rootInActiveWindow)
        return found
    }

    private fun clickByDesc(desc: String): Boolean {
        val n = walk { it.contentDescription?.toString()?.trim() == desc } ?: return false
        var t: AccessibilityNodeInfo? = n
        while (t != null && !t.isClickable) t = t.parent
        return t?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun clickByText(text: String): Boolean {
        val n = walk { it.text?.toString()?.trim() == text } ?: return false
        var t: AccessibilityNodeInfo? = n
        while (t != null && !t.isClickable) t = t.parent
        return t?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun fieldText(): String =
        walk { it.className?.toString()?.contains("EditText") == true }?.text?.toString().orEmpty()

    private fun hintShown(): Boolean = walk { it.text?.toString()?.trim() == ctx.getString(R.string.search_hint) } != null

    private fun rows(): Int {
        var n = 0
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val t = node.text?.toString()?.trim().orEmpty()
            if (t.length > 8 && t != ctx.getString(R.string.search_hint)) n++
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(instr.uiAutomation.rootInActiveWindow)
        return n
    }

    private fun label(value: String): String = dfast.app.ui.common.PlatformIndicator.label(ctx, value)

    private fun probe(from: String, toValue: String, prefix: String, query: String = "test") {
        runCatching {
            val intent = dfast.app.ui.play.SearchResultsActivity.intent(ctx, query, from)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }.onFailure { android.util.Log.w("MoodGridShots", "could not open results for $from: ${it.message}") }
        Thread.sleep(7000)
        shot("$prefix-1-before")
        android.util.Log.i("MoodGridShots", "$prefix before: field='${fieldText()}' hint=${hintShown()} rows=${rows()} indicator=${label(from)}")

        val opened = clickByDesc(label(from))
        Thread.sleep(1500)
        shot("$prefix-2-menu")
        android.util.Log.i("MoodGridShots", "$prefix indicator clicked=$opened label=${label(from)}")

        val picked = clickByText(label(toValue))
        Thread.sleep(5000)
        shot("$prefix-3-after")
        android.util.Log.i("MoodGridShots", "$prefix after: picked=$picked field='${fieldText()}' hint=${hintShown()} rows=${rows()}")

        runCatching { instr.uiAutomation.executeShellCommand("input keyevent 4").let { } }
        Thread.sleep(1200)
    }

    @Test
    fun switchingPlatformLosesTheQuery() {
        // the two directions he described: a Music search switched to SoundCloud, and the reverse
        probe("ytsearchmusic", "scsearch", "s10-music-to-soundcloud")
        probe("scsearch", "ytsearchmusic", "s11-soundcloud-to-music")
        // a pasted SoundCloud link must still reset: a link belongs to its own service and is never re-searched as words
        probe("scsearch", "ytsearchmusic", "s12-pasted-link", query = "https://soundcloud.com/officialchill/cafecito-chill")
    }
}
