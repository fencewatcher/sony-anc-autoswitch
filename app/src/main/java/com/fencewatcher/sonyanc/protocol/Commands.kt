package com.fencewatcher.sonyanc.protocol

/**
 * A stop-and-wait request: what to send, on which table, and which reply
 * completes it. Every MDR pair is `reply = request + 1` (SET commands are
 * answered by a NTFY under the next byte). The table is part of the match
 * because the tables share command bytes.
 */
class Request(
    val payload: ByteArray,
    val table: Table = Table.T1,
    val timeoutMs: Long = 1200L,
    private val alternates: Int = 0,
) {
    val command: Int get() = payload[0].toInt() and 0xFF
    private val expected: Int get() = (command + 1) and 0xFF

    fun accepts(command: Int) = command == expected || (alternates != 0 && command == alternates)

    // Distinct settings share reply opcodes. An unrelated notification still goes to the UI.
    fun matches(frame: Frame): Boolean {
        if (table != frame.table || !accepts(frame.command)) return false
        return when (command) {
            0xF2, 0xF6, 0xF8, 0xFA, 0xFC, 0xE0, 0xE2, 0xE6, 0xE8, 0xA4,
            0xD0, 0xD2, 0xD6, 0xD8 ->
                payload.size > 1 && frame.payload.getOrNull(1) == payload[1]
            else -> true
        }
    }

    init {
        require(payload.isNotEmpty())
    }
}

/**
 * Wire constants and request builders. Every byte here is either hardware
 * verified on a WH-1000XM6, taken from Sony's app, or marked unverified in
 * PROTOCOL.md. The XM6 noise-control subtype is 0x19, not 0x15/0x17.
 */
object Cmd {
    // Families
    private const val POWER_GET_STATUS = 0x22
    private const val POWER_SET_STATUS = 0x24
    private const val POWER_GET_PARAM = 0x26
    private const val POWER_SET_PARAM = 0x28
    private const val NC_GET = 0x66
    private const val NC_SET = 0x68
    private const val EQ_GET = 0x56
    private const val EQ_SET = 0x58
    private const val SYS_GET_STATUS = 0xF2
    private const val SYS_GET_PARAM = 0xF6
    private const val SYS_SET_PARAM = 0xF8
    private const val SYS_GET_EXT = 0xFA
    private const val SYS_SET_EXT = 0xFC
    private const val COMMON_GET_STATUS = 0x12
    private const val AUDIO_GET_STATUS = 0xE2
    private const val AUDIO_GET_PARAM = 0xE6
    private const val AUDIO_SET_PARAM = 0xE8
    private const val PERI_GET_CAPABILITY = 0x30
    private const val PERI_GET_STATUS = 0x32
    private const val PERI_SET_STATUS = 0x34
    private const val PERI_GET_PARAM = 0x36
    private const val PERI_SET_PARAM = 0x38
    private const val PERI_SET_EXT = 0x3C
    private const val VOICE_GET = 0x46
    private const val VOICE_SET = 0x48

    // Subtypes
    const val NC_TYPE_XM6 = 0x19
    const val TYPE_BATTERY = 0x00
    const val TYPE_POWER_OFF = 0x03
    const val TYPE_AUTO_POWER = 0x05
    const val TYPE_PAUSE_ON_REMOVAL = 0x01
    const val TYPE_SPEAK_TO_CHAT = 0x0C
    const val TYPE_QUICK_ACCESS = 0x0D
    const val TYPE_HEAD_GESTURE_SWITCH = 0x0F
    const val TYPE_HEAD_GESTURE = 0x10
    const val TYPE_WEAR = 0x00
    const val TYPE_CODEC = 0x02
    const val TYPE_UPSCALING_STATUS = 0x03
    const val TYPE_DSEE = 0x01
    const val TYPE_CONNECTION_MODE = 0x02
    const val TYPE_UPMIX = 0x04
    const val TYPE_LE_AUDIO = 0x05
    const val TYPE_BGM = 0x09
    const val TYPE_SOURCE_SWITCH = 0x01
    const val TYPE_DEVICES_COD = 0x02
    const val TYPE_MUSIC_HANDOVER = 0x03
    const val TYPE_VOICE_VOLUME = 0x20

    const val PLAYBACK_TYPE = 0x01
    const val PLAYBACK_PAUSE = 0x01
    const val TRACK_UP = 0x02
    const val TRACK_DOWN = 0x03
    const val PLAYBACK_PLAY = 0x07

    const val EQ_BANDS = 10
    const val EQ_OFFSET = 6

    const val AUTO_POWER_TAKEN_OFF = 0x10
    const val AUTO_POWER_NEVER = 0x11

    const val VOICE_MIN = -2
    const val VOICE_MAX = 2

    const val ACTION_DISCONNECT = 0x00
    const val ACTION_CONNECT = 0x01
    const val ACTION_UNPAIR = 0x02

