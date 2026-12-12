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

import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** One satellite in the sky plot: both bands of the same satellite merged. */
data class SkySat(
    val gnss: String,
    val svid: Int,
    val azimuthDeg: Float,
    val elevationDeg: Float,
    /** Best C/N0 over the bands, dB-Hz (0 = not received) */
    val cn0: Float,
    val hasL5: Boolean,
    val used: Boolean,
)

/** Which side of the cabin sees the sky better, from the flight track and the satellite positions. */
data class WindowSide(
    val leftCount: Int,
    val rightCount: Int,
    /** Mean C/N0 of the 3 strongest satellites received on that side (0 = none) */
    val leftCn0: Float,
    val rightCn0: Float,
    val verdict: String,
)

data class TrackPoint(
    val lat: Double,
    val lon: Double,
    /** Mean C/N0 of the 4 best L1 signals at that moment, 0 = none */
    val cn0: Float,
    val estimated: Boolean,
    /** Sudden C/N0 drop on all satellites (interference or obstruction) */
    val drop: Boolean,
)

/** Dead-reckoned position when the fix is lost. */
data class Estimate(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val ageS: Int,
)

internal object FlightNav {
    private const val EARTH_RADIUS_M = 6_371_000.0

    /** Uncertainty growth while dead reckoning: heading/speed errors of an airliner, ~10 m/s */
    private const val DR_GROWTH_M_PER_S = 10f
    private const val DR_GROWTH_SLOW_M_PER_S = 1.5f
    const val DR_MAX_AGE_S = 30 * 60

    fun gnssLetter(t: GnssType): String? = when (t) {
        GnssType.NAVSTAR -> "G"
        GnssType.GALILEO -> "E"
        GnssType.GLONASS -> "R"
        GnssType.BEIDOU -> "C"
        GnssType.QZSS -> "J"
        GnssType.IRNSS -> "I"
        else -> null
    }

    fun skySats(satellites: List<SatelliteStatus>): List<SkySat> =
        satellites
            .filter { gnssLetter(it.gnssType) != null }
            .filter { it.elevationDegrees > 0f || it.azimuthDegrees > 0f }
            .groupBy { it.gnssType to it.svid }
            .map { (key, list) ->
                SkySat(
                    gnss = gnssLetter(key.first)!!,
                    svid = key.second,
                    azimuthDeg = list.first().azimuthDegrees,
                    elevationDeg = list.first().elevationDegrees,
                    cn0 = list.maxOf { it.cn0DbHz },
                    hasL5 = list.any { it.hasCarrierFrequency && FlightMonitor.bandOf(it.carrierFrequencyHz) == FlightMonitor.Band.L5 },
                    used = list.any { it.usedInFix },
                )
            }

    /** Relative bearing of a satellite from the aircraft nose, -180..180 (positive = right). */
    fun relativeBearing(azimuthDeg: Float, headingDeg: Float): Float =
        ((((azimuthDeg - headingDeg) % 360f) + 540f) % 360f) - 180f

    /**
     * A cabin window sees the satellites low on its side; the ones high up are hidden by the roof.
     * Counts the satellites between 5° and 60° of elevation on each side, away from nose and tail.
     */
    fun windowSide(sats: List<SkySat>, headingDeg: Float?): WindowSide? {
        if (headingDeg == null) return null
        val left = ArrayList<SkySat>()
        val right = ArrayList<SkySat>()
        for (s in sats) {
            if (s.elevationDeg < 5f || s.elevationDeg > 60f) continue
            val rel = relativeBearing(s.azimuthDeg, headingDeg)
            when {
                rel in 15f..165f -> right.add(s)
                rel in -165f..-15f -> left.add(s)
            }
        }
        fun top3(l: List<SkySat>): Float {
            val best = l.map { it.cn0 }.filter { it > 0f }.sortedDescending().take(3)
            return if (best.isEmpty()) 0f else best.average().toFloat()
        }
        val lc = top3(left)
        val rc = top3(right)
        val verdict = when {
            left.size - right.size >= 2 -> "Lato sinistro: ${left.size} satelliti contro ${right.size}"
            right.size - left.size >= 2 -> "Lato destro: ${right.size} satelliti contro ${left.size}"
            lc - rc >= 5f -> "Lato sinistro: segnale più forte"
            rc - lc >= 5f -> "Lato destro: segnale più forte"
            else -> "I due lati si equivalgono"
        }
        return WindowSide(left.size, right.size, lc, rc, verdict)
    }

