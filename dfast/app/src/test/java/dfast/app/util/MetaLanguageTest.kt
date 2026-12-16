package dfast.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Metadata is asked for in the app's own language, never in the phone's.
 *
 * The app can be set to Arabic while the phone stays English; before this guard every metadata path read
 * `Locale.getDefault()` (the phone) and YouTube answered in the phone's language. The one value they must all use is
 * LocaleUtil.currentLocale(), the language the person chose for this app. gl is deliberately untouched: it stays what
 * each path sent before, because region changes which catalogue answers and that is a separate question.
 */
class MetaLanguageTest {

    private fun src(rel: String): String =
        listOf(File("src/main/java/dfast/app/$rel"), File("app/src/main/java/dfast/app/$rel"))
            .firstOrNull { it.exists() }?.readText() ?: error("source $rel not found")

    private val metadataPaths = listOf(
        "util/MusicSearch.kt" to "the search request body",
        "util/MusicAlbum.kt" to "the album page",
        "util/ChanMusicHome.kt" to "an artist channel's music",
        "util/YtVideoInfo.kt" to "a video's own metadata",
        "util/YtPlaylist.kt" to "the playlist page",
        "util/YtAccountApi.kt" to "the account feed and browse",
        "util/YtRelated.kt" to "the related list",
        "util/YtRelatedFeed.kt" to "the related feed",
        "util/ChannelBrowse.kt" to "channel browse",
        "ui/play/SearchResultsActivity.kt" to "the search screen",
        "ui/play/MusicAlbumActivity.kt" to "the album screen",
        "database/repository/ResultRepository.kt" to "the result repository"
    )

    @Test fun noMetadataPathAsksYouTubeInThePhonesLanguage() {
        metadataPaths.forEach { (path, what) ->
            val s = src(path)
            assertFalse("$what still reads the phone's locale instead of the app's: $path", s.contains("Locale.getDefault().language"))
        }
    }

    @Test fun everyMetadataPathThatBuildsALanguageUsesTheAppsOwn() {
        val s = src("ui/play/SearchResultsActivity.kt")
        assertTrue("the search screen must ask in the app's language", s.contains("dfast.app.util.LocaleUtil.currentLocale().language"))
        assertTrue("channel browse must ask in the app's language too", src("util/ChannelBrowse.kt").contains("LocaleUtil.currentLocale().language"))
        assertTrue("the account feed must ask in the app's language", src("util/YtAccountApi.kt").contains("LocaleUtil.currentLocale().language"))
    }

    /** gl is not part of this change: a path that sent US still sends US, and a path that sent none still sends none. */
    @Test fun theRegionIsLeftExactlyAsItWas() {
        assertTrue(src("util/MusicAlbum.kt").contains(".put(\"gl\", \"US\")"))
        assertTrue(src("util/MusicSearch.kt").contains(".put(\"gl\", \"US\")"))
        assertTrue(src("util/ChannelBrowse.kt").contains(".put(\"gl\", \"US\")"))
        assertFalse("the account path never sent a region and still must not", src("util/YtAccountApi.kt").contains("\"gl\""))
    }
}