    const val BT_NORMAL = 0x00
    const val BT_INQUIRY_SCAN = 0x01

    // Quick Access wire values
    const val QA_NONE = 0x00
    const val QA_SPOTIFY = 0x01
    const val QA_ENDEL = 0x02
    const val QA_AMAZON_MUSIC = 0x03
    const val QA_YOUTUBE_MUSIC = 0x0C

    /** Several features use an inverted flag: 0x00 means enabled. */
    private fun inv(on: Boolean) = if (on) 0x00 else 0x01
    private fun flag(on: Boolean) = if (on) 0x01 else 0x00

    private fun r(vararg b: Int, table: Table = Table.T1, alt: Int = 0) =
        Request(ByteArray(b.size) { b[it].toByte() }, table, alternates = alt)

    // ---- Connect ----
    fun protocolInfo() = r(0x00, 0x00)
    fun supportFunctions() = r(0x06, 0x00)

    fun panelCapability(slot: Int) = r(0xD0, slot, 1) // English
    fun panelStatus(slot: Int) = r(0xD2, slot)
    fun panelGet(slot: Int) = r(0xD6, slot)
    fun panelSet(slot: Int, on: Boolean): Request {
        require(slot in Xm6.slots)
        return r(0xD8, slot, 0, inv(on))
    }

    fun priorityCapability() = r(0xE0, TYPE_LE_AUDIO)
    fun priorityGet() = r(AUDIO_GET_PARAM, TYPE_LE_AUDIO)
    // connectionmode.h.j passes true to gn0.c1, which encodes ENABLE after PriorMode.
    fun prioritySet(mode: LinkPriority) = r(AUDIO_SET_PARAM, TYPE_LE_AUDIO, mode.code, 0)

    // ---- Power ----
    fun battery() = r(POWER_GET_STATUS, TYPE_BATTERY)
    fun powerOff() = r(POWER_SET_STATUS, TYPE_POWER_OFF, 0x01)
    fun autoPowerGet() = r(POWER_GET_PARAM, TYPE_AUTO_POWER)
    fun autoPowerSet(value: Int) = r(POWER_SET_PARAM, TYPE_AUTO_POWER, value, 0x00)

    // ---- Noise control ----
    fun noiseGet() = r(NC_GET, NC_TYPE_XM6)

    /**
     * `68 19 | 01 | on | asm | voice | level | adaptive | sensitivity`
     * (`MODE_NC_ASM_DUAL_NC_MODE_SWITCH_AND_ASM_SEAMLESS_NA`).
     */
    fun noiseSet(s: NoiseState) = r(
        NC_SET, NC_TYPE_XM6, 0x01,
        if (s.mode == NoiseMode.OFF) 0 else 1,
        if (s.mode == NoiseMode.AMBIENT) 1 else 0,
        flag(s.voicePassthrough),
        s.ambientLevel.coerceIn(1, 20),
        flag(s.adaptive),
        s.sensitivity.coerceIn(0, 2),
    )

    // ---- Equalizer ----
    fun eqGet() = r(EQ_GET, 0x00)
    fun eqSetPreset(id: Int) = r(EQ_SET, 0x00, id, 0x00)
    fun eqSetBands(profile: Int, bands: IntArray) = Request(
        ByteArray(4 + bands.size).also {
            it[0] = EQ_SET.toByte(); it[1] = 0; it[2] = profile.toByte(); it[3] = bands.size.toByte()
            bands.forEachIndexed { i, v -> it[4 + i] = (v + EQ_OFFSET).coerceIn(0, 2 * EQ_OFFSET).toByte() }
        },
    )

    // ---- System ----
    fun speakToChatGet() = r(SYS_GET_PARAM, TYPE_SPEAK_TO_CHAT)
    fun speakToChatSet(on: Boolean) = r(SYS_SET_PARAM, TYPE_SPEAK_TO_CHAT, inv(on), 0x01)
    fun speakToChatConfigGet() = r(SYS_GET_EXT, TYPE_SPEAK_TO_CHAT)
    fun speakToChatConfigSet(sensitivity: Int, timeout: Int): Request {
        require(sensitivity in 0..2 && timeout in 0..3)
        return r(SYS_SET_EXT, TYPE_SPEAK_TO_CHAT, sensitivity, timeout)
    }
    fun gestureStatus() = r(SYS_GET_STATUS, TYPE_HEAD_GESTURE_SWITCH)
    fun gestureGet() = r(SYS_GET_PARAM, TYPE_HEAD_GESTURE_SWITCH)
    fun gestureSet(on: Boolean) = r(SYS_SET_PARAM, TYPE_HEAD_GESTURE_SWITCH, inv(on))
    fun pauseOnRemovalGet() = r(SYS_GET_PARAM, TYPE_PAUSE_ON_REMOVAL)
    fun pauseOnRemovalSet(on: Boolean) = r(SYS_SET_PARAM, TYPE_PAUSE_ON_REMOVAL, inv(on))
    fun wearGet() = r(SYS_GET_STATUS, TYPE_WEAR, table = Table.T2)
    fun quickAccessEnabledGet() = r(SYS_GET_STATUS, TYPE_QUICK_ACCESS)
    fun quickAccessGet() = r(SYS_GET_PARAM, TYPE_QUICK_ACCESS)
    fun quickAccessSet(functions: IntArray) = Request(
        ByteArray(3 + functions.size).also {
            it[0] = SYS_SET_PARAM.toByte(); it[1] = TYPE_QUICK_ACCESS.toByte(); it[2] = functions.size.toByte()
            functions.forEachIndexed { i, v -> it[3 + i] = v.toByte() }
        },
    )

