package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The charts shelf must be SoundCloud's own charts, not a search wearing its name.
 * If anyone points this at search, or drops the kind that api-v2 requires, this fails.
 */
class SoundCloudChartsGuardTest {

    private val id = "0123456789abcdef0123456789abcdef"

    @Test
    fun chartsUrlIsTheChartsEndpoint() {
        val u = SoundCloudCharts.chartsUrl(id)
        assertTrue(u.startsWith("https://api-v2.soundcloud.com/charts?"))
        assertTrue(u.contains("kind=trending"))
        assertTrue(u.contains("genre=soundcloud%3Agenres%3Aall-music"))
        assertTrue(u.contains("client_id=$id"))
    }

    @Test
    fun chartsUrlIsNotASearch() {
        val u = SoundCloudCharts.chartsUrl(id, SoundCloudCharts.ALL_MUSIC, 20)
        assertFalse(u.contains("/search"))
        assertFalse(u.contains("q="))
        assertFalse(u.contains("/resolve"))
        assertFalse(u.contains("/tracks?"))
    }

    @Test
    fun parseKeepsOnlyRealTracks() {
        val body = """
            {"collection":[
              {"track":{"title":"A","permalink_url":"https://soundcloud.com/x/a","duration":125000,
                "artwork_url":"https://i1.sndcdn.com/artworks-1-large.jpg","user":{"username":"X"}}},
              {"track":null},
              {"track":{"title":"","permalink_url":"","duration":0}}
            ]}
        """.trimIndent()
        val rows = SoundCloudCharts.parse(body)
        assertEquals(1, rows.size)
        assertEquals("A", rows[0].title)
        assertEquals("X", rows[0].author)
        assertEquals("soundcloud", rows[0].website)
        assertEquals("2:05", rows[0].duration)
        assertTrue(rows[0].thumb.endsWith("-t500x500.jpg"))
    }

    @Test
    fun emptyBodyIsNoRowsNotACrash() {
        assertEquals(0, SoundCloudCharts.parse("{}").size)
    }
}
