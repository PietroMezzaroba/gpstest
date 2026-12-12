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
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/** One check of the position's honesty. ok = null when it cannot be judged right now. */
data class SpoofCheck(val name: String, val ok: Boolean?, val detail: String)

/** Galileo OSNMA, the only GNSS signal with a cryptographic signature receivable by a phone. */
data class OsnmaInfo(
    /** One of OsnmaMainState names: NO_DATA, IN_PROGRESS, AUTHENTICATED, DONT_USE, ALERT, TIME_NOT_VERIFIED */
    val main: String,
    val authenticatedSats: Int,
    val failedSats: Int,
    val clockOffsetS: Long?,
)

data class SpoofState(
    val score: Int = 0,
    /** 0 = consistent, 1 = suspicious, 2 = probable spoofing */
    val level: Int = 0,
    val checks: List<SpoofCheck> = emptyList(),
    val osnma: OsnmaInfo? = null,
    val gnssTimeOffsetS: Double? = null,
    val jumpsLast10Min: Int = 0,
) {
    val summary: String
        get() = when (level) {
            2 -> "Probabile spoofing: la posizione GNSS potrebbe essere falsa"
            1 -> "Posizione sospetta: alcuni controlli non tornano"
            else -> "Posizione coerente"
        }
    val clueList: String get() = checks.filter { it.ok == false }.joinToString(";") { it.name }
}

/**
 * Looks for the signs of GNSS spoofing that a phone can see by itself:
 * positions that jump faster than any aircraft, speed or climb rate that disagree with the
 * positions, GNSS time away from the phone clock, signals all of the same strength (one
 * transmitter instead of 30 satellites in different places of the sky), GNSS altitude away
 * from the barometer on the ground, and Galileo OSNMA signatures that fail.
 */
class FlightSpoof {
    private class Fix(val elapsedMs: Long, val lat: Double, val lon: Double, val altM: Double?, val speedMs: Float?)

    private val fixes = ArrayDeque<Fix>()
    private val jumps = ArrayDeque<Long>()
    private var lastJumpText = ""
    private var lastAltJumpMs = 0L
    private var lastAltJumpText = ""
    private var lastSpeedMismatchMs = 0L
    private var lastSpeedMismatchText = ""

    fun reset() {
        fixes.clear(); jumps.clear()
        lastAltJumpMs = 0L; lastSpeedMismatchMs = 0L
    }

    /** Feed every new GNSS fix (not the dead-reckoned ones). */
    fun onFix(elapsedMs: Long, lat: Double, lon: Double, altM: Double?, speedMs: Float?) {
        val prev = fixes.lastOrNull()
        if (prev != null && elapsedMs <= prev.elapsedMs) return
        if (prev != null) {
            val dt = (elapsedMs - prev.elapsedMs) / 1000.0
            if (dt in 0.2..15.0) {
                val distM = FlightGeo.haversineKm(prev.lat, prev.lon, lat, lon) * 1000.0
                val implied = distM / dt
                val reported = max(speedMs ?: 0f, prev.speedMs ?: 0f).toDouble()
                // Faster than an airliner (350 m/s ≈ 1260 km/h) and far from the reported speed
                val limit = max(350.0, reported * 1.5 + 60.0)
                if (distM > 1_000.0 && implied > limit) {
                    jumps.addLast(elapsedMs)
                    lastJumpText = "salto di %.1f km in %.0f s".format(distM / 1000.0, dt)
                }
                if (altM != null && prev.altM != null) {
                    val vs = abs(altM - prev.altM) / dt
                    if (vs > 75.0 && abs(altM - prev.altM) > 300.0) {
                        lastAltJumpMs = elapsedMs
                        lastAltJumpText = "quota cambiata di %.0f m in %.0f s".format(altM - prev.altM, dt)
                    }
                }
            }
        }
        fixes.addLast(Fix(elapsedMs, lat, lon, altM, speedMs))
        while (fixes.size > 60) fixes.removeFirst()
        // Reported speed (averaged over the window so braking/acceleration doesn't false-alarm)
        // against the speed measured from the positions over ~8-15 s
        val old = fixes.lastOrNull { elapsedMs - it.elapsedMs in 8_000..15_000 }
        if (old != null && speedMs != null) {
            val dt = (elapsedMs - old.elapsedMs) / 1000.0
            val track = FlightGeo.haversineKm(old.lat, old.lon, lat, lon) * 1000.0 / dt
            val speeds = fixes.filter { it.elapsedMs >= old.elapsedMs }.mapNotNull { it.speedMs?.toDouble() }
            val avgReported = if (speeds.isNotEmpty()) speeds.average() else speedMs.toDouble()
            val diff = abs(track - avgReported)
            if (max(track, avgReported) > 30.0 && diff > max(40.0, 0.3 * max(track, avgReported))) {
                lastSpeedMismatchMs = elapsedMs
                lastSpeedMismatchText = "dichiarata %.0f km/h, dalle posizioni %.0f km/h".format(avgReported * 3.6, track * 3.6)
            }
        }
    }

