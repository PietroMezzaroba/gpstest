package com.android.gpstest.cellular

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.gpstest.ui.theme.CockpitTokens.AccentAmber
import com.android.gpstest.ui.theme.CockpitTokens.AccentCrimson
import com.android.gpstest.ui.theme.CockpitTokens.AccentEmerald
import com.android.gpstest.ui.theme.CockpitTokens.AccentSky
import com.android.gpstest.ui.theme.CockpitTokens.AccentViolet
import com.android.gpstest.ui.theme.CockpitTokens.BgDeep
import com.android.gpstest.ui.theme.CockpitTokens.CockpitBar
import com.android.gpstest.ui.theme.CockpitTokens.Hairline
import com.android.gpstest.ui.theme.CockpitTokens.InkDim
import com.android.gpstest.ui.theme.CockpitTokens.InkPrimary
import com.android.gpstest.ui.theme.CockpitTokens.InkSecondary
import com.android.gpstest.ui.theme.CockpitTokens.PlotBg
import com.android.gpstest.ui.theme.CockpitTokens.Surface1
import com.android.gpstest.ui.theme.CockpitTokens.TabularStyle
import com.android.gpstest.ui.theme.HairlineDivider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class CellularTab(val label: String) {
    RADIO("Radio"),
    MAP("Mappa"),
    CELLS("Celle"),
    SECURITY("IMSI"),
}

private fun rsrpSemanticColor(rsrp: Int?): Color = when {
    rsrp == null -> InkDim
    rsrp >= -85 -> AccentEmerald
    rsrp >= -98 -> InkPrimary
    rsrp >= -110 -> AccentAmber
    else -> AccentCrimson
}

private fun threatSemanticColor(level: Int): Color = when (level) {
    0 -> AccentEmerald
    1 -> AccentAmber
    2 -> Color(0xFFFB923C)
    else -> AccentCrimson
}

private fun statusColor(status: CheckStatus): Color = when (status) {
    CheckStatus.OK -> AccentEmerald
    CheckStatus.WARN -> AccentAmber
    CheckStatus.ALERT -> AccentCrimson
    CheckStatus.INFO -> AccentSky
}

@Composable
fun CellularScreen(
    state: CellRadarState,
    onRequestPermissions: () -> Unit,
    onToggleLog: () -> Unit,
    onShareCsv: () -> Unit,
    onClearTrail: () -> Unit,
    onResetSecurity: () -> Unit,
) {
    var selectedIdx by rememberSaveable { mutableStateOf(0) }
    val selectedTab = CellularTab.values()[selectedIdx.coerceIn(0, CellularTab.values().lastIndex)]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep),
    ) {
        if (!state.hasPermissions) {
            PermissionPlaceholder(onRequest = onRequestPermissions)
        } else {
            // Sleek hairline underline tab strip (no chunky segmented pill boxes)
            CellularTabStrip(
                selected = selectedTab,
                threatLevel = state.threatLevel,
                neighborCount = state.neighbors.size,
                onSelect = { selectedIdx = it.ordinal },
            )
            HairlineDivider()

            Box(modifier = Modifier.weight(1f)) {
                when (selectedTab) {
                    CellularTab.RADIO -> RadioOverviewTab(
                        state = state,
                        onToggleLog = onToggleLog,
                        onOpenSecurity = { selectedIdx = CellularTab.SECURITY.ordinal },
                    )
                    CellularTab.MAP -> CellularMapTab(
                        state = state,
                        onClearTrail = onClearTrail,
                    )
                    CellularTab.CELLS -> CellsListTab(state = state)
                    CellularTab.SECURITY -> SecurityTab(
                        state = state,
                        onToggleLog = onToggleLog,
                        onShareCsv = onShareCsv,
                        onResetStats = onResetSecurity,
                    )
                }
            }
        }
    }
}

@Composable
private fun CellularTabStrip(
    selected: CellularTab,
    threatLevel: Int,
    neighborCount: Int,
    onSelect: (CellularTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CockpitBar)
            .padding(horizontal = 8.dp),
    ) {
        for (tab in CellularTab.values()) {
            val active = tab == selected
            val suffix = when (tab) {
                CellularTab.CELLS -> if (neighborCount > 0) " ${neighborCount + 1}" else ""
                else -> ""
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelect(tab) }
                    .padding(top = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = tab.label + suffix,
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) InkPrimary else InkSecondary,
                    )
                    if (tab == CellularTab.SECURITY && threatLevel >= 1) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(threatSemanticColor(threatLevel))
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.65f)
                        .height(2.dp)
                        .background(if (active) InkPrimary else Color.Transparent)
                )
            }
        }
    }
}

