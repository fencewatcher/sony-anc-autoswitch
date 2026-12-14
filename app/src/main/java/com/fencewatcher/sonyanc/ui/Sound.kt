package com.fencewatcher.sonyanc.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.unit.sp
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.device.HeadsetState
import com.fencewatcher.sonyanc.protocol.Cmd
import com.fencewatcher.sonyanc.protocol.Codecs
import com.fencewatcher.sonyanc.protocol.EqPresets
import kotlin.math.roundToInt

@Composable
fun SoundScreen(h: HeadsetState, api: HeadsetApi, contentPadding: PaddingValues) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Txt("Sound", Type.headline, modifier = Modifier.padding(start = 6.dp, top = 6.dp)) }
        item { EqualizerCard(h, api) }
        item { AudioCard(h, api) }
        item { WearingCard(h, api) }
    }
}

// ---- Equalizer ----

private val BandLabels = listOf("31", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

@Composable
private fun EqualizerCard(h: HeadsetState, api: HeadsetApi) {
    val eq = h.eq
    val enabled = h.isConnected && eq != null
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("EQUALIZER", Type.label, Ink.Text3, Modifier.weight(1f))
            if (h.eqBusy) Txt("Writing…", Type.caption, ink.accent)
        }
        Spacer(Modifier.height(12.dp))
        val chipScroll = rememberScrollState()
        LaunchedEffect(eq?.presetId) { if (eq != null && EqPresets.isEditable(eq.presetId)) chipScroll.animateScrollTo(chipScroll.maxValue) else chipScroll.animateScrollTo(0) }
        Row(Modifier.horizontalScroll(chipScroll), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in EqPresets.fixed + EqPresets.editable) {
                Chip(p.label, eq?.presetId == p.id, { api.setEqPreset(p.id) }, enabled = enabled)
            }
        }
        Spacer(Modifier.height(18.dp))
        val bands = eq?.bands
        if (bands != null && bands.size == Cmd.EQ_BANDS) {
            EqCurve(bands, editable = EqPresets.isEditable(eq.presetId) && h.isConnected) { api.setEqBands(eq.presetId, it) }
            Txt(
                if (EqPresets.isEditable(eq.presetId)) "Drag the points to shape ${EqPresets.label(eq.presetId)}" else "Switch to Custom or a User slot to edit",
                Type.caption, Ink.Text3, Modifier.padding(top = 8.dp),
            )
        } else {
            Txt(if (h.isConnected) "Reading the equalizer…" else "Connect to read the equalizer.", Type.caption, Ink.Text3)
        }
    }
}

@Composable
private fun EqCurve(bands: IntArray, editable: Boolean, onCommit: (IntArray) -> Unit) {
    var draft by remember { mutableStateOf<IntArray?>(null) }
    val shown = draft ?: bands
    val accent = ink.accent
    val glow by animateFloatAsState(if (draft != null) 1f else 0f, tween(200), label = "eqGlow")
    Column {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(168.dp)
                .pointerInput(editable, bands.contentHashCode()) {
                    if (!editable) return@pointerInput
                    var band = 0
                    val padX = 14.dp.toPx()
                    detectDragGestures(
                        onDragStart = { o ->
                            val step = (size.width - 2 * padX) / (Cmd.EQ_BANDS - 1)
                            band = ((o.x - padX) / step).roundToInt().coerceIn(0, Cmd.EQ_BANDS - 1)
                            draft = bands.copyOf()
                        },
                        onDragEnd = { draft?.let(onCommit); draft = null },
                        onDragCancel = { draft = null },
                    ) { change, _ ->
                        change.consume()
                        val v = (6 - (change.position.y / size.height) * 12).roundToInt().coerceIn(-6, 6)
                        val d = draft ?: return@detectDragGestures
                        if (d[band] != v) draft = d.copyOf().also { it[band] = v }
                    }
                },
        ) {
            val padX = 14.dp.toPx()
            val step = (size.width - 2 * padX) / (Cmd.EQ_BANDS - 1)
            fun x(i: Int) = padX + i * step
            fun y(v: Int) = size.height * (0.5f - v / 12f)
            for (db in listOf(-6, 0, 6)) {
                drawLine(Color.White.copy(if (db == 0) 0.16f else 0.06f), Offset(0f, y(db)), Offset(size.width, y(db)), 1.dp.toPx())
            }
            val pts = shown.mapIndexed { i, v -> Offset(x(i), y(v)) }
            val curve = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val a = pts[i - 1]; val b = pts[i]
                    val mx = (a.x + b.x) / 2
                    cubicTo(mx, a.y, mx, b.y, b.x, b.y)
                }
            }
            val fill = Path().apply { addPath(curve); lineTo(pts.last().x, y(0)); lineTo(pts.first().x, y(0)); close() }
            drawPath(fill, Brush.verticalGradient(listOf(accent.copy(0.26f), accent.copy(0.02f), accent.copy(0.26f)), startY = 0f, endY = size.height))
            drawPath(curve, accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            pts.forEach { p ->
                if (editable) {
                    drawCircle(accent.copy(0.25f * glow), 15.dp.toPx(), p)
                    drawCircle(Color.White, 5.5.dp.toPx(), p)
                } else {
                    drawCircle(accent, 3.dp.toPx(), p)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            BandLabels.forEach { Txt(it, Type.caption.copy(fontSize = 10.5.sp), Ink.Text3) }
        }
    }
}

