package com.fencewatcher.sonyanc.protocol

enum class NoiseMode { NC, AMBIENT, OFF }

data class NoiseState(
    val mode: NoiseMode,
    val ambientLevel: Int = 20,
    val voicePassthrough: Boolean = false,
    /** "Noise adaptive": the headset picks the ambient level itself. */
    val adaptive: Boolean = false,
    /** 0 standard, 1 high, 2 low. */
    val sensitivity: Int = 0,
)

/** `charging`: 0 discharging, 1 charging, 2 unknown, 3 charged (still on the cable). */
data class Battery(val level: Int, val charging: Int) {
    val isCharging: Boolean get() = charging == 1
}

class EqReading(val presetId: Int, val bands: IntArray?) {
    override fun equals(other: Any?) =
        other is EqReading && presetId == other.presetId && bands.contentEquals(other.bands)

    override fun hashCode() = 31 * presetId + bands.contentHashCode()
}

data class Source(
    val mac: String,
    val name: String,
    val connectedStatus: Int,
    val classOfDevice: Int,
    val isActive: Boolean,
) {
    val isConnected: Boolean get() = connectedStatus != 0
}

class QuickAccess(val enabled: Boolean?, val functions: IntArray?) {
    fun copy(enabled: Boolean? = this.enabled, functions: IntArray? = this.functions) =
        QuickAccess(enabled, functions)

    override fun equals(other: Any?) =
        other is QuickAccess && enabled == other.enabled && functions.contentEquals(other.functions)

    override fun hashCode() = 31 * (enabled?.hashCode() ?: 0) + functions.contentHashCode()
}

/** Names the headset relays for its active AVRCP source. Only SETTLED names mean anything. */
data class TrackNames(
    val track: String,
    val album: String,
    val artist: String,
    val genre: String,
    val trackStatus: Int,
) {
    val settled: Boolean get() = trackStatus == NAME_SETTLED && track.isNotBlank()
}

const val NAME_UNSETTLED = 0
const val NAME_NOTHING = 1
const val NAME_SETTLED = 2

object Playback {
    const val PLAY = 1
    const val PAUSE = 2
    const val STOP = 3
}

object EqPresets {
    class Preset(val id: Int, val label: String)

    val fixed = listOf(
        Preset(0x00, "Off"), Preset(0x30, "Heavy"), Preset(0x31, "Clear"),
        Preset(0x32, "Hard"), Preset(0x33, "Soft"),
    )
    val editable = listOf(
        Preset(0xA0, "Custom"), Preset(0xA1, "User 1"), Preset(0xA2, "User 2"),
    )

    fun isEditable(id: Int) = id >= 0xA0

    fun label(id: Int): String =
        (fixed + editable).firstOrNull { it.id == id }?.label ?: "0x%02x".format(id)
}

object Codecs {
    const val LDAC = 0x10

    fun name(id: Int): String = when (id) {
        0x01 -> "SBC"
        0x02 -> "AAC"
        0x10 -> "LDAC"
        0x20 -> "aptX"
        0x21 -> "aptX HD"
        0x30 -> "LC3"
        else -> "Codec 0x%02x".format(id)
    }

    fun upscalingName(effect: Int): String = when (effect) {
        0 -> "DSEE HX"
        1 -> "DSEE"
        2 -> "DSEE HX AI"
        3 -> "DSEE Ultimate"
        else -> "DSEE"
    }
}

/**
 * What a codec can do on paper. These are nominal limits, not measurements:
 * the UI labels them "typical" and only trusts a figure from the phone or the
 * headset when one is available.
 */
class CodecSpec(
    val name: String,
    /** Highest bitrate in kbps, or null when it varies with configuration. */
    val maxKbps: Int?,
    val bitrate: String,
    val bitDepth: String,
    val sampleRates: String,
    val blurb: String,
)

object CodecSpecs {
    val all = listOf(
        CodecSpec("SBC", 328, "up to ≈328 kbps", "16-bit", "44.1 / 48 kHz", "The baseline every Bluetooth audio device supports."),
        CodecSpec("AAC", 256, "up to ≈256 kbps", "16-bit", "44.1 / 48 kHz", "Efficient lossy codec; solid on most phones."),
        CodecSpec("LDAC", 990, "330 / 660 / 990 kbps", "up to 24-bit", "44.1 – 96 kHz", "Sony's high-resolution codec; bitrate follows link quality."),
        CodecSpec("aptX", 352, "≈352 kbps", "16-bit", "44.1 / 48 kHz", "Qualcomm codec with low latency."),
        CodecSpec("aptX HD", 576, "≈576 kbps", "24-bit", "48 kHz", "aptX with 24-bit depth."),
        CodecSpec("LC3", null, "varies", "16 – 24-bit", "up to 48 kHz", "LE Audio codec: efficient at low bitrates, lower latency."),
    )

    fun byName(name: String?): CodecSpec? = name?.let { n -> all.firstOrNull { it.name.equals(n, ignoreCase = true) } }
}
