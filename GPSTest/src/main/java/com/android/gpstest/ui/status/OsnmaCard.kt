/*
 * Copyright (C) 2026 The GPSTest contributors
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

import android.location.LocationManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.gpstest.R
import com.android.gpstest.library.data.OsnmaUiState
import com.android.gpstest.library.data.ReceiverClockStatus
import com.android.gpstest.library.data.TimeSource
import com.android.gpstest.library.osnma.Gst
import com.android.gpstest.library.osnma.KeySource
import com.android.gpstest.library.osnma.MacFunction
import com.android.gpstest.library.osnma.NmaStatus
import com.android.gpstest.library.osnma.OsnmaCardState
import com.android.gpstest.library.osnma.OsnmaEstimate
import com.android.gpstest.library.osnma.OsnmaEstimator
import com.android.gpstest.library.osnma.OsnmaEvent
import com.android.gpstest.library.osnma.OsnmaMainState
import com.android.gpstest.library.osnma.OsnmaMark
import com.android.gpstest.library.osnma.OsnmaStatistics
import com.android.gpstest.library.osnma.OsnmaStatus
import com.android.gpstest.library.osnma.OsnmaStatus.Phase
import com.android.gpstest.library.util.SatelliteUtils
import com.android.gpstest.library.osnma.OsnmaWarning
import com.android.gpstest.library.osnma.SatelliteAuthStatus
import com.android.gpstest.library.osnma.SubframePageView
import com.android.gpstest.library.osnma.TimeSync
import com.android.gpstest.ui.theme.CockpitTokens
import com.android.gpstest.ui.theme.HairlineDivider
import com.android.gpstest.ui.theme.MicroLabel
import com.android.gpstest.ui.theme.StatusChip
import com.android.gpstest.ui.theme.SurfacePanel
import kotlin.math.ceil
import kotlin.math.roundToInt

// Tinte semantiche Aviation OLED (la schermata Stato e' sempre scura)
private val Green = CockpitTokens.AccentEmerald
private val Amber = CockpitTokens.AccentAmber

/** Verde per i testi */
private val greenText: Color = CockpitTokens.AccentEmerald

/** Ambra per i testi */
private val amberText: Color = CockpitTokens.AccentAmber
private val Gray = CockpitTokens.InkSecondary

/** Rosso per errori e allarmi (al posto di MaterialTheme.colors.error) */
private val errorRed: Color = CockpitTokens.AccentCrimson

/**
 * Shows the state of Galileo OSNMA (Open Service Navigation Message Authentication): whether
 * the navigation data broadcast by each Galileo satellite has been cryptographically
 * authenticated. Collapsed, it's a single line with the status; tap to expand it with all the
 * details. Hidden on devices that have never delivered Galileo I/NAV pages.
 */
