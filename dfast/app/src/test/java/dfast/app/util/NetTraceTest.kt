package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Time to first byte and throughput are computed here, so they are tested here rather than eyeballed in a screenshot. */
class NetTraceTest {

    private fun clockAt(vararg times: Long): () -> Long {
        var i = 0
        return { times[minOf(i++, times.size - 1)] }
    }

    @Test fun ttfbIsTheFirstDeliveredByteNotTheOpen() {
        NetTrace.reset()
        NetTrace.clock = clockAt(1000L, 1320L, 1400L)
        NetTrace.onOpenStart()
        NetTrace.onBytes(1024)
        NetTrace.onBytes(1024)
        assertEquals(320L, NetTrace.ttfbMs())
    }

    @Test fun aStreamThatNeverDeliversHasNoTtfb() {
        NetTrace.reset()
        NetTrace.clock = clockAt(500L)
        NetTrace.onOpenStart()
        assertNull(NetTrace.ttfbMs())
        assertNull(NetTrace.rate10sKbps())
        assertEquals(0L, NetTrace.bytesFirst10s())
    }

    @Test fun rateCountsOnlyTheFirstTenSeconds() {
        NetTrace.reset()
        // open at 0, first byte at 200, 1 MiB inside the window and a further 5 MiB after it
        NetTrace.clock = clockAt(0L, 200L, 30_000L)
        NetTrace.onOpenStart()
        NetTrace.onBytes(1_048_576)
        NetTrace.onBytes(5_242_880)
        assertEquals(1_048_576L, NetTrace.bytesFirst10s())
        // 1 MiB over 10 s = 8388608 bits / 10 s = 838 kbps
        assertEquals(838L, NetTrace.rate10sKbps())
    }

    @Test fun resetClearsEverything() {
        NetTrace.reset()
        NetTrace.clock = clockAt(0L, 10L)
        NetTrace.onOpenStart(); NetTrace.onBytes(500)
        NetTrace.reset()
        assertNull(NetTrace.ttfbMs())
        assertEquals(0L, NetTrace.bytesFirst10s())
    }
}
