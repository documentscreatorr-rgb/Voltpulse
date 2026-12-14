package com.example

import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun formatSpeed_scalesBytesAcrossAllTiers() {
        val zero = NetworkSpeedManager.formatSpeed(0L)
        assertEquals("0 KB/s", zero.fullText)
        assertEquals("0", zero.valueText)
        assertEquals("KB/s", zero.unitText)

        val subKb = NetworkSpeedManager.formatSpeed(900L)
        assertEquals("0 KB/s", subKb.fullText)

        val kb = NetworkSpeedManager.formatSpeed(428L * 1024L)
        assertEquals("428 KB/s", kb.fullText)
        assertEquals("428", kb.valueText)
        assertEquals("KB/s", kb.unitText)

        val mbHigh = NetworkSpeedManager.formatSpeed((14.6 * 1_048_576.0).toLong())
        assertEquals("14.6 MB/s", mbHigh.fullText)
        assertEquals("14.6", mbHigh.valueText)
        assertEquals("MB/s", mbHigh.unitText)

        val mbLow = NetworkSpeedManager.formatSpeed((4.25 * 1_048_576.0).toLong())
        assertEquals("4.25 MB/s", mbLow.fullText)

        val gb = NetworkSpeedManager.formatSpeed((1.12 * 1_073_741_824.0).toLong())
        assertEquals("1.12 GB/s", gb.fullText)
        assertEquals("1.12", gb.valueText)
        assertEquals("GB/s", gb.unitText)
    }

    @Test
    fun formatDurationMs_formatsMinutesAndHours() {
        assertEquals("Full in ~18 min", ChargingOverlayManager.formatDurationMs(18L * 60_000L))
        assertEquals("Full in ~1h 12m", ChargingOverlayManager.formatDurationMs(72L * 60_000L))
        assertEquals("Full in ~2h", ChargingOverlayManager.formatDurationMs(120L * 60_000L))
    }

    @Test
    fun classifyTier_detectsFastChargingAndSuperVooc() {
        assertEquals(
            SuperVoocAnimationView.ChargingTier.SUPERVOOC,
            ChargingOverlayManager.classifyTier(wattage = 45f, currentMa = 5000f, voltageMv = 9000, plugged = 1)
        )
        assertEquals(
            SuperVoocAnimationView.ChargingTier.FAST_CHARGING,
            ChargingOverlayManager.classifyTier(wattage = 18f, currentMa = 2000f, voltageMv = 9000, plugged = 1)
        )
        assertEquals(
            SuperVoocAnimationView.ChargingTier.CHARGING,
            ChargingOverlayManager.classifyTier(wattage = 4.5f, currentMa = 900f, voltageMv = 5000, plugged = 2)
        )
    }

    @Test
    fun computeRightOffsetDp_shiftsLeftForTwoSimsAndWifi() {
        val oneSimCell = NetworkSpeedManager.computeRightOffsetDp(activeSims = 1, wifiConnected = false)
        val twoSimCell = NetworkSpeedManager.computeRightOffsetDp(activeSims = 2, wifiConnected = false)
        val twoSimWifi = NetworkSpeedManager.computeRightOffsetDp(activeSims = 2, wifiConnected = true)

        assertEquals(90, oneSimCell)
        assertEquals(112, twoSimCell)
        assertEquals(132, twoSimWifi)
    }
}
