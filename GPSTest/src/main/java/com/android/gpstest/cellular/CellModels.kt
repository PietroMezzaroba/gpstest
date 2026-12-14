package com.android.gpstest.cellular

enum class CellTech(val shortLabel: String, val generation: Int) {
    NR_SA("5G SA", 5),
    NR_NSA("5G NSA", 5),
    LTE_CA("4G+", 4),
    LTE("4G LTE", 4),
    WCDMA("3G", 3),
    GSM("2G", 2),
    UNKNOWN("—", 0)
}

data class CellEntry(
    val key: String,
    val tech: CellTech,
    val registered: Boolean,
    val connectionStatus: Int,
    val operatorName: String,
    val mcc: String?,
    val mnc: String?,
    val cellId: Long?,
    val nodeId: Long?,
    val sectorId: Int?,
    val pci: Int?,
    val tac: Int?,
    val arfcn: Int?,
    val band: String?,
    val freqMhz: Double?,
    val bandwidthKhz: Int?,
    val rsrpDbm: Int?,
    val rsrqDb: Int?,
    val sinrDb: Int?,
    val cqi: Int?,
    val timingAdvance: Int?,
    val taDistanceM: Int?,
    val taUncertaintyM: Int?,
    val level: Int,
    val isEndcAvailable: Boolean = false,
)

data class CarrierChannel(
    val tech: CellTech,
    val band: String?,
    val freqMhz: Double?,
    val bandwidthKhz: Int?,
    val pci: Int?,
    val isPrimary: Boolean,
)

data class TowerLocation(
    val cellKey: String,
    val mcc: Int,
    val mnc: Int,
    val tac: Int,
    val cellId: Long,
    val radio: String,
    val lat: Double,
    val lon: Double,
    val accuracyM: Int,
    val band: String?,
    val operatorName: String,
    val lastSeenMs: Long,
)

data class SignalPoint(
    val epochMs: Long,
    val rsrpDbm: Int,
    val sinrDb: Int?,
    val tech: CellTech,
)

data class TrailPoint(
    val lat: Double,
    val lon: Double,
    val rsrpDbm: Int,
    val tech: CellTech,
    val band: String?,
    val epochMs: Long,
)

enum class CheckStatus { OK, WARN, ALERT, INFO }

data class SecurityCheck(
    val id: String,
    val title: String,
    val detail: String,
    val status: CheckStatus,
    val points: Int = 0,
)

data class SecurityEvent(
    val epochMs: Long,
    val severity: CheckStatus,
    val title: String,
    val detail: String,
)

data class CellRadarState(
    val running: Boolean = false,
    val hasPermissions: Boolean = false,
    val lastUpdateMs: Long = 0L,
    val displayTech: CellTech = CellTech.UNKNOWN,
    val operatorName: String = "—",
    val isRoaming: Boolean = false,
    val isNonTerrestrial: Boolean = false,
    val nrAvailable: Boolean = false,
    val endcAvailable: Boolean = false,
    val serving: CellEntry? = null,
    val secondaryNr: CellEntry? = null,
    val neighbors: List<CellEntry> = emptyList(),
    val carrierChannels: List<CarrierChannel> = emptyList(),
    val userLat: Double? = null,
    val userLon: Double? = null,
    val userAccM: Float? = null,
    val userSpeedKmh: Float? = null,
    val servingTower: TowerLocation? = null,
    val towerDistanceM: Int? = null,
    val towerBearingDeg: Int? = null,
    val knownTowers: List<TowerLocation> = emptyList(),
    val signalHistory: List<SignalPoint> = emptyList(),
    val coverageTrail: List<TrailPoint> = emptyList(),
    val threatScore: Int = 0,
    val threatLevel: Int = 0,
    val threatSummary: String = "In attesa dei dati radio",
    val securityChecks: List<SecurityCheck> = emptyList(),
    val events: List<SecurityEvent> = emptyList(),
    val logging: Boolean = false,
    val logRows: Int = 0,
    val logFileName: String? = null,
    val uniqueCellsSeen: Int = 0,
    val uniqueTacsSeen: Int = 0,
    val handoverCount: Int = 0,
)
