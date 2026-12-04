package com.fencewatcher.sonyanc.protocol

/** The three noise-control modes the XM6 exposes. */
enum class NoiseMode { NC, AMBIENT, OFF }

data class NoiseState(
    val mode: NoiseMode,
    val ambientLevel: Int,
    val voicePassthrough: Boolean,
    val autoAmbient: Boolean,
    /** Byte 8 of the 0x19 payload: 0 standard, 1 high, 2 low. */
    val adaptiveSensitivity: Int = 0,
)

data class BatteryReading(val percent: Int, val charging: Int)

data class EqReading(val presetId: Int, val bands: IntArray?) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EqReading) return false
        return presetId == other.presetId && bands.contentEquals(other.bands)
    }

    override fun hashCode(): Int = 31 * presetId + bands.contentHashCode()
}

data class MultipointDevice(
    val mac: String,
    val name: String,
    val connectedStatus: Int,
    val classOfDevice: Int,
    val isActive: Boolean,
) {
    val isConnected: Boolean get() = connectedStatus != 0
}

data class QuickAccessState(val enabled: Boolean?, val functions: IntArray?) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QuickAccessState) return false
        return enabled == other.enabled && functions.contentEquals(other.functions)
    }

    override fun hashCode(): Int = 31 * (enabled?.hashCode() ?: 0) + functions.contentHashCode()
}

data class SourceSwitchResult(val result: Int, val targetMac: String) {
    val ok: Boolean get() = result == 0x00
}

/**
 * Payload decoding.
 *
 * Each decoder returns null on a shape mismatch rather than guessing. The frame
 * log is the source of truth; a decoder that is too eager turns protocol noise
 * into confident garbage on screen.
 */
object Payloads {

    fun noise(p: ByteArray): NoiseState? {
        if (p.size < 9 || p[1].toInt() and 0xFF != Commands.NCASM_TYPE_XM6) return null
        val onOff = p[3].toInt() and 0xFF
        val modeByte = p[4].toInt() and 0xFF
        val mode = when {
            onOff == 0x00 -> NoiseMode.OFF
            modeByte == 0x01 -> NoiseMode.AMBIENT
            modeByte == 0x00 -> NoiseMode.NC
            else -> return null
        }
        return NoiseState(
            mode = mode,
            ambientLevel = (p[6].toInt() and 0xFF).coerceIn(1, 20),
            voicePassthrough = (p[5].toInt() and 0xFF) == 0x01,
            autoAmbient = (p[7].toInt() and 0xFF) == 0x01,
            adaptiveSensitivity = (p[8].toInt() and 0xFF).takeIf { it in 0..2 } ?: 0,
        )
    }

    fun battery(p: ByteArray): BatteryReading? {
        if (p.size < 4) return null
        val level = p[2].toInt() and 0xFF
        val charging = p[3].toInt() and 0xFF
        if (level !in 1..100 || charging !in 0..2) return null
        return BatteryReading(level, charging)
    }

    fun eq(p: ByteArray): EqReading? {
        if (p.size < 3) return null
        val preset = p[2].toInt() and 0xFF
        val count = if (p.size >= 4) p[3].toInt() and 0xFF else 0
        val bands = if (count > 0 && p.size >= 4 + count) {
            IntArray(count) { i -> (p[4 + i].toInt() and 0xFF) - Commands.EQ_BAND_OFFSET }
        } else {
            null
        }
        return EqReading(preset, bands)
    }

    fun autoPower(p: ByteArray): Int? {
        if (p.size < 3) return null
        if (p[1].toInt() and 0xFF != Commands.POWER_TYPE_AUTO_POWER_OFF_WEARING) return null
        return p[2].toInt() and 0xFF
    }

    /** Inverted enable byte: 0x00 = enabled, 0x01 = disabled. */
    fun invertedFlag(p: ByteArray, expectedType: Int, valueIndex: Int = 2): Boolean? {
        if (p.size <= valueIndex) return null
        if (p[1].toInt() and 0xFF != expectedType) return null
        return when (p[valueIndex].toInt() and 0xFF) {
            0x00 -> true
            0x01 -> false
            else -> null
        }
    }