    fun evaluate(
        nowElapsedMs: Long,
        hasFix: Boolean,
        altM: Double?,
        speedKmh: Float?,
        gnssTimeOffsetS: Double?,
        usedCn0: List<Float>,
        pressureAltM: Double?,
        osnma: OsnmaInfo?,
    ): SpoofState {
        while (jumps.isNotEmpty() && nowElapsedMs - jumps.first() > 10 * 60_000L) jumps.removeFirst()
        val checks = ArrayList<SpoofCheck>()
        var score = 0

        val nJumps = jumps.size
        checks += if (nJumps > 0) {
            score += 3
            SpoofCheck("Salti di posizione", false, "$nJumps negli ultimi 10 min ($lastJumpText)")
        } else {
            SpoofCheck("Salti di posizione", if (fixes.size >= 5) true else null, if (fixes.size >= 5) "nessuno" else "pochi fix")
        }

        val speedBad = nowElapsedMs - lastSpeedMismatchMs < 2 * 60_000L && lastSpeedMismatchMs > 0
        if (speedBad) score += 2
        checks += SpoofCheck(
            "Velocità coerente", if (speedBad) false else if (fixes.size >= 10) true else null,
            if (speedBad) lastSpeedMismatchText else "velocità e spostamento d'accordo",
        )

        val recentAltJump = lastAltJumpMs > 0 && nowElapsedMs - lastAltJumpMs < 2 * 60_000L
        val impossibleAlt = altM != null && hasFix && (altM > 15_500.0 || altM < -500.0)
        val altBad = recentAltJump || impossibleAlt
        if (altBad) score += 2
        checks += SpoofCheck(
            "Quota plausibile", if (altBad) false else if (altM != null) true else null,
            when {
                recentAltJump -> lastAltJumpText
                impossibleAlt -> "quota impossibile: %.0f m".format(altM)
                else -> "ok"
            },
        )

        if (gnssTimeOffsetS != null) {
            val off = abs(gnssTimeOffsetS)
            val bad = off > 3.0
            if (off > 60.0) score += 3 else if (bad) score += 2
            checks += SpoofCheck(
                "Orario GNSS = orologio", !bad,
                if (bad) "sfasato di %+.0f s rispetto al telefono".format(gnssTimeOffsetS) else "scarto %.1f s".format(off),
            )
        } else {
            checks += SpoofCheck("Orario GNSS = orologio", null, "serve un fix")
        }

        if (usedCn0.size >= 6) {
            val mean = usedCn0.average()
            val sd = sqrt(usedCn0.sumOf { (it - mean).pow(2) } / usedCn0.size)
            val bad = sd < 1.5 && mean > 35.0
            if (bad) score += 2
            checks += SpoofCheck(
                "Segnali naturali", !bad,
                if (bad) "tutti uguali: %.0f ± %.1f dB-Hz (una sola sorgente?)".format(mean, sd)
                else "potenze diverse: %.0f ± %.1f dB-Hz".format(mean, sd),
            )
        } else {
            checks += SpoofCheck("Segnali naturali", null, "servono 6 satelliti usati")
        }

        val onGround = speedKmh != null && speedKmh < 50f
        if (onGround && altM != null && pressureAltM != null && hasFix) {
            val diff = altM - pressureAltM
            val bad = abs(diff) > 800.0
            if (bad) score += 1
            checks += SpoofCheck(
                "Quota = barometro (a terra)", !bad,
                "GNSS %+.0f m rispetto al barometro".format(diff),
            )
        }

        if (osnma != null) {
            when {
                osnma.failedSats > 0 -> {
                    score += 3
                    checks += SpoofCheck("Firma Galileo OSNMA", false, "firma NON valida su ${osnma.failedSats} satelliti")
                }
                osnma.main == "AUTHENTICATED" -> {
                    // Lower minor noise (1 pt) or high scores, but never hide a 2-pt physical anomaly (e.g. GPS-only spoofing)
                    if (score != 2) score -= 1
                    checks += SpoofCheck("Firma Galileo OSNMA", true, "autenticati ${osnma.authenticatedSats} satelliti Galileo")
                }
                osnma.main == "ALERT" -> {
                    score += 1
                    checks += SpoofCheck("Firma Galileo OSNMA", false, "chiavi Galileo revocate (ALERT)")
                }
                osnma.main == "TIME_NOT_VERIFIED" -> {
                    score += 1
                    checks += SpoofCheck("Firma Galileo OSNMA", false, "orario Galileo lontano dal telefono (${osnma.clockOffsetS ?: "?"} s)")
                }
                else -> checks += SpoofCheck("Firma Galileo OSNMA", null, osnmaWords(osnma.main))
            }
        }

        score = score.coerceAtLeast(0)
        val level = when {
            score >= 4 -> 2
            score >= 2 -> 1
            else -> 0
        }
        return SpoofState(score, level, checks, osnma, gnssTimeOffsetS, nJumps)
    }

    companion object {
        fun osnmaWords(main: String): String = when (main) {
            "NO_DATA" -> "nessun dato Galileo I/NAV"
            "IN_PROGRESS" -> "in corso (servono alcuni minuti di Galileo)"
            "AUTHENTICATED" -> "autenticato"
            "DONT_USE" -> "Galileo dice di non usarlo"
            "ALERT" -> "chiavi revocate"
            "TIME_NOT_VERIFIED" -> "orario non verificato"
            else -> main
        }
    }
}
