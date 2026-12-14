package com.fencewatcher.sonyanc.protocol

/**
 * Turns a raw frame into a [DeviceEvent], or null.
 *
 * Pure and table-aware (the tables share command bytes). Anything that does
 * not match a known shape yields null on purpose: a malformed or unsupported
 * frame must never become confident state on screen.
 */
object Decode {

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF

    fun frame(f: Frame): DeviceEvent? {
        val p = f.payload
        if (p.size < 2) return null
        return when (p.u(0)) {
            0x01 -> DeviceEvent.ProtocolInfo(p.size)
            0x23, 0x25 -> battery(p)?.let(DeviceEvent::BatteryReading)
            0x67, 0x69 -> noise(p)?.let(DeviceEvent::Noise)
            0x57, 0x59 -> eq(p)?.let(DeviceEvent::Equalizer)
            0x27, 0x29 -> if (p.u(1) == Cmd.TYPE_AUTO_POWER && p.size >= 3) DeviceEvent.AutoPower(p.u(2)) else null
            0xF7, 0xF9 -> if (f.table == Table.T1) systemParam(p) else null
            0xFB, 0xFD ->
                if (f.table == Table.T1 && p.u(1) == Cmd.TYPE_SPEAK_TO_CHAT && p.size == 4 &&
                    p.u(2) in 0..2 && p.u(3) in 0..3
                ) DeviceEvent.SpeakToChatConfig(p.u(2), p.u(3)) else null
            0xD3, 0xD5, 0xD7, 0xD9, 0xE3, 0xE5 ->
                if (f.table == Table.T1) Xm6.event(p) else null
            0xE7, 0xE9 -> when {
                f.table != Table.T1 -> null
                p.u(1) == Cmd.TYPE_LE_AUDIO -> Xm6.event(p)
                else -> audioParam(p)
            }
            0x13, 0x15 -> common(p)
            0xF3 ->
                if (f.table == Table.T2) wear(p)
                else if (p.u(1) == Cmd.TYPE_HEAD_GESTURE_SWITCH && p.size == 3) inverted(p)?.let(DeviceEvent::GestureAvailable)
                else if (p.u(1) == Cmd.TYPE_QUICK_ACCESS) inverted(p)?.let(DeviceEvent::QuickAccessEnabled)
                else null
            0xF5 -> when {
                // T2 wear notification, same layout as the F3 reply.
                f.table == Table.T2 && p.u(1) == Cmd.TYPE_WEAR -> wear(p)
                f.table != Table.T1 -> null
                p.u(1) == Cmd.TYPE_HEAD_GESTURE_SWITCH && p.size == 3 -> inverted(p)?.let(DeviceEvent::GestureAvailable)
                p.u(1) == Cmd.TYPE_HEAD_GESTURE -> DeviceEvent.WearHint
                p.u(1) == Cmd.TYPE_QUICK_ACCESS -> inverted(p)?.let(DeviceEvent::QuickAccessEnabled)
                else -> null
            }
            0x47, 0x49 -> if (f.table == Table.T2) voice(p) else null
            0x31 -> DeviceEvent.PeripheralSupported
            0x37, 0x39 -> peripheral(p)
            0x3D -> sourceSwitch(p)
            0x33, 0x35 -> pairing(p)
            0xA7, 0xA9 -> trackNames(p)?.let(DeviceEvent::Track)
            0xA3, 0xA5 -> playbackStatus(p)?.let(DeviceEvent::PlaybackStatus)
            else -> null
        }
    }

    // ---- Individual payloads (internal for tests) ----

    fun noise(p: ByteArray): NoiseState? {
        if (p.size < 9 || p.u(1) != Cmd.NC_TYPE_XM6) return null
        val mode = when {
            p.u(3) == 0 -> NoiseMode.OFF
            p.u(4) == 1 -> NoiseMode.AMBIENT
            p.u(4) == 0 -> NoiseMode.NC
            else -> return null
        }
        return NoiseState(
            mode = mode,
            ambientLevel = p.u(6).coerceIn(1, 20),
            voicePassthrough = p.u(5) == 1,
            adaptive = p.u(7) == 1,
            sensitivity = p.u(8).takeIf { it in 0..2 } ?: 0,
        )
    }

