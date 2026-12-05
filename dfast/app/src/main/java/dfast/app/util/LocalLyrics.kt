package dfast.app.util

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Lyrics that are already on the phone: a same-name .lrc file next to the audio file, or the
 * lyrics tag inside the file itself. The download path writes the LRC text (with timestamps)
 * into the file's lyrics tag, so both synced and plain lyrics are found here.
 */
object LocalLyrics {
    data class Found(val text: String)

    private const val MAX_BYTES = 32 * 1024 * 1024

    fun read(context: Context, uri: String?): Found? {
        if (uri.isNullOrBlank()) return null
        val file = asFile(uri)
        if (file != null) sidecar(file)?.let { return Found(it) }
        val bytes = (if (file != null) runCatching { file.readBytes() }.getOrNull() else streamOf(context, uri))
            ?.let { if (it.size > MAX_BYTES) it.copyOf(MAX_BYTES) else it } ?: return null
        val text = fromMp3(bytes) ?: fromMp4(bytes) ?: fromFlac(bytes) ?: fromOgg(bytes)
        return text?.takeIf { it.isNotBlank() }?.let { Found(it) }
    }

    private fun asFile(uri: String): File? = when {
        uri.startsWith("file://") -> Uri.parse(uri).path?.let { File(it) }
        uri.startsWith("content://") -> null
        else -> File(uri)
    }

