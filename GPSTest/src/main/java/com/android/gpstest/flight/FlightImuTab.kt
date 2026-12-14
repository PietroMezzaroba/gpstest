/*
 * High-rate IMU (200-400 Hz) + live FFT & G-Force tab for GPSTest Volo.
 * Unified open-canvas hairline instrument style matching Rete 4G/5G.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package com.android.gpstest.flight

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.gpstest.ui.theme.CockpitTokens.AccentAmber
import com.android.gpstest.ui.theme.CockpitTokens.AccentCrimson
import com.android.gpstest.ui.theme.CockpitTokens.AccentEmerald
import com.android.gpstest.ui.theme.CockpitTokens.AccentSky
import com.android.gpstest.ui.theme.CockpitTokens.BgDeep
import com.android.gpstest.ui.theme.CockpitTokens.Hairline
import com.android.gpstest.ui.theme.CockpitTokens.InkDim
import com.android.gpstest.ui.theme.CockpitTokens.InkPrimary
import com.android.gpstest.ui.theme.CockpitTokens.InkSecondary
import com.android.gpstest.ui.theme.CockpitTokens.PlotBg
import com.android.gpstest.ui.theme.CockpitTokens.Surface1
import com.android.gpstest.ui.theme.CockpitTokens.TabularStyle
import com.android.gpstest.ui.theme.HairlineDivider
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

@Composable
internal fun ImuFftTab() {
    val context = LocalContext.current
    val imu by FlightImuMonitor.state.collectAsState()

    // Activate high-rate IMU ONLY while this tab is visible (zero background battery/heat overhead)
    DisposableEffect(context) {
        FlightImuMonitor.start(context)
        onDispose {
            FlightImuMonitor.stop()
        }
    }

    val turbColor = when (imu.turbulenceLevel) {
        "Forte" -> AccentCrimson
        "Moderata" -> AccentAmber
        "Leggera" -> AccentSky
        else -> AccentEmerald
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .verticalScroll(rememberScrollState()),
    ) {
        // 1. OPEN FOCAL G-FORCE HERO (mirrors Rete 4G/5G Radio hero)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(listOf(turbColor.copy(alpha = 0.08f), BgDeep))
                )
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Column {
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
                            text = imu.turbulenceLevel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = turbColor,
                        )
                        Text(
                            text = if (imu.sampleRateHz > 0f) {
                                String.format(Locale.US, "·  %.0f Hz IMU", imu.sampleRateHz)
                            } else "·  Avvio sensori",
                            style = TabularStyle.copy(fontSize = 12.sp, color = InkSecondary),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Surface1)
                            .border(1.dp, Hairline, RoundedCornerShape(6.dp))
                            .clickable { FlightImuMonitor.resetPeaks() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("Azzera picchi", fontSize = 11.sp, fontWeight = FontWeight.Medium, color = InkPrimary)
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Focal figure: Live G load + XYZ components
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = String.format(Locale.US, "%.2f", imu.totalG),
                            style = TabularStyle.copy(
                                fontSize = 48.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-1.5).sp,
                                color = if (abs(imu.totalG - 1f) > 0.35f) AccentAmber else InkPrimary,
                            ),
                        )
                        Text(
                            text = " G",
                            style = TabularStyle.copy(fontSize = 16.sp, color = InkSecondary),
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = String.format(Locale.US, "%.3f g", imu.rmsG),
                            style = TabularStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = turbColor),
                        )
                        Text("Vibrazione RMS", fontSize = 11.sp, color = InkDim)
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Signature calibrated G-Force ruler (0.0 .. 2.0 G)
                GForceRuler(totalG = imu.totalG, minG = imu.minG, peakG = imu.peakG)

                Spacer(Modifier.height(14.dp))

                // Inline readouts (no boxed tiles)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ImuInlineStat("Picco max", String.format(Locale.US, "%.2f G", imu.peakG))
                    ImuInlineStat("Minimo", String.format(Locale.US, "%.2f G", imu.minG))
                    ImuInlineStat("Asse Z", String.format(Locale.US, "%+.2f G", imu.accZG))
                    ImuInlineStat("X / Y", String.format(Locale.US, "%+.1f / %+.1f", imu.accXG, imu.accYG))
                }
            }
        }

        HairlineDivider()

        // 2. LIVE FFT SPECTRUM (open section + underline axis tabs)
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column {
                    Text("Spettro FFT (512 pt)", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
                    Spacer(Modifier.height(2.dp))
                    val peakLine = if (imu.peakFreqHz > 0.5f && imu.peakAmpG > 0.002f) {
                        String.format(Locale.US, "%.1f Hz  ·  %d RPM  (%.3f g)", imu.peakFreqHz, imu.peakRpm, imu.peakAmpG)
                    } else {
                        "Fermo · rumore di fondo"
                    }
                    Text(
                        text = peakLine,
                        style = TabularStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary),
                    )
                }
                Text(
                    text = if (imu.nyquistHz > 0f) String.format(Locale.US, "0–%.0f Hz", imu.nyquistHz) else "—",
                    style = TabularStyle.copy(fontSize = 11.sp, color = InkDim),
                )
            }

            Spacer(Modifier.height(10.dp))

            // Clean underline axis selector (matches Rete 4G/5G tab strip)
            Row(modifier = Modifier.fillMaxWidth()) {
                for (ax in ImuAxis.values()) {
                    val selected = ax == imu.axis
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { FlightImuMonitor.setAxis(ax) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = ax.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) InkPrimary else InkSecondary,
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.7f)
                                .height(2.dp)
                                .background(if (selected) InkPrimary else Color.Transparent)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            FftSpectrumChart(
                bins = imu.spectrum,
                nyquistHz = imu.nyquistHz,
                peakFreqHz = imu.peakFreqHz,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp),
            )
        }

        HairlineDivider()

        // 3. LIVE SEISMOGRAPH WAVEFORM
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Sismografo (${imu.axis.label})", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
                Text(
                    text = String.format(Locale.US, "Δ max %.3f g", imu.maxLinearG),
                    style = TabularStyle.copy(fontSize = 11.sp, color = InkDim),
                )
            }
            Spacer(Modifier.height(10.dp))
            WaveformChart(
                samples = imu.waveform,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp),
            )
        }

        // 4. GYROSCOPE ANGULAR RATES (open inline row)
        if (imu.hasGyro) {
            HairlineDivider()
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text("Giroscopio (°/s)", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = InkSecondary)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ImuInlineStat("Roll (X)", String.format(Locale.US, "%+.1f°/s", imu.gyroRollDps))
                    ImuInlineStat("Pitch (Y)", String.format(Locale.US, "%+.1f°/s", imu.gyroPitchDps))
                    ImuInlineStat("Yaw (Z)", String.format(Locale.US, "%+.1f°/s", imu.gyroYawDps))
                }
            }
        }

        HairlineDivider()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ImuInlineStat(label: String, value: String) {
    Column {
        Text(label, fontSize = 11.sp, color = InkDim)
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = TabularStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary),
        )
    }
}

@Composable
private fun GForceRuler(totalG: Float, minG: Float, peakG: Float) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
        ) {
            val w = size.width
            val h = size.height
            val y = h * 0.5f
            fun xOf(g: Float) = ((g / 2.0f).coerceIn(0f, 1f)) * w

            drawLine(Hairline, Offset(0f, y), Offset(w, y), strokeWidth = 2f)

            // Ticks at 0.0, 0.5, 1.0, 1.5, 2.0 G
            for (step in 0..4) {
                val g = step * 0.5f
                val x = xOf(g)
                val major = step == 2
                val halfTick = if (major) 7f else 4f
                drawLine(
                    color = if (major) InkSecondary else Hairline,
                    start = Offset(x, y - halfTick),
                    end = Offset(x, y + halfTick),
                    strokeWidth = if (major) 2f else 1.5f,
                )
            }

            // Min..Peak span
            drawLine(
                color = AccentSky.copy(alpha = 0.5f),
                start = Offset(xOf(minG), y),
                end = Offset(xOf(peakG), y),
                strokeWidth = 4f,
                cap = StrokeCap.Round,
            )

            // Live dot
            val curCol = when {
                abs(totalG - 1f) >= 0.45f -> AccentCrimson
                abs(totalG - 1f) >= 0.20f -> AccentAmber
                else -> InkPrimary
            }
            drawCircle(curCol, radius = 6.5f, center = Offset(xOf(totalG), y))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("0.0", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
            Text("0.5", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
            Text("1.0 G", style = TabularStyle.copy(fontSize = 10.sp, color = InkSecondary))
            Text("1.5", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
            Text("2.0 G", style = TabularStyle.copy(fontSize = 10.sp, color = InkDim))
        }
    }
}

@Composable
private fun FftSpectrumChart(
    bins: List<Float>,
    nyquistHz: Float,
    peakFreqHz: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(PlotBg)
            .border(1.dp, Hairline, RoundedCornerShape(8.dp))
            .padding(8.dp),
    ) {
        if (bins.isEmpty()) {
            Text(
                text = "Riempimento finestra FFT (512 campioni)…",
                fontSize = 12.sp,
                color = InkDim,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                listOf(0.25f, 0.5f, 0.75f).forEach { f ->
                    drawLine(Hairline.copy(alpha = 0.5f), Offset(0f, h * f), Offset(w, h * f), 1f)
                }
                val scaleMax = max(0.05f, bins.maxOrNull() ?: 0.05f)
                val n = bins.size
                val barW = (w / n).coerceAtLeast(1.5f)
                for (i in 0 until n) {
                    val frac = (bins[i] / scaleMax).coerceIn(0f, 1f)
                    val barH = frac * h
                    val col = when {
                        frac >= 0.75f -> AccentCrimson
                        frac >= 0.45f -> AccentAmber
                        else -> InkPrimary.copy(alpha = 0.78f)
                    }
                    drawRect(
                        color = col,
                        topLeft = Offset(i * barW, h - barH),
                        size = Size((barW - 1f).coerceAtLeast(1f), barH),
                    )
                }
                if (nyquistHz > 0f && peakFreqHz > 0f) {
                    val px = ((peakFreqHz / nyquistHz).coerceIn(0f, 1f)) * w
                    drawLine(
                        color = AccentSky.copy(alpha = 0.75f),
                        start = Offset(px, 0f),
                        end = Offset(px, h),
                        strokeWidth = 1.5f,
                    )
                }
            }
        }
    }
}

@Composable
private fun WaveformChart(samples: List<Float>, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(PlotBg)
            .border(1.dp, Hairline, RoundedCornerShape(8.dp))
            .padding(8.dp),
    ) {
        if (samples.size < 2) {
            Text(
                text = "In attesa dei campioni accelerometrici…",
                fontSize = 12.sp,
                color = InkDim,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val mid = h / 2f
                drawLine(Hairline, Offset(0f, mid), Offset(w, mid), 1f)

                val maxAbs = max(0.05f, samples.maxOf { abs(it) } * 1.15f)
                val path = Path()
                val n = samples.size
                samples.forEachIndexed { i, v ->
                    val x = (i.toFloat() / (n - 1).coerceAtLeast(1)) * w
                    val y = mid - (v / maxAbs).coerceIn(-1f, 1f) * (mid - 4f)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = AccentEmerald,
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round),
                )
            }
        }
    }
}