    // ---- Audio ----
    fun dseeGet() = r(AUDIO_GET_PARAM, TYPE_DSEE)
    fun dseeSet(on: Boolean) = r(AUDIO_SET_PARAM, TYPE_DSEE, flag(on))
    fun bgmGet() = r(AUDIO_GET_PARAM, TYPE_BGM)
    // Retain the old toggle payload only for units that actually report 04.
    fun legacyBgmToggle(on: Boolean) = r(AUDIO_SET_PARAM, TYPE_BGM, inv(on), 0x04)
    fun bgmSet(on: Boolean, room: Int): Request {
        require(room in 0..2)
        return r(AUDIO_SET_PARAM, TYPE_BGM, inv(on), room)
    }
    fun upmixGet() = r(AUDIO_GET_PARAM, TYPE_UPMIX)
    fun upmixSet(on: Boolean) = r(AUDIO_SET_PARAM, TYPE_UPMIX, inv(on))
    fun connectionModeGet() = r(AUDIO_GET_PARAM, TYPE_CONNECTION_MODE)
    fun connectionModeSet(soundQuality: Boolean) =
        r(AUDIO_SET_PARAM, TYPE_CONNECTION_MODE, if (soundQuality) 0x00 else 0x01)
    fun codecGet() = r(COMMON_GET_STATUS, TYPE_CODEC)
    fun upscalingGet() = r(COMMON_GET_STATUS, TYPE_UPSCALING_STATUS)
    fun leAudioGet() = r(AUDIO_GET_STATUS, TYPE_LE_AUDIO)

    // ---- Playback controller (relays the active AVRCP source) ----
    fun trackGet() = r(0xA6, PLAYBACK_TYPE, alt = 0xA9)
    fun playbackGet() = r(0xA2, PLAYBACK_TYPE, alt = 0xA5)
    fun playbackControl(control: Int) = r(0xA4, PLAYBACK_TYPE, 0x01, control, alt = 0xA5)

    // ---- Voice guidance (T2) ----
    fun voiceGet() = r(VOICE_GET, TYPE_VOICE_VOLUME, table = Table.T2)
    fun voiceSet(value: Int) =
        r(VOICE_SET, TYPE_VOICE_VOLUME, value.coerceIn(VOICE_MIN, VOICE_MAX), 0x00, table = Table.T2, alt = 0x47)

    // ---- Peripheral / multipoint (T2) ----
    fun peripheralCapability() = r(PERI_GET_CAPABILITY, TYPE_DEVICES_COD, table = Table.T2)
    fun deviceList() = r(PERI_GET_PARAM, TYPE_DEVICES_COD, table = Table.T2)
    fun musicHandoverGet() = r(PERI_GET_PARAM, TYPE_MUSIC_HANDOVER, table = Table.T2)
    fun sourceSwitchGet() = r(PERI_GET_PARAM, TYPE_SOURCE_SWITCH, table = Table.T2)

    /** The wire value is "source switch enabled": locking playback writes 0x00. */
    fun sourceSwitchSet(fixPlayback: Boolean) =
        r(PERI_SET_PARAM, TYPE_SOURCE_SWITCH, if (fixPlayback) 0x00 else 0x01, table = Table.T2)

    fun switchTo(mac: String): Request? = mac17(mac)?.let {
        Request(byteArrayOf(PERI_SET_EXT.toByte(), TYPE_SOURCE_SWITCH.toByte()) + it, Table.T2)
    }

    fun deviceAction(action: Int, mac: String): Request? = mac17(mac)?.let {
        Request(byteArrayOf(PERI_SET_EXT.toByte(), TYPE_DEVICES_COD.toByte(), action.toByte()) + it, Table.T2)
    }

    fun pairingModeGet() = r(PERI_GET_STATUS, TYPE_DEVICES_COD, table = Table.T2)
    fun pairingModeSet(enter: Boolean) = r(
        PERI_SET_STATUS, TYPE_DEVICES_COD,
        if (enter) BT_INQUIRY_SCAN else BT_NORMAL, 0x01, table = Table.T2,
    )

    private fun mac17(mac: String): ByteArray? =
        mac.trim().uppercase().takeIf { it.length == 17 }?.encodeToByteArray()
}
