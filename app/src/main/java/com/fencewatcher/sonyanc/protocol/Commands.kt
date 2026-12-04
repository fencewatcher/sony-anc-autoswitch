package com.fencewatcher.sonyanc.protocol

/**
 * Wire-level constants and payload builders.
 *
 * Everything here is either (a) verified against a live WH-1000XM6, (b) read
 * from the decompiled Sony app's serialisers, or (c) explicitly marked
 * unverified. The two tables share command bytes but have disjoint type-byte
 * enums, so every builder carries its table.
 */
object Commands {
    // ---- Connect / discovery (table-independent) ----
    const val CONNECT_GET_PROTOCOL_INFO = 0x00
    const val CONNECT_GET_SUPPORT_FUNCTION = 0x06

    // ---- Power (same bytes in both tables) ----
    const val POWER_GET_STATUS = 0x22
    const val POWER_SET_STATUS = 0x24
    const val POWER_GET_PARAM = 0x26
    const val POWER_SET_PARAM = 0x28
    const val POWER_TYPE_BATTERY = 0x00
    const val POWER_TYPE_POWER_OFF = 0x03
    const val POWER_TYPE_AUTO_POWER_OFF_WEARING = 0x05
    const val POWER_OFF_USER = 0x01

    // ---- Noise control / ambient (T1, subtype 0x19 on the XM6) ----
    const val NCASM_GET_PARAM = 0x66
    const val NCASM_SET_PARAM = 0x68
    const val NCASM_TYPE_XM6 = 0x19

    // XM6 answers type 1; type 2 is the variant with function change.
    const val PLAYBACK_TYPE_WITH_CALL_VOLUME = 0x01
    const val PLAYBACK_TYPE_WITH_CALL_VOLUME_AND_FUNCTION_CHANGE = 0x02
    const val PLAYBACK_TYPE = PLAYBACK_TYPE_WITH_CALL_VOLUME
    const val PLAYBACK_CONTROL_PAUSE = 0x01
    const val PLAYBACK_CONTROL_PLAY = 0x07

    // ---- Equalizer (T1) ----
    const val EQ_GET_PARAM = 0x56
    const val EQ_SET_PARAM = 0x58
    const val EQ_TYPE = 0x00
    const val EQ_BAND_COUNT = 10
    const val EQ_BAND_OFFSET = 6

    // ---- System (T1/T2; types are table-specific) ----
    const val SYSTEM_GET_STATUS = 0xF2
    const val SYSTEM_RET_STATUS = 0xF3
    const val SYSTEM_SET_STATUS = 0xF4
    const val SYSTEM_NTFY_STATUS = 0xF5
    const val SYSTEM_GET_PARAM = 0xF6
    const val SYSTEM_RET_PARAM = 0xF7
    const val SYSTEM_SET_PARAM = 0xF8
    const val SYSTEM_NTFY_PARAM = 0xF9
    const val SYSTEM_GET_EXT_PARAM = 0xFA
    const val SYSTEM_RET_EXT_PARAM = 0xFB
    const val SYSTEM_SET_EXT_PARAM = 0xFC
    const val SYSTEM_NTFY_EXT_PARAM = 0xFD

    const val SYSTEM_TYPE_PAUSE_BY_WEARING = 0x01
    const val SYSTEM_TYPE_ASSIGNABLE = 0x03
    const val SYSTEM_TYPE_VOICE_ASSISTANT = 0x04
    const val SYSTEM_TYPE_CALL = 0x08
    const val SYSTEM_TYPE_SPEAK_TO_CHAT = 0x0C
    const val SYSTEM_TYPE_QUICK_ACCESS = 0x0D
    const val SYSTEM_TYPE_HEAD_GESTURE = 0x10

    // ---- Common status (T1) ----
    const val COMMON_GET_STATUS = 0x12
    const val COMMON_RET_STATUS = 0x13
    const val COMMON_NTFY_STATUS = 0x15
    const val COMMON_TYPE_AUDIO_CODEC = 0x02
    const val COMMON_TYPE_UPSCALING = 0x03

