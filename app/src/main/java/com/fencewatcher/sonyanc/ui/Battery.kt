package com.fencewatcher.sonyanc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.data.BatteryChartData
import com.fencewatcher.sonyanc.data.BatteryEstimator
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.device.HeadsetState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private enum class Range(val label: String, val hours: Int) { Day("24 h", 24), Week("7 days", 24 * 7), Fortnight("14 days", 24 * 14) }

@Composable
fun BatteryScreen(h: HeadsetState, history: BatteryHistory, onReset: () -> Unit, onBack: () -> Unit) {
    var range by remember { mutableStateOf(Range.Day) }
    val address = h.address
    var resets by remember { mutableStateOf(0) }
    var data by remember(address, range) { mutableStateOf<ScreenData?>(null) }
    LaunchedEffect(address, range, h.battery?.level, h.battery?.charging, resets) {
        data = if (address == null) null else withContext(Dispatchers.Default) {
            val to = System.currentTimeMillis()
            val from = to - range.hours * 3_600_000L
            val samples = history.samples(address, from)
            ScreenData(
                BatteryChartData.build(samples, from, to),
                history.drainByMode(address, from),
                history.lastCharge(address),
            )
        }
    }
    Column(Modifier.fillMaxSize()) {
        OverlayHeader("Battery", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = overlayPadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Panel {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                        Txt(h.battery?.let { "${it.level}" } ?: "–", Type.display)
                        Txt("%", Type.title, Ink.Text2, Modifier.padding(start = 4.dp, bottom = 12.dp))
                    }
                    val est = h.estimate
                    Txt(
                        when {
                            h.isCharging -> "Charging"
                            h.battery?.charging == 3 -> "Charged"
                            est != null -> "${BatteryHistory.format(est)} remaining"
                            else -> "Estimate appears once the headset reports its level"
                        },
                        Type.body, Ink.Text2,
                    )
                    if (est != null && !h.isCharging) {
                        Txt(
                            when (est.basis) {
                                BatteryEstimator.Basis.MEASURED ->
                                    "Measured from this charge: %.1f%% per hour".format(est.perHour)
                                BatteryEstimator.Basis.LEARNING ->
                                    "Learning: %.1f%%/h so far, blended with earlier drain. Firms up after about 45 minutes of listening.".format(est.perHour)
                                BatteryEstimator.Basis.TYPICAL ->
                                    "Based on earlier charges or the XM6's rated life until this charge shows some drain."
                            },
                            Type.caption, Ink.Text3, Modifier.padding(top = 4.dp),
                        )
                    }
                    data?.charge?.let { c ->
                        if (!h.isCharging) {
                            Spacer(Modifier.height(10.dp))
                            Divider()
                            Spacer(Modifier.height(10.dp))
                            Txt(
                                "Last charged ${ago(c.t)}" + if (c.to > c.from) "  ·  ${c.from}% → ${c.to}%" else "",
                                Type.caption, Ink.Text2,
                            )
                        }
                    }
                }
            }
            item {
                Panel {
                    Segmented(Range.entries, range, { range = it }, height = 40.dp) { r, sel -> SegLabel(r.label, sel) }
                    Spacer(Modifier.height(16.dp))
                    val series = data?.series
                    if (series == null || series.points.size < 2) {
                        Txt("Not enough readings yet.", Type.caption, Ink.Text3, Modifier.padding(vertical = 40.dp))
                    } else BatteryChart(series)
                }
            }
            item {
                Panel {
                    Txt("DRAIN BY MODE", Type.label, Ink.Text3)
                    Spacer(Modifier.height(6.dp))
                    val stats = data?.drain.orEmpty()
                    if (stats.isEmpty()) Txt("Needs half an hour of listening in a mode.", Type.caption, Ink.Text3, Modifier.padding(vertical = 8.dp))
                    stats.forEachIndexed { i, s ->
                        if (i > 0) Divider()
                        SettingRow(BatteryHistory.modeLabel(s.mode), subtitle = "Measured over ${"%.1f".format(s.observedMs / 3_600_000.0)} h") {
                            Txt("%.1f%%/h".format(s.perHour), Type.number)
                        }
                    }
                }
            }
            item {
                ResetPanel(enabled = address != null) {
                    onReset()
                    resets++
                }
            }
        }
    }
}

private class ScreenData(
    val series: BatteryChartData.Series,
    val drain: List<BatteryHistory.DrainStat>,
    val charge: BatteryEstimator.Charge?,
)

