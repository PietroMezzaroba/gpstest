/*
 * Copyright (C) 2021 Sean J. Barbeau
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
package com.android.gpstest.ui.status

import android.location.Location
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.library.data.FixState
import com.android.gpstest.library.data.OsnmaUiState
import com.android.gpstest.library.model.DilutionOfPrecision
import com.android.gpstest.library.model.GnssType
import com.android.gpstest.library.model.SatelliteMetadata
import com.android.gpstest.library.model.SatelliteStatus
import com.android.gpstest.library.model.SbasType
import com.android.gpstest.library.osnma.OsnmaMark
import com.android.gpstest.library.ui.SignalInfoViewModel
import com.android.gpstest.library.util.CarrierFreqUtils
import com.android.gpstest.library.util.MathUtils
import com.android.gpstest.library.util.PreferenceUtils
import com.android.gpstest.library.util.PreferenceUtils.gnssFilter
import com.android.gpstest.ui.theme.CockpitTokens
import com.android.gpstest.ui.theme.HairlineDivider
import com.android.gpstest.ui.theme.MicroLabel
import com.android.gpstest.ui.theme.SurfacePanel
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/*
 * Schermata Stato in stile Aviation OLED: pannello posizione, pannello Galileo OSNMA e due
 * tabelle (GNSS e SBAS) con intestazione fissa durante lo scorrimento. Tutta la schermata e' un
 * solo LazyColumn: le righe dei satelliti sono "fette" di un unico pannello (alto, centro, basso)
 * cosi' l'intestazione delle colonne puo' restare agganciata in cima (stickyHeader).
 */

// ---- Soglie C/N0 (dB-Hz): >= 35 buono, 25-35 discreto, < 25 debole
private const val CN0_GOOD = 35f
private const val CN0_FAIR = 25f
private const val CN0_BAR_MIN = 10f
private const val CN0_BAR_MAX = 50f

/** Colore semantico del C/N0: verde da 35 dB-Hz, ambra da 25, rosso sotto; grigio senza dato */
private fun cn0Color(cn0: Float): Color = when {
    cn0 == SatelliteStatus.NO_DATA -> CockpitTokens.InkDim
    cn0 >= CN0_GOOD -> CockpitTokens.AccentEmerald
    cn0 >= CN0_FAIR -> CockpitTokens.AccentAmber
    else -> CockpitTokens.AccentCrimson
}

/** Banda L1/E1/B1 in azzurro, L5/E5a/B2a in ambra, le altre (L2, E5b, E6...) neutre */
private fun bandColor(label: String): Color = when (label) {
    "L1", "L1-C", "E1", "B1C", "B1I" -> CockpitTokens.AccentSky
    "L5", "E5", "E5a", "B2a" -> CockpitTokens.AccentAmber
    else -> CockpitTokens.InkSecondary
}

/** Lettera della costellazione davanti al numero del satellite (G05, E12, C32...) */
private fun constellationLetter(type: GnssType): String = when (type) {
    GnssType.NAVSTAR -> "G"
    GnssType.GLONASS -> "R"
    GnssType.QZSS -> "J"
    GnssType.BEIDOU -> "C"
    GnssType.GALILEO -> "E"
    GnssType.IRNSS -> "I"
    GnssType.SBAS -> "S"
    GnssType.UNKNOWN -> "?"
}

