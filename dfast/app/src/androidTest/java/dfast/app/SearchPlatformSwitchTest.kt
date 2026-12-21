package dfast.app

import android.content.Intent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Changing the platform from the results bar: the words he typed are searched again on the platform he chose, and a
 * pasted link is never carried across as words. Nothing of the old service may travel: no rows, no chips, no card.
 */
@RunWith(AndroidJUnit4::class)
class SearchPlatformSwitchTest {
    private val instr get() = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = instr.targetContext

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

    /** the page's own rows: long labels that are not the hint and not the bar */
    private fun rowCount(): Int {
        var n = 0
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val t = node.text?.toString()?.trim().orEmpty()
            if (t.length > 12 && t != ctx.getString(R.string.search_hint)) n++
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(instr.uiAutomation.rootInActiveWindow)
        return n
    }

    private fun awaitRows(seconds: Int = 45): Boolean {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            if (rowCount() >= 2) return true
            Thread.sleep(500)
        }
        return false
    }

    private fun label(value: String) = dfast.app.ui.common.PlatformIndicator.label(ctx, value)

    private fun openResults(q: String, engine: String) {
        val intent = dfast.app.ui.play.SearchResultsActivity.intent(ctx, q, engine)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        Thread.sleep(4000)
    }

    private fun switchTo(current: String, target: String) {
        assertTrue("the platform mark for ${label(current)} was not on the bar", clickByDesc(label(current)))
        Thread.sleep(1200)
        assertTrue("the platform menu did not offer ${label(target)}", clickByText(label(target)))
        Thread.sleep(6000)
    }

    @Test
    fun wordsAreSearchedAgainOnTheChosenPlatform() {
        // Music -> SoundCloud
        openResults("test", "ytsearchmusic")
        assertTrue("the Music results never drew", awaitRows())
        switchTo("ytsearchmusic", "scsearch")
        assertEquals("the words were thrown away by the switch", "test", fieldText())
        assertFalse("the idle hint was shown instead of results", hintShown())
        assertTrue("the same words did not come back on SoundCloud", awaitRows())
    }

    @Test
    fun theSameHoldsTheOtherWay() {
        // SoundCloud -> Music
        openResults("test", "scsearch")
        assertTrue("the SoundCloud results never drew", awaitRows())
        switchTo("scsearch", "ytsearchmusic")
        assertEquals("the words were thrown away by the switch", "test", fieldText())
        assertTrue("the same words did not come back on YouTube Music", awaitRows())
    }

    @Test
    fun aPastedLinkIsNotResearchedOnAnotherPlatform() {
        // a SoundCloud link stays SoundCloud's: switching platform must not turn it into words on Music
        openResults("https://soundcloud.com/officialchill/cafecito-chill", "scsearch")
        switchTo("scsearch", "ytsearchmusic")
        assertEquals("a link must not be carried across as words", "", fieldText())
        assertTrue("the new platform's idle hint must be shown", hintShown())
    }
}