    // ---- Audio (T1) ----
    const val AUDIO_GET_STATUS = 0xE2
    const val AUDIO_RET_STATUS = 0xE3
    const val AUDIO_GET_PARAM = 0xE6
    const val AUDIO_SET_PARAM = 0xE8
    const val AUDIO_TYPE_UPSCALING = 0x01
    const val AUDIO_TYPE_CONNECTION_MODE = 0x02
    const val AUDIO_TYPE_UPMIX_CINEMA = 0x04
    const val AUDIO_TYPE_LE_AUDIO = 0x05
    const val AUDIO_TYPE_BGM = 0x09

    const val PRIOR_SOUND_QUALITY = 0x00
    const val PRIOR_CONNECTION_QUALITY = 0x01

    // ---- Peripheral / multipoint (T2 only) ----
    const val PERI_GET_CAPABILITY = 0x30
    const val PERI_GET_STATUS = 0x32
    const val PERI_SET_STATUS = 0x34
    const val PERI_NTFY_STATUS = 0x35
    const val PERI_GET_PARAM = 0x36
    const val PERI_RET_PARAM = 0x37
    const val PERI_SET_PARAM = 0x38
    const val PERI_NTFY_PARAM = 0x39
    const val PERI_SET_EXT_PARAM = 0x3C
    const val PERI_NTFY_EXT_PARAM = 0x3D

    const val PERI_TYPE_DEVICE_MANAGEMENT = 0x00
    const val PERI_TYPE_SOURCE_SWITCH = 0x01
    const val PERI_TYPE_DEVICE_MANAGEMENT_COD = 0x02
    const val PERI_TYPE_MUSIC_HANDOVER = 0x03

    const val PERI_BT_MODE_NORMAL = 0x00
    const val PERI_BT_MODE_INQUIRY_SCAN = 0x01
    const val CONN_ACTION_DISCONNECT = 0x00
    const val CONN_ACTION_CONNECT = 0x01
    const val CONN_ACTION_UNPAIR = 0x02

    // ---- Wear status (T2 only) ----
    const val WEAR_TYPE = 0x00

    // ---- Voice guidance (T2 only; on T1 these bytes mean LE Audio) ----
    const val VOICE_GET_PARAM = 0x46
    const val VOICE_SET_PARAM = 0x48
    const val VOICE_TYPE_VOLUME = 0x20
    const val VOICE_MIN = -2
    const val VOICE_MAX = 2

    // ---- Quick Access wire values ----
    const val QA_NONE = 0x00
    const val QA_SPOTIFY = 0x01
    const val QA_ENDEL = 0x02
    const val QA_AMAZON_MUSIC = 0x03
    const val QA_XIAO = 0x04
    const val QA_QMSC_DIRECT = 0x07
    const val QA_YOUTUBE_MUSIC = 0x0C

    // ---- Power-off values ----
    const val AUTO_POWER_WHEN_TAKEN_OFF = 0x10
    const val AUTO_POWER_NEVER = 0x11

    /** EnableDisable is inverted for several features: 0x00 = enabled. */
    fun invertedEnable(on: Boolean): Byte = if (on) 0x00 else 0x01

    // ---- Builders ----

    fun protocolInfo() = req(byteArrayOf(CONNECT_GET_PROTOCOL_INFO.toByte(), 0x00))

    fun supportFunctions() = req(byteArrayOf(CONNECT_GET_SUPPORT_FUNCTION.toByte(), 0x00))

    fun battery() = req(byteArrayOf(POWER_GET_STATUS.toByte(), POWER_TYPE_BATTERY.toByte()))

    fun powerOff() = req(
        byteArrayOf(POWER_SET_STATUS.toByte(), POWER_TYPE_POWER_OFF.toByte(), POWER_OFF_USER.toByte()),
    )

    fun autoPowerGet() = req(
        byteArrayOf(POWER_GET_PARAM.toByte(), POWER_TYPE_AUTO_POWER_OFF_WEARING.toByte()),
    )