// ---- Larghezze delle colonne della tabella (uguali per intestazione e righe)
private val COL_USED = 16.dp
private val COL_FLAG = 42.dp
private val COL_ID = 40.dp
private val COL_BAND = 46.dp
private val COL_CN0_VALUE = 34.dp
private val COL_AE = 26.dp
private val COL_ELEV = 34.dp
private val COL_AZIM = 38.dp
private val ROW_PADDING_H = 12.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StatusScreen(viewModel: SignalInfoViewModel, osnmaState: StateFlow<OsnmaUiState>) {
    //
    // Observe LiveData from ViewModel
    //
    val location: Location by viewModel.location.observeAsState(Location("default"))
    val ttff: String by viewModel.ttff.observeAsState("")
    val altitudeMsl: Double by viewModel.altitudeMsl.observeAsState(Double.NaN)
    val dop: DilutionOfPrecision by viewModel.dop.observeAsState(DilutionOfPrecision(Double.NaN,Double.NaN,Double.NaN))
    val satelliteMetadata: SatelliteMetadata by viewModel.filteredSatelliteMetadata.observeAsState(
        SatelliteMetadata()
    )
    val fixState: FixState by viewModel.fixState.observeAsState(FixState.NotAcquired)
    val gnssStatuses: List<SatelliteStatus> by viewModel.filteredGnssStatuses.observeAsState(emptyList())
    val sbasStatuses: List<SatelliteStatus> by viewModel.filteredSbasStatuses.observeAsState(emptyList())
    val allStatuses: List<SatelliteStatus> by viewModel.allStatuses.observeAsState(emptyList())
    val osnma: OsnmaUiState by osnmaState.collectAsState()

    val osnmaMarks = osnma.status?.takeIf { osnma.enabled }?.marks() ?: emptyMap()
    val filterActive = gnssFilter(app, prefs).isNotEmpty()
    // Risorse (bandiere, sigilli, descrizioni) risolte una volta qui e passate alle righe:
    // nessuna lettura di CompositionLocal dentro gli elementi del LazyColumn
    val icons = rememberSatIcons()
    // Chiavi primitive e uniche per le righe (vedi stableKeys)
    val gnssKeys = remember(gnssStatuses) { stableKeys(gnssStatuses, "g") }
    val sbasKeys = remember(sbasStatuses) { stableKeys(sbasStatuses, "s") }

    // Senza Surface/Card il colore di default del testo sarebbe nero: inchiostro chiaro ovunque
    CompositionLocalProvider(LocalContentColor provides CockpitTokens.InkPrimary) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(CockpitTokens.BgDeep),
            contentPadding = PaddingValues(
                start = CockpitTokens.ScreenPadding,
                end = CockpitTokens.ScreenPadding,
                top = CockpitTokens.ScreenPadding,
                bottom = 28.dp,
            ),
        ) {
            item(key = "location") {
                LocationCard(
                    location,
                    ttff,
                    altitudeMsl,
                    dop,
                    satelliteMetadata,
                    fixState,
                    modifier = Modifier.padding(bottom = CockpitTokens.PanelGap),
                )
            }
            item(key = "osnma") {
                OsnmaCard(osnma, modifier = Modifier.padding(bottom = CockpitTokens.PanelGap))
            }
            if (filterActive) {
                item(key = "filter") {
                    FilterBar(allStatuses.size, satelliteMetadata) {
                        PreferenceUtils.clearGnssFilter(app, prefs)
                    }
                }
            }
            satelliteSection(
                prefix = "gnss",
                title = "SATELLITI GNSS",
                isGnss = true,
                statuses = gnssStatuses,
                keys = gnssKeys,
                osnmaMarks = osnmaMarks,
                icons = icons,
            )
            item(key = "gap-sbas") { Spacer(Modifier.height(CockpitTokens.PanelGap)) }
            satelliteSection(
                prefix = "sbas",
                title = "SATELLITI SBAS",
                isGnss = false,
                statuses = sbasStatuses,
                keys = sbasKeys,
                osnmaMarks = emptyMap(),
                icons = icons,
            )
        }
    }
}

/**
 * Chiavi per il LazyColumn: costellazione, satellite e frequenza portante identificano il
 * segnale. Se un dispositivo riporta due volte lo stesso segnale (senza frequenza), il
 * duplicato riceve un suffisso: chiavi doppie farebbero cadere il LazyColumn.
 */
private fun stableKeys(statuses: List<SatelliteStatus>, prefix: String): List<String> {
    val seen = HashMap<String, Int>(statuses.size * 2)
    return statuses.map { s ->
        val base = "$prefix-${s.gnssType.ordinal}-${s.sbasType.ordinal}-${s.svid}-" +
                s.carrierFrequencyHz.toLong()
        val n = seen[base] ?: 0
        seen[base] = n + 1
        if (n == 0) base else "$base#$n"
    }
}

