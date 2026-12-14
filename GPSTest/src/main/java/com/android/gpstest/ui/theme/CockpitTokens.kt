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
package com.android.gpstest.ui.theme

/*
 * Design system "Aviation OLED" di GPSTest Volo, condiviso da FlightScreen, StatusScreen e
 * dalle altre schermate Compose. Le stesse tinte vivono anche in res/values/colors.xml (debug)
 * per toolbar, status bar e navigation drawer XML.
 *
 * API (tutte in com.android.gpstest.ui.theme):
 *
 *   object CockpitTokens
 *     Colori:   BgDeep, CockpitBar, Surface1, Surface2, PlotBg, Hairline,
 *               InkPrimary, InkSecondary, InkDim,
 *               AccentSky, AccentAmber, AccentEmerald, AccentCrimson, AccentViolet
 *     Testo:    TabularStyle  (TextStyle con fontFeatureSettings = "tnum", per ogni cifra)
 *     Forme:    PanelShape (16 dp), InsetShape (10 dp), ChipShape (pillola)
 *     Misure:   PanelPadding (16 dp), PanelGap (12 dp), ScreenPadding (14 dp)
 *
 *   @Composable fun SurfacePanel(
 *       title: String? = null, trailing: String? = null, modifier: Modifier = Modifier,
 *       trailingColor: Color = CockpitTokens.InkSecondary,
 *       content: @Composable ColumnScope.() -> Unit)
 *     Pannello di primo livello: Surface1, bordo Hairline 1 dp, raggio 16 dp, padding 16 dp,
 *     intestazione opzionale MicroLabel + testo a destra tabulare. Non annidare pannelli.
 *
 *   @Composable fun HairlineDivider(modifier: Modifier = Modifier)
 *     Filetto orizzontale 1 dp a tutta larghezza, colore Hairline.
 *
 *   @Composable fun MicroLabel(text: String, modifier: Modifier = Modifier,
 *       color: Color = CockpitTokens.InkSecondary)
 *     Etichetta di campo 10.5 sp semibold con spaziatura larga (passare il testo gia' MAIUSCOLO).
 *
 *   @Composable fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier)
 *     Pillola di stato: fondo color al 16 %, bordo color al 55 %, testo 11 sp bold tabulare.
 *
 *   @Composable fun MetricCell(label: String, value: String, unit: String = "",
 *       color: Color = CockpitTokens.InkPrimary, align: Alignment.Horizontal = Alignment.Start,
 *       modifier: Modifier = Modifier)
 *     Coppia MicroLabel + valore 15 sp tabulare con unita' opzionale in InkDim.
 *
 * Le firme ricalcano le versioni private di FlightScreen.kt, quindi per agganciarle basta
 * cancellare quelle private e importare da qui (gli argomenti nominati restano validi).
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Token del design system Aviation OLED (colori, stile tabulare, forme, misure). */
object CockpitTokens {
    // ---- Superfici (dal piu' profondo al piu' alto)
    /** Fondo schermata, quasi nero OLED. */
    val BgDeep = Color(0xFF0A0B0E)
    /** Barre fisse (toolbar, barra di navigazione superiore, drawer). */
    val CockpitBar = Color(0xFF0E1015)
    /** Pannello di primo livello. */
    val Surface1 = Color(0xFF13151B)
    /** Elemento rialzato dentro un pannello (segmento attivo, cella evidenziata). */
    val Surface2 = Color(0xFF1B1F29)
    /** Fondo di grafici, mappe e cielo dentro un pannello. */
    val PlotBg = Color(0xFF0E1117)
    /** Filetti e bordi a 1 dp. */
    val Hairline = Color(0xFF242936)

    // ---- Inchiostri
    val InkPrimary = Color(0xFFF3F5F8)
    val InkSecondary = Color(0xFF9AA3B5)
    val InkDim = Color(0xFF646D80)

    // ---- Accenti semantici (tinte distinte anche per chi non distingue bene i colori)
    /** Primario, voce attiva, banda L1. */
    val AccentSky = Color(0xFF4DA3FF)
    /** Attenzione, banda L5, discesa. */
    val AccentAmber = Color(0xFFFFB020)
    /** Nominale, fix, salita. */
    val AccentEmerald = Color(0xFF2DD48F)
    /** Allarme, REC, calo improvviso. */
    val AccentCrimson = Color(0xFFFF5A5F)
    /** Spoofing, pressione cabina. */
    val AccentViolet = Color(0xFFA77BFF)

    /** Cifre tabulari: da usare per ogni numero che cambia nel tempo. */
    val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

    // ---- Forme condivise (istanze uniche: niente allocazioni a ogni ricomposizione)
    val PanelShape = RoundedCornerShape(0.dp)
    val InsetShape = RoundedCornerShape(8.dp)
    val ChipShape = RoundedCornerShape(6.dp)

    // ---- Misure (sezioni aperte edge-to-edge separate da hairline, stile Rete 4G/5G)
    val PanelPadding = 20.dp
    val PanelGap = 0.dp
    val ScreenPadding = 0.dp
}

/**
 * Sezione aperta a tutta larghezza separata da hairline (coerente con Rete 4G/5G).
 *
 * @param title etichetta in alto a sinistra
 * @param trailing testo tabulare in alto a destra (es. orario, unita', conteggio)
 * @param trailingColor colore del testo [trailing]
 */
@Composable
fun SurfacePanel(
    title: String? = null,
    trailing: String? = null,
    modifier: Modifier = Modifier,
    trailingColor: Color = CockpitTokens.InkSecondary,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CockpitTokens.BgDeep)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = CockpitTokens.PanelPadding, vertical = 16.dp)
        ) {
            if (title != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MicroLabel(title, Modifier.weight(1f))
                    if (trailing != null) {
                        Text(
                            text = trailing,
                            fontSize = 11.sp,
                            color = trailingColor,
                            style = CockpitTokens.TabularStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            content()
        }
        HairlineDivider()
    }
}

/** Filetto orizzontale 1 dp a tutta larghezza. */
@Composable
fun HairlineDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(CockpitTokens.Hairline.copy(alpha = 0.8f))
    )
}

/** Etichetta di campo piccola e spaziata (testo gia' in maiuscolo). */
@Composable
fun MicroLabel(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = CockpitTokens.InkSecondary,
) {
    Text(
        text = text,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Medium,
        color = color,
        letterSpacing = 0.35.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Badge di stato asciutto tintato con il colore semantico [color]. */
@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CockpitTokens.ChipShape)
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), CockpitTokens.ChipShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = color,
            style = CockpitTokens.TabularStyle,
            maxLines = 1,
        )
    }
}

/** Etichetta + valore numerico tabulare con unita' opzionale. */
@Composable
fun MetricCell(
    label: String,
    value: String,
    unit: String = "",
    color: Color = CockpitTokens.InkPrimary,
    align: Alignment.Horizontal = Alignment.Start,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = align) {
        MicroLabel(label)
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = color,
                style = CockpitTokens.TabularStyle,
                maxLines = 1,
            )
            if (unit.isNotEmpty()) {
                Text(
                    text = unit,
                    fontSize = 11.sp,
                    color = CockpitTokens.InkDim,
                    modifier = Modifier.padding(bottom = 1.dp),
                )
            }
        }
    }
}
