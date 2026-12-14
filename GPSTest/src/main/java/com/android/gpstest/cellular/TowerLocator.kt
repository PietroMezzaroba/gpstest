package com.android.gpstest.cellular

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Resolves cell tower coordinates via BeaconDB (open, keyless) with LTE sister-sector fallback
 * and persistent JSON caching.
 */
class TowerLocator(context: Context) {

    companion object {
        private const val TAG = "TowerLocator"
        private const val ENDPOINT = "https://api.beacondb.net/v1/geolocate"
        private const val MISS_RETRY_MS = 10 * 60_000L
        private const val MAX_CACHED_TOWERS = 250
    }

    private val cacheFile = File(context.filesDir, "cellular_towers_cache.json")
    private val cache = ConcurrentHashMap<String, TowerLocation>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val missedAt = ConcurrentHashMap<String, Long>()
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GPSTest-BeaconDB").apply { isDaemon = true }
    }

    init {
        loadCache()
    }

    fun getCached(cellKey: String): TowerLocation? = cache[cellKey]

    fun allCached(): List<TowerLocation> =
        cache.values.sortedByDescending { it.lastSeenMs }

    fun lookupAsync(cell: CellEntry, onResolved: (TowerLocation) -> Unit) {
        val mcc = cell.mcc?.toIntOrNull() ?: return
        val mnc = cell.mnc?.toIntOrNull() ?: return
        val tac = cell.tac ?: return
        val cid = cell.cellId ?: return
        if (tac <= 0 || cid <= 0L) return

        val existing = cache[cell.key]
        if (existing != null) {
            cache[cell.key] = existing.copy(
                band = cell.band ?: existing.band,
                operatorName = cell.operatorName.ifBlank { existing.operatorName },
                lastSeenMs = System.currentTimeMillis(),
            )
            return
        }

        val lastMiss = missedAt[cell.key]
        val now = System.currentTimeMillis()
        if (lastMiss != null && now - lastMiss < MISS_RETRY_MS) return
        if (!inFlight.add(cell.key)) return

        val radio = when (cell.tech) {
            CellTech.NR_SA, CellTech.NR_NSA -> "nr"
            CellTech.LTE, CellTech.LTE_CA -> "lte"
            CellTech.WCDMA -> "wcdma"
            CellTech.GSM -> "gsm"
            CellTech.UNKNOWN -> {
                inFlight.remove(cell.key)
                return
            }
        }

        executor.execute {
            try {
                var loc = queryBeaconDb(cell.key, radio, mcc, mnc, tac, cid, cell.band, cell.operatorName)
                if (loc == null && radio == "lte" && cell.nodeId != null && cell.sectorId != null) {
                    val baseCi = cell.nodeId shl 8
                    val s = cell.sectorId
                    val candidates = linkedSetOf(
                        s - 1, s + 1, s - 2, s + 2, s - 3, s + 3,
                        1, 2, 3, 11, 12, 13, 21, 22, 23, 31, 32, 33, 61, 62, 63,
                    ).filter { it in 0..255 && it != s }
                    for (candSector in candidates) {
                        val candCi = baseCi or candSector.toLong()
                        loc = queryBeaconDb(cell.key, radio, mcc, mnc, tac, candCi, cell.band, cell.operatorName)
                        if (loc != null) break
                    }
                }
                if (loc != null) {
                    cache[cell.key] = loc
                    saveCache()
                    onResolved(loc)
                } else {
                    missedAt[cell.key] = System.currentTimeMillis()
                }
            } catch (e: Exception) {
                Log.w(TAG, "BeaconDB lookup failed for ${cell.key}: ${e.message}")
                missedAt[cell.key] = System.currentTimeMillis()
            } finally {
                inFlight.remove(cell.key)
            }
        }
    }

    private fun queryBeaconDb(
        cellKey: String,
        radio: String,
        mcc: Int,
        mnc: Int,
        tac: Int,
        cid: Long,
        band: String?,
        operatorName: String,
    ): TowerLocation? {
        val towerObj = JSONObject().apply {
            put("radioType", radio)
            put("mobileCountryCode", mcc)
            put("mobileNetworkCode", mnc)
            put("locationAreaCode", tac)
            put("cellId", cid)
        }
        val body = JSONObject().apply {
            put("cellTowers", JSONArray().put(towerObj))
            put("considerIp", false)
        }

        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 6000
            readTimeout = 6000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("User-Agent", "GPSTest-Volo/1.0")
        }

        try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val respText = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(respText)
            val loc = json.optJSONObject("location") ?: return null
            val lat = loc.optDouble("lat", Double.NaN)
            val lon = loc.optDouble("lng", Double.NaN)
            val acc = json.optDouble("accuracy", 1500.0).toInt().coerceAtLeast(50)
            if (lat.isNaN() || lon.isNaN()) return null

            return TowerLocation(
                cellKey = cellKey,
                mcc = mcc,
                mnc = mnc,
                tac = tac,
                cellId = cid,
                radio = radio,
                lat = lat,
                lon = lon,
                accuracyM = acc,
                band = band,
                operatorName = operatorName.ifBlank { "$mcc-$mnc" },
                lastSeenMs = System.currentTimeMillis(),
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun loadCache() {
        try {
            if (!cacheFile.exists()) return
            val arr = JSONArray(cacheFile.readText(Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.optString("cellKey", "")
                if (key.isBlank()) continue
                cache[key] = TowerLocation(
                    cellKey = key,
                    mcc = o.optInt("mcc"),
                    mnc = o.optInt("mnc"),
                    tac = o.optInt("tac"),
                    cellId = o.optLong("cellId"),
                    radio = o.optString("radio", "lte"),
                    lat = o.optDouble("lat"),
                    lon = o.optDouble("lon"),
                    accuracyM = o.optInt("accuracyM", 1000),
                    band = o.optString("band", "").ifBlank { null },
                    operatorName = o.optString("operatorName", ""),
                    lastSeenMs = o.optLong("lastSeenMs", 0L),
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load tower cache: ${e.message}")
        }
    }

    private fun saveCache() {
        try {
            val items = cache.values.sortedByDescending { it.lastSeenMs }.take(MAX_CACHED_TOWERS)
            val arr = JSONArray()
            for (t in items) {
                arr.put(JSONObject().apply {
                    put("cellKey", t.cellKey)
                    put("mcc", t.mcc)
                    put("mnc", t.mnc)
                    put("tac", t.tac)
                    put("cellId", t.cellId)
                    put("radio", t.radio)
                    put("lat", t.lat)
                    put("lon", t.lon)
                    put("accuracyM", t.accuracyM)
                    put("band", t.band ?: "")
                    put("operatorName", t.operatorName)
                    put("lastSeenMs", t.lastSeenMs)
                })
            }
            cacheFile.writeText(arr.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save tower cache: ${e.message}")
        }
    }
}
