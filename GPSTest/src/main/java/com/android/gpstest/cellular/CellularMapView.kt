package com.android.gpstest.cellular

import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.gpstest.ui.theme.CockpitTokens.AccentEmerald
import com.android.gpstest.ui.theme.CockpitTokens.AccentSky
import com.android.gpstest.ui.theme.CockpitTokens.BgDeep
import com.android.gpstest.ui.theme.CockpitTokens.Hairline
import com.android.gpstest.ui.theme.CockpitTokens.InkPrimary
import com.android.gpstest.ui.theme.CockpitTokens.InkSecondary
import com.android.gpstest.ui.theme.CockpitTokens.Surface1
import com.android.gpstest.ui.theme.CockpitTokens.TabularStyle
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import java.io.File

@Composable
internal fun CellularMapTab(
    state: CellRadarState,
    onClearTrail: () -> Unit,
) {
    val context = LocalContext.current
    var followUser by remember { mutableStateOf(true) }
    var centeredOnce by remember { mutableStateOf(false) }

    val servingDot = remember(context) {
        createDotDrawable(context, AndroidColor.rgb(56, 189, 248), AndroidColor.rgb(9, 12, 16), 9f)
    }
    val neighborDot = remember(context) {
        createDotDrawable(context, AndroidColor.rgb(148, 163, 184), AndroidColor.rgb(9, 12, 16), 6f)
    }
    val userDot = remember(context) {
        createDotDrawable(context, AndroidColor.rgb(16, 185, 129), AndroidColor.WHITE, 8f)
    }

    val mapView = remember {
        Configuration.getInstance().apply {
            userAgentValue = "GPSTest-Volo/1.0"
            osmdroidBasePath = File(context.cacheDir, "osmdroid")
            osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(15.2)
            val invertMatrix = ColorMatrix(
                floatArrayOf(
                    -0.88f, 0f, 0f, 0f, 232f,
                    0f, -0.88f, 0f, 0f, 238f,
                    0f, 0f, -0.82f, 0f, 248f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            overlayManager.tilesOverlay.setColorFilter(ColorMatrixColorFilter(invertMatrix))
            controller.setCenter(GeoPoint(45.5, 12.2))
        }
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize(),
            update = { mv ->
                mv.overlays.clear()
                val uLat = state.userLat
                val uLon = state.userLon
                val userPt = if (uLat != null && uLon != null) GeoPoint(uLat, uLon) else null

                val trail = state.coverageTrail
                for (i in 1 until trail.size) {
                    val a = trail[i - 1]
                    val b = trail[i]
                    val line = Polyline(mv).apply {
                        setPoints(listOf(GeoPoint(a.lat, a.lon), GeoPoint(b.lat, b.lon)))
                        outlinePaint.color = rsrpAndroidColor(b.rsrpDbm)
                        outlinePaint.strokeWidth = 9f
                    }
                    mv.overlays.add(line)
                }

                val taMeters = state.serving?.taDistanceM
                if (userPt != null && taMeters != null && taMeters in 20..35000) {
                    val ring = Polygon(mv).apply {
                        points = Polygon.pointsAsCircle(userPt, taMeters.toDouble())
                        fillPaint.color = AndroidColor.argb(24, 56, 189, 248)
                        outlinePaint.color = AndroidColor.argb(215, 56, 189, 248)
                        outlinePaint.strokeWidth = 4f
                        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(18f, 12f), 0f)
                        title = "Anello Timing Advance (~${BandTables.formatDistance(taMeters)})"
                    }
                    mv.overlays.add(ring)
                }

                val servingKey = state.serving?.key
                state.knownTowers.take(60).forEach { tower ->
                    val isServing = tower.cellKey == servingKey
                    val tPt = GeoPoint(tower.lat, tower.lon)
                    if (isServing && userPt != null) {
                        val beam = Polyline(mv).apply {
                            setPoints(listOf(userPt, tPt))
                            outlinePaint.color = AndroidColor.argb(220, 56, 189, 248)
                            outlinePaint.strokeWidth = 5f
                        }
                        mv.overlays.add(beam)
                    }
                    val marker = Marker(mv).apply {
                        position = tPt
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = if (isServing) "Torre servente ${tower.band ?: ""}" else "Torre ${tower.band ?: ""}"
                        snippet = "${tower.operatorName} · TAC ${tower.tac} · CI ${tower.cellId} (±${tower.accuracyM} m)"
                        icon = if (isServing) servingDot else neighborDot
                    }
                    mv.overlays.add(marker)
                }

                if (userPt != null) {
                    val userMarker = Marker(mv).apply {
                        position = userPt
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = "Posizione attuale"
                        snippet = state.serving?.let {
                            "${state.displayTech.shortLabel} ${it.band ?: ""} · ${it.rsrpDbm ?: "—"} dBm"
                        } ?: "GPS attivo"
                        icon = userDot
                    }
                    mv.overlays.add(userMarker)
                    if (followUser || !centeredOnce) {
                        mv.controller.animateTo(userPt)
                        centeredOnce = true
                    }
                } else if (state.servingTower != null && !centeredOnce) {
                    mv.controller.setCenter(GeoPoint(state.servingTower.lat, state.servingTower.lon))
                    centeredOnce = true
                }

                mv.invalidate()
            },
        )

        // Minimal translucent telemetry strip at top
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(BgDeep.copy(alpha = 0.86f))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                val band = state.serving?.band ?: state.displayTech.shortLabel
                val rsrp = state.serving?.rsrpDbm?.let { "$it dBm" } ?: "—"
                Text(
                    text = "${state.operatorName}  $band  $rsrp",
                    style = TabularStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = InkPrimary),
                )
                val taText = state.serving?.taDistanceM?.let { "TA ~${BandTables.formatDistance(it)}" } ?: "TA —"
                val dbText = state.towerDistanceM?.let {
                    "  ·  Torre ${BandTables.formatDistance(it)} ${BandTables.compassSector(state.towerBearingDeg)}"
                } ?: "  ·  ${state.knownTowers.size} torri in cache"
                Text(
                    text = taText + dbText,
                    style = TabularStyle.copy(fontSize = 11.sp, color = InkSecondary),
                )
            }
        }

        // Compact legend bottom-left
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(14.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Surface1.copy(alpha = 0.92f))
                .border(1.dp, Hairline, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DotLegend("Tu", AccentEmerald)
            DotLegend("Torre", AccentSky)
        }

        // Crisp action buttons bottom-right
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.coverageTrail.isNotEmpty()) {
                MapPillButton(label = "Pulisci", onClick = onClearTrail)
            }
            MapPillButton(
                label = "Centra",
                accent = true,
                onClick = {
                    followUser = true
                    val uLat = state.userLat
                    val uLon = state.userLon
                    if (uLat != null && uLon != null) {
                        mapView.controller.animateTo(GeoPoint(uLat, uLon))
                    }
                },
            )
        }
    }
}

