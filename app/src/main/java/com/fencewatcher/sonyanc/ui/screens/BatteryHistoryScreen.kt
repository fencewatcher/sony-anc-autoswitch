package com.fencewatcher.sonyanc.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fencewatcher.sonyanc.data.BatteryChartData
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.device.HeadphoneState
import com.fencewatcher.sonyanc.ui.components.AppCard
import com.fencewatcher.sonyanc.ui.components.BatteryChart
import com.fencewatcher.sonyanc.ui.components.EmptyHint
import com.fencewatcher.sonyanc.ui.components.SectionLabel
import com.fencewatcher.sonyanc.ui.theme.Amber
import com.fencewatcher.sonyanc.ui.theme.Mint
import com.fencewatcher.sonyanc.ui.theme.Outline
import com.fencewatcher.sonyanc.ui.theme.Sky
import com.fencewatcher.sonyanc.ui.theme.TextPrimary
import com.fencewatcher.sonyanc.ui.theme.TextSecondary
import com.fencewatcher.sonyanc.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BatteryHistoryScreen(state: HeadphoneState) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val address = state.address.orEmpty()
    val now = remember(address, state.batteryUpdatedAt) { System.currentTimeMillis() }
    val samples = remember(address, state.batteryUpdatedAt) {
        BatteryHistory.historyFor(context, address, now - WINDOW_MS)
    }
    val stats = remember(address, state.batteryUpdatedAt) {
        BatteryHistory.drainByMode(context, address, now - WINDOW_MS)
    }
    val estimate = remember(address, state.battery, state.batteryUpdatedAt) {
        BatteryHistory.estimate(address)
    }

    val first = samples.firstOrNull()?.t ?: (now - WINDOW_MS)
    val from = maxOf(first, now - WINDOW_MS)
    val to = maxOf(now, samples.lastOrNull()?.t ?: now)
    val series = remember(samples, from, to) {
        BatteryChartData.build(samples, from, to)
    }
    var selected by remember(series) { mutableStateOf<BatteryChartData.Point?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionLabel("Battery")
            SummaryCard(
                state = state,
                samples = samples,
                estimate = estimate,
                now = now,
            )
        }

        item {
            SectionLabel("Last 14 days")
            AppCard {
                if (samples.size < 2) {
                    EmptyHint("Not enough samples yet. The estimate needs a few readings over time.")
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Battery level",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            "tap to inspect",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    BatteryChart(
                        series = series,
                        selected = selected,
                        onSelect = { selected = it },
                    )
                    Spacer(Modifier.height(8.dp))
                    Legend()
                    Spacer(Modifier.height(8.dp))
                    Text(
                        selected?.let {
                            "${formatDateTime(it.t)} · ${it.level.toInt()}% " +
                                "(range ${it.min}–${it.max}%) · " +
                                "${it.samples} samples · ${if (it.charging) "charging" else "discharging"}"
                        } ?: "No point selected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected != null) TextSecondary else TextTertiary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${samples.size} samples · ${formatDate(samples.first().t)} → ${formatDate(samples.last().t)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                }
            }
        }

        item {
            SectionLabel("Measured drain")
            AppCard {
                if (stats.isEmpty()) {
                    EmptyHint("No discharge segment is long enough to measure yet.")
                } else {
                    val max = stats.maxOf { it.perHour }.coerceAtLeast(0.1)
                    stats.forEach { stat ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    BatteryHistory.modeLabel(stat.mode),
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    "%.1f %%/h".format(stat.perHour),
                                    color = Mint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Spacer(Modifier.height(5.dp))
                            LinearProgressIndicator(
                                progress = (stat.perHour / max).toFloat().coerceIn(0f, 1f),
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(MaterialTheme.shapes.small),
                                color = Mint,
                                trackColor = Outline,
                            )
                            Text(
                                "observed ${formatMinutes((stat.observedMs / 60_000L).toInt())}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary,
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Charging stretches and long gaps are excluded. The estimate prefers your current noise mode, " +
                    "then blends a young segment with the previous discharge. The range comes from the fit, not from a guess.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}

@Composable
private fun SummaryCard(
    state: HeadphoneState,
    samples: List<BatteryHistory.Sample>,
    estimate: BatteryHistory.Estimate?,
    now: Long,
) {
    val level = state.battery ?: samples.lastOrNull()?.p
    val updated = state.batteryUpdatedAt ?: samples.lastOrNull()?.t
    val charging = state.charging == true
    val reliable = state.batteryEstimateReliable ?: estimate?.reliable == true
    val low = state.batteryEstimateLowMinutes ?: estimate?.lowMinutes
    val high = state.batteryEstimateHighMinutes ?: estimate?.highMinutes
    val observed = state.batteryEstimateObservedMinutes ?: estimate?.observedMinutes
    val rate = state.batteryRatePerHour ?: estimate?.perHour
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (charging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryFull,
                contentDescription = null,
                tint = when {
                    charging -> Amber
                    (level ?: 100) <= 20 -> com.fencewatcher.sonyanc.ui.theme.Rose
                    else -> Mint
                },
                modifier = Modifier.size(34.dp),
            )
            Spacer(Modifier.size(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    level?.let { "$it%" } ?: "—",
                    style = MaterialTheme.typography.displayLarge,
                    color = TextPrimary,
                    fontSize = 42.sp,
                )
                Text(
                    when {
                        charging -> "Charging"
                        level != null -> "Discharging"
                        else -> "No reading"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (charging) Amber else TextSecondary,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    state.batteryEstimate.takeUnless { it == "--" }
                        ?: estimate?.let { BatteryHistory.format(it) }
                        ?: "No estimate",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text(
                    when {
                        reliable -> "measured"
                        estimate != null || state.batteryEstimate != "--" -> "rough"
                        else -> "needs history"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (reliable) Mint else TextTertiary,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (low != null && high != null && low != high) {
            Text(
                "Likely ${formatMinutes(low)} – ${formatMinutes(high)} · " +
                    "fitted over ${formatMinutes(observed ?: 0)}" +
                    (rate?.let { " · %.1f %%/h".format(it) } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        } else {
            Text(
                if (chargedRecently(state)) "Wait for the cable to come out for a discharge estimate."
                else "The estimate improves after a few readings in one noise mode.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
        if (updated != null) {
            Text(
                "Updated ${ageText(now, updated)} · ${samples.size} samples",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        LegendItem(Mint, "Level")
        LegendItem(Amber, "Charging")
        LegendItem(Sky, "Selected")
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Canvas(Modifier.size(7.dp)) {
            drawCircle(color)
        }
        Spacer(Modifier.size(6.dp))
        Text(label, style = MaterialTheme.typography.bodySmall, color = TextTertiary)
    }
}

private fun chargedRecently(state: HeadphoneState): Boolean = state.charging == true

private fun ageText(now: Long, then: Long): String {
    val minutes = ((now - then) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 24 * 60 -> "${minutes / 60}h ${minutes % 60}m ago"
        else -> "${minutes / (24 * 60)}d ago"
    }
}

private fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}h ${m}m"
        h > 0 -> "${h}h"
        else -> "${m}m"
    }
}

private fun formatDate(t: Long): String =
    SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(t))

private fun formatDateTime(t: Long): String =
    SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(t))

private const val WINDOW_MS = 14L * 24 * 60 * 60 * 1000
