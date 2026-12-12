/*
 * Flight monitor for GPSTest (Pietro's build).
 *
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
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssMeasurementsEvent
import android.location.Location
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * Collects what matters during a flight (or anywhere the sky view is poor) from the data the
 * tracking service already receives: the fix, the satellites per band (L1 vs L5), the strongest
 * signals and the receiver's automatic gain control (AGC).
 *
 * A drop of the AGC below its reference means more power in the band than the sky gives:
 * that is how interference shows up. Weak signals with a steady AGC mean an obstruction
 * (cabin, window, pocket), not interference.
 *
 * It can also write one CSV row per second, with columns close to the M8Q sensor log.
 */
object FlightMonitor {
    private const val TAG = "FlightMonitor"
    private const val PREF_LOGGING = "flight_logging_enabled"
    private const val PREF_AUTO_LOG = "flight_auto_log"
    /** Rows kept in memory while not logging, written at the start of a log: 10 minutes back */
    private const val PREBUFFER_ROWS = 600
    private const val PREBUFFER_MAX_AGE_MS = 10 * 60_000L
    private const val HISTORY_SECONDS = 15 * 60
    private const val REFERENCE_SECONDS = 60
    /** Coarse AGC chips (e.g. Pixel 10 S.LSI, 1.30 dB steps) stay flat for minutes in quiet RF */
    private const val AGC_FROZEN_SECONDS = 10 * 60
    private const val FIX_STALE_MS = 5_000L
    private const val ESTIMATE_MIN_AGE_MS = 2_000L
    private const val HEADING_STATIONARY_CLEAR_MS = 15_000L
    private const val TRACK_EVERY_S = 5
    private const val TRACK_MAX_POINTS = 4 * 3600 / TRACK_EVERY_S
    /** 20 km/h: below this the GNSS track is noise */
    private const val HEADING_MIN_SPEED_MS = 5.5f

    enum class Band { L1, L5 }

    data class BandStats(
        val inView: Int = 0,
        val used: Int = 0,
        /** Mean C/N0 of the 4 strongest signals, dB-Hz (0 = none) */
        val cn0Top4: Float = 0f,
        /** Mean AGC level in dB, null when the phone does not report it */
        val agcDb: Float? = null,
        /** AGC minus its reference, dB (negative = more power in the band) */
        val agcDeltaDb: Float? = null,
    )

    data class Sample(
        val elapsedMs: Long,
        val cn0L1: Float,
        val cn0L5: Float,
        val agcDeltaL1: Float?,
        val agcDeltaL5: Float?,
        val used: Int,
        val cabinAltFt: Float? = null,
    )

    /** 0 = ok, 1 = attention, 2 = alarm, 3 = spoofing */
    data class Alert(val level: Int, val text: String)

