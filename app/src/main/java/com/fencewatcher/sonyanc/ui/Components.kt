package com.fencewatcher.sonyanc.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.animateFloat
import kotlin.math.roundToInt

/** Press feedback: a small, springy scale instead of a ripple. */
fun Modifier.tap(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.965f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "tap")
    Modifier
        .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.4f }
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = role, onClick = onClick)
}

val PanelShape = RoundedCornerShape(26.dp)

/** A quiet translucent surface: a faint top-lit gradient and a hairline, no shadows. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(PanelShape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(0.085f), Color.White.copy(0.045f))))
            .border(1.dp, Ink.Line, PanelShape)
            .then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier)
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .padding(padding),
        content = content,
    )
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(text.uppercase(), Type.label, Ink.Text3, Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Ink.Line))
}

/** Title + optional subtitle on the left, a control on the right. */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.tap(onClick = onClick) else Modifier)
            .padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Txt(title, Type.bodyMedium)
            if (subtitle != null) Txt(subtitle, Type.caption, Ink.Text2, Modifier.padding(top = 2.dp))
        }
        trailing()
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean?, onChange: (Boolean) -> Unit, subtitle: String? = null, enabled: Boolean = true) {
    SettingRow(title, subtitle = subtitle) { Toggle(checked == true, onChange, enabled && checked != null) }
}

@Composable
fun Toggle(checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val t by animateFloatAsState(if (checked) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow), label = "toggle")
    val track = lerp(Color.White.copy(0.14f), ink.accent, t)
    Box(
        Modifier
            .size(width = 52.dp, height = 31.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(CircleShape)
            .background(track)
            .semantics { stateDescription = if (checked) "On" else "Off" }
            .clickable(enabled = enabled, role = Role.Switch, indication = null, interactionSource = remember { MutableInteractionSource() }) { onChange(!checked) },
    ) {
        Box(
            Modifier
                .offset { IntOffset((3.dp + 21.dp * t).roundToPx(), 3.dp.roundToPx()) }
                .size(25.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(lerp(Color(0xFFD9DBE0), Color.White, t)),
        )
    }
}

/**
 * A segmented control with a sliding thumb. [item] draws one option; it is
 * told whether it is selected so it can recolour itself.
 */
@Composable
fun <T> Segmented(
    options: List<T>,
    selected: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 46.dp,
    item: @Composable (T, Boolean) -> Unit,
) {
    val index = options.indexOf(selected)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(height)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .clip(RoundedCornerShape(height / 2 + 2.dp))
            .background(Color.Black.copy(0.28f))
            .border(1.dp, Ink.Line, RoundedCornerShape(height / 2 + 2.dp))
            .padding(3.dp),
    ) {
        val seg = maxWidth / options.size
        val x by animateDpAsState(seg * index.coerceAtLeast(0), spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow), label = "thumb")
        val thumbAlpha by animateFloatAsState(if (index >= 0) 1f else 0f, tween(200), label = "thumbAlpha")
        Box(
            Modifier
                .offset { IntOffset(x.roundToPx(), 0) }
                .width(seg)
                .fillMaxSize()
                .graphicsLayer { alpha = thumbAlpha }
                .clip(RoundedCornerShape(height / 2))
                .background(Brush.verticalGradient(listOf(ink.accent, lerp(ink.accent, Color.Black, 0.18f)))),
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { i, option ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(height / 2))
                        .clickable(enabled = enabled, role = Role.RadioButton, indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelect(option) },
                    contentAlignment = Alignment.Center,
                ) { item(option, i == index) }
            }
        }
    }
}

/** Standard text-only option for [Segmented]. */
@Composable
fun SegLabel(text: String, selected: Boolean) {
    val color by animateColorAsState(if (selected) ink.onAccent else Ink.Text2, tween(180), label = "seg")
    Txt(text, Type.bodyMedium, color, maxLines = 1)
}

