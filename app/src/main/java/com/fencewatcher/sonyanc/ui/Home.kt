package com.fencewatcher.sonyanc.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.data.NowPlaying
import com.fencewatcher.sonyanc.data.SourceFilter
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.device.HeadsetState
import com.fencewatcher.sonyanc.device.Link
import com.fencewatcher.sonyanc.protocol.NoiseMode
import com.fencewatcher.sonyanc.protocol.NoiseState

class HomeActions(
    val start: () -> Unit,
    val stop: () -> Unit,
    val requestMediaAccess: () -> Unit,
    val skipPhoneTrack: (Boolean) -> Unit,
    val togglePhonePlayback: () -> Unit,
    val openPlayer: (String?) -> Unit,
    val openBattery: () -> Unit,
    val openLog: () -> Unit,
)

@Composable
fun HomeScreen(
    h: HeadsetState,
    track: NowPlaying?,
    mediaAccess: Boolean,
    sources: SourceFilter,
    api: HeadsetApi,
    history: BatteryHistory,
    actions: HomeActions,
    contentPadding: PaddingValues,
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Header(h, actions, api) }
        if (!h.running) item { StartCard(actions.start) }
        item {
            NowPlayingCard(
                track = track,
                mediaAccess = mediaAccess,
                ignored = mediaAccess && sources.active && track?.packageName?.let { !sources.allows(it) } == true,
                onSkip = { next ->
                    if (track?.viaHeadset == true) api.skipHeadsetTrack(next) else actions.skipPhoneTrack(next)
                },
                onToggle = { if (track?.viaHeadset == true) api.toggleHeadsetPlayback() else actions.togglePhonePlayback() },
                onOpenPlayer = { actions.openPlayer(track?.packageName) },
                onRequestAccess = actions.requestMediaAccess,
            )
        }
        // Without a link these would be rows of dashes; the status line already says why.
        if (h.noise != null) item { NoiseCard(h, api) }
        if (h.battery != null) item { BatteryCard(h, history, actions.openBattery) }
        item { AutomationCard(h, api) }
    }
}

// ---- Header ----

@Composable
private fun Header(h: HeadsetState, actions: HomeActions, api: HeadsetApi) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Txt(h.name ?: "WH-1000XM6", Type.headline, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (color, pulse) = when (h.link) {
                    Link.CONNECTED -> Ink.Good to false
                    Link.CONNECTING -> Ink.Warn to true
                    Link.WAITING -> Ink.Text3 to false
                    Link.ERROR -> Ink.Bad to false
                    Link.STOPPED -> Ink.Text3 to false
                }
                StatusDot(color, pulse)
                Spacer(Modifier.width(8.dp))
                Txt(
                    when (h.link) {
                        Link.CONNECTED -> "Connected"
                        else -> h.message ?: "Service stopped"
                    },
                    Type.caption, Ink.Text2, maxLines = 1,
                )
            }
        }
        if (h.running && h.link == Link.WAITING || h.link == Link.ERROR) {
            IconButton(Glyph.Refresh, api::reconnectNow, filled = true)
            Spacer(Modifier.width(8.dp))
        }
        Box {
            IconButton(Glyph.More, { menu = true }, filled = true)
            if (menu) {
                Menu(onDismiss = { menu = false }) {
                    MenuItem("Battery history", Glyph.Battery) { menu = false; actions.openBattery() }
                    MenuItem("Frame log", Glyph.Routines) { menu = false; actions.openLog() }
                    if (h.isConnected) MenuItem("Power off headphones", Glyph.Power, Ink.Bad) { menu = false; api.powerOff() }
                    if (h.running) MenuItem("Stop service", Glyph.Close) { menu = false; actions.stop() }
                }
            }
        }
    }
}

@Composable
private fun Menu(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val offset = with(LocalDensity.current) { IntOffset(0, 52.dp.roundToPx()) }
    Popup(alignment = Alignment.TopEnd, offset = offset, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Column(
            Modifier
                .width(236.dp)
                .shadow(24.dp, RoundedCornerShape(22.dp))
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF17191D))
                .border(1.dp, Ink.Line, RoundedCornerShape(22.dp))
                .padding(vertical = 6.dp),
        ) { content() }
    }
}

