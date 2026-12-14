/*
 * High-rate IMU (200-400 Hz accelerometer + gyroscope) & real-time FFT analyzer for GPSTest Volo.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package com.android.gpstest.flight

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Radix-2 Cooley-Tukey FFT with Hann window for real vibration signals.
 */
object VibrationFft {
    data class Result(
        val sampleRateHz: Float,
        val binWidthHz: Float,
        /** Magnitude spectrum in g (0..N/2, DC bin 0 zeroed) */
        val magnitudesG: FloatArray,
        val peakFreqHz: Float,
        val peakAmpG: Float,
        val rmsG: Float,
    )

    fun compute(samplesG: FloatArray, sampleRateHz: Float): Result {
        val n = samplesG.size
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2" }

        // Remove DC offset (mean)
        var sum = 0.0
        for (v in samplesG) sum += v
        val mean = (sum / n).toFloat()

        val re = DoubleArray(n)
        val im = DoubleArray(n)
        var sumSq = 0.0
        for (i in 0 until n) {
            val centered = samplesG[i] - mean
            sumSq += centered * centered
            // Hann window (coherent gain = 0.5 -> multiply spectrum by 4/N for single-sided amplitude)
            val w = 0.5 * (1.0 - cos(2.0 * PI * i / (n - 1)))
            re[i] = centered * w
        }
        val rmsG = sqrt(sumSq / n).toFloat()

        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }

        // Butterfly stages
        var len = 2
        while (len <= n) {
            val ang = -2.0 * PI / len
            val wLenRe = cos(ang)
            val wLenIm = sin(ang)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                val half = len shr 1
                for (k in 0 until half) {
                    val uRe = re[i + k]
                    val uIm = im[i + k]
                    val vRe = re[i + k + half] * wRe - im[i + k + half] * wIm
                    val vIm = re[i + k + half] * wIm + im[i + k + half] * wRe
                    re[i + k] = uRe + vRe
                    im[i + k] = uIm + vIm
                    re[i + k + half] = uRe - vRe
                    im[i + k + half] = uIm - vIm
                    val nextRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextRe
                }
                i += len
            }
            len = len shl 1
        }

        val halfBins = n / 2
        val mags = FloatArray(halfBins)
        val scale = 4.0 / n // single-sided amplitude compensated for Hann window
        val binWidth = if (sampleRateHz > 0f) sampleRateHz / n else 0f
        var peakIdx = 0
        var peakVal = 0f

        // Skip bin 0 (DC) and bin 1 (sub-1 Hz drift) for peak picking
        for (k in 1 until halfBins) {
            val mag = (sqrt(re[k] * re[k] + im[k] * im[k]) * scale).toFloat()
            mags[k] = mag
            if (k >= 2 && mag > peakVal) {
                peakVal = mag
                peakIdx = k
            }
        }

        return Result(
            sampleRateHz = sampleRateHz,
            binWidthHz = binWidth,
            magnitudesG = mags,
            peakFreqHz = peakIdx * binWidth,
            peakAmpG = peakVal,
            rmsG = rmsG,
        )
    }
}

enum class ImuAxis(val label: String) {
    TOTAL("Totale |a|"),
    Z("Asse Z"),
    X("Asse X"),
    Y("Asse Y"),
}

data class ImuState(
    val active: Boolean = false,
    val axis: ImuAxis = ImuAxis.TOTAL,
    val sampleRateHz: Float = 0f,
    val totalG: Float = 1.0f,
    val linearG: Float = 0f,      // |a| - 1g (vibration/turbulence deviation)
    val peakG: Float = 1.0f,
    val minG: Float = 1.0f,
    val maxLinearG: Float = 0f,
    val accXG: Float = 0f,
    val accYG: Float = 0f,
    val accZG: Float = 1f,
    val gyroRollDps: Float = 0f,
    val gyroPitchDps: Float = 0f,
    val gyroYawDps: Float = 0f,
    val rmsG: Float = 0f,
    val turbulenceLevel: String = "Calmo",
    val peakFreqHz: Float = 0f,
    val peakAmpG: Float = 0f,
    val peakRpm: Int = 0,
    val nyquistHz: Float = 0f,
    val spectrum: List<Float> = emptyList(),
    val waveform: List<Float> = emptyList(),
    val hasGyro: Boolean = false,
)