// ---- Audio features ----

@Composable
private fun AudioCard(h: HeadsetState, api: HeadsetApi) {
    val on = h.isConnected
    Panel {
        Txt("AUDIO", Type.label, Ink.Text3)
        Spacer(Modifier.height(4.dp))
        ToggleRow(
            "DSEE Extreme", h.dsee, api::setDsee,
            subtitle = h.upscalingEffect?.let { "Upscaling · ${Codecs.upscalingName(it)}" } ?: "Restores detail in compressed audio",
            enabled = on,
        )
        Divider()
        ToggleRow("Background music", h.bgm, api::setBgm, "Room-style playback for focus", on)
        Divider()
        ToggleRow("Upmix for cinema", h.upmix, api::setUpmix, "Virtual surround for films", on)
        Divider()
        Spacer(Modifier.height(14.dp))
        Txt("Connection priority", Type.bodyMedium)
        Spacer(Modifier.height(10.dp))
        Segmented(listOf(true, false), h.soundQuality, api::setSoundQuality, enabled = on && h.soundQuality != null, height = 42.dp) { v, sel ->
            SegLabel(if (v) "Sound quality" else "Stable link", sel)
        }
    }
}

// ---- Wearing, voice, power ----

@Composable
private fun WearingCard(h: HeadsetState, api: HeadsetApi) {
    val on = h.isConnected
    Panel {
        Txt("WEARING & VOICE", Type.label, Ink.Text3)
        Spacer(Modifier.height(4.dp))
        ToggleRow("Pause when taken off", h.pauseOnRemoval, api::setPauseOnRemoval, "Pauses music when you remove them", on)
        Divider()
        ToggleRow("Speak-to-chat", h.speakToChat, api::setSpeakToChat, "Pauses music and lets voices in while you talk", on)
        Divider()
        Spacer(Modifier.height(14.dp))
        var drag by remember { mutableStateOf<Float?>(null) }
        val vg = drag ?: (h.voiceGuidance ?: 0).toFloat()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("Voice guidance volume", Type.bodyMedium, modifier = Modifier.weight(1f))
            Txt(if (h.voiceGuidance == null) "–" else (vg.toInt().let { if (it > 0) "+$it" else "$it" }), Type.number, ink.accent)
        }
        AppSlider(vg, { drag = it; api.setVoiceGuidance(it.roundToInt()) }, -2f..2f, steps = 3, enabled = on && h.voiceGuidance != null, onFinished = { drag = null })
        Spacer(Modifier.height(10.dp))
        Txt("Turn off automatically", Type.bodyMedium)
        Spacer(Modifier.height(10.dp))
        Segmented(
            listOf(Cmd.AUTO_POWER_TAKEN_OFF, Cmd.AUTO_POWER_NEVER), h.autoPower, api::setAutoPower,
            enabled = on && h.autoPower != null, height = 42.dp,
        ) { v, sel -> SegLabel(if (v == Cmd.AUTO_POWER_NEVER) "Never" else "When taken off", sel) }
    }
}
