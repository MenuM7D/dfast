package dfast.app.util.extractors.newpipe

import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService

/**
 * Which service owns a URL.
 *
 * Every channel, tab and playlist request used to be sent to YouTube's extractor whatever the URL was,
 * so a soundcloud.com page was fetched with YouTube's parser and came back empty. The service has to come
 * from the URL itself: the extractor that answers is the one that owns the page.
 */
object Services {

    fun forUrl(url: String?): StreamingService {
        val u = url.orEmpty().trim().lowercase()
        val host = if (u.contains("://")) u.substringAfter("://").substringBefore('/').substringBefore('?') else ""
        return if (host.endsWith("soundcloud.com") || host.endsWith("snd.sc")) ServiceList.SoundCloud else ServiceList.YouTube
    }

    fun isYouTube(url: String?): Boolean = forUrl(url).serviceId == ServiceList.YouTube.serviceId

    /** Tabs whose first page the channel Home is composed from, in the order Home draws them. */
    fun homeKeys(service: StreamingService): List<String> =
        if (service.serviceId == ServiceList.YouTube.serviceId) listOf("videos", "shorts", "playlists")
        else listOf("tracks", "playlists", "albums")
}
