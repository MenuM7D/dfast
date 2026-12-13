package dfast.app.util


/**
 * Where the next-song candidates come from, per source. The pipeline that decides what plays next
 * (PlayChain, AutoplayPick, PlaySource) is the same for every tab; only the provider of the candidate
 * list changes:
 *  - a YouTube id: YouTube's own radio feeds, exactly as before (`PlaySource.fetch`)
 *  - anything else, SoundCloud today: SoundCloud's own related endpoint, the same list the site shows under a
 *    track, so the candidates come from SoundCloud itself and never from a YouTube id
 *
 * Blocking: call on an IO dispatcher. Returns null when the source has nothing to offer, which keeps the
 * existing fallbacks (the list the song was opened from) working.
 */
object RelatedCandidates {

    fun fetch(url: String, source: String, author: String): List<AutoCand>? {
        val ytId = UrlIds.of(url)
        if (ytId.isNotEmpty()) return PlaySource.fetch(ytId, source, author)

        // SoundCloud's own related list, and nothing behind it: when the service answers nothing the list is empty,
        // which is the behaviour that was chosen over a fallback
        return SoundCloudApi.related(url).takeIf { it.isNotEmpty() }
    }
}