@Composable
private fun MenuItem(text: String, glyph: Glyph, tint: Color = Ink.Text, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().tap(onClick = onClick).padding(horizontal = 18.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(glyph, tint, 20.dp)
        Spacer(Modifier.width(14.dp))
        Txt(text, Type.bodyMedium, tint)
    }
}

@Composable
private fun StartCard(onStart: () -> Unit) {
    Panel {
        Txt("Let your headphones follow you", Type.title)
        Txt(
            "Start the service and noise control changes by itself: noise cancelling when music starts, ambient when it stops, and whatever else you set up in Routines.",
            Type.caption, Ink.Text2, Modifier.padding(top = 6.dp, bottom = 16.dp),
        )
        Pill("Start service", onStart, primary = true, modifier = Modifier.fillMaxWidth())
    }
}

// ---- Now playing ----

internal val HeroShape = RoundedCornerShape(32.dp)

@Composable
private fun NowPlayingCard(
    track: NowPlaying?,
    mediaAccess: Boolean,
    ignored: Boolean,
    onSkip: (Boolean) -> Unit,
    onToggle: () -> Unit,
    onOpenPlayer: () -> Unit,
    onRequestAccess: () -> Unit,
) {
    val ink = ink
    val art = track?.artwork
    Box(
        Modifier
            .fillMaxWidth()
            .clip(HeroShape)
            .background(Brush.linearGradient(listOf(ink.glowA.copy(0.70f), ink.glowB.copy(0.55f))))
            .border(1.dp, Color.White.copy(0.11f), HeroShape),
    ) {
        // The cover itself, blown up and blurred, is the card's backdrop. Blur
        // needs Android 12; older releases get the same image under a heavier scrim.
        Crossfade(art, animationSpec = tween(600), label = "backdrop", modifier = Modifier.matchParentSize()) { b ->
            if (b != null) {
                Box(Modifier.fillMaxSize()) {
                    Image(
                        remember(b) { b.asImageBitmap() }, null,
                        Modifier.fillMaxSize().graphicsLayer { scaleX = 1.35f; scaleY = 1.35f; alpha = 0.85f }.blur(48.dp),
                        contentScale = ContentScale.Crop,
                    )
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color.Black.copy(if (Build.VERSION.SDK_INT >= 31) 0.20f else 0.45f),
                                    Color.Black.copy(0.45f),
                                    ink.glowB.copy(0.30f),
                                ),
                            ),
                        ),
                    )
                }
            }
        }
        // Which way the last swipe went, so the next track slides in from that side.
        var skipDir by remember { mutableStateOf(0) }
        AnimatedContent(
            targetState = track,
            contentKey = { it?.let { t -> "${t.title}|${t.artist}|${t.album}" } },
            transitionSpec = {
                val dir = skipDir
                if (dir != 0) {
                    (fadeIn(tween(320)) + slideInHorizontally(tween(320)) { it / 4 * dir }) togetherWith
                        (fadeOut(tween(160)) + slideOutHorizontally(tween(220)) { -it / 4 * dir })
                } else {
                    fadeIn(tween(320)) togetherWith fadeOut(tween(160))
                }
            },
            label = "track",
        ) { t ->
            if (t == null) {
                Idle(mediaAccess, onRequestAccess)
            } else {
                TrackRow(
                    t, ignored,
                    onSkip = { next -> skipDir = if (next) 1 else -1; onSkip(next) },
                    onToggle = onToggle,
                    onOpenPlayer = onOpenPlayer,
                )
            }
        }
    }
}

private val TrackHeight = 132.dp

/**
 * One compact row: the cover fills the card's height at the left, names in
 * the middle, play/pause at the right. Swipe left for next, right for
 * previous; the row follows the finger and the matching glyph fades in.
 */