/**
 * Una tabella satelliti: intestazione fissa (titolo, conteggio in uso, nomi delle colonne),
 * una riga per segnale e il piede con la legenda. La tabella SBAS vuota diventa un pannello
 * compatto con il messaggio "non disponibile", come prima.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.satelliteSection(
    prefix: String,
    title: String,
    isGnss: Boolean,
    statuses: List<SatelliteStatus>,
    keys: List<String>,
    osnmaMarks: Map<Int, OsnmaMark>,
    icons: SatIcons,
) {
    if (!showList(isGnss, statuses)) {
        item(key = "$prefix-empty") { NotAvailablePanel(title, isGnss) }
        return
    }
    val used = statuses.count { it.usedInFix }
    stickyHeader(key = "$prefix-header") {
        SatTableHeader(title, isGnss, used, statuses.size)
    }
    items(count = statuses.size, key = { keys[it] }) { i ->
        val s = statuses[i]
        val mark = if (s.gnssType == GnssType.GALILEO) osnmaMarks[s.svid] else null
        SatRow(s, mark, icons)
    }
    item(key = "$prefix-footer") {
        SatTableFooter(isEmpty = statuses.isEmpty(), isGnss = isGnss)
    }
}

private fun showList(isGnss: Boolean, satStatuses: List<SatelliteStatus>): Boolean {
    return isGnss ||
            (!isGnss && satStatuses.isNotEmpty())
}

// ---------------------------------------------------------------- fette di pannello

private enum class Slice { TOP, MIDDLE, BOTTOM }

private val SliceTopShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
private val SliceBottomShape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)

/**
 * Disegna una fetta di [SurfacePanel] (fondo Surface1 e bordo Hairline da 1 dp) per comporre un
 * pannello unico da piu' elementi del LazyColumn: la fetta alta ha gli angoli superiori
 * arrotondati, quella bassa gli inferiori, quelle centrali solo i lati.
 */
private fun Modifier.panelSlice(slice: Slice): Modifier = this
    .background(
        CockpitTokens.Surface1,
        when (slice) {
            Slice.TOP -> SliceTopShape
            Slice.MIDDLE -> RectangleShape
            Slice.BOTTOM -> SliceBottomShape
        }
    )
    .drawWithCache {
        val sw = 1.dp.toPx()
        val half = sw / 2f
        val r = 16.dp.toPx()
        val stroke = Stroke(sw)
        val color = CockpitTokens.Hairline
        onDrawBehind {
            when (slice) {
                Slice.MIDDLE -> {
                    drawLine(color, Offset(half, 0f), Offset(half, size.height), sw)
                    drawLine(
                        color,
                        Offset(size.width - half, 0f),
                        Offset(size.width - half, size.height),
                        sw
                    )
                }
                // Un rettangolo arrotondato piu' alto della fetta, ritagliato: restano solo
                // gli angoli e i lati che appartengono a questa fetta
                Slice.TOP -> clipRect {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(half, half),
                        size = Size(size.width - sw, size.height + 2 * r),
                        cornerRadius = CornerRadius(r - half),
                        style = stroke,
                    )
                }
                Slice.BOTTOM -> clipRect {
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(half, -2 * r),
                        size = Size(size.width - sw, size.height + 2 * r - half),
                        cornerRadius = CornerRadius(r - half),
                        style = stroke,
                    )
                }
            }
        }
    }

// ---------------------------------------------------------------- tabella satelliti

@Composable
private fun SatTableHeader(title: String, isGnss: Boolean, used: Int, total: Int) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Fondo pieno dietro gli angoli: agganciata in cima, le righe non si vedono attraverso
            .background(CockpitTokens.BgDeep)
            .panelSlice(Slice.TOP)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = CockpitTokens.PanelPadding, end = CockpitTokens.PanelPadding, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MicroLabel(title, Modifier.weight(1f))
            Text(
                text = "$used",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (used > 0) CockpitTokens.AccentEmerald else CockpitTokens.InkDim,
                style = CockpitTokens.TabularStyle,
            )
            Text(
                text = " / $total in uso",
                fontSize = 12.sp,
                color = CockpitTokens.InkSecondary,
                style = CockpitTokens.TabularStyle,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = ROW_PADDING_H, end = ROW_PADDING_H, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(COL_USED))
            ColumnLabel(if (isGnss) "GNSS" else "SBAS", COL_FLAG)
            ColumnLabel("ID", COL_ID)
            ColumnLabel("BANDA", COL_BAND)
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                MicroLabel("C/N0", color = CockpitTokens.InkSecondary)
                Text(
                    text = " dB-Hz",
                    fontSize = 10.sp,
                    color = CockpitTokens.InkDim,
                    maxLines = 1,
                )
            }
            ColumnLabel("A E", COL_AE)
            ColumnLabel("ELEV", COL_ELEV, TextAlign.End)
            ColumnLabel("AZIM", COL_AZIM, TextAlign.End)
        }
        HairlineDivider()
    }
}

