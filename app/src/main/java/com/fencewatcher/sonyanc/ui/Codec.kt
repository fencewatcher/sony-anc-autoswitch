package com.fencewatcher.sonyanc.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fencewatcher.sonyanc.data.A2dpCodecConfig
import com.fencewatcher.sonyanc.data.CodecProbe
import com.fencewatcher.sonyanc.data.LdacMode
import com.fencewatcher.sonyanc.data.PhoneReadout
import com.fencewatcher.sonyanc.data.Route
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.device.HeadsetState
import com.fencewatcher.sonyanc.protocol.CodecSpecs
import com.fencewatcher.sonyanc.protocol.LinkPriority
import com.fencewatcher.sonyanc.protocol.Codecs
import kotlinx.coroutines.delay

/** Where a figure comes from. The UI never shows a nominal value as if it were measured. */
private enum class Source(val label: String) { PHONE("from phone"), TYPICAL("typical") }

private class Stat(val value: String, val source: Source)

private fun rate(hz: Int) = if (hz % 1000 == 0) "${hz / 1000} kHz" else "${hz / 1000.0} kHz"

private fun rates(list: List<Int>) =
    if (list.size <= 1) list.joinToString { rate(it) } else "${rate(list.min())} – ${rate(list.max())}"

private fun depths(list: List<Int>) =
    if (list.size <= 1) list.joinToString { "$it-bit" } else "${list.min()} – ${list.max()}-bit"

@Composable
fun CodecScreen(
    h: HeadsetState,
    api: HeadsetApi,
    contentPadding: PaddingValues,
    openDeveloperOptions: () -> Unit,
) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // Event-driven: re-read when the screen opens, the codec or link priority changes, or the user asks. No polling.
    val readout by produceState<PhoneReadout?>(null, h.codec, h.soundQuality, h.priority, h.isConnected, tick) {
        if (value != null) delay(1_000)
        value = CodecProbe.read(context, h.address)
    }
    val route = remember(readout, h.codec, h.isConnected) { CodecProbe.route(context) }
    val phone = (readout as? PhoneReadout.Ok)?.status?.config

    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Txt("Codec", Type.headline, modifier = Modifier.padding(start = 6.dp, top = 6.dp)) }
        item { Hero(h, phone, route) }
        item { ConnectionCard(h, api, route) }
        item { ChooseCard(openDeveloperOptions) }
        item { PhoneCard(readout, h.isConnected) { tick++ } }
        item { ReferenceCard(phone?.name ?: h.codec?.let(Codecs::name)) }
    }
}

// ---- Hero: what is active right now ----

