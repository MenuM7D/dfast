package dfast.app.database.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CookieFallbackTest {
    private fun main() = File("src/main").let { if (it.exists()) it else File("app/src/main") }.resolve("java/dfast/app")

    @Test fun theParentDomainIsOnlyStrippedForAThreeLabelHost() {
        assertEquals("youtube.com", parentDomainOf("music.youtube.com"))
        assertEquals("example.com", parentDomainOf("www.example.com"))
        assertEquals("example.com", parentDomainOf("example.com"))
        // recorded limitation: a five label host keeps its own host, so one .co.uk site's
        // cookies are never handed to another .co.uk site
        assertEquals("a.b.example.co.uk", parentDomainOf("a.b.example.co.uk"))
    }

    @Test fun theCookieManagerStringBecomesNetscapeEntries() {
        val now = 1_800_000_000L
        val list = parseCookieManagerString("SID=abc; HSID=def", "youtube.com", now)
        assertEquals(2, list.size)
        assertEquals(".youtube.com", list[0].domain)
        assertEquals("/", list[0].path)
        assertTrue(list[0].secure)
        assertEquals(now + 365L * 24 * 60 * 60, list[0].expiry)
        val line = list[0].toNetscapeFormat()
        assertTrue(line.startsWith(".youtube.com\t"))
        assertTrue(line.contains("\t/"))
    }

    @Test fun aPairWithoutAnEqualsIsSkippedAndEmptyInputGivesNothing() {
        assertEquals(1, parseCookieManagerString("novalue; SID=abc", "youtube.com", 0L).size)
        assertEquals(0, parseCookieManagerString("", "youtube.com", 0L).size)
    }

    @Test fun theDatabaseIsReadFirstThenTheCookieManagerThenTheThrow() {
        val src = main().resolve("database/viewmodel/CookieViewModel.kt").readText()
        val db = src.indexOf("runCatching { readCookiesDB(")
        val manager = src.indexOf("?: cookiesFromCookieManager(")
        val thrown = src.indexOf("No cookies found for")
        assertTrue("the store is read first", db in 1 until manager)
        assertTrue("the cookie manager is the fallback", manager in 1 until thrown)
        assertTrue("the throw comes last", thrown > manager)
        assertTrue("a missing store must not throw before the fallback", !src.contains("Cookies File not found!\")}"))
    }

    // the parser below stands in for Android's Uri: it only finds a host when a scheme is present
    private fun schemeOnlyHost(u: String): String? =
        if (u.contains("://")) u.substringAfter("://").substringBefore('/').ifBlank { null } else null

    @Test fun aBareHostIsRetriedWithASchemeInsteadOfFailing() {
        val seen = mutableListOf<String>()
        val host = targetHostOf("soundcloud.com") { u -> seen += u; schemeOnlyHost(u) }
        assertEquals("soundcloud.com", host)
        assertEquals(listOf("soundcloud.com", "https://soundcloud.com"), seen)
    }

    @Test fun aFullUrlIsParsedOnceAndKeepsItsHost() {
        val seen = mutableListOf<String>()
        val host = targetHostOf("https://soundcloud.com/artist/track") { u -> seen += u; schemeOnlyHost(u) }
        assertEquals("soundcloud.com", host)
        assertEquals(listOf("https://soundcloud.com/artist/track"), seen)
    }

    @Test fun nothingUsableStillReturnsNullSoTheCallerThrows() {
        assertEquals(null, targetHostOf("") { u -> schemeOnlyHost(u) })
        assertEquals(null, targetHostOf("   ") { u -> schemeOnlyHost(u) })
    }
}