// ---------------------------------------------------------------- RADIO (anti-slop instrument layout)

@Composable
private fun RadioOverviewTab(
    state: CellRadarState,
    onToggleLog: () -> Unit,
    onOpenSecurity: () -> Unit,
) {
    val s = state.serving
    val signalCol = rsrpSemanticColor(s?.rsrpDbm)
    val secCol = threatSemanticColor(state.threatLevel)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // 1. OPEN FOCAL HERO (no card box; subtle atmospheric top wash)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            signalCol.copy(alpha = 0.08f),
                            BgDeep,
                        )
                    )
                )
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Column {
                // Top context line: Operator + Tech + compact REC toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = state.operatorName,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary,
                        )
                        Text(
                            text = state.displayTech.shortLabel,
                            style = TabularStyle.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (state.displayTech == CellTech.GSM) AccentCrimson else InkSecondary,
                            ),
                        )
                        if (state.endcAvailable && state.displayTech != CellTech.NR_NSA && state.displayTech != CellTech.NR_SA) {
                            Text(
                                text = "· EN-DC",
                                style = TabularStyle.copy(fontSize = 11.sp, color = InkDim),
                            )
                        }
                    }

                    // Minimal tactile REC control
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (state.logging) AccentCrimson.copy(alpha = 0.16f) else Surface1)
                            .border(
                                1.dp,
                                if (state.logging) AccentCrimson.copy(alpha = 0.6f) else Hairline,
                                RoundedCornerShape(6.dp),
                            )
                            .clickable(onClick = onToggleLog)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (state.logging) AccentCrimson else InkSecondary)
                        )
                        Text(
                            text = if (state.logging) "REC ${state.logRows}" else "CSV",
                            style = TabularStyle.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.logging) AccentCrimson else InkPrimary,
                            ),
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // Dominant Focal Pair: Band (left) + RSRP giant figure (right)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column {
                        Text(
                            text = s?.band ?: "—",
                            style = TabularStyle.copy(
                                fontSize = 46.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1.5).sp,
                                color = InkPrimary,
                            ),
                        )
                        val freqLine = buildString {
                            append(BandTables.formatFreq(s?.freqMhz))
                            s?.bandwidthKhz?.let {
                                append("  ·  ")
                                append(BandTables.formatBandwidth(it))
                            }
                        }
                        Text(
                            text = freqLine,
                            style = TabularStyle.copy(fontSize = 13.sp, color = InkSecondary),
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = s?.rsrpDbm?.toString() ?: "—",
                                style = TabularStyle.copy(
                                    fontSize = 46.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-1.5).sp,
                                    color = signalCol,
                                ),
                            )
                            Text(
                                text = " dBm",
                                style = TabularStyle.copy(fontSize = 14.sp, color = InkSecondary),
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        Text(
                            text = rsrpQualityText(s?.rsrpDbm),
                            fontSize = 12.sp,
                            color = signalCol,
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))

                // Signature Move: Calibrated RF Signal Ruler (-125 .. -65 dBm)
                RfSignalRuler(rsrpDbm = s?.rsrpDbm)

                Spacer(Modifier.height(14.dp))

                // Inline secondary RF readouts (RSRQ / SINR / CQI) — clean row, no boxed tiles
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    InlineStat("RSRQ", s?.rsrqDb?.let { "$it dB" } ?: "—")
                    InlineStat("SINR", s?.sinrDb?.let { "${if (it > 0) "+" else ""}$it dB" } ?: "—")
                    InlineStat("CQI", s?.cqi?.let { "$it / 15" } ?: "—")
                    InlineStat("Adiacenti", "${state.neighbors.size}")
                }
            }
        }

        HairlineDivider()

        // 2. ASYMMETRIC DISTANCE STRIP (Timing Advance + BeaconDB with live rotated compass arrow)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Timing Advance", fontSize = 12.sp, color = InkSecondary)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s?.taDistanceM?.let { "~${BandTables.formatDistance(it)}" } ?: "—",
                    style = TabularStyle.copy(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkPrimary,
                    ),
                )
                Text(
                    text = if (s?.timingAdvance != null && s.taUncertaintyM != null) {
                        "TA ${s.timingAdvance}  (±${s.taUncertaintyM} m)"
                    } else "In attesa di traffico dati",
                    style = TabularStyle.copy(fontSize = 11.sp, color = InkDim),
                )
            }

            Box(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .width(1.dp)
                    .height(52.dp)
                    .background(Hairline)
            )

            Column(modifier = Modifier.weight(1f)) {
                Text("Torre BeaconDB", fontSize = 12.sp, color = InkSecondary)
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = BandTables.formatDistance(state.towerDistanceM),
                        style = TabularStyle.copy(
                            fontSize = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary,
                        ),
                    )
                    if (state.towerBearingDeg != null) {
                        TowerBearingArrow(bearingDeg = state.towerBearingDeg.toFloat())
                    }
                }
                Text(
                    text = when {
                        state.towerBearingDeg != null ->
                            "${state.towerBearingDeg}° ${BandTables.compassSector(state.towerBearingDeg)}  (±${state.servingTower?.accuracyM ?: 0} m)"
                        state.servingTower != null -> "In attesa di GPS"
                        else -> "Non trovata in DB"
                    },
                    style = TabularStyle.copy(fontSize = 11.sp, color = InkDim),
                )
            }
        }

        HairlineDivider()

        // 3. INLINE ANTI-IMSI STATUS LINE (tappable -> IMSI tab)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenSecurity)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(secCol))
                Text(
                    text = state.threatSummary,
                    fontSize = 13.sp,
                    color = InkPrimary,
                )
            }
            Text(
                text = "IMSI ${state.threatScore}/100",
                style = TabularStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = secCol),
            )
        }

        HairlineDivider()

        // 4. DENSE TELEMETRY LEDGER (clean hairline key-value rows, zero nested grey boxes)
        if (s != null) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(
                    text = "Parametri cella",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkSecondary,
                )
                Spacer(Modifier.height(10.dp))
                LedgerRow(
                    if (s.tech == CellTech.NR_SA) "gNB / Settore" else "eNB / Settore",
                    "${s.nodeId ?: "—"}  /  ${s.sectorId ?: "—"}"
                )
                LedgerRow("PCI", s.pci?.toString() ?: "—")
                LedgerRow("TAC / LAC", s.tac?.toString() ?: "—")
                LedgerRow(if (s.tech == CellTech.NR_SA) "NR-ARFCN" else "EARFCN", s.arfcn?.toString() ?: "—")
                LedgerRow("Cell ID", s.cellId?.toString() ?: "—")
                LedgerRow("PLMN", if (s.mcc != null && s.mnc != null) "${s.mcc}-${s.mnc}" else "—")
                if (state.carrierChannels.size > 1) {
                    val caText = state.carrierChannels.joinToString(" + ") { ch ->
                        (ch.band ?: ch.tech.shortLabel) + (ch.bandwidthKhz?.let { " ${BandTables.formatBandwidth(it)}" } ?: "")
                    }
                    LedgerRow("Carrier Aggregation", caText)
                }
            }
            HairlineDivider()
        }

        // 5. LIVE RSRP / SINR TRACE
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Traccia segnale", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
                Text(
                    text = "RSRP (bianco) · SINR (verde)",
                    style = TabularStyle.copy(fontSize = 11.sp, color = InkDim),
                )
            }
            Spacer(Modifier.height(10.dp))
            SignalTraceCanvas(
                points = state.signalHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(124.dp),
            )
        }

        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun RfSignalRuler(rsrpDbm: Int?) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
        ) {
            val w = size.width
            val h = size.height
            val trackY = h * 0.5f

            // Calibrated ruler baseline
            drawLine(Hairline, Offset(0f, trackY), Offset(w, trackY), strokeWidth = 2f)

            // Tick marks every 10 dBm (-120, -110, -100, -90, -80, -70, -60)
            for (dbm in -120..-60 step 10) {
                val x = ((dbm + 125f) / 65f).coerceIn(0f, 1f) * w
                val major = dbm == -110 || dbm == -90 || dbm == -70
                val halfTick = if (major) 7f else 4f
                drawLine(
                    color = if (major) InkSecondary else Hairline,
                    start = Offset(x, trackY - halfTick),
                    end = Offset(x, trackY + halfTick),
                    strokeWidth = if (major) 2f else 1.5f,
                )
            }

            // Live needle + active span
            if (rsrpDbm != null) {
                val frac = ((rsrpDbm + 125f) / 65f).coerceIn(0f, 1f)
                val x = frac * w
                val col = rsrpSemanticColor(rsrpDbm)
                drawLine(col, Offset(0f, trackY), Offset(x, trackY), strokeWidth = 4f, cap = StrokeCap.Round)
                drawCircle(col, radius = 6.5f, center = Offset(x, trackY))
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("-125", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
            Text("-105", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
            Text("-85", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
            Text("-60 dBm", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
        }
    }
}

@Composable
private fun TowerBearingArrow(bearingDeg: Float) {
    Canvas(modifier = Modifier.size(22.dp)) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        rotate(degrees = bearingDeg, pivot = Offset(cx, cy)) {
            val p = Path().apply {
                moveTo(cx, 2f)
                lineTo(size.width - 4f, size.height - 4f)
                lineTo(cx, size.height - 8f)
                lineTo(4f, size.height - 4f)
                close()
            }
            drawPath(p, color = AccentSky)
        }
    }
}

@Composable
private fun InlineStat(label: String, value: String) {
    Column {
        Text(label, fontSize = 11.sp, color = InkDim)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = TabularStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary),
        )
    }
}

