package com.fencewatcher.sonyanc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Glyph { Home, Sound, Devices, Routines, Battery, Bolt, Play, Pause, Previous, Next, Back, Chevron, More, Plus, Close, Check, Power, Headphones, Waves, Off, Refresh, Trash, Laptop, Phone, Share, Up, Down }

/**
 * Line icons drawn on a 24-unit grid. They are drawn rather than loaded so
 * the app carries no icon library and every icon shares one stroke and cap.
 */
@Composable
fun Icon(glyph: Glyph, tint: Color, size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { draw(glyph, tint, this.size.width / 24f) }
}

private fun DrawScope.draw(g: Glyph, c: Color, u: Float) {
    val sw = 1.8f * u
    val line = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun o(x: Float, y: Float) = Offset(x * u, y * u)
    fun path(block: Path.() -> Unit) = Path().apply(block)
    fun Path.m(x: Float, y: Float) = moveTo(x * u, y * u)
    fun Path.l(x: Float, y: Float) = lineTo(x * u, y * u)
    fun stroke(p: Path) = drawPath(p, c, style = line)
    fun arc(cx: Float, cy: Float, r: Float, start: Float, sweep: Float) = drawArc(
        c, start, sweep, false, Offset((cx - r) * u, (cy - r) * u), Size(2 * r * u, 2 * r * u), style = line,
    )

    when (g) {
        Glyph.Home -> {
            stroke(path { m(3.5f, 11f); l(12f, 4f); l(20.5f, 11f) })
            stroke(path { m(5.8f, 9.6f); l(5.8f, 19.5f); l(18.2f, 19.5f); l(18.2f, 9.6f) })
        }
        Glyph.Sound -> {
            for ((x, knob) in listOf(6f to 15f, 12f to 8.5f, 18f to 13f)) {
                drawLine(c, o(x, 4f), o(x, knob - 3.2f), sw, StrokeCap.Round)
                drawLine(c, o(x, knob + 3.2f), o(x, 20f), sw, StrokeCap.Round)
                drawCircle(c, 2.1f * u, o(x, knob), style = line)
            }
        }
        Glyph.Devices -> {
            drawRoundRect(c, o(4.5f, 5.5f), Size(15f * u, 10.5f * u), androidx.compose.ui.geometry.CornerRadius(1.8f * u), style = line)
            drawLine(c, o(2.5f, 19.5f), o(21.5f, 19.5f), sw, StrokeCap.Round)
        }
        Glyph.Routines -> stroke(path { m(13.2f, 3f); l(5.5f, 13.4f); l(11.2f, 13.4f); l(10.3f, 21f); l(18.5f, 10.2f); l(12.6f, 10.2f); close() })
        Glyph.Battery -> {
            drawRoundRect(c, o(3f, 7.5f), Size(16f * u, 9f * u), androidx.compose.ui.geometry.CornerRadius(2.2f * u), style = line)
            drawLine(c, o(21.3f, 10.8f), o(21.3f, 13.2f), sw, StrokeCap.Round)
        }
        Glyph.Bolt -> drawPath(path { m(13.4f, 2.5f); l(5f, 13.5f); l(11f, 13.5f); l(10f, 21.5f); l(19f, 10f); l(13f, 10f); close() }, c, style = Fill)
        Glyph.Play -> drawPath(
            path { m(8f, 5.2f); l(18.6f, 12f); l(8f, 18.8f); close() }, c, style = Fill,
        )
        Glyph.Previous, Glyph.Next -> {
            val left = if (g == Glyph.Next) 6f else 18f
            val right = 24f - left
            drawPath(path { m(left, 5f); l(right, 12f); l(left, 19f); close() }, c, style = Fill)
            drawLine(c, o(right, 6f), o(right, 18f), 2.4f * u, StrokeCap.Round)
        }
        Glyph.Pause -> {
            drawRoundRect(c, o(6.5f, 5f), Size(4f * u, 14f * u), androidx.compose.ui.geometry.CornerRadius(1.3f * u), style = Fill)
            drawRoundRect(c, o(13.5f, 5f), Size(4f * u, 14f * u), androidx.compose.ui.geometry.CornerRadius(1.3f * u), style = Fill)
        }
        Glyph.Back -> stroke(path { m(14.5f, 5f); l(7.5f, 12f); l(14.5f, 19f) })
        Glyph.Chevron -> stroke(path { m(9.5f, 5f); l(16.5f, 12f); l(9.5f, 19f) })
        Glyph.More -> for (y in listOf(5.5f, 12f, 18.5f)) drawCircle(c, 1.7f * u, o(12f, y))
        Glyph.Plus -> { drawLine(c, o(12f, 5f), o(12f, 19f), sw, StrokeCap.Round); drawLine(c, o(5f, 12f), o(19f, 12f), sw, StrokeCap.Round) }
        Glyph.Close -> { drawLine(c, o(6f, 6f), o(18f, 18f), sw, StrokeCap.Round); drawLine(c, o(18f, 6f), o(6f, 18f), sw, StrokeCap.Round) }
        Glyph.Check -> stroke(path { m(5f, 12.5f); l(10f, 17.5f); l(19f, 7f) })
        Glyph.Power -> {
            arc(12f, 13f, 7.5f, -58f, 296f)
            drawLine(c, o(12f, 3f), o(12f, 11.5f), sw, StrokeCap.Round)
        }
        Glyph.Headphones -> {
            arc(12f, 13f, 8f, 180f, 180f)
            drawRoundRect(c, o(3.6f, 12.8f), Size(3.8f * u, 7f * u), androidx.compose.ui.geometry.CornerRadius(1.6f * u), style = line)
            drawRoundRect(c, o(16.6f, 12.8f), Size(3.8f * u, 7f * u), androidx.compose.ui.geometry.CornerRadius(1.6f * u), style = line)
        }
        Glyph.Waves -> {
            drawCircle(c, 1.9f * u, o(12f, 12f))
            arc(12f, 12f, 5.2f, -50f, 100f); arc(12f, 12f, 5.2f, 130f, 100f)
            arc(12f, 12f, 9f, -50f, 100f); arc(12f, 12f, 9f, 130f, 100f)
        }
        Glyph.Off -> {
            drawCircle(c, 8f * u, o(12f, 12f), style = line)
            drawLine(c, o(6.4f, 17.6f), o(17.6f, 6.4f), sw, StrokeCap.Round)
        }
        Glyph.Refresh -> {
            arc(12f, 12f, 7.5f, -40f, 290f)
            stroke(path { m(17.6f, 3.8f); l(17.6f, 8.4f); l(13f, 8.4f) })
        }
        Glyph.Trash -> {
            drawLine(c, o(4.5f, 7f), o(19.5f, 7f), sw, StrokeCap.Round)
            stroke(path { m(6.5f, 7f); l(7.5f, 19.5f); l(16.5f, 19.5f); l(17.5f, 7f) })
            stroke(path { m(9.5f, 7f); l(9.5f, 4.5f); l(14.5f, 4.5f); l(14.5f, 7f) })
        }
        Glyph.Laptop -> {
            drawRoundRect(c, o(5f, 5.5f), Size(14f * u, 9.5f * u), androidx.compose.ui.geometry.CornerRadius(1.5f * u), style = line)
            drawLine(c, o(2.8f, 18.5f), o(21.2f, 18.5f), sw, StrokeCap.Round)
        }
        Glyph.Phone -> {
            drawRoundRect(c, o(7f, 3f), Size(10f * u, 18f * u), androidx.compose.ui.geometry.CornerRadius(2.4f * u), style = line)
            drawLine(c, o(10.8f, 18f), o(13.2f, 18f), sw, StrokeCap.Round)
        }
        Glyph.Share -> {
            // Tray with an arrow leaving it.
            stroke(path { m(5f, 12.5f); l(5f, 19f); l(19f, 19f); l(19f, 12.5f) })
            drawLine(c, o(12f, 4f), o(12f, 14.5f), sw, StrokeCap.Round)
            stroke(path { m(8f, 8f); l(12f, 4f); l(16f, 8f) })
        }
        Glyph.Up -> stroke(path { m(6f, 14.5f); l(12f, 8.5f); l(18f, 14.5f) })
        Glyph.Down -> stroke(path { m(6f, 9.5f); l(12f, 15.5f); l(18f, 9.5f) })
    }
}
