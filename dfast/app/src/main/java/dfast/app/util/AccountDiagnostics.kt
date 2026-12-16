package dfast.app.util

import android.content.Context
import android.webkit.CookieManager
import androidx.preference.PreferenceManager
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Developer mode only: says where the sign-in chain stands, one link at a time.
 * It reports cookie NAMES and never a cookie value. Read-only: it sends the same two
 * requests the shelves use and reports the HTTP status each one returned.
 */
object AccountDiagnostics {
    private const val WEB = "WEB"
    private const val WEB_VER = "2.20251120.01.00"

    private fun namesFromFile(f: File): List<String> {
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { raw ->
            val line = raw.removePrefix("#HttpOnly_")
            if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
            val p = line.split("\t")
            if (p.size >= 7) p[5] else null
        }
    }

    private fun namesFromWeb(c: Context): List<String> {
        val raw = CookieManager.getInstance().getCookie("https://www.youtube.com").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(";").mapNotNull { it.trim().substringBefore("=").takeIf { n -> n.isNotBlank() } }
    }

    private fun authIn(names: List<String>) = names.any { it == "SAPISID" || it == "__Secure-3PAPISID" }

    private fun sha1(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Returns the HTTP status and body text, 0 when there is no auth cookie to send, -1 on a network error. */
    private fun probe(c: Context, path: String, extra: JSONObject, host: String, client: String, ver: String): Pair<Int, String> {
        val ck = HashMap<String, String>()
        val f = GoogleAccount.sessionFile(c)
        if (f.exists()) f.readLines().forEach { raw ->
            val line = raw.removePrefix("#HttpOnly_")
            if (line.isBlank() || line.startsWith("#")) return@forEach
            val p = line.split("\t")
            if (p.size >= 7 && (p[0].contains("youtube.com") || p[0].contains("google.com"))) ck[p[5]] = p[6]
        }
        val sapisid = ck["SAPISID"] ?: ck["__Secure-3PAPISID"] ?: return 0 to ""
        return try {
            val ts = System.currentTimeMillis() / 1000
            val origin = "https://$host"
            val body = extra.put("context", JSONObject().put("client", JSONObject()
                .put("clientName", client).put("clientVersion", ver).put("hl", dfast.app.util.LocaleUtil.currentLocale().language.ifEmpty { "en" })))
            val conn = URL("$origin/youtubei/v1/$path?prettyPrint=false").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"; conn.doOutput = true; conn.connectTimeout = 15000; conn.readTimeout = 20000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Cookie", ck.entries.joinToString("; ") { "${it.key}=${it.value}" })
            conn.setRequestProperty("Authorization", "SAPISIDHASH ${ts}_${sha1("$ts $sapisid $origin")}")
            conn.setRequestProperty("Origin", origin); conn.setRequestProperty("X-Origin", origin)
            conn.setRequestProperty("X-Goog-AuthUser", "0")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
            code to text
        } catch (e: Exception) { -1 to (e.javaClass.simpleName + ": " + (e.message ?: "")) }
    }

    private fun find(o: Any?, key: String): JSONObject? {
        when (o) {
            is JSONObject -> {
                o.optJSONObject(key)?.let { return it }
                o.keys().forEach { k -> find(o.opt(k), key)?.let { return it } }
            }
            is org.json.JSONArray -> for (i in 0 until o.length()) find(o.opt(i), key)?.let { return it }
        }
        return null
    }

    private fun lastThumb(o: JSONObject?): String {
        val th = o?.optJSONArray("thumbnails") ?: return ""
        var u = th.optJSONObject(th.length() - 1)?.optString("url").orEmpty()
        if (u.startsWith("//")) u = "https:$u"
        return u
    }

