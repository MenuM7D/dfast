package dfast.app

import android.graphics.Rect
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
 */
@RunWith(AndroidJUnit4::class)
class MoodGridLayoutTest {
    private val ctx get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val instr get() = InstrumentationRegistry.getInstrumentation()

    private fun tap(text: String) = onView(withText(text)).perform(click())

    private fun await(text: String, seconds: Int = 30): Boolean {
        val until = System.currentTimeMillis() + seconds * 1000L
        while (System.currentTimeMillis() < until) {
            if (nodeBounds(text) != null) return true
            Thread.sleep(500)
        }
        return false
    }

    /** the on-screen bounds of the first node whose text matches, read from the live accessibility tree */
    private fun nodeBounds(text: String): Rect? {
        var found: Rect? = null
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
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
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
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

    @Test
    fun theMoodGridDrawsTwoColumnsUnderTheServicesOwnHeadings() {
        ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(4000)
            tap(ctx.getString(R.string.o_tab_music))
            assertTrue("the Music tab did not show its Explore entry", await(ctx.getString(R.string.o_music_explore), 30))
            tap(ctx.getString(R.string.o_music_explore))
            assertTrue("the Explore page did not show the moods and genres button", await("النوع الموسيقي والمزاج", 40))
            tap("النوع الموسيقي والمزاج")
            assertTrue("the mood grid did not draw its first heading", await("المزاج واللحظات المميزة", 40))

            val nodes = texts()
            val headings = listOf("المزاج واللحظات المميزة", "الأنواع الموسيقية").filter { h -> nodes.any { it.first == h } }
            assertTrue("both service headings must be on the page, found $headings", headings.size == 2)

            // the buttons are the labels that are not headings and sit below the first heading
            val firstHeadingY = nodes.first { it.first == "المزاج واللحظات المميزة" }.second.top
            val buttons = nodes.filter { (t, r) ->
                r.top > firstHeadingY && t.length in 3..28 && t !in headings &&
                    !t.contains("فنان") && !t.contains("مشترك")
            }
            assertTrue("the grid drew almost no buttons: ${buttons.size}", buttons.size >= 4)

            // two columns: the left edges fall into two clusters
            val lefts = buttons.map { it.second.left }.sorted()
            val split = (lefts.first() + lefts.last()) / 2
            val colA = buttons.count { it.second.left <= split }
            val colB = buttons.count { it.second.left > split }
            assertTrue("the grid is not two columns: $colA on one side, $colB on the other", colA >= 2 && colB >= 2)

            // buttons sharing a row: at least one pair whose vertical centres are within a few pixels
            val rows = buttons.groupBy { it.second.centerY() / 10 }
            assertTrue("no two buttons share a row", rows.any { it.value.size >= 2 })
        }
    }
}