    private fun sidecar(file: File): String? {
        val parent = file.parentFile ?: return null
        val lrc = File(parent, file.nameWithoutExtension + ".lrc")
        if (!lrc.isFile || lrc.length() == 0L) return null
        return runCatching { lrc.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun streamOf(context: Context, uri: String): ByteArray? = runCatching {
        val input = if (uri.startsWith("content://")) context.contentResolver.openInputStream(Uri.parse(uri))
        else File(uri).inputStream()
        input?.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (total < MAX_BYTES) {
                val n = stream.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            out.toByteArray()
        }
    }.getOrNull()

    // ---- ID3v2 (mp3): the USLT frame carries the LRC text ----
    private fun fromMp3(b: ByteArray): String? {
        if (b.size < 10 || b[0] != 'I'.code.toByte() || b[1] != 'D'.code.toByte() || b[2] != '3'.code.toByte()) return null
        val major = b[3].toInt() and 0xFF
        val flags = b[5].toInt() and 0xFF
        val size = syncSafe(b, 6)
        var p = 10
        if (flags and 0x40 != 0) p += if (major >= 4) syncSafe(b, p) else beInt(b, p) + 4
        val end = minOf(b.size, 10 + size)
        while (p + 10 <= end) {
            if (b[p].toInt() == 0) break
            val id = String(b, p, 4, Charsets.ISO_8859_1)
            val frameSize = if (major >= 4) syncSafe(b, p + 4) else beInt(b, p + 4)
            if (frameSize <= 0 || p + 10 + frameSize > b.size) break
            if (id == "USLT") return uslt(b, p + 10, frameSize)
            p += 10 + frameSize
        }
        return null
    }

    private fun uslt(b: ByteArray, offset: Int, size: Int): String? {
        if (size < 5) return null
        val enc = b[offset].toInt() and 0xFF
        var p = offset + 4
        val end = offset + size
        if (enc == 1 || enc == 2) {
            while (p + 1 < end) {
                if (b[p].toInt() == 0 && b[p + 1].toInt() == 0) { p += 2; break }
                p += 2
            }
        } else {
            while (p < end && b[p].toInt() != 0) p++
            p++
        }
        if (p >= end) return null
        val charset = when (enc) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(b, p, end - p, charset).trim('\u0000').trim().takeIf { it.isNotEmpty() }
    }

    // ---- MP4 / m4a: the (c)lyr atom ----
    private fun fromMp4(b: ByteArray): String? {
        if (b.size < 12) return null
        if (String(b, 4, 4, Charsets.ISO_8859_1) != "ftyp") return null
        return findLyr(b, 0, b.size, 0)
    }

    private fun findLyr(b: ByteArray, from: Int, to: Int, depth: Int): String? {
        if (depth > 6) return null
        var p = from
        while (p + 8 <= to) {
            var size = beInt(b, p).toLong() and 0xFFFFFFFFL
            val type = String(b, p + 4, 4, Charsets.ISO_8859_1)
            var header = 8
            if (size == 1L) {
                if (p + 16 > to) return null
                size = beLong(b, p + 8)
                header = 16
            }
            if (size < header) return null
            val end = minOf(to, (p + size).toInt())
            if (type == "\u00a9lyr") {
                var q = p + header
                while (q + 8 <= end) {
                    val dsize = beInt(b, q)
                    if (dsize < 16) break
                    if (String(b, q + 4, 4, Charsets.ISO_8859_1) == "data") {
                        val stop = minOf(end, q + dsize)
                        return String(b, q + 16, stop - (q + 16), Charsets.UTF_8).trim('\u0000').trim().takeIf { it.isNotEmpty() }
                    }
                    q += dsize
                }
            }
            when (type) {
                "moov", "udta", "trak", "mdia", "ilst" -> findLyr(b, p + header, end, depth + 1)?.let { return it }
                "meta" -> findLyr(b, p + header + 4, end, depth + 1)?.let { return it }
            }
            p = end
        }
        return null
    }

    // ---- FLAC: a Vorbis comment block ----
    private fun fromFlac(b: ByteArray): String? {
        if (b.size < 8 || String(b, 0, 4, Charsets.ISO_8859_1) != "fLaC") return null
        var p = 4
        while (p + 4 <= b.size) {
            val last = (b[p].toInt() and 0x80) != 0
            val type = b[p].toInt() and 0x7f
            val len = ((b[p + 1].toInt() and 0xFF) shl 16) or ((b[p + 2].toInt() and 0xFF) shl 8) or (b[p + 3].toInt() and 0xFF)
            val start = p + 4
            if (type == 4) return vorbisComment(b, start, len)
            p = start + len
            if (last) break
        }
        return null
    }

    private fun vorbisComment(b: ByteArray, start: Int, len: Int): String? {
        var p = start
        val end = minOf(b.size, start + len)
        if (p + 4 > end) return null
        p += 4 + leInt(b, p)
        if (p + 4 > end) return null
        val count = leInt(b, p)
        p += 4
        repeat(count.coerceIn(0, 4096)) {
            if (p + 4 > end) return null
            val l = leInt(b, p)
            p += 4
            if (l <= 0 || p + l > end) return null
            val entry = String(b, p, l, Charsets.UTF_8)
            p += l
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).uppercase()
                if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "UNSYNCED LYRICS") {
                    return entry.substring(eq + 1).trim().takeIf { it.isNotEmpty() }
                }
            }
        }
        return null
    }

    // ---- Ogg / Opus: a Vorbis comment in the first pages ----
    private fun fromOgg(b: ByteArray): String? {
        for (key in listOf("LYRICS=", "UNSYNCEDLYRICS=")) {
            val at = indexOf(b, key)
            if (at < 0) continue
            val start = at + key.length
            var end = start
            while (end < b.size && b[end].toInt() != 0) end++
            if (end <= start) continue
            val text = String(b, start, end - start, Charsets.UTF_8).trim()
            if (text.isNotEmpty()) return text
        }
        return null
    }

    private fun indexOf(b: ByteArray, key: String): Int {
        val k = key.toByteArray(Charsets.ISO_8859_1)
        outer@ for (i in 0..(b.size - k.size)) {
            for (j in k.indices) if (b[i + j] != k[j]) continue@outer
            return i
        }
        return -1
    }

    private fun syncSafe(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0x7F) shl 21) or ((b[at + 1].toInt() and 0x7F) shl 14) or
            ((b[at + 2].toInt() and 0x7F) shl 7) or (b[at + 3].toInt() and 0x7F)

    private fun beInt(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    private fun beLong(b: ByteArray, at: Int): Long =
        ((beInt(b, at).toLong() and 0xFFFFFFFFL) shl 32) or (beInt(b, at + 4).toLong() and 0xFFFFFFFFL)

    private fun leInt(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or
            ((b[at + 2].toInt() and 0xFF) shl 16) or ((b[at + 3].toInt() and 0xFF) shl 24)
}
