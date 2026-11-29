package dfast.app.ui

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AppIconTest {
    private val main = File("src/main").let { if (it.exists()) it else File("app/src/main") }
    private val theme get() = File(main, "java/dfast/app/util/ThemeUtil.kt").readText()
    private val manifest get() = File(main, "AndroidManifest.xml").readText()

    private fun alias(name: String): String {
        val i = manifest.indexOf("android:name=\".$name\"")
        assertTrue("alias $name", i > 0)
        return manifest.substring(manifest.lastIndexOf("<activity-alias", i), manifest.indexOf("</activity-alias>", i))
    }

    @Test fun noIconPickerAnymore() {
        val prefs = File(main, "res/xml/general_preferences.xml").readText()
        assertFalse(prefs.contains("dfast_icon"))
        assertFalse(File(main, "java/dfast/app/ui/more/settings/SettingsPages.kt").readText().contains("dfast_icon"))
        assertFalse(File(main, "java/dfast/app/ui/more/settings/general/GeneralSettingsModule.kt").readText().let { it.contains("dfast_icon") || it.contains("IconsSheetAdapter") })
        assertFalse(File(main, "java/dfast/app/ui/adapter/IconsSheetAdapter.kt").exists())
        assertFalse(File(main, "res/layout/app_icon_item.xml").exists())
        for (x in listOf("object Default : AppIcon", "availableIcons", "applyIconAndRestart", "restartIntoIcon", "iconReadback", "fun updateAppIcon", "migrateIconMode")) assertFalse(x, theme.contains(x))
        // the theme dialog still uses its own string, which stays
        assertTrue(File(main, "res/values/strings.xml").readText().contains("name=\"app_icon_change\""))
        assertFalse(File(main, "res/values/strings.xml").readText().let { it.contains("name=\"app_icon\"") || it.contains("name=\"app_icon_change_later\"") })
    }

    @Test fun theMainLauncherEntryIsUntouchedSoAnUpdateKeepsTheIcon() {
        val d = alias("Default")
        assertTrue(d.contains("android:enabled=\"true\"") && d.contains("android:targetActivity=\".MainActivity\""))
        assertTrue(d.contains("android.intent.category.LAUNCHER") && d.contains("@mipmap/ic_launcher\"") && d.contains("@mipmap/ic_launcher_round\""))
        assertEquals(1, Regex("<activity-alias[^>]*?android:name=\"\\.Default\"").findAll(manifest).count())
    }

    @Test fun otherIconAliasesStayDormantSoAPhoneThatHadOneKeepsAnEntry() {
        for (n in listOf("DarkIcon", "LightIcon", "BlueIcon", "GreenIcon")) {
            val a = alias(n)
            assertTrue(n, a.contains("android:enabled=\"false\"") && a.contains("android.intent.category.LAUNCHER"))
        }
        val f = theme.substring(theme.indexOf("fun keepDefaultIcon"))
        assertTrue(f.contains("IconSwitch.iconSteps(\"Default\", launcherAliases.associateWith { state(it) })"))
        assertTrue(theme.contains("val launcherAliases = listOf(\"Default\", \"LightIcon\", \"DarkIcon\", \"BlueIcon\", \"GreenIcon\")"))
        assertTrue(theme.contains("        keepDefaultIcon(activity)"))
        for (f2 in listOf("ic_launcher_blue", "ic_launcher_green", "ic_launcher_round_blue", "ic_launcher_round_green"))
            assertFalse(f2, File(main, "res/mipmap-anydpi-v26/$f2.xml").exists())
    }

    @Test fun exactlyOneLauncherAliasStartsEnabled() {
        assertTrue(alias("Default").contains("android:enabled=\"true\""))
        for (n in listOf("DarkIcon", "LightIcon", "BlueIcon", "GreenIcon")) assertTrue(n, alias(n).contains("android:enabled=\"false\""))
    }

    @Test fun newIconsAreTheCurrentChevronInsideTheSafeZone() {
        for ((f, col) in listOf("ic_launcher_foreground_dark" to "#8E84FF", "ic_launcher_foreground_light" to "#4A3FE0")) {
            val t = File(main, "res/drawable/$f.xml").readText()
            assertTrue(f, t.contains(col))
            val nums = Regex("[ML]\\s*([0-9.]+),([0-9.]+)").findAll(t).map { it.groupValues[1].toDouble() to it.groupValues[2].toDouble() }.toList()
            assertTrue(nums.isNotEmpty())
            for ((x, y) in nums) assertTrue("$f $x,$y inside 18..90", x in 18.0..90.0 && y in 18.0..90.0)
            // same chevron paths as the default icon
            val d = File(main, "res/drawable/ic_launcher_foreground.xml").readText()
            assertTrue(d.contains("M39,32.75 L54,47.75") && t.contains("M39,32.75 L54,47.75"))
        }
        for (n in listOf("ic_launcher_light", "ic_launcher_round_light")) assertTrue(File(main, "res/mipmap-anydpi-v26/$n.xml").readText().contains("ic_launcher_foreground_light"))
        assertTrue(File(main, "res/drawable/ic_launcher_background_dark.xml").readText().contains("#0B0B10"))
        assertTrue(File(main, "res/drawable/ic_launcher_background_light.xml").readText().contains("#F6F6F9"))
    }

    @Test fun newIconIsEnabledFirstAndNothingIsTouchedWhenAlreadyRight() {
        val all = listOf("Default", "LightIcon", "DarkIcon", "BlueIcon", "GreenIcon")
        fun st(on: String) = all.associateWith { it == on }
        assertEquals(listOf("LightIcon" to true, "Default" to false), dfast.app.util.IconSwitch.iconSteps("LightIcon", st("Default")))
        assertEquals(emptyList<Pair<String, Boolean>>(), dfast.app.util.IconSwitch.iconSteps("Default", st("Default")))
        assertEquals(listOf("Default" to true, "BlueIcon" to false), dfast.app.util.IconSwitch.iconSteps("Default", st("BlueIcon")))
        assertEquals(listOf("DarkIcon" to true), dfast.app.util.IconSwitch.iconSteps("DarkIcon", all.associateWith { false }))
        assertEquals("Default", dfast.app.util.IconSwitch.targetAlias("Default")); assertEquals("DarkIcon", dfast.app.util.IconSwitch.targetAlias("DarkIcon"))
    }

    @Test fun anUpdatedPhoneThatHadAnotherIconIsBroughtBackToDefaultWithoutEverHavingNoEntry() {
        val all = listOf("Default", "LightIcon", "DarkIcon", "BlueIcon", "GreenIcon")
        for (had in all.drop(1)) {
            val steps = dfast.app.util.IconSwitch.iconSteps("Default", all.associateWith { it == had })
            assertEquals(listOf("Default" to true, had to false), steps) // the new entry is on before the old one goes off
        }
    }
}
