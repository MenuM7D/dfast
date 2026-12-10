package dfast.app.util

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The signed-in profile: the account name and the avatar picture.
 *
 * The youtubei account_menu reply no longer carries them (a real signed-in session answered 200 with neither
 * accountName nor accountPhoto in it), so they are read from YouTube's own account switcher endpoint instead,
 * the same reply the sign-in page reads in the browser. Read-only: one GET with the session cookies.
 */
object YtProfile {
    /** The status the last [fetch] got, for the developer card: 0 when nothing was sent. */
    @Volatile var lastStatus: Int = 0

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun find(o: Any?, key: String): JSONObject? {
        when (o) {
            is JSONObject -> {
                o.optJSONObject(key)?.let { return it }
                o.keys().forEach { k -> find(o.opt(k), key)?.let { return it } }
            }
            is JSONArray -> for (i in 0 until o.length()) find(o.opt(i), key)?.let { return it }
        }
        return null
    }

    private fun txt(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val r = o.optJSONArray("runs") ?: return o.optString("content")
        return (0 until r.length()).joinToString("") { r.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private fun lastThumb(o: JSONObject?): String {
        val th = o?.optJSONArray("thumbnails") ?: return ""
        var u = th.optJSONObject(th.length() - 1)?.optString("url").orEmpty()
        if (u.startsWith("//")) u = "https:$u"
        return u
    }

    /** Name and photo from the account switcher endpoint, or null when the session cannot answer. Call off the main thread. */
    fun fetch(c: Context): Pair<String, String>? = try {
        val f = GoogleAccount.sessionFile(c)
        if (!f.exists()) null else {
            val ck = HashMap<String, String>()
            val rows = f.readLines().map { it.removePrefix("#HttpOnly_") }.filter { it.isNotBlank() && !it.startsWith("#") }
                .map { it.split("\t") }.filter { it.size >= 7 && (it[0].contains("youtube.com") || it[0].contains("google.com")) }
            // The file holds the youtube.com cookies and then the accounts.google.com ones. Where a name is in both, the
            // youtube.com value is the one YouTube accepts, so it is applied last.
            rows.filter { !it[0].contains("youtube.com") }.forEach { ck[it[5]] = it[6] }
            rows.filter { it[0].contains("youtube.com") }.forEach { ck[it[5]] = it[6] }
            val sapisid = ck["SAPISID"] ?: ck["__Secure-3PAPISID"]
            if (sapisid == null) null else {
                val origin = "https://www.youtube.com"
                val ts = System.currentTimeMillis() / 1000
                val conn = URL("$origin/getAccountSwitcherEndpoint").openConnection() as HttpURLConnection
                conn.requestMethod = "GET"; conn.connectTimeout = 15000; conn.readTimeout = 20000
                conn.setRequestProperty("Cookie", ck.entries.joinToString("; ") { "${it.key}=${it.value}" })
                conn.setRequestProperty("Authorization", "SAPISIDHASH ${ts}_${sha1("$ts $sapisid $origin")}")
                conn.setRequestProperty("Origin", origin); conn.setRequestProperty("X-Origin", origin)
                conn.setRequestProperty("X-Goog-AuthUser", "0")
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
                lastStatus = conn.responseCode
                if (conn.responseCode in 200..299) {
                    // The reply starts with a non-JSON guard line, so it is read as text, the same way the sign-in page reads it.
                    val t = conn.inputStream.bufferedReader().readText()
                    fun unesc(x: String) = Regex("\\\\u([0-9a-fA-F]{4})").replace(x) { it.groupValues[1].toInt(16).toChar().toString() }.replace("\\\"", "\"").replace("\\/", "/")
                    val name = Regex("\"accountName\":\\{\"simpleText\":\"([^\"]+)\"").find(t)?.groupValues?.get(1)?.let { unesc(it) }.orEmpty()
                    val photo = Regex("\"accountPhoto\":\\{\"thumbnails\":\\[\\{\"url\":\"([^\"]+)\"").find(t)?.groupValues?.get(1)?.let { unesc(it) }.orEmpty()
                    if (name.isNotBlank() || photo.isNotBlank()) name to photo else null
                } else null
            }
        }
    } catch (e: Exception) { null }

    /** Reads the profile and stores it, so it survives a restart. Returns true when something was saved. Call off the main thread. */
    fun save(c: Context): Boolean {
        if (!GoogleAccount.isSignedIn(c)) return false
        val info = fetch(c) ?: return false
        val name = info.first.ifBlank { GoogleAccount.accountName(c) }
        val photo = info.second.ifBlank { GoogleAccount.accountPhoto(c) }
        if (name == GoogleAccount.accountName(c) && photo == GoogleAccount.accountPhoto(c)) return false
        GoogleAccount.setAccount(c, name, photo)
        return true
    }
}
