package dfast.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A (owner-approved): the authenticated extraction goes first only when it is worth it. The rule is pinned here so a
 * later change cannot quietly make every play account-first for a signed-out user, or keep preferring a stale session.
 */
class AccountFirstRuleTest {

    @Test fun signedOutIsAlwaysTodaysOrder() {
        assertFalse(StreamAccount.accountFirstRule(enabled = false, needed = true, sessionTrusted = true))
        assertFalse(StreamAccount.accountFirstRule(enabled = false, needed = false, sessionTrusted = true))
    }

    @Test fun aKnownAgeGatedVideoGoesFirstEvenWithoutATrustedSession() {
        assertTrue(StreamAccount.accountFirstRule(enabled = true, needed = true, sessionTrusted = false))
    }

    @Test fun aTrustedSessionGoesFirstForEveryVideo() {
        assertTrue(StreamAccount.accountFirstRule(enabled = true, needed = false, sessionTrusted = true))
    }

    @Test fun anUntrustedSessionAndAnUnknownVideoKeepThePlainFirstOrder() {
        assertFalse(StreamAccount.accountFirstRule(enabled = true, needed = false, sessionTrusted = false))
    }

    @Test fun trustExpiresAndZeroMeansNeverTrusted() {
        val now = 10_000_000_000L
        val hour = 3_600_000L
        assertFalse(StreamAccount.trustedAt(0L, now))
        assertTrue(StreamAccount.trustedAt(now - hour, now))
        assertFalse(StreamAccount.trustedAt(now - 7 * hour, now))
    }
}