@Composable
fun OsnmaCard(state: OsnmaUiState, modifier: Modifier = Modifier) {
    // Only show the card on devices that provide (or have provided) Galileo I/NAV messages, or
    // that say they provide navigation messages (Android 12 and up)
    val context = LocalContext.current
    val navMessagesSupported = remember {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SatelliteUtils.isNavMessagesSupported(
                    context.getSystemService(LocationManager::class.java)
                )
    }
    val known = navMessagesSupported || state.inavSeenBefore || state.inavPagesReceived > 0 ||
            state.status != null || state.keysRevoked
    if (!state.enabled || !known) return
    var expanded by remember { mutableStateOf(osnmaCardExpanded) }
    val status = state.status

    // Pannello Aviation OLED toccabile: il ripple resta dentro gli angoli arrotondati
    SurfacePanel(
        modifier = modifier
            .clip(CockpitTokens.PanelShape)
            .clickable {
                expanded = !expanded
                osnmaCardExpanded = expanded
            }
    ) {
        Column {
            val cardState = state.cardState
            Header(state, cardState, expanded)
            if (expanded) {
                SectionDivider(top = 14.dp)
                val description = phaseDescription(state)
                val inProgress = cardState.main == OsnmaMainState.IN_PROGRESS
                Text(
                    // Without an estimate (see the Expected row), the usual time
                    text = if (inProgress && state.estimate == null) {
                        description + " " + stringResource(R.string.osnma_waiting_time)
                    } else {
                        description
                    },
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = CockpitTokens.InkPrimary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                if (state.clockOffsetTooLarge) {
                    val slowMac = state.timeSync == TimeSync.SLOW_MAC_ONLY
                    Text(
                        text = stringResource(
                            if (slowMac) {
                                R.string.osnma_clock_offset_slow_mac
                            } else {
                                R.string.osnma_clock_offset_warning
                            },
                            state.clockOffsetSeconds ?: 0L
                        ),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = if (slowMac) amberText else errorRed,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                if (state.poorReception) {
                    Text(
                        text = receptionHint(state),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = amberText,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                SectionDivider()
                Details(status, cardState.main, state.estimate)
                Expanded(state)
            }
        }
    }
}

/** Remembers whether the card is expanded while the app runs (e.g. when switching screens) */
private var osnmaCardExpanded = false

/**
 * The header row: title, main state chip, the number of authenticated (green seal) and failing
 * (red seal) satellites, a progress indicator while authentication is in progress, and the
 * expand/collapse chevron
 */
@Composable
private fun Header(state: OsnmaUiState, cardState: OsnmaCardState, expanded: Boolean) {
    val status = state.status
    // Riga 1: titolo, tempo atteso con indicatore di avanzamento, freccia apri/chiudi
    Row(verticalAlignment = Alignment.CenterVertically) {
        MicroLabel(stringResource(R.string.osnma_title).uppercase(), Modifier.weight(1f))
        if (cardState.main == OsnmaMainState.IN_PROGRESS && !state.pagesStalled) {
            // The expected time in short, e.g. "~3 min"; the Expected row has the details
            state.estimate?.seconds?.let {
                Text(
                    text = shortEstimate(it),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = amberText,
                    style = CockpitTokens.TabularStyle,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            val progressDescription = stringResource(R.string.osnma_in_progress)
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(14.dp)
                    .semantics { contentDescription = progressDescription },
                color = amberText,
                strokeWidth = 2.dp
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_osnma_expand_more),
            contentDescription = stringResource(
                if (expanded) R.string.osnma_collapse else R.string.osnma_expand
            ),
            tint = CockpitTokens.InkSecondary,
            modifier = Modifier
                .padding(start = 6.dp)
                .size(22.dp)
                .rotate(if (expanded) 180f else 0f)
        )
    }
    Spacer(Modifier.height(8.dp))
    // Riga 2: stato principale grande e colorato, a destra i satelliti autenticati / falliti
    Row(verticalAlignment = Alignment.CenterVertically) {
        MainStateLabel(cardState.main, Modifier.weight(1f))
        val authenticated = status?.authenticatedSatellites?.size ?: 0
        val failed = status?.recentFailures()?.size ?: 0
        if (authenticated > 0) SatelliteCount(OsnmaMark.AUTHENTICATED, authenticated)
        if (failed > 0) SatelliteCount(OsnmaMark.FAILED, failed)
    }
    // Riga 3: chip di avviso, a capo se non stanno su una riga
    if (cardState.warnings.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        ChipFlow {
            cardState.warnings.forEach { WarningChip(it) }
        }
    }
}

/** The expected time in short, for the header: "<1 min" or "~3 min" */
@Composable
private fun shortEstimate(seconds: Long): String =
    if (seconds < 60) stringResource(R.string.osnma_eta_short_under_minute)
    else stringResource(R.string.osnma_eta_short_minutes, ceil(seconds / 60.0).toInt())

/**
 * When authentication is expected and what it's waiting for, e.g. "In about 3 min: waiting for the
 * TESLA root key (5 of 8 parts)"
 */
@Composable
private fun estimateText(e: OsnmaEstimate): String {
    val reason = when (e.waitingFor) {
        OsnmaEstimate.WaitingFor.PUBLIC_KEY ->
            return stringResource(R.string.osnma_eta_public_key)
        OsnmaEstimate.WaitingFor.KROOT -> {
            val (have, total) = e.parts ?: (0 to 0)
            if (total > 0) stringResource(R.string.osnma_eta_kroot, have, total)
            else stringResource(R.string.osnma_eta_kroot_unknown_total, have)
        }
        OsnmaEstimate.WaitingFor.TAGS -> stringResource(R.string.osnma_eta_tags)
    }
    val seconds = e.seconds
    val time = when {
        e.overdue -> stringResource(R.string.osnma_eta_overdue)
        seconds == null -> stringResource(R.string.osnma_eta_few_minutes)
        seconds < 60 -> stringResource(R.string.osnma_eta_under_minute)
        else -> stringResource(R.string.osnma_eta_minutes, ceil(seconds / 60.0).toInt())
    }
    return stringResource(R.string.osnma_eta_value, time, reason)
}

/**
 * A seal followed by a number of satellites, e.g. "✔ 7". Only the number is shown, so that the
 * header fits on narrow screens next to the chip; screen readers get the full sentence.
 */
@Composable
private fun SatelliteCount(mark: OsnmaMark, count: Int) {
    val description = stringResource(
        if (mark == OsnmaMark.AUTHENTICATED) {
            R.string.osnma_count_authenticated
        } else {
            R.string.osnma_count_failed
        },
        count
    )
    val color = if (mark == OsnmaMark.AUTHENTICATED) greenText else errorRed
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .padding(start = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = description }
    ) {
        OsnmaMarkIcon(mark, size = 18.dp)
        Text(
            text = count.toString(),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = color,
            style = CockpitTokens.TabularStyle,
            maxLines = 1,
            modifier = Modifier.padding(start = 5.dp)
        )
    }
}

/**
 * The main state (see [OsnmaMainState]): a status dot and the state in large colored type, so
 * it reads at a glance
 */
@Composable
private fun MainStateLabel(main: OsnmaMainState, modifier: Modifier = Modifier) {
    val (color, textId) = when (main) {
        OsnmaMainState.NO_DATA -> Pair(Gray, R.string.osnma_chip_no_data)
        OsnmaMainState.IN_PROGRESS -> Pair(Amber, R.string.osnma_chip_waiting)
        OsnmaMainState.AUTHENTICATED -> Pair(Green, R.string.osnma_chip_authenticated)
        OsnmaMainState.DONT_USE -> Pair(errorRed, R.string.osnma_chip_dont_use)
        OsnmaMainState.ALERT -> Pair(errorRed, R.string.osnma_chip_alert)
        OsnmaMainState.TIME_NOT_VERIFIED ->
            Pair(errorRed, R.string.osnma_chip_time)
    }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = stringResource(textId),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.3.sp,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 9.dp)
        )
    }
}

/** The chip of a warning (see [OsnmaWarning]), shown below the main state */
@Composable
private fun WarningChip(warning: OsnmaWarning) {
    val (color, textId) = when (warning) {
        OsnmaWarning.FAILED_TAGS -> Pair(errorRed, R.string.osnma_chip_failures)
        OsnmaWarning.POOR_RECEPTION -> Pair(Amber, R.string.osnma_chip_poor_reception)
        OsnmaWarning.SLOW_MAC_ONLY -> Pair(Amber, R.string.osnma_chip_slow_mac)
    }
    StatusChip(stringResource(textId), color)
}

/**
 * Places its children side by side, vertically centered, and continues on the next line when
 * the width runs out (like FlowRow, which this Compose version doesn't have)
 */
@Composable
private fun ChipFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val gapPx = with(LocalDensity.current) { 6.dp.roundToPx() }
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        // Split into lines that fit the available width
        val lines = mutableListOf<MutableList<Placeable>>()
        var lineWidth = 0
        placeables.forEach { p ->
            val line = lines.lastOrNull()
            if (line == null || lineWidth + gapPx + p.width > constraints.maxWidth) {
                lines.add(mutableListOf(p))
                lineWidth = p.width
            } else {
                line.add(p)
                lineWidth += gapPx + p.width
            }
        }
        val lineHeights = lines.map { line -> line.maxOf { it.height } }
        val height = lineHeights.sum() + gapPx / 2 * (lines.size - 1).coerceAtLeast(0)
        val contentWidth = lines.maxOfOrNull { line ->
            line.sumOf { it.width } + gapPx * (line.size - 1)
        } ?: 0
        layout(
            contentWidth.coerceIn(constraints.minWidth, constraints.maxWidth),
            height.coerceIn(constraints.minHeight, constraints.maxHeight)
        ) {
            var y = 0
            lines.forEachIndexed { i, line ->
                var x = 0
                line.forEach { p ->
                    p.placeRelative(x, y + (lineHeights[i] - p.height) / 2)
                    x += p.width + gapPx
                }
                y += lineHeights[i] + gapPx / 2
            }
        }
    }
}

