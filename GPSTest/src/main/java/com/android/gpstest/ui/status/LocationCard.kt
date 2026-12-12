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

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Build
import android.text.TextUtils
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.AlertDialog
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.gpstest.Application
import com.android.gpstest.Application.Companion.app
import com.android.gpstest.Application.Companion.prefs
import com.android.gpstest.R
import com.android.gpstest.library.data.FixState
import com.android.gpstest.library.model.CoordinateType
import com.android.gpstest.library.model.DilutionOfPrecision
import com.android.gpstest.library.model.SatelliteMetadata
import com.android.gpstest.library.util.DateTimeUtils
import com.android.gpstest.library.util.FormatUtils.formatAccuracy
import com.android.gpstest.library.util.FormatUtils.formatAltitude
import com.android.gpstest.library.util.FormatUtils.formatAltitudeMsl
import com.android.gpstest.library.util.FormatUtils.formatBearing
import com.android.gpstest.library.util.FormatUtils.formatBearingAccuracy
import com.android.gpstest.library.util.FormatUtils.formatDoP
import com.android.gpstest.library.util.FormatUtils.formatHvDOP
import com.android.gpstest.library.util.FormatUtils.formatLatOrLon
import com.android.gpstest.library.util.FormatUtils.formatNumSats
import com.android.gpstest.library.util.FormatUtils.formatSpeed
import com.android.gpstest.library.util.FormatUtils.formatSpeedAccuracy
import com.android.gpstest.library.util.IOUtils
import com.android.gpstest.library.util.LibUIUtils
import com.android.gpstest.library.util.PreferenceUtil
import com.android.gpstest.library.util.PreferenceUtil.coordinateFormat
import com.android.gpstest.library.util.PreferenceUtil.shareIncludeAltitude
import com.android.gpstest.library.util.PreferenceUtils
import com.android.gpstest.library.util.PreferenceUtils.gnssFilter
import com.android.gpstest.library.util.SatelliteUtil.isVerticalAccuracySupported
import com.android.gpstest.ui.components.LinkifyText
import com.android.gpstest.ui.theme.AppTheme
import com.android.gpstest.ui.theme.CockpitTokens
import com.android.gpstest.ui.theme.HairlineDivider
import com.android.gpstest.ui.theme.MicroLabel
import com.android.gpstest.ui.theme.StatusChip
import com.android.gpstest.ui.theme.SurfacePanel
import java.text.SimpleDateFormat

@Preview
@Composable
fun LocationCardPreview(
    @PreviewParameter(LocationPreviewParameterProvider::class) location: Location
) {
    AppTheme(darkTheme = true) {
        LocationCard(
            location,
            "5 sec",
            1.4,
            DilutionOfPrecision(1.0, 2.0, 3.0),
            SatelliteMetadata(),
            FixState.Acquired
        )
    }
}

class LocationPreviewParameterProvider : PreviewParameterProvider<Location> {
    override val values = sequenceOf(previewLocation())
}

fun previewLocation(): Location {
    val l = Location("preview")
    l.apply {
        latitude = 28.38473847
        longitude = -87.32837456
        time = 1633375741711
        altitude = 13.5
        speed = 21.5f
        bearing = 240f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            bearingAccuracyDegrees = 5.6f
            speedAccuracyMetersPerSecond = 6.1f
            verticalAccuracyMeters = 92.5f
        }
    }
    return l
}

/** Precisione orizzontale (m) per il colore del chip: verde fino a 10 m, ambra fino a 50 */
private const val ACC_GOOD_M = 10f
private const val ACC_FAIR_M = 50f

/**
 * Pannello posizione: chip FIX e precisione H/V in testa, coordinate grandi nel formato scelto
 * nelle preferenze (DD/DMS/DDM), ora del fix, poi una griglia di misure (quote ellissoidica e
 * MSL, velocita' e direzione con la loro precisione, TTFF, satelliti, DOP). Toccandolo si
 * copiano le coordinate negli appunti, come prima.
 */
