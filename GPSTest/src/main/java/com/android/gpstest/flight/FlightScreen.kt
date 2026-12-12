/*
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

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Switch
import androidx.compose.material.SwitchDefaults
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// ---- Aviation OLED Token System ----
private val BgDeep = Color(0xFF0A0B0E)
private val Surface1 = Color(0xFF13151B)
private val Surface2 = Color(0xFF1B1F29)
private val Hairline = Color(0xFF242936)
private val InkPrimary = Color(0xFFF3F5F8)
private val InkSecondary = Color(0xFF9AA3B5)
private val InkDim = Color(0xFF646D80)

// Semantic colors (high contrast on OLED, distinct hues for color-vision safety)
private val AccentSky = Color(0xFF4DA3FF)       // L1 / active / sea
private val AccentAmber = Color(0xFFFFB020)     // L5 / advisory / descent
private val AccentEmerald = Color(0xFF2DD48F)   // nominal / fix / climb
private val AccentCrimson = Color(0xFFFF5A5F)   // alarm / REC / sudden drop
private val AccentViolet = Color(0xFFA77BFF)    // spoofing / cabin pressure

private val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

/** Green from 40 dB-Hz up, amber around 30, red below 22 */
fun cn0Color(cn0: Float): Color = when {
    cn0 <= 0f -> InkDim
    cn0 >= 40f -> AccentEmerald
    cn0 >= 30f -> lerp(AccentAmber, AccentEmerald, (cn0 - 30f) / 10f)
    cn0 >= 22f -> lerp(AccentCrimson, AccentAmber, (cn0 - 22f) / 8f)
    else -> AccentCrimson
}

/** AGC delta: 0 dB green, -3 amber, -6 and below red */
fun agcColor(delta: Float?): Color = when {
    delta == null -> InkDim
    delta >= -1f -> AccentEmerald
    delta >= -3f -> lerp(AccentAmber, AccentEmerald, (delta + 3f) / 2f)
    delta >= -6f -> lerp(AccentCrimson, AccentAmber, (delta + 6f) / 3f)
    else -> AccentCrimson
}

/** Position uncertainty: green up to 30 m, red from 300 m */
fun accColor(m: Float?): Color = when {
    m == null -> InkDim
    m <= 30f -> AccentEmerald
    m <= 100f -> lerp(AccentEmerald, AccentAmber, (m - 30f) / 70f)
    m <= 300f -> lerp(AccentAmber, AccentCrimson, (m - 100f) / 200f)
    else -> AccentCrimson
}

private fun alertAccent(level: Int) = when (level) {
    3 -> AccentViolet
    2 -> AccentCrimson
    1 -> AccentAmber
    else -> AccentEmerald
}

private enum class FlightTab(val title: String) {
    VOLO("Volo"),
    CIELO_RF("Cielo & RF"),
    TRACCIA_LOG("Traccia & Log"),
}