private fun ago(t: Long): String {
    val min = ((System.currentTimeMillis() - t) / 60_000L).coerceAtLeast(0)
    return when {
        min < 2 -> "just now"
        min < 60 -> "$min min ago"
        min < 48 * 60 -> "${min / 60} h ago"
        else -> "${min / (24 * 60)} days ago"
    }
}

/** Two-step reset: a tap arms it, a second tap on the red button wipes the history. */
@Composable
private fun ResetPanel(enabled: Boolean, onConfirm: () -> Unit) {
    var armed by remember { mutableStateOf(false) }
    Panel {
        SettingRow(
            "Reset battery history",
            subtitle = if (armed) "Deletes every stored reading for these headphones. The estimate starts over from the rated life."
            else "Start the graph and drain rates from scratch",
            onClick = if (enabled && !armed) ({ armed = true }) else null,
        ) { if (!armed) Icon(Glyph.Trash, Ink.Text3, 20.dp) }
        if (armed) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Pill("Cancel", { armed = false }, Modifier.weight(1f))
                Pill("Delete history", { armed = false; onConfirm() }, Modifier.weight(1f), leading = { Icon(Glyph.Trash, Ink.Bad, 18.dp) })
            }
        }
    }
}

@Composable
private fun BatteryChart(series: BatteryChartData.Series) {
    var picked by remember(series) { mutableStateOf<Int?>(null) }
    val accent = ink.accent
    val pts = series.points
    val fmt = remember(series) {
        SimpleDateFormat(if (series.to - series.from > 36 * 3_600_000L) "EEE HH:mm" else "HH:mm", Locale.getDefault())
    }
    Column {
        Txt(
            picked?.let { val p = pts[it]; "${p.level.toInt()}%  ·  ${fmt.format(Date(p.t))}" + if (p.charging || series.charges.any { r -> p.t in r }) "  ·  charging" else "" } ?: "Tap the graph to inspect",
            Type.caption, if (picked != null) Ink.Text else Ink.Text3,
        )
        Spacer(Modifier.height(10.dp))
        Canvas(
            Modifier.fillMaxWidth().height(180.dp).pointerInput(series) {
                detectTapGestures { o ->
                    val span = (series.to - series.from).toFloat()
                    val t = series.from + o.x / size.width * span
                    picked = pts.indices.minByOrNull { abs(pts[it].t - t) }
                }
            },
        ) {
            val w = size.width; val hgt = size.height
            val span = (series.to - series.from).toFloat()
            fun x(t: Long) = (t - series.from) / span * w
            fun y(v: Float) = hgt * (1f - v / 100f)
            for (g in listOf(0, 50, 100)) drawLine(Color.White.copy(0.07f), Offset(0f, y(g.toFloat())), Offset(w, y(g.toFloat())), 1.dp.toPx())
            // Charging bands.
            val minBand = 3.dp.toPx()
            series.charges.forEach { r ->
                val l = x(r.first)
                val width = (x(r.last) - l).coerceAtLeast(minBand)
                drawRect(Color(0xFF7ED3A4).copy(0.13f), Offset(l, 0f), androidx.compose.ui.geometry.Size(width, hgt))
            }
            val line = Path().apply {
                pts.forEachIndexed { i, p ->
                    val o = Offset(x(p.t), y(p.level))
                    if (i == 0) moveTo(o.x, o.y) else {
                        val a = Offset(x(pts[i - 1].t), y(pts[i - 1].level))
                        val mx = (a.x + o.x) / 2
                        cubicTo(mx, a.y, mx, o.y, o.x, o.y)
                    }
                }
            }
            val area = Path().apply { addPath(line); lineTo(x(pts.last().t), hgt); lineTo(x(pts.first().t), hgt); close() }
            drawPath(area, Brush.verticalGradient(listOf(accent.copy(0.30f), accent.copy(0f))))
            drawPath(line, accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            picked?.let {
                val p = pts[it]
                val o = Offset(x(p.t), y(p.level))
                drawLine(Color.White.copy(0.25f), Offset(o.x, 0f), Offset(o.x, hgt), 1.dp.toPx())
                drawCircle(accent.copy(0.3f), 10.dp.toPx(), o)
                drawCircle(Color.White, 4.5.dp.toPx(), o)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(fmt.format(Date(series.from)), Type.caption, Ink.Text3)
            Txt("now", Type.caption, Ink.Text3)
        }
    }
}