    fun autoPowerSet(value: Int) = req(
        byteArrayOf(
            POWER_SET_PARAM.toByte(),
            POWER_TYPE_AUTO_POWER_OFF_WEARING.toByte(),
            value.toByte(),
            0x00,
        ),
    )

    fun noiseGet() = req(byteArrayOf(NCASM_GET_PARAM.toByte(), NCASM_TYPE_XM6.toByte()))

    /**
     * The 9-byte noise-control payload. Layout, from the decompiled
     * `MODE_NC_ASM_DUAL_NC_MODE_SWITCH_AND_ASM_SEAMLESS_NA` serialiser:
     *
     * ```
     * 68 19 | valueChangeStatus | ncOnOff | mode(NC=0,ASM=1) |
     *       | ambientMode(0 normal,1 voice) | level | noiseAdaptive | naSensitivity
     * ```
     */
    fun noiseSet(
        mode: NoiseMode,
        ambientLevel: Int = 20,
        voicePassthrough: Boolean = false,
        autoAmbient: Boolean = false,
        adaptiveSensitivity: Int = 0,
    ): MdrRequest {
        val onOff = if (mode == NoiseMode.OFF) 0x00 else 0x01
        val modeByte = if (mode == NoiseMode.AMBIENT) 0x01 else 0x00
        return req(
            byteArrayOf(
                NCASM_SET_PARAM.toByte(), NCASM_TYPE_XM6.toByte(),
                0x01, onOff.toByte(), modeByte.toByte(),
                if (voicePassthrough) 0x01 else 0x00,
                ambientLevel.coerceIn(1, 20).toByte(),
                if (autoAmbient) 0x01 else 0x00,
                adaptiveSensitivity.coerceIn(0, 2).toByte(),
            ),
        )
    }

    fun eqGet() = req(byteArrayOf(EQ_GET_PARAM.toByte(), EQ_TYPE.toByte()))

    fun eqSetPreset(presetId: Int) = req(
        byteArrayOf(EQ_SET_PARAM.toByte(), EQ_TYPE.toByte(), presetId.toByte(), 0x00),
    )

    fun eqSetBands(profileId: Int, bands: IntArray): MdrRequest {
        val payload = ByteArray(4 + bands.size)
        payload[0] = EQ_SET_PARAM.toByte()
        payload[1] = EQ_TYPE.toByte()
        payload[2] = profileId.toByte()
        payload[3] = bands.size.toByte()
        bands.forEachIndexed { i, value ->
            payload[4 + i] = (value + EQ_BAND_OFFSET).coerceIn(0, 2 * EQ_BAND_OFFSET).toByte()
        }
        return req(payload)
    }

    fun speakToChatGet() = req(
        byteArrayOf(SYSTEM_GET_PARAM.toByte(), SYSTEM_TYPE_SPEAK_TO_CHAT.toByte()),
    )

    fun speakToChatSet(on: Boolean) = req(
        byteArrayOf(
            SYSTEM_SET_PARAM.toByte(), SYSTEM_TYPE_SPEAK_TO_CHAT.toByte(),
            invertedEnable(on), 0x01,
        ),
    )

    fun speakToChatConfigGet() = req(
        byteArrayOf(SYSTEM_GET_EXT_PARAM.toByte(), SYSTEM_TYPE_SPEAK_TO_CHAT.toByte()),
    )

    fun speakToChatConfigSet(sensitivity: Int, timeout: Int) = req(
        byteArrayOf(
            SYSTEM_SET_EXT_PARAM.toByte(), SYSTEM_TYPE_SPEAK_TO_CHAT.toByte(),
            sensitivity.toByte(), timeout.toByte(),
        ),
    )

    fun pauseWhenTakenOffGet() = req(
        byteArrayOf(SYSTEM_GET_PARAM.toByte(), SYSTEM_TYPE_PAUSE_BY_WEARING.toByte()),
    )

