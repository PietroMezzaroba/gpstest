package com.android.gpstest.cellular

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

class CellLogger(private val context: Context) {

    companion object {
        private const val HEADER =
            "epoch_ms,iso_utc,operator,tech,mcc,mnc,tac,cell_id,enb_gnb,sector,pci,band," +
                "freq_mhz,bw_khz,rsrp_dbm,rsrq_db,sinr_db,cqi,ta,ta_dist_m,neighbors," +
                "user_lat,user_lon,speed_kmh,tower_lat,tower_lon,tower_dist_m,tower_bearing," +
                "threat_score,threat_level,threat_summary\n"
    }

    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GPSTest-CellCsvIo").apply { isDaemon = true }
    }

    private val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    private val fileFmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    @Volatile var isLogging: Boolean = false
        private set
    @Volatile var currentFile: File? = null
        private set
    @Volatile var rowCount: Int = 0
        private set

    private var writer: BufferedWriter? = null

    fun logDirectory(): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "rete")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun start(): File {
        stop()
        val file = File(logDirectory(), "rete-${fileFmt.format(Date())}.csv")
        currentFile = file
        rowCount = 0
        isLogging = true
        ioExecutor.execute {
            try {
                writer = BufferedWriter(FileWriter(file, true)).apply {
                    write(HEADER)
                    flush()
                }
            } catch (_: Exception) {
                isLogging = false
            }
        }
        return file
    }

    fun append(state: CellRadarState) {
        if (!isLogging) return
        val s = state.serving ?: return
        val now = System.currentTimeMillis()
        val iso = synchronized(isoFmt) { isoFmt.format(Date(now)) }
        val line = buildString {
            append(now).append(',')
            append(iso).append(',')
            append(csvEscape(state.operatorName)).append(',')
            append(state.displayTech.shortLabel).append(',')
            append(s.mcc ?: "").append(',')
            append(s.mnc ?: "").append(',')
            append(s.tac ?: "").append(',')
            append(s.cellId ?: "").append(',')
            append(s.nodeId ?: "").append(',')
            append(s.sectorId ?: "").append(',')
            append(s.pci ?: "").append(',')
            append(s.band ?: "").append(',')
            append(s.freqMhz?.let { String.format(Locale.US, "%.1f", it) } ?: "").append(',')
            append(s.bandwidthKhz ?: "").append(',')
            append(s.rsrpDbm ?: "").append(',')
            append(s.rsrqDb ?: "").append(',')
            append(s.sinrDb ?: "").append(',')
            append(s.cqi ?: "").append(',')
            append(s.timingAdvance ?: "").append(',')
            append(s.taDistanceM ?: "").append(',')
            append(state.neighbors.size).append(',')
            append(state.userLat?.let { String.format(Locale.US, "%.6f", it) } ?: "").append(',')
            append(state.userLon?.let { String.format(Locale.US, "%.6f", it) } ?: "").append(',')
            append(state.userSpeedKmh?.let { String.format(Locale.US, "%.1f", it) } ?: "").append(',')
            append(state.servingTower?.lat?.let { String.format(Locale.US, "%.6f", it) } ?: "").append(',')
            append(state.servingTower?.lon?.let { String.format(Locale.US, "%.6f", it) } ?: "").append(',')
            append(state.towerDistanceM ?: "").append(',')
            append(state.towerBearingDeg ?: "").append(',')
            append(state.threatScore).append(',')
            append(state.threatLevel).append(',')
            append(csvEscape(state.threatSummary)).append('\n')
        }
        rowCount++
        ioExecutor.execute {
            try {
                writer?.write(line)
                if (rowCount % 5 == 0) writer?.flush()
            } catch (_: Exception) {
            }
        }
    }

    fun stop() {
        isLogging = false
        ioExecutor.execute {
            try {
                writer?.flush()
                writer?.close()
            } catch (_: Exception) {
            } finally {
                writer = null
            }
        }
    }

    fun latestCsvFile(): File? {
        currentFile?.takeIf { it.exists() && it.length() > 0 }?.let { return it }
        return logDirectory()
            .listFiles { f -> f.isFile && f.name.endsWith(".csv") }
            ?.maxByOrNull { it.lastModified() }
    }

    fun shareLatestCsv(): Boolean {
        val file = latestCsvFile() ?: return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Rete 4G/5G: ${file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Condividi ${file.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        return true
    }

    private fun csvEscape(value: String): String = "\"${value.replace("\"", "\"\"")}\""
}