/** Filetto tra le sezioni della card espansa */
@Composable
private fun SectionDivider(top: Dp = 10.dp, bottom: Dp = 10.dp) {
    HairlineDivider(Modifier.padding(top = top, bottom = bottom))
}

/** One sentence explaining the current state, shown at the top of the expanded card */
@Composable
private fun phaseDescription(state: OsnmaUiState): String {
    val status = state.status
    if (state.keysRevoked) return stringResource(R.string.osnma_phase_alert)
    if (status == null) {
        return if (state.inavPagesReceived > 0) {
            stringResource(R.string.osnma_phase_syncing)
        } else {
            stringResource(R.string.osnma_phase_no_data)
        }
    }
    return when (status.phase) {
        Phase.NO_DATA -> stringResource(R.string.osnma_phase_no_data)
        Phase.NO_OSNMA -> stringResource(R.string.osnma_phase_no_osnma)
        Phase.WAITING_FOR_PUBLIC_KEY -> stringResource(R.string.osnma_phase_waiting_public_key)
        Phase.WAITING_FOR_KROOT -> stringResource(R.string.osnma_phase_waiting_kroot)
        Phase.WAITING_FOR_TAGS -> if (state.clockOffsetSeconds == null) {
            stringResource(R.string.osnma_phase_waiting_time)
        } else {
            stringResource(R.string.osnma_phase_waiting_tags)
        }
        Phase.AUTHENTICATING -> stringResource(
            R.string.osnma_phase_authenticating,
            status.authenticatedSatellites.size
        )
        Phase.DONT_USE -> stringResource(R.string.osnma_phase_dont_use)
        Phase.ALERT -> stringResource(R.string.osnma_phase_alert)
    }
}