    /** Position after moving [distanceM] along [bearingDeg] (great circle). */
    fun destination(lat: Double, lon: Double, bearingDeg: Double, distanceM: Double): Pair<Double, Double> {
        val d = distanceM / EARTH_RADIUS_M
        val b = Math.toRadians(bearingDeg)
        val p1 = Math.toRadians(lat)
        val l1 = Math.toRadians(lon)
        val p2 = asin(sin(p1) * cos(d) + cos(p1) * sin(d) * cos(b))
        val l2 = l1 + atan2(sin(b) * sin(d) * cos(p1), cos(d) - sin(p1) * sin(p2))
        return Math.toDegrees(p2) to ((Math.toDegrees(l2) + 540.0) % 360.0) - 180.0
    }

    /**
     * Dead reckoning from the last good fix: same speed and track, uncertainty growing with time
     * (≈ ±300 m after 30 s at airliner speed).
     */
    fun estimate(
        lat: Double, lon: Double, speedMs: Float?, bearingDeg: Float?, accuracyM: Float?, ageMs: Long,
    ): Estimate? {
        val ageS = ageMs / 1000.0
        if (ageS > DR_MAX_AGE_S) return null
        val moving = speedMs != null && bearingDeg != null && speedMs >= 2f
        val (eLat, eLon) = if (moving) destination(lat, lon, bearingDeg!!.toDouble(), speedMs!! * ageS) else lat to lon
        val growth = if (moving) (speedMs!! * 0.04f).coerceIn(DR_GROWTH_SLOW_M_PER_S, DR_GROWTH_M_PER_S) else DR_GROWTH_SLOW_M_PER_S
        val acc = (accuracyM ?: 50f) + growth * ageS.toFloat()
        return Estimate(eLat, eLon, acc, ageS.toInt())
    }
}

/**
 * Detects sudden drops in the L1 top-4 C/N0 against the baseline from 15–45 s ago.
 * The sliding window always advances, so a permanent cabin/window change raises a transient
 * alert (~25–30 s) and then re-adapts instead of latching red for the whole flight.
 */
internal class Cn0DropDetector(
    private val dropDbThreshold: Float = 8f,
    private val minBaselineDb: Float = 25f,
    private val lagSamples: Int = 15,
    private val baselineSamples: Int = 30,
) {
    data class Result(val active: Boolean, val dropDb: Float, val count: Int)

    private val history = ArrayDeque<Float>()
    private var active = false
    private var count = 0

    fun reset() {
        history.clear()
        active = false
        count = 0
    }

    fun update(cn0: Float): Result {
        // Baseline = median of samples from (lag + baseline)..lag ticks ago
        val baselineSize = (history.size - lagSamples).coerceAtMost(baselineSamples)
        val med = if (baselineSize >= baselineSamples * 2 / 3) {
            val start = (history.size - lagSamples - baselineSize).coerceAtLeast(0)
            val slice = ArrayList<Float>(baselineSize)
            for (i in start until start + baselineSize) slice.add(history[i])
            slice.sort()
            val mid = slice.size / 2
            if (slice.size % 2 == 1) slice[mid] else (slice[mid - 1] + slice[mid]) / 2f
        } else {
            0f
        }
        val dropNow = med >= minBaselineDb && med - cn0 >= dropDbThreshold
        if (dropNow && !active) count++
        active = dropNow
        val dropDb = if (dropNow) med - cn0 else 0f

        history.addLast(cn0)
        val maxKeep = lagSamples + baselineSamples
        while (history.size > maxKeep) history.removeFirst()

        return Result(active, dropDb, count)
    }
}
