package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class NominalBitrateTest {
    @Test fun nearStepSnapsToIt() { assertEquals(128, NominalBitrate.label(131.0)); assertEquals(128, NominalBitrate.label(129.4)); assertEquals(48, NominalBitrate.label(49.8)) }
    @Test fun farFromAStepStaysMeasured() { assertEquals(110, NominalBitrate.label(110.0)); assertEquals(141, NominalBitrate.label(141.0)); assertEquals(1, NominalBitrate.label(0.0)) }
}