    data class State(
        val tracking: Boolean = false,
        val hasFix: Boolean = false,
        val fixAgeS: Int? = null,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val altitudeM: Double? = null,
        val speedKmh: Float? = null,
        val bearingDeg: Float? = null,
        val hAccM: Float? = null,
        val vAccM: Float? = null,
        val satsInView: Int = 0,
        val satsUsed: Int = 0,
        val l1: BandStats = BandStats(),
        val l5: BandStats = BandStats(),
        /** Strongest C/N0 per constellation: G, E, R, C */
        val cn0MaxByGnss: Map<String, Float> = emptyMap(),
        val agcAvailable: Boolean = false,
        /** The phone reports an AGC that never changes (placeholder value): useless for interference */
        val agcFrozen: Boolean = false,
        val referenceReady: Boolean = false,
        val alert: Alert = Alert(0, "In attesa dei satelliti"),
        val logging: Boolean = false,
        val logPath: String? = null,
        val logRows: Int = 0,
        val history: List<Sample> = emptyList(),
        /** Satellites with their place in the sky (both bands merged) */
        val sky: List<SkySat> = emptyList(),
        /** Track over ground used to turn the sky plot nose-up, null when not moving */
        val headingDeg: Float? = null,
        val windowSide: WindowSide? = null,
        /** Dead-reckoned position while the fix is lost */
        val estimate: Estimate? = null,
        val track: List<TrackPoint> = emptyList(),
        /** C/N0 dropped suddenly on all satellites in the last seconds */
        val dropActive: Boolean = false,
        val dropDb: Float = 0f,
        val dropCount: Int = 0,
        val spoof: SpoofState = SpoofState(),
        val flight: FlightStats = FlightStats(),
        val pressureHpa: Float? = null,
        val hasBarometer: Boolean = true,
        val cabinAltFt: Float? = null,
        val cabinVsFpm: Float? = null,
        /** Cabin minus outside pressure (outside from GNSS altitude, standard atmosphere), psi */
        val deltaPsi: Float? = null,
        val gnssVsFpm: Float? = null,
        val overflight: Overflight? = null,
        val autoLog: Boolean = true,
        val autoStarted: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> get() = _state

    // Latest inputs
    private var lastLocation: Location? = null
    private var lastLocationElapsedMs = 0L
    private var agcL1: Float? = null
    private var agcL5: Float? = null
    private var agcElapsedMs = 0L
    private var lastAgcLogMs = 0L
    // Spread of every AGC value seen since start: a spread of zero means a fake, fixed value
    private var agcEpochs = 0
    private var agcMin = Float.MAX_VALUE
    private var agcMax = -Float.MAX_VALUE

    // AGC reference: median of the first REFERENCE_SECONDS of readings per band
    private val refSamplesL1 = ArrayList<Float>()
    private val refSamplesL5 = ArrayList<Float>()
    private var refL1: Float? = null
    private var refL5: Float? = null

    private val history = ArrayDeque<Sample>()

    // Track over ground: one point every TRACK_EVERY_S seconds, plus every drop
    private val track = ArrayList<TrackPoint>()
    private var lastTrackMs = 0L
    private var heading: Float? = null
    private var lastMovingMs = 0L
    // Sudden drop detection on the L1 C/N0 (sliding window, auto-recovers after ~30 s stable)
    private val dropDetector = Cn0DropDetector()

    // Spoofing, phases, cabin pressure, overflight
    private val spoof = FlightSpoof()
    private val phases = FlightPhaseDetector()
    private var osnma: OsnmaInfo? = null
    private var gnssTimeOffsetS: Double? = null
    private val altHistory = ArrayDeque<Pair<Long, Double>>()
    @Volatile private var pressureHpa: Double? = null
    private val pressureHistory = ArrayDeque<Pair<Long, Double>>()
    private var sensorManager: SensorManager? = null
    @Volatile private var overflight: Overflight? = null
    private var lastGeoMs = 0L
    private val geoExec = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FlightGeoLookup").apply { isDaemon = true }
    }
    private val geoInFlight = AtomicBoolean(false)
    private var autoLog = true
    private var autoStarted = false
    private var autoLogSuppressed = false
    private var landedSinceMs = 0L
    private val prebuffer = ArrayDeque<Pair<Long, String>>()