    /**
     * `23|25 00 level charging`. 0x25 is also a short peripheral notification
     * (`25 02 01`), so the subtype and the value ranges are all checked.
     */
    fun battery(p: ByteArray): Battery? {
        if (p.size < 4 || p.u(1) != Cmd.TYPE_BATTERY) return null
        val level = p.u(2)
        val charging = p.u(3)
        return if (level in 1..100 && charging in 0..3) Battery(level, charging) else null
    }

    fun eq(p: ByteArray): EqReading? {
        if (p.size < 3) return null
        val count = if (p.size >= 4) p.u(3) else 0
        val bands = if (count > 0 && p.size >= 4 + count) IntArray(count) { p.u(4 + it) - Cmd.EQ_OFFSET } else null
        return EqReading(p.u(2), bands)
    }

    /** Inverted flag: 0x00 = enabled. */
    private fun inverted(p: ByteArray, i: Int = 2): Boolean? =
        if (p.size <= i) null else when (p.u(i)) { 0 -> true; 1 -> false; else -> null }

    private fun plain(p: ByteArray, i: Int = 2): Boolean? =
        if (p.size <= i) null else when (p.u(i)) { 1 -> true; 0 -> false; else -> null }

    private fun wear(p: ByteArray): DeviceEvent? =
        if (p.size >= 3 && p.u(1) == Cmd.TYPE_WEAR) DeviceEvent.Wear(p.u(2)) else null

    private fun voice(p: ByteArray): DeviceEvent? {
        if (p.size < 3 || p.u(1) != Cmd.TYPE_VOICE_VOLUME) return null
        val v = p[2].toInt() // signed Int8: -1 must not read as 255
        return if (v in Cmd.VOICE_MIN..Cmd.VOICE_MAX) DeviceEvent.VoiceGuidance(v) else null
    }

    private fun systemParam(p: ByteArray): DeviceEvent? = when (p.u(1)) {
        Cmd.TYPE_HEAD_GESTURE_SWITCH -> if (p.size == 3) inverted(p)?.let(DeviceEvent::HeadGestures) else null
        Cmd.TYPE_PAUSE_ON_REMOVAL -> inverted(p)?.let(DeviceEvent::PauseOnRemoval)
        Cmd.TYPE_SPEAK_TO_CHAT -> inverted(p)?.let(DeviceEvent::SpeakToChat)
        Cmd.TYPE_QUICK_ACCESS -> quickAccess(p)
        else -> null
    }

    private fun quickAccess(p: ByteArray): DeviceEvent? {
        if (p.size < 3) return null
        val count = p.u(2)
        if (count > 8 || p.size < 3 + count) return null
        return DeviceEvent.QuickAccessFunctions(IntArray(count) { p.u(3 + it) })
    }

    private fun audioParam(p: ByteArray): DeviceEvent? = when (p.u(1)) {
        Cmd.TYPE_DSEE -> plain(p)?.let(DeviceEvent::Dsee)
        Cmd.TYPE_UPMIX -> inverted(p)?.let(DeviceEvent::Upmix)
        Cmd.TYPE_BGM -> inverted(p)?.let { on ->
            val room = if (p.size == 4) p.u(3) else null
            DeviceEvent.Bgm(on, room)
        }
        Cmd.TYPE_CONNECTION_MODE -> when (p.getOrNull(2)?.toInt()) {
            0 -> DeviceEvent.SoundQualityPriority(true)
            1 -> DeviceEvent.SoundQualityPriority(false)
            else -> null
        }
        else -> null
    }