@Composable
fun FlightScreen(
    state: FlightMonitor.State,
    keepScreenOn: Boolean,
    runInBackgroundEnabled: Boolean,
    canShareCsv: Boolean,
    onToggleLogging: () -> Unit,
    onResetReference: () -> Unit,
    onToggleScreenOn: () -> Unit,
    onToggleAutoLog: () -> Unit,
    onToggleRunInBackground: () -> Unit,
    onShareCsv: () -> Unit,
) {
    var selectedTabIndex by rememberSaveable { mutableStateOf(0) }
    val selectedTab = FlightTab.values()[selectedTabIndex.coerceIn(0, FlightTab.values().lastIndex)]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
    ) {
        // Fixed top navigation & telemetry status bar (always visible without scrolling)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E1015))
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            SegmentedNavBar(
                selected = selectedTab,
                rfBadgeColor = when {
                    state.spoof.level == 2 -> AccentViolet
                    state.dropActive -> AccentCrimson
                    state.spoof.level == 1 -> AccentAmber
                    else -> null
                },
                logging = state.logging,
                onSelect = { selectedTabIndex = it.ordinal },
            )
            Spacer(Modifier.height(8.dp))
            StatusStrip(
                alert = state.alert,
                logging = state.logging,
                logRows = state.logRows,
                onRecClick = { selectedTabIndex = FlightTab.TRACCIA_LOG.ordinal },
            )
        }
        HairlineDivider()

        Crossfade(
            targetState = selectedTab,
            animationSpec = tween(durationMillis = 180),
            modifier = Modifier.weight(1f),
        ) { tab ->
            when (tab) {
                FlightTab.VOLO -> VoloTab(
                    s = state,
                    onOpenRf = { selectedTabIndex = FlightTab.CIELO_RF.ordinal },
                )
                FlightTab.CIELO_RF -> CieloRfTab(s = state)
                FlightTab.TRACCIA_LOG -> TracciaLogTab(
                    s = state,
                    keepScreenOn = keepScreenOn,
                    runInBackgroundEnabled = runInBackgroundEnabled,
                    canShareCsv = canShareCsv,
                    onToggleLogging = onToggleLogging,
                    onResetReference = onResetReference,
                    onToggleScreenOn = onToggleScreenOn,
                    onToggleAutoLog = onToggleAutoLog,
                    onToggleRunInBackground = onToggleRunInBackground,
                    onShareCsv = onShareCsv,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- top cockpit bar

@Composable
private fun SegmentedNavBar(
    selected: FlightTab,
    rfBadgeColor: Color?,
    logging: Boolean,
    onSelect: (FlightTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface1)
            .border(1.dp, Hairline, RoundedCornerShape(12.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for (tab in FlightTab.values()) {
            val active = tab == selected
            val bg by animateColorAsState(if (active) Surface2 else Color.Transparent, tween(180))
            val fg by animateColorAsState(if (active) InkPrimary else InkSecondary, tween(180))
            val dotColor = when (tab) {
                FlightTab.CIELO_RF -> rfBadgeColor
                FlightTab.TRACCIA_LOG -> if (logging) AccentCrimson else null
                else -> null
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .clickable { onSelect(tab) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dotColor != null) {
                    Box(Modifier.size(6.dp).background(dotColor, CircleShape))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = tab.title,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StatusStrip(
    alert: FlightMonitor.Alert,
    logging: Boolean,
    logRows: Int,
    onRecClick: () -> Unit,
) {
    val accent = alertAccent(alert.level)
    val critical = alert.level >= 2
    val bg by animateColorAsState(
        if (critical) accent else accent.copy(alpha = 0.12f),
        tween(200),
    )
    val borderCol = if (critical) accent else accent.copy(alpha = 0.30f)
    val textCol = if (critical) Color.White else InkPrimary
    val iconCol = if (critical) Color.White else accent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, borderCol, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusGlyph(level = alert.level, color = iconCol, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(9.dp))
        Text(
            text = alert.text,
            color = textCol,
            fontSize = 13.sp,
            fontWeight = if (critical) FontWeight.Bold else FontWeight.Medium,
            lineHeight = 17.sp,
            modifier = Modifier.weight(1f),
        )
        if (logging) {
            Spacer(Modifier.width(8.dp))
            RecLivePill(rows = logRows, onClick = onRecClick)
        }
    }
}

@Composable
private fun RecLivePill(rows: Int, onClick: () -> Unit) {
    val pulse = rememberInfiniteTransition()
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
    )
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(Color(0xFF281216))
            .border(1.dp, AccentCrimson.copy(alpha = 0.7f), RoundedCornerShape(99.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(AccentCrimson.copy(alpha = dotAlpha), CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(
            text = "REC $rows",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = InkPrimary,
            style = TabularStyle,
        )
    }
}

// ---------------------------------------------------------------- TAB 1: VOLO

@Composable
private fun VoloTab(s: FlightMonitor.State, onOpenRf: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PrimaryFlightPanel(s)
        FlightPhasePanel(s)
        CabinPanel(s)
        IntegritySummaryStrip(s, onOpenRf)
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun PrimaryFlightPanel(s: FlightMonitor.State) {
    val est = s.estimate
    val stale = !s.hasFix
    val numColor = if (stale) InkDim else InkPrimary

    SurfacePanel {
        // Editorial Overflight header + Fix badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f)) {
                val o = s.overflight
                if (o == null) {
                    Text(
                        text = if (s.hasFix) "Localizzazione area…" else "In attesa di posizione",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkSecondary,
                    )
                } else {
                    Text(
                        text = o.country ?: o.sea ?: "Mare aperto",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (o.country != null) InkPrimary else AccentSky,
                        letterSpacing = (-0.5).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val city = o.city
                    val km = o.cityDistanceKm
                    if (city != null && km != null) {
                        val where = if (km < 3) {
                            "Sopra $city"
                        } else {
                            "%.0f km a %s di %s".format(km, compassIt(((o.cityBearingDeg ?: 0.0) + 180.0) % 360.0), city)
                        }
                        val sub = listOfNotNull(o.cityRegion, o.cityCountry.takeIf { it != o.country }).joinToString(", ")
                        Text(
                            text = where + if (sub.isNotEmpty()) " · $sub" else "",
                            fontSize = 13.sp,
                            color = InkSecondary,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            when {
                s.hasFix -> StatusChip("FIX 3D", AccentEmerald)
                est != null -> StatusChip("STIMA ±${FlightMonitor.roundAcc(est.accuracyM)}", accColor(est.accuracyM))
                s.fixAgeS != null -> StatusChip("FIX ${ageText(s.fixAgeS)}", AccentCrimson)
                else -> StatusChip("NO FIX", AccentCrimson)
            }
        }

        Spacer(Modifier.height(16.dp))
        HairlineDivider()
        Spacer(Modifier.height(14.dp))

        // Primary Flight Display numbers: Speed & Altitude
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                MicroLabel("VELOCITÀ")
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    val spdText = s.speedKmh?.roundToInt()?.toString() ?: "—"
                    Text(
                        text = spdText,
                        fontSize = if (s.speedKmh != null) 44.sp else 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = numColor,
                        style = TabularStyle,
                        letterSpacing = (-1).sp,
                    )
                    Text(
                        text = " km/h",
                        fontSize = 14.sp,
                        color = InkSecondary,
                        modifier = Modifier.padding(bottom = 7.dp),
                    )
                }
                Text(
                    text = s.speedKmh?.let { "${(it / 1.852f).roundToInt()} kt" } ?: "— kt",
                    fontSize = 13.sp,
                    color = InkDim,
                    style = TabularStyle,
                )
            }

            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                MicroLabel("QUOTA GNSS")
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    val altText = s.altitudeM?.roundToInt()?.toString() ?: "—"
                    Text(
                        text = altText,
                        fontSize = if (s.altitudeM != null) 44.sp else 36.sp,
                        fontWeight = FontWeight.Bold,
                        color = numColor,
                        style = TabularStyle,
                        letterSpacing = (-1).sp,
                    )
                    Text(
                        text = " m",
                        fontSize = 14.sp,
                        color = InkSecondary,
                        modifier = Modifier.padding(bottom = 7.dp),
                    )
                }
                Text(
                    text = s.altitudeM?.let {
                        "FL%03d · %d ft".format((it * 3.28084 / 100).roundToInt(), (it * 3.28084).roundToInt())
                    } ?: "— ft",
                    fontSize = 13.sp,
                    color = InkDim,
                    style = TabularStyle,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        HairlineDivider()
        Spacer(Modifier.height(12.dp))

        // Secondary instrument row: Heading (with directional arrow), Vario, Accuracy, Satellites
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                MicroLabel("ROTTA")
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (s.bearingDeg != null) {
                        HeadingArrowGlyph(s.bearingDeg, AccentSky, Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        text = s.bearingDeg?.let { "${it.roundToInt()}° ${compass(it)}" } ?: "—",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = InkPrimary,
                        style = TabularStyle,
                    )
                }
            }
            MetricCell(
                label = "VARIO",
                value = s.gnssVsFpm?.let { "%+d".format(it.roundToInt()) } ?: "—",
                unit = if (s.gnssVsFpm != null) " fpm" else "",
                color = vsColor(s.gnssVsFpm),
                align = Alignment.CenterHorizontally,
            )
            MetricCell(
                label = "PRECISIONE",
                value = s.hAccM?.let { "±${it.roundToInt()} m" } ?: "—",
                color = accColor(s.hAccM),
                align = Alignment.CenterHorizontally,
            )
            MetricCell(
                label = "SATELLITI",
                value = "${s.satsUsed}/${s.satsInView}",
                color = satColor(s.satsUsed),
                align = Alignment.End,
            )
        }

        // Coordinates footer row
        val lat = if (s.hasFix) s.latitude else est?.lat ?: s.latitude
        val lon = if (s.hasFix) s.longitude else est?.lon ?: s.longitude
        if (lat != null && lon != null) {
            Spacer(Modifier.height(12.dp))
            HairlineDivider()
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = latLon(lat, lon),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    color = if (stale) InkSecondary else InkPrimary,
                    style = TabularStyle,
                    modifier = Modifier.weight(1f),
                )
                if (s.vAccM != null) {
                    Text(
                        text = "V ±${s.vAccM.roundToInt()} m",
                        fontSize = 11.sp,
                        color = InkDim,
                        style = TabularStyle,
                    )
                }
            }
        }
        if (est != null) {
            Text(
                text = "Dead reckoning da ${FlightMonitor.ageWords(est.ageS)} fa (stessa velocità e rotta, incertezza +10 m/s).",
                fontSize = 11.sp,
                color = AccentAmber,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun FlightPhasePanel(s: FlightMonitor.State) {
    val f = s.flight
    val timeTag = f.takeoffUtcMs?.let {
        "Decollo " + hhmm(it) + (f.landingUtcMs?.let { l -> " · Atterraggio " + hhmm(l) } ?: "")
    }
    SurfacePanel(title = "FASI DEL VOLO", trailing = timeTag) {
        val order = remember {
            listOf(Phase.RULLAGGIO, Phase.DECOLLO, Phase.SALITA, Phase.CROCIERA, Phase.DISCESA, Phase.ATTERRATO)
        }
        val activeIdx = order.indexOf(f.phase)
        val seen = f.events.map { it.first }.toSet()

        // Flighty-inspired continuous progress track (nodes aligned to exact center of each label column)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
        ) {
            val y = size.height / 2f
            val n = order.size
            val cellW = size.width / n
            val startX = cellW * 0.5f
            val endX = size.width - cellW * 0.5f
            // Background track
            drawLine(Hairline, Offset(startX, y), Offset(endX, y), strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
            // Active progress track
            if (activeIdx > 0) {
                val activeX = cellW * (activeIdx + 0.5f)
                drawLine(
                    brush = Brush.horizontalGradient(listOf(AccentSky.copy(alpha = 0.5f), AccentSky), startX, activeX),
                    start = Offset(startX, y),
                    end = Offset(activeX, y),
                    strokeWidth = 3.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            for (i in 0 until n) {
                val x = cellW * (i + 0.5f)
                val isCurrent = i == activeIdx
                val isDone = order[i] in seen && !isCurrent
                when {
                    isCurrent -> {
                        drawCircle(AccentSky.copy(alpha = 0.22f), 11.dp.toPx(), Offset(x, y))
                        drawCircle(AccentSky, 5.5.dp.toPx(), Offset(x, y))
                        drawCircle(Color.White, 2.dp.toPx(), Offset(x, y))
                    }
                    isDone -> {
                        drawCircle(AccentSky, 4.dp.toPx(), Offset(x, y))
                    }
                    else -> {
                        drawCircle(Surface1, 4.dp.toPx(), Offset(x, y))
                        drawCircle(Hairline, 4.dp.toPx(), Offset(x, y), style = Stroke(1.5.dp.toPx()))
                    }
                }
            }
        }
        // Labels aligned under nodes
        Row(Modifier.fillMaxWidth()) {
            for (ph in order) {
                val isCurrent = ph == f.phase
                val isDone = ph in seen && !isCurrent
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        text = ph.shortLabel,
                        fontSize = 11.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isCurrent -> AccentSky
                            isDone -> InkPrimary
                            else -> InkDim
                        },
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        HairlineDivider()
        Spacer(Modifier.height(12.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MetricCell("FASE", f.phase.label, color = if (f.phase == Phase.FERMO) InkSecondary else AccentSky)
            MetricCell("IN VOLO", if (f.airborneS > 0) durationText(f.airborneS) else "—", align = Alignment.CenterHorizontally)
            MetricCell("PERCORSI", if (f.distanceKm > 0.05) "%.0f km".format(f.distanceKm) else "—", align = Alignment.CenterHorizontally)
            MetricCell("MAX", f.maxAltM?.let { "FL%03d".format((it * 3.28084 / 100).roundToInt()) } ?: "—", align = Alignment.End)
        }
    }
}

@Composable
private fun CabinPanel(s: FlightMonitor.State) {
    SurfacePanel(
        title = "CABINA · BAROMETRO",
        trailing = s.pressureHpa?.let { "%.1f hPa".format(it) },
    ) {
        if (s.cabinAltFt == null) {
            Text(
                if (s.hasBarometer) "In attesa del barometro…" else "Barometro non disponibile su questo dispositivo.",
                fontSize = 13.sp, color = InkSecondary,
            )
            return@SurfacePanel
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                MicroLabel("QUOTA CABINA")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = "${s.cabinAltFt.roundToInt()}",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = cabinColor(s.cabinAltFt),
                        style = TabularStyle,
                    )
                    Text(" ft", fontSize = 13.sp, color = InkSecondary, modifier = Modifier.padding(bottom = 5.dp))
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                MicroLabel("VARIO CABINA")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = s.cabinVsFpm?.let { "%+d".format(it.roundToInt()) } ?: "—",
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        color = vsColor(s.cabinVsFpm),
                        style = TabularStyle,
                    )
                    Text(" fpm", fontSize = 13.sp, color = InkSecondary, modifier = Modifier.padding(bottom = 5.dp))
                }
            }
        }
        if (s.deltaPsi != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Differenziale pressurizzazione: %.1f psi".format(s.deltaPsi),
                fontSize = 12.sp,
                color = AccentViolet,
                fontWeight = FontWeight.Medium,
                style = TabularStyle,
            )
        }
        Spacer(Modifier.height(10.dp))
        TelemetryChart(
            series = listOf(s.history.map { it.cabinAltFt } to AccentViolet),
            min = 0f,
            max = 12_000f,
            guides = listOf(0f to "0", 6_000f to "6k", 8_000f to "", 12_000f to "12k"),
            fillFirst = true,
            height = 80.dp,
        )
    }
}

@Composable
private fun IntegritySummaryStrip(s: FlightMonitor.State, onClick: () -> Unit) {
    val sp = s.spoof
    val col = when (sp.level) {
        2 -> AccentViolet
        1 -> AccentAmber
        else -> AccentEmerald
    }
    val osnmaTag = when (sp.osnma?.main) {
        "AUTHENTICATED" -> "OSNMA ✓ ${sp.osnma.authenticatedSats}"
        "IN_PROGRESS" -> "OSNMA…"
        else -> null
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (sp.level > 0) col.copy(alpha = 0.12f) else Surface1)
            .border(1.dp, if (sp.level > 0) col.copy(alpha = 0.45f) else Hairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusGlyph(level = if (sp.level == 2) 3 else sp.level, color = col, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(sp.summary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary)
            val failing = sp.checks.filter { it.ok == false }
            val sub = if (failing.isNotEmpty()) {
                failing.joinToString(" · ") { it.name }
            } else {
                "Controlli spoofing & Galileo OSNMA · tocca per dettagli"
            }
            Text(sub, fontSize = 12.sp, color = if (failing.isNotEmpty()) col else InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (osnmaTag != null) {
            Spacer(Modifier.width(8.dp))
            StatusChip(osnmaTag, if (sp.osnma?.main == "AUTHENTICATED") AccentEmerald else InkSecondary)
        }
        Spacer(Modifier.width(6.dp))
        ChevronRightGlyph(InkDim, Modifier.size(14.dp))
    }
}

// ---------------------------------------------------------------- TAB 2: CIELO & RF

@Composable
private fun CieloRfTab(s: FlightMonitor.State) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SkyPanel(s)
        SignalPanel(s)
        ChartsPanel(s)
        SpoofDetailPanel(s)
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun SkyPanel(s: FlightMonitor.State) {
    val heading = s.headingDeg
    SurfacePanel(
        title = "CIELO E FINESTRINO",
        trailing = if (heading != null) "Muso in alto · ${heading.roundToInt()}°" else "Nord in alto",
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SkyPlot(s.sky, heading, Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f))
        }
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot(filled = true, ring = false, text = "Usato")
            LegendDot(filled = false, ring = false, text = "Visto")
            LegendDot(filled = true, ring = true, text = "L5")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(AccentSky.copy(alpha = 0.25f), RoundedCornerShape(3.dp)))
                Text(" Finestrino", fontSize = 11.sp, color = InkSecondary)
            }
        }
        Spacer(Modifier.height(12.dp))
        HairlineDivider()
        Spacer(Modifier.height(10.dp))
        val side = s.windowSide
        if (side == null) {
            Text(
                "Il confronto sinistra/destra si attiva sopra i 20 km/h (rotta stabile).",
                fontSize = 12.sp,
                color = InkSecondary,
            )
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideMetric("SINISTRA", side.leftCount, side.leftCn0, side.leftCount > side.rightCount, Modifier.weight(1f))
                SideMetric("DESTRA", side.rightCount, side.rightCn0, side.rightCount > side.leftCount, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text(side.verdict, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary)
        }
    }
}

@Composable
private fun SideMetric(title: String, count: Int, cn0: Float, best: Boolean, modifier: Modifier) {
    val c = when {
        count >= 5 -> AccentEmerald
        count >= 3 -> AccentAmber
        else -> AccentCrimson
    }
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (best) c.copy(alpha = 0.12f) else Surface2.copy(alpha = 0.6f))
            .border(1.dp, if (best) c.copy(alpha = 0.45f) else Color.Transparent, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        MicroLabel(title)
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$count", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = c, style = TabularStyle)
            Text(" sat", fontSize = 12.sp, color = InkSecondary, modifier = Modifier.padding(bottom = 4.dp))
        }
        Text(
            text = if (cn0 > 0f) "%.0f dB-Hz".format(cn0) else "nessuno",
            fontSize = 12.sp,
            color = cn0Color(cn0),
            style = TabularStyle,
        )
    }
}

@Composable
private fun SkyPlot(sats: List<SkySat>, heading: Float?, modifier: Modifier) {
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
    }
    val ringLabelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
        }
    }
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = min(size.width, size.height) / 2f - 22.dp.toPx()
        val rot = heading ?: 0f
        fun radius(el: Float) = r * (90f - el.coerceIn(-20f, 90f)) / 90f
        fun point(az: Float, el: Float): Offset {
            val a = Math.toRadians((az - rot).toDouble())
            val rr = radius(el)
            return Offset(c.x + rr * sin(a).toFloat(), c.y - rr * cos(a).toFloat())
        }

        // Subtle radar disc background
        drawCircle(Color(0xFF0E1117), r, c)

        // Window-visible elevation band: 5°–60°
        val bandOuter = radius(5f)
        val bandInner = radius(60f)
        val bandColor = AccentSky.copy(alpha = 0.13f)
        if (heading != null) {
            for (start in listOf(15f, 195f)) {
                drawArc(
                    color = bandColor,
                    startAngle = start - 90f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(c.x - (bandOuter + bandInner) / 2, c.y - (bandOuter + bandInner) / 2),
                    size = Size(bandOuter + bandInner, bandOuter + bandInner),
                    style = Stroke(width = bandOuter - bandInner),
                )
            }
        } else {
            drawCircle(bandColor, (bandOuter + bandInner) / 2, c, style = Stroke(width = bandOuter - bandInner))
        }

        // Rings at 0°, 30°, 60° and rotating compass crosshairs
        val grid = InkPrimary.copy(alpha = 0.13f)
        for (el in listOf(0f, 30f, 60f)) {
            drawCircle(if (el == 0f) Hairline else grid, radius(el), c, style = Stroke(1.dp.toPx()))
        }
        rotate(-rot, c) {
            drawLine(grid, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.dp.toPx())
            drawLine(grid, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.dp.toPx())
        }

        // Subtle elevation labels
        for (el in listOf(30, 60)) {
            text("${el}°", Offset(c.x + 4.dp.toPx(), c.y - radius(el.toFloat()) + 10.dp.toPx()), 9.sp, InkDim, ringLabelPaint)
        }

        // Cardinal points outside horizon ring
        for ((az, name) in listOf(0f to "N", 90f to "E", 180f to "S", 270f to "O")) {
            val p = point(az, -10f)
            text(name, Offset(p.x, p.y + 4.dp.toPx()), 11.sp, if (name == "N") AccentCrimson else InkSecondary, paint)
        }

        // Aircraft silhouette nose-up + SX/DX inside the window bands
        if (heading != null) {
            drawAircraft(c, 15.dp.toPx(), InkPrimary)
            val labelR = (bandOuter + bandInner) / 2f
            text("SX", Offset(c.x - labelR, c.y + 4.dp.toPx()), 10.sp, AccentSky.copy(alpha = 0.7f), paint)
            text("DX", Offset(c.x + labelR, c.y + 4.dp.toPx()), 10.sp, AccentSky.copy(alpha = 0.7f), paint)
        } else {
            drawCircle(InkSecondary, 3.dp.toPx(), c)
        }

        // Satellites (weakest first so strong/used stay clearly legible on top)
        val dot = 9.dp.toPx()
        for (sat in sats.sortedBy { it.cn0 }) {
            val p = point(sat.azimuthDeg, sat.elevationDeg)
            val col = cn0Color(sat.cn0)
            if (sat.hasL5) drawCircle(AccentAmber, dot + 3.dp.toPx(), p, style = Stroke(1.8.dp.toPx()))
            if (sat.used) {
                drawCircle(col, dot, p)
            } else {
                drawCircle(Color(0xFF0E1117), dot, p)
                drawCircle(col, dot, p, style = Stroke(1.8.dp.toPx()))
            }
            text(sat.gnss, Offset(p.x, p.y + 3.5.dp.toPx()), 9.5.sp, if (sat.used) BgDeep else col, paint)
        }
    }
}

@Composable
private fun SignalPanel(s: FlightMonitor.State) {
    SurfacePanel(title = "SEGNALE PER BANDA", trailing = "Media top 4") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BandBlock("L1 · E1 · B1", AccentSky, s.l1, s.agcFrozen, Modifier.weight(1f))
            BandBlock("L5 · E5a · B2a", AccentAmber, s.l5, s.agcFrozen, Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        HairlineDivider()
        Spacer(Modifier.height(12.dp))
        MicroLabel("PICCO PER COSTELLAZIONE (dB-Hz)")
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((key, name) in listOf("G" to "GPS", "E" to "Galileo", "R" to "GLO", "C" to "BeiDou")) {
                val v = s.cn0MaxByGnss[key] ?: 0f
                val c = cn0Color(v)
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Surface2.copy(alpha = 0.7f))
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(name, fontSize = 11.sp, color = InkSecondary, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (v > 0f) "%.0f".format(v) else "—",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c,
                        style = TabularStyle,
                    )
                    Spacer(Modifier.height(4.dp))
                    SignalBar(v, 10f, 50f, c)
                }
            }
        }
        val note = when {
            s.agcFrozen -> "AGC hardware fisso: il rilevamento disturbi usa i cali improvvisi C/N0 (cali visti: ${s.dropCount})."
            !s.agcAvailable -> "AGC non ricevuto: verifica tracciamento attivo e misure grezze."
            else -> null
        }
        if (note != null) {
            Spacer(Modifier.height(10.dp))
            Text(note, fontSize = 12.sp, color = InkSecondary)
        }
    }
}