@Composable
fun LocationCard(
    location: Location,
    ttff: String,
    altitudeMsl: Double,
    dop: DilutionOfPrecision,
    satelliteMetadata: SatelliteMetadata,
    fixState: FixState,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hasFix = fixState == FixState.Acquired
    // Griglia 3 x 3: colonne da ~115 dp su un telefono, larghe abbastanza per "1234.5 m"
    val columns = 3

    SurfacePanel(
        modifier = modifier
            .clip(CockpitTokens.PanelShape)
            .clickable {
                copyToClipboard(context, location)
            }
    ) {
        // Intestazione: titolo + chip precisione + chip FIX
        Row(verticalAlignment = Alignment.CenterVertically) {
            MicroLabel("POSIZIONE", Modifier.weight(1f))
            val accuracy = accuracyChipText(location)
            if (accuracy != null) {
                StatusChip(
                    text = accuracy,
                    color = if (hasFix) accuracyColor(location.accuracy) else CockpitTokens.InkDim,
                )
                Spacer(Modifier.width(6.dp))
            }
            StatusChip(
                text = if (hasFix) "FIX" else "NO FIX",
                color = if (hasFix) CockpitTokens.AccentEmerald else CockpitTokens.AccentCrimson,
            )
        }

        Spacer(Modifier.height(14.dp))

        // Coordinate: grandi e tabulari; grigie quando il fix non e' attuale
        CoordinateLine("LAT", formatLatOrLon(app, location.latitude, CoordinateType.LATITUDE, prefs), hasFix)
        Spacer(Modifier.height(2.dp))
        CoordinateLine("LON", formatLatOrLon(app, location.longitude, CoordinateType.LONGITUDE, prefs), hasFix)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MicroLabel("ORA FIX", Modifier.width(COORD_LABEL_WIDTH))
            FixTime(location)
        }

        Spacer(Modifier.height(14.dp))
        HairlineDivider()
        Spacer(Modifier.height(12.dp))

        // Griglia delle misure
        val filterActive = gnssFilter(app, prefs).isNotEmpty()
        val cells = listOf(
            Metric("QUOTA ELL.", formatAltitude(app, location, prefs)),
            Metric("QUOTA MSL", formatAltitudeMsl(app, altitudeMsl, prefs)),
            Metric("VELOCITÀ", formatSpeed(app, location, prefs), sub = formatSpeedAccuracy(app, location, prefs)),
            Metric("DIREZIONE", formatBearing(app, location), sub = formatBearingAccuracy(app, location)),
            Metric("TTFF", ttff),
            // Con il filtro costellazioni attivo il conteggio e' azzurro come la barra del filtro
            Metric(
                "SAT U/V/T",
                formatNumSats(app, satelliteMetadata),
                color = if (filterActive) CockpitTokens.AccentSky else CockpitTokens.InkPrimary,
            ),
            Metric("PDOP", formatDoP(app, dop = dop)),
            Metric("DOP O/V", formatHvDOP(app, dop)),
            Metric(
                if (location.isVerticalAccuracySupported()) "PREC. O/V" else "PREC. ORIZZ.",
                formatAccuracy(app, location, prefs),
            ),
        )
        cells.chunked(columns).forEachIndexed { i, row ->
            if (i > 0) Spacer(Modifier.height(12.dp))
            Row {
                row.forEach { MetricBlock(it, Modifier.weight(1f)) }
                // Celle vuote per tenere allineata l'ultima riga
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private val COORD_LABEL_WIDTH = 62.dp

@Composable
private fun CoordinateLine(label: String, value: String, current: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MicroLabel(label, Modifier.width(COORD_LABEL_WIDTH))
        val known = value.isNotBlank()
        Text(
            text = if (known) value.trim() else "—",
            fontSize = 24.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.3).sp,
            color = when {
                !known -> CockpitTokens.InkDim
                current -> CockpitTokens.InkPrimary
                else -> CockpitTokens.InkSecondary
            },
            style = CockpitTokens.TabularStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Una cella della griglia: etichetta, valore gia' formattato (con unita'), riga secondaria */
private class Metric(
    val label: String,
    val text: String,
    val sub: String = "",
    val color: Color = CockpitTokens.InkPrimary,
)

@Composable
private fun MetricBlock(m: Metric, modifier: Modifier) {
    Column(modifier.padding(end = 6.dp)) {
        MicroLabel(m.label)
        Spacer(Modifier.height(3.dp))
        val (value, unit) = splitUnit(m.text)
        val known = value.isNotEmpty()
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = if (known) value else "—",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (known) m.color else CockpitTokens.InkDim,
                style = CockpitTokens.TabularStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (known && unit.isNotEmpty()) {
                Text(
                    text = unit,
                    fontSize = 11.sp,
                    color = CockpitTokens.InkDim,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 2.dp, bottom = 1.dp),
                )
            }
        }
        if (m.sub.isNotBlank()) {
            Text(
                text = "± " + m.sub.trim(),
                fontSize = 11.sp,
                color = CockpitTokens.InkSecondary,
                style = CockpitTokens.TabularStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Separa il numero dall'unita' nei testi gia' formattati ("123.4 m" -> "123.4" e "m",
 * "5 sec" -> "5" e "sec"); i testi senza spazio (es. "240.0°", "12/28/40") restano interi.
 */
private fun splitUnit(text: String): Pair<String, String> {
    val t = text.trim()
    if (t.isEmpty()) return "" to ""
    val i = t.lastIndexOf(' ')
    if (i <= 0) return t to ""
    val unit = t.substring(i + 1)
    // Un'unita' non contiene cifre: altrimenti il testo e' un valore unico
    return if (unit.any { it.isDigit() }) t to "" else t.substring(0, i) to unit
}

/** Testo compatto del chip di precisione: "H ±3.8 V ±5.1 m", o "±3.8 m" senza verticale */
private fun accuracyChipText(location: Location): String? {
    if (!location.hasAccuracy()) return null
    val meters = PreferenceUtil.distanceUnits(app, prefs)
        .equals(PreferenceUtil.METERS, ignoreCase = true)
    fun fmt(m: Float): String =
        if (meters) "%.1f".format(m) else "%.0f".format(LibUIUtils.toFeet(m.toDouble()))
    val unit = if (meters) "m" else "ft"
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && location.isVerticalAccuracySupported()) {
        "H ±${fmt(location.accuracy)}  V ±${fmt(location.verticalAccuracyMeters)} $unit"
    } else {
        "±${fmt(location.accuracy)} $unit"
    }
}

private fun accuracyColor(horizontalMeters: Float): Color = when {
    horizontalMeters <= ACC_GOOD_M -> CockpitTokens.AccentEmerald
    horizontalMeters <= ACC_FAIR_M -> CockpitTokens.AccentAmber
    else -> CockpitTokens.AccentCrimson
}

/** Ora del fix; con schermo largo o ora non valida anche la data (vedi #117) */
@Composable
private fun FixTime(location: Location) {
    if (location.time == 0L || !PreferenceUtils.isTrackingStarted(prefs)) {
        TimeText("—", CockpitTokens.InkDim)
    } else {
        formatTime(location.time)
    }
}

@Composable
private fun formatTime(time: Long) {
    // SimpleDateFormat can only do 3 digits of fractional seconds (.SSS)
    val SDF_TIME_24_HOUR = "HH:mm:ss.SSS"
    val SDF_TIME_12_HOUR = "hh:mm:ss.SSS a"
    val SDF_DATE_24_HOUR = "HH:mm:ss.SSS MMM d, yyyy z"
    val SDF_DATE_12_HOUR = "hh:mm:ss.SSS a MMM d, yyyy z"

    // See #117
    @SuppressLint("SimpleDateFormat")
    val timeFormat = remember {
        SimpleDateFormat(
            if (DateFormat.is24HourFormat(Application.app.applicationContext)) SDF_TIME_24_HOUR else SDF_TIME_12_HOUR
        )
    }

    @SuppressLint("SimpleDateFormat")
    val timeAndDateFormat = remember {
        SimpleDateFormat(
            if (DateFormat.is24HourFormat(Application.app.applicationContext)) SDF_DATE_24_HOUR else SDF_DATE_12_HOUR
        )
    }

    if (LocalConfiguration.current.screenWidthDp > 450 || !DateTimeUtils.isTimeValid(time)) { // 450dp is a little larger than the width of a Samsung Galaxy S8+
        val dateAndTime = timeAndDateFormat.format(time).trimZeros()
        // Time and date
        if (DateTimeUtils.isTimeValid(time)) {
            TimeText(dateAndTime, CockpitTokens.InkPrimary)
        } else {
            ErrorTime(dateAndTime, time)
        }
    } else {
        // Time
        TimeText(timeFormat.format(time).trimZeros(), CockpitTokens.InkPrimary)
    }
}

private fun String.trimZeros(): String {
    return this.replace(".000", "")
        .replace(",000", "")
}

@Composable
private fun TimeText(text: String, color: Color) {
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = color,
        style = CockpitTokens.TabularStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Ora non valida (orologio GNSS sbagliato): pillola rossa che apre la spiegazione */
@Composable
fun ErrorTime(timeText: String, timeMs: Long) {
    val openDialog = remember { mutableStateOf(false) }
    val red = CockpitTokens.AccentCrimson
    Text(
        text = timeText,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = red,
        style = CockpitTokens.TabularStyle,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(CockpitTokens.ChipShape)
            .background(red.copy(alpha = 0.16f))
            .border(1.dp, red.copy(alpha = 0.55f), CockpitTokens.ChipShape)
            .clickable {
                openDialog.value = true
            }
            .padding(horizontal = 9.dp, vertical = 3.dp)
    )

    // Alert Dialog
    val format = remember {
        SimpleDateFormat.getDateTimeInstance(
            java.text.DateFormat.LONG,
            java.text.DateFormat.LONG
        )
    }

    if (openDialog.value) {
        AlertDialog(
            onDismissRequest = {
                openDialog.value = false
            },
            title = {
                Text(stringResource(R.string.error_time_title), fontWeight = FontWeight.SemiBold)
            },
            text = {
                Column {
                    LinkifyText(
                        text = Application.app.getString(
                            R.string.error_time_message, format.format(timeMs),
                            DateTimeUtils.NUM_DAYS_TIME_VALID
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        openDialog.value = false
                    }
                ) {
                    Text(stringResource(R.string.ok), color = CockpitTokens.AccentSky)
                }
            },
            backgroundColor = CockpitTokens.Surface2,
            contentColor = CockpitTokens.InkPrimary,
            shape = CockpitTokens.PanelShape,
        )
    }
}

private fun copyToClipboard(context: Context, location: Location) {
    if (location.latitude == 0.0 && location.longitude == 0.0) return
    val formattedLocation = LibUIUtils.formatLocationForDisplay(
        app, location, null, shareIncludeAltitude(app, prefs),
        null, null, null, coordinateFormat(app, prefs)
    )
    if (!TextUtils.isEmpty(formattedLocation)) {
        IOUtils.copyToClipboard(app, formattedLocation)
        // Android 12 and higher generates a Toast automatically
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_LONG)
                .show()
        }
    }
}
