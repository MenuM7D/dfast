package dfast.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Music tab may only show Music's own home. Two YouTube searches used to sit there wearing
 * Music shelf titles ("Song mixes", "New releases"); a feature we cannot fill honestly is removed,
 * not faked, so this guards that they stay gone and that an empty Music response offers Retry.
 */
class MusicTabStateGuardTest {
    private val feed = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        .resolve("java/dfast/app/ui/home/HomeFeed.kt")

    @Test fun musicTabHasNoSearchBackedShelves() {
        val src = feed.readText()
        listOf("R.string.o_shelf_mixes", "R.string.o_shelf_new_releases",
            "search(\"song mix playlist\")", "search(\"new songs this week\")", "search(\"new music hits\")")
            .forEach { assertFalse("HomeFeed.kt still builds a search-backed Music shelf: $it", src.contains(it)) }
    }

    @Test fun musicTabRendersOnlyTheRealMusicHome() {
        assertTrue("HomeFeed.kt must render Music's own home in music mode",
            feed.readText().contains("if (mode == \"music\") musicShelves(ctx, owner, root)"))
    }

    @Test fun emptyMusicResponseOffersRetry() {
        val src = feed.readText()
        assertTrue("an empty Music response must offer a Retry control", src.contains("R.string.retry"))
        assertTrue("Retry must re-run the Music load", src.contains("setOnClickListener { mCache.clear(); load(\"\") }"))
    }
}
