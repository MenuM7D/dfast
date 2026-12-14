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

    /**
     * True when NewPipe's own extractor can answer for this URL. Those pages go through NewPipe first, whatever
     * the caller passes, so every service NewPipe serves takes the same route: YouTube, YouTube Music and SoundCloud.
     * A site NewPipe has no extractor for (Instagram, TikTok, X) still goes straight to yt-dlp.
     */
    fun newPipeServes(url: String?): Boolean {
        val u = url.orEmpty().trim().lowercase()
        val host = if (u.contains("://")) u.substringAfter("://").substringBefore('/').substringBefore('?') else ""
        return host.endsWith("youtube.com") || host.endsWith("youtu.be") || host.endsWith("soundcloud.com") || host.endsWith("snd.sc")
    }

    /** SoundCloud pages, where the service's own JSON API answers before any extractor runs. */
    fun isSoundCloud(url: String?): Boolean {
        val u = url.orEmpty().trim().lowercase()
        val host = if (u.contains("://")) u.substringAfter("://").substringBefore('/').substringBefore('?') else ""
        return host.endsWith("soundcloud.com") || host.endsWith("snd.sc")
    }

    /**
     * Services that cannot carry video at all (SoundCloud). One fact for every surface that would otherwise offer
     * video there: the player's Video chip, the failure line, and the download mode picker. None of them may drift.
     */
    fun carriesNoVideo(url: String?): Boolean = isSoundCloud(url)

    /** Hosts where NewPipe has not answered inside PATIENCE_MS: there yt-dlp starts at the same moment. */
    fun newPipeSlow(url: String?): Boolean {
        val u = url.orEmpty().trim().lowercase()
        val host = if (u.contains("://")) u.substringAfter("://").substringBefore('/').substringBefore('?') else ""
        return host.endsWith("soundcloud.com") || host.endsWith("snd.sc")
    }

    /** Tabs whose first page the channel Home is composed from, in the order Home draws them. */
    fun homeKeys(service: StreamingService): List<String> =
        if (service.serviceId == ServiceList.YouTube.serviceId) listOf("videos", "shorts", "playlists")
        else listOf("tracks", "playlists", "albums")
}
