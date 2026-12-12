package com.android.gpstest.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightNavTest {

    private fun sat(az: Float, el: Float, cn0: Float = 35f) = SkySat("G", 1, az, el, cn0, hasL5 = false, used = true)

    @Test
    fun relativeBearing_rightAndLeft() {
        // Flying north: a satellite to the east is on the right
        assertEquals(90f, FlightNav.relativeBearing(90f, 0f), 0.01f)
        // Flying east: a satellite to the north is on the left
        assertEquals(-90f, FlightNav.relativeBearing(0f, 90f), 0.01f)
        // Wrap-around
        assertEquals(20f, FlightNav.relativeBearing(10f, 350f), 0.01f)
    }

    @Test
    fun windowSide_countsLowSatellitesOnEachSide() {
        // Heading 090 (east): south = right, north = left
        val sats = listOf(
            sat(180f, 30f), sat(200f, 20f), sat(160f, 45f), // right
            sat(0f, 25f, 28f),                               // left
            sat(90f, 30f),                                   // ahead: ignored
            sat(180f, 80f),                                  // overhead: hidden by the roof
        )
        val side = FlightNav.windowSide(sats, 90f)
        assertNotNull(side)
        assertEquals(1, side!!.leftCount)
        assertEquals(3, side.rightCount)
        assertTrue(side.verdict.startsWith("Lato destro"))
        assertNull(FlightNav.windowSide(sats, null))
    }

    @Test
    fun estimate_movesAlongTrackAndGrowsUncertainty() {
        // 250 m/s due north for 30 s = 7.5 km ≈ 0.0674° of latitude
        val e = FlightNav.estimate(45.0, 12.0, 250f, 0f, 20f, 30_000L)
        assertNotNull(e)
        assertEquals(45.0 + 7_500.0 / 111_195.0, e!!.lat, 0.0005)
        assertEquals(12.0, e.lon, 1e-6)
        assertEquals(320f, e.accuracyM, 0.5f) // 20 m + 10 m/s × 30 s
        assertEquals(30, e.ageS)
    }

    @Test
    fun estimate_stationaryStaysPutAndExpiresAfter30Min() {
        val e = FlightNav.estimate(45.0, 12.0, 0.3f, null, 10f, 10_000L)
        assertEquals(45.0, e!!.lat, 1e-9)
        assertEquals(25f, e.accuracyM, 0.1f)
        // Low city speed (7 m/s ≈ 25 km/h) grows at 1.5 m/s instead of airliner 10 m/s
        val city = FlightNav.estimate(45.0, 12.0, 7f, 90f, 10f, 60_000L)
        assertEquals(100f, city!!.accuracyM, 0.5f)
        assertNull(FlightNav.estimate(45.0, 12.0, 250f, 0f, 10f, 31 * 60_000L))
    }

    @Test
    fun destination_eastAtEquator() {
        val (lat, lon) = FlightNav.destination(0.0, 0.0, 90.0, 111_195.0)
        assertEquals(0.0, lat, 1e-6)
        assertEquals(1.0, lon, 0.001)
    }

    @Test
    fun relativeBearing_handlesOutOfRangeAngles() {
        assertEquals(10f, FlightNav.relativeBearing(-350f, 0f), 0.01f)
        assertEquals(-10f, FlightNav.relativeBearing(350f, 720f), 0.01f)
    }

    @Test
    fun cn0DropDetector_triggersAndAutoRecoversOnStableShift() {
        val d = Cn0DropDetector()
        // 40 s of steady 40 dB-Hz builds baseline
        var res = Cn0DropDetector.Result(false, 0f, 0)
        repeat(40) { res = d.update(40f) }
        assertTrue(!res.active && res.count == 0)
        // Sudden drop to 30 dB-Hz (-10 dB): triggers alert
        res = d.update(30f)
        assertTrue(res.active)
        assertEquals(1, res.count)
        assertEquals(10f, res.dropDb, 0.1f)
        // Stays steady at 30 dB-Hz for 40 s: must auto-recover instead of latching forever
        repeat(40) { res = d.update(30f) }
        assertTrue(!res.active)
        assertEquals(1, res.count)
        // A second drop (30 -> 18 dB-Hz) triggers again
        res = d.update(18f)
        assertTrue(res.active)
        assertEquals(2, res.count)
    }
}
