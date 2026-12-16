package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The tap is a branch on the kind of id the card carries. The device cannot show this (the emulator draws no shelf
 * signed out), so it is stated here: an album card goes to the album page with its own MPREb id, a playlist card still
 * goes to the playlist page with its own playlist id, and a video card still goes to the player.
 */
class CardRouteTest {

    private fun fixture(name: String): JSONObject {
        val f = listOf(File("src/test/resources/music-shelves/$name"), File("app/src/test/resources/music-shelves/$name"))
            .firstOrNull { it.exists() } ?: error("fixture $name not found")
        return JSONObject(f.readText())
    }

    @Test fun anAlbumCardRoutesToTheAlbumPageWithItsOwnBrowseId() {
        val card = YtAccountApi.MCard("Album", "Artist", "thumb", "", "MPREb_a7ozpbMXi1v")
        val target = CardTarget.of(card)
        assertEquals(CardTarget.ALBUM, target.kind)
        assertEquals("MPREb_a7ozpbMXi1v", target.id)
    }

    @Test fun aPlaylistCardStillRoutesToThePlaylistPage() {
        val card = YtAccountApi.MCard("Mix", "Playlist", "thumb", "PLabc123", "")
        val target = CardTarget.of(card)
        assertEquals(CardTarget.PLAYLIST, target.kind)
        assertEquals("PLabc123", target.id)
    }

    @Test fun aCardWithNeitherIdStillGoesToThePlayer() {
        val target = CardTarget.of(YtAccountApi.MCard("Song", "Artist", "thumb", "", ""))
        assertEquals(CardTarget.VIDEO, target.kind)
    }

    /** The recorded new-releases page: every album card there routes to the album page with the exact id it carried. */
    @Test fun everyAlbumCardInTheRecordedNewReleasesPageRoutesToItsAlbum() {
        val doc = fixture("new-releases-carousel.json")
        val cards = YtAccountApi.parseShelves(doc).flatMap { it.cards }
        val albums = cards.filter { it.albumId.isNotEmpty() }
        assertTrue("the recorded page has album cards", albums.isNotEmpty())
        albums.forEach {
            val target = CardTarget.of(it)
            assertEquals(CardTarget.ALBUM, target.kind)
            assertEquals(it.albumId, target.id)
            assertTrue("an album id is never turned into a playlist id", !target.id.startsWith("VL"))
        }
        // and the same page's non-album cards keep the playlist/player routes
        cards.filter { it.albumId.isEmpty() }.forEach {
            assertEquals(
                if (it.playlistId.isNotEmpty()) CardTarget.PLAYLIST else CardTarget.VIDEO,
                CardTarget.of(it).kind
            )
        }
    }
}
