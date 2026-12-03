package com.fencewatcher.sonyanc.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.ui.components.AppCard
import com.fencewatcher.sonyanc.ui.components.EmptyHint
import com.fencewatcher.sonyanc.ui.components.SectionLabel
import com.fencewatcher.sonyanc.ui.theme.Mint
import com.fencewatcher.sonyanc.ui.theme.Outline
import com.fencewatcher.sonyanc.ui.theme.Sky
import com.fencewatcher.sonyanc.ui.theme.TextPrimary
import com.fencewatcher.sonyanc.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BatteryHistoryScreen(address: String) {
    val context = LocalContext.current
    val samples = remember(address) {
        BatteryHistory.historyFor(
            context,
            address,
            System.currentTimeMillis() - 14L * 24 * 60 * 60 * 1000,
        )
    }
    val stats = remember(address) {
        BatteryHistory.drainByMode(
            context,
            address,
            System.currentTimeMillis() - 14L * 24 * 60 * 60 * 1000,
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionLabel("Last 14 days")
            AppCard {
                if (samples.size < 2) {
                    EmptyHint("Not enough samples yet. The estimate needs a few readings over time.")
                } else {
                    ChargeChart(samples)
                    Spacer(Modifier.height(10.dp))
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
                    stats.forEach { stat ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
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
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Charging stretches and long gaps are excluded. Mode-specific rates are preferred for the estimate.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}

@Composable
private fun ChargeChart(samples: List<BatteryHistory.Sample>) {
    Canvas(modifier = Modifier.fillMaxWidth().height(190.dp)) {
        val w = size.width
        val h = size.height
        val minT = samples.first().t
        val maxT = samples.last().t
        val span = (maxT - minT).coerceAtLeast(1)
        fun x(t: Long) = ((t - minT).toFloat() / span) * w
        fun y(percent: Int) = h * (1f - percent / 100f)

        for (level in listOf(0, 25, 50, 75, 100)) {
            val gy = y(level)
            drawLine(
                color = if (level == 0) Outline else Outline.copy(alpha = 0.4f),
                start = Offset(0f, gy),
                end = Offset(w, gy),
                strokeWidth = 1f,
            )
        }

        val path = Path()
        var started = false
        var previous: BatteryHistory.Sample? = null
        for (sample in samples) {
            val gap = previous != null && sample.t - previous.t > 2L * 60 * 60 * 1000
            if (!started || gap) {
                path.moveTo(x(sample.t), y(sample.p))
                started = true
            } else {
                path.lineTo(x(sample.t), y(sample.p))
            }
            previous = sample
        }
        drawPath(path, Mint, style = Stroke(width = 3f))

        for (sample in samples) {
            val charging = sample.source == BatteryHistory.SOURCE_SYSTEM
            drawCircle(
                color = if (charging) Sky else Mint,
                radius = 2.5f,
                center = Offset(x(sample.t), y(sample.p)),
            )
        }
    }
}

private fun formatDate(t: Long): String =
    SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(t))
