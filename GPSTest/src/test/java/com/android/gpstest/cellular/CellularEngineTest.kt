package com.android.gpstest.cellular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellularEngineTest {

    @Test
    fun earfcnAndNrArfcnMath() {
        val b7 = BandTables.lteFromEarfcn(2900)
        assertNotNull(b7)
        assertEquals("B7", b7!!.band)
        assertEquals(2635.0, b7.freqMhz, 0.05)

        val n78 = BandTables.nrFromArfcn(640000)
        assertNotNull(n78)
        assertEquals("n78", n78!!.band)
        assertEquals(3600.0, n78.freqMhz, 0.1)

        val ta5 = BandTables.taToDistance(CellTech.LTE, 5)
        assertNotNull(ta5)
        assertEquals(391, ta5!!.first)
    }

    @Test
    fun imsiDetectorFlags2gDowngrade() {
        val det = ImsiDetector()
        val lte = CellEntry(
            key = "LTE:222-50:55149:256528192",
            tech = CellTech.LTE,
            registered = true,
            connectionStatus = 1,
            operatorName = "ILIAD",
            mcc = "222",
            mnc = "50",
            cellId = 256528192,
            nodeId = 1002063,
            sectorId = 64,
            pci = 187,
            tac = 55149,
            arfcn = 2900,
            band = "B7",
            freqMhz = 2635.0,
            bandwidthKhz = 10000,
            rsrpDbm = -88,
            rsrqDb = -13,
            sinrDb = 4,
            cqi = 14,
            timingAdvance = 5,
            taDistanceM = 391,
            taUncertaintyM = 39,
            level = 3,
        )
        assertEquals(0, det.evaluate(1000L, lte, CellTech.LTE, listOf(lte.copy(key = "n1")), 0f, 400, false).level)
        val gsm = lte.copy(key = "2G:222-50:9999:1", tech = CellTech.GSM, tac = 9999, rsrpDbm = -60)
        val alert = det.evaluate(3000L, gsm, CellTech.GSM, emptyList(), 0f, null, false)
        assertEquals(3, alert.level)
        assertTrue(alert.score >= 55)
    }
}
