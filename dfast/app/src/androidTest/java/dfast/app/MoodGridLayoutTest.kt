package dfast.app

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The mood and genre page draws a two-column grid of buttons under the service's own two headings.
 *
 * This is the check that outlives any screenshot: it reads the bounds the app actually laid out and requires the
 * arrangement the site draws - two columns, buttons sharing a row, under the two headings the service sends. If a
 * label wraps or a column is clipped by a later change, the bounds move and this fails.
 *
 * Two things used to make this fail before it measured anything. The update sheet opens by itself over Home, covering
 * the tab bar, so the first tap landed on the sheet and Espresso reported "No activities in stage RESUMED"; it is now
 * closed (from the fragment, since its Dismiss button can sit below the fold) before any tap. And the service answers
 * in the app's own language - hl follows the device locale - so on the English emulator the page says "Moods & genres"
 * and "Genres", not the Arabic labels this test used to require.
 */
@RunWith(AndroidJUnit4::class)
class MoodGridLayoutTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val instr get() = InstrumentationRegistry.getInstrumentation()

    /** the service's own words, in the two languages the app asks for */
    private val exploreLabels = listOf("Moods & genres", "النوع الموسيقي والمزاج")
    private val firstHeadings = listOf("Moods & moments", "المزاج واللحظات المميزة")
    private val secondHeadings = listOf("Genres", "الأنواع الموسيقية")

    /** a tap on the first node carrying this text; accessibility first, Espresso as the fallback */
    private fun tap(text: String) {
        val node = findNode(text)
        if (node != null && clickNode(node)) return
        onView(withText(text)).perform(click())
    }

    private fun findNode(text: String): AccessibilityNodeInfo? {
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.text?.toString()?.trim() == text) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(instr.uiAutomation.rootInActiveWindow)
    }

    private fun findNodeByDescription(desc: String): AccessibilityNodeInfo? {
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (n.contentDescription?.toString()?.trim() == desc) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return walk(instr.uiAutomation.rootInActiveWindow)
    }

    /** clicks the node, or the nearest ancestor that accepts a click - a chip's label is often not the clickable view */
    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        return target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    /** taps the first node carrying this content description: the tab strip names its marks that way */
    private fun tapByDescription(desc: String): Boolean {
        val node = findNodeByDescription(desc) ?: return false
        return clickNode(node)
    }

    private fun await(text: String, seconds: Int = 30): Boolean {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            if (nodeBounds(text) != null) return true
            Thread.sleep(500)
        }
        return false
    }

    /** the first label of the list that is on the page, so the assertions below stay in one language */
    private fun awaitAny(labels: List<String>, seconds: Int = 40): String? {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            for (l in labels) if (nodeBounds(l) != null) return l
            Thread.sleep(500)
        }
        return null
    }

    /** the on-screen bounds of the first node whose text matches, read from the live accessibility tree */
    private fun nodeBounds(text: String): Rect? {
        var found: Rect? = null
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || found != null) return
            val t = n.text?.toString()?.trim()
            if (t == text) {
                val r = Rect(); n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) { found = r; return }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instr.uiAutomation.rootInActiveWindow)
        return found
    }

    private fun texts(): List<Pair<String, Rect>> {
        val out = ArrayList<Pair<String, Rect>>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            val t = n.text?.toString()?.trim()
            if (!t.isNullOrEmpty()) {
                val r = Rect(); n.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) out.add(t to r)
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instr.uiAutomation.rootInActiveWindow)
        return out
    }

    private fun awaitResumed(scenario: ActivityScenario<MainActivity>, seconds: Int = 60): Boolean {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            // the app asks for storage permission on its first launch, and a permission dialog is another activity:
            // ours sits PAUSED behind it until somebody answers, so it is answered here instead of waited out
            dismissSystemDialog()
            if (scenario.state == Lifecycle.State.RESUMED) return true
            Thread.sleep(250)
        }
        return false
    }

    /** answers a system permission dialog on its own node: it is another app's window, so Espresso cannot reach it */
    private fun dismissSystemDialog(): Boolean {
        val wanted = setOf("ALLOW", "Allow", "السماح", "سماح")
        var clicked = false
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || clicked) return
            if (n.text?.toString()?.trim().orEmpty() in wanted) {
                clicked = n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (clicked) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instr.uiAutomation.rootInActiveWindow)
        return clicked
    }

    /** grants the storage permissions the app asks for on first launch, so no dialog stands between us and the tab bar */
    private fun grantStorage() {
        val pfd = instr.uiAutomation.executeShellCommand(
            "pm grant ${ctx.packageName} android.permission.WRITE_EXTERNAL_STORAGE; " +
                "pm grant ${ctx.packageName} android.permission.READ_EXTERNAL_STORAGE; echo granted"
        )
        java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
        pfd.close()
    }

    /** dismisses every showing dialog fragment; returns how many were closed */
    private fun dismissDialogs(scenario: ActivityScenario<MainActivity>): Int {
        var closed = 0
        scenario.onActivity { act ->
            val queue = ArrayDeque<Fragment>()
            act.supportFragmentManager.fragments.forEach { queue.add(it) }
            while (queue.isNotEmpty()) {
                val f = queue.removeFirst()
                try { f.childFragmentManager.fragments.forEach { queue.add(it) } } catch (_: Exception) { }
                if (f is DialogFragment && f.dialog?.isShowing == true) { f.dismissNow(); closed++ }
            }
        }
        return closed
    }

    /**
     * The release notes sheet is a dialog of its own, not a fragment, so it is closed through its own controls: the
     * close control in its header, or Later. Either one is a real way out; neither is reached by a coordinate.
     */
    private fun closeReleaseNotes(): Boolean {
        val close = findNodeByDescription(ctx.getString(R.string.dismiss)) ?: findNode("Close")
        if (close != null && clickNode(close)) return true
        val later = findNode(ctx.getString(R.string.o_update_later))
        return later != null && clickNode(later)
    }

    /**
     * The update sheet opens by itself over Home and covers the tab bar. It is closed here, from its fragment or its
     * own controls, because its Dismiss button can be laid out below the bottom of the screen and a tap would miss it.
     */
    private fun closeChangelog(scenario: ActivityScenario<MainActivity>) {
        var quiet = 0
        val until = System.currentTimeMillis() + 30_000L
        while (System.currentTimeMillis() < until && quiet < 2) {
            val closed = dismissDialogs(scenario) + (if (closeReleaseNotes()) 1 else 0)
            quiet = if (closed == 0) quiet + 1 else 0
            Thread.sleep(700)
        }
        // the sheet is only drawn once the update check has answered, so give that a moment before the first tap
        repeat(4) { if (dismissDialogs(scenario) + (if (closeReleaseNotes()) 1 else 0) > 0) Thread.sleep(700) }
    }

    /** scrolls the page forward until this text is laid out, so a heading below the first screen can be checked */
    private fun scrollUntil(text: String, tries: Int = 12): Boolean {
        if (nodeBounds(text) != null) return true
        repeat(tries) {
            if (!scrollForward()) return false
            Thread.sleep(600)
            if (nodeBounds(text) != null) return true
        }
        return false
    }

    /** one scroll of the page's own scrolling container, through the accessibility action, never a coordinate */
    private fun scrollForward(): Boolean {
        var done = false
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || done) return
            if (n.isScrollable) {
                done = n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                if (done) return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instr.uiAutomation.rootInActiveWindow)
        return done
    }

    @Test
    fun theMoodGridDrawsTwoColumnsUnderTheServicesOwnHeadings() {
        // the app asks for storage permission on first launch; granting it from the shell keeps that dialog from
        // taking the activity out of RESUMED and leaving it there
        grantStorage()
        // the notification permission sheet is a second dialog on API 33+; asking is done, so it never interrupts
        ctx.getSharedPreferences("${ctx.packageName}_preferences", Context.MODE_PRIVATE)
            .edit().putBoolean("upd_notif_asked", true).commit()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            assertTrue("the activity never reached RESUMED", awaitResumed(scenario, 60))
            closeChangelog(scenario)

            // only the open tab shows its word, so the Music tab is a mark: it is named by its content description
            assertTrue("the Music tab could not be tapped", tapByDescription(ctx.getString(R.string.o_tab_music)))
            assertTrue("the Music tab did not show its Explore entry", await(ctx.getString(R.string.o_music_explore), 30))
            closeChangelog(scenario)

            tap(ctx.getString(R.string.o_music_explore))
            val moods = awaitAny(exploreLabels, 40)
            assertTrue("the Explore page did not show the moods and genres button", moods != null)
            // the service puts its navigation grid above the page's rows, so the way in must be on the first screen
            // rather than under a screenful of albums
            val onScreen = nodeBounds(moods!!)
            val screenHeight = ctx.resources.displayMetrics.heightPixels
            assertTrue("the moods button sits below the first screen: $onScreen of $screenHeight", onScreen != null && onScreen.top < screenHeight)
            tap(moods)

            val first = awaitAny(firstHeadings, 40)
            // the visible words go into the failure so a red run explains itself without a device log
            if (first == null) throw AssertionError("the mood grid did not draw its first heading; on screen: ${texts().map { it.first }.take(25)}")

            val nodes = texts()
            val headings = listOf(first)

            // the buttons are the labels that are not headings and sit below the first heading
            val firstHeadingY = nodes.first { it.first == first }.second.top
            val buttons = nodes.filter { (t, r) ->
                r.top > firstHeadingY && t.length in 3..28 && t !in headings &&
                    !t.contains("فنان") && !t.contains("مشترك") && !t.contains("artist") && !t.contains("subscriber")
            }
            assertTrue("the grid drew almost no buttons: ${buttons.size}; on screen: ${nodes.map { it.first }.take(25)}", buttons.size >= 4)

            // two columns: the left edges fall into two clusters
            val lefts = buttons.map { it.second.left }.sorted()
            val split = (lefts.first() + lefts.last()) / 2
            val colA = buttons.count { it.second.left <= split }
            val colB = buttons.count { it.second.left > split }
            assertTrue("the grid is not two columns: $colA on one side, $colB on the other", colA >= 2 && colB >= 2)

            // buttons sharing a row: at least one pair whose vertical centres are within a few pixels
            val rows = buttons.groupBy { it.second.centerY() / 10 }
            assertTrue("no two buttons share a row", rows.any { it.value.size >= 2 })

            // the service's second grid sits below the first screen, and a page reports only what is laid out on it,
            // so the page is scrolled until the second heading arrives rather than assumed to be off screen
            val second = secondHeadings.firstOrNull { scrollUntil(it) }
            if (second == null) throw AssertionError("the mood grid did not draw its second heading even after scrolling; on screen: ${texts().map { it.first }.take(25)}")
            val genreNodes = texts()
            val genreHeadingY = genreNodes.first { it.first == second }.second.top
            val genreButtons = genreNodes.filter { (t, r) ->
                r.top > genreHeadingY && t.length in 3..28 && t != second &&
                    !t.contains("artist") && !t.contains("subscriber")
            }
            assertTrue("the second grid drew almost no buttons: ${genreButtons.size}; on screen: ${genreNodes.map { it.first }.take(25)}", genreButtons.size >= 4)
            val genreLefts = genreButtons.map { it.second.left }.sorted()
            val genreSplit = (genreLefts.first() + genreLefts.last()) / 2
            assertTrue("the second grid is not two columns: ${genreButtons.count { it.second.left <= genreSplit }} and ${genreButtons.count { it.second.left > genreSplit }}",
                genreButtons.count { it.second.left <= genreSplit } >= 2 && genreButtons.count { it.second.left > genreSplit } >= 2)
        }
    }
}
