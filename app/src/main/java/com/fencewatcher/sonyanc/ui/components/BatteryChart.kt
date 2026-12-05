package com.fencewatcher.sonyanc.ui.components

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fencewatcher.sonyanc.data.BatteryChartData
import com.fencewatcher.sonyanc.ui.theme.Amber
import com.fencewatcher.sonyanc.ui.theme.Mint
import com.fencewatcher.sonyanc.ui.theme.Sky
import com.fencewatcher.sonyanc.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BatteryChart(
    series: BatteryChartData.Series,
    selected: BatteryChartData.Point?,
    onSelect: (BatteryChartData.Point?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val xLabels = remember(series.from, series.to) { axisLabels(series.from, series.to) }
    val segments = remember(series.points) { splitAtGaps(series.points, series.bucketMs) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(230.dp)
            .pointerInput(series) {
                detectTapGestures { tap ->
                    val left = 38.dp.toPx()
                    val right = 12.dp.toPx()
                    val plotWidth = size.width - left - right
                    if (tap.x !in left..(left + plotWidth) || series.points.isEmpty()) {
                        onSelect(null)
                        return@detectTapGestures
                    }
                    val fraction = ((tap.x - left) / plotWidth).coerceIn(0f, 1f)
                    val target = series.from + (series.to - series.from) * fraction
                    onSelect(series.points.minByOrNull { kotlin.math.abs(it.t - target) })
                }
            },
    ) {
        val left = 38.dp.toPx()
        val right = 12.dp.toPx()
        val top = 12.dp.toPx()
        val bottom = 26.dp.toPx()
        val plotW = size.width - left - right
        val plotH = size.height - top - bottom
        val span = (series.to - series.from).coerceAtLeast(1)
        fun x(t: Long) = left + ((t - series.from).toFloat() / span) * plotW
        fun y(level: Float) = top + (1f - level / 100f) * plotH

        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TextTertiary.toArgb()
            textSize = 10.sp.toPx()
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        }
        for (level in listOf(0, 25, 50, 75, 100)) {
            val gy = y(level.toFloat())
            drawLine(
                color = com.fencewatcher.sonyanc.ui.theme.Outline.copy(alpha = if (level == 0) 0.9f else 0.45f),
                start = Offset(left, gy),
                end = Offset(left + plotW, gy),
                strokeWidth = 1f,
            )
            label.textAlign = Paint.Align.RIGHT
            drawContext.canvas.nativeCanvas.drawText(
                "$level",
                left - 7.dp.toPx(),
                gy + label.textSize * 0.35f,
                label,
            )
        }

        if (series.points.isEmpty()) {
            label.textAlign = Paint.Align.CENTER
            drawContext.canvas.nativeCanvas.drawText(
                "No samples in this range",
                left + plotW / 2,
                top + plotH / 2,
                label,
            )
            return@Canvas
        }

        // Charging is a time span, not a point: a quiet amber band keeps it
        // visible behind the line without turning every sample into a badge.
        val bandW = ((series.bucketMs.toFloat() / span) * plotW).coerceAtLeast(2f)
        for (point in series.points) {
            if (!point.charging) continue
            drawRect(
                color = Amber.copy(alpha = 0.09f),
                topLeft = Offset(x(point.t) - bandW / 2, top),
                size = androidx.compose.ui.geometry.Size(bandW, plotH),
            )
        }

        for (segment in segments) {
            if (segment.isEmpty()) continue
            val line = Path()
            val area = Path()
            segment.forEachIndexed { index, point ->
                val px = x(point.t)
                val py = y(point.level)
                if (index == 0) {
                    line.moveTo(px, py)
                    area.moveTo(px, y(0f))
                    area.lineTo(px, py)
                } else {
                    line.lineTo(px, py)
                    area.lineTo(px, py)
                }
            }
            area.lineTo(x(segment.last().t), y(0f))
            area.close()
            drawPath(
                path = area,
                brush = Brush.verticalGradient(
                    colors = listOf(Mint.copy(alpha = 0.18f), Mint.copy(alpha = 0.0f)),
                    startY = top,
                    endY = top + plotH,
                ),
            )
            drawPath(line, color = Mint, style = Stroke(width = 2.4.dp.toPx()))
        }

        if (series.points.size <= 80) {
            for (point in series.points) {
                drawCircle(
                    color = if (point.charging) Amber else Mint,
                    radius = 2.2.dp.toPx(),
                    center = Offset(x(point.t), y(point.level)),
                )
            }
        }
        val last = series.points.last()
        drawCircle(Mint.copy(alpha = 0.28f), radius = 7.dp.toPx(), center = Offset(x(last.t), y(last.level)))
        drawCircle(Mint, radius = 3.2.dp.toPx(), center = Offset(x(last.t), y(last.level)))

        selected?.let { point ->
            drawLine(
                color = Sky.copy(alpha = 0.7f),
                start = Offset(x(point.t), top),
                end = Offset(x(point.t), top + plotH),
                strokeWidth = 1.dp.toPx(),
            )
            drawCircle(Sky, radius = 3.6.dp.toPx(), center = Offset(x(point.t), y(point.level)))
        }

        label.textAlign = Paint.Align.LEFT
        for ((index, tick) in xLabels.withIndex()) {
            label.textAlign = when (index) {
                0 -> Paint.Align.LEFT
                xLabels.lastIndex -> Paint.Align.RIGHT
                else -> Paint.Align.CENTER
            }
            drawContext.canvas.nativeCanvas.drawText(
                tick.second,
                x(tick.first),
                size.height - 5.dp.toPx(),
                label,
            )
        }
    }
}

