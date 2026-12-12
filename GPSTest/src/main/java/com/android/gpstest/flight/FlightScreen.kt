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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

// ---- palette: value colours (green → amber → red) plus one hue per band ----
private val Red = Color(0xFFE5484D)
private val Amber = Color(0xFFF5A524)
private val Green = Color(0xFF30A46C)
private val L1Color = Color(0xFF3E9BFF)
private val L5Color = Color(0xFFFF7A1A)
private val Muted = Color(0xFF8B8D98)
private val Card = Color(0xFF1C1D21)
private val CardLine = Color(0xFF2B2D33)
private val Ink = Color(0xFFEDEEF0)
private val Purple = Color(0xFF8E4EC6)

/** Green from 40 dB-Hz up, amber around 30, red below 22 */
fun cn0Color(cn0: Float): Color = when {
    cn0 <= 0f -> Muted
    cn0 >= 40f -> Green
    cn0 >= 30f -> lerp(Amber, Green, (cn0 - 30f) / 10f)
    cn0 >= 22f -> lerp(Red, Amber, (cn0 - 22f) / 8f)
    else -> Red
}

/** AGC delta: 0 dB green, -3 amber, -6 and below red */
fun agcColor(delta: Float?): Color = when {
    delta == null -> Muted
    delta >= -1f -> Green
    delta >= -3f -> lerp(Amber, Green, (delta + 3f) / 2f)
    delta >= -6f -> lerp(Red, Amber, (delta + 6f) / 3f)
    else -> Red
}

/** Position uncertainty: green up to 30 m, red from 300 m */
fun accColor(m: Float?): Color = when {
    m == null -> Muted
    m <= 30f -> Green
    m <= 100f -> lerp(Green, Amber, (m - 30f) / 70f)
    m <= 300f -> lerp(Amber, Red, (m - 100f) / 200f)
    else -> Red
}