@Composable
private fun BandBlock(title: String, bandAccent: Color, b: FlightMonitor.BandStats, agcFrozen: Boolean, modifier: Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Surface2.copy(alpha = 0.55f))
            .padding(11.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).background(bandAccent, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(title, color = InkPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = if (b.cn0Top4 > 0f) "%.1f".format(b.cn0Top4) else "—",
                color = cn0Color(b.cn0Top4),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                style = TabularStyle,
            )
            Text(" dB-Hz", fontSize = 11.sp, color = InkSecondary, modifier = Modifier.padding(bottom = 4.dp))
        }
        Spacer(Modifier.height(5.dp))
        SignalBar(b.cn0Top4, 10f, 50f, cn0Color(b.cn0Top4))
        Spacer(Modifier.height(7.dp))
        Text("Satelliti ${b.used} / ${b.inView}", fontSize = 12.sp, color = InkSecondary, style = TabularStyle)
        val (agcText, agcCol) = when {
            agcFrozen -> ("AGC fisso " + (b.agcDb?.let { "%.1f".format(it) } ?: "—")) to InkDim
            b.agcDeltaDb != null -> "AGC %+.1f dB".format(b.agcDeltaDb) to agcColor(b.agcDeltaDb)
            else -> ("AGC " + (b.agcDb?.let { "%.1f dB · rif…".format(it) } ?: "—")) to InkDim
        }
        Text(agcText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = agcCol, style = TabularStyle)
    }
}