    private fun common(p: ByteArray): DeviceEvent? = when {
        p.u(1) == Cmd.TYPE_CODEC && p.size >= 3 -> DeviceEvent.Codec(p.u(2))
        p.u(1) == Cmd.TYPE_UPSCALING_STATUS && p.size >= 4 -> DeviceEvent.Upscaling(p.u(2), p.u(3))
        else -> null
    }

    private fun pairing(p: ByteArray): DeviceEvent? {
        if (p.size < 4 || p.u(1) != Cmd.TYPE_DEVICES_COD) return null
        return DeviceEvent.PairingMode(p.u(3) == 1 && p.u(2) == Cmd.BT_INQUIRY_SCAN)
    }

    private fun peripheral(p: ByteArray): DeviceEvent? = when (p.u(1)) {
        Cmd.TYPE_DEVICES_COD, 0x00 -> sources(p)?.let(DeviceEvent::Sources)
        Cmd.TYPE_SOURCE_SWITCH -> if (p.size >= 3) DeviceEvent.PlaybackFixed(p.u(2) == 0) else null
        else -> null
    }

    private fun sourceSwitch(p: ByteArray): DeviceEvent? {
        if (p.size < 4 || p.u(1) != Cmd.TYPE_SOURCE_SWITCH) return null
        val mac = if (p.size >= 21) String(p, 3, 17, Charsets.US_ASCII) else ""
        return DeviceEvent.SourceSwitch(p.u(2) == 0, p.u(2), mac)
    }

    /**
     * `[cmd, subtype, count, entries…, playbackStatus]`. Entry: 17-byte ASCII
     * MAC, connected status, 3-byte class of device (subtype 0x02 only), name
     * length, UTF-8 name. The active source is the entry whose status equals
     * the trailing playbackStatus byte.
     */
    fun sources(p: ByteArray): List<Source>? {
        if (p.size < 4) return null
        val hasCod = p.u(1) == Cmd.TYPE_DEVICES_COD
        val count = p.u(2)
        if (count == 0) return emptyList()
        if (count > 15) return null
        val playback = p.u(p.size - 1)
        val out = ArrayList<Source>(count)
        var i = 3
        repeat(count) {
            if (i + 18 > p.size) return null
            val mac = String(p, i, 17, Charsets.US_ASCII)
            val status = p.u(i + 17)
            i += 18
            var cod = 0
            if (hasCod) {
                if (i + 3 > p.size) return null
                cod = (p.u(i) shl 16) or (p.u(i + 1) shl 8) or p.u(i + 2)
                i += 3
            }
            if (i >= p.size) return null
            val len = p.u(i++)
            if (i + len > p.size) return null
            val name = String(p, i, len, Charsets.UTF_8)
            i += len
            out += Source(mac, name.ifBlank { mac }, status, cod, status > 0 && status == playback)
        }
        return out
    }

    /** Four chunks — track, album, artist, genre — each `status, length, UTF-8`. */
    fun trackNames(p: ByteArray): TrackNames? {
        if (p.size < 4 || p.u(1) !in 1..3) return null
        val status = IntArray(4)
        val text = Array(4) { "" }
        var i = 2
        var n = 0
        while (i + 1 < p.size) {
            if (n == 4) return null
            val s = p.u(i)
            val len = p.u(i + 1)
            if (s > NAME_SETTLED || i + 2 + len > p.size) return null
            status[n] = s
            text[n] = if (s == NAME_SETTLED) String(p, i + 2, len, Charsets.UTF_8) else ""
            n++
            i += 2 + len
        }
        if (n != 4) return null
        return TrackNames(text[0], text[1], text[2], text[3], status[0])
    }

    /** Byte 3 is the playback status in every layout (1 play, 2 pause, 3 stop). */
    fun playbackStatus(p: ByteArray): Int? {
        if (p.size < 4 || p.u(1) !in 1..3) return null
        return p.u(3).takeIf { it in 1..3 }
    }
}
