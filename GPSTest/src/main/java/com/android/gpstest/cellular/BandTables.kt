package com.android.gpstest.cellular

import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object BandTables {

    data class BandInfo(
        val band: String,
        val freqMhz: Double,
    )

    private data class LteBandDef(
        val band: Int,
        val fDlLow: Double,
        val nOffsDl: Int,
        val nMin: Int,
        val nMax: Int,
    )

    private val LTE_BANDS = listOf(
        LteBandDef(1, 2110.0, 0, 0, 599),
        LteBandDef(2, 1930.0, 600, 600, 1199),
        LteBandDef(3, 1805.0, 1200, 1200, 1949),
        LteBandDef(4, 2110.0, 1950, 1950, 2399),
        LteBandDef(5, 869.0, 2400, 2400, 2649),
        LteBandDef(7, 2620.0, 2750, 2750, 3449),
        LteBandDef(8, 925.0, 3450, 3450, 3799),
        LteBandDef(12, 729.0, 5010, 5010, 5179),
        LteBandDef(13, 746.0, 5180, 5180, 5279),
        LteBandDef(17, 734.0, 5730, 5730, 5849),
        LteBandDef(20, 791.0, 6150, 6150, 6449),
        LteBandDef(25, 1930.0, 8040, 8040, 8689),
        LteBandDef(26, 859.0, 8690, 8690, 9039),
        LteBandDef(28, 758.0, 9210, 9210, 9659),
        LteBandDef(32, 1452.0, 9920, 9920, 10359),
        LteBandDef(38, 2570.0, 37750, 37750, 38249),
        LteBandDef(39, 1880.0, 38250, 38250, 38649),
        LteBandDef(40, 2300.0, 38650, 38650, 39649),
        LteBandDef(41, 2496.0, 39650, 39650, 41589),
        LteBandDef(42, 3400.0, 41590, 41590, 43589),
        LteBandDef(43, 3600.0, 43590, 43590, 45589),
        LteBandDef(66, 2110.0, 66436, 66436, 67335),
        LteBandDef(71, 617.0, 68586, 68586, 68935),
    )

    fun lteFromEarfcn(earfcn: Int?): BandInfo? {
        if (earfcn == null || earfcn < 0 || earfcn == Int.MAX_VALUE) return null
        val def = LTE_BANDS.firstOrNull { earfcn in it.nMin..it.nMax } ?: return null
        val freq = def.fDlLow + 0.1 * (earfcn - def.nOffsDl)
        return BandInfo("B${def.band}", freq)
    }

    fun nrFreqFromArfcn(nrarfcn: Int?): Double? {
        if (nrarfcn == null || nrarfcn < 0 || nrarfcn == Int.MAX_VALUE) return null
        return when {
            nrarfcn <= 599999 -> nrarfcn * 0.005
            nrarfcn <= 2016666 -> 3000.0 + (nrarfcn - 600000) * 0.015
            nrarfcn <= 3279165 -> 24250.08 + (nrarfcn - 2016667) * 0.06
            else -> null
        }
    }

    fun nrBandFromFreq(freqMhz: Double?): String? {
        if (freqMhz == null) return null
        return when {
            freqMhz in 617.0..652.0 -> "n71"
            freqMhz in 758.0..803.0 -> "n28"
            freqMhz in 791.0..821.0 -> "n20"
            freqMhz in 925.0..960.0 -> "n8"
            freqMhz in 1805.0..1880.0 -> "n3"
            freqMhz in 2110.0..2170.0 -> "n1"
            freqMhz in 2300.0..2400.0 -> "n40"
            freqMhz in 2570.0..2620.0 -> "n38"
            freqMhz in 2620.0..2690.0 -> "n7"
            freqMhz in 3300.0..3800.0 -> "n78"
            freqMhz in 3800.0..4200.0 -> "n77"
            freqMhz in 4400.0..5000.0 -> "n79"
            freqMhz in 24250.0..27500.0 -> "n258"
            freqMhz in 26500.0..29500.0 -> "n257"
            else -> null
        }
    }

    fun nrFromArfcn(nrarfcn: Int?, reportedBands: IntArray? = null): BandInfo? {
        val freq = nrFreqFromArfcn(nrarfcn)
        val band = reportedBands?.firstOrNull()?.let { "n$it" } ?: nrBandFromFreq(freq)
        if (band == null && freq == null) return null
        return BandInfo(band ?: "NR", freq ?: 0.0)
    }

    fun taToDistance(tech: CellTech, ta: Int?): Pair<Int, Int>? {
        if (ta == null || ta < 0 || ta == Int.MAX_VALUE) return null
        return when (tech) {
            CellTech.LTE, CellTech.LTE_CA, CellTech.NR_NSA -> {
                if (ta > 1282) return null
                Pair((ta * 78.12).roundToInt(), 39)
            }
            CellTech.NR_SA -> {
                if (ta > 2000) return null
                Pair((ta * 149.9).roundToInt(), 75)
            }
            CellTech.GSM -> {
                if (ta > 63) return null
                Pair((ta * 553.5).roundToInt(), 277)
            }
            else -> null
        }
    }

    fun formatDistance(meters: Int?): String {
        if (meters == null) return "—"
        return if (meters >= 1000) {
            String.format(Locale.US, "%.2f km", meters / 1000.0)
        } else {
            "$meters m"
        }
    }

    fun formatFreq(mhz: Double?): String {
        if (mhz == null || mhz <= 0.0) return "—"
        return String.format(Locale.US, "%.1f MHz", mhz)
    }

    fun formatBandwidth(khz: Int?): String {
        if (khz == null || khz <= 0 || khz == Int.MAX_VALUE) return "—"
        val mhz = khz / 1000.0
        return if (mhz == mhz.toInt().toDouble()) "${mhz.toInt()} MHz" else String.format(Locale.US, "%.1f MHz", mhz)
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return (2 * r * atan2(sqrt(a), sqrt(1 - a))).roundToInt()
    }

    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLam = Math.toRadians(lon2 - lon1)
        val y = sin(dLam) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLam)
        val deg = (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
        return deg.roundToInt() % 360
    }

    fun compassSector(deg: Int?): String {
        if (deg == null) return ""
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        val idx = (((deg % 360) + 360) % 360 + 22) / 45 % 8
        return dirs[idx]
    }
}