@Composable
private fun ColumnLabel(text: String, width: Dp, align: TextAlign = TextAlign.Start) {
    Text(
        text = text,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.9.sp,
        color = CockpitTokens.InkSecondary,
        textAlign = align,
        maxLines = 1,
        modifier = Modifier.width(width),
    )
}

/**
 * Una riga della tabella: pallino "in uso nel fix", bandiera (con sigillo OSNMA per Galileo),
 * ID con lettera di costellazione, badge di banda, C/N0 con barra colorata, effemeridi e
 * almanacco, elevazione e azimut. Tutte le cifre sono tabulari e allineate a colonna.
 */
@Composable
private fun SatRow(s: SatelliteStatus, osnmaMark: OsnmaMark?, icons: SatIcons) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .panelSlice(Slice.MIDDLE)
            .heightIn(min = 36.dp)
            .padding(horizontal = ROW_PADDING_H, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // In uso nel fix: pallino pieno verde; altrimenti anello grigio
        Box(Modifier.width(COL_USED)) {
            UsedDot(s.usedInFix)
        }
        // Bandiera + sigillo OSNMA
        Row(Modifier.width(COL_FLAG), verticalAlignment = Alignment.CenterVertically) {
            val flag = icons.flagFor(s)
            if (flag != null) {
                Image(
                    painter = flag.first,
                    contentDescription = flag.second,
                    modifier = Modifier
                        .height(12.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
            if (osnmaMark != null) {
                Spacer(Modifier.width(3.dp))
                SealImage(
                    painter = if (osnmaMark == OsnmaMark.AUTHENTICATED) icons.sealOk else icons.sealFailed,
                    description = if (osnmaMark == OsnmaMark.AUTHENTICATED) icons.sealOkText else icons.sealFailedText,
                    color = if (osnmaMark == OsnmaMark.AUTHENTICATED) CockpitTokens.AccentEmerald else CockpitTokens.AccentCrimson,
                    size = 12.dp,
                )
            }
        }
        // ID: lettera della costellazione (appena piu' piccola, attenuata) + numero tabulare,
        // allineati sulla stessa linea di base perche' "G02" si legga come un'unica sigla
        Row(Modifier.width(COL_ID)) {
            Text(
                text = constellationLetter(s.gnssType),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = CockpitTokens.InkDim,
                modifier = Modifier.alignByBaseline(),
            )
            Spacer(Modifier.width(1.dp))
            Text(
                text = if (s.svid < 10) "0${s.svid}" else s.svid.toString(),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (s.usedInFix) CockpitTokens.InkPrimary else CockpitTokens.InkSecondary,
                style = CockpitTokens.TabularStyle,
                maxLines = 1,
                modifier = Modifier.alignByBaseline(),
            )
        }
        // Banda
        Box(Modifier.width(COL_BAND)) {
            BandCell(s)
        }
        // C/N0: valore + barra
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val cn0 = s.cn0DbHz
            val color = cn0Color(cn0)
            Text(
                text = if (cn0 != SatelliteStatus.NO_DATA) String.format("%.1f", cn0) else "—",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = color,
                style = CockpitTokens.TabularStyle,
                maxLines = 1,
                modifier = Modifier.width(COL_CN0_VALUE),
            )
            Spacer(Modifier.width(8.dp))
            Cn0Bar(cn0, color, Modifier.weight(1f))
        }
        // Almanacco / effemeridi
        Row(Modifier.width(COL_AE)) {
            FlagLetter("A", s.hasAlmanac)
            FlagLetter("E", s.hasEphemeris)
        }
        AngleCell(s.elevationDegrees, COL_ELEV)
        AngleCell(s.azimuthDegrees, COL_AZIM)
    }
}

@Composable
private fun UsedDot(used: Boolean) {
    val base = Modifier
        .size(8.dp)
        .clip(CircleShape)
    Box(
        if (used) base.background(CockpitTokens.AccentEmerald)
        else base.border(1.5.dp, CockpitTokens.InkDim, CircleShape)
    )
}

@Composable
private fun BandCell(s: SatelliteStatus) {
    if (!s.hasCarrierFrequency) return
    val label = CarrierFreqUtils.getCarrierFrequencyLabel(s)
    if (label != CarrierFreqUtils.CF_UNKNOWN) {
        val color = bandColor(label)
        Text(
            text = label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            maxLines = 1,
            modifier = Modifier
                .clip(CockpitTokens.ChipShape)
                .background(color.copy(alpha = 0.14f))
                .border(1.dp, color.copy(alpha = 0.45f), CockpitTokens.ChipShape)
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    } else {
        // Frequenza non riconosciuta: il valore grezzo in MHz, piccolo
        Text(
            text = String.format("%.3f", MathUtils.toMhz(s.carrierFrequencyHz)),
            fontSize = 9.sp,
            color = CockpitTokens.InkSecondary,
            style = CockpitTokens.TabularStyle,
            maxLines = 1,
        )
    }
}

@Composable
private fun Cn0Bar(cn0: Float, color: Color, modifier: Modifier) {
    val frac = if (cn0 == SatelliteStatus.NO_DATA) 0f
    else ((cn0 - CN0_BAR_MIN) / (CN0_BAR_MAX - CN0_BAR_MIN)).coerceIn(0f, 1f)
    Box(
        modifier
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(CockpitTokens.BgDeep)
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
private fun FlagLetter(letter: String, present: Boolean) {
    Text(
        text = if (present) letter else "",
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = CockpitTokens.InkSecondary,
        textAlign = TextAlign.Start,
        modifier = Modifier.width(13.dp),
    )
}

@Composable
private fun AngleCell(degrees: Float, width: Dp) {
    val known = degrees != SatelliteStatus.NO_DATA
    Text(
        text = if (known) "${degrees.roundToInt()}°" else "—",
        fontSize = 13.sp,
        color = if (known) CockpitTokens.InkPrimary else CockpitTokens.InkDim,
        style = CockpitTokens.TabularStyle,
        textAlign = TextAlign.End,
        maxLines = 1,
        modifier = Modifier.width(width),
    )
}

/** Piede della tabella: legenda dei simboli (o il messaggio quando non ci sono segnali) */
@Composable
private fun SatTableFooter(isEmpty: Boolean, isGnss: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .panelSlice(Slice.BOTTOM)
            .padding(start = CockpitTokens.PanelPadding, end = CockpitTokens.PanelPadding, bottom = 14.dp)
    ) {
        if (isEmpty) {
            Text(
                text = stringResource(if (isGnss) R.string.gnss_not_available else R.string.sbas_not_available),
                fontSize = 13.sp,
                color = CockpitTokens.InkSecondary,
                modifier = Modifier.padding(top = 14.dp),
            )
        } else {
            HairlineDivider(Modifier.padding(bottom = 10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                UsedDot(true)
                LegendText("in uso nel fix")
                Spacer(Modifier.width(6.dp))
                UsedDot(false)
                LegendText("non in uso")
                Spacer(Modifier.width(6.dp))
                LegendText("A almanacco · E effemeridi")
            }
        }
    }
}

@Composable
private fun LegendText(text: String) {
    Text(text = text, fontSize = 11.sp, color = CockpitTokens.InkSecondary, maxLines = 1)
}

/** SBAS assenti: pannello compatto con il messaggio */
@Composable
private fun NotAvailablePanel(title: String, isGnss: Boolean) {
    SurfacePanel(title = title) {
        NotAvailable(isGnss)
    }
}

@Composable
fun NotAvailable(isGnss: Boolean) {
    val message = if (isGnss) {
        stringResource(R.string.gnss_not_available)
    } else {
        stringResource(R.string.sbas_not_available)
    }
    Text(
        text = message,
        fontSize = 13.sp,
        color = CockpitTokens.InkSecondary,
    )
}

// ---------------------------------------------------------------- filtro costellazioni

/** Filtro costellazioni attivo: quanti segnali si vedono e il comando per mostrarli tutti */
@Composable
private fun FilterBar(totalNumSignals: Int, satelliteMetadata: SatelliteMetadata, onClick: () -> Unit) {
    val showAll = stringResource(id = R.string.filter_showall).trim('(', ')', ' ')
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(bottom = CockpitTokens.PanelGap)
            .fillMaxWidth()
            .clip(CockpitTokens.InsetShape)
            .background(CockpitTokens.AccentSky.copy(alpha = 0.10f))
            .border(1.dp, CockpitTokens.AccentSky.copy(alpha = 0.35f), CockpitTokens.InsetShape)
            .padding(start = 14.dp)
    ) {
        Text(
            text = stringResource(
                id = R.string.filter_signal_text,
                satelliteMetadata.numSignalsTotal,
                totalNumSignals
            ),
            fontSize = 13.sp,
            color = CockpitTokens.InkPrimary,
            style = CockpitTokens.TabularStyle,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = showAll.uppercase(),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            color = CockpitTokens.AccentSky,
            maxLines = 1,
            modifier = Modifier
                .clickable { onClick() }
                .heightIn(min = 48.dp)
                .wrapContentHeight()
                .padding(horizontal = 14.dp),
        )
    }
}

/**
 * Riga "filtro attivo" usata anche dalla schermata Cielo (SkyFragment): resta con i colori del
 * tema Material corrente perche' quella schermata puo' essere chiara.
 */
@Composable
fun Filter(totalNumSignals: Int, satelliteMetadata: SatelliteMetadata, onClick: () -> Unit) {
    Row (
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .padding(1.dp)
    ) {
        Text(
            text = stringResource(
                id = R.string.filter_signal_text,
                satelliteMetadata.numSignalsTotal,
                totalNumSignals
            ),
            fontSize = 13.sp,
            fontStyle = FontStyle.Italic,
            color = MaterialTheme.colors.onBackground
        )
        Text(
            text = buildAnnotatedString {
                val string = stringResource(id = R.string.filter_showall)
                withStyle(
                    style = SpanStyle(
                        color = MaterialTheme.colors.primary,
                        textDecoration = TextDecoration.Underline
                    )
                ) {
                    append(string)
                }
            },
            fontStyle = FontStyle.Italic,
            fontSize = 13.sp,
            modifier = Modifier
                .padding(start = 2.dp)
                .clickable {
                    onClick()
                }
        )
    }
}

// ---------------------------------------------------------------- icone

/**
 * Bandiere e sigilli OSNMA gia' risolti, con le descrizioni per l'accessibilita'. Creato nel
 * composable della schermata e passato alle righe.
 */
private class SatIcons(
    private val painters: Map<Int, Painter>,
    private val descriptions: Map<Int, String>,
    val sealOk: Painter,
    val sealFailed: Painter,
    val sealOkText: String,
    val sealFailedText: String,
) {
    /** Bandiera e descrizione per il satellite, o null se la costellazione non e' nota */
    fun flagFor(s: SatelliteStatus): Pair<Painter, String>? {
        val (flag, description) = flagResources(s) ?: return null
        val painter = painters[flag] ?: return null
        return painter to (descriptions[description] ?: "")
    }
}

private val FLAG_DRAWABLES = intArrayOf(
    R.drawable.ic_flag_usa,
    R.drawable.ic_flag_russia,
    R.drawable.ic_flag_japan,
    R.drawable.ic_flag_china,
    R.drawable.ic_flag_european_union,
    R.drawable.ic_flag_india,
    R.drawable.ic_flag_icao,
    R.drawable.ic_flag_southpan,
)

private val FLAG_DESCRIPTIONS = intArrayOf(
    R.string.gps_content_description,
    R.string.glonass_content_description,
    R.string.qzss_content_description,
    R.string.beidou_content_description,
    R.string.galileo_content_description,
    R.string.irnss_content_description,
    R.string.waas_content_description,
    R.string.egnos_content_description,
    R.string.gagan_content_description,
    R.string.msas_content_description,
    R.string.sdcm_content_description,
    R.string.snas_content_description,
    R.string.saccsa_content_description,
    R.string.southpan_content_description,
)

/** Bandiera (drawable) e descrizione (stringa) per costellazione e sistema SBAS */
private fun flagResources(s: SatelliteStatus): Pair<Int, Int>? = when (s.gnssType) {
    GnssType.NAVSTAR -> R.drawable.ic_flag_usa to R.string.gps_content_description
    GnssType.GLONASS -> R.drawable.ic_flag_russia to R.string.glonass_content_description
    GnssType.QZSS -> R.drawable.ic_flag_japan to R.string.qzss_content_description
    GnssType.BEIDOU -> R.drawable.ic_flag_china to R.string.beidou_content_description
    GnssType.GALILEO -> R.drawable.ic_flag_european_union to R.string.galileo_content_description
    GnssType.IRNSS -> R.drawable.ic_flag_india to R.string.irnss_content_description
    GnssType.SBAS -> when (s.sbasType) {
        SbasType.WAAS -> R.drawable.ic_flag_usa to R.string.waas_content_description
        SbasType.EGNOS -> R.drawable.ic_flag_european_union to R.string.egnos_content_description
        SbasType.GAGAN -> R.drawable.ic_flag_india to R.string.gagan_content_description
        SbasType.MSAS -> R.drawable.ic_flag_japan to R.string.msas_content_description
        SbasType.SDCM -> R.drawable.ic_flag_russia to R.string.sdcm_content_description
        SbasType.SNAS -> R.drawable.ic_flag_china to R.string.snas_content_description
        SbasType.SACCSA -> R.drawable.ic_flag_icao to R.string.saccsa_content_description
        SbasType.SOUTHPAN -> R.drawable.ic_flag_southpan to R.string.southpan_content_description
        SbasType.UNKNOWN -> null
    }
    GnssType.UNKNOWN -> null
}

@Composable
private fun rememberSatIcons(): SatIcons {
    val painters = HashMap<Int, Painter>(FLAG_DRAWABLES.size * 2)
    for (id in FLAG_DRAWABLES) painters[id] = painterResource(id)
    val sealOk = painterResource(R.drawable.ic_osnma_authenticated)
    val sealFailed = painterResource(R.drawable.ic_osnma_failed)
    val resources = LocalContext.current.resources
    val descriptions = remember(resources) {
        FLAG_DESCRIPTIONS.associateWith { resources.getString(it) }
    }
    val okText = stringResource(R.string.osnma_mark_authenticated)
    val failedText = stringResource(R.string.osnma_mark_failed)
    return SatIcons(painters, descriptions, sealOk, sealFailed, okText, failedText)
}

/** Sigillo OSNMA ricolorato con la tinta semantica della palette (il disegno resta quello) */
@Composable
private fun SealImage(painter: Painter, description: String, color: Color, size: Dp) {
    Image(
        painter = painter,
        contentDescription = description,
        colorFilter = ColorFilter.tint(color),
        modifier = Modifier.size(size),
    )
}

/**
 * Seal for Galileo satellites: green with a check mark if authenticated, red with an exclamation
 * mark if tags failed
 */
@Composable
fun OsnmaMarkIcon(mark: OsnmaMark?, size: Dp = 12.dp) {
    if (mark == null) return
    SealImage(
        painter = painterResource(
            if (mark == OsnmaMark.AUTHENTICATED) {
                R.drawable.ic_osnma_authenticated
            } else {
                R.drawable.ic_osnma_failed
            }
        ),
        description = stringResource(
            if (mark == OsnmaMark.AUTHENTICATED) {
                R.string.osnma_mark_authenticated
            } else {
                R.string.osnma_mark_failed
            }
        ),
        color = if (mark == OsnmaMark.AUTHENTICATED) {
            CockpitTokens.AccentEmerald
        } else {
            CockpitTokens.AccentCrimson
        },
        size = size,
    )
}
