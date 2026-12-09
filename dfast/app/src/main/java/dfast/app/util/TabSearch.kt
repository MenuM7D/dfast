package dfast.app.util

/**
 * Search follows the tab he is on: YouTube searches YouTube, Music searches YouTube Music,
 * SoundCloud searches SoundCloud. A tab that is not a platform (Search, Subscriptions, More)
 * keeps whatever platform the search bar shows, so the manual selector still acts as an override.
 */
object TabSearch {
    const val YT = "ytsearch"
    const val YTM = "ytsearchmusic"
    const val SC = "scsearch"

    /** The engine a search started from [tab] must use. Never another service's engine. */
    fun engineFor(tab: String, saved: String?): String = when (tab) {
        "yt" -> YT
        "music" -> YTM
        "sc" -> SC
        else -> saved ?: YT
    }
}