    /** Plain enable byte: 0x01 = on. Used by DSEE only. */
    fun plainFlag(p: ByteArray, expectedType: Int, valueIndex: Int = 2): Boolean? {
        if (p.size <= valueIndex) return null
        if (p[1].toInt() and 0xFF != expectedType) return null
        return when (p[valueIndex].toInt() and 0xFF) {
            0x01 -> true
            0x00 -> false
            else -> null
        }
    }

    fun speakToChatConfig(p: ByteArray): Pair<Int, Int>? {
        if (p.size < 4 || p[1].toInt() and 0xFF != Commands.SYSTEM_TYPE_SPEAK_TO_CHAT) return null
        return (p[2].toInt() and 0xFF) to (p[3].toInt() and 0xFF)
    }

    fun connectionMode(p: ByteArray): Boolean? {
        if (p.size < 3) return null
        return when (p[2].toInt() and 0xFF) {
            Commands.PRIOR_SOUND_QUALITY -> true
            Commands.PRIOR_CONNECTION_QUALITY -> false
            else -> null
        }
    }

    fun codec(p: ByteArray): Int? {
        if (p.size < 3 || p[1].toInt() and 0xFF != Commands.COMMON_TYPE_AUDIO_CODEC) return null
        return p[2].toInt() and 0xFF
    }

    fun upscaling(p: ByteArray): Pair<Int, Int>? {
        if (p.size < 4 || p[1].toInt() and 0xFF != Commands.COMMON_TYPE_UPSCALING) return null
        return (p[2].toInt() and 0xFF) to (p[3].toInt() and 0xFF)
    }

    fun leAudio(p: ByteArray): Boolean? {
        if (p.size < 4 || p[1].toInt() and 0xFF != Commands.AUDIO_TYPE_LE_AUDIO) return null
        return invertedFlag(p, Commands.AUDIO_TYPE_LE_AUDIO, 2)
    }

    fun wear(p: ByteArray): Int? {
        if (p.size < 3 || p[1].toInt() and 0xFF != Commands.WEAR_TYPE) return null
        return p[2].toInt() and 0xFF
    }

    fun quickAccess(p: ByteArray): IntArray? {
        if (p.size < 3 || p[1].toInt() and 0xFF != Commands.SYSTEM_TYPE_QUICK_ACCESS) return null
        val count = p[2].toInt() and 0xFF
        if (count > 8 || p.size < 3 + count) return null
        return IntArray(count) { i -> p[3 + i].toInt() and 0xFF }
    }

    fun voiceGuidance(p: ByteArray): Int? {
        if (p.size < 3 || p[1].toInt() and 0xFF != Commands.VOICE_TYPE_VOLUME) return null
        val value = p[2].toInt()
        return if (value in Commands.VOICE_MIN..Commands.VOICE_MAX) value else null
    }

    fun pairingMode(p: ByteArray): Boolean? {
        if (p.size < 4 || p[1].toInt() and 0xFF != Commands.PERI_TYPE_DEVICE_MANAGEMENT_COD) return null
        val enabled = (p[3].toInt() and 0xFF) == 0x01
        val inquiry = (p[2].toInt() and 0xFF) == Commands.PERI_BT_MODE_INQUIRY_SCAN
        return enabled && inquiry
    }

