package dfast.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayQualityTest {
    @Test fun noCapOrNoHeightsKeepsTheNormalPick() {
        assertEquals(0, PlayQuality.targetHeight(0, listOf(360, 720)))
        assertEquals(0, PlayQuality.targetHeight(480, emptyList()))
    }
    @Test fun capTakesTheBestHeightAtOrUnder() {
        assertEquals(480, PlayQuality.targetHeight(480, listOf(144, 240, 360, 480, 720, 1080)))
        assertEquals(360, PlayQuality.targetHeight(480, listOf(144, 360, 720)))
        assertEquals(720, PlayQuality.targetHeight(720, listOf(360, 720, 1080)))
    }
    @Test fun capBelowEverythingTakesTheLowestTheVideoHas() {
        assertEquals(360, PlayQuality.targetHeight(144, listOf(360, 720)))
    }
    @Test fun capAboveEverythingTakesTheBest() {
        assertEquals(360, PlayQuality.targetHeight(720, listOf(144, 360)))
    }
    @Test fun autoAndHighTakeTheHighestStreamAsToday() {
        val k = listOf(138, 129, 70, 52)
        assertEquals(0, PlayQuality.audioIndex(k, "auto"))
        assertEquals(0, PlayQuality.audioIndex(k, "high"))
        assertEquals(0, PlayQuality.audioIndex(k, "anything"))
    }
    @Test fun lowTakesTheLowestAndMidTheSecondLowest() {
        val k = listOf(138, 129, 70, 52)
        assertEquals(3, PlayQuality.audioIndex(k, "low"))
        assertEquals(2, PlayQuality.audioIndex(k, "mid"))
    }
    @Test fun fewStreamsNeverGoOutOfRange() {
        assertEquals(0, PlayQuality.audioIndex(emptyList(), "low"))
        assertEquals(0, PlayQuality.audioIndex(listOf(130), "mid"))
        assertEquals(1, PlayQuality.audioIndex(listOf(130, 60), "mid"))
        assertEquals(1, PlayQuality.audioIndex(listOf(130, 60), "low"))
        assertEquals(1, PlayQuality.audioIndex(listOf(130, 90, 60), "mid"))
    }
    @Test fun networkKindsPickTheRightSetting() {
        assertEquals(PlayQuality.Net.OFFLINE, PlayQuality.classify(false, false, false, false, false))
        assertEquals(PlayQuality.Net.WIFI, PlayQuality.classify(true, true, false, false, true))
        assertEquals(PlayQuality.Net.WIFI, PlayQuality.classify(true, false, true, false, true))
        assertEquals(PlayQuality.Net.MOBILE, PlayQuality.classify(true, false, false, true, false))
        assertEquals(PlayQuality.Net.WIFI, PlayQuality.classify(true, true, false, true, false)) // Wi-Fi with cellular behind it: Wi-Fi wins
        assertEquals(PlayQuality.Net.WIFI, PlayQuality.classify(true, false, false, false, true))  // VPN hiding its transport, unmetered
        assertEquals(PlayQuality.Net.MOBILE, PlayQuality.classify(true, false, false, false, false)) // VPN or tether, metered
    }
}
