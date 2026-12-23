package dfast.app.util

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * One video's playable links, asked from a client we choose: the visionOS client of YouTube's own player call.
 *
 * Why this exists: the engine we ship asks through whatever client its library decides, and the answer on this
 * network has been "retry", "stalled" and "no video stream". 0.27.0 of that library made the visionOS client
 * mandatory for playback because it is the client that still answers with plain, playable links. This asks the same
 * client directly, from our own code, so the choice of client is ours and a change to it is one profile here - the
 * library keeps search, channels and playlists untouched.
 *
 * Identity is read from the library's own constants (ClientsConstants of 0.27.1), not from memory: client id 101,
 * name VISIONOS, version 1.04, device RealityDevice17,1, visionOS 26.6.0.23O770.
 *
 * Nothing here throws and nothing here is trusted: an empty list means "this path has nothing", and the caller keeps
 * its own rungs exactly as they were.
 */
object YtVisionOs {
    private const val CLIENT_ID = "101"
    private const val CLIENT_NAME = "VISIONOS"
    private const val CLIENT_VERSION = "1.04"
    private const val DEVICE_MODEL = "RealityDevice17,1"
    private const val OS_VERSION = "26.6.0.23O770"
    private const val UA = "com.google.visionos.youtube/1.04 (RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X; en) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"

    /**
     * One stream from the answer. [mime] is the full mimeType, so "audio/mp4" and "video/mp4" are told apart.
     * [progressive] marks a stream from the answer's `formats` array - a ready-made file that already carries both
     * picture and sound - as opposed to an adaptive stream, which carries one or the other.
     */
    data class F(val mime: String, val height: Int, val bitrate: Int, val url: String, val progressive: Boolean = false)

    /** A video link and the audio link that goes with it; one element when the answer carries a ready-made file. */
    fun candidates(videoId: String, language: String, timeoutMs: Int = 6_000): List<String> = try {
        if (!videoId.matches(Regex("[A-Za-z0-9_-]{11}"))) emptyList() else {
            val client = JSONObject()
                .put("clientName", CLIENT_NAME).put("clientVersion", CLIENT_VERSION).put("clientId", CLIENT_ID)
                .put("hl", language.ifEmpty { "en" }).put("gl", "US")
                .put("deviceMake", "Apple").put("deviceModel", DEVICE_MODEL)
                .put("osName", "visionOS").put("osVersion", OS_VERSION)
                .put("clientScreen", "WATCH")
            val body = JSONObject().put("context", JSONObject().put("client", client))
                .put("videoId", videoId).put("contentCheckOk", true).put("racyCheckOk", true)
            val c = (URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = timeoutMs; readTimeout = timeoutMs
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Origin", "https://www.youtube.com")
                setRequestProperty("X-YouTube-Client-Name", CLIENT_ID)
                setRequestProperty("X-YouTube-Client-Version", CLIENT_VERSION)
                setRequestProperty("User-Agent", UA)
            }
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299 || text.isEmpty()) emptyList() else {
                val root = JSONObject(text)
                val status = root.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
                if (status.isNotEmpty() && status != "OK") emptyList() else pick(parse(root.optJSONObject("streamingData")))
            }
        }
    } catch (t: Throwable) {
        emptyList()
    }

    /** Every stream the answer carries that already has a plain url (a ciphered one is not this path's job). */
    fun parse(sd: JSONObject?): List<F> {
        if (sd == null) return emptyList()
        val out = ArrayList<F>()
        fun take(arr: JSONArray?, ready: Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val f = arr.optJSONObject(i) ?: continue
                val u = f.optString("url")
                if (u.isEmpty()) continue
                out.add(F(f.optString("mimeType"), f.optInt("height", 0), f.optInt("bitrate", 0), u, ready))
            }
        }
        take(sd.optJSONArray("formats"), true)
        take(sd.optJSONArray("adaptiveFormats"), false)
        return out
    }

    /**
     * The pair to hand the player: a ready-made video+audio file when the answer has one, otherwise the tallest
     * avc1/H.264 video with the best m4a audio. h264 first because it is what the player's own decoder plays without
     * argument; any other codec only when there is nothing else.
     */
    fun pick(formats: List<F>): List<String> {
        fun isVideo(f: F) = f.mime.startsWith("video/")
        fun isAudio(f: F) = f.mime.startsWith("audio/")
        // a ready-made file already carries picture and sound, so it is the whole answer on its own
        formats.filter { it.progressive && isVideo(it) && it.height > 0 }.maxByOrNull { it.height }
            ?.let { return listOf(it.url) }
        // adaptive: the tallest h264 picture plus the best m4a sound, and nothing at all unless both exist
        val video = formats.filter { !it.progressive && isVideo(it) && it.height > 0 }
            .sortedWith(compareByDescending<F> { if (it.mime.contains("avc1")) 1 else 0 }.thenByDescending { it.height })
            .firstOrNull()
        val audio = formats.filter { !it.progressive && isAudio(it) && it.mime.contains("mp4") }
            .maxByOrNull { it.bitrate }
        if (video == null || audio == null) return emptyList()
        return listOf(video.url, audio.url)
    }
}