@Composable
private fun ChartsPanel(s: FlightMonitor.State) {
    SurfacePanel(title = "ANDAMENTO · ULTIMI 15 MIN") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(AccentSky, CircleShape))
            Text(" L1    ", fontSize = 12.sp, color = InkSecondary)
            Box(Modifier.size(8.dp).background(AccentAmber, CircleShape))
            Text(" L5", fontSize = 12.sp, color = InkSecondary)
            Spacer(Modifier.weight(1f))
            Text("C/N0 (dB-Hz)", fontSize = 11.sp, color = InkDim)
        }
        Spacer(Modifier.height(6.dp))
        TelemetryChart(
            series = listOf(
                s.history.map { it.cn0L1.takeIf { v -> v > 0f } } to AccentSky,
                s.history.map { it.cn0L5.takeIf { v -> v > 0f } } to AccentAmber,
            ),
            min = 10f,
            max = 50f,
            guides = listOf(10f to "10", 25f to "25", 35f to "35", 50f to "50"),
            fillFirst = true,
            height = 92.dp,
        )
        Spacer(Modifier.height(14.dp))
        if (s.agcAvailable && !s.agcFrozen) {
            Row(Modifier.fillMaxWidth()) {
                Text("AGC delta rispetto al riferimento", fontSize = 12.sp, color = InkSecondary, modifier = Modifier.weight(1f))
                Text("dB", fontSize = 11.sp, color = InkDim)
            }
            Spacer(Modifier.height(6.dp))
            TelemetryChart(
                series = listOf(
                    s.history.map { it.agcDeltaL1 } to AccentSky,
                    s.history.map { it.agcDeltaL5 } to AccentAmber,
                ),
                min = -12f,
                max = 3f,
                guides = listOf(-12f to "-12", -6f to "-6", -3f to "-3", 0f to "0"),
                fillFirst = false,
                height = 84.dp,
            )
        } else {
            val top = max(12f, (s.history.maxOfOrNull { it.used } ?: 0).toFloat())
            Row(Modifier.fillMaxWidth()) {
                Text("Satelliti usati nel fix", fontSize = 12.sp, color = InkSecondary, modifier = Modifier.weight(1f))
                Text("0–${top.roundToInt()}", fontSize = 11.sp, color = InkDim, style = TabularStyle)
            }
            Spacer(Modifier.height(6.dp))
            TelemetryChart(
                series = listOf(s.history.map { it.used.toFloat() } to AccentEmerald),
                min = 0f,
                max = top,
                guides = listOf(0f to "0", 4f to "4", 8f to "8", top to "${top.roundToInt()}"),
                fillFirst = true,
                height = 84.dp,
            )
        }
    }
}

