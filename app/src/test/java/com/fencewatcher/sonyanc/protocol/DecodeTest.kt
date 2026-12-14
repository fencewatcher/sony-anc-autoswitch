package com.fencewatcher.sonyanc.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wire fixtures. Frames captured from a real XM6 are marked; the rest follow Sony's serialisers. */
class DecodeTest {

    private fun hex(text: String): ByteArray =
        text.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    private fun decode(table: Table, payload: String) = Decode.frame(Frame(table, 0, hex(payload)))

    @Test
    fun `noise decodes the captured NC and off frames`() {
        val nc = Decode.noise(hex("69 19 01 01 00 00 14 00 00"))
        assertEquals(NoiseMode.NC, nc?.mode)
        assertEquals(20, nc?.ambientLevel)
        assertEquals(NoiseMode.OFF, Decode.noise(hex("69 19 00 00 01 00 14 00 00"))?.mode)
        val adaptive = Decode.noise(hex("69 19 01 01 01 01 0c 01 02"))
        assertEquals(true, adaptive?.adaptive)
        assertEquals(2, adaptive?.sensitivity)
        assertEquals(true, adaptive?.voicePassthrough)
    }

    @Test
    fun `noise setter matches the hardware-verified layout`() {
        assertArrayEquals(hex("68 19 01 01 00 00 14 00 00"), Cmd.noiseSet(NoiseState(NoiseMode.NC)).payload)
        assertArrayEquals(
            hex("68 19 01 01 01 01 0c 00 00"),
            Cmd.noiseSet(NoiseState(NoiseMode.AMBIENT, 12, voicePassthrough = true)).payload,
        )
        assertArrayEquals(
            hex("68 19 01 01 01 01 0c 01 02"),
            Cmd.noiseSet(NoiseState(NoiseMode.AMBIENT, 12, true, true, 2)).payload,
        )
        assertArrayEquals(hex("68 19 01 00 00 00 14 00 00"), Cmd.noiseSet(NoiseState(NoiseMode.OFF)).payload)
    }

    @Test
    fun `noise rejects another subtype and a short payload`() {
        assertNull(Decode.noise(hex("69 15 01 01 00 00 14 00 00")))
        assertNull(Decode.noise(hex("69 19 01 01 00")))
    }

    @Test
    fun `eq decodes both subtypes with the +6 offset`() {
        val flat = Decode.eq(hex("57 00 00 0a 06 06 06 06 06 06 06 06 06 06"))
        assertEquals(0x00, flat?.presetId)
        assertArrayEquals(IntArray(10), flat?.bands)
        val soft = Decode.eq(hex("57 04 33 0a 03 04 05 07 07 07 06 06 04 03"))
        assertEquals(0x33, soft?.presetId)
        assertArrayEquals(intArrayOf(-3, -2, -1, 1, 1, 1, 0, 0, -2, -3), soft?.bands)
    }

    @Test
    fun `eq band writes are clamped and offset`() {
        val p = Cmd.eqSetBands(0xA0, intArrayOf(-9, -6, 0, 6, 9, 0, 0, 0, 0, 0)).payload
        assertArrayEquals(hex("58 00 a0 0a 00 00 06 0c 0c 06 06 06 06 06"), p)
    }

    @Test
    fun `battery rejects the short peripheral notification that shares 0x25`() {
        assertNull(decode(Table.T2, "25 02 01"))
        assertEquals(DeviceEvent.BatteryReading(Battery(70, 0)), decode(Table.T1, "23 00 46 00"))
    }

    @Test
    fun `battery rejects other subtypes and impossible values`() {
        assertNull(decode(Table.T1, "23 09 46 00")) // left/right layout is not a single reading
        assertNull(decode(Table.T1, "23 00 00 00"))
        assertNull(decode(Table.T1, "23 00 65 00"))
        assertNull(decode(Table.T1, "23 00 46 07"))
    }

    @Test
    fun `wear is only decoded from table two, as a reply or a notification`() {
        assertEquals(DeviceEvent.Wear(4), decode(Table.T2, "f3 00 04"))
        assertEquals(DeviceEvent.Wear(0), decode(Table.T2, "f5 00 00"))
        assertNull(decode(Table.T1, "f3 00 04"))
    }

    @Test
    fun `head gesture asks for the authoritative wear state`() {
        assertEquals(DeviceEvent.WearHint, decode(Table.T1, "f5 10 01 01"))
    }

