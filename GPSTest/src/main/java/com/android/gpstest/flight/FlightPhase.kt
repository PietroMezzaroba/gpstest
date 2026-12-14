/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.gpstest.flight

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

enum class Phase(val label: String, val shortLabel: String) {
    FERMO("Fermo", "Fermo"),
    RULLAGGIO("Rullaggio", "Rull."),
    DECOLLO("Decollo", "Dec."),
    SALITA("Salita", "Sal."),
    CROCIERA("Crociera", "Croc."),
    DISCESA("Discesa", "Disc."),
    ATTERRATO("Atterrato", "Att."),
}

data class FlightStats(
    val phase: Phase = Phase.FERMO,
    val takeoffUtcMs: Long? = null,
    val landingUtcMs: Long? = null,
    val airborneS: Int = 0,
    val distanceKm: Double = 0.0,
    val maxAltM: Double? = null,
    val maxSpeedKmh: Float? = null,
    /** Phase changes with their UTC time, for the timeline */
    val events: List<Pair<Phase, Long>> = emptyList(),
)

/**
 * Flight phases from GNSS speed and vertical speed, with the cabin pressure as a fallback:
 * the cabin climbs (300–600 ft/min) only while the aircraft climbs, and descends while it
 * descends, so the phase stays right even without a fix.
 */
class FlightPhaseDetector {
    private var phase = Phase.FERMO
    private var phaseSinceMs = 0L
    private var airborne = false
    private var takeoffUtc: Long? = null
    private var landingUtc: Long? = null
    private var airborneStartMs = 0L
    private var distanceKm = 0.0
    private var maxAlt: Double? = null
    private var maxSpeed: Float? = null
    private var lastLat: Double? = null
    private var lastLon: Double? = null
    private var lastFixMs = 0L
    private var takeoffSpeedSinceMs = 0L
    private var slowSinceMs = 0L
    private var cabinClimbSinceMs = 0L
    private var sawDescent = false
    private var cabinFlatLowSinceMs = 0L
    private val events = ArrayList<Pair<Phase, Long>>()

