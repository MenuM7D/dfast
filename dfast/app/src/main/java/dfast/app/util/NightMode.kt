package dfast.app.util

/** Pure rule for light/dark (plain JVM, unit tested): the Theme setting decides; coloured palettes have no light version and stay dark. */
object NightMode {
    const val SYSTEM = "system"
    const val DARK = "dark"
    const val LIGHT = "light"

    fun pick(theme: String?, palette: String?): String {
        if ((palette ?: "black") != "black") return DARK
        return when (theme) {
            "Dark" -> DARK
            "Light" -> LIGHT
            else -> SYSTEM
        }
    }
}