    @Test
    fun `voice guidance is signed, table two only, and accepts both reply forms`() {
        assertEquals(DeviceEvent.VoiceGuidance(-1), decode(Table.T2, "47 20 ff"))
        assertEquals(DeviceEvent.VoiceGuidance(2), decode(Table.T2, "49 20 02"))
        assertNull(decode(Table.T1, "47 20 ff"))
        assertNull(decode(Table.T2, "47 20 7f"))
    }

    @Test
    fun `system flags use inverted semantics`() {
        assertEquals(DeviceEvent.PauseOnRemoval(true), decode(Table.T1, "f7 01 00"))
        assertEquals(DeviceEvent.PauseOnRemoval(false), decode(Table.T1, "f7 01 01"))
        assertEquals(DeviceEvent.SpeakToChat(true), decode(Table.T1, "f9 0c 00"))
    }

    @Test
    fun `dsee is a plain flag, bgm and upmix are inverted`() {
        assertEquals(DeviceEvent.Dsee(true), decode(Table.T1, "e7 01 01"))
        assertEquals(DeviceEvent.Bgm(true, 4), decode(Table.T1, "e9 09 00 04"))
        assertEquals(DeviceEvent.Upmix(false), decode(Table.T1, "e7 04 01"))
        assertEquals(DeviceEvent.SoundQualityPriority(true), decode(Table.T1, "e7 02 00"))
    }

    @Test
    fun `codec and upscaling are told apart by the type byte`() {
        assertEquals(DeviceEvent.Codec(0x10), decode(Table.T1, "13 02 10"))
        assertEquals(DeviceEvent.Upscaling(2, 2), decode(Table.T1, "13 03 02 02"))
    }

    @Test
    fun `quick access enable and functions`() {
        assertEquals(DeviceEvent.QuickAccessEnabled(true), decode(Table.T1, "f3 0d 00"))
        val f = decode(Table.T1, "f7 0d 02 01 0c") as DeviceEvent.QuickAccessFunctions
        assertEquals(listOf(Cmd.QA_SPOTIFY, Cmd.QA_YOUTUBE_MUSIC), f.functions.toList())
    }

    @Test
    fun `source list marks the active playback source`() {
        val payload = hex("37 02 02") +
            "AA:BB:CC:DD:EE:FF".toByteArray() + byteArrayOf(0x01, 0, 0, 0, 5) + "Phone".toByteArray() +
            "11:22:33:44:55:66".toByteArray() + byteArrayOf(0x02, 0, 0, 0, 6) + "Laptop".toByteArray() +
            byteArrayOf(0x02)
        val list = Decode.sources(payload)!!
        assertEquals(2, list.size)
        assertTrue(list[0].isConnected)
        assertFalse(list[0].isActive)
        assertTrue(list[1].isActive)
        assertEquals("Laptop", list[1].name)
    }

    @Test
    fun `source list rejects a truncated entry`() {
        assertNull(Decode.sources(hex("37 02 01 41 41 41")))
    }

    @Test
    fun `playback fixed is the inverse of source switch enabled`() {
        assertEquals(DeviceEvent.PlaybackFixed(true), decode(Table.T2, "39 01 00 00"))
        assertEquals(Cmd.sourceSwitchSet(true).payload.last().toInt(), 0x00)
    }

    @Test
    fun `headset track names decode from RET and NTFY`() {
        val ret = "a7 02 02 04 53 6f 6e 67 02 02 4c 50 02 02 4d 65 02 03 50 6f 70"
        val n = (decode(Table.T1, ret) as DeviceEvent.Track).names
        assertEquals("Song", n.track); assertEquals("LP", n.album); assertEquals("Me", n.artist); assertEquals("Pop", n.genre)
        assertTrue(n.settled)

        val empty = (decode(Table.T1, "a9 02 01 04 53 6f 6e 67 01 00 01 00 01 00") as DeviceEvent.Track).names
        assertFalse(empty.settled)
    }

    @Test
    fun `xm6 type-1 metadata notification decodes (captured)`() {
        val p = "a9 01 02 0c 4e 6f 74 20 50 72 6f 76 69 64 65 64 " +
            "02 0b 55 6e 61 76 61 69 6c 61 62 6c 65 02 0b 55 6e 61 76 61 69 6c 61 62 6c 65 " +
            "02 0b 55 6e 61 76 61 69 6c 61 62 6c 65"
        val n = (decode(Table.T1, p) as DeviceEvent.Track).names
        assertEquals("Not Provided", n.track)
        assertEquals("Unavailable", n.album)
    }

    @Test
    fun `track names with a fifth chunk are rejected`() {
        assertNull(Decode.trackNames(hex("a7 01 01 00 01 00 01 00 01 00 01 00")))
    }