/**
 * The main fields. They're always shown, with a placeholder until they're known, so that the card
 * keeps its layout while authentication progresses.
 */
@Composable
private fun Details(status: OsnmaStatus?, main: OsnmaMainState, estimate: OsnmaEstimate?) {
    DetailRow(
        R.string.osnma_label_expected,
        when (main) {
            OsnmaMainState.AUTHENTICATED -> stringResource(R.string.osnma_eta_done)
            OsnmaMainState.DONT_USE, OsnmaMainState.ALERT, OsnmaMainState.TIME_NOT_VERIFIED ->
                stringResource(R.string.osnma_eta_not_possible)
            OsnmaMainState.IN_PROGRESS, OsnmaMainState.NO_DATA ->
                estimate?.takeIf { main == OsnmaMainState.IN_PROGRESS }?.let { estimateText(it) }
                    ?: stringResource(R.string.osnma_value_unknown)
        }
    )
    RootKeyRow(status)
    val header = status?.nmaHeader
    DetailRow(
        R.string.osnma_label_status,
        if (header != null) {
            val nmas = when (header.nmaStatus) {
                NmaStatus.OPERATIONAL -> stringResource(R.string.osnma_nmas_operational)
                NmaStatus.TEST -> stringResource(R.string.osnma_nmas_test)
                NmaStatus.DONT_USE -> stringResource(R.string.osnma_nmas_dont_use)
                NmaStatus.RESERVED -> stringResource(R.string.osnma_nmas_reserved)
            }
            nmas
        } else {
            stringResource(R.string.osnma_value_unknown)
        },
        // Intestazione NMA autenticata: sigillo verde dopo il valore (prima era " ✓")
        verified = header != null && status.nmaHeaderAuthenticated
    )

    val key = status?.publicKey
    DetailRow(
        R.string.osnma_label_public_key,
        if (key != null) {
            val source = when (key.source) {
                KeySource.SIGNAL -> stringResource(R.string.osnma_key_source_signal)
                KeySource.MERKLE_FILE -> stringResource(R.string.osnma_key_source_merkle_file)
                KeySource.IMPORTED -> stringResource(R.string.osnma_key_source_imported)
                KeySource.BUILT_IN -> stringResource(R.string.osnma_key_source_built_in)
            }
            stringResource(R.string.osnma_public_key_value, key.pkid, key.curveName, source)
        } else {
            stringResource(R.string.osnma_public_key_none)
        }
    )

    val tesla = status?.teslaKey
    DetailRow(
        R.string.osnma_label_chain,
        if (tesla != null) {
            val mac = if (tesla.chain.macFunction == MacFunction.HMAC_SHA_256) {
                "HMAC-SHA-256"
            } else {
                "CMAC-AES"
            }
            val chain = stringResource(
                R.string.osnma_chain_value,
                tesla.chain.chainId,
                mac,
                tesla.chain.tagSizeBits,
                formatGst(tesla.gstSubframe)
            )
            when {
                status.warmStartBuiltIn ->
                    chain + " " + stringResource(R.string.osnma_chain_built_in)
                status.warmStart -> chain + " " + stringResource(R.string.osnma_chain_warm_start)
                else -> chain
            }
        } else {
            val progress = status?.krootProgress
            when {
                progress == null -> stringResource(R.string.osnma_kroot_waiting)
                progress.second > 0 ->
                    stringResource(R.string.osnma_kroot_progress, progress.first, progress.second)
                else -> stringResource(R.string.osnma_kroot_progress_unknown, progress.first)
            }
        }
    )

    val authenticated = status?.authenticatedSatellites.orEmpty()
    if (authenticated.isNotEmpty()) {
        val byFormat = stringResource(R.string.osnma_authenticated_by)
        val alsoByFormat = stringResource(R.string.osnma_authenticated_also_by)
        DetailRow(
            R.string.osnma_label_authenticated,
            authenticated.joinToString(" ") { authenticatedText(it, byFormat, alsoByFormat) },
            color = greenText
        )
    } else {
        DetailRow(R.string.osnma_label_authenticated, stringResource(R.string.osnma_value_none_yet))
    }
    val failed = status?.recentFailures().orEmpty()
    if (failed.isNotEmpty()) {
        DetailRow(
            R.string.osnma_label_failed,
            failed.joinToString(" ") { "E%02d (%d)".format(it.svn, it.tagsFailed) },
            color = errorRed
        )
    } else {
        DetailRow(R.string.osnma_label_failed, stringResource(R.string.osnma_value_none))
    }
}