    /** Called once a second. Speeds in km/h, vertical speeds in ft/min, null when unknown. */
    fun update(
        nowMs: Long, utcMs: Long, hasFix: Boolean, lat: Double?, lon: Double?, altM: Double?,
        speedKmh: Float?, gnssVsFpm: Float?, cabinVsFpm: Float?, cabinAltFt: Float? = null,
    ): FlightStats {
        val speed = if (hasFix && speedKmh != null && speedKmh <= MAX_PLAUSIBLE_SPEED_KMH) speedKmh else null
        if (hasFix && airborne && lat != null && lon != null) {
            val pl = lastLat; val po = lastLon
            if (pl != null && po != null) {
                val segKm = FlightGeo.haversineKm(pl, po, lat, lon)
                val dtS = if (lastFixMs > 0L) (nowMs - lastFixMs) / 1000.0 else 0.0
                // Ignore teleport / spoofing jumps (> 400 m/s ≈ 1440 km/h)
                if (dtS > 0.0 && segKm * 1000.0 / dtS <= 400.0) {
                    distanceKm += segKm
                }
            }
        }
        if (hasFix && lat != null && lon != null) { lastLat = lat; lastLon = lon; lastFixMs = nowMs }
        if (hasFix && altM != null && airborne && altM in -500.0..15_500.0) maxAlt = maxOf(maxAlt ?: altM, altM)
        if (speed != null && airborne) maxSpeed = maxOf(maxSpeed ?: speed, speed)

        val cabinClimbing = cabinVsFpm != null && cabinVsFpm > 200f
        if (cabinClimbing) { if (cabinClimbSinceMs == 0L) cabinClimbSinceMs = nowMs } else cabinClimbSinceMs = 0L

        val next: Phase = if (!airborne) {
            val fastEnough = (speed != null && speed > 200f) ||
                (speed != null && speed > 120f && ((gnssVsFpm ?: 0f) > 500f || cabinClimbing))
            if (fastEnough) {
                if (takeoffSpeedSinceMs == 0L) takeoffSpeedSinceMs = nowMs
            } else {
                takeoffSpeedSinceMs = 0L
            }
            val speedTakeoff = takeoffSpeedSinceMs > 0L && nowMs - takeoffSpeedSinceMs >= TAKEOFF_DEBOUNCE_MS
            val baroTakeoff = !hasFix && cabinClimbSinceMs > 0L && nowMs - cabinClimbSinceMs > 60_000L
            val takeoff = speedTakeoff || baroTakeoff
            when {
                takeoff -> {
                    airborne = true
                    airborneStartMs = nowMs
                    takeoffUtc = utcMs
                    landingUtc = null
                    takeoffSpeedSinceMs = 0L
                    sawDescent = false
                    cabinFlatLowSinceMs = 0L
                    distanceKm = 0.0
                    maxAlt = altM?.takeIf { it in -500.0..15_500.0 }
                    maxSpeed = speed
                    events.clear()
                    if (speed == null) Phase.SALITA else Phase.DECOLLO
                }
                speed == null -> phase
                phase == Phase.ATTERRATO && nowMs - phaseSinceMs < 120_000L && speed > 3f -> Phase.ATTERRATO
                speed < 8f -> Phase.FERMO
                else -> Phase.RULLAGGIO
            }
        } else {
            if (phase == Phase.DISCESA) sawDescent = true
            // Landing via GNSS: slow for 20 s after at least 3 minutes in the air
            if (speed != null && speed < 80f) {
                if (slowSinceMs == 0L) slowSinceMs = nowMs
            } else slowSinceMs = 0L
            // Landing fallback without fix: after descent, cabin flat (<60 ft/min) at low cabin altitude (<2500 ft) for 2 min
            val flatLow = !hasFix && sawDescent && cabinVsFpm != null && abs(cabinVsFpm) < 60f &&
                cabinAltFt != null && cabinAltFt < 2_500f
            if (flatLow) {
                if (cabinFlatLowSinceMs == 0L) cabinFlatLowSinceMs = nowMs
            } else {
                cabinFlatLowSinceMs = 0L
            }
            val gnssLanded = slowSinceMs > 0L && nowMs - slowSinceMs > 20_000L && nowMs - airborneStartMs > 180_000L
            val baroLanded = cabinFlatLowSinceMs > 0L && nowMs - cabinFlatLowSinceMs > 120_000L && nowMs - airborneStartMs > 300_000L
            if (gnssLanded || baroLanded) {
                airborne = false
                landingUtc = utcMs
                slowSinceMs = 0L
                cabinFlatLowSinceMs = 0L
                sawDescent = false
                Phase.ATTERRATO
            } else if (phase == Phase.DECOLLO && nowMs - phaseSinceMs < 60_000L) {
                Phase.DECOLLO
            } else {
                val vs = gnssVsFpm
                when {
                    vs != null && vs > 400f -> Phase.SALITA
                    vs != null && vs < -400f -> Phase.DISCESA
                    vs != null -> Phase.CROCIERA
                    // Barometric hysteresis: enter climb/descent at ±180 fpm, exit back to cruise below ±100 fpm
                    cabinVsFpm != null && (cabinVsFpm > 180f || (phase == Phase.SALITA && cabinVsFpm > 100f)) -> Phase.SALITA
                    cabinVsFpm != null && (cabinVsFpm < -180f || (phase == Phase.DISCESA && cabinVsFpm < -100f)) -> Phase.DISCESA
                    cabinVsFpm != null -> Phase.CROCIERA
                    else -> if (phase == Phase.DECOLLO) Phase.SALITA else phase
                }
            }
        }
        if (next != phase || events.isEmpty()) {
            phase = next
            phaseSinceMs = nowMs
            if (events.lastOrNull()?.first != next) events.add(next to utcMs)
            while (events.size > 40) events.removeAt(0)
        }
        return FlightStats(
            phase = phase,
            takeoffUtcMs = takeoffUtc,
            landingUtcMs = landingUtc,
            airborneS = when {
                airborne -> ((nowMs - airborneStartMs) / 1000).toInt()
                takeoffUtc != null && landingUtc != null -> ((landingUtc!! - takeoffUtc!!) / 1000).toInt()
                else -> 0
            },
            distanceKm = distanceKm,
            maxAltM = maxAlt,
            maxSpeedKmh = maxSpeed,
            events = events.toList(),
        )
    }

    val isAirborne: Boolean get() = airborne

    companion object {
        private const val TAKEOFF_DEBOUNCE_MS = 5_000L
        private const val MAX_PLAUSIBLE_SPEED_KMH = 1_440f

        /** Pressure altitude (standard atmosphere, 1013.25 hPa) in feet */
        fun pressureAltFt(hPa: Double): Double = 145_366.45 * (1.0 - (hPa.coerceAtLeast(1.0) / 1013.25).pow(0.190284))

        /** Standard-atmosphere pressure at a geometric altitude, hPa (troposphere + lower stratosphere) */
        fun isaPressureHpa(altM: Double): Double {
            val h = altM.coerceIn(-1_000.0, 20_000.0)
            return if (h <= 11_000.0) {
                1013.25 * (1.0 - 2.25577e-5 * h).pow(5.25588)
            } else {
                226.3206 * exp(-0.000157688 * (h - 11_000.0))
            }
        }
    }
}
