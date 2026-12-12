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

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** What is under the aircraft, offline: borders and seas from Natural Earth, towns from GeoNames cities15000 (CC-BY 4.0). */
data class Overflight(
    /** Country, or null over the sea */
    val country: String?,
    /** Sea or ocean when not over land */
    val sea: String?,
    val city: String?,
    val cityCountry: String?,
    val cityRegion: String?,
    val cityDistanceKm: Double?,
    /** Direction of the city as seen from the aircraft, degrees from north */
    val cityBearingDeg: Double?,
)

/**
 * Offline reverse geocoding: countries and seas as polygons (1/100°, about 1 km), ~31,800 populated
 * places (GeoNames cities15000). Loaded once on a background thread; [lookup] returns null until ready.
 */
object FlightGeo {
    private const val TAG = "FlightGeo"
    private const val ASSET = "flight_geo.txt"

    private class Area(val name: String, val isSea: Boolean, val rings: MutableList<IntArray> = ArrayList()) {
        var minLat = Int.MAX_VALUE; var maxLat = Int.MIN_VALUE
        var minLon = Int.MAX_VALUE; var maxLon = Int.MIN_VALUE
        fun add(ring: IntArray) {
            rings.add(ring)
            var i = 0
            while (i < ring.size) {
                val la = ring[i]; val lo = ring[i + 1]
                if (la < minLat) minLat = la; if (la > maxLat) maxLat = la
                if (lo < minLon) minLon = lo; if (lo > maxLon) maxLon = lo
                i += 2
            }
        }
        val bboxArea: Long get() = (maxLat - minLat).toLong() * (maxLon - minLon).toLong()
    }

    private class Place(val name: String, val country: String, val region: String, val pop: Int, val lat: Double, val lon: Double)

    @Volatile private var areas: List<Area>? = null
    @Volatile private var places: List<Place>? = null
    private var loading = false

    /** Parses the flight_geo.txt format; visible for tests. */
    internal fun parse(input: java.io.InputStream) {
        val a = ArrayList<Area>()
        val p = ArrayList<Place>()
        var current: Area? = null
        BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
            for (line in lines) {
                if (line.length < 2) continue
                val parts = line.split('|')
                when (line[0]) {
                    'C' -> current = Area(parts[1], false).also { a.add(it) }
                    'S' -> current = Area(parts[1].replaceFirstChar { it.uppercase() }, true).also { a.add(it) }
                    'R' -> current?.add(parseRing(parts[1]))
                    'P' -> if (parts.size >= 7) p.add(
                        Place(parts[1], parts[2], parts[3], parts[4].toIntOrNull() ?: 0,
                            parts[5].toInt() / 10_000.0, parts[6].toInt() / 10_000.0)
                    )
                }
            }
        }
        areas = a
        places = p
    }

    @Synchronized
    fun load(context: Context) {
        if (loading || areas != null) return
        loading = true
        val app = context.applicationContext
        Thread({
            try {
                app.assets.open(ASSET).use { parse(it) }
                Log.i(TAG, "Loaded ${areas?.size} areas, ${places?.size} places")
            } catch (e: Exception) {
                Log.e(TAG, "Cannot load $ASSET: $e")
                synchronized(this) { loading = false }
            }
        }, "FlightGeoLoader").apply { isDaemon = true }.start()
    }

    private fun parseRing(s: String): IntArray {
        val pts = s.split(';')
        val out = IntArray(pts.size * 2)
        pts.forEachIndexed { i, pt ->
            val c = pt.indexOf(',')
            out[2 * i] = pt.substring(0, c).toInt()
            out[2 * i + 1] = pt.substring(c + 1).toInt()
        }
        return out
    }

    /** Ray casting on one ring, coordinates in 1/100 degree. */
    private fun inRing(ring: IntArray, lat: Double, lon: Double): Boolean {
        var inside = false
        val n = ring.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val yi = ring[2 * i] / 100.0; val xi = ring[2 * i + 1] / 100.0
            val yj = ring[2 * j] / 100.0; val xj = ring[2 * j + 1] / 100.0
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    private fun contains(a: Area, lat: Double, lon: Double): Boolean {
        val la = lat * 100; val lo = lon * 100
        if (la < a.minLat || la > a.maxLat || lo < a.minLon || lo > a.maxLon) return false
        return a.rings.any { inRing(it, lat, lon) }
    }

    fun lookup(lat: Double, lon: Double): Overflight? {
        val a = areas ?: return null
        val p = places ?: return null
        // Smallest bounding box wins so enclaves (e.g. San Marino, Vatican, Lesotho) beat surrounding countries
        val country = a.filter { !it.isSea && contains(it, lat, lon) }.minByOrNull { it.bboxArea }
        // Seas overlap (an ocean contains its seas): the smallest one is the most specific
        val sea = if (country == null) a.filter { it.isSea && contains(it, lat, lon) }.minByOrNull { it.bboxArea } else null

        // Nearest town; a big city a bit farther away is more telling than a village
        var best: Place? = null
        var bestScore = Double.MAX_VALUE
        val cosLat = cos(Math.toRadians(lat)).coerceAtLeast(0.01)
        val maxDeg = 400.0 / 111.2
        for (pl in p) {
            val dLat = pl.lat - lat
            if (abs(dLat) > maxDeg) continue
            var rawDLon = pl.lon - lon
            if (rawDLon > 180.0) rawDLon -= 360.0 else if (rawDLon < -180.0) rawDLon += 360.0
            val dLon = rawDLon * cosLat
            if (abs(dLon) > maxDeg) continue
            val roughKm = sqrt(dLat * dLat + dLon * dLon) * 111.2
            if (roughKm > 400.0) continue
            val score = roughKm / (1 + kotlin.math.log10(1.0 + pl.pop / 50_000.0))
            if (score < bestScore) { bestScore = score; best = pl }
        }
        val b = best
        return Overflight(
            country = country?.name,
            sea = sea?.name,
            city = b?.name,
            cityCountry = b?.country,
            cityRegion = b?.region?.takeIf { it.isNotBlank() && it != b.name },
            cityDistanceKm = b?.let { haversineKm(lat, lon, it.lat, it.lon) },
            cityBearingDeg = b?.let { bearing(lat, lon, it.lat, it.lon) },
        )
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * 6371.0 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun bearing(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }
}