@Composable
private fun DotLegend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 11.sp, color = InkSecondary)
    }
}

@Composable
private fun MapPillButton(label: String, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (accent) InkPrimary else Surface1.copy(alpha = 0.94f))
            .border(1.dp, if (accent) InkPrimary else Hairline, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (accent) BgDeep else InkPrimary,
        )
    }
}

private fun rsrpAndroidColor(rsrp: Int): Int = when {
    rsrp >= -85 -> AndroidColor.rgb(16, 185, 129)
    rsrp >= -98 -> AndroidColor.rgb(56, 189, 248)
    rsrp >= -110 -> AndroidColor.rgb(245, 158, 11)
    else -> AndroidColor.rgb(239, 68, 68)
}

private fun createDotDrawable(
    context: android.content.Context,
    fillColor: Int,
    strokeColor: Int,
    radiusDp: Float,
): android.graphics.drawable.BitmapDrawable {
    val d = context.resources.displayMetrics.density
    val r = (radiusDp * d).toInt().coerceAtLeast(6)
    val stroke = 2.5f * d
    val size = ((r + stroke) * 2).toInt().coerceAtLeast(16)
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val cx = size / 2f
    val cy = size / 2f
    val paintFill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = fillColor
        style = android.graphics.Paint.Style.FILL
    }
    val paintStroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = strokeColor
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = stroke
    }
    canvas.drawCircle(cx, cy, r.toFloat(), paintFill)
    canvas.drawCircle(cx, cy, r.toFloat(), paintStroke)
    return android.graphics.drawable.BitmapDrawable(context.resources, bmp)
}
