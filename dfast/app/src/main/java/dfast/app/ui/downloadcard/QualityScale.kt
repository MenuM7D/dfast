package dfast.app.ui.downloadcard

import dfast.app.database.models.Format

/** Plain-language labels and real sizes for the quality scale of the multi-song sheets. No technical ids, no invented sizes. */
object QualityScale {
    fun bitrate(f: Format): Int {
        val t = f.tbr?.removeSuffix("k")?.toDoubleOrNull()?.toInt() ?: 0
        if (t > 0) return t
        return Regex("(\\d{2,3})").find(f.format_note)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    fun label(f: Format): String {
        val h = f.height?.takeIf { it > 0 }
        if (h != null) return if (h >= 2160) "4K" else "${h}p"
        val b = bitrate(f)
        return if (b > 0) "${b}k " + f.container.lowercase() else f.format_note.replace("~", "").trim().ifBlank { f.format_id }
    }

    /** empty when the size is not really known */
    fun size(bytes: Long): String {
        if (bytes <= 1000) return ""
        val mb = bytes / 1048576.0
        return if (mb >= 1000) "%.1fGB".format(mb / 1024) else if (mb >= 10) "%dMB".format(Math.round(mb)) else "%.1fMB".format(mb)
    }

    fun columns(fs: List<Format>): List<LedChartView.Col> {
        val maxB = fs.maxOfOrNull { it.filesize } ?: 0L
        return fs.mapIndexed { i, f ->
            val frac = if (maxB > 1000 && f.filesize > 1000) (f.filesize.toFloat() / maxB).coerceIn(0.1f, 1f) else (i + 1f) / fs.size.coerceAtLeast(1)
            LedChartView.Col(label(f), size(f.filesize), frac, "")
        }
    }

    fun summary(f: Format): String = listOf(label(f), size(f.filesize).takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ")
}
