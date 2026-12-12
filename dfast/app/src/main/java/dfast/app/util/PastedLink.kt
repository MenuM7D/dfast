package dfast.app.util

/** A pasted watch link that also carries a playlist: the video is what was pasted, so the playlist part is dropped. */
object PastedLink {
    /** Only an explicit playlist page is a playlist; watch and short video URLs can also carry list=. */
    fun playlistUrl(text: String): String? {
        val raw = text.trim()
        val uri = runCatching { java.net.URI(if (raw.contains("://")) raw else "https://$raw") }.getOrNull() ?: return null
        if ((!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) ||
            uri.rawUserInfo != null || uri.port != -1 || uri.rawPath?.trimEnd('/') != "/playlist") return null
        val host = when (uri.host?.lowercase(java.util.Locale.ROOT)) {
            "music.youtube.com" -> "music.youtube.com"
            "youtube.com", "www.youtube.com", "m.youtube.com", "youtu.be", "www.youtu.be" -> "www.youtube.com"
            else -> return null
        }
        val id = uri.rawQuery?.split('&')?.firstOrNull { it.startsWith("list=") }?.substringAfter('=') ?: return null
        if (!id.matches(Regex("[A-Za-z0-9_-]+"))) return null
        return "https://$host/playlist?list=$id"
    }

    /** Drops every list= parameter, whether it comes first (?list=) or after the video id (&list=). Other parameters stay. */
    fun withoutPlaylist(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val kept = url.substring(q + 1).split('&').filter { it.isNotEmpty() && !it.startsWith("list=") }
        return url.substring(0, q) + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    }
}