    @Test
    fun `playback status for type 1 (captured) and type 2`() {
        assertEquals(DeviceEvent.PlaybackStatus(1), decode(Table.T1, "a5 01 00 01 00"))
        assertEquals(DeviceEvent.PlaybackStatus(1), decode(Table.T1, "a3 02 01 01 00 01"))
        assertEquals(DeviceEvent.PlaybackStatus(2), decode(Table.T1, "a5 02 01 02 00 01"))
        assertNull(decode(Table.T1, "a5 01 00 09 00"))
    }

    @Test
    fun `request matching is reply = request + 1 plus declared alternates`() {
        val voice = Cmd.voiceSet(1)
        assertTrue(voice.accepts(0x49)); assertTrue(voice.accepts(0x47)); assertFalse(voice.accepts(0x4B))
        assertTrue(Cmd.trackGet().accepts(0xA7)); assertTrue(Cmd.trackGet().accepts(0xA9))
        assertTrue(Cmd.noiseSet(NoiseState(NoiseMode.NC)).accepts(0x69))
    }

    @Test
    fun `mac-addressed commands refuse a malformed address`() {
        assertNull(Cmd.switchTo("not a mac"))
        assertEquals(19, Cmd.switchTo("AA:BB:CC:DD:EE:FF")!!.payload.size)
    }

    @Test
    fun `gesture availability and preference are independent of wear hints`() {
        assertArrayEquals(hex("f2 0f"), Cmd.gestureStatus().payload)
        assertArrayEquals(hex("f6 0f"), Cmd.gestureGet().payload)
        assertArrayEquals(hex("f8 0f 00"), Cmd.gestureSet(true).payload)
        assertArrayEquals(hex("f8 0f 01"), Cmd.gestureSet(false).payload)
        assertEquals(DeviceEvent.GestureAvailable(true), decode(Table.T1, "f3 0f 00"))
        assertEquals(DeviceEvent.GestureAvailable(false), decode(Table.T1, "f5 0f 01"))
        assertEquals(DeviceEvent.HeadGestures(false), decode(Table.T1, "f7 0f 01"))
        assertEquals(DeviceEvent.HeadGestures(true), decode(Table.T1, "f9 0f 00"))
        assertEquals(DeviceEvent.WearHint, decode(Table.T1, "f5 10 00"))
        for (bad in listOf("f7 0f", "f9 0f 02", "f3 0f 00 01", "fb 0c 01", "fd 0c 01 04", "fb 0c ff 03")) {
            assertNull(decode(Table.T1, bad))
        }
        for (payload in listOf("f7 0f 00", "f5 0f 01", "fb 0c 00 01", "e7 09 00 02")) {
            assertNull(decode(Table.T2, payload))
        }
    }

    @Test
    fun `paired settings and track actions use table one wire values`() {
        assertArrayEquals(hex("fc 0c 02 03"), Cmd.speakToChatConfigSet(2, 3).payload)
        assertEquals(DeviceEvent.SpeakToChatConfig(2, 3), decode(Table.T1, "fd 0c 02 03"))
        assertEquals(DeviceEvent.Bgm(false, 0), decode(Table.T1, "e7 09 01 00"))
        assertArrayEquals(hex("a4 01 01 02"), Cmd.playbackControl(Cmd.TRACK_UP).payload)
        assertArrayEquals(hex("a4 01 01 03"), Cmd.playbackControl(Cmd.TRACK_DOWN).payload)
        val set = Cmd.gestureSet(true)
        assertFalse(set.matches(Frame(Table.T1, 0, hex("f9 0c 00"))))
        assertFalse(set.matches(Frame(Table.T2, 0, hex("f9 0f 00"))))
        assertTrue(set.matches(Frame(Table.T1, 0, hex("f9 0f 00"))))
    }

    @Test
    fun `disconnect clears compound settings and gesture state`() {
        val live = com.fencewatcher.sonyanc.device.HeadsetState()
            .reduce(DeviceEvent.SpeakToChatConfig(1, 3)).reduce(DeviceEvent.Bgm(true, 2))
            .reduce(DeviceEvent.GestureAvailable(true)).reduce(DeviceEvent.HeadGestures(false))
        assertEquals(2, live.bgmRoom)
        assertEquals(false, live.headGestures)
        val offline = live.withoutLinkReadouts()
        assertNull(offline.speakTimeout)
        assertNull(offline.speakSensitivity)
        assertNull(offline.bgmRoom)
        assertNull(offline.gestureAvailable)
        assertNull(offline.headGestures)
    }
}