private fun alertColor(level: Int) = when (level) {
    3 -> Purple
    2 -> Red
    1 -> Amber
    else -> Green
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
    Column(
        modifier = Modifier
            .background(Color(0xFF111214))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        AlertBanner(state.alert)
        Gap()
        HeroCard(state)
        Gap()
        PhaseCard(state)
        Gap()
        SpoofCard(state)
        Gap()
        SkyCard(state)
        Gap()
        SignalCard(state)
        Gap()
        CabinCard(state)
        Gap()
        TrackCard(state)
        Gap()
        ChartsCard(state)
        Gap()
        ControlsCard(
            state, keepScreenOn, runInBackgroundEnabled, canShareCsv,
            onToggleLogging, onResetReference, onToggleScreenOn,
            onToggleAutoLog, onToggleRunInBackground, onShareCsv,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Gap() = Spacer(Modifier.height(10.dp))

@Composable
private fun Panel(title: String? = null, trailing: String? = null, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Card, RoundedCornerShape(14.dp))
            .border(1.dp, CardLine, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        if (title != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(title, Modifier.weight(1f))
                if (trailing != null) Text(trailing, fontSize = 11.sp, color = Muted)
            }
            Spacer(Modifier.height(8.dp))
        }
        content()
    }
}

@Composable
private fun AlertBanner(alert: FlightMonitor.Alert) {
    val bg = alertColor(alert.level)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (alert.level == 1) Color(0xFF1A1A1A) else Color.White
        Box(Modifier.size(10.dp).background(fg, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(alert.text, color = fg, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 20.sp)
    }
}

// ---------------------------------------------------------------- hero

@Composable
private fun HeroCard(s: FlightMonitor.State) {
    val est = s.estimate
    val stale = !s.hasFix
    val valueColor = if (stale) Muted else Ink
    Panel {
        OverflightBlock(s.overflight)
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Label("VELOCITÀ")
                Row(verticalAlignment = Alignment.Bottom) {
                    BigNumber(s.speedKmh?.roundToInt()?.toString() ?: "—", valueColor)
                    UnitText(" km/h")
                }
                Text(
                    s.speedKmh?.let { "${(it / 1.852f).roundToInt()} kt" } ?: " ",
                    fontSize = 13.sp, color = Muted, fontFamily = FontFamily.Monospace,
                )
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Label("QUOTA")
                Row(verticalAlignment = Alignment.Bottom) {
                    BigNumber(s.altitudeM?.roundToInt()?.toString() ?: "—", valueColor)
                    UnitText(" m")
                }
                Text(
                    s.altitudeM?.let { "FL%03d · %d ft".format((it * 3.28084 / 100).roundToInt(), (it * 3.28084).roundToInt()) } ?: " ",
                    fontSize = 13.sp, color = Muted, fontFamily = FontFamily.Monospace,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("Rotta", s.bearingDeg?.let { "${it.roundToInt()}° ${compass(it)}" } ?: "—")
            Stat("Precisione", s.hAccM?.let { "±${it.roundToInt()} m" } ?: "—", accColor(s.hAccM), Alignment.CenterHorizontally)
            Stat("Satelliti", "${s.satsUsed} / ${s.satsInView}", satColor(s.satsUsed), Alignment.End)
        }
        Spacer(Modifier.height(12.dp))
        // Position line with the fix state
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xFF15161A), RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val lat = if (s.hasFix) s.latitude else est?.lat ?: s.latitude
            val lon = if (s.hasFix) s.longitude else est?.lon ?: s.longitude
            Text(
                if (lat != null && lon != null) latLon(lat, lon) else "nessuna posizione",
                fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = Ink, modifier = Modifier.weight(1f),
            )
            when {
                s.hasFix -> Chip("FIX", Green)
                est != null -> Chip("STIMATA ±${FlightMonitor.roundAcc(est.accuracyM)}", accColor(est.accuracyM))
                s.fixAgeS != null -> Chip("FIX ${ageText(s.fixAgeS)}", Red)
                else -> Chip("NESSUN FIX", Red)
            }
        }
        if (est != null) {
            Text(
                "Stima dall'ultimo fix (${FlightMonitor.ageWords(est.ageS)} fa) con stessa velocità e rotta: " +
                    "l'incertezza cresce di circa 10 m al secondo.",
                fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

private fun satColor(used: Int): Color = when {
    used >= 8 -> Green
    used >= 5 -> lerp(Amber, Green, (used - 5) / 3f)
    used >= 3 -> lerp(Red, Amber, (used - 3) / 2f)
    else -> Red
}

// ---------------------------------------------------------------- sky

@Composable
private fun SkyCard(s: FlightMonitor.State) {
    val heading = s.headingDeg
    Panel("CIELO E FINESTRINO", if (heading != null) "muso in alto · ${heading.roundToInt()}°" else "nord in alto") {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SkyPlot(s.sky, heading, Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            LegendDot(filled = true, ring = false, text = "usato")
            LegendDot(filled = false, ring = false, text = "visto")
            LegendDot(filled = true, ring = true, text = "anche L5")
            Box(Modifier.size(12.dp).background(Color(0x223E9BFF), RoundedCornerShape(3.dp)))
            Text("vista dal finestrino", fontSize = 11.sp, color = Muted)
        }
        Spacer(Modifier.height(10.dp))
        val side = s.windowSide
        if (side == null) {
            Text(
                "Il lato migliore compare quando la rotta è affidabile (sopra i 20 km/h).",
                fontSize = 13.sp, color = Muted,
            )
        } else {
            Row(Modifier.fillMaxWidth()) {
                SideColumn("SINISTRA", side.leftCount, side.leftCn0, side.leftCount > side.rightCount, Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                SideColumn("DESTRA", side.rightCount, side.rightCn0, side.rightCount > side.leftCount, Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Text(side.verdict, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Ink)
        }
    }
}

@Composable
private fun SideColumn(title: String, count: Int, cn0: Float, best: Boolean, modifier: Modifier) {
    val c = when {
        count >= 5 -> Green
        count >= 3 -> Amber
        else -> Red
    }
    Column(
        modifier
            .background(if (best) c.copy(alpha = 0.14f) else Color(0xFF15161A), RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        Label(title)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$count", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = c, fontFamily = FontFamily.Monospace)
            Text(" satelliti", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(bottom = 5.dp))
        }
        Text(
            if (cn0 > 0f) "ricevuti a %.0f dB-Hz".format(cn0) else "nessuno ricevuto",
            fontSize = 12.sp, color = cn0Color(cn0),
        )
    }
}

@Composable
private fun SkyPlot(sats: List<SkySat>, heading: Float?, modifier: Modifier) {
    val ink = Ink
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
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

        // Band a cabin window sees: 5°–60° of elevation, on both sides (not nose/tail) when heading-up
        val bandOuter = radius(5f)
        val bandInner = radius(60f)
        val bandColor = Color(0x223E9BFF)
        if (heading != null) {
            for (start in listOf(15f, 195f)) {
                drawArc(
                    color = bandColor, startAngle = start - 90f, sweepAngle = 150f, useCenter = false,
                    topLeft = Offset(c.x - (bandOuter + bandInner) / 2, c.y - (bandOuter + bandInner) / 2),
                    size = androidx.compose.ui.geometry.Size(bandOuter + bandInner, bandOuter + bandInner),
                    style = Stroke(width = bandOuter - bandInner),
                )
            }
        } else {
            drawCircle(bandColor, (bandOuter + bandInner) / 2, c, style = Stroke(width = bandOuter - bandInner))
        }

        // Rings at 0°, 30°, 60° and the cross
        val grid = ink.copy(alpha = 0.18f)
        for (el in listOf(0f, 30f, 60f)) drawCircle(grid, radius(el), c, style = Stroke(1.dp.toPx()))
        rotate(-rot, c) {
            drawLine(grid, Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1.dp.toPx())
            drawLine(grid, Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1.dp.toPx())
        }

        // Cardinal points (outside the horizon ring)
        for ((az, name) in listOf(0f to "N", 90f to "E", 180f to "S", 270f to "O")) {
            val p = point(az, -10f)
            text(name, Offset(p.x, p.y + 4.dp.toPx()), 12.sp, if (name == "N") Red else ink.copy(alpha = 0.7f), paint)
        }

        // The aircraft, nose up when the heading is known (SX/DX placed inside the band to avoid cardinal overlap)
        if (heading != null) {
            drawAircraft(c, 16.dp.toPx(), ink)
            val labelR = (bandOuter + bandInner) / 2f
            text("SX", Offset(c.x - labelR, c.y + 4.dp.toPx()), 10.sp, Muted, paint)
            text("DX", Offset(c.x + labelR, c.y + 4.dp.toPx()), 10.sp, Muted, paint)
        } else {
            drawCircle(ink.copy(alpha = 0.5f), 3.dp.toPx(), c)
        }

        // Satellites: weakest first so the strong ones stay on top
        val dot = 9.dp.toPx()
        for (sat in sats.sortedBy { it.cn0 }) {
            val p = point(sat.azimuthDeg, sat.elevationDeg)
            val col = cn0Color(sat.cn0)
            if (sat.hasL5) drawCircle(L5Color, dot + 3.dp.toPx(), p, style = Stroke(2.dp.toPx()))
            if (sat.used) {
                drawCircle(col, dot, p)
            } else {
                drawCircle(Card, dot, p)
                drawCircle(col, dot, p, style = Stroke(2.dp.toPx()))
            }
            text(sat.gnss, Offset(p.x, p.y + 3.5.dp.toPx()), 10.sp, if (sat.used) Color(0xFF111214) else col, paint)
        }
    }
}

private fun DrawScope.text(t: String, at: Offset, size: TextUnit, color: Color, paint: Paint) {
    paint.color = color.toArgb()
    paint.textSize = size.toPx()
    drawContext.canvas.nativeCanvas.drawText(t, at.x, at.y, paint)
}

private fun DrawScope.drawAircraft(c: Offset, s: Float, color: Color) {
    val p = Path().apply {
        moveTo(c.x, c.y - s)                       // nose
        lineTo(c.x + s * 0.12f, c.y - s * 0.6f)
        lineTo(c.x + s * 0.12f, c.y - s * 0.15f)
        lineTo(c.x + s, c.y + s * 0.2f)            // right wing
        lineTo(c.x + s, c.y + s * 0.35f)
        lineTo(c.x + s * 0.12f, c.y + s * 0.15f)
        lineTo(c.x + s * 0.1f, c.y + s * 0.7f)
        lineTo(c.x + s * 0.4f, c.y + s * 0.9f)     // tail
        lineTo(c.x + s * 0.4f, c.y + s)
        lineTo(c.x, c.y + s * 0.9f)
        lineTo(c.x - s * 0.4f, c.y + s)
        lineTo(c.x - s * 0.4f, c.y + s * 0.9f)
        lineTo(c.x - s * 0.1f, c.y + s * 0.7f)
        lineTo(c.x - s * 0.12f, c.y + s * 0.15f)
        lineTo(c.x - s, c.y + s * 0.35f)           // left wing
        lineTo(c.x - s, c.y + s * 0.2f)
        lineTo(c.x - s * 0.12f, c.y - s * 0.15f)
        lineTo(c.x - s * 0.12f, c.y - s * 0.6f)
        close()
    }
    drawPath(p, color)
}

@Composable
private fun LegendDot(filled: Boolean, ring: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(14.dp)
                .then(if (ring) Modifier.border(2.dp, L5Color, CircleShape) else Modifier)
                .padding(3.dp)
                .then(
                    if (filled) Modifier.background(Green, CircleShape)
                    else Modifier.border(1.5.dp, Green, CircleShape)
                )
        )
        Text(" $text", fontSize = 11.sp, color = Muted)
    }
}

// ---------------------------------------------------------------- signal

@Composable
private fun SignalCard(s: FlightMonitor.State) {
    Panel("SEGNALE PER BANDA", "media dei 4 migliori") {
        Row(Modifier.fillMaxWidth()) {
            BandColumn("L1 · E1 · B1", L1Color, s.l1, s.agcFrozen, Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            BandColumn("L5 · E5a · B2a", L5Color, s.l5, s.agcFrozen, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Label("SEGNALE MIGLIORE PER COSTELLAZIONE")
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((key, name) in listOf("G" to "GPS", "E" to "Galileo", "R" to "GLONASS", "C" to "BeiDou")) {
                val v = s.cn0MaxByGnss[key] ?: 0f
                Column(
                    Modifier
                        .weight(1f)
                        .background(cn0Color(v).copy(alpha = if (v > 0f) 0.16f else 0.06f), RoundedCornerShape(8.dp))
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(name, fontSize = 11.sp, color = Muted)
                    Text(
                        if (v > 0f) "%.0f".format(v) else "—",
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, color = cn0Color(v), fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
        val note = when {
            s.agcFrozen -> "Questo telefono riporta l'AGC sempre uguale: i disturbi si deducono dal calo " +
                "improvviso di C/N0 su tutti i satelliti insieme (cali visti: ${s.dropCount})."
            !s.agcAvailable -> "AGC non ricevuto: serve il tracciamento attivo e le misure grezze."
            else -> null
        }
        if (note != null) {
            Spacer(Modifier.height(8.dp))
            Text(note, fontSize = 12.sp, color = Muted)
        }
    }
}

@Composable
private fun BandColumn(title: String, color: Color, b: FlightMonitor.BandStats, agcFrozen: Boolean, modifier: Modifier) {
    Column(modifier.background(Color(0xFF15161A), RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text(title, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                if (b.cn0Top4 > 0f) "%.1f".format(b.cn0Top4) else "—",
                color = cn0Color(b.cn0Top4), fontSize = 28.sp, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
            Text(" dB-Hz", fontSize = 11.sp, color = Muted, modifier = Modifier.padding(bottom = 5.dp))
        }
        Gauge(b.cn0Top4, 10f, 50f, cn0Color(b.cn0Top4))
        Spacer(Modifier.height(6.dp))
        Text("satelliti ${b.used} / ${b.inView}", fontSize = 13.sp, color = Ink)
        val agcText: String
        val agcCol: Color
        when {
            agcFrozen -> {
                agcText = "AGC fisso " + (b.agcDb?.let { "%.1f".format(it) } ?: "—")
                agcCol = Muted
            }
            b.agcDeltaDb != null -> {
                agcText = "AGC %+.1f dB".format(b.agcDeltaDb)
                agcCol = agcColor(b.agcDeltaDb)
            }
            else -> {
                agcText = "AGC " + (b.agcDb?.let { "%.1f dB · rif. in corso".format(it) } ?: "—")
                agcCol = Muted
            }
        }
        Text(agcText, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = agcCol)
    }
}

@Composable
private fun Gauge(value: Float, min: Float, max: Float, color: Color) {
    val frac = ((value - min) / (max - min)).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(Color(0xFF2B2D33), RoundedCornerShape(3.dp))
    ) {
        if (frac > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(frac)
                    .height(6.dp)
                    .background(color, RoundedCornerShape(3.dp))
            )
        }
    }
}

// ---------------------------------------------------------------- track

@Composable
private fun TrackCard(s: FlightMonitor.State) {
    val pts = s.track
    val km = trackSpanKm(pts)
    Panel("TRACCIA", if (pts.size >= 2) "≈ ${"%.1f".format(Locale.ITALY, km)} km di lato" else null) {
        if (pts.size < 2) {
            Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                Text("La traccia compare dopo i primi fix (un punto ogni 5 s).", fontSize = 13.sp, color = Muted)
            }
        } else {
            TrackMap(pts, s.estimate, Modifier.fillMaxWidth().height(240.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(18.dp).height(4.dp).background(Green))
            Text("colore = segnale", fontSize = 11.sp, color = Muted)
            Box(Modifier.size(10.dp).background(Red, CircleShape))
            Text("calo (${s.dropCount})", fontSize = 11.sp, color = Muted)
            Text("- - stimata", fontSize = 11.sp, color = Amber)
        }
        Text("Disegnata senza mappa: funziona anche in volo, senza internet.", fontSize = 11.sp, color = Muted)
    }
}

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
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 10f)) }
    Canvas(modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF15161A))) {
        val pad = 14.dp.toPx()
        var latMin = pts.minOf { it.lat }
        var latMax = pts.maxOf { it.lat }
        var lonMin = pts.minOf { it.lon }
        var lonMax = pts.maxOf { it.lon }
        if (estimate != null) {
            latMin = min(latMin, estimate.lat); latMax = max(latMax, estimate.lat)
            lonMin = min(lonMin, estimate.lon); lonMax = max(lonMax, estimate.lon)
        }
        val k = cos(Math.toRadians((latMin + latMax) / 2)).coerceAtLeast(0.01)
        // At least ~200 m of span so a parked phone is not a single exploded point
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

        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            drawLine(
                color = if (b.estimated) Amber else cn0Color(b.cn0),
                start = xy(a.lat, a.lon), end = xy(b.lat, b.lon),
                strokeWidth = 4.dp.toPx(),
                pathEffect = if (b.estimated) dash else null,
            )
        }
        for (p in pts) if (p.drop) {
            val o = xy(p.lat, p.lon)
            drawCircle(Red, 6.dp.toPx(), o)
            drawCircle(Color.White, 6.dp.toPx(), o, style = Stroke(1.5.dp.toPx()))
        }
        val last = pts.last()
        val here = if (estimate != null) xy(estimate.lat, estimate.lon) else xy(last.lat, last.lon)
        if (estimate != null) {
            val rPx = (estimate.accuracyM / 111_320.0 * scale).toFloat()
            drawCircle(accColor(estimate.accuracyM).copy(alpha = 0.18f), max(rPx, 8.dp.toPx()), here)
        }
        drawCircle(Color.White, 7.dp.toPx(), here)
        drawCircle(L1Color, 4.5.dp.toPx(), here)
    }
}

// ---------------------------------------------------------------- charts

@Composable
private fun ChartsCard(s: FlightMonitor.State) {
    Panel("ULTIMI 15 MINUTI") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(14.dp).height(4.dp).background(L1Color))
            Text(" L1   ", fontSize = 12.sp, color = Muted)
            Box(Modifier.width(14.dp).height(4.dp).background(L5Color))
            Text(" L5", fontSize = 12.sp, color = Muted)
        }
        Spacer(Modifier.height(4.dp))
        Text("Segnale (C/N0, 10–50 dB-Hz)", fontSize = 12.sp, color = Muted)
        LineChart(
            series = listOf(
                s.history.map { it.cn0L1.takeIf { v -> v > 0f } } to L1Color,
                s.history.map { it.cn0L5.takeIf { v -> v > 0f } } to L5Color,
            ),
            min = 10f, max = 50f, guides = listOf(25f, 35f),
        )
        Spacer(Modifier.height(8.dp))
        if (s.agcAvailable && !s.agcFrozen) {
            Text("AGC rispetto al riferimento (−12…+3 dB)", fontSize = 12.sp, color = Muted)
            LineChart(
                series = listOf(
                    s.history.map { it.agcDeltaL1 } to L1Color,
                    s.history.map { it.agcDeltaL5 } to L5Color,
                ),
                min = -12f, max = 3f, guides = listOf(0f, -3f, -6f),
            )
        } else {
            val top = max(12f, (s.history.maxOfOrNull { it.used } ?: 0).toFloat())
            Text("Satelliti usati nel fix (0–${top.roundToInt()})", fontSize = 12.sp, color = Muted)
            LineChart(
                series = listOf(s.history.map { it.used.toFloat() } to Green),
                min = 0f, max = top, guides = listOf(4f, 8f),
            )
        }
    }
}