    fun pauseWhenTakenOffSet(on: Boolean) = req(
        byteArrayOf(
            SYSTEM_SET_PARAM.toByte(), SYSTEM_TYPE_PAUSE_BY_WEARING.toByte(),
            invertedEnable(on),
        ),
    )

    fun dseeGet() = req(
        byteArrayOf(AUDIO_GET_PARAM.toByte(), AUDIO_TYPE_UPSCALING.toByte()),
    )

    fun dseeSet(on: Boolean) = req(
        byteArrayOf(
            AUDIO_SET_PARAM.toByte(), AUDIO_TYPE_UPSCALING.toByte(),
            if (on) 0x01 else 0x00,
        ),
    )

    fun bgmGet() = req(
        byteArrayOf(AUDIO_GET_PARAM.toByte(), AUDIO_TYPE_BGM.toByte()),
    )

    fun bgmSet(on: Boolean, roomSize: Int = 0x04) = req(
        byteArrayOf(
            AUDIO_SET_PARAM.toByte(), AUDIO_TYPE_BGM.toByte(),
            invertedEnable(on), roomSize.toByte(),
        ),
    )

    fun upmixGet() = req(
        byteArrayOf(AUDIO_GET_PARAM.toByte(), AUDIO_TYPE_UPMIX_CINEMA.toByte()),
    )

    fun upmixSet(on: Boolean) = req(
        byteArrayOf(
            AUDIO_SET_PARAM.toByte(), AUDIO_TYPE_UPMIX_CINEMA.toByte(),
            invertedEnable(on),
        ),
    )

    fun connectionModeGet() = req(
        byteArrayOf(AUDIO_GET_PARAM.toByte(), AUDIO_TYPE_CONNECTION_MODE.toByte()),
    )

    fun connectionModeSet(soundQualityPriority: Boolean) = req(
        byteArrayOf(
            AUDIO_SET_PARAM.toByte(), AUDIO_TYPE_CONNECTION_MODE.toByte(),
            (if (soundQualityPriority) PRIOR_SOUND_QUALITY else PRIOR_CONNECTION_QUALITY).toByte(),
        ),
    )

    fun codecGet() = req(
        byteArrayOf(COMMON_GET_STATUS.toByte(), COMMON_TYPE_AUDIO_CODEC.toByte()),
    )

    fun upscalingStatusGet() = req(
        byteArrayOf(COMMON_GET_STATUS.toByte(), COMMON_TYPE_UPSCALING.toByte()),
    )

    fun leAudioGet() = req(
        byteArrayOf(AUDIO_GET_STATUS.toByte(), AUDIO_TYPE_LE_AUDIO.toByte()),
    )

    /** Unverified wire order; only offered behind the debug door. */
    fun leAudioSet(leAudio: Boolean) = req(
        byteArrayOf(
            AUDIO_SET_PARAM.toByte(), AUDIO_TYPE_LE_AUDIO.toByte(),
            invertedEnable(leAudio), invertedEnable(!leAudio),
        ),
    )

    fun wearGet() = req(
        byteArrayOf(SYSTEM_GET_STATUS.toByte(), WEAR_TYPE.toByte()),
        MdrTable.T2,
    )

    fun quickAccessEnabledGet() = req(
        byteArrayOf(SYSTEM_GET_STATUS.toByte(), SYSTEM_TYPE_QUICK_ACCESS.toByte()),
    )

    fun quickAccessFunctionsGet() = req(
        byteArrayOf(SYSTEM_GET_PARAM.toByte(), SYSTEM_TYPE_QUICK_ACCESS.toByte()),
    )

    fun quickAccessFunctionsSet(functions: IntArray) = req(
        ByteArray(3 + functions.size).apply {
            this[0] = SYSTEM_SET_PARAM.toByte()
            this[1] = SYSTEM_TYPE_QUICK_ACCESS.toByte()
            this[2] = functions.size.toByte()
            functions.forEachIndexed { i, value -> this[3 + i] = value.toByte() }
        },
    )

    // ---- Playback controller (T1) ----
    // The headset relays the active AVRCP source's names and playback state.

