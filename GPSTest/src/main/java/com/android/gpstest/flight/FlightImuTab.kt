/*
 * High-rate IMU (200-400 Hz) + live FFT & G-Force cockpit tab for GPSTest Volo.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 */
package com.android.gpstest.flight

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.OutlinedButton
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
import com.android.gpstest.ui.theme.CockpitTokens.AccentViolet
import com.android.gpstest.ui.theme.CockpitTokens.Hairline
import com.android.gpstest.ui.theme.CockpitTokens.InkDim
import com.android.gpstest.ui.theme.CockpitTokens.InkPrimary
import com.android.gpstest.ui.theme.CockpitTokens.InkSecondary
import com.android.gpstest.ui.theme.CockpitTokens.PlotBg
import com.android.gpstest.ui.theme.CockpitTokens.Surface1
import com.android.gpstest.ui.theme.CockpitTokens.Surface2
import com.android.gpstest.ui.theme.CockpitTokens.TabularStyle
import com.android.gpstest.ui.theme.MetricCell
import com.android.gpstest.ui.theme.MicroLabel
import com.android.gpstest.ui.theme.StatusChip
import com.android.gpstest.ui.theme.SurfacePanel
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
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // G-Force & Turbulence Hero Panel
        SurfacePanel {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        MicroLabel("CARICO G & TURBOLENZA")
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = String.format(Locale.US, "%.2f G", imu.totalG),
                            style = TabularStyle.copy(
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (abs(imu.totalG - 1f) > 0.35f) AccentAmber else InkPrimary,
                            ),
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        StatusChip(text = imu.turbulenceLevel.uppercase(), color = turbColor)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (imu.sampleRateHz > 0f) {
                                String.format(Locale.US, "%.0f Hz IMU", imu.sampleRateHz)
                            } else "Avvio IMU…",
                            style = TabularStyle.copy(fontSize = 11.sp, color = AccentSky),
                        )
                    }
                }

                // G-bar centered at 1.0 G (range 0.0 G .. 2.0 G)
                GForceBar(totalG = imu.totalG, minG = imu.minG, peakG = imu.peakG)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricCell(
                        label = "PICCO MAX",
                        value = String.format(Locale.US, "%.2f", imu.peakG),
                        unit = "G",
                        color = if (imu.peakG > 1.35f) AccentAmber else InkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "MINIMO",
                        value = String.format(Locale.US, "%.2f", imu.minG),
                        unit = "G",
                        color = if (imu.minG < 0.70f) AccentSky else InkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "VIBR. RMS",
                        value = String.format(Locale.US, "%.3f", imu.rmsG),
                        unit = "g",
                        color = turbColor,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "X %+.2f  Y %+.2f  Z %+.2f G",
                            imu.accXG, imu.accYG, imu.accZG
                        ),
                        style = TabularStyle.copy(fontSize = 11.sp, color = InkSecondary),
                    )
                    OutlinedButton(
                        onClick = { FlightImuMonitor.resetPeaks() },
                        border = BorderStroke(1.dp, Hairline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            backgroundColor = Surface2,
                            contentColor = InkPrimary,
                        ),
                    ) {
                        Text("Azzera picchi", fontSize = 11.sp)
                    }
                }
            }
        }

        // Live FFT Vibration Spectrum Panel
        SurfacePanel {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        MicroLabel("SPETTRO FFT VIBRAZIONI (512 PT)")
                        val peakLine = if (imu.peakFreqHz > 0.5f && imu.peakAmpG > 0.002f) {
                            String.format(
                                Locale.US,
                                "Picco %.1f Hz · %d RPM (%.3f g)",
                                imu.peakFreqHz, imu.peakRpm, imu.peakAmpG
                            )
                        } else {
                            "Fermo / rumore di fondo"
                        }
                        Text(
                            text = peakLine,
                            style = TabularStyle.copy(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentSky,
                            ),
                        )
                    }
                    Text(
                        text = if (imu.nyquistHz > 0f) String.format(Locale.US, "0–%.0f Hz", imu.nyquistHz) else "—",
                        style = TabularStyle.copy(fontSize = 11.sp, color = InkSecondary),
                    )
                }

                // Axis selector pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (ax in ImuAxis.values()) {
                        val selected = ax == imu.axis
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) Surface2 else Surface1)
                                .border(
                                    1.dp,
                                    if (selected) AccentSky else Hairline,
                                    RoundedCornerShape(8.dp),
                                )
                                .clickable { FlightImuMonitor.setAxis(ax) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = ax.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) AccentSky else InkSecondary,
                            )
                        }
                    }
                }

                FftSpectrumChart(
                    bins = imu.spectrum,
                    nyquistHz = imu.nyquistHz,
                    peakFreqHz = imu.peakFreqHz,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(155.dp),
                )
            }
        }

        // Seismograph / Waveform Panel
        SurfacePanel {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MicroLabel("SISMOGRAFO LIVE (${imu.axis.label.uppercase()})")
                    Text(
                        text = String.format(Locale.US, "Δ max %.3f g", imu.maxLinearG),
                        style = TabularStyle.copy(fontSize = 11.sp, color = AccentEmerald),
                    )
                }
                WaveformChart(
                    samples = imu.waveform,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp),
                )
            }
        }

        // Gyroscope Angular Rates Panel (Roll / Pitch / Yaw)
        if (imu.hasGyro) {
            SurfacePanel {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MicroLabel("GIROSCOPIO (VELOCITÀ ANGOLARI °/S)")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricCell(
                            label = "ROLL (X)",
                            value = String.format(Locale.US, "%+.1f", imu.gyroRollDps),
                            unit = "°/s",
                            color = AccentSky,
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "PITCH (Y)",
                            value = String.format(Locale.US, "%+.1f", imu.gyroPitchDps),
                            unit = "°/s",
                            color = AccentEmerald,
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "YAW (Z)",
                            value = String.format(Locale.US, "%+.1f", imu.gyroYawDps),
                            unit = "°/s",
                            color = AccentViolet,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun GForceBar(totalG: Float, minG: Float, peakG: Float) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(PlotBg)
            .border(1.dp, Hairline, RoundedCornerShape(6.dp)),
    ) {
        val w = size.width
        val h = size.height
        fun xOf(g: Float) = ((g / 2.0f).coerceIn(0f, 1f)) * w

        // 1.0 G center reference
        drawLine(
            color = InkDim,
            start = Offset(xOf(1f), 0f),
            end = Offset(xOf(1f), h),
            strokeWidth = 2f,
        )

        // Min..Peak envelope band
        val xMin = xOf(minG)
        val xMax = xOf(peakG)
        drawRect(
            color = AccentSky.copy(alpha = 0.22f),
            topLeft = Offset(xMin, 3f),
            size = Size((xMax - xMin).coerceAtLeast(2f), h - 6f),
        )

        // Live G needle
        val xCur = xOf(totalG)
        val curCol = when {
            abs(totalG - 1f) >= 0.45f -> AccentCrimson
            abs(totalG - 1f) >= 0.20f -> AccentAmber
            else -> AccentEmerald
        }
        drawLine(
            color = curCol,
            start = Offset(xCur, 0f),
            end = Offset(xCur, h),
            strokeWidth = 5f,
            cap = StrokeCap.Round,
        )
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
            .clip(RoundedCornerShape(10.dp))
            .background(PlotBg)
            .border(1.dp, Hairline, RoundedCornerShape(10.dp))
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
                // Grid lines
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
                        else -> AccentSky
                    }
                    drawRect(
                        color = col,
                        topLeft = Offset(i * barW, h - barH),
                        size = Size((barW - 1f).coerceAtLeast(1f), barH),
                    )
                }
                // Peak frequency vertical marker
                if (nyquistHz > 0f && peakFreqHz > 0f) {
                    val px = ((peakFreqHz / nyquistHz).coerceIn(0f, 1f)) * w
                    drawLine(
                        color = Color.White.copy(alpha = 0.65f),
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
            .clip(RoundedCornerShape(10.dp))
            .background(PlotBg)
            .border(1.dp, Hairline, RoundedCornerShape(10.dp))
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
