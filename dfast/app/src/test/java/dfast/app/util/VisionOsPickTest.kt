package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The visionOS answer's picking rule: h264 first, the tallest video with the best m4a audio, and nothing invented
 * when the answer carries no usable pair. Pure, so it is pinned without a network.
 */
class VisionOsPickTest {
    private fun v(height: Int, mime: String = "video/mp4; codecs=\"avc1.640028\"") = YtVisionOs.F(mime, height, 900_000, "v$height")
    private fun a(bitrate: Int, mime: String = "audio/mp4; codecs=\"mp4a.40.2\"") = YtVisionOs.F(mime, 0, bitrate, "a$bitrate")

    @Test fun tallestH264WithBestAudio() {
        val got = YtVisionOs.pick(listOf(v(360), v(1080), v(720), a(128_000), a(256_000)))
        assertEquals(listOf("v1080", "a256000"), got)
    }

    @Test fun h264WinsOverATallerVp9() {
        val vp9 = YtVisionOs.F("video/webm; codecs=\"vp9\"", 2160, 4_000_000, "vp9")
        val got = YtVisionOs.pick(listOf(vp9, v(1080), a(128_000)))
        assertEquals(listOf("v1080", "a128000"), got)
    }

    @Test fun noUsablePairMeansNothing() {
        assertTrue(YtVisionOs.pick(listOf(a(128_000))).isEmpty())
        assertTrue(YtVisionOs.pick(listOf(v(720))).isEmpty())
        assertTrue(YtVisionOs.pick(emptyList()).isEmpty())
    }

    @Test fun aReadyMadeFileIsTheWholeAnswerOnItsOwn() {
        val ready = YtVisionOs.F("video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", 360, 600_000, "ready", progressive = true)
        assertEquals(listOf("ready"), YtVisionOs.pick(listOf(ready, v(1080), a(128_000))))
    }
}