@Composable
private fun TrackRow(
    t: NowPlaying,
    ignored: Boolean,
    onSkip: (Boolean) -> Unit,
    onToggle: () -> Unit,
    onOpenPlayer: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val offset = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    val source = when {
        t.appLabel != null -> t.appLabel
        t.viaHeadset -> "Via headphones"
        else -> null
    }
    val status = (if (t.isPlaying) "NOW PLAYING" else "PAUSED") + (source?.let { " · ${it.uppercase()}" } ?: "") + (if (ignored) " · IGNORED" else "")
    val openPlayer = if (t.packageName != null) Modifier.tap(onClick = onOpenPlayer) else Modifier

    Box(
        Modifier
            .fillMaxWidth()
            .height(TrackHeight)
            .pointerInput(t.canNext, t.canPrevious) {
                var armed = false
                detectHorizontalDragGestures(
                    onDragStart = { armed = false },
                    onDragEnd = {
                        val o = offset.value
                        when {
                            o <= -threshold && t.canNext -> onSkip(true)
                            o >= threshold && t.canPrevious -> onSkip(false)
                        }
                        scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)) }
                    },
                    onDragCancel = { scope.launch { offset.animateTo(0f) } },
                ) { change, dx ->
                    change.consume()
                    val target = offset.value + dx
                    val allowed = if (target < 0) t.canNext else t.canPrevious
                    // Past the threshold, and toward a disabled side, the row resists.
                    val pull = if (!allowed) 0.2f else if (kotlin.math.abs(offset.value) > threshold) 0.45f else 1f
                    val next = offset.value + dx * pull
                    val past = allowed && kotlin.math.abs(next) >= threshold
                    if (past && !armed) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    armed = past
                    scope.launch { offset.snapTo(next) }
                }
            }
            .semantics {
                customActions = buildList {
                    if (t.canNext) add(CustomAccessibilityAction("Next track") { onSkip(true); true })
                    if (t.canPrevious) add(CustomAccessibilityAction("Previous track") { onSkip(false); true })
                }
            },
    ) {
        // Revealed behind the row as it moves.
        val reveal = (kotlin.math.abs(offset.value) / threshold).coerceIn(0f, 1f)
        Row(Modifier.matchParentSize().padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Glyph.Previous, Color.White.copy(if (offset.value > 0) reveal else 0f), 26.dp)
            Spacer(Modifier.weight(1f))
            Icon(Glyph.Next, Color.White.copy(if (offset.value < 0) reveal else 0f), 26.dp)
        }
        Row(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = offset.value
                    alpha = 1f - reveal * 0.35f
                }
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val scale by androidx.compose.animation.core.animateFloatAsState(if (t.isPlaying) 1f else 0.94f, tween(380), label = "artScale")
            // Inset by 8 dp with 24 dp corners: concentric with the card's 32 dp.
            Art(
                t.artwork,
                Modifier.fillMaxHeight().aspectRatio(1f).graphicsLayer { scaleX = scale; scaleY = scale }.then(openPlayer),
                corner = 24.dp,
                elevation = 18.dp,
            )
            Column(Modifier.weight(1f).padding(start = 16.dp, end = 10.dp)) {
                Txt(status, Type.label, Color.White.copy(0.58f), openPlayer, maxLines = 1)
                Txt(t.title, Type.title, modifier = Modifier.padding(top = 5.dp), maxLines = 2)
                t.artist?.let { Txt(it, Type.body, Color.White.copy(0.78f), Modifier.padding(top = 2.dp), maxLines = 1) }
            }
            PlayButton(t.isPlaying, onToggle, 46.dp)
            Spacer(Modifier.width(10.dp))
        }
    }
}

@Composable
private fun Idle(mediaAccess: Boolean, onRequestAccess: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(0.08f)), contentAlignment = Alignment.Center) {
                Icon(Glyph.Waves, Color.White.copy(0.7f), 26.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Txt("Nothing playing", Type.title)
                Txt("Noise control follows your audio.", Type.caption, Color.White.copy(0.6f), Modifier.padding(top = 2.dp))
            }
        }
        if (!mediaAccess) {
            Spacer(Modifier.height(14.dp))
            Pill("Show cover art & colours", onRequestAccess, Modifier.align(Alignment.Start))
        }
    }
}

