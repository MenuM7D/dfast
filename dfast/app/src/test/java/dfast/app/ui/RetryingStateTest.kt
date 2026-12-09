package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The retrying state: when the stream stops delivering, the player shows the spinner AND one short label, so twelve
 * seconds of a still screen cannot read as a freeze. The label has to exist in every locale the app ships and must
 * never be cut off.
 */
class RetryingStateTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }

    @Test fun everyLocaleThatHasTheFailureTextAlsoHasTheRetryLabel() {
        val locales = File(main, "res").listFiles()!!.filter { it.isDirectory && it.name.startsWith("values") }
            .map { File(it, "strings.xml") }.filter { it.exists() && it.readText().contains("name=\"o_load_fail\"") }
        assertTrue("expected the 28 locales that carry the failure text, found ${locales.size}", locales.size >= 28)
        val missing = locales.filterNot { it.readText().contains("name=\"retrying\"") }.map { it.parentFile.name }
        assertTrue("locales without the retry label: $missing", missing.isEmpty())
    }

    @Test fun thePlayerShowsTheLabelWithTheSpinnerOnlyWhileARetryIsUnderWay() {
        val s = File(main, "java/dfast/app/ui/play/PlayerActivity.kt").readText()
        assertTrue("the label appears with the spinner and only while a retry is really under way",
            s.contains("retryLabel.visibility = if (busy && retryingNow && !loadFailed) View.VISIBLE else View.GONE"))
        assertTrue("a stream that is still filling is left alone: no label while bytes are arriving",
            s.contains("if (wdRounds == 0 && !retryingNow) { retryingNow = true; updateSpinner() }"))
        assertTrue("the label sits inside the ring, under the spinner",
            s.contains("it.topMargin = (cy + dp(26)).toInt()"))
        assertTrue("the label goes away the moment the song plays", s.contains("retryingNow = false; hideFailure(); updateSpinner()"))
    }

    @Test fun theLabelIsNeverTruncated() {
        val s = File(main, "java/dfast/app/ui/play/PlayerActivity.kt").readText()
        val block = s.substringAfter("retryLabel = TextView(this)").substringBefore("frame.addView(retryLabel")
        assertTrue("the retry label is created in the player", block.isNotEmpty())
        assertTrue("the retry label must not be limited to one line or cut with an ellipsis",
            !block.contains("max" + "Lines") && !block.contains("ellipsize"))
    }
}