@Composable
fun BatterySparkline(
    series: BatteryChartData.Series,
    modifier: Modifier = Modifier,
    color: Color = Mint,
) {
    val segments = remember(series.points) { splitAtGaps(series.points, series.bucketMs) }
    Canvas(modifier = modifier.fillMaxWidth().height(38.dp)) {
        if (series.points.isEmpty()) return@Canvas
        val span = (series.to - series.from).coerceAtLeast(1)
        fun x(t: Long) = ((t - series.from).toFloat() / span) * size.width
        fun y(level: Float) = size.height * (1f - level / 100f)
        for (segment in segments) {
            if (segment.size < 2) continue
            val line = Path()
            val area = Path()
            segment.forEachIndexed { index, point ->
                if (index == 0) {
                    line.moveTo(x(point.t), y(point.level))
                    area.moveTo(x(point.t), size.height)
                    area.lineTo(x(point.t), y(point.level))
                } else {
                    line.lineTo(x(point.t), y(point.level))
                    area.lineTo(x(point.t), y(point.level))
                }
            }
            area.lineTo(x(segment.last().t), size.height)
            area.close()
            drawPath(
                path = area,
                brush = Brush.verticalGradient(
                    colors = listOf(color.copy(alpha = 0.22f), color.copy(alpha = 0f)),
                ),
            )
            drawPath(line, color = color, style = Stroke(width = 1.8.dp.toPx()))
        }
        val last = series.points.last()
        drawCircle(color, radius = 2.6.dp.toPx(), center = Offset(x(last.t), y(last.level)))
    }
}

private fun splitAtGaps(
    points: List<BatteryChartData.Point>,
    bucketMs: Long,
): List<List<BatteryChartData.Point>> {
    if (points.isEmpty()) return emptyList()
    val out = mutableListOf<List<BatteryChartData.Point>>()
    var current = mutableListOf(points.first())
    for (i in 1 until points.size) {
        val point = points[i]
        if (point.t - current.last().t > bucketMs * 1.8) {
            out.add(current)
            current = mutableListOf(point)
        } else {
            current.add(point)
        }
    }
    out.add(current)
    return out
}

private fun axisLabels(from: Long, to: Long): List<Pair<Long, String>> {
    val span = to - from
    val format = if (span > 36L * 60 * 60 * 1000) "dd MMM" else "HH:mm"
    val formatter = SimpleDateFormat(format, Locale.getDefault())
    return (0..3).map { i ->
        val t = from + span * i / 3
        t to formatter.format(Date(t))
    }
}
