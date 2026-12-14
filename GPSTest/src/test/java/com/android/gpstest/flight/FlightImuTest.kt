package com.android.gpstest.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class FlightImuTest {

    @Test
    fun fftDetectsExactSineFrequencyAndAmplitude() {
        val sampleRate = 400f
        val n = 512
        val targetHz = 45.0f
        val ampG = 0.25f
        val samples = FloatArray(n) { i ->
            1.0f + ampG * sin(2.0 * PI * targetHz * i / sampleRate).toFloat()
        }
        val res = VibrationFft.compute(samples, sampleRate)
        assertEquals(targetHz, res.peakFreqHz, 1.0f)
        assertEquals(ampG, res.peakAmpG, 0.03f)
        assertTrue("Expected non-zero RMS, got ${res.rmsG}", res.rmsG > 0.15f)
    }
}