@Composable
private fun LineChart(
    series: List<Pair<List<Float?>, Color>>,
    min: Float,
    max: Float,
    guides: List<Float>,
) {
    val guideColor = Ink.copy(alpha = 0.2f)
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 8f)) }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .padding(vertical = 4.dp)
    ) {
        val w = size.width
        val h = size.height
        fun y(v: Float) = h - ((v.coerceIn(min, max) - min) / (max - min)) * h
        for (g in guides) {
            drawLine(guideColor, Offset(0f, y(g)), Offset(w, y(g)), strokeWidth = 2f, pathEffect = dash)
        }
        val slots = 15 * 60
        for ((values, color) in series) {
            if (values.isEmpty()) continue
            val start = slots - values.size
            val path = Path()
            var penDown = false
            values.forEachIndexed { i, v ->
                if (v == null) {
                    penDown = false
                } else {
                    val x = (start + i).toFloat() / (slots - 1) * w
                    if (penDown) path.lineTo(x, y(v)) else path.moveTo(x, y(v))
                    penDown = true
                }
            }
            drawPath(path, color, style = Stroke(width = 4f))
        }
    }
}

// ---------------------------------------------------------------- controls

@Composable
private fun ControlsCard(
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
    Panel("REGISTRAZIONE", if (s.autoStarted) "partita da sola al decollo" else null) {
        Button(
            onClick = onToggleLogging,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(backgroundColor = if (s.logging) Red else Green),
        ) {
            Text(
                if (s.logging) "● Ferma registrazione · ${s.logRows} righe" else "Registra CSV (1 riga al secondo)",
                color = Color.White, fontWeight = FontWeight.Bold,
            )
        }
        if (s.logPath != null) {
            Text(
                s.logPath.substringAfterLast('/'),
                fontSize = 12.sp, color = Ink, fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Text(
            "Android/data/…pietro/files/volo · durante la registrazione il GPS resta attivo anche a schermo spento. " +
                "Il file comincia con i 10 minuti prima dell'avvio.",
            fontSize = 11.sp, color = Muted,
        )
        if (canShareCsv) {
            Spacer(Modifier.height(8.dp))
            SmallButton("Condividi ultimo CSV", onShareCsv, Modifier.fillMaxWidth())
        }
        Spacer(Modifier.height(10.dp))
        SmallButton(
            if (s.autoLog) "Avvio automatico al decollo: SÌ" else "Avvio automatico al decollo: NO",
            onToggleAutoLog, Modifier.fillMaxWidth(),
        )
        Text(
            "Parte da solo al decollo e si ferma 5 minuti dopo l'atterraggio.",
            fontSize = 11.sp, color = Muted,
        )
        Spacer(Modifier.height(8.dp))
        SmallButton(
            if (runInBackgroundEnabled) "GPS in background (prima del decollo): SÌ" else "GPS in background (prima del decollo): NO",
            onToggleRunInBackground, Modifier.fillMaxWidth(),
        )
        Text(
            if (runInBackgroundEnabled) {
                "Attivo: anche a schermo spento prima del decollo l'app rileva il decollo e tiene i 10 min di memoria."
            } else {
                "Spento: se blocchi lo schermo prima del decollo, il GPS si ferma finché non riapri l'app."
            },
            fontSize = 11.sp, color = if (runInBackgroundEnabled) Muted else Amber,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallButton(if (keepScreenOn) "Schermo acceso: SÌ" else "Schermo acceso: NO", onToggleScreenOn, Modifier.weight(1f))
            if (s.agcAvailable && !s.agcFrozen) {
                SmallButton("Nuovo rif. AGC", onResetReference, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Dati offline: confini e mari Natural Earth, città GeoNames (geonames.org, CC-BY 4.0).",
            fontSize = 10.sp, color = Muted,
        )
    }
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit, modifier: Modifier) {
    OutlinedButton(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF3A3D45)),
        colors = ButtonDefaults.outlinedButtonColors(backgroundColor = Color(0xFF15161A), contentColor = Ink),
    ) {
        Text(text, fontSize = 13.sp)
    }
}

// ---------------------------------------------------------------- bits

@Composable
private fun Label(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Muted, letterSpacing = 1.sp, modifier = modifier)
}

@Composable
private fun BigNumber(text: String, color: Color) {
    Text(text, fontSize = 52.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = color, lineHeight = 54.sp)
}

@Composable
private fun UnitText(text: String) {
    Text(text, fontSize = 16.sp, color = Muted, modifier = Modifier.padding(bottom = 9.dp))
}

@Composable
private fun Stat(label: String, value: String, color: Color = Ink, align: Alignment.Horizontal = Alignment.Start) {
    Column(horizontalAlignment = align) {
        Text(label, fontSize = 11.sp, color = Muted)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

@Composable
private fun Chip(text: String, color: Color, height: Dp = 26.dp) {
    Box(
        Modifier
            .height(height)
            .background(color.copy(alpha = 0.2f), RoundedCornerShape(13.dp))
            .border(1.dp, color, RoundedCornerShape(13.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = color)
    }
}

private fun latLon(lat: Double, lon: Double): String =
    "%.5f %s  %.5f %s".format(Locale.US, abs(lat), if (lat >= 0) "N" else "S", abs(lon), if (lon >= 0) "E" else "O")

private fun compass(deg: Float): String {
    val names = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
    return names[(((deg % 360f) + 360f) % 360f / 45f + 0.5f).toInt() % 8]
}

private fun ageText(s: Int): String = when {
    s < 5 -> "ora"
    s < 120 -> "$s s fa"
    s < 7200 -> "${s / 60} min fa"
    else -> "${s / 3600} h fa"
}


// ---------------------------------------------------------------- overflight

@Composable
private fun OverflightBlock(o: Overflight?) {
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Label("SOTTO DI TE")
        if (o == null) {
            Text("in attesa della posizione…", fontSize = 15.sp, color = Muted)
            return@Column
        }
        Text(
            o.country ?: o.sea ?: "Mare aperto",
            fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (o.country != null) Ink else L1Color,
        )
        val city = o.city
        val km = o.cityDistanceKm
        if (city != null && km != null) {
            val where = if (km < 3) "sopra $city" else "%.0f km a %s di %s".format(km, compassIt(((o.cityBearingDeg ?: 0.0) + 180.0) % 360.0), city)
            val sub = listOfNotNull(o.cityRegion, o.cityCountry.takeIf { it != o.country }).joinToString(", ")
            Text(where + if (sub.isNotEmpty()) " ($sub)" else "", fontSize = 14.sp, color = Muted)
        }
    }
}

/** Direction of the aircraft from the city, Italian compass words */
private fun compassIt(deg: Double): String {
    val names = listOf("nord", "nord-est", "est", "sud-est", "sud", "sud-ovest", "ovest", "nord-ovest")
    return names[(((deg % 360.0) + 360.0) % 360.0 / 45.0 + 0.5).toInt() % 8]
}

// ---------------------------------------------------------------- phases

@Composable
private fun PhaseCard(s: FlightMonitor.State) {
    val f = s.flight
    Panel("VOLO", f.takeoffUtcMs?.let { "decollo " + hhmm(it) + (f.landingUtcMs?.let { l -> " · atterraggio " + hhmm(l) } ?: "") }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            val order = listOf(Phase.RULLAGGIO, Phase.DECOLLO, Phase.SALITA, Phase.CROCIERA, Phase.DISCESA, Phase.ATTERRATO)
            val seen = f.events.map { it.first }.toSet()
            for (ph in order) {
                val current = ph == f.phase
                val done = ph in seen && !current
                val bg = when {
                    current -> L1Color
                    done -> L1Color.copy(alpha = 0.25f)
                    else -> Color(0xFF15161A)
                }
                Box(
                    Modifier.weight(1f).height(30.dp).background(bg, RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (current) ph.label else ph.shortLabel, fontSize = 10.sp,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                        color = if (current) Color.White else if (done) Ink else Muted, maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("Fase", f.phase.label, if (f.phase == Phase.FERMO) Muted else Ink)
            Stat("In volo", if (f.airborneS > 0) durationText(f.airborneS) else "—", Ink, Alignment.CenterHorizontally)
            Stat("Percorsi", if (f.distanceKm > 0.05) "%.0f km".format(f.distanceKm) else "—", Ink, Alignment.End)
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Stat("Vario GNSS", s.gnssVsFpm?.let { "%+d ft/min".format(it.roundToInt()) } ?: "—", vsColor(s.gnssVsFpm))
            Stat("Quota max", f.maxAltM?.let { "${(it * 3.28084).roundToInt()} ft" } ?: "—", Ink, Alignment.CenterHorizontally)
            Stat("Vel. max", f.maxSpeedKmh?.let { "${it.roundToInt()} km/h" } ?: "—", Ink, Alignment.End)
        }
    }
}

private fun vsColor(v: Float?): Color = when {
    v == null -> Muted
    v > 300f -> Green
    v < -300f -> Amber
    else -> Ink
}

private fun hhmm(utcMs: Long): String =
    java.text.SimpleDateFormat("HH:mm", Locale.ITALY).format(java.util.Date(utcMs))

private fun durationText(s: Int): String = if (s < 3600) "${s / 60} min" else "%d h %02d".format(s / 3600, (s % 3600) / 60)

// ---------------------------------------------------------------- spoofing

@Composable
private fun SpoofCard(s: FlightMonitor.State) {
    val sp = s.spoof
    val col = when (sp.level) {
        2 -> Purple
        1 -> Amber
        else -> Green
    }
    Panel("AFFIDABILITÀ POSIZIONE", "punteggio ${sp.score}") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).background(col, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(sp.summary, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = col)
        }
        Spacer(Modifier.height(8.dp))
        for (c in sp.checks) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                val (mark, mc) = when (c.ok) {
                    true -> "✓" to Green
                    false -> "!" to if (sp.level == 2) Purple else Amber
                    null -> "·" to Muted
                }
                Text(mark, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = mc, modifier = Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name, fontSize = 14.sp, color = Ink)
                    Text(c.detail, fontSize = 12.sp, color = if (c.ok == false) mc else Muted)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Lo spoofing manda segnali GPS falsi: la posizione sembra buona ma è sbagliata. " +
                "Galileo OSNMA è l'unico segnale firmato: se la firma torna, la posizione è autentica.",
            fontSize = 11.sp, color = Muted,
        )
    }
}

// ---------------------------------------------------------------- cabin

private fun cabinColor(ft: Float?): Color = when {
    ft == null -> Muted
    ft <= 6_500f -> Green
    ft <= 8_000f -> lerp(Green, Amber, (ft - 6_500f) / 1_500f)
    ft <= 10_000f -> lerp(Amber, Red, (ft - 8_000f) / 2_000f)
    else -> Red
}

@Composable
private fun CabinCard(s: FlightMonitor.State) {
    Panel("CABINA (BAROMETRO)", s.pressureHpa?.let { "%.1f hPa".format(it) }) {
        if (s.cabinAltFt == null) {
            Text("Questo telefono non ha il barometro.", fontSize = 13.sp, color = Muted)
            return@Panel
        }
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Label("QUOTA CABINA")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${s.cabinAltFt.roundToInt()}", fontSize = 36.sp, fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace, color = cabinColor(s.cabinAltFt))
                    UnitText(" ft")
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                Label("VARIO CABINA")
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(s.cabinVsFpm?.let { "%+d".format(it.roundToInt()) } ?: "—", fontSize = 36.sp,
                        fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = vsColor(s.cabinVsFpm))
                    UnitText(" ft/min")
                }
            }
        }
        if (s.deltaPsi != null) {
            Text("Pressurizzazione: %.1f psi tra cabina ed esterno".format(s.deltaPsi), fontSize = 13.sp, color = Ink)
        }
        Spacer(Modifier.height(6.dp))
        Text("Quota cabina, ultimi 15 min (0–12.000 ft)", fontSize = 12.sp, color = Muted)
        LineChart(
            series = listOf(s.history.map { it.cabinAltFt } to Purple),
            min = 0f, max = 12_000f, guides = listOf(6_000f, 8_000f),
        )
        Text(
            "In crociera la cabina sta tra 6.000 e 8.000 ft. Sale e scende con l'aereo, quindi le fasi " +
                "del volo restano giuste anche senza GPS.",
            fontSize = 11.sp, color = Muted,
        )
    }
}
