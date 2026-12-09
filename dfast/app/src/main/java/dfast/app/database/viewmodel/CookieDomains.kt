package dfast.app.database.viewmodel

import dfast.app.ui.more.cookies.WebViewActivity

/**
 * Ours, not upstream's. Upstream takes the last two labels of any host, which turns
 * a.b.example.co.uk into co.uk and would hand one .co.uk site's cookies to an unrelated
 * .co.uk site. Only strip a label when the host has exactly three of them, so
 * music.youtube.com becomes youtube.com while a.b.example.co.uk keeps its own host.
 * The tradeoff: a four-label host keeps its own host instead of a parent domain. That costs
 * nothing for youtube.com, music.youtube.com or m.soundcloud.com, and it is the safe side to
 * be wrong on, because the other side hands cookies to an unrelated site.
 */
internal fun parentDomainOf(host: String): String {
    val labels = host.split('.').filter { it.isNotBlank() }
    return if (labels.size == 3) labels.takeLast(2).joinToString(".") else host
}

/**
 * CookieManager.getCookie gives only name=value pairs, so path, secure and expiry get the
 * defaults yt-dlp accepts. A pair without "=" is not a cookie and is skipped.
 */
internal fun parseCookieManagerString(
    raw: String,
    parentDomain: String,
    nowSeconds: Long
): List<WebViewActivity.CookieItem> {
    if (raw.isBlank()) return listOf()
    val expiry = nowSeconds + 365L * 24 * 60 * 60
    return raw.split(";").mapNotNull { pair ->
        if (!pair.contains("=")) return@mapNotNull null
        val name = pair.substringBefore("=").trim()
        if (name.isEmpty()) return@mapNotNull null
        WebViewActivity.CookieItem(
            domain = ".$parentDomain",
            name = name,
            value = pair.substringAfter("=").trim(),
            path = "/",
            secure = true,
            expiry = expiry
        )
    }
}
