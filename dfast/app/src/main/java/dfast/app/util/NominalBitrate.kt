package dfast.app.util

/** Display label only: a measured bitrate close to a standard audio step is shown as that step (131 -> 128). Far from every step it stays as measured. */
object NominalBitrate {
    val STEPS = listOf(48, 64, 96, 128, 160, 192, 256, 320)
    fun label(measured: Double): Int {
        val m = Math.round(measured).toInt().coerceAtLeast(1)
        val s = STEPS.minByOrNull { Math.abs(it - measured) } ?: return m
        return if (Math.abs(s - measured) <= s * 0.04) s else m
    }
}
