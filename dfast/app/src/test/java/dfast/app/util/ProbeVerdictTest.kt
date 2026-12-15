package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The probe asks a CDN for one byte. A CDN may answer a range request differently from a full stream, so only a
 * definite refusal of the media may count against a link: everything else is "unknown", and unknown never delays a
 * start. That rule lives here so it cannot drift.
 */
class ProbeVerdictTest {

    @Test fun aServedByteIsGood() {
        assertEquals(StreamResolver.PROBE_OK, StreamResolver.probeVerdict(200))
        assertEquals(StreamResolver.PROBE_OK, StreamResolver.probeVerdict(206))
    }

    @Test fun aDefiniteRefusalIsBad() {
        assertEquals(StreamResolver.PROBE_BAD, StreamResolver.probeVerdict(403))
        assertEquals(StreamResolver.PROBE_BAD, StreamResolver.probeVerdict(404))
        assertEquals(StreamResolver.PROBE_BAD, StreamResolver.probeVerdict(410))
    }

    @Test fun anythingElseIsUnknownAndCostsNoWait() {
        assertEquals(StreamResolver.PROBE_UNKNOWN, StreamResolver.probeVerdict(405)) // range not allowed
        assertEquals(StreamResolver.PROBE_UNKNOWN, StreamResolver.probeVerdict(416)) // range not satisfiable
        assertEquals(StreamResolver.PROBE_UNKNOWN, StreamResolver.probeVerdict(429)) // rate limited
        assertEquals(StreamResolver.PROBE_UNKNOWN, StreamResolver.probeVerdict(500))
        assertEquals(StreamResolver.PROBE_UNKNOWN, StreamResolver.probeVerdict(null)) // timeout or no connection
    }
}
