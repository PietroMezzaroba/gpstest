package com.android.gpstest.cellular

import kotlin.math.abs

class ImsiDetector {

    data class Assessment(
        val score: Int,
        val level: Int,
        val summary: String,
        val checks: List<SecurityCheck>,
        val newEvents: List<SecurityEvent>,
        val uniqueCells: Int,
        val uniqueTacs: Int,
        val handoverCount: Int,
    )

    private var highestGenSeen = 0
    private var lastServingKey: String? = null
    private var lastTac: Int? = null
    private var lastPlmn: String? = null
    private var lastTech: CellTech? = null
    private var lastNeighborCount: Int = 0
    private var neighborDropStreak: Int = 0
    private var tacJumpHoldUntilMs: Long = 0L
    private var downgradeHoldUntilMs: Long = 0L
    private var plmnJumpHoldUntilMs: Long = 0L

    private val seenCells = linkedSetOf<String>()
    private val seenTacs = linkedSetOf<Int>()
    private var handoverCount = 0

    fun reset() {
        highestGenSeen = 0
        lastServingKey = null
        lastTac = null
        lastPlmn = null
        lastTech = null
        lastNeighborCount = 0
        neighborDropStreak = 0
        tacJumpHoldUntilMs = 0L
        downgradeHoldUntilMs = 0L
        plmnJumpHoldUntilMs = 0L
        seenCells.clear()
        seenTacs.clear()
        handoverCount = 0
    }