@Composable
private fun Art(bitmap: Bitmap?, modifier: Modifier, corner: androidx.compose.ui.unit.Dp = 22.dp, elevation: androidx.compose.ui.unit.Dp = 22.dp) {
    val shape = RoundedCornerShape(corner)
    val ink = ink
    Box(modifier.shadow(elevation, shape, ambientColor = ink.accent, spotColor = ink.accent).clip(shape).background(Brush.linearGradient(listOf(ink.glowA, ink.glowB)))) {
        Crossfade(bitmap, animationSpec = tween(450), label = "art") { b ->
            if (b != null) {
                Image(remember(b) { b.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Glyph.Waves, Color.White.copy(0.55f), 34.dp) }
            }
        }
    }
}

@Composable
private fun PlayButton(playing: Boolean, onClick: () -> Unit, size: androidx.compose.ui.unit.Dp = 50.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Color.White)
            .semantics { contentDescription = if (playing) "Pause" else "Play" }
            .tap(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(playing, animationSpec = tween(160), label = "playpause") { p ->
            Icon(if (p) Glyph.Pause else Glyph.Play, Color(0xFF0B0C0E), size * 0.52f)
        }
    }
}

// ---- Noise control ----

@Composable
private fun NoiseCard(h: HeadsetState, api: HeadsetApi) {
    val noise = h.noise
    Panel {
        Txt("NOISE CONTROL", Type.label, Ink.Text3)
        Spacer(Modifier.height(12.dp))
        Segmented(
            options = NoiseMode.entries.toList(),
            selected = noise?.mode,
            onSelect = api::setMode,
            enabled = h.isConnected,
            height = 76.dp,
        ) { mode, on ->
            val tint = if (on) ink.onAccent else Ink.Text2
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    when (mode) { NoiseMode.NC -> Glyph.Headphones; NoiseMode.AMBIENT -> Glyph.Waves; NoiseMode.OFF -> Glyph.Off },
                    tint, 24.dp,
                )
                Spacer(Modifier.height(5.dp))
                Txt(
                    when (mode) { NoiseMode.NC -> "Cancelling"; NoiseMode.AMBIENT -> "Ambient"; NoiseMode.OFF -> "Off" },
                    Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium), tint, maxLines = 1,
                )
            }
        }
        AnimatedVisibility(
            visible = noise?.mode == NoiseMode.AMBIENT,
            enter = expandVertically(tween(320)) + fadeIn(tween(320)),
            exit = shrinkVertically(tween(220)) + fadeOut(tween(160)),
        ) {
            if (noise != null) AmbientControls(noise, api)
        }
    }
}

@Composable
private fun AmbientControls(noise: NoiseState, api: HeadsetApi) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val level = drag ?: noise.ambientLevel.toFloat()
    Column(Modifier.padding(top = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("Ambient level", Type.bodyMedium, modifier = Modifier.weight(1f))
            Txt(level.toInt().toString(), Type.number, ink.accent)
        }
        AppSlider(
            value = level, range = 1f..20f, steps = 18,
            onChange = { drag = it; api.setAmbientLevel(it.toInt()) },
            onFinished = { drag = null },
        )
        Divider()
        ToggleRow("Voice passthrough", noise.voicePassthrough, api::setVoicePassthrough, "Lets voices through the ambient sound")
        Divider()
        ToggleRow("Noise adaptive", noise.adaptive, api::setAdaptive, "The headset tunes the level to your surroundings")
        AnimatedVisibility(noise.adaptive) {
            Column(Modifier.padding(top = 4.dp, bottom = 4.dp)) {
                Segmented(listOf(0, 2, 1), noise.sensitivity, api::setSensitivity, height = 40.dp) { v, on ->
                    SegLabel(when (v) { 1 -> "High"; 2 -> "Low"; else -> "Standard" }, on)
                }
            }
        }
    }
}

// ---- Battery ----