@Composable
private fun SpoofDetailPanel(s: FlightMonitor.State) {
    val sp = s.spoof
    val col = when (sp.level) {
        2 -> AccentViolet
        1 -> AccentAmber
        else -> AccentEmerald
    }
    SurfacePanel(title = "AFFIDABILITÀ & OSNMA", trailing = "Score ${sp.score}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusGlyph(level = if (sp.level == 2) 3 else sp.level, color = col, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(sp.summary, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = col)
        }
        Spacer(Modifier.height(10.dp))
        sp.checks.forEachIndexed { idx, c ->
            if (idx > 0) HairlineDivider(Modifier.padding(vertical = 7.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val icColor = when (c.ok) {
                    true -> AccentEmerald
                    false -> if (sp.level == 2) AccentViolet else AccentAmber
                    null -> InkDim
                }
                CheckGlyph(ok = c.ok, color = icColor, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                    Text(c.detail, fontSize = 12.sp, color = if (c.ok == false) icColor else InkSecondary)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Galileo OSNMA autentica crittograficamente le effemeridi: se la firma torna, il segnale Galileo non è falsificato.",
            fontSize = 11.sp,
            color = InkDim,
        )
    }
}

// ---------------------------------------------------------------- TAB 3: TRACCIA & LOG

@Composable
private fun TracciaLogTab(
    s: FlightMonitor.State,
    keepScreenOn: Boolean,
    runInBackgroundEnabled: Boolean,
    canShareCsv: Boolean,
    onToggleLogging: () -> Unit,
    onResetReference: () -> Unit,
    onToggleScreenOn: () -> Unit,
    onToggleAutoLog: () -> Unit,
    onToggleRunInBackground: () -> Unit,
    onShareCsv: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TrackPanel(s)
        RecorderPanel(
            s = s,
            keepScreenOn = keepScreenOn,
            runInBackgroundEnabled = runInBackgroundEnabled,
            canShareCsv = canShareCsv,
            onToggleLogging = onToggleLogging,
            onResetReference = onResetReference,
            onToggleScreenOn = onToggleScreenOn,
            onToggleAutoLog = onToggleAutoLog,
            onToggleRunInBackground = onToggleRunInBackground,
            onShareCsv = onShareCsv,
        )
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun TrackPanel(s: FlightMonitor.State) {
    val pts = s.track
    val km = trackSpanKm(pts)
    SurfacePanel(
        title = "TRACCIA OFFLINE",
        trailing = if (pts.size >= 2) "Lato ≈ %.1f km · ${pts.size} pt".format(Locale.ITALY, km) else null,
    ) {
        if (pts.size < 2) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0E1117)),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val gridCol = Hairline.copy(alpha = 0.4f)
                    for (i in 1..3) {
                        drawLine(gridCol, Offset(size.width * i / 4f, 0f), Offset(size.width * i / 4f, size.height), 1.dp.toPx())
                        drawLine(gridCol, Offset(0f, size.height * i / 4f), Offset(size.width, size.height * i / 4f), 1.dp.toPx())
                    }
                }
                Text("La traccia compare dopo i primi fix (1 punto ogni 5 s).", fontSize = 13.sp, color = InkSecondary)
            }
        } else {
            TrackMap(pts, s.estimate, Modifier.fillMaxWidth().height(280.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(14.dp).height(3.dp).background(AccentEmerald, RoundedCornerShape(2.dp)))
                Text(" Segnale", fontSize = 11.sp, color = InkSecondary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(AccentCrimson, CircleShape))
                Text(" Cali (${s.dropCount})", fontSize = 11.sp, color = InkSecondary, style = TabularStyle)
            }
            Text("- - Stimata", fontSize = 11.sp, color = AccentAmber)
        }
    }
}

