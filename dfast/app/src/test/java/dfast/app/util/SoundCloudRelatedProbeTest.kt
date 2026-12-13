package dfast.app.util

import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A probe, not a guard.
 *
 * It answers one question with the app's own code: when Next advances six times on SoundCloud, does the related list
 * keep answering? Every hop asks SoundCloud itself, so this only runs when SC_PROBE=1 is set in the environment and
 * never in CI, where a network hiccup would fail the branch for no reason.
 *
 * The URL below is the first row of SoundCloud's trending chart on 2026-12-13, the same track the app plays from the
 * SoundCloud tab's chart list.
 */
class SoundCloudRelatedProbeTest {

    @Test
    fun sixAdvancesKeepTheListPopulated() {
        assumeTrue("set SC_PROBE=1 to run the SoundCloud probe", System.getenv("SC_PROBE") == "1")
        var url = "https://soundcloud.com/user-10135919/surf7-goose-coat"
        val lengths = ArrayList<Int>()
        val titles = ArrayList<String>()
        for (hop in 0..6) {
            val list = SoundCloudApi.related(url, 20)
            lengths.add(list.size)
            println("hop $hop: ${list.size} candidates from $url")
            if (list.isEmpty()) break
            titles.add(list.first().title)
            if (hop == 6) break
            url = list.first().url
        }
        println("lengths=$lengths")
        println("first title of each hop=$titles")
        assertTrue("the first hop answered nothing", lengths.firstOrNull() ?: 0 > 0)
        assertTrue("a later hop answered nothing: $lengths", lengths.all { it > 0 })
    }
}
