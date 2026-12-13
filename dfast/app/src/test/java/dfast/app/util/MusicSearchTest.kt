package dfast.app.util

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The Music search parser, held against a real captured response (app/src/test/resources/innertube_music_search.json:
 * a POST to music.youtube.com/youtubei/v1/search with client WEB_REMIX for "lofi study beats"). If the response shape
 * changes again, this fails instead of the Music tab quietly answering every query with nothing.
 */
class MusicSearchTest {
    private fun fixture(): JSONObject = JSONObject(File("src/test/resources/innertube_music_search.json").readText())

    @Test fun theBodyCarriesItsRowsAsItemSectionItems() {
        assertEquals("the captured response holds 28 row containers", 28, MusicSearch.itemCount(fixture()))
    }

    @Test fun itParsesThePlayableRowsAndTheirFields() {
        val rows = MusicSearch.parse(fixture())
        assertEquals("ten of the 28 containers are playable rows (the rest are playlists and artists)", 10, rows.size)
        val first = rows.first()
        assertEquals("lofi hip hop radio \uD83D\uDCDA beats to relax/study to", first.title)
        assertEquals("rFZHOHl-L8A", first.videoId)
        assertEquals("Lofi Girl", first.artist)
        assertEquals("", first.duration)
        assertTrue("the thumbnail comes from the item", first.thumb.startsWith("https://i.ytimg.com/vi/rFZHOHl-L8A/"))
        for (r in rows) {
            assertEquals("every row carries a playable video id: ${r.title}", 11, r.videoId.length)
            assertTrue("every row has a title", r.title.isNotEmpty())
        }
    }

    @Test fun aPlaylistOrAnArtistIsNotARow() {
        val rows = MusicSearch.parse(fixture())
        assertFalse("the playlist 'Lofi Loft' is not a playable row", rows.any { it.title == "Lofi Loft" })
        assertFalse("the artist row is not a playable row", rows.any { it.title == "Lofi Girl" && it.videoId.isEmpty() })
    }

    @Test fun aPlaylistRowIsSkippedEvenThoughItCarriesItsFirstSongsId() {
        val rows = MusicSearch.parse(fixture())
        // the captured body has three playlist rows, and each one carries playlistItemData with its first song's id:
        // taking that id would open one song instead of the list the row names
        assertTrue("no playlist row may become a playable row", rows.none { it.title == "Lofi Loft" })
        assertEquals("exactly the rows whose title points at one video", 10, rows.size)
    }

    @Test fun itemsWithNothingParsedIsAParserFailureNotNoResults() {
        assertFalse("a body that parses is not a failure", MusicSearch.isParserFailure(fixture()))
        // the same body with the row containers present but their columns gone: items there, nothing parsed
        val broken = JSONObject("""{"contents":{"itemSectionRenderer":{"contents":[{"musicResponsiveListItemRenderer":{"trackingParams":"x"}}]}}}""")
        assertEquals(1, MusicSearch.itemCount(broken))
        assertTrue("items present and nothing parsed must be reported as a parser failure", MusicSearch.isParserFailure(broken))
        // a real empty answer: no items at all, so the list may honestly say no matches
        assertFalse(MusicSearch.isParserFailure(JSONObject("""{"contents":{"itemSectionRenderer":{"contents":[]}}}""")))
    }

    @Test fun theRequestIsTheAnonymousMusicSearch() {
        val b = MusicSearch.requestBody("lofi study beats", "ar")
        assertEquals("lofi study beats", b.getString("query"))
        val c = b.getJSONObject("context").getJSONObject("client")
        assertEquals("WEB_REMIX", c.getString("clientName"))
        assertEquals("1.20250120.01.00", c.getString("clientVersion"))
        assertEquals("ar", c.getString("hl"))
        assertEquals("US", c.getString("gl"))
        assertFalse("no cookies, no visitor id: the call works signed out", b.has("visitorData"))
    }

    @Test fun songsAndArtistsUseTheCapturedSiteClientWithoutChangingUnfilteredSearch() {
        for (filter in listOf(MusicSearch.SONGS, MusicSearch.ARTISTS)) {
            val body = MusicSearch.requestBody("coldplay", "ar", filter, "test-visitor")
            val context = body.getJSONObject("context")
            val client = context.getJSONObject("client")
            assertEquals(filter, body.getString("params"))
            assertEquals("INLINE_SETTING_STATUS_ON", body.getString("inlineSettingStatus"))
            assertEquals("1.20261208.11.00", client.getString("clientVersion"))
            assertEquals("ar", client.getString("hl"))
            assertEquals("test-visitor", client.getString("visitorData"))
            assertTrue(context.getJSONObject("request").getBoolean("useSsl"))
        }
        assertFalse(MusicSearch.requestBody("coldplay", "en").has("inlineSettingStatus"))
    }