@Composable
private fun RecorderPanel(
    s: FlightMonitor.State,
    keepScreenOn: Boolean,
    runInBackgroundEnabled: Boolean,
    canShareCsv: Boolean,
    onToggleLogging: () -> Unit,
    onResetReference: () -> Unit,
    onToggleScreenOn: () -> Unit,
    onToggleAutoLog: () -> Unit,
    onToggleRunInBackground: () -> Unit,
    onShareCsv: () -> Unit,
) {
    SurfacePanel(
        title = "REGISTRAZIONE CSV",
        trailing = if (s.autoStarted) "Avviata al decollo" else "1 Hz · 54 colonne",
    ) {
        // Primary Record / Stop CTA
        val ctaBg by animateColorAsState(if (s.logging) AccentCrimson else AccentEmerald, tween(200))
        Button(
            onClick = onToggleLogging,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(backgroundColor = ctaBg, contentColor = BgDeep),
            elevation = ButtonDefaults.elevation(0.dp, 0.dp),
        ) {
            RecButtonGlyph(recording = s.logging, color = if (s.logging) Color.White else BgDeep, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                text = if (s.logging) "Ferma registrazione · ${s.logRows} righe" else "Avvia registrazione CSV",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (s.logging) Color.White else BgDeep,
                style = TabularStyle,
            )
        }

        if (s.logPath != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = s.logPath.substringAfterLast('/'),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = InkPrimary,
            )
        }

        if (canShareCsv) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onShareCsv,
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Hairline),
                colors = ButtonDefaults.outlinedButtonColors(backgroundColor = Surface2, contentColor = InkPrimary),
            ) {
                ShareGlyph(AccentSky, Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Text("Condividi ultimo CSV", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(14.dp))
        HairlineDivider()

        SettingSwitchRow(
            title = "Avvio automatico al decollo",
            subtitle = "Include i 10 min precedenti in memoria e chiude 5 min dopo l'atterraggio.",
            checked = s.autoLog,
            onCheckedChange = { onToggleAutoLog() },
        )
        HairlineDivider()
        SettingSwitchRow(
            title = "GPS in background prima del decollo",
            subtitle = if (runInBackgroundEnabled) {
                "Attivo: rileva il decollo anche a schermo spento."
            } else {
                "Spento: bloccando lo schermo prima del decollo il GPS si ferma."
            },
            subtitleColor = if (runInBackgroundEnabled) InkSecondary else AccentAmber,
            checked = runInBackgroundEnabled,
            onCheckedChange = { onToggleRunInBackground() },
        )
        HairlineDivider()
        SettingSwitchRow(
            title = "Mantieni schermo acceso",
            subtitle = "Impedisce lo spegnimento del display mentre osservi la telemetria.",
            checked = keepScreenOn,
            onCheckedChange = { onToggleScreenOn() },
        )

        if (s.agcAvailable && !s.agcFrozen) {
            HairlineDivider()
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onResetReference,
                modifier = Modifier.fillMaxWidth().height(42.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, Hairline),
                colors = ButtonDefaults.outlinedButtonColors(backgroundColor = Surface2, contentColor = InkPrimary),
            ) {
                Text("Ricalibra riferimento AGC", fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "File in Android/data/…pietro/files/volo · Dati offline Natural Earth & GeoNames (CC-BY 4.0).",
            fontSize = 11.sp,
            color = InkDim,
        )
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitleColor: Color = InkSecondary,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, fontSize = 12.sp, color = subtitleColor, lineHeight = 16.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AccentSky,
                checkedTrackColor = AccentSky.copy(alpha = 0.4f),
                uncheckedThumbColor = InkSecondary,
                uncheckedTrackColor = Surface2,
            ),
        )
    }
}

// ---------------------------------------------------------------- Track & Chart Canvases

private fun trackSpanKm(pts: List<TrackPoint>): Double {
    if (pts.size < 2) return 0.0
    val latMin = pts.minOf { it.lat }
    val latMax = pts.maxOf { it.lat }
    val lonMin = pts.minOf { it.lon }
    val lonMax = pts.maxOf { it.lon }
    val k = cos(Math.toRadians((latMin + latMax) / 2))
    return max((latMax - latMin) * 111.32, (lonMax - lonMin) * 111.32 * k)
}