@Composable
private fun LedgerRow(label: String, value: String) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 13.sp, color = InkSecondary)
            Text(
                text = value,
                style = TabularStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium, color = InkPrimary),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline.copy(alpha = 0.45f)))
    }
}

@Composable
private fun SignalTraceCanvas(points: List<SignalPoint>, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(PlotBg)
            .border(1.dp, Hairline, RoundedCornerShape(8.dp))
            .padding(8.dp),
    ) {
        if (points.size < 2) {
            Text(
                text = "Raccolta campioni radio…",
                fontSize = 12.sp,
                color = InkDim,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                listOf(0.2f, 0.5f, 0.8f).forEach { frac ->
                    drawLine(Hairline.copy(alpha = 0.5f), Offset(0f, h * frac), Offset(w, h * frac), 1f)
                }
                val n = points.size
                val rsrpPath = Path()
                val sinrPath = Path()
                var sinrStarted = false
                points.forEachIndexed { i, pt ->
                    val x = (i.toFloat() / (n - 1).coerceAtLeast(1)) * w
                    val yR = h * (1f - ((pt.rsrpDbm + 125f) / 65f).coerceIn(0f, 1f))
                    if (i == 0) rsrpPath.moveTo(x, yR) else rsrpPath.lineTo(x, yR)
                    val sn = pt.sinrDb
                    if (sn != null) {
                        val yS = h * (1f - ((sn + 10f) / 35f).coerceIn(0f, 1f))
                        if (!sinrStarted) {
                            sinrPath.moveTo(x, yS)
                            sinrStarted = true
                        } else {
                            sinrPath.lineTo(x, yS)
                        }
                    }
                }
                drawPath(rsrpPath, color = InkPrimary, style = Stroke(width = 3f, cap = StrokeCap.Round))
                if (sinrStarted) {
                    drawPath(sinrPath, color = AccentEmerald.copy(alpha = 0.8f), style = Stroke(width = 2f, cap = StrokeCap.Round))
                }
            }
        }
    }
}

