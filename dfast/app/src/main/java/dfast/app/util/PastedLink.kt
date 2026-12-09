package dfast.app.util

/** A pasted watch link that also carries a playlist: the video is what was pasted, so the playlist part is dropped. */
object PastedLink {
    /** Drops every list= parameter, whether it comes first (?list=) or after the video id (&list=). Other parameters stay. */
    fun withoutPlaylist(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val kept = url.substring(q + 1).split('&').filter { it.isNotEmpty() && !it.startsWith("list=") }
        return url.substring(0, q) + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    }
}