@Composable
private fun TrackMap(pts: List<TrackPoint>, estimate: Estimate?, modifier: Modifier) {
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 10f)) }
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF0E1117))) {
        val pad = 18.dp.toPx()
        // Subtle radar grid
        val gridCol = Hairline.copy(alpha = 0.45f)
        for (i in 1..3) {
            val gx = size.width * i / 4f
            val gy = size.height * i / 4f
            drawLine(gridCol, Offset(gx, 0f), Offset(gx, size.height), 1.dp.toPx())
            drawLine(gridCol, Offset(0f, gy), Offset(size.width, gy), 1.dp.toPx())
        }

        var latMin = pts.minOf { it.lat }
        var latMax = pts.maxOf { it.lat }
        var lonMin = pts.minOf { it.lon }
        var lonMax = pts.maxOf { it.lon }
        if (estimate != null) {
            latMin = min(latMin, estimate.lat); latMax = max(latMax, estimate.lat)
            lonMin = min(lonMin, estimate.lon); lonMax = max(lonMax, estimate.lon)
        }
        val k = cos(Math.toRadians((latMin + latMax) / 2)).coerceAtLeast(0.01)
        val minSpanDeg = 0.002
        if (latMax - latMin < minSpanDeg) { val m = (latMin + latMax) / 2; latMin = m - minSpanDeg / 2; latMax = m + minSpanDeg / 2 }
        if ((lonMax - lonMin) * k < minSpanDeg) { val m = (lonMin + lonMax) / 2; lonMin = m - minSpanDeg / 2 / k; lonMax = m + minSpanDeg / 2 / k }
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        val scale = min(w / ((lonMax - lonMin) * k), h / (latMax - latMin))
        val ox = pad + (w - (lonMax - lonMin) * k * scale) / 2
        val oy = pad + (h - (latMax - latMin) * scale) / 2
        fun xy(lat: Double, lon: Double) = Offset(
            (ox + (lon - lonMin) * k * scale).toFloat(),
            (oy + (latMax - lat) * scale).toFloat(),
        )

        // Origin marker
        val start = xy(pts.first().lat, pts.first().lon)
        drawCircle(InkDim, 4.dp.toPx(), start)

        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            drawLine(
                color = if (b.estimated) AccentAmber else cn0Color(b.cn0),
                start = xy(a.lat, a.lon),
                end = xy(b.lat, b.lon),
                strokeWidth = 3.5.dp.toPx(),
                cap = StrokeCap.Round,
                pathEffect = if (b.estimated) dash else null,
            )
        }
        for (p in pts) if (p.drop) {
            val o = xy(p.lat, p.lon)
            drawCircle(AccentCrimson, 5.5.dp.toPx(), o)
            drawCircle(Color.White, 5.5.dp.toPx(), o, style = Stroke(1.5.dp.toPx()))
        }
        val last = pts.last()
        val here = if (estimate != null) xy(estimate.lat, estimate.lon) else xy(last.lat, last.lon)
        if (estimate != null) {
            val rPx = (estimate.accuracyM / 111_320.0 * scale).toFloat()
            drawCircle(accColor(estimate.accuracyM).copy(alpha = 0.18f), max(rPx, 10.dp.toPx()), here)
        }
        drawCircle(AccentSky.copy(alpha = 0.25f), 11.dp.toPx(), here)
        drawCircle(Color.White, 6.dp.toPx(), here)
        drawCircle(AccentSky, 3.8.dp.toPx(), here)
    }
}

@Composable
private fun TelemetryChart(
    series: List<Pair<List<Float?>, Color>>,
    min: Float,
    max: Float,
    guides: List<Pair<Float, String>>,
    fillFirst: Boolean,
    height: Dp,
) {
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) }
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.RIGHT
        }
    }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0E1117))
            .padding(top = 6.dp, bottom = 6.dp, start = 4.dp, end = 6.dp)
    ) {
        val leftAxisW = 26.dp.toPx()
        val chartW = (size.width - leftAxisW).coerceAtLeast(1f)
        val h = size.height
        fun y(v: Float) = h - ((v.coerceIn(min, max) - min) / (max - min)) * h

        for ((gVal, gText) in guides) {
            val gy = y(gVal)
            drawLine(Hairline, Offset(leftAxisW, gy), Offset(size.width, gy), strokeWidth = 1.dp.toPx(), pathEffect = dash)
            text(gText, Offset(leftAxisW - 5.dp.toPx(), (gy + 3.dp.toPx()).coerceIn(9.dp.toPx(), h)), 9.sp, InkDim, labelPaint)
        }

        val slots = 15 * 60
        series.forEachIndexed { idx, (values, color) ->
            if (values.isEmpty()) return@forEachIndexed
            val start = slots - values.size
            val strokePath = Path()
            val fillPath = Path()
            var penDown = false
            var segStartX = 0f
            var lastX = 0f

            fun closeFillSegment() {
                if (fillFirst && idx == 0 && penDown) {
                    fillPath.lineTo(lastX, h)
                    fillPath.lineTo(segStartX, h)
                    fillPath.close()
                }
            }

            values.forEachIndexed { i, v ->
                if (v == null) {
                    closeFillSegment()
                    penDown = false
                } else {
                    val x = leftAxisW + (start + i).toFloat() / (slots - 1) * chartW
                    val py = y(v)
                    if (penDown) {
                        strokePath.lineTo(x, py)
                        if (fillFirst && idx == 0) fillPath.lineTo(x, py)
                    } else {
                        strokePath.moveTo(x, py)
                        if (fillFirst && idx == 0) fillPath.moveTo(x, py)
                        segStartX = x
                    }
                    lastX = x
                    penDown = true
                }
            }
            closeFillSegment()

            if (fillFirst && idx == 0) {
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(listOf(color.copy(alpha = 0.24f), color.copy(alpha = 0.0f))),
                )
            }
            drawPath(
                path = strokePath,
                color = color,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

// ---------------------------------------------------------------- Shared Primitives & Vector Glyphs

@Composable
private fun SurfacePanel(
    title: String? = null,
    trailing: String? = null,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface1)
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MicroLabel(title, Modifier.weight(1f))
                if (trailing != null) {
                    Text(trailing, fontSize = 11.sp, color = InkSecondary, style = TabularStyle)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        content()
    }
}

@Composable
private fun HairlineDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Hairline.copy(alpha = 0.8f)))
}

@Composable
private fun MicroLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = InkSecondary,
        letterSpacing = 0.9.sp,
        modifier = modifier,
    )
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    unit: String = "",
    color: Color = InkPrimary,
    align: Alignment.Horizontal = Alignment.Start,
) {
    Column(horizontalAlignment = align) {
        MicroLabel(label)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color, style = TabularStyle)
            if (unit.isNotEmpty()) Text(unit, fontSize = 11.sp, color = InkDim, modifier = Modifier.padding(bottom = 1.dp))
        }
    }
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.55f), RoundedCornerShape(99.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color, style = TabularStyle)
    }
}

@Composable
private fun SignalBar(value: Float, min: Float, max: Float, color: Color) {
    val frac = ((value - min) / (max - min)).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(BgDeep)
    ) {
        if (frac > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(frac)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(color)
            )
        }
    }
}

@Composable
private fun LegendDot(filled: Boolean, ring: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(13.dp)
                .then(if (ring) Modifier.border(1.5.dp, AccentAmber, CircleShape) else Modifier)
                .padding(2.5.dp)
                .then(
                    if (filled) Modifier.background(AccentEmerald, CircleShape)
                    else Modifier.border(1.5.dp, AccentEmerald, CircleShape)
                )
        )
        Text(" $text", fontSize = 11.sp, color = InkSecondary)
    }
}

// Consistent custom vector glyphs (no Unicode/emoji icons)

@Composable
private fun StatusGlyph(level: Int, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val sw = 1.8.dp.toPx()
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f - sw
        when (level) {
            0 -> {
                drawCircle(color, r, c, style = Stroke(sw))
                val p = Path().apply {
                    moveTo(c.x - r * 0.42f, c.y + r * 0.02f)
                    lineTo(c.x - r * 0.1f, c.y + r * 0.36f)
                    lineTo(c.x + r * 0.45f, c.y - r * 0.32f)
                }
                drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            else -> {
                val p = Path().apply {
                    moveTo(c.x, sw)
                    lineTo(size.width - sw, size.height - sw)
                    lineTo(sw, size.height - sw)
                    close()
                }
                drawPath(p, color, style = Stroke(sw, join = StrokeJoin.Round))
                drawLine(color, Offset(c.x, size.height * 0.38f), Offset(c.x, size.height * 0.64f), sw, StrokeCap.Round)
                drawCircle(color, sw * 0.55f, Offset(c.x, size.height * 0.78f))
            }
        }
    }
}

