package com.fencewatcher.sonyanc.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProtocolTest {

    private fun hex(text: String): ByteArray =
        text.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun `frame round-trips through escaping and checksum`() {
        val payload = byteArrayOf(0x3E, 0x3C, 0x3D, 0x00, 0x7F)
        val encoded = MdrFrameCodec.encode(payload, MdrTable.T1, 1)
        val decoded = MdrFrameCodec.Decoder().feed(encoded)
        assertEquals(1, decoded.size)
        assertEquals(MdrTable.T1, decoded[0].table)
        assertEquals(1, decoded[0].sequence)
        assertArrayEquals(payload, decoded[0].payload)
    }

    @Test
    fun `decoder splits back-to-back frames and resynchronises on noise`() {
        val a = MdrFrameCodec.encode(hex("22 00"), MdrTable.T1, 0)
        val b = MdrFrameCodec.encode(hex("f2 00"), MdrTable.T2, 1)
        val stream = byteArrayOf(0x01, 0x02) + a + b
        val decoded = MdrFrameCodec.Decoder().feed(stream)
        assertEquals(2, decoded.size)
        assertArrayEquals(hex("22 00"), decoded[0].payload)
        assertEquals(MdrTable.T2, decoded[1].table)
    }

    @Test
    fun `ack flips the incoming sequence bit`() {
        val ack = MdrFrameCodec.encodeAck(0)
        assertArrayEquals(hex("3e 01 01 00 00 00 00 02 3c"), ack)
    }

    @Test
    fun `noise control decodes the captured NC and off frames`() {
        val nc = Payloads.noise(hex("69 19 01 01 00 00 14 00 00"))
        assertEquals(NoiseMode.NC, nc?.mode)
        assertEquals(20, nc?.ambientLevel)

        val off = Payloads.noise(hex("69 19 00 00 01 00 14 00 00"))
        assertEquals(NoiseMode.OFF, off?.mode)
        assertEquals(20, off?.ambientLevel)

        val adaptive = Payloads.noise(hex("69 19 01 01 01 01 0c 01 02"))
        assertEquals(true, adaptive?.autoAmbient)
        assertEquals(2, adaptive?.adaptiveSensitivity)
    }

    @Test
    fun `noise setter matches the hardware-verified layout`() {
        val nc = Commands.noiseSet(NoiseMode.NC, 20, false, false).payload
        assertArrayEquals(hex("68 19 01 01 00 00 14 00 00"), nc)

        val ambient = Commands.noiseSet(NoiseMode.AMBIENT, 12, true, false).payload
        assertArrayEquals(hex("68 19 01 01 01 01 0c 00 00"), ambient)

        val adaptive = Commands.noiseSet(NoiseMode.AMBIENT, 12, true, true, 2).payload
        assertArrayEquals(hex("68 19 01 01 01 01 0c 01 02"), adaptive)

        val off = Commands.noiseSet(NoiseMode.OFF, 20, false, false).payload
        assertArrayEquals(hex("68 19 01 00 00 00 14 00 00"), off)
    }

    @Test
    fun `eq decoder reads the six-band flat reply`() {
        val eq = Payloads.eq(hex("57 00 00 0a 06 06 06 06 06 06 06 06 06 06"))
        assertEquals(0x00, eq?.presetId)
        assertArrayEquals(IntArray(10) { 0 }, eq?.bands)
    }

    @Test
    fun `eq decoder accepts the 0x04 subtype used by the preset write`() {
        val eq = Payloads.eq(hex("57 04 33 0a 03 04 05 07 07 07 06 06 04 03"))
        assertEquals(0x33, eq?.presetId)
        assertArrayEquals(intArrayOf(-3, -2, -1, 1, 1, 1, 0, 0, -2, -3), eq?.bands)
    }

    @Test
    fun `battery rejects a short peripheral notification that shares command 0x25`() {
        assertNull(Payloads.battery(hex("25 02 01")))
        assertEquals(70, Payloads.battery(hex("23 00 46 00"))?.percent)
    }

    @Test
    fun `voice guidance is signed`() {
        assertEquals(-1, Payloads.voiceGuidance(hex("47 20 ff")))
        assertEquals(2, Payloads.voiceGuidance(hex("47 20 02")))
    }

    @Test
    fun `device list marks the active playback source`() {
        val macA = "AA:BB:CC:DD:EE:FF"
        val macB = "11:22:33:44:55:66"
        val nameA = "Phone".toByteArray()
        val nameB = "Laptop".toByteArray()
        val payload = mutableListOf<Byte>()
        payload += hex("37 02 02").toList()
        payload += macA.toByteArray().toList()
        payload += listOf(0x01, 0x00, 0x00, 0x00, nameA.size.toByte())
        payload += nameA.toList()
        payload += macB.toByteArray().toList()
        payload += listOf(0x02, 0x00, 0x00, 0x00, nameB.size.toByte())
        payload += nameB.toList()
        payload += 0x02

        val devices = Payloads.deviceList(payload.toByteArray())
        assertEquals(2, devices?.size)
        assertTrue(devices!![0].isConnected)
        assertTrue(devices[1].isActive)
        assertEquals("Laptop", devices[1].name)
    }

    @Test
    fun `quick access parses the whole array`() {
        assertArrayEquals(
            intArrayOf(Commands.QA_SPOTIFY, Commands.QA_YOUTUBE_MUSIC),
            Payloads.quickAccess(hex("f7 0d 02 01 0c")),
        )
    }
}
