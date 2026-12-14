package com.fencewatcher.sonyanc.data

/** One A2DP codec configuration as Android's Bluetooth stack prints it. */
data class A2dpCodecConfig(
    val name: String,
    val type: Int,
    val sampleRates: List<Int>,
    val bitDepths: List<Int>,
    val channels: List<String>,
    val specific1: Long,
) {
    val sampleRate: Int? get() = sampleRates.singleOrNull()
    val bitDepth: Int? get() = bitDepths.singleOrNull()
    val channelMode: String? get() = channels.singleOrNull()

    /**
     * LDAC's quality mode lives in codecSpecific1. Settings stores it as
     * 1000 + mode (1000 = 990 kbps, 1001 = 660, 1002 = 330, 1003 = adaptive).
     * The native header uses 0-3 for the same modes, but a bare 0 also means
     * "not set", so only the 1000-based values are trusted.
     */
    val ldacMode: LdacMode? get() = if (name.equals("LDAC", true)) when (specific1) {
        1000L -> LdacMode.HIGH
        1001L -> LdacMode.MID
        1002L -> LdacMode.LOW
        1003L -> LdacMode.ADAPTIVE
        else -> null
    } else null
}

enum class LdacMode(val label: String, val kbps: Int?) {
    HIGH("990 kbps", 990), MID("660 kbps", 660), LOW("330 kbps", 330), ADAPTIVE("Adaptive · 330–990 kbps", null)
}

/** What the A2DP section of `dumpsys bluetooth_manager` says about one connected device. */
data class A2dpStatus(
    val device: String,
    val active: Boolean,
    val playing: Boolean?,
    val config: A2dpCodecConfig?,
    val selectable: List<A2dpCodecConfig>,
    /** The raw `mCodecConfig` line, kept so an unrecognised format can be reported. */
    val rawConfig: String?,
)

/**
 * Parser for the per-device block that A2dpStateMachine.dump() writes:
 *
 *     === A2dpStateMachine for AA:BB:… (Active) ===
 *      mIsPlaying: true
 *      mCodecConfig: {codecName:LDAC,mCodecType:4,mCodecPriority:…,mSampleRate:0x8(96000),…}
 *      mCodecsSelectableCapabilities:
 *        {codecName:SBC,…}
 *
 * The format comes from AOSP's source (BluetoothCodecConfig.toString), so it
 * can drift between Android versions; every failure is soft and returns null.
 */
object A2dpDump {

    private val header = Regex("""={3}\s*A2dpStateMachine for (\S+?)(\s*\(Active\))?\s*={3}""")

    fun parse(dump: String, preferAddress: String? = null): A2dpStatus? {
        val marks = header.findAll(dump).toList()
        if (marks.isEmpty()) return null
        val blocks = marks.mapIndexed { i, m ->
            val end = if (i + 1 < marks.size) marks[i + 1].range.first else dump.length
            Block(m.groupValues[1], m.groupValues[2].isNotBlank(), dump.substring(m.range.last + 1, end))
        }
        val connected = blocks.filter { it.text.contains("mConnectionState: Connected") }.ifEmpty { blocks }
        val pick = connected.firstOrNull { preferAddress != null && it.device.equals(preferAddress, ignoreCase = true) }
            ?: connected.firstOrNull { it.active }
            ?: connected.first()
        return pick.toStatus()
    }

    private class Block(val device: String, val active: Boolean, val text: String) {
        fun toStatus(): A2dpStatus {
            val lines = text.lines()
            val raw = lines.firstOrNull { it.trimStart().startsWith("mCodecConfig:") }?.substringAfter("mCodecConfig:")?.trim()
            val selectable = lines.dropWhile { !it.trimStart().startsWith("mCodecsSelectableCapabilities:") }.drop(1)
                .takeWhile { it.trimStart().startsWith("{") }
                .mapNotNull { parseConfig(it.trim()) }
            return A2dpStatus(
                device = device,
                active = active,
                playing = lines.firstOrNull { it.trimStart().startsWith("mIsPlaying:") }?.substringAfter(':')?.trim()?.toBooleanStrictOrNull(),
                config = raw?.let(::parseConfig),
                selectable = selectable,
                rawConfig = raw,
            )
        }
    }

    private val rateBits = listOf(0x1 to 44100, 0x2 to 48000, 0x4 to 88200, 0x8 to 96000, 0x10 to 176400, 0x20 to 192000)
    private val depthBits = listOf(0x1 to 16, 0x2 to 24, 0x4 to 32)
    private val channelBits = listOf(0x1 to "Mono", 0x2 to "Stereo")

    /** `{codecName:LDAC,mCodecType:4,…,mSampleRate:0x8(96000),mBitsPerSample:0x2(24),mChannelMode:0x2(STEREO),mCodecSpecific1:1003,…}` */
    fun parseConfig(text: String): A2dpCodecConfig? {
        fun field(key: String) = Regex("""$key:([^,}]+)""").find(text)?.groupValues?.get(1)?.trim()
        fun mask(key: String): Int? = Regex("""$key:0x([0-9a-fA-F]+)""").find(text)?.groupValues?.get(1)?.toIntOrNull(16)
        val name = field("codecName") ?: return null
        val rates = mask("mSampleRate") ?: return null
        val depths = mask("mBitsPerSample") ?: return null
        val chans = mask("mChannelMode") ?: return null
        return A2dpCodecConfig(
            name = name,
            type = field("mCodecType")?.toIntOrNull() ?: -1,
            sampleRates = rateBits.filter { rates and it.first != 0 }.map { it.second },
            bitDepths = depthBits.filter { depths and it.first != 0 }.map { it.second },
            channels = channelBits.filter { chans and it.first != 0 }.map { it.second },
            specific1 = field("mCodecSpecific1")?.toLongOrNull() ?: 0L,
        )
    }
}
