package dfast.app.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The loading and retrying state: whenever the player holds the song, the listener did not pause it, and nothing is
 * arriving, the ring comes back and one short label says what is happening, so a still screen cannot read as a freeze.
 * Two labels: "Loading" while the first attempt is still going, "Retrying" once a retry is really in flight.
 */
class RetryingStateTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private val player get() = File(main, "java/dfast/app/ui/play/PlayerActivity.kt").readText()

    @Test fun everyLocaleHasBothLabels() {
        val locales = File(main, "res").listFiles()!!.filter { it.isDirectory && it.name.startsWith("values") }
            .map { File(it, "strings.xml") }.filter { it.exists() && it.readText().contains("name=\"o_load_fail\"") }
        assertTrue("expected the 28 locales that carry the failure text, found ${locales.size}", locales.size >= 28)
        val missingLoading = locales.filterNot { it.readText().contains("name=\"loading_stream\"") }.map { it.parentFile.name }
        val missingRetry = locales.filterNot { it.readText().contains("name=\"retrying\"") }.map { it.parentFile.name }
        assertTrue("locales without the loading label: $missingLoading", missingLoading.isEmpty())
        assertTrue("locales without the retrying label: $missingRetry", missingRetry.isEmpty())
    }

    @Test fun theStateAppearsWhenNothingHasArrivedForAMoment() {
        val s = player
        assertTrue("bytes arriving reset the clock", s.contains("if (b != lastBufSeen) { lastBufSeen = b; lastBufAt = now }"))
        assertTrue("the state starts after about 1.5 s without bytes", s.contains("now - lastBufAt > 1_500"))
        assertTrue("a song the listener paused is not a load", s.contains("!loadFailed && !userPaused && p != null && isMine(p.currentMediaItem) && !p.isPlaying"))
        assertTrue("a tick keeps the state honest between player events", s.contains("handler.postDelayed(statusTick, 1_000)"))
    }

    @Test fun theRingComesBackWithTheLabel() {
        val s = player
        assertTrue("the ring shows for this state as well as for a normal start", s.contains("val showRing = busy || waiting"))
        assertTrue("video mode: the dock ring", s.contains("dock.loading = showRing && !audioOnly"))
        assertTrue("audio mode: the ring over the disc", s.contains("spinner.visibility = if (showRing && audioOnly) View.VISIBLE else View.GONE"))
        assertTrue("the label goes with the ring", s.contains("retryLabel.visibility = if (retryingNow || waiting) View.VISIBLE else View.GONE"))
    }

    @Test fun theLabelSaysLoadingUntilARetryIsReallyInFlight() {
        assertTrue("the label switches only on a real retry",
            player.contains("retryLabel.text = getString(if (retryingNow) R.string.retrying else R.string.loading_stream)"))
        val s = player
        assertTrue("a retry in flight sets the flag", s.contains("retryingNow = true\n        updateSpinner()"))
        assertTrue("playing clears it", s.contains("retryingNow = false; hideFailure(); updateSpinner()"))
    }

    @Test fun aRetryThatFailsLandsOnTheFailureBox() {
        val s = player
        assertTrue("no attempts left clears the retry flag before the box", s.contains("retryingNow = false\n            showFailure()"))
        assertTrue("a retry that never answers still lands on the box",
            s.contains("handler.removeCallbacks(retryDeadline); handler.postDelayed(retryDeadline, if (stage >= 3) 35_000 else 20_000)"))
        assertTrue("the box is what a listener sees, with its Retry button", s.contains("failBox.visibility = View.VISIBLE"))
        assertTrue("the deadline is cleared once the sound is going",
            s.contains("handler.removeCallbacks(retryDeadline); handler.postDelayed(watchdog, 10_000)"))
        assertTrue("and once the box is up", s.contains("handler.removeCallbacks(retryDeadline)\n        loadFailed = true"))
    }

    @Test fun theLabelIsNeverTruncated() {
        val block = player.substringAfter("retryLabel = TextView(this)").substringBefore("frame.addView(retryLabel")
        assertTrue("the label is created in the player", block.isNotEmpty())
        assertTrue("the label must not be limited to one line or cut with an ellipsis",
            !block.contains("max" + "Lines") && !block.contains("ellipsize"))
    }
}
