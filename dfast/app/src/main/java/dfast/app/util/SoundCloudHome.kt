package dfast.app.util

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * SoundCloud's own home sections, read from api-v2 mixed-selections with the public client id the extractor already
 * resolves. Sections and cards keep the order the service returns them in: nothing here ranks, sorts or flattens.
 * Additive: SoundCloudCharts and the extractor are untouched.
 */
object SoundCloudHome {

    const val MIXED = "https://api-v2.soundcloud.com/mixed-selections"

    data class Card(val title: String, val sub: String, val thumb: String, val url: String)
    data class Section(val title: String, val cards: List<Card>)

    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    fun url(clientId: String, limit: Int = 12): String = "$MIXED?limit=$limit&client_id=$clientId"

    private fun get(url: String, timeout: Int = 15000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json,*/*")
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode} for $url")
            return BufferedReader(InputStreamReader(c.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Pure: the service's sections, in its order, as cards. A section with no usable items is dropped, never faked. */
    fun parse(body: String, perSection: Int = 12): List<Section> {
        val out = ArrayList<Section>()
        val arr = JSONObject(body).optJSONArray("collection") ?: return out
        for (i in 0 until arr.length()) {
            val sel = arr.optJSONObject(i) ?: continue
            val title = sel.optString("title")
            if (title.isBlank()) continue
            val items = sel.optJSONObject("items")?.optJSONArray("collection") ?: continue
            val cards = ArrayList<Card>()
            for (j in 0 until items.length()) {
                if (cards.size >= perSection) break
                val it = items.optJSONObject(j) ?: continue
                val t = it.optString("title")
                if (t.isBlank()) continue
                // org.json turns a JSON null into the literal string "null", which is not blank and makes Picasso
                // request a picture called null: treat it as absent (this is why the genre cards drew empty tiles).
                var art = it.optString("artwork_url").let { v -> if (v == "null") "" else v }
                if (art.isBlank()) art = it.optString("calculated_artwork_url").let { v -> if (v == "null") "" else v }
                if (art.isBlank()) art = it.optJSONObject("user")?.optString("avatar_url").let { v -> if (v == null || v == "null") "" else v }
                art = art.replace("-large.", "-t500x500.")
                val tracks = it.optInt("track_count", 0)
                cards.add(Card(t, if (tracks > 0) tracks.toString() else "", art, it.optString("permalink_url")))
            }
            if (cards.isNotEmpty()) out.add(Section(title, cards))
        }
        return out
    }

    /** Null on any failure, never a fake section. */
    fun fetch(perSection: Int = 12): List<Section>? {
        val id = SoundCloudCharts.resolveClientId() ?: return null
        val body = try { get(url(id, perSection)) } catch (e: Exception) { return null }
        val s = try { parse(body, perSection) } catch (e: Exception) { emptyList() }
        return s.ifEmpty { null }
    }
}
