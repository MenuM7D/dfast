package dfast.app.util

/**
 * Where a shelf card goes, decided by the kind of id the card carries.
 *
 * A card is not one flattened string: an album is a browse id ("MPREb_..."), a playlist is a playlist id ("PL...",
 * "OLAK5uy_..."), and a video is neither. Handing an album id to the playlist reader is what made an album open on
 * "no results", so the kind is kept with the id and the tap routes on it.
 */
data class CardTarget(val kind: String, val id: String) {

    companion object {
        const val ALBUM = "album"
        const val PLAYLIST = "playlist"
        const val VIDEO = "video"

        /** The destination for [card]: an album page, a playlist page, or the player. */
        fun of(card: YtAccountApi.MCard): CardTarget = when {
            card.albumId.isNotEmpty() -> CardTarget(ALBUM, card.albumId)
            card.playlistId.isNotEmpty() -> CardTarget(PLAYLIST, card.playlistId)
            else -> CardTarget(VIDEO, "")
        }
    }
}