@Composable
private fun CheckGlyph(ok: Boolean?, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val sw = 1.8.dp.toPx()
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f - sw
        when (ok) {
            true -> {
                val p = Path().apply {
                    moveTo(c.x - r * 0.65f, c.y)
                    lineTo(c.x - r * 0.15f, c.y + r * 0.5f)
                    lineTo(c.x + r * 0.7f, c.y - r * 0.45f)
                }
                drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            false -> {
                drawCircle(color, r, c, style = Stroke(sw))
                drawLine(color, Offset(c.x, c.y - r * 0.45f), Offset(c.x, c.y + r * 0.1f), sw, StrokeCap.Round)
                drawCircle(color, sw * 0.55f, Offset(c.x, c.y + r * 0.45f))
            }
            null -> {
                drawLine(color, Offset(c.x - r * 0.45f, c.y), Offset(c.x + r * 0.45f, c.y), sw, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun HeadingArrowGlyph(deg: Float, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f
        rotate(deg, c) {
            val p = Path().apply {
                moveTo(c.x, c.y - r)
                lineTo(c.x + r * 0.65f, c.y + r * 0.8f)
                lineTo(c.x, c.y + r * 0.4f)
                lineTo(c.x - r * 0.65f, c.y + r * 0.8f)
                close()
            }
            drawPath(p, color)
        }
    }
}

@Composable
private fun ChevronRightGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val sw = 1.8.dp.toPx()
        val p = Path().apply {
            moveTo(size.width * 0.35f, size.height * 0.2f)
            lineTo(size.width * 0.7f, size.height * 0.5f)
            lineTo(size.width * 0.35f, size.height * 0.8f)
        }
        drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
private fun RecButtonGlyph(recording: Boolean, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (recording) {
            val pad = size.minDimension * 0.18f
            drawRoundRect(
                color = color,
                topLeft = Offset(pad, pad),
                size = Size(size.width - 2 * pad, size.height - 2 * pad),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
        } else {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f
            drawCircle(color, r * 0.88f, c, style = Stroke(1.8.dp.toPx()))
            drawCircle(color, r * 0.48f, c)
        }
    }
}

@Composable
private fun ShareGlyph(color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val sw = 1.8.dp.toPx()
        val cx = size.width / 2f
        // Up arrow
        drawLine(color, Offset(cx, size.height * 0.65f), Offset(cx, size.height * 0.14f), sw, StrokeCap.Round)
        val head = Path().apply {
            moveTo(cx - size.width * 0.22f, size.height * 0.34f)
            lineTo(cx, size.height * 0.14f)
            lineTo(cx + size.width * 0.22f, size.height * 0.34f)
        }
        drawPath(head, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // Tray
        val tray = Path().apply {
            moveTo(size.width * 0.18f, size.height * 0.58f)
            lineTo(size.width * 0.18f, size.height * 0.86f)
            lineTo(size.width * 0.82f, size.height * 0.86f)
            lineTo(size.width * 0.82f, size.height * 0.58f)
        }
        drawPath(tray, color, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private fun DrawScope.text(t: String, at: Offset, size: TextUnit, color: Color, paint: Paint) {
    paint.color = color.toArgb()
    paint.textSize = size.toPx()
    drawContext.canvas.nativeCanvas.drawText(t, at.x, at.y, paint)
}

private fun DrawScope.drawAircraft(c: Offset, s: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - s)
        lineTo(c.x + s * 0.12f, c.y - s * 0.6f)
        lineTo(c.x + s * 0.12f, c.y - s * 0.15f)
        lineTo(c.x + s, c.y + s * 0.2f)
        lineTo(c.x + s, c.y + s * 0.35f)
        lineTo(c.x + s * 0.12f, c.y + s * 0.15f)
        lineTo(c.x + s * 0.1f, c.y + s * 0.7f)
        lineTo(c.x + s * 0.4f, c.y + s * 0.9f)
        lineTo(c.x + s * 0.4f, c.y + s)
        lineTo(c.x, c.y + s * 0.9f)
        lineTo(c.x - s * 0.4f, c.y + s)
        lineTo(c.x - s * 0.4f, c.y + s * 0.9f)
        lineTo(c.x - s * 0.1f, c.y + s * 0.7f)
        lineTo(c.x - s * 0.12f, c.y + s * 0.15f)
        lineTo(c.x - s, c.y + s * 0.35f)
        lineTo(c.x - s, c.y + s * 0.2f)
        lineTo(c.x - s * 0.12f, c.y - s * 0.15f)
        lineTo(c.x - s * 0.12f, c.y - s * 0.6f)
        close()
    }
    drawPath(p, color)
}

// ---------------------------------------------------------------- Formatters & Color Scales

private fun satColor(used: Int): Color = when {
    used >= 8 -> AccentEmerald
    used >= 5 -> lerp(AccentAmber, AccentEmerald, (used - 5) / 3f)
    used >= 3 -> lerp(AccentCrimson, AccentAmber, (used - 3) / 2f)
    else -> AccentCrimson
}

private fun vsColor(v: Float?): Color = when {
    v == null -> InkDim
    v > 300f -> AccentEmerald
    v < -300f -> AccentAmber
    else -> InkPrimary
}

private fun cabinColor(ft: Float?): Color = when {
    ft == null -> InkDim
    ft <= 6_500f -> AccentEmerald
    ft <= 8_000f -> lerp(AccentEmerald, AccentAmber, (ft - 6_500f) / 1_500f)
    ft <= 10_000f -> lerp(AccentAmber, AccentCrimson, (ft - 8_000f) / 2_000f)
    else -> AccentCrimson
}

private fun latLon(lat: Double, lon: Double): String =
    "%.5f %s  %.5f %s".format(Locale.US, abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "O")

private fun compass(deg: Float): String {
    val names = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
    return names[(((deg % 360f) + 360f) % 360f / 45f + 0.5f).toInt() % 8]
}

private fun compassIt(deg: Double): String {
    val names = listOf("nord", "nord-est", "est", "sud-est", "sud", "sud-ovest", "ovest", "nord-ovest")
    return names[(((deg % 360.0) + 360.0) % 360.0 / 45.0 + 0.5).toInt() % 8]
}

private fun ageText(s: Int): String = when {
    s < 5 -> "ora"
    s < 120 -> "$s s"
    s < 7200 -> "${s / 60} min"
    else -> "${s / 3600} h"
}

private fun hhmm(utcMs: Long): String =
    java.text.SimpleDateFormat("HH:mm", Locale.ITALY).format(java.util.Date(utcMs))

private fun durationText(s: Int): String =
    if (s < 3600) "${s / 60} min" else "%d h %02d".format(s / 3600, (s % 3600) / 60)
