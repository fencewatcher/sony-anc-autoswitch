package com.fencewatcher.sonyanc.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.data.EqPreset
import com.fencewatcher.sonyanc.device.HeadphoneState
import com.fencewatcher.sonyanc.protocol.Commands
import com.fencewatcher.sonyanc.ui.components.AppCard
import com.fencewatcher.sonyanc.ui.components.LabeledSlider
import com.fencewatcher.sonyanc.ui.components.SectionLabel
import com.fencewatcher.sonyanc.ui.components.SelectionRow
import com.fencewatcher.sonyanc.ui.components.SelectableChip
import com.fencewatcher.sonyanc.ui.components.SwitchRow
import com.fencewatcher.sonyanc.ui.theme.Mint
import com.fencewatcher.sonyanc.ui.theme.Outline
import com.fencewatcher.sonyanc.ui.theme.TextSecondary
import com.fencewatcher.sonyanc.ui.theme.TextTertiary
import kotlin.math.roundToInt

private val presetOrder = listOf(
    EqPreset.OFF, EqPreset.HEAVY, EqPreset.CLEAR, EqPreset.HARD,
    EqPreset.SOFT, EqPreset.CUSTOM, EqPreset.USER1, EqPreset.USER2,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoundScreen(
    state: HeadphoneState,
    onMode: (com.fencewatcher.sonyanc.protocol.NoiseMode) -> Unit,
    onAmbientLevel: (Int) -> Unit,
    onVoicePassthrough: (Boolean) -> Unit,
    onAutoAmbient: (Boolean) -> Unit,
    onAdaptiveSensitivity: (Int) -> Unit,
    onEqPreset: (Int) -> Unit,
    onEqBands: (IntArray) -> Unit,
    onSpeakToChat: (Boolean) -> Unit,
    onPauseTakenOff: (Boolean) -> Unit,
    onDsee: (Boolean) -> Unit,
    onBgm: (Boolean) -> Unit,
    onUpmix: (Boolean) -> Unit,
    onConnectionPriority: (Boolean) -> Unit,
    onAutoPower: (Int) -> Unit,
    onVoiceGuidance: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val connected = state.isConnected
    val noise = state.noise
    val eq = state.eq
    val editable = eq != null && EqPreset.isEditable(eq.presetId)

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionLabel("Ambient sound")
            AppCard {
                if (noise == null) {
                    Text("Connect to read the headset's ambient settings.", color = TextTertiary)
                } else {
                    var ambient by remember(noise.ambientLevel) {
                        mutableStateOf(noise.ambientLevel)
                    }
                    LabeledSlider(
                        label = "Ambient level",
                        value = ambient,
                        range = 1..20,
                        valueLabel = "$ambient / 20",
                        enabled = connected,
                        onChange = { ambient = it },
                        onChangeFinished = { onAmbientLevel(ambient) },
                    )
                    SwitchRow(
                        title = "Voice passthrough",
                        subtitle = "Let nearby voices through while in ambient mode",
                        checked = noise.voicePassthrough,
                        enabled = connected,
                        onCheckedChange = onVoicePassthrough,
                    )
                    SwitchRow(
                        title = "Noise adaptive",
                        subtitle = "Adjusts the ambient level to your surroundings",
                        checked = noise.autoAmbient,
                        enabled = connected,
                        onCheckedChange = onAutoAmbient,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectableChip(
                            text = "Standard",
                            selected = noise.adaptiveSensitivity == 0,
                            enabled = connected,
                            onClick = { onAdaptiveSensitivity(0) },
                        )
                        SelectableChip(
                            text = "High",
                            selected = noise.adaptiveSensitivity == 1,
                            enabled = connected,
                            onClick = { onAdaptiveSensitivity(1) },
                        )
                        SelectableChip(
                            text = "Low",
                            selected = noise.adaptiveSensitivity == 2,
                            enabled = connected,
                            onClick = { onAdaptiveSensitivity(2) },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Sensitivity applies when noise adaptive is on. Changes take effect in ambient mode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                }
            }
        }

        item {
            SectionLabel("Equalizer")
            AppCard {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presetOrder.forEach { preset ->
                        SelectableChip(
                            text = preset.label,
                            selected = eq?.presetId == preset.id,
                            enabled = connected && !state.eqBusy,
                            onClick = { onEqPreset(preset.id) },
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                val initial = eq?.bands ?: IntArray(10)
                var bands by remember(eq?.presetId, eq?.bands?.toList()) {
                    mutableStateOf(initial.copyOf())
                }
                EqCurve(
                    bands = bands,
                    interactive = editable && connected && !state.eqBusy,
                    onChange = { index, value ->
                        bands = bands.copyOf().also { it[index] = value }
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        eq == null -> "No EQ state yet"
                        !editable -> "${EqPreset.label(eq.presetId)} is a fixed preset — choose Custom or a User slot to edit the curve"
                        else -> "${EqPreset.label(eq.presetId)} · ${bands.joinToString(" ") { "%+d".format(it) }}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (editable) TextSecondary else TextTertiary,
                )
                if (editable) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onEqBands(bands) },
                        enabled = connected && !state.eqBusy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.eqBusy) "Writing…" else "Write to ${EqPreset.label(eq!!.presetId)}")
                    }
                }
            }
        }

        item {
            SectionLabel("Audio features")
            AppCard {
                SwitchRow(
                    title = "DSEE Extreme",
                    subtitle = "Upscaling for compressed audio",
                    checked = state.dsee == true,
                    enabled = connected && state.dsee != null,
                    onCheckedChange = onDsee,
                )
                SwitchRow(
                    title = "BGM",
                    subtitle = "Room-style music playback",
                    checked = state.bgm == true,
                    enabled = connected && state.bgm != null,
                    onCheckedChange = onBgm,
                )
                SwitchRow(
                    title = "Upmix / Cinema",
                    subtitle = "Virtual surround for films",
                    checked = state.upmix == true,
                    enabled = connected && state.upmix != null,
                    onCheckedChange = onUpmix,
                )
            }
        }

        item {
            SectionLabel("Wearing & speech")
            AppCard {
                SwitchRow(
                    title = "Speak-to-chat",
                    subtitle = "Pause playback when you start talking",
                    checked = state.speakToChat == true,
                    enabled = connected && state.speakToChat != null,
                    onCheckedChange = onSpeakToChat,
                )
                SwitchRow(
                    title = "Pause when taken off",
                    checked = state.pauseWhenTakenOff == true,
                    enabled = connected && state.pauseWhenTakenOff != null,
                    onCheckedChange = onPauseTakenOff,
                )
                val voice = state.voiceGuidance
                if (voice != null) {
                    var voiceLocal by remember(voice) { mutableStateOf(voice) }
                    LabeledSlider(
                        label = "Voice guidance volume",
                        value = voiceLocal,
                        range = -2..2,
                        valueLabel = "Level $voiceLocal",
                        enabled = connected,
                        onChange = { voiceLocal = it },
                        onChangeFinished = { onVoiceGuidance(voiceLocal) },
                    )
                }
                val autoPower = state.autoPower
                if (autoPower != null) {
                    SelectionRow(
                        label = "Auto power off",
                        value = if (autoPower == Commands.AUTO_POWER_NEVER) "Never" else "When taken off",
                        options = listOf(Commands.AUTO_POWER_WHEN_TAKEN_OFF, Commands.AUTO_POWER_NEVER),
                        optionLabel = { if (it == Commands.AUTO_POWER_NEVER) "Never" else "When taken off" },
                        enabled = connected,
                        onSelect = onAutoPower,
                    )
                }
            }
        }

        item {
            SectionLabel("Connection")
            AppCard {
                val quality = state.connectionSoundQuality
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectableChip(
                        text = "Sound quality",
                        selected = quality == true,
                        enabled = connected && quality != null,
                        onClick = { onConnectionPriority(true) },
                    )
                    SelectableChip(
                        text = "Connection priority",
                        selected = quality == false,
                        enabled = connected && quality != null,
                        onClick = { onConnectionPriority(false) },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "This chooses a priority, not a codec. The active codec is negotiated with the phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
                state.codec?.let { codec ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Active codec: ${codecName(codec)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun EqCurve(
    bands: IntArray,
    interactive: Boolean,
    onChange: (index: Int, value: Int) -> Unit,
) {
    var activeIndex by remember { mutableStateOf(-1) }
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .pointerInput(interactive) {
                if (!interactive) return@pointerInput
                detectDragGestures(
                    onDragStart = { offset ->
                        activeIndex = ((offset.x / size.width) * 10f).roundToInt().coerceIn(0, 9)
                        val value = (6f - (offset.y / size.height) * 12f).roundToInt().coerceIn(-6, 6)
                        onChange(activeIndex, value)
                    },
                    onDrag = { change, _ ->
                        val index = ((change.position.x / size.width) * 10f).roundToInt().coerceIn(0, 9)
                        val value = (6f - (change.position.y / size.height) * 12f).roundToInt().coerceIn(-6, 6)
                        activeIndex = index
                        onChange(index, value)
                        change.consume()
                    },
                    onDragEnd = { activeIndex = -1 },
                    onDragCancel = { activeIndex = -1 },
                )
            },
    ) {
        val w = size.width
        val h = size.height
        // Horizontal grid at +6, 0, -6 dB.
        for (db in listOf(6, 3, 0, -3, -6)) {
            val y = h * (6f - db) / 12f
            drawLine(
                color = if (db == 0) Outline else Outline.copy(alpha = 0.5f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1f,
            )
        }
        for (i in 0 until 10) {
            val x = w * i / 9f
            drawLine(Outline.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, h), 1f)
        }
        val path = Path()
        for (i in bands.indices) {
            val x = w * i / 9f
            val y = h * (6f - bands[i]) / 12f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Mint, style = Stroke(width = 3f))
        for (i in bands.indices) {
            val x = w * i / 9f
            val y = h * (6f - bands[i]) / 12f
            drawCircle(
                color = if (interactive) Mint else TextTertiary,
                radius = if (i == activeIndex) 7f else 5f,
                center = Offset(x, y),
            )
        }
    }
}

private fun codecName(codec: Int): String = when (codec) {
    0x00 -> "Unsettled"
    0x01 -> "SBC"
    0x02 -> "AAC"
    0x10 -> "LDAC"
    0x20 -> "aptX"
    0x21 -> "aptX HD"
    0x30 -> "LC3"
    else -> "0x%02x".format(codec)
}