    fun evaluate(
        nowMs: Long,
        serving: CellEntry?,
        displayTech: CellTech,
        neighbors: List<CellEntry>,
        userSpeedKmh: Float?,
        towerDistanceM: Int?,
        isRoaming: Boolean,
    ): Assessment {
        if (serving == null) {
            return Assessment(
                score = 0,
                level = 0,
                summary = "Nessuna cella servente rilevata",
                checks = listOf(
                    SecurityCheck(
                        id = "radio",
                        title = "Stato radio",
                        detail = "In attesa di aggancio cellulare o permessi",
                        status = CheckStatus.INFO,
                    )
                ),
                newEvents = emptyList(),
                uniqueCells = seenCells.size,
                uniqueTacs = seenTacs.size,
                handoverCount = handoverCount,
            )
        }

        val events = mutableListOf<SecurityEvent>()
        val checks = mutableListOf<SecurityCheck>()
        var score = 0

        val currentGen = maxOf(serving.tech.generation, displayTech.generation)
        if (currentGen > highestGenSeen) highestGenSeen = currentGen

        val isStationary = userSpeedKmh != null && userSpeedKmh < 5f
        val plmn = if (serving.mcc != null && serving.mnc != null) "${serving.mcc}-${serving.mnc}" else null

        if (lastServingKey != null && lastServingKey != serving.key) {
            handoverCount++
            val bandStr = serving.band ?: serving.tech.shortLabel
            val nodeStr = serving.nodeId?.let { "eNB $it" } ?: "PCI ${serving.pci ?: "—"}"
            events += SecurityEvent(
                epochMs = nowMs,
                severity = CheckStatus.INFO,
                title = "Handover → $bandStr ($nodeStr)",
                detail = "RSRP ${serving.rsrpDbm ?: "—"} dBm · TAC ${serving.tac ?: "—"}" +
                    (serving.taDistanceM?.let { " · TA ~${it}m" } ?: ""),
            )
        }
        seenCells.add(serving.key)
        serving.tac?.let { seenTacs.add(it) }

        val is2g = serving.tech == CellTech.GSM
        val is3g = serving.tech == CellTech.WCDMA
        if (is2g) {
            downgradeHoldUntilMs = nowMs + 120_000L
            if (lastTech != CellTech.GSM) {
                events += SecurityEvent(
                    epochMs = nowMs,
                    severity = CheckStatus.ALERT,
                    title = "Downgrade a 2G (GSM)!",
                    detail = "Passaggio da ${lastTech?.shortLabel ?: "4G/5G"} a GSM (cifratura debole/assente, firma classica IMSI catcher)",
                )
            }
            val pts = if (highestGenSeen >= 4) 55 else 35
            score += pts
            checks += SecurityCheck(
                id = "downgrade",
                title = "Downgrade 2G / 3G",
                detail = "Connesso in 2G GSM · rischio intercettazione / IMSI catcher",
                status = CheckStatus.ALERT,
                points = pts,
            )
        } else if (is3g && highestGenSeen >= 4) {
            downgradeHoldUntilMs = nowMs + 60_000L
            if (lastTech != CellTech.WCDMA) {
                events += SecurityEvent(
                    epochMs = nowMs,
                    severity = CheckStatus.WARN,
                    title = "Downgrade a 3G (WCDMA)",
                    detail = "Discesa da ${lastTech?.shortLabel ?: "4G/5G"} a 3G",
                )
            }
            score += 22
            checks += SecurityCheck(
                id = "downgrade",
                title = "Downgrade 2G / 3G",
                detail = "Discesa su 3G da rete 4G/5G",
                status = CheckStatus.WARN,
                points = 22,
            )
        } else if (nowMs < downgradeHoldUntilMs) {
            score += 15
            checks += SecurityCheck(
                id = "downgrade",
                title = "Downgrade 2G / 3G",
                detail = "Downgrade recente negli ultimi 2 min, tornato su ${displayTech.shortLabel}",
                status = CheckStatus.WARN,
                points = 15,
            )
        } else {
            checks += SecurityCheck(
                id = "downgrade",
                title = "Downgrade 2G / 3G",
                detail = "Stabile su ${displayTech.shortLabel} (${serving.band ?: "—"})",
                status = CheckStatus.OK,
            )
        }

        if (lastTac != null && serving.tac != null && lastTac != serving.tac) {
            if (isStationary) {
                tacJumpHoldUntilMs = nowMs + 180_000L
                events += SecurityEvent(
                    epochMs = nowMs,
                    severity = CheckStatus.WARN,
                    title = "Salto TAC da fermo ($lastTac → ${serving.tac})",
                    detail = "Cambio area di tracciamento con velocità < 5 km/h",
                )
            } else {
                events += SecurityEvent(
                    epochMs = nowMs,
                    severity = CheckStatus.INFO,
                    title = "Cambio TAC ($lastTac → ${serving.tac})",
                    detail = "Transizione area di tracciamento",
                )
            }
        }
        if (nowMs < tacJumpHoldUntilMs) {
            score += 20
            checks += SecurityCheck(
                id = "tac",
                title = "Stabilità TAC",
                detail = "Salto TAC da fermo (attuale ${serving.tac ?: "—"})",
                status = CheckStatus.WARN,
                points = 20,
            )
        } else {
            checks += SecurityCheck(
                id = "tac",
                title = "Stabilità TAC",
                detail = "TAC ${serving.tac ?: "—"} coerente (${seenTacs.size} visti)",
                status = CheckStatus.OK,
            )
        }

        val rsrp = serving.rsrpDbm
        val taM = serving.taDistanceM
        var taCheckAdded = false
        if (rsrp != null && taM != null && towerDistanceM != null) {
            val delta = abs(taM - towerDistanceM)
            if (delta > 3500 && taM < 400 && rsrp > -75) {
                score += 25
                checks += SecurityCheck(
                    id = "ta_geo",
                    title = "Coerenza TA / Torre",
                    detail = "TA ~${taM}m e segnale $rsrp dBm, ma torre nota a ${towerDistanceM}m",
                    status = CheckStatus.ALERT,
                    points = 25,
                )
                taCheckAdded = true
            } else if (delta > 2500) {
                score += 10
                checks += SecurityCheck(
                    id = "ta_geo",
                    title = "Coerenza TA / Torre",
                    detail = "Scarto TA (~${taM}m) vs BeaconDB (${towerDistanceM}m)",
                    status = CheckStatus.INFO,
                    points = 10,
                )
                taCheckAdded = true
            }
        }
        if (!taCheckAdded) {
            if (rsrp != null && taM != null && rsrp > -65 && taM > 1500) {
                score += 18
                checks += SecurityCheck(
                    id = "ta_geo",
                    title = "Coerenza TA / RF",
                    detail = "Segnale altissimo ($rsrp dBm) nonostante TA ~${taM}m",
                    status = CheckStatus.WARN,
                    points = 18,
                )
            } else {
                val taText = taM?.let { "TA ~${it} m" } ?: "TA non riportato"
                val geoText = towerDistanceM?.let { " · DB ${it} m" } ?: ""
                checks += SecurityCheck(
                    id = "ta_geo",
                    title = "Coerenza TA / Torre",
                    detail = "$taText$geoText",
                    status = CheckStatus.OK,
                )
            }
        }

        if (neighbors.isEmpty() && lastNeighborCount >= 3 && rsrp != null && rsrp > -80) {
            neighborDropStreak++
        } else if (neighbors.isNotEmpty()) {
            neighborDropStreak = 0
        }
        if (neighborDropStreak >= 3) {
            score += 20
            checks += SecurityCheck(
                id = "neighbors",
                title = "Celle adiacenti",
                detail = "0 neighbor nonostante segnale forte ($rsrp dBm)",
                status = CheckStatus.WARN,
                points = 20,
            )
            if (neighborDropStreak == 3) {
                events += SecurityEvent(
                    epochMs = nowMs,
                    severity = CheckStatus.WARN,
                    title = "Sparizione celle adiacenti",
                    detail = "Da $lastNeighborCount a 0 neighbor con RSRP $rsrp dBm",
                )
            }
        } else {
            checks += SecurityCheck(
                id = "neighbors",
                title = "Celle adiacenti",
                detail = "${neighbors.size} celle adiacenti visibili",
                status = CheckStatus.OK,
            )
        }

        if (lastPlmn != null && plmn != null && lastPlmn != plmn && !isRoaming) {
            plmnJumpHoldUntilMs = nowMs + 180_000L
            events += SecurityEvent(
                epochMs = nowMs,
                severity = CheckStatus.WARN,
                title = "Cambio PLMN ($lastPlmn → $plmn)",
                detail = "Cambio rete operatore senza roaming",
            )
        }
        if (nowMs < plmnJumpHoldUntilMs) {
            score += 20
            checks += SecurityCheck(
                id = "plmn",
                title = "Operatore (PLMN)",
                detail = "Cambio PLMN recente → ${plmn ?: "—"}",
                status = CheckStatus.WARN,
                points = 20,
            )
        } else {
            checks += SecurityCheck(
                id = "plmn",
                title = "Operatore (PLMN)",
                detail = "${serving.operatorName} (${plmn ?: "—"}${if (isRoaming) " · Roaming" else ""})",
                status = CheckStatus.OK,
            )
        }

        val clamped = score.coerceIn(0, 100)
        val level = when {
            clamped >= 55 -> 3
            clamped >= 30 -> 2
            clamped >= 15 -> 1
            else -> 0
        }
        val summary = when (level) {
            0 -> "Rete coerente · nessuna anomalia IMSI"
            1 -> "Lievi variazioni radio"
            2 -> "Anomalia radio sospetta"
            else -> "ALLERTA: firma compatibile con IMSI catcher"
        }

        lastServingKey = serving.key
        if (serving.tac != null) lastTac = serving.tac
        if (plmn != null) lastPlmn = plmn
        lastTech = serving.tech
        if (neighbors.isNotEmpty()) lastNeighborCount = neighbors.size

        return Assessment(
            score = clamped,
            level = level,
            summary = summary,
            checks = checks,
            newEvents = events,
            uniqueCells = seenCells.size,
            uniqueTacs = seenTacs.size,
            handoverCount = handoverCount,
        )
    }
}
