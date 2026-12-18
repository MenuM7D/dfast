package dfast.app.util

/**
 * The one rule for "where do the Related list, Next, Previous, the media card and the lock screen take their songs from" (plain JVM, unit tested).
 * State is per session and never saved: it comes from where the song was opened and from the chip the user touched.
 *  - PLAYLIST: the playlist or album the song was opened from (only when it really is one)
 *  - SONGS: the YouTube Music radio of the song (audio mode default)
 *  - MIXES: the YouTube watch-page sidebar (video mode default)
 *  - SAME: the songs of the same channel found in those two lists
 * The list the chip shows is the list Next picks from, so what the user sees is what plays next.
 */
object PlaySource {
    const val PLAYLIST = "pl"
    const val AUTOPLAY = "native_autoplay"
    const val SONGS = "songs"
    const val MIXES = "mixes"
    const val SAME = "same"

    fun defaultFor(audio: Boolean) = if (audio) SONGS else MIXES

    /** a playlist chip is usable only for a song that was opened from a playlist/album and is inside it with at least one other song */
    fun playlistUsable(playlistContext: Boolean, queueSize: Int, currentInQueue: Boolean) = playlistContext && queueSize >= 2 && currentInQueue

    /** first source of a screen: the one carried from the previous song of this session, else the playlist when opened from one, else today's default for the mode */
    fun initial(carried: String?, playlistContext: Boolean, playlistUsable: Boolean, audio: Boolean): String {
        val c = carried.orEmpty()
        if (c == PLAYLIST) return if (playlistUsable) PLAYLIST else defaultFor(audio)
        if (c == SONGS || c == MIXES || c == SAME) return c
        return if (playlistContext && playlistUsable) PLAYLIST else defaultFor(audio)
    }

    /** the mode (audio/video) changed: a playlist stays a playlist, anything else goes to the new mode's own default */
    fun afterModeChange(source: String, audio: Boolean) = if (source == PLAYLIST) source else defaultFor(audio)

    /** Next/Previous use the queue only for a song that came from a queue as today (not a playlist context), or while the playlist chip is the active one */
    fun usesQueue(playlistContext: Boolean, source: String) = !playlistContext || source == PLAYLIST

    /** the feed source Next picks from when the queue is not used or has ended (PLAYLIST then means the mode's default) */
    fun feedSource(source: String, audio: Boolean) = if (source == SONGS || source == MIXES || source == SAME) source else defaultFor(audio)

    /** candidates of a feed source, or null for a source that has no feed list (the caller keeps the old list) */
    fun candidates(source: String, songs: List<AutoCand>, mixes: List<AutoCand>, author: String): List<AutoCand>? = when (source) {
        SONGS -> songs
        MIXES -> mixes
        SAME -> (songs + mixes).distinctBy { it.url }.filter { author.isNotBlank() && it.author == author }
        else -> null
    }

    /** blocking: the candidate list of [source] for the song [videoId] from YouTube's own feeds (cached for ten minutes), null when it is empty or unreachable */
    fun fetch(videoId: String, source: String, author: String): List<AutoCand>? {
        if (videoId.isEmpty()) return null
        val f = YtRelatedFeed.load(videoId) ?: return null
        return candidates(source, f.songs, f.mixes, author)?.takeIf { it.isNotEmpty() }
    }
}