    private val pressureListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val p = event.values[0].toDouble()
            val prev = pressureHpa
            pressureHpa = if (prev == null) p else prev + 0.1 * (p - prev)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    // CSV logging strictly on its own thread so the main thread never touches the disk
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FlightCsvIo").apply { isDaemon = true }
    }
    /** Accessed ONLY from the [io] thread */
    private var ioWriter: BufferedWriter? = null
    private var loggingActive = false
    private var logFile: File? = null
    private var logRows = 0
    private var appContext: Context? = null

    /** True while a flight CSV recording is open (so MainActivity keeps the service alive on screen off). */
    @Synchronized
    fun isLogging(): Boolean = loggingActive

    /** Latest CSV file (active or most recent on disk) for sharing. */
    fun latestLogFile(context: Context): File? {
        val current = synchronized(this) { logFile }
        if (current != null && current.exists() && current.length() > 0L) return current
        val dir = File(context.getExternalFilesDir(null), "volo")
        return dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") && f.length() > 0L }
            ?.maxByOrNull { it.lastModified() }
    }

    /** Flushes buffered CSV rows synchronously (best-effort, bounded wait) before sharing. */
    fun flushLog() {
        try {
            io.submit {
                try { ioWriter?.flush() } catch (e: Exception) { Log.w(TAG, "flush: $e") }
            }.get(1_000, java.util.concurrent.TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            Log.w(TAG, "flush wait: $e")
        }
    }

    /** Called by the tracking service when it starts: resumes logging if it was on. */
    @Synchronized
    fun onServiceStarted(context: Context) {
        appContext = context.applicationContext
        val prefs = context.getSharedPreferences(prefsName(context), Context.MODE_PRIVATE)
        autoLog = prefs.getBoolean(PREF_AUTO_LOG, true)
        _state.value = _state.value.copy(tracking = true, autoLog = autoLog)
        if (prefs.getBoolean(PREF_LOGGING, false) && !loggingActive) {
            startLog(context)
        }
        FlightGeo.load(context)
        if (sensorManager == null) {
            val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val baro = sm?.getDefaultSensor(Sensor.TYPE_PRESSURE)
            _state.value = _state.value.copy(hasBarometer = baro != null)
            if (sm != null && baro != null) {
                sm.registerListener(pressureListener, baro, SensorManager.SENSOR_DELAY_NORMAL)
                sensorManager = sm
            }
        }
    }

    @Synchronized
    fun onServiceStopped() {
        closeLog()
        sensorManager?.unregisterListener(pressureListener)
        sensorManager = null
        pressureHpa = null
        pressureHistory.clear()
        prebuffer.clear()
        publish(_state.value.copy(tracking = false))
    }

    @Synchronized
    fun setLogging(context: Context, enabled: Boolean) {
        appContext = context.applicationContext
        context.getSharedPreferences(prefsName(context), Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_LOGGING, enabled).apply()
        autoStarted = false
        if (enabled) {
            autoLogSuppressed = false
            startLog(context)
        } else {
            if (phases.isAirborne) autoLogSuppressed = true
            closeLog()
        }
    }

    @Synchronized
    fun setAutoLog(context: Context, enabled: Boolean) {
        autoLog = enabled
        if (enabled) autoLogSuppressed = false
        context.getSharedPreferences(prefsName(context), Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_AUTO_LOG, enabled).apply()
        publish(_state.value.copy(autoLog = enabled))
    }

    /** Galileo OSNMA state from the app's OSNMA engine. */
    @Synchronized
    fun onOsnma(main: String, authenticatedSats: Int, failedSats: Int, clockOffsetS: Long?) {
        osnma = OsnmaInfo(main, authenticatedSats, failedSats, clockOffsetS)
    }

    /** Takes a new AGC reference from the next readings (e.g. once seated by the window). */
    @Synchronized
    fun resetReference() {
        refSamplesL1.clear(); refSamplesL5.clear()
        refL1 = null; refL5 = null
        publish(_state.value)
    }

    @Synchronized
    fun onLocation(location: Location) {
        lastLocation = location
        val now = SystemClock.elapsedRealtime()
        lastLocationElapsedMs = now
        // GNSS time against the phone clock (set by the network before boarding)
        if (location.time > 0) gnssTimeOffsetS = (location.time - System.currentTimeMillis()) / 1000.0
        spoof.onFix(now, location.latitude, location.longitude,
            if (location.hasAltitude()) location.altitude else null,
            if (location.hasSpeed()) location.speed else null)
        if (location.hasAltitude()) {
            altHistory.addLast(now to location.altitude)
            while (altHistory.isNotEmpty() && now - altHistory.first().first > 40_000L) altHistory.removeFirst()
        }
    }

    @Synchronized
    fun onMeasurements(event: GnssMeasurementsEvent) {
        val l1 = ArrayList<Float>()
        val l5 = ArrayList<Float>()
        // Android 14+: AGC per constellation and band, even without per-satellite values
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                for (agc in event.gnssAutomaticGainControls) {
                    when (bandOf(agc.carrierFrequencyHz.toDouble())) {
                        Band.L1 -> l1.add(agc.levelDb.toFloat())
                        Band.L5 -> l5.add(agc.levelDb.toFloat())
                        null -> {}
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "No AGC list: $e")
            }
        }
        if (l1.isEmpty() && l5.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            for (m in event.measurements) {
                if (!m.hasAutomaticGainControlLevelDb() || !m.hasCarrierFrequencyHz()) continue
                when (bandOf(m.carrierFrequencyHz.toDouble())) {
                    Band.L1 -> l1.add(m.automaticGainControlLevelDb.toFloat())
                    Band.L5 -> l5.add(m.automaticGainControlLevelDb.toFloat())
                    null -> {}
                }
            }
        }
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastAgcLogMs > 30_000) {
            lastAgcLogMs = nowMs
            val list = if (Build.VERSION.SDK_INT >= 34) {
                event.gnssAutomaticGainControls.joinToString { "%.2fMHz:%.2fdB(c%d)".format(Locale.US, it.carrierFrequencyHz / 1e6, it.levelDb, it.constellationType) }
            } else "n/a"
            val perMeas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                event.measurements.filter { it.hasAutomaticGainControlLevelDb() }
                    .map { "%.0f:%.2f".format(Locale.US, it.carrierFrequencyHz / 1e6, it.automaticGainControlLevelDb) }
                    .distinct().joinToString()
            } else "n/a"
            Log.i(TAG, "AGC list=[$list] perMeasurement=[$perMeas] -> L1=$l1 L5=$l5")
        }
        if (l1.isNotEmpty() || l5.isNotEmpty()) {
            agcEpochs++
            for (v in l1) {
                if (v < agcMin) agcMin = v
                if (v > agcMax) agcMax = v
            }
            for (v in l5) {
                if (v < agcMin) agcMin = v
                if (v > agcMax) agcMax = v
            }
            agcL1 = if (l1.isNotEmpty()) l1.average().toFloat() else null
            agcL5 = if (l5.isNotEmpty()) l5.average().toFloat() else null
            agcElapsedMs = SystemClock.elapsedRealtime()
        }
    }

    /** Called about once a second with the satellite list: this is the tick of the monitor. */
    @Synchronized
    fun onSatellites(satellites: List<SatelliteStatus>) {
        val now = SystemClock.elapsedRealtime()
        val l1 = satellites.filter { bandOf(it) == Band.L1 }
        val l5 = satellites.filter { bandOf(it) == Band.L5 }
        val cn0Max = HashMap<String, Float>()
        for (s in satellites) {
            val key = when (s.gnssType) {
                GnssType.NAVSTAR -> "G"
                GnssType.GALILEO -> "E"
                GnssType.GLONASS -> "R"
                GnssType.BEIDOU -> "C"
                else -> null
            } ?: continue
            if (s.cn0DbHz > (cn0Max[key] ?: 0f)) cn0Max[key] = s.cn0DbHz
        }
        // A satellite can appear once per band: count satellites, not signals
        val inView = satellites.map { it.gnssType to it.svid }.toSet().size
        val used = satellites.filter { it.usedInFix }.map { it.gnssType to it.svid }.toSet().size

        val agcFresh = now - agcElapsedMs < FIX_STALE_MS
        val a1 = if (agcFresh) agcL1 else null
        val a5 = if (agcFresh) agcL5 else null
        val cn0L1 = top4(l1)
        val cn0L5 = top4(l5)
        updateReference(a1, a5)

        val d1 = if (a1 != null && refL1 != null) a1 - refL1!! else null
        val d5 = if (a5 != null && refL5 != null) a5 - refL5!! else null

        val loc = lastLocation
        val fixAgeMs = if (loc != null) now - lastLocationElapsedMs else Long.MAX_VALUE
        val hasFix = loc != null && fixAgeMs < FIX_STALE_MS && used >= 3

        // Heading for the sky plot and the window side: only when really moving; clear after 15 s stationary
        if (loc != null && hasFix && loc.hasBearing() && loc.hasSpeed() && loc.speed >= HEADING_MIN_SPEED_MS) {
            heading = loc.bearing
            lastMovingMs = now
        } else if (loc == null || fixAgeMs > FlightNav.DR_MAX_AGE_S * 1000L ||
            (hasFix && loc.hasSpeed() && loc.speed < HEADING_MIN_SPEED_MS && lastMovingMs > 0L && now - lastMovingMs > HEADING_STATIONARY_CLEAR_MS)
        ) {
            heading = null
        }

        // Sudden drop of the strongest signals compared with 15–45 s ago (auto-recovers on stable shift)
        val drop = dropDetector.update(cn0L1)

        // Dead reckoning while the fix is lost (ignore sub-2s glitches where used momentarily dips)
        val estimate = if (!hasFix && loc != null && fixAgeMs >= ESTIMATE_MIN_AGE_MS) {
            FlightNav.estimate(
                loc.latitude, loc.longitude,
                if (loc.hasSpeed()) loc.speed else null,
                heading ?: if (loc.hasBearing()) loc.bearing else null,
                if (loc.hasAccuracy()) loc.accuracy else null,
                fixAgeMs,
            )
        } else null

        val sky = FlightNav.skySats(satellites)
        val side = FlightNav.windowSide(sky, heading)

        val posLat = if (hasFix) loc?.latitude else estimate?.lat
        val posLon = if (hasFix) loc?.longitude else estimate?.lon
        if (posLat != null && posLon != null &&
            (now - lastTrackMs >= TRACK_EVERY_S * 1000L || (drop.active && drop.count > 0 && track.lastOrNull()?.drop != true))
        ) {
            lastTrackMs = now
            track.add(TrackPoint(posLat, posLon, cn0L1, estimated = !hasFix, drop = drop.active))
            if (track.size > TRACK_MAX_POINTS) track.removeAt(0)
        }

        // Cabin pressure: altitude and vertical speed over 30 s
        val p = pressureHpa
        var cabinAlt: Float? = null
        var cabinVs: Float? = null
        if (p != null) {
            cabinAlt = FlightPhaseDetector.pressureAltFt(p).toFloat()
            pressureHistory.addLast(now to p)
            while (pressureHistory.isNotEmpty() && now - pressureHistory.first().first > 30_000L) pressureHistory.removeFirst()
            val first = pressureHistory.first()
            val dtMin = (now - first.first) / 60_000.0
            if (dtMin > 0.25) cabinVs = ((cabinAlt - FlightPhaseDetector.pressureAltFt(first.second)) / dtMin).toFloat()
        }
        // GNSS vertical speed over ~20 s
        var gnssVs: Float? = null
        if (hasFix && altHistory.size >= 2) {
            val last = altHistory.last()
            val old = altHistory.firstOrNull { last.first - it.first in 15_000..40_000 }
            if (old != null) gnssVs = ((last.second - old.second) * 3.28084 / ((last.first - old.first) / 60_000.0)).toFloat()
        }
        val utcNow = System.currentTimeMillis()
        val flight = phases.update(
            now, utcNow, hasFix, loc?.latitude, loc?.longitude,
            if (loc?.hasAltitude() == true) loc.altitude else null,
            if (loc?.hasSpeed() == true) loc.speed * 3.6f else null,
            gnssVs, cabinVs, cabinAlt,
        )
        val deltaPsi = if (p != null && hasFix && loc?.hasAltitude() == true && phases.isAirborne) {
            ((p - FlightPhaseDetector.isaPressureHpa(loc.altitude)) * 0.0145038).toFloat()
        } else null

        // What is below, every 10 s on a background thread so the Main thread never blocks
        if (posLat != null && posLon != null && now - lastGeoMs > 10_000L && geoInFlight.compareAndSet(false, true)) {
            val qLat = posLat
            val qLon = posLon
            geoExec.execute {
                try {
                    FlightGeo.lookup(qLat, qLon)?.let {
                        overflight = it
                        synchronized(this@FlightMonitor) { lastGeoMs = now }
                    }
                } finally {
                    geoInFlight.set(false)
                }
            }
        }

        val spoofState = spoof.evaluate(
            now, hasFix,
            if (loc?.hasAltitude() == true) loc.altitude else null,
            if (loc?.hasSpeed() == true && hasFix) loc.speed * 3.6f else null,
            if (hasFix) gnssTimeOffsetS else null,
            satellites.filter { it.usedInFix && it.cn0DbHz > 0f && bandOf(it) == Band.L1 }.map { it.cn0DbHz },
            p?.let { FlightPhaseDetector.pressureAltFt(it) / 3.28084 },
            osnma,
        )

        // Automatic logging: start when airborne (unless user stopped manually), stop 5 min after landing
        if (!phases.isAirborne) autoLogSuppressed = false
        val ctx = appContext
        if (autoLog && ctx != null) {
            if (!loggingActive && phases.isAirborne && !autoLogSuppressed) {
                Log.i(TAG, "Airborne (${flight.phase}): starting the log")
                startLog(ctx)
                autoStarted = loggingActive
            }
            if (autoStarted && loggingActive && !phases.isAirborne) {
                if (landedSinceMs == 0L) landedSinceMs = now
                if (now - landedSinceMs > 5 * 60_000L) {
                    Log.i(TAG, "Landed 5 min ago: stopping the log")
                    closeLog()
                    autoStarted = false
                    landedSinceMs = 0L
                }
            } else landedSinceMs = 0L
        }

        val sample = Sample(now, cn0L1, cn0L5, d1, d5, used, cabinAlt)
        history.addLast(sample)
        while (history.size > HISTORY_SECONDS) history.removeFirst()

        val s = _state.value.copy(
            hasFix = hasFix,
            fixAgeS = if (loc != null) (fixAgeMs / 1000).toInt() else null,
            latitude = loc?.latitude,
            longitude = loc?.longitude,
            altitudeM = if (loc?.hasAltitude() == true) loc.altitude else null,
            speedKmh = if (loc?.hasSpeed() == true) loc.speed * 3.6f else null,
            bearingDeg = if (loc?.hasBearing() == true) loc.bearing else null,
            hAccM = if (loc?.hasAccuracy() == true) loc.accuracy else null,
            vAccM = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && loc?.hasVerticalAccuracy() == true) loc.verticalAccuracyMeters else null,
            satsInView = inView,
            satsUsed = used,
            l1 = BandStats(l1.size, l1.count { it.usedInFix }, cn0L1, a1, d1),
            l5 = BandStats(l5.size, l5.count { it.usedInFix }, cn0L5, a5, d5),
            cn0MaxByGnss = cn0Max,
            agcAvailable = a1 != null || a5 != null,
            agcFrozen = agcEpochs >= AGC_FROZEN_SECONDS && agcMax - agcMin < 0.05f,
            history = history.toList(),
            sky = sky,
            headingDeg = heading,
            windowSide = side,
            estimate = estimate,
            track = track.toList(),
            dropActive = drop.active,
            dropDb = drop.dropDb,
            dropCount = drop.count,
            spoof = spoofState,
            flight = flight,
            pressureHpa = p?.toFloat(),
            cabinAltFt = cabinAlt,
            cabinVsFpm = cabinVs,
            deltaPsi = deltaPsi,
            gnssVsFpm = gnssVs,
            overflight = overflight,
            autoLog = autoLog,
            autoStarted = autoStarted,
        )
        publish(s)
        writeRow(System.currentTimeMillis(), _state.value)
    }

    private fun publish(base: State) {
        val ready = refL1 != null || refL5 != null
        val withRef = base.copy(referenceReady = ready, logging = loggingActive,
            logPath = logFile?.absolutePath, logRows = logRows)
        _state.value = withRef.copy(alert = evaluate(withRef))
    }

    private fun evaluate(s: State): Alert {
        if (!s.tracking) return Alert(0, "Tracciamento fermo: attiva lo switch in alto")
        if (s.spoof.level == 2) return Alert(3, s.spoof.summary)
        val worst = if (s.agcFrozen) null else listOfNotNull(s.l1.agcDeltaDb?.let { Band.L1 to it }, s.l5.agcDeltaDb?.let { Band.L5 to it })
            .minByOrNull { it.second }
        if (worst != null && worst.second <= -6f) {
            return Alert(2, "Possibile disturbo su ${worst.first}: AGC %.1f dB sotto il riferimento".format(worst.second))
        }
        if (worst != null && worst.second <= -3f) {
            return Alert(1, "AGC in calo su ${worst.first} (%.1f dB): da tenere d'occhio".format(worst.second))
        }
        if (!s.hasFix && s.estimate != null && s.estimate.ageS >= 10) {
            return Alert(2, "Fix perso da ${ageWords(s.estimate.ageS)} · posizione stimata ±${roundAcc(s.estimate.accuracyM)}")
        }
        if (s.dropActive) {
            return Alert(2, "Calo improvviso del segnale (−%.0f dB su tutti i satelliti): disturbo o ostruzione".format(s.dropDb))
        }
        if (s.spoof.level == 1) return Alert(1, s.spoof.summary)
        if (s.satsInView == 0) return Alert(1, "Nessun satellite: avvicinati al finestrino")
        val best = maxOf(s.l1.cn0Top4, s.l5.cn0Top4)
        if (best in 0.1f..27f) {
            val agcNote = if (s.agcAvailable && !s.agcFrozen) " con AGC stabile" else ""
            val cause = if (s.agcAvailable && !s.agcFrozen) "ostruzione, non disturbo" else "ostruzione o disturbo?"
            return Alert(1, "Segnale debole$agcNote: $cause")
        }
        if (!s.hasFix) return Alert(1, "Satelliti visti ma ancora senza fix")
        if (!s.agcAvailable) return Alert(0, "Fix ok · questo telefono non dà l'AGC")
        if (s.agcFrozen) return Alert(0, "Fix ok · AGC fisso: il telefono non lo misura davvero")
        if (!s.referenceReady) return Alert(0, "Fix ok · riferimento AGC in preparazione")
        return Alert(0, "Tutto regolare")
    }

    private fun updateReference(a1: Float?, a5: Float?) {
        if (refL1 == null && a1 != null) {
            refSamplesL1.add(a1)
            if (refSamplesL1.size >= REFERENCE_SECONDS) refL1 = median(refSamplesL1)
        }
        if (refL5 == null && a5 != null) {
            refSamplesL5.add(a5)
            if (refSamplesL5.size >= REFERENCE_SECONDS) refL5 = median(refSamplesL5)
        }
    }

    // ---- CSV ----

    private const val CSV_HEADER =
        "epoch_ms,iso_utc,fix,lat,lon,alt_m,hacc_m,vacc_m,speed_kmh,bearing_deg," +
            "sats_view,sats_used,l1_view,l1_used,l1_cn0_top4,l5_view,l5_used,l5_cn0_top4," +
            "agc_l1_db,agc_l5_db,agc_l1_delta_db,agc_l5_delta_db," +
            "cn0max_gps,cn0max_gal,cn0max_glo,cn0max_bds,alert_level,alert," +
            "est,est_lat,est_lon,est_acc_m,drop,drop_db,heading_deg,window_left,window_right," +
            "phase,gnss_vs_fpm,press_hpa,cabin_alt_ft,cabin_vs_fpm,delta_psi," +
            "spoof_score,spoof_level,spoof_clues,osnma,osnma_auth,osnma_failed,gnss_time_offset_s," +
            "country,sea,near_city,near_city_km"

    private var lastLogStamp = ""
    private var logStampSeq = 0

    private fun startLog(context: Context) {
        if (loggingActive) return
        val dir = File(context.getExternalFilesDir(null), "volo")
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val name = if (stamp == lastLogStamp) {
            logStampSeq++
            "volo-$stamp-$logStampSeq.csv"
        } else {
            lastLogStamp = stamp
            logStampSeq = 0
            "volo-$stamp.csv"
        }
        val file = File(dir, name)
        val cutoff = System.currentTimeMillis() - PREBUFFER_MAX_AGE_MS
        val pre = prebuffer.filter { it.first >= cutoff }.map { it.second }
        prebuffer.clear()
        loggingActive = true
        logFile = file
        logRows = pre.size
        publish(_state.value)
        io.execute {
            try {
                dir.mkdirs()
                val w = BufferedWriter(FileWriter(file, false))
                w.write(CSV_HEADER); w.newLine()
                // The minutes before pressing the button (or before take-off) are in memory: keep them
                for (r in pre) { w.write(r); w.newLine() }
                w.flush()
                ioWriter = w
                Log.i(TAG, "Logging to $file (${pre.size} prebuffered rows)")
            } catch (e: Exception) {
                Log.e(TAG, "Cannot open $file: $e")
                ioWriter = null
                synchronized(this@FlightMonitor) {
                    if (logFile == file) {
                        loggingActive = false
                        logFile = null
                        publish(_state.value)
                    }
                }
            }
        }
    }

    private fun closeLog() {
        if (!loggingActive) return
        loggingActive = false
        io.execute {
            try { ioWriter?.flush(); ioWriter?.close() } catch (e: Exception) { Log.w(TAG, "close: $e") }
            ioWriter = null
        }
        publish(_state.value)
    }

    private fun writeRow(epochMs: Long, s: State) {
        val row = buildString {
            append(epochMs).append(',')
            append(iso(epochMs)).append(',')
            append(if (s.hasFix) 1 else 0).append(',')
            append(s.latitude?.let { "%.7f".format(Locale.US, it) } ?: "").append(',')
            append(s.longitude?.let { "%.7f".format(Locale.US, it) } ?: "").append(',')
            append(f1(s.altitudeM?.toFloat())).append(',')
            append(f1(s.hAccM)).append(',')
            append(f1(s.vAccM)).append(',')
            append(f1(s.speedKmh)).append(',')
            append(f1(s.bearingDeg)).append(',')
            append(s.satsInView).append(',').append(s.satsUsed).append(',')
            append(s.l1.inView).append(',').append(s.l1.used).append(',').append(f1(s.l1.cn0Top4)).append(',')
            append(s.l5.inView).append(',').append(s.l5.used).append(',').append(f1(s.l5.cn0Top4)).append(',')
            append(f2(s.l1.agcDb)).append(',').append(f2(s.l5.agcDb)).append(',')
            append(f2(s.l1.agcDeltaDb)).append(',').append(f2(s.l5.agcDeltaDb)).append(',')
            append(f1(s.cn0MaxByGnss["G"])).append(',')
            append(f1(s.cn0MaxByGnss["E"])).append(',')
            append(f1(s.cn0MaxByGnss["R"])).append(',')
            append(f1(s.cn0MaxByGnss["C"])).append(',')
            append(s.alert.level).append(',')
            append(csvQuote(s.alert.text)).append(',')
            val e = s.estimate
            append(if (e != null) 1 else 0).append(',')
            append(e?.let { "%.6f".format(Locale.US, it.lat) } ?: "").append(',')
            append(e?.let { "%.6f".format(Locale.US, it.lon) } ?: "").append(',')
            append(e?.let { it.accuracyM.roundToInt().toString() } ?: "").append(',')
            append(if (s.dropActive) 1 else 0).append(',').append(f1(s.dropDb)).append(',')
            append(f1(s.headingDeg)).append(',')
            append(s.windowSide?.leftCount?.toString() ?: "").append(',')
            append(s.windowSide?.rightCount?.toString() ?: "").append(',')
            append(s.flight.phase.name).append(',')
            append(s.gnssVsFpm?.roundToInt()?.toString() ?: "").append(',')
            append(f2(s.pressureHpa)).append(',')
            append(s.cabinAltFt?.roundToInt()?.toString() ?: "").append(',')
            append(s.cabinVsFpm?.roundToInt()?.toString() ?: "").append(',')
            append(f2(s.deltaPsi)).append(',')
            append(s.spoof.score).append(',').append(s.spoof.level).append(',')
            append(csvQuote(s.spoof.clueList)).append(',')
            append(s.spoof.osnma?.main ?: "").append(',')
            append(s.spoof.osnma?.authenticatedSats?.toString() ?: "").append(',')
            append(s.spoof.osnma?.failedSats?.toString() ?: "").append(',')
            append(s.spoof.gnssTimeOffsetS?.let { "%.2f".format(Locale.US, it) } ?: "").append(',')
            append(csvQuote(s.overflight?.country ?: "")).append(',')
            append(csvQuote(s.overflight?.sea ?: "")).append(',')
            append(csvQuote(s.overflight?.city ?: "")).append(',')
            append(s.overflight?.cityDistanceKm?.let { "%.1f".format(Locale.US, it) } ?: "")
        }
        if (!loggingActive) {
            prebuffer.addLast(epochMs to row)
            val cutoff = epochMs - PREBUFFER_MAX_AGE_MS
            while (prebuffer.size > PREBUFFER_ROWS || (prebuffer.isNotEmpty() && prebuffer.first().first < cutoff)) {
                prebuffer.removeFirst()
            }
            return
        }
        logRows++
        val flush = logRows % 10 == 0
        io.execute {
            val w = ioWriter ?: return@execute
            try {
                w.write(row); w.newLine()
                if (flush) w.flush()
            } catch (e: Exception) {
                Log.w(TAG, "write: $e")
            }
        }
    }

    private fun csvQuote(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

    // ---- helpers ----

    fun ageWords(s: Int): String = when {
        s < 120 -> "$s s"
        else -> "${s / 60} min"
    }

    fun roundAcc(m: Float): String = when {
        m < 1000f -> "${(m / 10f).roundToInt() * 10} m"
        else -> "%.1f km".format(Locale.ITALY, m / 1000f)
    }

    /** Upper L-band (L1/E1/B1/G1, ~1560-1610 MHz) vs lower L-band (L5/E5a/E5b/B2, ~1164-1215 MHz) */
    fun bandOf(carrierHz: Double): Band? {
        val mhz = carrierHz / 1e6
        return when {
            mhz in 1550.0..1620.0 -> Band.L1
            mhz in 1160.0..1220.0 -> Band.L5
            else -> null
        }
    }

    private fun bandOf(s: SatelliteStatus): Band? =
        if (s.hasCarrierFrequency) bandOf(s.carrierFrequencyHz) else Band.L1

    private fun top4(list: List<SatelliteStatus>): Float {
        val best = list.map { it.cn0DbHz }.filter { it > 0f }.sortedDescending().take(4)
        return if (best.isEmpty()) 0f else best.average().toFloat()
    }

    private fun median(v: List<Float>): Float {
        val s = v.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2f
    }

    private fun f1(v: Float?) = v?.let { "%.1f".format(Locale.US, it) } ?: ""
    private fun f2(v: Float?) = v?.let { "%.2f".format(Locale.US, it) } ?: ""

    private val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = java.util.TimeZone.getTimeZone("UTC")
    }

    private fun iso(epochMs: Long) = isoFormat.format(Date(epochMs))

    private fun prefsName(context: Context) = context.packageName + "_flight"
}
