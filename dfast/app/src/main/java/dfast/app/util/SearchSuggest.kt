package dfast.app.util

/**
 * The suggestions a platform gives for a half-typed query, each from that platform's own source and in its own order.
 *
 * YouTube asks suggestqueries, the same list the YouTube app shows. SoundCloud asks the extractor's own suggestion
 * extractor, which resolves SoundCloud's public client id at runtime, so the id never lives in our source. YouTube
 * Music's suggestion endpoint (music/get_search_suggestions) answers anonymously with a response envelope and no
 * suggestions at all, so that platform returns an empty list: an empty panel is the truth about what Music offers,
 * where a row taken from another platform would be a lie about it.
 *
 * Blocking: call off the main thread. A platform that fails answers empty rather than throwing into the panel.
 */
object SearchSuggest {
    const val YOUTUBE = "ytsearch"
    const val MUSIC = "ytsearchmusic"
    const val SOUNDCLOUD = "scsearch"

    fun forEngine(engine: String, query: String): List<String> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return when (engine) {
            SOUNDCLOUD -> soundcloud(q)
            MUSIC -> music(q)
            else -> youtube(q)
        }
    }

    fun youtube(query: String): List<String> = try {
        dfast.app.util.extractors.GoogleApiUtil.getSearchSuggestions(query).toList()
    } catch (e: Exception) {
        emptyList()
    }

    /**
     * YouTube Music's own suggestions. The endpoint returns no suggestions without a signed-in session, which is the
     * state this app is in, so this is empty on purpose and stays here as the one place to change when a source answers.
     */
    fun music(query: String): List<String> = emptyList()

    fun soundcloud(query: String): List<String> = try {
        org.schabi.newpipe.extractor.ServiceList.SoundCloud.suggestionExtractor?.suggestionList(query).orEmpty()
    } catch (e: Exception) {
        emptyList()
    }
}