    private fun txt(o: JSONObject?): String {
        if (o == null) return ""
        o.optString("simpleText").takeIf { it.isNotEmpty() }?.let { return it }
        val r = o.optJSONArray("runs") ?: return o.optString("content")
        return (0 until r.length()).joinToString("") { r.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private val DESKTOP_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

    /** One variant of the same two calls. cookie = Cookie header, hashes = which Authorization form, ua = User-Agent. */
    private fun variant(c: Context, label: String, cookie: String, hashes: String, ua: String): Pair<String, String> {
        val map = HashMap<String, String>()
        cookie.split(";").forEach { val k = it.trim().substringBefore("="); val v = it.trim().substringAfter("=", ""); if (k.isNotBlank()) map[k] = v }
        val origin = "https://www.youtube.com"
        val ts = System.currentTimeMillis() / 1000
        fun h(name: String, key: String?) = if (key == null) null else "$name ${ts}_${sha1("$ts $key $origin")}"
        val sap = map["SAPISID"] ?: map["__Secure-3PAPISID"]
        val auth = when (hashes) {
            "none" -> null
            "one" -> h("SAPISIDHASH", sap)
            else -> listOfNotNull(h("SAPISIDHASH", sap), h("SAPISID1PHASH", map["__Secure-1PAPISID"] ?: sap), h("SAPISID3PHASH", map["__Secure-3PAPISID"] ?: sap)).joinToString(" ")
        }
        fun open(url: String, post: Boolean): HttpURLConnection {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false; conn.connectTimeout = 15000; conn.readTimeout = 20000
            conn.requestMethod = if (post) "POST" else "GET"
            if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
            if (auth != null) conn.setRequestProperty("Authorization", auth)
            conn.setRequestProperty("Origin", origin); conn.setRequestProperty("X-Origin", origin)
            conn.setRequestProperty("X-Goog-AuthUser", "0"); conn.setRequestProperty("User-Agent", ua)
            return conn
        }
        val sw = try {
            val conn = open("$origin/getAccountSwitcherEndpoint", false)
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
            "switcher $code ${body.length}B name=" + body.contains("accountName")
        } catch (e: Exception) { "switcher ERR ${e.javaClass.simpleName}" }
        val br = try {
            val conn = open("$origin/youtubei/v1/browse?prettyPrint=false", true)
            conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("browseId", "FEchannels").put("context", JSONObject().put("client", JSONObject()
                .put("clientName", WEB).put("clientVersion", WEB_VER).put("hl", "en")))
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val t = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
            "subs $code ${t.length}B channels=" + Regex("\"channelRenderer\"").findAll(t).count()
        } catch (e: Exception) { "subs ERR ${e.javaClass.simpleName}" }
        return label to "$sw | $br"
    }

    /** Call off the main thread. */
    fun report(c: Context): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        val p = PreferenceManager.getDefaultSharedPreferences(c)
        val f = GoogleAccount.sessionFile(c)
        out += "signed-in flag" to p.getBoolean("google_signed_in", false).toString()
        out += "cookie file" to if (f.exists()) "yes, ${f.length()} bytes, ${f.readLines().size} lines" else "MISSING"
        val fileNames = namesFromFile(f)
        out += "cookie names in file (${fileNames.size})" to fileNames.joinToString(", ").ifBlank { "none" }
        out += "auth cookie in file" to if (authIn(fileNames)) "present" else "MISSING (SAPISID / __Secure-3PAPISID)"
        val webNames = namesFromWeb(c)
        out += "cookie names in WebView (${webNames.size})" to webNames.joinToString(", ").ifBlank { "none" }
        out += "auth cookie in WebView" to if (authIn(webNames)) "present" else "MISSING"

        val menu = probe(c, "account/account_menu", JSONObject(), "www.youtube.com", WEB, WEB_VER)
        out += "account_menu HTTP" to when (menu.first) {
            0 -> "not sent (no auth cookie in file)"
            -1 -> "network error: ${menu.second}"
            else -> "${menu.first}"
        }
        if (menu.first in 200..299) {
            val name = txt(find(org.json.JSONObject(menu.second), "accountName"))
            val photo = lastThumb(find(org.json.JSONObject(menu.second), "accountPhoto"))
            out += "accountName in response" to name.ifBlank { "(none)" }
            out += "accountPhoto in response" to if (photo.isBlank()) "(none)" else photo
        }
        val prof = try { YtProfile.fetch(c) } catch (e: Exception) { null }
        out += "profile endpoint HTTP" to (if (YtProfile.lastStatus == 0) "not sent (no auth cookie in file)" else "${YtProfile.lastStatus}")
        out += "profile name / photo" to if (prof == null) "(none)" else "name: ${prof.first.ifBlank { "(none)" }} | photo: ${prof.second.ifBlank { "(none)" }}"
        val subs = probe(c, "browse", JSONObject().put("browseId", "FEchannels"), "www.youtube.com", WEB, WEB_VER)
        out += "subs request (FEchannels) HTTP" to when (subs.first) {
            0 -> "not sent (no auth cookie in file)"
            -1 -> "network error: ${subs.second}"
            else -> "${subs.first}"
        }
        val fileCookie = run {
            val m = LinkedHashMap<String, String>()
            if (f.exists()) f.readLines().forEach { raw ->
                val line = raw.removePrefix("#HttpOnly_")
                if (line.isBlank() || line.startsWith("#")) return@forEach
                val q = line.split("\t")
                if (q.size >= 7 && (q[0].contains("youtube.com") || q[0].contains("google.com"))) m[q[5]] = q[6]
            }
            m.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
        val webCookie = CookieManager.getInstance().getCookie("https://www.youtube.com").orEmpty()
        val webUa = try { android.webkit.WebSettings.getDefaultUserAgent(c) } catch (e: Exception) { DESKTOP_UA }
        out += variant(c, "V1 file cookies, one hash (as the app sends)", fileCookie, "one", DESKTOP_UA)
        out += variant(c, "V2 WebView cookies, one hash", webCookie, "one", DESKTOP_UA)
        out += variant(c, "V3 WebView cookies, three hashes", webCookie, "three", DESKTOP_UA)
        out += variant(c, "V4 WebView cookies, no Authorization", webCookie, "none", DESKTOP_UA)
        val ytFirst = run {
            val m = LinkedHashMap<String, String>()
            val lines = if (f.exists()) f.readLines().map { it.removePrefix("#HttpOnly_") }.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split("\t") }.filter { it.size >= 7 } else emptyList()
            lines.filter { it[0].contains("google.com") && !it[0].contains("youtube.com") }.forEach { m[it[5]] = it[6] }
            lines.filter { it[0].contains("youtube.com") }.forEach { m[it[5]] = it[6] }
            m.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
        out += variant(c, "V6 file cookies, youtube.com value wins, one hash", ytFirst, "one", DESKTOP_UA)
        out += variant(c, "V5 WebView cookies, three hashes, WebView UA", webCookie, "three", webUa)
        return out
    }
}
