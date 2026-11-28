package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class NightModeTest {
    @Test fun themeSettingDecidesOnDefaultPalette() {
        assertEquals(NightMode.LIGHT, NightMode.pick("Light", "black"))
        assertEquals(NightMode.DARK, NightMode.pick("Dark", "black"))
        assertEquals(NightMode.SYSTEM, NightMode.pick("System", "black"))
        assertEquals(NightMode.SYSTEM, NightMode.pick(null, null))
    }

    @Test fun colouredPalettesStayDark() {
        for (p in listOf("orbit", "amoled", "blue", "purple", "green", "red", "sunset", "graphite"))
            assertEquals(NightMode.DARK, NightMode.pick("Light", p))
    }

    /** Regression: the Theme setting was read and then ignored; updateTheme must feed it to NightMode. */
    @Test fun updateThemeUsesTheThemeSetting() {
        val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
        val f = File(main, "java/dfast/app/util/ThemeUtil.kt")
        val s = f.readText()
        assert(s.contains("NightMode.pick(theme"))
        assert(!s.contains("val followSystem"))
    }
}
