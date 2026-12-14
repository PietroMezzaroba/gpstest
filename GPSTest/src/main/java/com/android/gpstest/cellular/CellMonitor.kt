package com.android.gpstest.cellular

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthWcdma
import android.telephony.PhysicalChannelConfig
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/**
 * Singleton 4G/5G cellular monitor active only while the Cellular screen is open or logging CSV.
 */
object CellMonitor {

    private const val TAG = "CellMonitor"
    private const val POLL_INTERVAL_MS = 2000L
    private const val MAX_HISTORY = 180
    private const val MAX_TRAIL = 1200
    private const val MAX_EVENTS = 80

    private var appContext: Context? = null
    private var telephony: TelephonyManager? = null
    private var locationManager: LocationManager? = null
    private var towerLocator: TowerLocator? = null
    private var logger: CellLogger? = null
    private val imsiDetector = ImsiDetector()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val callbackExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GPSTest-CellCb").apply { isDaemon = true }
    }

    private val _state = MutableStateFlow(CellRadarState())
    val state: StateFlow<CellRadarState> = _state.asStateFlow()

    private val history = ArrayDeque<SignalPoint>(MAX_HISTORY)
    private val trail = ArrayDeque<TrailPoint>(MAX_TRAIL)
    private val events = ArrayDeque<SecurityEvent>(MAX_EVENTS)

    @Volatile private var running = false
    @Volatile private var lastDisplayInfo: TelephonyDisplayInfo? = null
    @Volatile private var lastServiceState: ServiceState? = null
    @Volatile private var lastSignalStrength: SignalStrength? = null
    @Volatile private var lastPhysicalChannels: List<PhysicalChannelConfig> = emptyList()
    @Volatile private var lastLocation: Location? = null
    @Volatile private var lastRawCellInfo: List<CellInfo> = emptyList()
    private var telephonyCallback: Any? = null

    private val locationListener = LocationListener { loc ->
        lastLocation = loc
        recomputeState(appendTrail = true)
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            requestFreshCellInfo()
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private fun ensureInit(context: Context) {
        if (appContext != null) return
        val app = context.applicationContext
        appContext = app
        telephony = app.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        locationManager = app.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        towerLocator = TowerLocator(app)
        logger = CellLogger(app)
        _state.value = _state.value.copy(knownTowers = towerLocator?.allCached() ?: emptyList())
    }

    fun hasRequiredPermissions(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        return fine && phone
    }

    fun isLogging(): Boolean = logger?.isLogging == true

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        ensureInit(context)
        if (!hasRequiredPermissions(context)) {
            _state.value = _state.value.copy(hasPermissions = false, running = false)
            return
        }
        if (running) return
        running = true
        _state.value = _state.value.copy(hasPermissions = true, running = true)

        if (Build.VERSION.SDK_INT >= 31) {
            registerModernCallback()
        }

        try {
            val lm = locationManager
            if (lm != null) {
                lastLocation = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 2f, locationListener, Looper.getMainLooper())
                }
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5000L, 10f, locationListener, Looper.getMainLooper())
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Location request failed: ${e.message}")
        }

        mainHandler.post(pollRunnable)
    }

    fun stopIfNotLogging() {
        if (isLogging()) return
        stop()
    }

    fun stop() {
        running = false
        mainHandler.removeCallbacks(pollRunnable)
        if (Build.VERSION.SDK_INT >= 31) {
            unregisterModernCallback()
        }
        try {
            locationManager?.removeUpdates(locationListener)
        } catch (_: Exception) {
        }
        _state.value = _state.value.copy(running = false)
    }

    fun toggleLogging(context: Context) {
        ensureInit(context)
        val lg = logger ?: return
        if (lg.isLogging) lg.stop() else lg.start()
        _state.value = _state.value.copy(
            logging = lg.isLogging,
            logRows = lg.rowCount,
            logFileName = lg.currentFile?.name,
        )
    }

    fun shareLatestCsv(context: Context): Boolean {
        ensureInit(context)
        return logger?.shareLatestCsv() == true
    }

    fun clearTrail() {
        synchronized(trail) { trail.clear() }
        _state.value = _state.value.copy(coverageTrail = emptyList())
    }

    fun resetSecurityStats() {
        imsiDetector.reset()
        synchronized(events) { events.clear() }
        recomputeState(appendTrail = false)
    }

    @RequiresApi(31)
    @SuppressLint("MissingPermission")
    private fun registerModernCallback() {
        val tm = telephony ?: return
        val cb = object : TelephonyCallback(),
            TelephonyCallback.CellInfoListener,
            TelephonyCallback.SignalStrengthsListener,
            TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.ServiceStateListener,
            TelephonyCallback.PhysicalChannelConfigListener {

            override fun onCellInfoChanged(cellInfo: MutableList<CellInfo>) {
                lastRawCellInfo = cellInfo.toList()
                recomputeState(appendTrail = false)
            }

            override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                lastSignalStrength = signalStrength
                recomputeState(appendTrail = false)
            }

            override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                lastDisplayInfo = telephonyDisplayInfo
                recomputeState(appendTrail = false)
            }

            override fun onServiceStateChanged(serviceState: ServiceState) {
                lastServiceState = serviceState
                recomputeState(appendTrail = false)
            }

            override fun onPhysicalChannelConfigChanged(configs: MutableList<PhysicalChannelConfig>) {
                lastPhysicalChannels = configs.toList()
                recomputeState(appendTrail = false)
            }
        }
        telephonyCallback = cb
        try {
            tm.registerTelephonyCallback(callbackExecutor, cb)
        } catch (e: Exception) {
            Log.w(TAG, "registerTelephonyCallback failed: ${e.message}")
        }
    }

    @RequiresApi(31)
    private fun unregisterModernCallback() {
        val cb = telephonyCallback as? TelephonyCallback ?: return
        try {
            telephony?.unregisterTelephonyCallback(cb)
        } catch (_: Exception) {
        }
        telephonyCallback = null
    }

    @SuppressLint("MissingPermission")
    private fun requestFreshCellInfo() {
        val ctx = appContext ?: return
        val tm = telephony ?: return
        if (!hasRequiredPermissions(ctx)) return
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                tm.requestCellInfoUpdate(callbackExecutor, object : TelephonyManager.CellInfoCallback() {
                    override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                        lastRawCellInfo = cellInfo.toList()
                        recomputeState(appendTrail = true)
                    }

                    override fun onError(errorCode: Int, detail: Throwable?) {
                        try {
                            lastRawCellInfo = tm.allCellInfo?.toList() ?: emptyList()
                            recomputeState(appendTrail = false)
                        } catch (_: Exception) {
                        }
                    }
                })
            } catch (e: Exception) {
                Log.w(TAG, "requestCellInfoUpdate error: ${e.message}")
            }
        } else {
            try {
                lastRawCellInfo = tm.allCellInfo?.toList() ?: emptyList()
                recomputeState(appendTrail = true)
            } catch (_: Exception) {
            }
        }
    }

    @Synchronized
    private fun recomputeState(appendTrail: Boolean) {
        val now = System.currentTimeMillis()
        val parsed = lastRawCellInfo.mapNotNull { parseCellInfo(it) }

        val registered = parsed.filter { it.registered }
        val servingBase = if (Build.VERSION.SDK_INT >= 28) {
            registered.firstOrNull { it.connectionStatus == CellInfo.CONNECTION_PRIMARY_SERVING }
                ?: registered.firstOrNull()
        } else {
            registered.firstOrNull()
        }
        val secondaryNr = registered.firstOrNull {
            it != servingBase && (it.tech == CellTech.NR_SA || it.tech == CellTech.NR_NSA)
        } ?: parsed.firstOrNull {
            !it.registered && (it.tech == CellTech.NR_SA || it.tech == CellTech.NR_NSA) && it.rsrpDbm != null
        }

        val serving = servingBase?.let { enrichWithSignalStrength(it) }
        val neighbors = parsed
            .filter { it != servingBase && it != secondaryNr }
            .sortedByDescending { it.rsrpDbm ?: -150 }

        val displayTech = resolveDisplayTech(serving, secondaryNr)
        val channels = parsePhysicalChannels(serving)
        val opName = serving?.operatorName?.takeIf { it.isNotBlank() }
            ?: lastServiceState?.operatorAlphaLong?.takeIf { it.isNotBlank() }
            ?: telephony?.networkOperatorName?.takeIf { it.isNotBlank() }
            ?: "—"

        val isRoaming = lastServiceState?.roaming ?: false
        val ssStr = lastServiceState?.toString() ?: ""
        val nrAvail = ssStr.contains("isNrAvailable = true")
        val endcAvail = ssStr.contains("isEnDcAvailable = true") || (serving?.isEndcAvailable == true)

        val locator = towerLocator
        if (serving != null && locator != null) {
            locator.lookupAsync(serving) { recomputeState(appendTrail = false) }
        }
        val servingTower = serving?.let { locator?.getCached(it.key) }

        val loc = lastLocation
        val userLat = loc?.latitude
        val userLon = loc?.longitude
        val userAcc = loc?.accuracy
        val userSpeedKmh = loc?.takeIf { it.hasSpeed() }?.speed?.times(3.6f)

        val towerDistM = if (userLat != null && userLon != null && servingTower != null) {
            BandTables.haversineMeters(userLat, userLon, servingTower.lat, servingTower.lon)
        } else null
        val towerBearing = if (userLat != null && userLon != null && servingTower != null) {
            BandTables.bearingDeg(userLat, userLon, servingTower.lat, servingTower.lon)
        } else null

        val rsrp = serving?.rsrpDbm
        if (rsrp != null && (history.isEmpty() || now - history.last().epochMs >= 1800L)) {
            if (history.size >= MAX_HISTORY) history.removeFirst()
            history.addLast(SignalPoint(now, rsrp, serving.sinrDb, displayTech))
        }

        if (appendTrail && userLat != null && userLon != null && rsrp != null && (userAcc ?: 999f) < 60f) {
            synchronized(trail) {
                val lastPt = trail.lastOrNull()
                val moved = lastPt == null ||
                    BandTables.haversineMeters(lastPt.lat, lastPt.lon, userLat, userLon) >= 12
                if (moved) {
                    if (trail.size >= MAX_TRAIL) trail.removeFirst()
                    trail.addLast(TrailPoint(userLat, userLon, rsrp, displayTech, serving?.band, now))
                }
            }
        }

        val assessment = imsiDetector.evaluate(
            nowMs = now,
            serving = serving,
            displayTech = displayTech,
            neighbors = neighbors,
            userSpeedKmh = userSpeedKmh,
            towerDistanceM = towerDistM,
            isRoaming = isRoaming,
        )
        if (assessment.newEvents.isNotEmpty()) {
            synchronized(events) {
                for (ev in assessment.newEvents) {
                    events.addFirst(ev)
                    while (events.size > MAX_EVENTS) events.removeLast()
                }
            }
        }

        val lg = logger
        val newState = CellRadarState(
            running = running,
            hasPermissions = true,
            lastUpdateMs = now,
            displayTech = displayTech,
            operatorName = opName,
            isRoaming = isRoaming,
            isNonTerrestrial = false,
            nrAvailable = nrAvail,
            endcAvailable = endcAvail,
            serving = serving,
            secondaryNr = secondaryNr,
            neighbors = neighbors,
            carrierChannels = channels,
            userLat = userLat,
            userLon = userLon,
            userAccM = userAcc,
            userSpeedKmh = userSpeedKmh,
            servingTower = servingTower,
            towerDistanceM = towerDistM,
            towerBearingDeg = towerBearing,
            knownTowers = locator?.allCached() ?: emptyList(),
            signalHistory = history.toList(),
            coverageTrail = synchronized(trail) { trail.toList() },
            threatScore = assessment.score,
            threatLevel = assessment.level,
            threatSummary = assessment.summary,
            securityChecks = assessment.checks,
            events = synchronized(events) { events.toList() },
            logging = lg?.isLogging == true,
            logRows = lg?.rowCount ?: 0,
            logFileName = lg?.currentFile?.name,
            uniqueCellsSeen = assessment.uniqueCells,
            uniqueTacsSeen = assessment.uniqueTacs,
            handoverCount = assessment.handoverCount,
        )
        _state.value = newState
        if (appendTrail && lg?.isLogging == true) {
            lg.append(newState)
            _state.value = _state.value.copy(logRows = lg.rowCount)
        }
    }

    private fun resolveDisplayTech(serving: CellEntry?, secondaryNr: CellEntry?): CellTech {
        if (Build.VERSION.SDK_INT >= 30) {
            val disp = lastDisplayInfo
            if (disp != null) {
                when (disp.overrideNetworkType) {
                    TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA -> return CellTech.NR_NSA
                    TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> {
                        return if (serving?.tech == CellTech.NR_SA) CellTech.NR_SA else CellTech.NR_NSA
                    }
                    TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_CA,
                    TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_LTE_ADVANCED_PRO -> return CellTech.LTE_CA
                }
            }
        }
        if (serving?.tech == CellTech.NR_SA) return CellTech.NR_SA
        if (serving?.tech == CellTech.LTE && secondaryNr != null) return CellTech.NR_NSA
        if (serving?.tech == CellTech.LTE && lastPhysicalChannels.size > 1) return CellTech.LTE_CA
        return serving?.tech ?: CellTech.UNKNOWN
    }

    private fun enrichWithSignalStrength(cell: CellEntry): CellEntry {
        val ss = lastSignalStrength ?: return cell
        if (Build.VERSION.SDK_INT >= 29 && (cell.tech == CellTech.LTE || cell.tech == CellTech.LTE_CA)) {
            val lte = ss.getCellSignalStrengths(CellSignalStrengthLte::class.java).firstOrNull()
            if (lte != null) {
                val ta = cell.timingAdvance ?: cleanInt(lte.timingAdvance)
                val taPair = BandTables.taToDistance(cell.tech, ta)
                return cell.copy(
                    rsrpDbm = cell.rsrpDbm ?: cleanDbm(lte.rsrp),
                    rsrqDb = cell.rsrqDb ?: cleanInt(lte.rsrq),
                    sinrDb = cell.sinrDb ?: cleanInt(lte.rssnr),
                    cqi = cell.cqi ?: cleanInt(lte.cqi),
                    timingAdvance = ta,
                    taDistanceM = taPair?.first ?: cell.taDistanceM,
                    taUncertaintyM = taPair?.second ?: cell.taUncertaintyM,
                )
            }
        }
        return cell
    }

    private fun parsePhysicalChannels(serving: CellEntry?): List<CarrierChannel> {
        val out = mutableListOf<CarrierChannel>()
        if (Build.VERSION.SDK_INT >= 31) {
            for (cfg in lastPhysicalChannels) {
                val tech = when (cfg.networkType) {
                    TelephonyManager.NETWORK_TYPE_NR -> CellTech.NR_SA
                    TelephonyManager.NETWORK_TYPE_LTE -> CellTech.LTE
                    else -> CellTech.UNKNOWN
                }
                val bw = cleanInt(cfg.cellBandwidthDownlinkKhz)
                val freq = cleanInt(cfg.downlinkFrequencyKhz)?.let { it / 1000.0 }
                val pci = cleanInt(cfg.physicalCellId)
                val band = if (tech == CellTech.NR_SA) {
                    BandTables.nrFromArfcn(cleanInt(cfg.downlinkChannelNumber))?.band
                        ?: BandTables.nrBandFromFreq(freq)
                } else {
                    BandTables.lteFromEarfcn(cleanInt(cfg.downlinkChannelNumber))?.band
                }
                out += CarrierChannel(
                    tech = tech,
                    band = band,
                    freqMhz = freq,
                    bandwidthKhz = bw,
                    pci = pci,
                    isPrimary = cfg.connectionStatus == CellInfo.CONNECTION_PRIMARY_SERVING,
                )
            }
        }
        if (out.isEmpty() && serving != null) {
            out += CarrierChannel(serving.tech, serving.band, serving.freqMhz, serving.bandwidthKhz, serving.pci, true)
        }
        return out
    }

    private fun parseCellInfo(info: CellInfo): CellEntry? {
        return when {
            info is CellInfoLte -> parseLte(info)
            Build.VERSION.SDK_INT >= 29 && info is CellInfoNr -> parseNr(info)
            info is CellInfoWcdma -> parseWcdma(info)
            info is CellInfoGsm -> parseGsm(info)
            else -> null
        }
    }

    private fun parseLte(info: CellInfoLte): CellEntry {
        val id: CellIdentityLte = info.cellIdentity
        val sig: CellSignalStrengthLte = info.cellSignalStrength
        val ci = cleanInt(id.ci)?.toLong()
        val pci = cleanInt(id.pci)
        val tac = cleanInt(id.tac)
        val earfcn = cleanInt(id.earfcn)
        val bw = if (Build.VERSION.SDK_INT >= 28) cleanInt(id.bandwidth) else null
        val bandInfo = BandTables.lteFromEarfcn(earfcn)
        val reportedBand = if (Build.VERSION.SDK_INT >= 30) id.bands.firstOrNull()?.let { "B$it" } else null
        val band = reportedBand ?: bandInfo?.band
        val freq = bandInfo?.freqMhz
        val ta = if (info.isRegistered) cleanInt(sig.timingAdvance) else null
        val taPair = BandTables.taToDistance(CellTech.LTE, ta)
        val mcc = if (Build.VERSION.SDK_INT >= 28) id.mccString else null
        val mnc = if (Build.VERSION.SDK_INT >= 28) id.mncString else null
        val connStatus = if (Build.VERSION.SDK_INT >= 28) info.cellConnectionStatus else 0
        val op = if (Build.VERSION.SDK_INT >= 28) {
            id.operatorAlphaLong?.toString()?.ifBlank { null } ?: id.operatorAlphaShort?.toString() ?: ""
        } else ""
        val key = "LTE:${mcc ?: "?"}-${mnc ?: "?"}:${tac ?: "?"}:${ci ?: "p$pci"}:${earfcn ?: "?"}"

        return CellEntry(
            key = key,
            tech = CellTech.LTE,
            registered = info.isRegistered,
            connectionStatus = connStatus,
            operatorName = op,
            mcc = mcc,
            mnc = mnc,
            cellId = ci,
            nodeId = ci?.shr(8),
            sectorId = ci?.and(0xFF)?.toInt(),
            pci = pci,
            tac = tac,
            arfcn = earfcn,
            band = band,
            freqMhz = freq,
            bandwidthKhz = bw,
            rsrpDbm = if (Build.VERSION.SDK_INT >= 26) cleanDbm(sig.rsrp) else cleanDbm(sig.dbm),
            rsrqDb = if (Build.VERSION.SDK_INT >= 26) cleanInt(sig.rsrq) else null,
            sinrDb = if (Build.VERSION.SDK_INT >= 26) cleanInt(sig.rssnr) else null,
            cqi = if (Build.VERSION.SDK_INT >= 26) cleanInt(sig.cqi) else null,
            timingAdvance = ta,
            taDistanceM = taPair?.first,
            taUncertaintyM = taPair?.second,
            level = sig.level,
        )
    }

    @RequiresApi(29)
    private fun parseNr(info: CellInfoNr): CellEntry {
        val id = info.cellIdentity as CellIdentityNr
        val sig = info.cellSignalStrength as CellSignalStrengthNr
        val nci = cleanLong(id.nci)
        val pci = cleanInt(id.pci)
        val tac = cleanInt(id.tac)
        val nrarfcn = cleanInt(id.nrarfcn)
        val bands = if (Build.VERSION.SDK_INT >= 30) id.bands else null
        val bandInfo = BandTables.nrFromArfcn(nrarfcn, bands)
        val taUs = if (info.isRegistered && Build.VERSION.SDK_INT >= 34) cleanInt(sig.timingAdvanceMicros) else null
        val taPair = BandTables.taToDistance(CellTech.NR_SA, taUs)
        val mcc = id.mccString
        val mnc = id.mncString
        val key = "NR:${mcc ?: "?"}-${mnc ?: "?"}:${tac ?: "?"}:${nci ?: "p$pci"}:${nrarfcn ?: "?"}"

        return CellEntry(
            key = key,
            tech = if (info.isRegistered) CellTech.NR_SA else CellTech.NR_NSA,
            registered = info.isRegistered,
            connectionStatus = info.cellConnectionStatus,
            operatorName = id.operatorAlphaLong?.toString()?.ifBlank { null }
                ?: id.operatorAlphaShort?.toString() ?: "",
            mcc = mcc,
            mnc = mnc,
            cellId = nci,
            nodeId = nci?.shr(14),
            sectorId = nci?.and(0x3FFF)?.toInt(),
            pci = pci,
            tac = tac,
            arfcn = nrarfcn,
            band = bandInfo?.band,
            freqMhz = bandInfo?.freqMhz,
            bandwidthKhz = null,
            rsrpDbm = cleanDbm(sig.ssRsrp) ?: cleanDbm(sig.csiRsrp),
            rsrqDb = cleanInt(sig.ssRsrq) ?: cleanInt(sig.csiRsrq),
            sinrDb = cleanInt(sig.ssSinr) ?: cleanInt(sig.csiSinr),
            cqi = null,
            timingAdvance = taUs,
            taDistanceM = taPair?.first,
            taUncertaintyM = taPair?.second,
            level = sig.level,
        )
    }

    private fun parseWcdma(info: CellInfoWcdma): CellEntry {
        val id: CellIdentityWcdma = info.cellIdentity
        val sig: CellSignalStrengthWcdma = info.cellSignalStrength
        val cid = cleanInt(id.cid)?.toLong()
        val psc = cleanInt(id.psc)
        val lac = cleanInt(id.lac)
        val uarfcn = cleanInt(id.uarfcn)
        val mcc = if (Build.VERSION.SDK_INT >= 28) id.mccString else null
        val mnc = if (Build.VERSION.SDK_INT >= 28) id.mncString else null
        val op = if (Build.VERSION.SDK_INT >= 28) id.operatorAlphaLong?.toString() ?: "" else ""
        val key = "3G:${mcc ?: "?"}-${mnc ?: "?"}:${lac ?: "?"}:${cid ?: "p$psc"}"

        return CellEntry(
            key = key,
            tech = CellTech.WCDMA,
            registered = info.isRegistered,
            connectionStatus = if (Build.VERSION.SDK_INT >= 28) info.cellConnectionStatus else 0,
            operatorName = op,
            mcc = mcc,
            mnc = mnc,
            cellId = cid,
            nodeId = cid?.shr(16),
            sectorId = cid?.and(0xFFFF)?.toInt(),
            pci = psc,
            tac = lac,
            arfcn = uarfcn,
            band = "3G",
            freqMhz = null,
            bandwidthKhz = 5000,
            rsrpDbm = cleanDbm(sig.dbm),
            rsrqDb = if (Build.VERSION.SDK_INT >= 30) cleanInt(sig.ecNo) else null,
            sinrDb = null,
            cqi = null,
            timingAdvance = null,
            taDistanceM = null,
            taUncertaintyM = null,
            level = sig.level,
        )
    }

    private fun parseGsm(info: CellInfoGsm): CellEntry {
        val id: CellIdentityGsm = info.cellIdentity
        val sig: CellSignalStrengthGsm = info.cellSignalStrength
        val cid = cleanInt(id.cid)?.toLong()
        val lac = cleanInt(id.lac)
        val arfcn = cleanInt(id.arfcn)
        val ta = if (info.isRegistered && Build.VERSION.SDK_INT >= 26) cleanInt(sig.timingAdvance) else null
        val taPair = BandTables.taToDistance(CellTech.GSM, ta)
        val mcc = if (Build.VERSION.SDK_INT >= 28) id.mccString else null
        val mnc = if (Build.VERSION.SDK_INT >= 28) id.mncString else null
        val op = if (Build.VERSION.SDK_INT >= 28) id.operatorAlphaLong?.toString() ?: "" else ""
        val key = "2G:${mcc ?: "?"}-${mnc ?: "?"}:${lac ?: "?"}:${cid ?: "a$arfcn"}"

        return CellEntry(
            key = key,
            tech = CellTech.GSM,
            registered = info.isRegistered,
            connectionStatus = if (Build.VERSION.SDK_INT >= 28) info.cellConnectionStatus else 0,
            operatorName = op,
            mcc = mcc,
            mnc = mnc,
            cellId = cid,
            nodeId = cid,
            sectorId = null,
            pci = cleanInt(id.bsic),
            tac = lac,
            arfcn = arfcn,
            band = "2G GSM",
            freqMhz = null,
            bandwidthKhz = 200,
            rsrpDbm = cleanDbm(sig.dbm),
            rsrqDb = null,
            sinrDb = null,
            cqi = null,
            timingAdvance = ta,
            taDistanceM = taPair?.first,
            taUncertaintyM = taPair?.second,
            level = sig.level,
        )
    }

    private fun cleanInt(v: Int): Int? =
        if (v == Int.MAX_VALUE || v == Int.MIN_VALUE) null else v

    private fun cleanLong(v: Long): Long? =
        if (v == Long.MAX_VALUE || v == Long.MIN_VALUE || v < 0L) null else v

    private fun cleanDbm(v: Int): Int? =
        if (v == Int.MAX_VALUE || v < -150 || v > -10) null else v
}