/**
 * The diagnostic part of the expanded card, below [Details]: tag and page counters, data layout,
 * device parity, subframe completeness, Galileo time, page timing, clock offset, the latest
 * events and a short explanation of OSNMA
 */
@Composable
private fun Expanded(state: OsnmaUiState) {
    val status = state.status
    val s = status?.statistics ?: OsnmaStatistics()
    val unknown = stringResource(R.string.osnma_value_unknown)
    Column {
        SectionDivider()
        DetailRow(
            R.string.osnma_label_tags,
            stringResource(
                R.string.osnma_tags_value,
                s.tagsOk + s.dummyTagsOk,
                s.tagsOkAdkd0,
                s.tagsOkAdkd4,
                s.tagsOkAdkd12,
                s.tagsFailed + s.dummyTagsFailed
            )
        )
        DetailRow(
            R.string.osnma_label_pages,
            stringResource(
                R.string.osnma_pages_value,
                state.inavPagesReceived,
                s.pages,
                s.osnmaPages,
                state.pagesWithoutTime,
                s.pagesRejected + state.pagesWrongSize,
                state.pagesCorrupted + s.crcErrors,
                state.pagesRepaired,
                state.pagesRepeated
            )
        )
        DetailRow(
            R.string.osnma_label_layout,
            when (state.layoutOffsetBits) {
                null -> unknown
                0 -> stringResource(R.string.osnma_layout_standard)
                else -> stringResource(R.string.osnma_layout_shifted)
            }
        )
        DetailRow(
            R.string.osnma_label_device_parity,
            stringResource(
                R.string.osnma_device_parity_value,
                state.pagesParityPassed,
                state.inavPagesReceived,
                state.crcFailedButParityPassed
            )
        )
        // How many subframes arrive completely: a measure of reception. Authentication works
        // page by page and doesn't need complete subframes. The share is shown once there are
        // enough subframes for it to be meaningful, the counts right away.
        val completed = s.subframesCompletedCounted.coerceAtLeast(0)
        DetailRow(
            R.string.osnma_label_subframes,
            s.subframeCompleteness?.let {
                stringResource(
                    R.string.osnma_subframes_value,
                    completed,
                    s.subframesStarted,
                    (it * 100).roundToInt()
                )
            } ?: if (s.subframesStarted > 0) {
                stringResource(R.string.osnma_subframes_value_early, completed, s.subframesStarted)
            } else {
                unknown
            }
        )
        SectionDivider()
        PageGrid(status?.pages)
        SectionDivider()
        DetailRow(R.string.osnma_label_gst, status?.gst?.let { formatGst(it) } ?: unknown)
        val timing = stringResource(
            when {
                state.timingUsesReceiverClock -> R.string.osnma_timing_receiver_clock
                state.timingUsesSubframeNumbers -> R.string.osnma_timing_subframe_numbers
                else -> R.string.osnma_timing_word_types
            },
            state.timingCorrections
        )
        val receiverClock = receiverClockReason(state.receiverClockStatus)
        DetailRow(
            R.string.osnma_label_timing,
            if (state.timingUsesReceiverClock || receiverClock == null) {
                timing
            } else {
                timing + " " + stringResource(R.string.osnma_receiver_clock_unused, receiverClock)
            }
        )
        DetailRow(
            R.string.osnma_label_clock_offset,
            state.clockOffsetSeconds?.let {
                stringResource(
                    when (state.timeSource) {
                        TimeSource.TRUSTED_TIME -> R.string.osnma_clock_offset_trusted
                        TimeSource.NETWORK_TIME -> R.string.osnma_clock_offset_network
                        TimeSource.DEVICE_CLOCK -> R.string.osnma_clock_offset_device
                    },
                    it
                )
            } ?: unknown
        )
        if (state.trustingPlatformParity) {
            SmallText(stringResource(R.string.osnma_trusting_parity), FontStyle.Italic)
        }
        val events = status?.events?.takeLast(MAX_EVENTS_SHOWN)?.reversed()
        if (!events.isNullOrEmpty()) SectionDivider()
        events?.forEach { e ->
            val color = when (e.type) {
                OsnmaEvent.Type.ERROR -> errorRed
                OsnmaEvent.Type.WARNING -> amberText
                OsnmaEvent.Type.SUCCESS -> greenText
                OsnmaEvent.Type.INFO -> CockpitTokens.InkSecondary
            }
            Text(
                text = "${formatGst(e.gst)}  ${e.message}",
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = color,
                style = CockpitTokens.TabularStyle,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        SectionDivider(bottom = 0.dp)
        SmallText(stringResource(R.string.osnma_explanation), FontStyle.Italic)
    }
}

/** Why the receiver clock isn't used for page timing, or null if it is (or nearly) */
@Composable
private fun receiverClockReason(status: ReceiverClockStatus): String? = when (status) {
    ReceiverClockStatus.OK -> null
    ReceiverClockStatus.NO_MEASUREMENTS ->
        stringResource(R.string.osnma_receiver_clock_no_measurements)
    ReceiverClockStatus.ANDROID_TOO_OLD -> stringResource(R.string.osnma_receiver_clock_android)
    ReceiverClockStatus.NO_FULL_BIAS -> stringResource(R.string.osnma_receiver_clock_no_full_bias)
    ReceiverClockStatus.UNCERTAIN -> stringResource(R.string.osnma_receiver_clock_uncertain)
    ReceiverClockStatus.NO_ELAPSED_TIME -> stringResource(R.string.osnma_receiver_clock_no_elapsed)
    ReceiverClockStatus.INVALID -> stringResource(R.string.osnma_receiver_clock_invalid)
}

/** Hint shown when too many Galileo pages are missing or they stopped arriving */
@Composable
private fun receptionHint(state: OsnmaUiState): String {
    val cause = if (state.pagesStalled) {
        stringResource(R.string.osnma_reception_stalled)
    } else {
        val percent = ((state.status?.statistics?.subframeCompleteness ?: 0.0) * 100).roundToInt()
        stringResource(R.string.osnma_reception_incomplete, percent)
    }
    return cause + " " + stringResource(R.string.osnma_reception_advice)
}

/**
 * A row of the card: [label] on the left in secondary ink, [value] on the right with tabular
 * digits; [verified] adds a green OSNMA seal after the value
 */
@Composable
private fun DetailRow(
    @StringRes label: Int,
    value: String,
    color: Color = CockpitTokens.InkPrimary,
    verified: Boolean = false,
) {
    Row(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(
            text = stringResource(label),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = CockpitTokens.InkSecondary,
            modifier = Modifier
                .alignByBaseline()
                .width(VALUE_START)
                .padding(end = 10.dp)
        )
        Text(
            text = value,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Medium,
            color = color,
            style = CockpitTokens.TabularStyle,
            modifier = Modifier
                .alignByBaseline()
                .weight(1f, fill = false)
        )
        if (verified) {
            Spacer(Modifier.width(5.dp))
            OsnmaMarkIcon(OsnmaMark.AUTHENTICATED, size = 15.dp)
        }
    }
}

/**
 * A satellite in the Authenticated row, with the satellites whose tags authenticated it if they
 * include others (cross-authentication): "E06 (by E31)", "E23 (also by E05)", or just "E31"
 */
private fun authenticatedText(
    sat: SatelliteAuthStatus,
    byFormat: String,
    alsoByFormat: String
): String {
    val name = "E%02d".format(sat.svn)
    val others = sat.cedAuthenticatedBy.filter { it != sat.svn }
    if (others.isEmpty()) return name
    val list = others.joinToString(", ") { "E%02d".format(it) }
    val format = if (sat.svn in sat.cedAuthenticatedBy) alsoByFormat else byFormat
    return String.format(format, name, list)
}

// Colors of the root key bar and the page grid (palette Aviation OLED)
private val partGreen: Color = CockpitTokens.AccentEmerald
private val pageReceived: Color = CockpitTokens.AccentSky
private val pageMissing: Color = CockpitTokens.AccentCrimson
private val placeholder: Color = CockpitTokens.Hairline

/** Where the values start in a [DetailRow], for content below the value */
private val VALUE_START = 112.dp

/**
 * The TESLA root key, always shown: where it came from, or how many of its parts have been
 * received, with a bar of numbered parts that fill where they belong. The satellites broadcast
 * the parts in their own order, byte by byte, so parts fill in any order and can be partly
 * received. Until part 1 says how many there are, the current number is assumed.
 */
@Composable
private fun RootKeyRow(status: OsnmaStatus?) {
    val pkid = status?.publicKey?.pkid
    val blocks = status?.krootBlocks
    val (text, fills) = when {
        status?.teslaKey != null -> {
            val source = when {
                status.warmStartBuiltIn && pkid != null ->
                    stringResource(R.string.osnma_kroot_built_in, pkid)
                status.warmStart -> stringResource(R.string.osnma_kroot_previous_session)
                pkid != null -> stringResource(R.string.osnma_kroot_signal, pkid)
                else -> stringResource(R.string.osnma_kroot_signal_plain)
            }
            source to List(blocks?.first?.size ?: OsnmaEstimator.EXPECTED_KROOT_PARTS) { 1f }
        }
        blocks != null -> {
            val (fill, known) = blocks
            val full = fill.count { it >= 1f }
            val text = if (known) {
                stringResource(R.string.osnma_kroot_parts, full, fill.size)
            } else {
                stringResource(R.string.osnma_kroot_parts_assumed, full, fill.size)
            }
            text to fill
        }
        else -> stringResource(R.string.osnma_kroot_none) to
                List(OsnmaEstimator.EXPECTED_KROOT_PARTS) { 0f }
    }
    DetailRow(R.string.osnma_label_kroot, text)
    Row(
        modifier = Modifier
            .padding(start = VALUE_START, top = 3.dp, bottom = 3.dp)
            .widthIn(max = 300.dp)
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = text },
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        fills.forEachIndexed { i, fill ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(placeholder)
            ) {
                if (fill > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(fill.coerceAtMost(1f))
                            .background(partGreen)
                    )
                }
                Text(
                    text = (i + 1).toString(),
                    fontSize = 9.sp,
                    color = if (fill >= 0.5f) CockpitTokens.BgDeep else CockpitTokens.InkSecondary,
                    fontWeight = FontWeight.SemiBold,
                    style = CockpitTokens.TabularStyle,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

/**
 * The pages of the current subframe, one line per satellite sending OSNMA: received (filled),
 * missing, i.e. not delivered (red outline), arrived but unusable (red, filled), before the
 * satellite was received at all (dot, e.g. when it rose in the middle of the subframe) and still
 * to come (grey). Pages are placed by their time, so the
 * columns are the same two seconds for every satellite.
 */
@Composable
private fun PageGrid(view: SubframePageView?) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    // Aligned with the values where it fits; on narrow screens it moves left, and only if that's
    // not enough the cells get smaller
    val rowWidth = GRID_NAME_WIDTH + GRID_COUNT_WIDTH +
            PAGE_CELL * PAGES_PER_SUBFRAME + PAGE_GAP * (PAGES_PER_SUBFRAME - 1)
    val start = (maxWidth - rowWidth).coerceIn(0.dp, VALUE_START)
    val cell = if (maxWidth >= rowWidth) PAGE_CELL else
        ((maxWidth - GRID_NAME_WIDTH - GRID_COUNT_WIDTH - PAGE_GAP * (PAGES_PER_SUBFRAME - 1)) /
                PAGES_PER_SUBFRAME).coerceAtLeast(MIN_PAGE_CELL)
    Column(modifier = Modifier.padding(start = start, top = 2.dp, bottom = 2.dp)) {
        Text(
            text = if (view == null) {
                stringResource(R.string.osnma_pages_unknown)
            } else {
                stringResource(
                    R.string.osnma_pages_current,
                    view.currentPage + 1,
                    PAGES_PER_SUBFRAME
                )
            },
            fontSize = 11.sp,
            color = CockpitTokens.InkSecondary,
            style = CockpitTokens.TabularStyle
        )
        view?.satellites?.forEach { sat ->
            val due = (view.currentPage + 1 - sat.trackedFrom).coerceAtLeast(0)
            val received = (0..view.currentPage).count { sat.received(it) }
            val name = "E%02d".format(sat.svn)
            val description = stringResource(R.string.osnma_pages_description, name, received, due)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .clearAndSetSemantics { contentDescription = description }
            ) {
                Text(
                    text = name,
                    fontSize = 11.sp,
                    color = CockpitTokens.InkPrimary,
                    style = CockpitTokens.TabularStyle,
                    modifier = Modifier.width(GRID_NAME_WIDTH)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(PAGE_GAP)) {
                    for (page in 0 until PAGES_PER_SUBFRAME) {
                        PageCell(
                            size = cell,
                            state = when {
                                page > view.currentPage -> PageState.FUTURE
                                sat.received(page) -> PageState.RECEIVED
                                sat.unusable(page) -> PageState.UNUSABLE
                                page < sat.trackedFrom -> PageState.BEFORE_TRACKING
                                else -> PageState.MISSING
                            }
                        )
                    }
                }
                Text(
                    text = "$received/$due",
                    fontSize = 11.sp,
                    color = CockpitTokens.InkSecondary,
                    style = CockpitTokens.TabularStyle,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
        // Always the full legend, so the card keeps its layout
        ChipFlow(modifier = Modifier.padding(top = 6.dp)) {
            LegendItem(PageState.RECEIVED, R.string.osnma_pages_legend_received)
            LegendItem(PageState.MISSING, R.string.osnma_pages_legend_missing)
            LegendItem(PageState.UNUSABLE, R.string.osnma_pages_legend_unusable)
            LegendItem(PageState.BEFORE_TRACKING, R.string.osnma_pages_legend_before)
            LegendItem(PageState.FUTURE, R.string.osnma_pages_legend_future)
        }
    }
}

/**
 * MISSING: the platform didn't deliver the page; UNUSABLE: it arrived, but failed the CRC or had
 * no certain time, so it couldn't be used
 */
private enum class PageState { RECEIVED, MISSING, UNUSABLE, BEFORE_TRACKING, FUTURE }

private const val PAGES_PER_SUBFRAME = 15

/** Page grid: cell size and gap, and the space for the satellite name and the count */
private val PAGE_CELL = 9.dp
private val MIN_PAGE_CELL = 5.dp
private val PAGE_GAP = 2.dp
private val GRID_NAME_WIDTH = 30.dp
private val GRID_COUNT_WIDTH = 36.dp

/** One page of the grid; the states differ in shape too, not only in color */
@Composable
private fun PageCell(state: PageState, size: Dp = PAGE_CELL) {
    val shape = RoundedCornerShape(2.dp)
    val modifier = Modifier.size(size)
    when (state) {
        PageState.RECEIVED -> Box(modifier.clip(shape).background(pageReceived))
        PageState.MISSING -> Box(modifier.border(1.5.dp, pageMissing, shape))
        PageState.UNUSABLE -> Box(modifier.clip(shape).background(pageMissing.copy(alpha = 0.5f)))
        PageState.FUTURE -> Box(modifier.clip(shape).background(placeholder))
        PageState.BEFORE_TRACKING -> Box(modifier, contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(3.dp)
                    .clip(CircleShape)
                    .background(CockpitTokens.InkDim)
            )
        }
    }
}

@Composable
private fun LegendItem(state: PageState, @StringRes label: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PageCell(state)
        Text(
            text = stringResource(label),
            fontSize = 10.sp,
            color = CockpitTokens.InkSecondary,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

/** Small text, e.g. for the explanation at the bottom of the card */
@Composable
private fun SmallText(text: String, fontStyle: FontStyle = FontStyle.Normal) {
    Text(
        text = text,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontStyle = fontStyle,
        color = CockpitTokens.InkSecondary,
        modifier = Modifier.padding(top = 8.dp)
    )
}

/** Formats a GST as "WN 1385 Tue 14:30:00" */
private fun formatGst(gst: Gst): String {
    val day = gst.tow / 86400
    val secondOfDay = gst.tow % 86400
    val days = arrayOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    return "WN %d %s %02d:%02d:%02d".format(
        gst.wn, days[day], secondOfDay / 3600, (secondOfDay / 60) % 60, secondOfDay % 60
    )
}

private const val MAX_EVENTS_SHOWN = 10