@Composable
private fun Hero(h: HeadsetState, phone: A2dpCodecConfig?, route: Route) {
    val ink = ink
    val name = phone?.name ?: h.codec?.let(Codecs::name)
    val quality = when (h.priority) {
        LinkPriority.QUALITY -> true
        LinkPriority.STABLE -> false
        LinkPriority.LOW_LATENCY -> null
        null -> h.soundQuality
    }
    val spec = CodecSpecs.byName(name)

    val sampleRate = phone?.sampleRate?.let { Stat(rate(it), Source.PHONE) }
        ?: spec?.let { Stat(it.sampleRates, Source.TYPICAL) }
    val bitDepth = phone?.bitDepth?.let { Stat("$it-bit", Source.PHONE) }
        ?: spec?.let { Stat(it.bitDepth, Source.TYPICAL) }
    val ldac = phone?.ldacMode
    val bitrate: Stat? = when {
        ldac != null -> Stat(ldac.label, Source.PHONE)
        name.equals("LDAC", true) && quality != null ->
            Stat(if (quality) "up to 990 kbps" else "≈330 kbps", Source.TYPICAL)
        else -> spec?.let { Stat(it.bitrate, Source.TYPICAL) }
    }
    val channels = phone?.channelMode?.let { Stat(it, Source.PHONE) } ?: name?.let { Stat("Stereo", Source.TYPICAL) }
    val kbps = if (ldac != null) (ldac.kbps ?: 990) else when {
        name.equals("LDAC", true) && quality != null -> if (quality) 990 else 330
        else -> spec?.maxKbps
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(HeroShape)
            .background(Brush.linearGradient(listOf(ink.glowA.copy(0.70f), ink.glowB.copy(0.50f))))
            .border(1.dp, Color.White.copy(0.11f), HeroShape)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("ACTIVE CODEC", Type.label, Color.White.copy(0.55f), Modifier.weight(1f))
            channels?.let { InfoPill(it.value + if (it.source == Source.TYPICAL) "" else "") ; Spacer(Modifier.width(6.dp)) }
            RoutePill(route)
        }
        Spacer(Modifier.height(6.dp))
        AnimatedContent(
            name,
            transitionSpec = { (fadeIn(tween(320)) + slideInVertically(tween(320)) { it / 6 }) togetherWith fadeOut(tween(140)) },
            label = "codecName",
        ) { n ->
            Column {
                Txt(
                    n ?: "—", Type.display.copy(fontSize = 56.sp, lineHeight = 60.sp, letterSpacing = (-1.5).sp),
                    maxLines = 1,
                )
                Txt(
                    when {
                        n != null -> CodecSpecs.byName(n)?.blurb ?: "Reported by the Bluetooth stack."
                        h.isConnected -> "Reading from the headphones…"
                        else -> "Connect the headphones to see the codec."
                    },
                    Type.body, Color.White.copy(0.72f), Modifier.padding(top = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("SAMPLE RATE", sampleRate, Modifier.weight(1f))
            StatTile("BIT DEPTH", bitDepth, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.height(10.dp))
        StatTile("BITRATE", bitrate, Modifier.fillMaxWidth())
        if (kbps != null) {
            Spacer(Modifier.height(16.dp))
            BitrateMeter(kbps, adaptive = ldac == LdacMode.ADAPTIVE)
        }
    }
}

@Composable
private fun InfoPill(text: String) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(0.10f)).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Txt(text, Type.caption.copy(fontSize = 12.sp), Color.White.copy(0.85f), maxLines = 1)
    }
}

@Composable
private fun RoutePill(route: Route) {
    val text = when {
        route == Route.LE_AUDIO -> "LE Audio"
        route == Route.A2DP -> "Classic · A2DP"
        else -> return
    }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape).background(Color.White.copy(0.10f)).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(Ink.Good))
        Spacer(Modifier.width(7.dp))
        Txt(text, Type.caption.copy(fontSize = 12.sp), Color.White.copy(0.85f), maxLines = 1)
    }
}

@Composable
private fun StatTile(label: String, stat: Stat?, modifier: Modifier) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.clip(shape).background(Color.Black.copy(0.22f)).border(1.dp, Color.White.copy(0.07f), shape).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Txt(label, Type.label.copy(fontSize = 10.5.sp), Color.White.copy(0.5f), maxLines = 1)
        AnimatedContent(stat, transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(120)) }, label = "stat") { s ->
            Column {
                Txt(s?.value ?: "—", Type.title.copy(fontSize = 20.sp, lineHeight = 26.sp), modifier = Modifier.padding(top = 4.dp), maxLines = 1)
                val phone = s?.source == Source.PHONE
                Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(6.dp).clip(CircleShape)
                            .then(if (phone) Modifier.background(ink.accent) else Modifier.border(1.2.dp, Color.White.copy(0.4f), CircleShape)),
                    )
                    Spacer(Modifier.width(6.dp))
                    Txt(s?.source?.label ?: "unknown", Type.caption.copy(fontSize = 11.5.sp), Color.White.copy(if (phone) 0.7f else 0.45f), maxLines = 1)
                }
            }
        }
    }
}

/** Where the bitrate sits between nothing and LDAC's 990 kbps ceiling. */
@Composable
private fun BitrateMeter(kbps: Int, adaptive: Boolean) {
    val target = (kbps / 990f).coerceIn(0.02f, 1f)
    val fill by animateFloatAsState(target, spring(dampingRatio = 0.8f, stiffness = 120f), label = "meter")
    val accent = ink.accent
    Column {
        Box(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(0.12f)).drawBehind {
                val w = size.width * fill
                drawRoundRect(
                    Brush.horizontalGradient(listOf(accent.copy(0.55f), accent), 0f, w.coerceAtLeast(1f)),
                    size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2),
                )
                if (adaptive) {
                    val from = size.width * (330f / 990f)
                    drawRoundRect(Color.White.copy(0.28f), androidx.compose.ui.geometry.Offset(from, 0f), Size(size.width - from, size.height), CornerRadius(size.height / 2))
                }
            },
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Txt("0", Type.caption.copy(fontSize = 11.sp), Color.White.copy(0.4f))
            Txt(if (adaptive) "adapts between 330 and 990 kbps" else "scale tops out at LDAC's 990 kbps", Type.caption.copy(fontSize = 11.sp), Color.White.copy(0.4f))
        }
    }
}