@Composable
private fun BatteryCard(h: HeadsetState, history: BatteryHistory, onOpen: () -> Unit) {
    val level = h.battery?.level
    val est = h.estimate
    Panel(onClick = onOpen) {
        Row(verticalAlignment = Alignment.Bottom) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
                Txt(level?.toString() ?: "–", Type.display)
                Txt("%", Type.title, Ink.Text2, Modifier.padding(start = 4.dp, bottom = 11.dp))
                if (h.isCharging) Icon(Glyph.Bolt, Ink.Good, 22.dp, Modifier.padding(start = 8.dp, bottom = 12.dp))
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 8.dp)) {
                when {
                    h.isCharging -> Txt("Charging", Type.bodyMedium, Ink.Good)
                    est != null -> {
                        Txt(BatteryHistory.format(est), Type.bodyMedium)
                        Txt(
                            when (est.basis) {
                                com.fencewatcher.sonyanc.data.BatteryEstimator.Basis.MEASURED -> "remaining"
                                com.fencewatcher.sonyanc.data.BatteryEstimator.Basis.LEARNING -> "estimate"
                                com.fencewatcher.sonyanc.data.BatteryEstimator.Basis.TYPICAL -> "typical"
                            },
                            Type.caption, Ink.Text3,
                        )
                    }
                    level != null -> Txt("Learning drain rate", Type.caption, Ink.Text3)
                }
                // Off the link the level is a memory, not a reading: say how old it is.
                if (!h.isConnected && h.batteryAt != null) {
                    Txt("as of ${agoShort(h.batteryAt)}", Type.caption, Ink.Text3)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        LevelBar(level ?: 0)
        val address = h.address
        if (address != null) {
            val samples = remember(h.battery?.level, address) {
                com.fencewatcher.sonyanc.data.BatteryChartData.display(history.samples(address, System.currentTimeMillis() - 24L * 3600_000L))
            }
            if (samples.size >= 3) {
                Spacer(Modifier.height(16.dp))
                Spark(samples.map { it.t }, samples.map { it.p })
            }
        }
    }
}

private fun agoShort(t: Long): String {
    val min = ((System.currentTimeMillis() - t) / 60_000L).coerceAtLeast(0)
    return when {
        min < 2 -> "just now"
        min < 60 -> "$min min ago"
        min < 48 * 60 -> "${min / 60} h ago"
        else -> "${min / (24 * 60)} days ago"
    }
}

@Composable
private fun LevelBar(level: Int) {
    val color = when {
        level < 15 -> Ink.Bad
        level < 30 -> Ink.Warn
        else -> ink.accent
    }
    val frac by androidx.compose.animation.core.animateFloatAsState(level / 100f, tween(700), label = "level")
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        drawRoundRect(Color.White.copy(0.1f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
        drawRoundRect(
            Brush.horizontalGradient(listOf(lerp(color, Color.Black, 0.3f), color)),
            size = androidx.compose.ui.geometry.Size((size.width * frac).coerceAtLeast(size.height), size.height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
        )
    }
}

@Composable
private fun Spark(times: List<Long>, values: List<Int>) {
    val accent = ink.accent
    Canvas(Modifier.fillMaxWidth().height(40.dp)) {
        val lo = (values.min() - 2).coerceAtLeast(0)
        val hi = (values.max() + 2).coerceAtMost(100).coerceAtLeast(lo + 5)
        fun y(v: Int) = size.height - (v - lo) / (hi - lo).toFloat() * size.height
        // Spaced by time, not by reading: a night off the link is a gap, not a squeeze.
        val t0 = times.first()
        val span = (times.last() - t0).coerceAtLeast(1L).toFloat()
        fun x(i: Int) = (times[i] - t0) / span * size.width
        val line = Path().apply {
            values.forEachIndexed { i, v -> if (i == 0) moveTo(x(0), y(v)) else lineTo(x(i), y(v)) }
        }
        val fill = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(accent.copy(0.22f), Color.Transparent)))
        drawPath(line, accent.copy(0.9f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
        drawCircle(accent, 3.5.dp.toPx(), Offset(size.width, y(values.last())))
    }
}

// ---- Automation ----

@Composable
private fun AutomationCard(h: HeadsetState, api: HeadsetApi) {
    Panel(padding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
        SettingRow(
            title = "Automatic noise control",
            subtitle = when {
                h.automationsPaused -> "Paused. Your rules will not run."
                !h.isConnected -> "Rules run once the headphones connect"
                h.playing -> "Audio is playing"
                else -> "Waiting for audio, wearing and activity"
            },
        ) { Toggle(!h.automationsPaused, { api.setAutomationsPaused(!it) }, enabled = h.running) }
    }
}
