package com.fencewatcher.sonyanc.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTest {

    private fun hex(text: String): ByteArray =
        text.trim().split(Regex("\\s+")).map { it.toInt(16).toByte() }.toByteArray()

    private class Collector : FrameDecoder.Sink {
        val frames = ArrayList<Frame>()
        val acks = ArrayList<Int>()
        override fun onFrame(frame: Frame) { frames += frame }
        override fun onAck(seq: Int) { acks += seq }
    }

    private fun decode(vararg chunks: ByteArray): Collector {
        val c = Collector()
        val d = FrameDecoder(c)
        chunks.forEach { d.feed(it) }
        return c
    }

    @Test
    fun `frame round-trips through escaping and checksum`() {
        val payload = byteArrayOf(0x3E, 0x3C, 0x3D, 0x00, 0x7F)
        val c = decode(Wire.encode(payload, Table.T1, 1))
        assertEquals(1, c.frames.size)
        assertEquals(Table.T1, c.frames[0].table)
        assertEquals(1, c.frames[0].seq)
        assertArrayEquals(payload, c.frames[0].payload)
    }

    @Test
    fun `escapes delimiters on the wire`() {
        val bytes = Wire.encode(byteArrayOf(0x3E), Table.T1, 0)
        // 3E | 0C 00 00 00 00 01 | 3D 2E | checksum | 3C
        assertEquals(0x3E, bytes.first().toInt())
        assertEquals(0x3C, bytes.last().toInt())
        assertTrue(bytes.drop(1).dropLast(1).none { it.toInt() == 0x3E || it.toInt() == 0x3C })
    }

    @Test
    fun `decoder splits back-to-back frames and resynchronises on noise`() {
        val a = Wire.encode(hex("22 00"), Table.T1, 0)
        val b = Wire.encode(hex("f2 00"), Table.T2, 1)
        val c = decode(byteArrayOf(0x01, 0x02) + a + b)
        assertEquals(2, c.frames.size)
        assertArrayEquals(hex("22 00"), c.frames[0].payload)
        assertEquals(Table.T2, c.frames[1].table)
    }

    @Test
    fun `a frame split across reads is reassembled`() {
        val f = Wire.encode(hex("67 19 01 01 00 00 14 00 00"), Table.T1, 0)
        val c = decode(f.copyOfRange(0, 5), f.copyOfRange(5, f.size))
        assertEquals(1, c.frames.size)
    }

    @Test
    fun `ack flips the incoming sequence bit and is reported separately`() {
        assertArrayEquals(hex("3e 01 01 00 00 00 00 02 3c"), Wire.encodeAck(0))
        assertArrayEquals(hex("3e 01 00 00 00 00 00 01 3c"), Wire.encodeAck(1))
        val c = decode(Wire.encodeAck(0))
        assertEquals(listOf(1), c.acks)
        assertTrue(c.frames.isEmpty())
    }

    @Test
    fun `bad checksum is dropped and the next frame still decodes`() {
        val good = Wire.encode(hex("22 00"), Table.T1, 0)
        val bad = good.copyOf().also { it[it.size - 2] = (it[it.size - 2] + 1).toByte() }
        val c = decode(bad + good)
        assertEquals(1, c.frames.size)
    }

    @Test
    fun `an absurd length cannot grow the buffer or wedge the decoder`() {
        val junk = byteArrayOf(0x3E, 0x0C, 0x00, 0x7F, 0x7F, 0x7F, 0x7F) + ByteArray(5000) { 0x11 }
        val good = Wire.encode(hex("22 00"), Table.T1, 0)
        val c = decode(junk + good)
        assertEquals(1, c.frames.size)
    }

    @Test
    fun `unknown frame types are ignored`() {
        val raw = byteArrayOf(0x3E, 0x7A, 0x00, 0x00, 0x00, 0x00, 0x00, 0x7A, 0x3C)
        assertTrue(decode(raw).frames.isEmpty())
    }
}