// ---- Link priority and transport (the settings the headset lets us change) ----

@Composable
private fun PriorityPicker(h: HeadsetState, api: HeadsetApi) {
    val current = h.priority ?: return
    var pending by remember(h.address, current, h.priorities, h.linkAvailability) { mutableStateOf<LinkPriority?>(null) }
    val modes = LinkPriority.entries.filter { it in h.priorities }
    val canChange = modes.any(h::canSetPriority)
    Txt("Link priority", Type.bodyMedium)
    Txt(
        when {
            h.priorityBusy -> "Waiting for headphones…"
            !canChange -> "${current.label} · Changes unavailable"
            current == LinkPriority.LOW_LATENCY -> "Low latency selected. Check the active transport below."
            else -> "Choose sound quality, stability or low latency where available."
        },
        Type.caption, Ink.Text2, Modifier.padding(top = 4.dp, bottom = 12.dp),
    )
    if (!canChange && !h.priorityBusy) return
    Segmented(modes, current, { mode ->
        pending = null
        if (h.canSetPriority(mode)) {
            if (current == LinkPriority.LOW_LATENCY || mode == LinkPriority.LOW_LATENCY) pending = mode
            else api.setPriority(mode)
        }
    }, enabled = canChange) { mode, selected ->
        SegLabel(when (mode) {
            LinkPriority.QUALITY -> "Quality"
            LinkPriority.STABLE -> "Stable"
            LinkPriority.LOW_LATENCY -> "LE Audio"
        }, selected)
    }
    pending?.let { mode ->
        Spacer(Modifier.height(16.dp))
        Txt("Switch to ${mode.label}?", Type.bodyMedium)
        Txt(
            "Experimental. Bluetooth may disconnect and automatic noise control may stop. " +
                "You may need to pair again or use Sound Connect to restore Classic Audio.",
            Type.caption, Ink.Text2, Modifier.padding(top = 6.dp, bottom = 12.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("Cancel", { pending = null }, Modifier.weight(1f))
            Pill("Switch", { pending = null; api.setPriority(mode) }, Modifier.weight(1f), primary = true)
        }
    }
}

@Composable
private fun ConnectionCard(h: HeadsetState, api: HeadsetApi, route: Route) {
    val on = h.isConnected
    Panel {
        Txt("CONNECTION", Type.label, Ink.Text3)
        Spacer(Modifier.height(12.dp))
        if (h.priority != null) {
            PriorityPicker(h, api)
        } else {
            Txt("Link priority", Type.bodyMedium)
            Txt("Choose higher sound quality or a more stable connection.", Type.caption, Ink.Text2, Modifier.padding(top = 2.dp, bottom = 10.dp))
            Segmented(listOf(true, false), h.soundQuality, api::setSoundQuality, enabled = on && h.soundQuality != null, height = 42.dp) { v, sel ->
                SegLabel(if (v) "Sound quality" else "Stable link", sel)
            }
        }
        Spacer(Modifier.height(6.dp))
        Divider(Modifier.padding(top = 8.dp))
        SettingRow("Bluetooth transport") {
            Txt(
                when {
                    route == Route.LE_AUDIO -> "LE Audio"
                    route == Route.A2DP -> "Classic A2DP"
                    else -> "—"
                },
                Type.number, Ink.Text2,
            )
        }
        Divider()
        SettingRow("Upscaling", subtitle = h.upscalingStatus?.let { if (it == 0) null else "Selectable on this track" }) {
            Txt(h.upscalingEffect?.let(Codecs::upscalingName) ?: "—", Type.number, Ink.Text2)
        }
    }
}

// ---- Choosing the codec: a shortcut, because Android does not allow more ----

@Composable
private fun ChooseCard(open: () -> Unit) {
    Panel {
        Txt("CHOOSE THE CODEC", Type.label, Ink.Text3)
        Txt(
            "Android only lets the system itself pick the Bluetooth codec, so this app can't switch it for you. " +
                "It lives in Developer options under “Bluetooth audio codec”, along with sample rate, bit depth and the LDAC playback quality.",
            Type.caption, Ink.Text2, Modifier.padding(top = 8.dp, bottom = 14.dp),
        )
        Pill("Open Developer options", open, Modifier.fillMaxWidth(), primary = true)
    }
}

// ---- Phone-side readout (needs a one-time ADB grant) ----

@Composable
private fun PhoneCard(readout: PhoneReadout?, connected: Boolean, refresh: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt("PHONE READOUT", Type.label, Ink.Text3, Modifier.weight(1f))
            if (readout is PhoneReadout.Ok || readout is PhoneReadout.NoDevice || readout is PhoneReadout.Failed) {
                IconButton(Glyph.Refresh, refresh, tint = Ink.Text2, size = 36.dp)
            }
        }
        Spacer(Modifier.height(6.dp))
        when (readout) {
            null -> Txt("Reading…", Type.caption, Ink.Text3)
            PhoneReadout.NoPermission -> {
                Txt("Off", Type.title)
                Txt(
                    "The phone's real sample rate, bit depth and LDAC mode come from Android's Bluetooth service, " +
                        "which only shares them with an app you allow once over ADB. It only reads; nothing leaves the phone.",
                    Type.caption, Ink.Text2, Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(0.35f)).border(1.dp, Ink.Line, RoundedCornerShape(14.dp)).padding(12.dp),
                ) { Txt(CodecProbe.GRANT_COMMAND, Type.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp), Ink.Text) }
                Spacer(Modifier.height(12.dp))
                Pill("Copy command", { clipboard.setText(AnnotatedString(CodecProbe.GRANT_COMMAND)) })
            }
            PhoneReadout.NoDevice -> Txt(
                if (connected) "No A2DP link found. With LE Audio active there is no A2DP codec to read." else "Connect the headphones first.",
                Type.caption, Ink.Text2,
            )
            is PhoneReadout.Failed -> Txt(readout.reason, Type.caption, Ink.Warn)
            is PhoneReadout.Ok -> {
                val s = readout.status
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Ink.Good))
                    Spacer(Modifier.width(8.dp))
                    Txt("On" + if (s.playing == true) " · playing" else "", Type.title)
                }
                if (s.config == null) {
                    Txt("The codec line has a format this app doesn't recognise:", Type.caption, Ink.Warn, Modifier.padding(top = 8.dp))
                    Txt(s.rawConfig ?: "(none)", Type.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp), Ink.Text2, Modifier.padding(top = 4.dp))
                }
                if (s.selectable.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Txt("This link can use", Type.bodyMedium)
                    s.selectable.forEachIndexed { i, c ->
                        if (i > 0) Divider()
                        val active = c.name.equals(s.config?.name, true)
                        SettingRow(c.name, subtitle = "${rates(c.sampleRates)} · ${depths(c.bitDepths)}") {
                            if (active) Txt("active", Type.caption, ink.accent)
                        }
                    }
                }
            }
        }
    }
}

// ---- Reference ----

@Composable
private fun ReferenceCard(active: String?) {
    Panel {
        Txt("CODEC REFERENCE", Type.label, Ink.Text3)
        Txt("Typical limits from each codec's specification, not measurements of your link.", Type.caption, Ink.Text3, Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(4.dp))
        val shown = CodecSpecs.all.filter { it.name in setOf("SBC", "AAC", "LDAC", "LC3") || it.name.equals(active, true) }
        shown.forEachIndexed { i, c ->
            if (i > 0) Divider()
            val on = c.name.equals(active, true)
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 7.dp).size(8.dp).clip(CircleShape).then(if (on) Modifier.background(ink.accent) else Modifier.border(1.2.dp, Ink.Text3, CircleShape)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Txt(c.name, Type.bodyMedium, if (on) ink.accent else Ink.Text)
                    Txt("${c.bitrate} · ${c.bitDepth} · ${c.sampleRates}", Type.caption, Ink.Text2, Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}