    /**
     * Multipoint list: `[cmd, subtype, count, entries…, playbackStatus]`.
     * Entry: 17-byte ASCII MAC, connected status, optional 3-byte class of device,
     * name length, UTF-8 name. The active source is the entry whose status equals
     * the trailing playbackStatus byte.
     */
    fun deviceList(p: ByteArray): List<MultipointDevice>? {
        if (p.size < 4) return null
        val subtype = p[1].toInt() and 0xFF
        if (subtype != Commands.PERI_TYPE_DEVICE_MANAGEMENT_COD &&
            subtype != Commands.PERI_TYPE_DEVICE_MANAGEMENT
        ) {
            return null
        }
        val hasCod = subtype == Commands.PERI_TYPE_DEVICE_MANAGEMENT_COD
        val count = p[2].toInt() and 0xFF
        if (count == 0) return emptyList()
        if (count > 15) return null
        val playbackStatus = p[p.size - 1].toInt() and 0xFF

        val devices = ArrayList<MultipointDevice>(count)
        var i = 3
        repeat(count) {
            if (i + 17 > p.size) return null
            val mac = String(p.copyOfRange(i, i + 17), Charsets.US_ASCII)
            i += 17
            if (i >= p.size) return null
            val status = p[i].toInt() and 0xFF
            i += 1
            var cod = 0
            if (hasCod) {
                if (i + 3 > p.size) return null
                cod = ((p[i].toInt() and 0xFF) shl 16) or
                    ((p[i + 1].toInt() and 0xFF) shl 8) or
                    (p[i + 2].toInt() and 0xFF)
                i += 3
            }
            if (i >= p.size) return null
            val nameLength = p[i].toInt() and 0xFF
            i += 1
            if (i + nameLength > p.size) return null
            val name = String(p.copyOfRange(i, i + nameLength), Charsets.UTF_8)
            i += nameLength
            devices.add(
                MultipointDevice(
                    mac = mac,
                    name = name.ifBlank { mac },
                    connectedStatus = status,
                    classOfDevice = cod,
                    isActive = status > 0 && status == playbackStatus,
                ),
            )
        }
        return devices
    }

    fun sourceSwitchResult(p: ByteArray): SourceSwitchResult? {
        if (p.size < 4 || p[1].toInt() and 0xFF != Commands.PERI_TYPE_SOURCE_SWITCH) return null
        val mac = if (p.size >= 21) String(p.copyOfRange(3, 20), Charsets.US_ASCII) else ""
        return SourceSwitchResult(p[2].toInt() and 0xFF, mac)
    }
}

/**
 * Track/album/artist/genre as reported by the headset's playback controller.
 * The four names are UTF-8 with a status byte each; only SETTLED names are
 * meaningful. The headset gets them from the active AVRCP source, so this is
 * also the only way to see what a *different* source is playing.
 */
data class HeadsetMetadata(
    val track: String,
    val album: String,
    val artist: String,
    val genre: String,
    val trackStatus: Int,
) {
    val trackSettled: Boolean get() = trackStatus == NAME_SETTLED && track.isNotBlank()
}

const val NAME_UNSETTLED = 0
const val NAME_NOTHING = 1
const val NAME_SETTLED = 2

data class PlaybackMetadataChunk(val status: Int, val text: String)

fun playbackMetadata(p: ByteArray): HeadsetMetadata? {
    if (p.size < 4) return null
    val type = p[1].toInt() and 0xFF
    if (type !in 1..3) return null
    val chunks = ArrayList<PlaybackMetadataChunk>(4)
    var i = 2
    while (i + 1 < p.size) {
        val status = p[i].toInt() and 0xFF
        val length = p[i + 1].toInt() and 0xFF
        if (status > NAME_SETTLED) return null
        if (i + 2 + length > p.size) return null
        val text = String(p, i + 2, length, Charsets.UTF_8)
        chunks += PlaybackMetadataChunk(status, text)
        i += 2 + length
    }
    if (chunks.size != 4) return null
    fun text(index: Int) = chunks[index].text.takeIf { chunks[index].status == NAME_SETTLED }.orEmpty()
    return HeadsetMetadata(
        track = text(0),
        album = text(1),
        artist = text(2),
        genre = text(3),
        trackStatus = chunks[0].status,
    )
}

/** 1 play, 2 pause, 3 stop. */
fun playbackStatus(p: ByteArray): Int? {
    val type = p.getOrNull(1)?.toInt()?.and(0xFF) ?: return null
    if (type !in 1..3) return null
    // Byte 3 is playback status in both layouts: type 1 is five bytes with a
    // trailing call status; type 2/3 carry a function-change byte before it.
    if (p.size < 4) return null
    val status = p[3].toInt() and 0xFF
    return status.takeIf { it in 1..3 }
}
