package com.android.gpstest.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class FlightGeoTest {
    companion object {
        @BeforeClass @JvmStatic
        fun loadAsset() {
            val f = listOf("src/main/assets/flight_geo.txt", "GPSTest/src/main/assets/flight_geo.txt")
                .map(::File).first { it.exists() }
            f.inputStream().use { FlightGeo.parse(it) }
        }
    }

    private fun at(lat: Double, lon: Double) = FlightGeo.lookup(lat, lon)!!.also { println("$lat,$lon -> $it") }

    @Test fun padova_isItaly() {
        val o = at(45.41, 11.88)
        assertEquals("Italia", o.country)
        assertEquals("Italia", o.cityCountry)
        assertEquals("Padova", o.city)
        assertTrue(o.cityDistanceKm!! < 3)
    }

    @Test fun veniceLagoon_seaButCityNamed() {
        val o = at(45.44, 12.33)
        assertTrue(o.city == "Venezia" || o.city == "Mestre")
        assertTrue(o.cityDistanceKm!! < 8)
    }

    @Test fun adriatic_isSea() {
        val o = at(43.5, 15.0)
        assertNull(o.country)
        assertNotNull(o.sea)
        assertTrue(o.sea!!.contains("Adriatico"))
    }

    @Test fun overAustria() { assertEquals("Austria", at(47.5, 14.5).country) }

    @Test fun salzburg_italianName() { assertEquals("Salisburgo", at(47.80, 13.04).city) }

    @Test fun budapest() { assertTrue(at(47.4996, 19.0388).city!!.contains("Budapest")) }

    @Test fun midAtlantic_hasNoCityButASea() {
        val o = at(40.0, -40.0)
        assertNull(o.country)
        assertNull(o.city)
    }

    @Test fun enclave_sanMarinoBeatsItaly() {
        val o = at(43.94, 12.45)
        assertEquals("San Marino", o.country)
    }

    @Test fun antimeridian_findsCityAcrossDateLine() {
        // Just east of 180° (-179.9°), near Labasa / Suva in Fiji (~178°..179.5°E)
        val o = at(-16.5, -179.9)
        assertNotNull(o.city)
        assertTrue(o.cityDistanceKm!! < 300.0)
    }

    @Test fun haversine_antipodalDoesNotReturnNaN() {
        val d = FlightGeo.haversineKm(0.0, 0.0, 0.0, 180.0)
        assertTrue(d.isFinite() && d > 20_000.0)
    }
}
