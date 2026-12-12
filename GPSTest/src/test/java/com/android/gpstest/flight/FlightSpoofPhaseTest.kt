package com.android.gpstest.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlightSpoofPhaseTest {

    private fun cleanEval(sp: FlightSpoof, now: Long, cn0: List<Float> = listOf(22f, 25f, 31f, 18f, 27f, 35f)) =
        sp.evaluate(now, true, 10_000.0, 850f, 0.4, cn0, null, null)

    @Test
    fun steadyCruise_isConsistent() {
        val sp = FlightSpoof()
        var lat = 45.0
        for (i in 0 until 30) {
            sp.onFix(i * 1000L, lat, 12.0, 10_000.0, 236f) // 850 km/h north
            lat += 236.0 / 111_195.0
        }
        val st = cleanEval(sp, 30_000L)
        assertEquals(0, st.level)
        assertTrue(st.checks.first { it.name == "Salti di posizione" }.ok == true)
        assertTrue(st.checks.first { it.name == "Velocità coerente" }.ok == true)
    }

    @Test
    fun teleport_isProbableSpoofing() {
        val sp = FlightSpoof()
        var lat = 45.0
        for (i in 0 until 20) {
            sp.onFix(i * 1000L, lat, 12.0, 10_000.0, 236f)
            lat += 236.0 / 111_195.0
        }
        // Jumps 300 km east in one second, as when a spoofer takes over
        sp.onFix(20_000L, lat, 15.8, 10_000.0, 236f)
        val st = sp.evaluate(21_000L, true, 10_000.0, 850f, 0.4, listOf(22f, 25f, 31f, 18f, 27f, 35f), null, null)
        assertEquals(1, st.jumpsLast10Min)
        assertTrue(st.score >= 3)
        assertFalse(st.checks.first { it.name == "Salti di posizione" }.ok!!)
    }

    @Test
    fun clockOffsetAndUniformSignals_areFlagged() {
        val sp = FlightSpoof()
        val st = sp.evaluate(1_000L, true, 300.0, 0f, -95.0, List(8) { 44f + (it % 2) * 0.5f }, null, null)
        assertEquals(2, st.level)
        assertFalse(st.checks.first { it.name == "Orario GNSS = orologio" }.ok!!)
        assertFalse(st.checks.first { it.name == "Segnali naturali" }.ok!!)
    }

    @Test
    fun osnmaAuthenticated_lowersScore_andFailedTagsRaiseIt() {
        val sp = FlightSpoof()
        val ok = sp.evaluate(1_000L, true, 300.0, 0f, 0.2, emptyList(), null, OsnmaInfo("AUTHENTICATED", 5, 0, 0))
        assertEquals(0, ok.score)
        assertTrue(ok.checks.first { it.name == "Firma Galileo OSNMA" }.ok == true)
        // Authenticated Galileo must NOT hide a 2-pt GPS clock offset (stays suspicious, level 1)
        val clockOff = sp.evaluate(1_000L, true, 300.0, 0f, 20.0, emptyList(), null, OsnmaInfo("AUTHENTICATED", 5, 0, 0))
        assertEquals(1, clockOff.level)
        val bad = sp.evaluate(1_000L, true, 300.0, 0f, 0.2, emptyList(), null, OsnmaInfo("AUTHENTICATED", 3, 2, 0))
        assertTrue(bad.score >= 3)
    }

    @Test
    fun hardLandingBraking_doesNotFalseAlarmSpeedConsistency() {
        val sp = FlightSpoof()
        var lat = 45.0
        // Approach at 75 m/s (270 km/h) for 15 s, then brake smoothly at -3.5 m/s^2 to 12 m/s over 18 s
        for (i in 0 until 15) {
            sp.onFix(i * 1000L, lat, 12.0, 100.0, 75f)
            lat += 75.0 / 111_195.0
        }
        var spd = 75.0
        for (i in 15 until 33) {
            spd = (spd - 3.5).coerceAtLeast(12.0)
            sp.onFix(i * 1000L, lat, 12.0, 50.0, spd.toFloat())
            lat += spd / 111_195.0
        }
        val st = sp.evaluate(33_000L, true, 50.0, (spd * 3.6).toFloat(), 0.2, listOf(22f, 25f, 31f, 18f, 27f, 35f), null, null)
        assertTrue(st.checks.first { it.name == "Velocità coerente" }.ok == true)
    }

    @Test
    fun expiredAltJumpText_isNotReusedForImpossibleAltitude() {
        val sp = FlightSpoof()
        sp.onFix(1_000L, 45.0, 12.0, 1_000.0, 200f)
        sp.onFix(2_000L, 45.002, 12.0, 1_600.0, 200f) // +600 m in 1 s -> alt jump
        // 5 minutes later (jump expired), report impossible 20,000 m altitude
        val st = sp.evaluate(305_000L, true, 20_000.0, 800f, 0.1, emptyList(), null, null)
        val check = st.checks.first { it.name == "Quota plausibile" }
        assertFalse(check.ok!!)
        assertTrue(check.detail.contains("impossibile"))
    }

    @Test
    fun phases_takeoffClimbCruiseDescentLanding() {
        val d = FlightPhaseDetector()
        var t = 0L
        fun step(speed: Float?, vs: Float?, hasFix: Boolean = true, cabinVs: Float? = null, n: Int = 1): FlightStats {
            var st: FlightStats? = null
            repeat(n) {
                t += 1000
                st = d.update(t, 1_700_000_000_000L + t, hasFix, 45.0, 12.0, 1000.0, speed, vs, cabinVs)
            }
            return st!!
        }
        assertEquals(Phase.FERMO, step(0f, 0f, n = 5).phase)
        assertEquals(Phase.RULLAGGIO, step(25f, 0f, n = 60).phase)
        // A single 1-second GPS speed spike must NOT trigger takeoff
        assertEquals(Phase.RULLAGGIO, step(260f, 0f, n = 1).phase)
        assertEquals(Phase.RULLAGGIO, step(25f, 0f, n = 2).phase)
        // A car on the motorway is not a take-off
        assertEquals(Phase.RULLAGGIO, step(160f, 0f, n = 10).phase)
        // Sustained takeoff speed (>= 5 s) triggers DECOLLO
        assertEquals(Phase.DECOLLO, step(260f, 1500f, n = 6).phase)
        assertEquals(Phase.SALITA, step(450f, 2000f, n = 90).phase)
        assertEquals(Phase.CROCIERA, step(850f, 0f, n = 60).phase)
        // Fix lost in cruise, cabin descending: still knows it is descending
        assertEquals(Phase.DISCESA, step(null, null, hasFix = false, cabinVs = -350f, n = 30).phase)
        val landed = step(60f, -100f, n = 25)
        assertEquals(Phase.ATTERRATO, landed.phase)
        assertTrue(landed.takeoffUtcMs != null && landed.landingUtcMs != null)
        assertTrue(landed.airborneS > 200)
        // Second flight (layover) clears old events
        val second = step(260f, 1500f, n = 6)
        assertEquals(Phase.DECOLLO, second.phase)
        assertTrue(second.events.none { it.first == Phase.ATTERRATO })
    }

    @Test
    fun takeoffWithoutFix_fromCabinClimb() {
        val d = FlightPhaseDetector()
        var st: FlightStats? = null
        for (i in 1..70) st = d.update(i * 1000L, i * 1000L, false, null, null, null, null, null, 400f)
        assertEquals(Phase.SALITA, st!!.phase)
        assertTrue(d.isAirborne)
    }

    @Test
    fun pressureAltitude_andIsaStratosphereNeverNaN() {
        assertEquals(0.0, FlightPhaseDetector.pressureAltFt(1013.25), 1.0)
        // 8000 ft cabin ≈ 752.6 hPa
        assertEquals(8000.0, FlightPhaseDetector.pressureAltFt(752.6), 30.0)
        // FL394 (12,000 m) ISA stratosphere ≈ 193.3 hPa
        assertEquals(193.3, FlightPhaseDetector.isaPressureHpa(12_000.0), 1.0)
        // Spoofed 50,000 m must still be finite (no NaN)
        assertTrue(FlightPhaseDetector.isaPressureHpa(50_000.0).isFinite())
    }
}
