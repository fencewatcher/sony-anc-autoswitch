package com.fencewatcher.sonyanc.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameEventsTest {

    private fun hex(text: String): ByteArray =
        text.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    private fun frame(table: MdrTable, payload: String) =
        MdrFrame(table, 0, hex(payload))

    @Test
    fun `noise notification becomes a noise event`() {
        val events = FrameEvents.decode(frame(MdrTable.T1, "69 19 01 01 00 00 14 00 00"))
        assertEquals(1, events.size)
        val noise = events[0] as DeviceEvent.Noise
        assertEquals(NoiseMode.NC, noise.state.mode)
        assertEquals(20, noise.state.ambientLevel)
        assertEquals(0, noise.state.adaptiveSensitivity)
    }

    @Test
    fun `short peripheral frame sharing 0x25 is not a battery event`() {
        val events = FrameEvents.decode(frame(MdrTable.T2, "25 02 01"))
        assertTrue(events.isEmpty())
    }

    @Test
    fun `battery and eq events use their own shapes`() {
        val battery = FrameEvents.decode(frame(MdrTable.T1, "23 00 46 00"))
        assertEquals(DeviceEvent.Battery(70, 0), battery.single())

        val eq = FrameEvents.decode(frame(MdrTable.T1, "57 04 33 0a 03 04 05 07 07 07 06 06 04 03"))
        val reading = (eq.single() as DeviceEvent.Equalizer).reading
        assertEquals(0x33, reading.presetId)
        assertEquals(10, reading.bands?.size)
    }

    @Test
    fun `wear is only decoded from table two`() {
        val t2 = FrameEvents.decode(frame(MdrTable.T2, "f3 00 04"))
        assertEquals(DeviceEvent.Wear(4), t2.single())

        val t1 = FrameEvents.decode(frame(MdrTable.T1, "f3 00 04"))
        assertTrue(t1.isEmpty())
    }

    @Test
    fun `head gesture asks for the authoritative wear state`() {
        val events = FrameEvents.decode(frame(MdrTable.T1, "f5 10 01 01"))
        assertEquals(listOf(DeviceEvent.WearHint), events)
    }

    @Test
    fun `voice guidance is a signed value and only on table two`() {
        assertEquals(
            DeviceEvent.VoiceGuidance(-1),
            FrameEvents.decode(frame(MdrTable.T2, "47 20 ff")).single(),
        )
        assertTrue(FrameEvents.decode(frame(MdrTable.T1, "47 20 ff")).isEmpty())
    }

    @Test
    fun `system flags use inverted semantics`() {
        val pauseOff = FrameEvents.decode(frame(MdrTable.T1, "f7 01 00"))
        assertEquals(DeviceEvent.PauseWhenTakenOff(true), pauseOff.single())

        val pauseOn = FrameEvents.decode(frame(MdrTable.T1, "f7 01 01"))
        assertEquals(DeviceEvent.PauseWhenTakenOff(false), pauseOn.single())
    }

    @Test
    fun `codec and upscaling are distinguished by type byte`() {
        assertEquals(
            DeviceEvent.Codec(0x10),
            FrameEvents.decode(frame(MdrTable.T1, "13 02 10")).single(),
        )
        assertEquals(
            DeviceEvent.Upscaling(2, 2),
            FrameEvents.decode(frame(MdrTable.T1, "13 03 02 02")).single(),
        )
    }

    @Test
    fun `quick access enable and functions`() {
        assertEquals(
            DeviceEvent.QuickAccessEnabled(true),
            FrameEvents.decode(frame(MdrTable.T1, "f3 0d 00")).single(),
        )
        val functions = FrameEvents.decode(frame(MdrTable.T1, "f7 0d 02 01 0c")).single()
            as DeviceEvent.QuickAccessFunctions
        assertEquals(listOf(1, 0x0C), functions.functions.toList())
    }

    @Test
    fun `headset playback metadata is decoded from ret and ntfy param`() {
        // A7 02 | status 2, len 4 "Song" | status 2, len 2 "LP" | status 2, len 2 "Me" | status 2, len 3 "Pop"
        val payload = "a7 02 02 04 53 6f 6e 67 02 02 4c 50 02 02 4d 65 02 03 50 6f 70"
        val event = FrameEvents.decode(frame(MdrTable.T1, payload)).single()
        val meta = (event as DeviceEvent.HeadsetTrack).metadata
        assertEquals("Song", meta.track)
        assertEquals("LP", meta.album)
        assertEquals("Me", meta.artist)
        assertEquals("Pop", meta.genre)
        assertTrue(meta.trackSettled)

        val notify = "a9 02 01 04 53 6f 6e 67 01 00 01 00 01 00"
        val empty = (FrameEvents.decode(frame(MdrTable.T1, notify)).single()
            as DeviceEvent.HeadsetTrack).metadata
        assertFalse(empty.trackSettled)
    }

    @Test
    fun `headset playback status is decoded for type 1 and type 2`() {
        // Capture from the XM6: A5 01 00 01 00 -> playing, five bytes.
        assertEquals(
            DeviceEvent.HeadsetPlayback(1),
            FrameEvents.decode(frame(MdrTable.T1, "a5 01 00 01 00")).single(),
        )
        assertEquals(
            DeviceEvent.HeadsetPlayback(1),
            FrameEvents.decode(frame(MdrTable.T1, "a3 02 01 01 00 01")).single(),
        )
        assertEquals(
            DeviceEvent.HeadsetPlayback(2),
            FrameEvents.decode(frame(MdrTable.T1, "a5 02 01 02 00 01")).single(),
        )
    }

    @Test
    fun `xm6 metadata notification type 1 decodes`() {
        val p = "a9 01 02 0c 4e 6f 74 20 50 72 6f 76 69 64 65 64 " +
            "02 0b 55 6e 61 76 61 69 6c 61 62 6c 65 " +
            "02 0b 55 6e 61 76 61 69 6c 61 62 6c 65 " +
            "02 0b 55 6e 61 76 61 69 6c 61 62 6c 65"
        val meta = (FrameEvents.decode(frame(MdrTable.T1, p)).single()
            as DeviceEvent.HeadsetTrack).metadata
        assertEquals("Not Provided", meta.track)
        assertEquals("Unavailable", meta.album)
        assertEquals("Unavailable", meta.artist)
        assertEquals("Unavailable", meta.genre)
    }

    @Test
    fun `source switch value is inverted into playback fixed`() {
        val fixed = FrameEvents.decode(frame(MdrTable.T2, "39 01 00 00")).single()
        assertEquals(DeviceEvent.PlaybackFixed(true), fixed)
    }
}
