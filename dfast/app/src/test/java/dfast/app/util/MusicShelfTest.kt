package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The container-aware read of a Music search: the top-result card is its own block, every row under it keeps the
 * service's order, and a row that is an artist is kept as an artist instead of being dropped.
 *
 * The sample is a trimmed real response for the query غلطان: a card with three rows, then nine list rows of which three
 * repeat the card's rows and the last is an artist.
 */
class MusicShelfTest {

    private fun sample(): JSONObject {
        val text = javaClass.classLoader!!.getResourceAsStream("music_shelf_sample.json")!!
            .bufferedReader().readText()
        return JSONObject(text)
    }

    @Test
    fun cardIsItsOwnBlockAndKeepsItsRows() {
        val shelf = MusicSearch.shelf(sample())
        assertNotNull("the top-result card is missing", shelf.card)
        assertEquals("Azyz Habib - Ghaltane | غلطان (Lyric Video)", shelf.card!!.title)
        assertEquals(3, shelf.cardRows.size)
        assertTrue("a card row lost its playable id", shelf.cardRows.all { it.kind == MusicKind.PLAYABLE && it.id.length == 11 })
    }

    @Test
    fun theListKeepsTheServiceOrderAndDropsNoRow() {
        val shelf = MusicSearch.shelf(sample())
        // nine list rows, three of which repeat the card's rows: six remain, in the order the service gave them
        assertEquals(6, shelf.items.size)
        assertEquals("Sykmxx356aE", shelf.items.first().id)
        assertEquals(listOf(MusicKind.PLAYABLE, MusicKind.PLAYABLE, MusicKind.PLAYABLE, MusicKind.PLAYABLE, MusicKind.PLAYABLE, MusicKind.ARTIST),
            shelf.items.map { it.kind })
    }

    @Test
    fun anArtistRowStaysAnArtistWithItsOwnTarget() {
        val artist = MusicSearch.shelf(sample()).items.last()
        assertEquals("تومي", artist.title)
        assertEquals(MusicKind.ARTIST, artist.kind)
        assertTrue("an artist row must carry its browse id, not a video id", artist.id.startsWith("UC") && artist.id.length == 24)
    }

    @Test
    fun everyRowKeepsTheServiceOwnSubtitle() {
        val shelf = MusicSearch.shelf(sample())
        assertTrue("a row lost its subtitle", shelf.items.all { it.subtitle.isNotEmpty() })
        assertTrue("the artist row lost its monthly audience", shelf.items.last().subtitle.contains("مشاهد"))
    }
}