// ---------------------------------------------------------------- CELLS LIST (clean dense hairline table)

@Composable
private fun CellsListTab(state: CellRadarState) {
    val allCells = buildList {
        state.serving?.let { add(it to "SERVENTE") }
        state.secondaryNr?.let { add(it to "5G NR") }
        state.neighbors.forEach { add(it to "ADIACENTE") }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${allCells.size} celle in vista",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary,
            )
            Text(
                text = "${state.uniqueCellsSeen} uniche · ${state.uniqueTacsSeen} TAC",
                style = TabularStyle.copy(fontSize = 12.sp, color = InkSecondary),
            )
        }
        HairlineDivider()

        if (allCells.isEmpty()) {
            Text(
                text = "Nessuna cella rilevata al momento.",
                fontSize = 13.sp,
                color = InkSecondary,
                modifier = Modifier.padding(20.dp),
            )
        } else {
            allCells.forEach { (cell, role) ->
                val isServing = role == "SERVENTE"
                val sigCol = rsrpSemanticColor(cell.rsrpDbm)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isServing) Surface1 else BgDeep)
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = cell.band ?: cell.tech.shortLabel,
                                style = TabularStyle.copy(
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isServing) AccentSky else InkPrimary,
                                ),
                                modifier = Modifier.width(42.dp),
                            )
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "PCI ${cell.pci ?: "—"}",
                                        style = TabularStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary),
                                    )
                                    if (isServing || role == "5G NR") {
                                        Text(
                                            text = role,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isServing) AccentSky else AccentViolet,
                                        )
                                    }
                                }
                                val meta = buildString {
                                    cell.freqMhz?.let { append(BandTables.formatFreq(it)) }
                                    cell.arfcn?.let {
                                        if (isNotEmpty()) append(" · ")
                                        append("ARFCN $it")
                                    }
                                    cell.taDistanceM?.let {
                                        append(" · TA ~${BandTables.formatDistance(it)}")
                                    }
                                }
                                if (meta.isNotEmpty()) {
                                    Text(meta, style = TabularStyle.copy(fontSize = 11.sp, color = InkSecondary))
                                }
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = cell.rsrpDbm?.let { "$it dBm" } ?: "—",
                                style = TabularStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = sigCol),
                            )
                            val q = buildString {
                                cell.rsrqDb?.let { append("Q $it") }
                                cell.sinrDb?.let {
                                    if (isNotEmpty()) append(" · ")
                                    append("S $it")
                                }
                            }
                            if (q.isNotEmpty()) {
                                Text(q, style = TabularStyle.copy(fontSize = 11.sp, color = InkDim))
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    val frac = cell.rsrpDbm?.let { ((it + 125f) / 60f).coerceIn(0.03f, 1f) } ?: 0.03f
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Hairline.copy(alpha = 0.5f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(3.dp)
                                .background(sigCol),
                        )
                    }
                }
                HairlineDivider()
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- SECURITY / ANTI-IMSI TAB