    fun playbackMetadataGet(type: Int = PLAYBACK_TYPE) =
        req(byteArrayOf(0xA6.toByte(), type.toByte()), alternateReplies = setOf(0xA9))

    fun playbackStatusGet(type: Int = PLAYBACK_TYPE) =
        req(byteArrayOf(0xA2.toByte(), type.toByte()), alternateReplies = setOf(0xA5))

    fun playbackControl(control: Int, type: Int = PLAYBACK_TYPE) =
        req(byteArrayOf(0xA4.toByte(), type.toByte(), 0x01, control.toByte()), alternateReplies = setOf(0xA5))

    fun voiceGuidanceGet() = req(
        byteArrayOf(VOICE_GET_PARAM.toByte(), VOICE_TYPE_VOLUME.toByte()),
        MdrTable.T2,
    )

    fun voiceGuidanceSet(value: Int) = req(
        byteArrayOf(
            VOICE_SET_PARAM.toByte(), VOICE_TYPE_VOLUME.toByte(),
            value.coerceIn(VOICE_MIN, VOICE_MAX).toByte(), 0x00,
        ),
        MdrTable.T2,
    )

    fun peripheralCapability() = req(
        byteArrayOf(PERI_GET_CAPABILITY.toByte(), PERI_TYPE_DEVICE_MANAGEMENT_COD.toByte()),
        MdrTable.T2,
    )

    fun deviceList() = req(
        byteArrayOf(PERI_GET_PARAM.toByte(), PERI_TYPE_DEVICE_MANAGEMENT_COD.toByte()),
        MdrTable.T2,
    )

    fun musicHandoverGet() = req(
        byteArrayOf(PERI_GET_PARAM.toByte(), PERI_TYPE_MUSIC_HANDOVER.toByte()),
        MdrTable.T2,
    )

    fun sourceSwitchGet() = req(
        byteArrayOf(PERI_GET_PARAM.toByte(), PERI_TYPE_SOURCE_SWITCH.toByte()),
        MdrTable.T2,
    )

    fun sourceSwitchSet(fixPlayback: Boolean) = req(
        byteArrayOf(
            PERI_SET_PARAM.toByte(), PERI_TYPE_SOURCE_SWITCH.toByte(),
            if (fixPlayback) 0x00 else 0x01,
        ),
        MdrTable.T2,
    )

    fun sourceSwitchTo(mac: String): MdrRequest? {
        val address = mac.trim().uppercase()
        if (address.length != 17) return null
        return req(
            byteArrayOf(PERI_SET_EXT_PARAM.toByte(), PERI_TYPE_SOURCE_SWITCH.toByte()) +
                address.encodeToByteArray(),
            MdrTable.T2,
        )
    }

    fun pairedDeviceAction(action: Int, mac: String): MdrRequest? {
        val address = mac.trim().uppercase()
        if (address.length != 17) return null
        return req(
            byteArrayOf(
                PERI_SET_EXT_PARAM.toByte(), PERI_TYPE_DEVICE_MANAGEMENT_COD.toByte(),
                action.toByte(),
            ) + address.encodeToByteArray(),
            MdrTable.T2,
        )
    }

    fun pairingModeGet() = req(
        byteArrayOf(PERI_GET_STATUS.toByte(), PERI_TYPE_DEVICE_MANAGEMENT_COD.toByte()),
        MdrTable.T2,
    )

    fun pairingModeSet(enter: Boolean) = req(
        byteArrayOf(
            PERI_SET_STATUS.toByte(), PERI_TYPE_DEVICE_MANAGEMENT_COD.toByte(),
            (if (enter) PERI_BT_MODE_INQUIRY_SCAN else PERI_BT_MODE_NORMAL).toByte(),
            0x01,
        ),
        MdrTable.T2,
    )

    private fun req(
        payload: ByteArray,
        table: MdrTable = MdrTable.T1,
        alternateReplies: Set<Int> = emptySet(),
    ) = MdrRequest(payload, table, alternateReplies = alternateReplies)
}