@Composable
fun AppSlider(
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    enabled: Boolean = true,
    onFinished: () -> Unit = {},
) {
    val onChangeNow by rememberUpdatedState(onChange)
    val onFinishedNow by rememberUpdatedState(onFinished)
    val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    val shown by animateFloatAsState(fraction, spring(stiffness = Spring.StiffnessHigh), label = "slider")
    val density = LocalDensity.current
    val thumb = with(density) { 24.dp.toPx() }
    val accent = ink.accent

    fun at(x: Float, width: Float): Float {
        var f = ((x - thumb / 2) / (width - thumb)).coerceIn(0f, 1f)
        if (steps > 0) f = (f * (steps + 1)).roundToInt() / (steps + 1f)
        return range.start + f * (range.endInclusive - range.start)
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(40.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .pointerInput(enabled, range, steps) {
                if (!enabled) return@pointerInput
                detectTapGestures { onChangeNow(at(it.x, size.width.toFloat())); onFinishedNow() }
            }
            .pointerInput(enabled, range, steps) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(onDragEnd = { onFinishedNow() }, onDragCancel = { onFinishedNow() }) { change, _ ->
                    change.consume()
                    onChangeNow(at(change.position.x, size.width.toFloat()))
                }
            },
    ) {
        val h = 6.dp.toPx()
        val cy = size.height / 2
        val travel = size.width - thumb
        val cx = thumb / 2 + travel * shown
        drawRoundRect(Color.White.copy(0.12f), Offset(0f, cy - h / 2), Size(size.width, h), CornerRadius(h / 2))
        drawRoundRect(
            Brush.horizontalGradient(listOf(lerp(accent, Color.Black, 0.35f), accent), 0f, cx.coerceAtLeast(1f)),
            Offset(0f, cy - h / 2), Size(cx, h), CornerRadius(h / 2),
        )
        drawCircle(Color.Black.copy(0.35f), thumb / 2 + 1.dp.toPx(), Offset(cx, cy + 1.dp.toPx()))
        drawCircle(Color.White, thumb / 2, Offset(cx, cy))
    }
}

@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .height(46.dp)
            .clip(shape)
            .then(
                if (primary) Modifier.background(Brush.verticalGradient(listOf(ink.accent, lerp(ink.accent, Color.Black, 0.2f))))
                else Modifier.background(Ink.Fill).border(BorderStroke(1.dp, Ink.Line), shape),
            )
            .tap(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        leading?.invoke()
        if (leading != null) Spacer(Modifier.width(8.dp))
        Txt(text, Type.bodyMedium, if (primary) ink.onAccent else Ink.Text, maxLines = 1)
    }
}

/**
 * A pill for things that are hard to undo. The first tap arms it and changes
 * its label to [confirm]; a second tap within a few seconds runs [onConfirm].
 * Left alone, it disarms itself.
 */
@Composable
fun ConfirmPill(
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var armed by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(armed) {
        if (armed) { kotlinx.coroutines.delay(4_000); armed = false }
    }
    val shape = RoundedCornerShape(50)
    val bg by animateColorAsState(if (armed) Ink.Bad.copy(alpha = 0.22f) else Ink.Fill, tween(160), label = "confirm")
    Row(
        modifier
            .height(46.dp)
            .clip(shape)
            .background(bg)
            .border(BorderStroke(1.dp, if (armed) Ink.Bad.copy(alpha = 0.6f) else Ink.Line), shape)
            .tap(enabled = enabled) { if (armed) { armed = false; onConfirm() } else armed = true }
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Txt(if (armed) confirm else text, Type.bodyMedium, if (armed) Ink.Bad else if (enabled) Ink.Text else Ink.Text3, maxLines = 1)
    }
}

/** Small selectable chip, used for EQ presets and rule editors. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val shape = RoundedCornerShape(50)
    val bg by animateColorAsState(if (selected) ink.accent else Ink.Fill, tween(200), label = "chip")
    Box(
        modifier
            .height(36.dp)
            .clip(shape)
            .background(bg)
            .then(if (selected) Modifier else Modifier.border(1.dp, Ink.Line, shape))
            .tap(enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, Type.bodyMedium, if (selected) ink.onAccent else Ink.Text2, maxLines = 1) }
}

@Composable
fun IconButton(glyph: Glyph, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Ink.Text, filled: Boolean = false, size: Dp = 44.dp) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .then(if (filled) Modifier.background(Ink.Fill).border(1.dp, Ink.Line, CircleShape) else Modifier)
            .tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, tint, 22.dp) }
}

@Composable
fun StatusDot(color: Color, pulse: Boolean = false) {
    val a by androidx.compose.animation.core.rememberInfiniteTransition(label = "pulse").animateFloat(
        1f, if (pulse) 0.25f else 1f,
        androidx.compose.animation.core.infiniteRepeatable(tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "dot",
    )
    Box(Modifier.size(8.dp).graphicsLayer { alpha = a }.clip(CircleShape).background(color))
}