@Composable
private fun SecurityTab(
    state: CellRadarState,
    onToggleLog: () -> Unit,
    onShareCsv: () -> Unit,
    onResetStats: () -> Unit,
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val scoreCol = threatSemanticColor(state.threatLevel)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // Open focal score header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(scoreCol.copy(alpha = 0.09f), BgDeep))
                )
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Anti-IMSI Catcher", fontSize = 12.sp, color = InkSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = state.threatSummary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkPrimary,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${state.threatScore}",
                    style = TabularStyle.copy(fontSize = 42.sp, fontWeight = FontWeight.Bold, color = scoreCol),
                )
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Hairline),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((state.threatScore / 100f).coerceIn(0.02f, 1f))
                        .height(4.dp)
                        .background(scoreCol),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Celle viste ${state.uniqueCellsSeen}  ·  TAC ${state.uniqueTacsSeen}  ·  Handover ${state.handoverCount}",
                style = TabularStyle.copy(fontSize = 11.sp, color = InkSecondary),
            )
        }

        HairlineDivider()

        // Checks ledger
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Text("Controlli attivi", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
            Spacer(Modifier.height(8.dp))
            state.securityChecks.forEach { chk ->
                val c = statusColor(chk.status)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .padding(top = 5.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(c)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(chk.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                            if (chk.points > 0) {
                                Text(
                                    text = "+${chk.points}",
                                    style = TabularStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c),
                                )
                            }
                        }
                        Text(chk.detail, fontSize = 12.sp, color = InkSecondary)
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline.copy(alpha = 0.4f)))
            }
        }

        HairlineDivider()

        // CSV controls strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (state.logging) AccentCrimson.copy(alpha = 0.16f) else InkPrimary)
                    .border(
                        1.dp,
                        if (state.logging) AccentCrimson else InkPrimary,
                        RoundedCornerShape(8.dp),
                    )
                    .clickable(onClick = onToggleLog)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.logging) "Ferma CSV (${state.logRows})" else "Avvia registrazione CSV",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.logging) AccentCrimson else BgDeep,
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Surface1)
                    .border(1.dp, Hairline, RoundedCornerShape(8.dp))
                    .clickable(onClick = onShareCsv)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Condividi", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
            }
        }

        HairlineDivider()

        // Events timeline
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Cronologia (${state.events.size})",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = InkSecondary,
                )
                if (state.events.isNotEmpty()) {
                    Text(
                        text = "Azzera",
                        fontSize = 12.sp,
                        color = AccentSky,
                        modifier = Modifier.clickable(onClick = onResetStats),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            if (state.events.isEmpty()) {
                Text("Nessun handover o anomalia in questa sessione.", fontSize = 12.sp, color = InkDim)
            } else {
                state.events.take(30).forEach { ev ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = timeFmt.format(Date(ev.epochMs)),
                            style = TabularStyle.copy(fontSize = 11.sp, color = statusColor(ev.severity)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ev.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                            Text(ev.detail, fontSize = 11.sp, color = InkSecondary)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline.copy(alpha = 0.4f)))
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun PermissionPlaceholder(onRequest: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Accesso stato telefono",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = InkPrimary,
            )
            Text(
                text = "Serve il permesso Stato telefono (oltre alla Posizione) per leggere bande 4G/5G, Timing Advance, celle adiacenti e anomalie IMSI.",
                fontSize = 13.sp,
                color = InkSecondary,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(InkPrimary)
                    .clickable(onClick = onRequest)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text("Consenti accesso radio", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = BgDeep)
            }
        }
    }
}

private fun rsrpQualityText(rsrp: Int?): String = when {
    rsrp == null -> "—"
    rsrp >= -85 -> "Segnale eccellente"
    rsrp >= -98 -> "Segnale buono"
    rsrp >= -110 -> "Segnale debole"
    else -> "Segnale critico"
}
