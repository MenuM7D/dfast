package dfast.app.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A release page repeated the previous version's bullets because docs/whatsnew.md was not rewritten for the new version.
 * The notes file now names the version it was written for, and the build fails when it does not match build.gradle.
 */
class ReleaseNotesVersionTest {
    private fun file(rel: String) = File("../$rel").let { if (it.exists()) it else File(rel) }

    @Test fun whatsNewIsWrittenForThisVersion() {
        val g = File("build.gradle").let { if (it.exists()) it else File("app/build.gradle") }.readText()
        fun n(name: String) = Regex("def $name = (\\d+)").find(g)!!.groupValues[1].toInt()
        val beta = Regex("def isBeta = (true|false)").find(g)!!.groupValues[1] == "true"
        val build = n("versionBuild")
        val name = "${n("versionMajor")}.${n("versionMinor")}.${n("versionPatch")}" + (if (build > 0) ".$build" else "") + (if (beta) "-beta" else "")
        val notes = file("docs/whatsnew.md").let { if (it.exists()) it else File("../../docs/whatsnew.md") }.readText()
        assertTrue("docs/whatsnew.md must start with <!-- whatsnew-for: $name --> and be rewritten for this version", notes.contains("<!-- whatsnew-for: $name -->"))
        assertTrue(notes.contains("<!-- whatsnew:ar -->") && notes.contains("<!-- whatsnew:en -->"))
    }
}
