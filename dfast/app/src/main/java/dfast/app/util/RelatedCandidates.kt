package dfast.app.util

import dfast.app.util.extractors.newpipe.NewPipeUtil
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * Where the next-song candidates come from, per source. The pipeline that decides what plays next
 * (PlayChain, AutoplayPick, PlaySource) is the same for every tab; only the provider of the candidate
 * list changes:
 *  - a YouTube id: YouTube's own radio feeds, exactly as before (`PlaySource.fetch`)
 *  - anything else, SoundCloud today: that item's own related list, read from the same service through
 *    NewPipe, so the candidates really come from SoundCloud and never from a YouTube id
 *
 * Blocking: call on an IO dispatcher. Returns null when the source has nothing to offer, which keeps the
 * existing fallbacks (the list the song was opened from) working.
 */
object RelatedCandidates {

    fun fetch(url: String, source: String, author: String): List<AutoCand>? {
        val ytId = UrlIds.of(url)
        if (ytId.isNotEmpty()) return PlaySource.fetch(ytId, source, author)

        val info = runCatching { NewPipeUtil.cachedInfo(url) }.getOrNull() ?: return null
        val out = info.relatedItems
            .filterIsInstance<StreamInfoItem>()
            .filter { it.url.isNotBlank() && it.url != url }
            .map {
                AutoCand(
                    it.url,
                    it.name.orEmpty(),
                    it.uploaderName.orEmpty(),
                    it.thumbnails.lastOrNull()?.url.orEmpty(),
                    it.duration,
                    it.streamType == StreamType.LIVE_STREAM || it.streamType == StreamType.AUDIO_LIVE_STREAM
                )
            }
        return out.takeIf { it.isNotEmpty() }
    }
}