    @Test fun artistsRejectAUserChannelEvenWhenItHasAChannelId() {
        fun row(title: String, id: String, type: String) = JSONObject(
            """{"musicResponsiveListItemRenderer":{"flexColumns":[{"musicResponsiveListItemFlexColumnRenderer":{"text":{"runs":[{"text":"$title"}]}}}],"navigationEndpoint":{"browseEndpoint":{"browseId":"$id","browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":{"pageType":"$type"}}}}}}"""
        )
        val body = JSONObject().put("contents", org.json.JSONArray()
            .put(row("Fan account", "UCfan", "MUSIC_PAGE_TYPE_USER_CHANNEL"))
            .put(row("Coldplay", "UCartist", "MUSIC_PAGE_TYPE_ARTIST")))
        assertEquals(listOf(MusicSearch.Artist("Coldplay", "UCartist", "")), MusicSearch.parseArtists(body))
        val artist = body.getJSONArray("contents").getJSONObject(1).getJSONObject("musicResponsiveListItemRenderer")
        artist.put("menu", JSONObject("""{"menuRenderer":{"items":[
            {"menuNavigationItemRenderer":{"text":{"runs":[{"text":"Shuffle play"}]},"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDAOtest","params":"shuffle"}}}},
            {"menuNavigationItemRenderer":{"text":{"runs":[{"text":"Start mix"}]},"navigationEndpoint":{"watchPlaylistEndpoint":{"playlistId":"RDEMtest","params":"mix"}}}},
            {"menuNavigationItemRenderer":{"text":{"runs":[{"text":"Share"}]},"navigationEndpoint":{"shareEntityEndpoint":{}}}}
        ]}}"""))
        assertEquals(listOf(MusicSearch.ArtistAction("Shuffle play", "RDAOtest", "shuffle"),
            MusicSearch.ArtistAction("Start mix", "RDEMtest", "mix"), MusicSearch.ArtistAction("Share")),
            MusicSearch.parseArtists(body).single().actions)
    }

    @Test fun theMusicTabSearchesWithInnerTubeAndAParserFailureIsNeverNoResults() {
        val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        val s = File(main, "java/dfast/app/ui/play/SearchResultsActivity.kt").readText()
        assertTrue("the music tab searches with our own InnerTube call", s.contains("dfast.app.util.MusicSearch.search(q,"))
        assertTrue("items present and nothing parsed is thrown, not drawn",
            s.contains("throw IllegalStateException(\"music search: parser failure, items=\$carried parsed=0\")"))
        assertTrue("the parser failure is logged", s.contains("\"parser failure q=\$q items=\$carried parsed=0\""))
        assertTrue("a failed music search is drawn as a failure", s.contains("if (musicFailure) {"))
        assertTrue("and it offers the retry", s.contains("setOnClickListener { load() }"))
        assertFalse("the extractor's own music search is gone from the path", s.contains("MUSIC_SONGS)"))
    }

    @Test fun aMusicRowCarriesAPlayCountAndNoLength() {
        assertEquals("266K plays", 266_000L, MusicSearch.playsCount("266K plays"))
        assertEquals("2.5K plays", 2_500L, MusicSearch.playsCount("2.5K plays"))
        assertEquals("1.2M views", 1_200_000L, MusicSearch.playsCount("1.2M views"))
        assertEquals("an artist name is not a count", 0L, MusicSearch.playsCount("Lofi Girl"))
        val rows = MusicSearch.parse(fixture())
        assertEquals("nine of the ten playable rows carry a play count", 9, rows.count { it.plays > 0 })
        assertEquals(499_000L, rows.first { it.title.startsWith("3 Hours of Chill Lofi") }.plays)
        // the same body carries no length anywhere: a length filter would drop every music row
        assertTrue("a music search row has no duration", rows.all { it.duration.isEmpty() })
    }

    @Test fun theMusicListIsNotPutThroughTheLengthFilter() {
        val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        val s = File(main, "java/dfast/app/ui/play/SearchResultsActivity.kt").readText()
        assertTrue("a music search row has no length, so the length filter that keeps YouTube rows must not run on it",
            s.contains("if (engine == \"ytsearchmusic\") items.filterIsInstance<StreamInfoItem>()"))
        assertTrue("the play count the row carries is shown as its count", s.contains("it.viewCount = r.plays"))
    }

    @Test fun theRepositorySearchUsesTheSameParseAndNeverPapersOverAParserFailure() {
        val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        val s = File(main, "java/dfast/app/database/repository/ResultRepository.kt").readText()
        assertTrue("the second search path reads the same InnerTube body", s.contains("dfast.app.util.MusicSearch.search(inputQuery"))
        assertTrue("a parser failure is thrown, not answered with yt-dlp rows under a Music label",
            s.contains("throw IllegalStateException(\"music search: parser failure, items=\$carried parsed=0\")"))
        assertFalse("the extractor's own music search is gone from the repository path too", s.contains("newPipeUtil.searchMusic("))
    }
}