/**
 * High-rate IMU monitor (200-400 Hz) running on a dedicated HandlerThread ONLY while active.
 * Zero background battery/heat impact when inactive.
 */
object FlightImuMonitor {
    private const val G0 = 9.80665f
    private const val FFT_SIZE = 512
    private const val WAVEFORM_SIZE = 180
    private const val UI_PUBLISH_MS = 100L // 10 Hz UI update for smooth spectrum & waveform

    private val _state = MutableStateFlow(ImuState())
    val state: StateFlow<ImuState> = _state.asStateFlow()

    private var sensorManager: SensorManager? = null
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null

    @Volatile private var active = false
    @Volatile private var selectedAxis = ImuAxis.TOTAL

    private val ring = FloatArray(FFT_SIZE)
    private var ringPos = 0
    private var ringFilled = false

    private var lastAccelNs = 0L
    private var dtEmaNs = 0.0
    private var lastPublishMs = 0L

    private var peakG = 1.0f
    private var minG = 1.0f
    private var maxLinearG = 0f

    @Volatile private var gyroX = 0f
    @Volatile private var gyroY = 0f
    @Volatile private var gyroZ = 0f
    @Volatile private var hasGyro = false

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (!active) return
            when (event.sensor.type) {
                Sensor.TYPE_GYROSCOPE -> {
                    val radToDeg = (180.0 / PI).toFloat()
                    gyroX = event.values[0] * radToDeg
                    gyroY = event.values[1] * radToDeg
                    gyroZ = event.values[2] * radToDeg
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    val ax = event.values[0] / G0
                    val ay = event.values[1] / G0
                    val az = event.values[2] / G0
                    val mag = sqrt(ax * ax + ay * ay + az * az)
                    val lin = abs(mag - 1.0f)

                    if (mag > peakG) peakG = mag
                    if (mag < minG) minG = mag
                    if (lin > maxLinearG) maxLinearG = lin

                    val tsNs = event.timestamp
                    if (lastAccelNs > 0L && tsNs > lastAccelNs) {
                        val dt = (tsNs - lastAccelNs).toDouble()
                        if (dt in 500_000.0..100_000_000.0) {
                            dtEmaNs = if (dtEmaNs == 0.0) dt else dtEmaNs * 0.92 + dt * 0.08
                        }
                    }
                    lastAccelNs = tsNs

                    val sample = when (selectedAxis) {
                        ImuAxis.TOTAL -> mag
                        ImuAxis.Z -> az
                        ImuAxis.X -> ax
                        ImuAxis.Y -> ay
                    }
                    ring[ringPos] = sample
                    ringPos = (ringPos + 1) % FFT_SIZE
                    if (ringPos == 0) ringFilled = true

                    val nowMs = SystemClock.elapsedRealtime()
                    if (nowMs - lastPublishMs >= UI_PUBLISH_MS) {
                        lastPublishMs = nowMs
                        publish(ax, ay, az, mag, lin)
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    @Synchronized
    fun start(context: Context) {
        if (active) return
        val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

        sensorManager = sm
        hasGyro = gyro != null
        ringPos = 0
        ringFilled = false
        lastAccelNs = 0L
        dtEmaNs = 0.0
        lastPublishMs = 0L

        val ht = HandlerThread("FlightImu-HighRate").apply { start() }
        val h = Handler(ht.looper)
        sensorThread = ht
        sensorHandler = h
        active = true

        // Request fastest rate (200-400 Hz on Pixel 10 with HIGH_SAMPLING_RATE_SENSORS)
        sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_FASTEST, h)
        if (gyro != null) {
            sm.registerListener(listener, gyro, SensorManager.SENSOR_DELAY_FASTEST, h)
        }
        _state.value = _state.value.copy(active = true, hasGyro = hasGyro, axis = selectedAxis)
    }

    @Synchronized
    fun stop() {
        if (!active) return
        active = false
        try {
            sensorManager?.unregisterListener(listener)
        } catch (_: Exception) {
        }
        sensorThread?.quitSafely()
        sensorThread = null
        sensorHandler = null
        _state.value = _state.value.copy(active = false)
    }

    fun setAxis(axis: ImuAxis) {
        selectedAxis = axis
        ringPos = 0
        ringFilled = false
        _state.value = _state.value.copy(axis = axis)
    }

    fun resetPeaks() {
        val cur = _state.value.totalG
        peakG = cur
        minG = cur
        maxLinearG = 0f
        _state.value = _state.value.copy(peakG = cur, minG = cur, maxLinearG = 0f)
    }

    private fun publish(ax: Float, ay: Float, az: Float, mag: Float, lin: Float) {
        val srHz = if (dtEmaNs > 0.0) (1_000_000_000.0 / dtEmaNs).toFloat() else 0f

        // Extract ordered waveform (last WAVEFORM_SIZE samples, centered around mean)
        val waveCount = if (ringFilled) WAVEFORM_SIZE else minOf(ringPos, WAVEFORM_SIZE)
        val wave = ArrayList<Float>(waveCount)
        if (waveCount > 0) {
            var sum = 0f
            val raw = FloatArray(waveCount)
            for (i in 0 until waveCount) {
                val idx = (ringPos - waveCount + i + FFT_SIZE) % FFT_SIZE
                raw[i] = ring[idx]
                sum += raw[i]
            }
            val mean = sum / waveCount
            for (v in raw) wave.add(v - mean)
        }

        // Compute FFT once ring is filled
        var specList: List<Float> = emptyList()
        var peakHz = 0f
        var peakAmp = 0f
        var rmsG = 0f
        if (ringFilled && srHz > 10f) {
            val ordered = FloatArray(FFT_SIZE)
            val tail = FFT_SIZE - ringPos
            System.arraycopy(ring, ringPos, ordered, 0, tail)
            System.arraycopy(ring, 0, ordered, tail, ringPos)
            val fft = VibrationFft.compute(ordered, srHz)
            // Downsample 256 bins -> 96 crisp visual bars (max-pooled so narrow peaks never vanish)
            specList = downsampleSpectrum(fft.magnitudesG, 96)
            peakHz = fft.peakFreqHz
            peakAmp = fft.peakAmpG
            rmsG = fft.rmsG
        }

        val turb = when {
            rmsG >= 0.25f -> "Forte"
            rmsG >= 0.10f -> "Moderata"
            rmsG >= 0.03f -> "Leggera"
            else -> "Calmo"
        }

        _state.value = ImuState(
            active = true,
            axis = selectedAxis,
            sampleRateHz = srHz,
            totalG = mag,
            linearG = lin,
            peakG = peakG,
            minG = minG,
            maxLinearG = maxLinearG,
            accXG = ax,
            accYG = ay,
            accZG = az,
            gyroRollDps = gyroX,
            gyroPitchDps = gyroY,
            gyroYawDps = gyroZ,
            rmsG = rmsG,
            turbulenceLevel = turb,
            peakFreqHz = peakHz,
            peakAmpG = peakAmp,
            peakRpm = (peakHz * 60f).toInt(),
            nyquistHz = srHz / 2f,
            spectrum = specList,
            waveform = wave,
            hasGyro = hasGyro,
        )
    }

    private fun downsampleSpectrum(bins: FloatArray, target: Int): List<Float> {
        if (bins.size <= target) return bins.toList()
        val out = ArrayList<Float>(target)
        val step = bins.size.toFloat() / target
        for (i in 0 until target) {
            val start = (i * step).toInt().coerceIn(0, bins.lastIndex)
            val end = ((i + 1) * step).toInt().coerceIn(start + 1, bins.size)
            var m = 0f
            for (k in start until end) {
                if (bins[k] > m) m = bins[k]
            }
            out.add(m)
        }
        return out
    }
}
