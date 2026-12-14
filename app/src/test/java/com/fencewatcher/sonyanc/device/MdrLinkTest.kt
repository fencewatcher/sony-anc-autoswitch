package com.fencewatcher.sonyanc.device

import com.fencewatcher.sonyanc.protocol.Cmd
import com.fencewatcher.sonyanc.protocol.Frame
import com.fencewatcher.sonyanc.protocol.FrameDecoder
import com.fencewatcher.sonyanc.protocol.Table
import com.fencewatcher.sonyanc.protocol.Wire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A scripted headset on the far end of two in-memory pipes. */
private class FakeHeadset(
    /** Which received frames (0-based index) to ignore entirely: not ACKed, not answered. */
    private val dropFrames: Set<Int> = emptySet(),
    private val ack: Boolean = true,
    private val reply: (Frame) -> ByteArray? = { null },
) {
    private val toHeadset = LinkedBlockingQueue<Int>()
    private val toPhone = LinkedBlockingQueue<Int>()
    val received = ArrayList<Frame>()
    val acksFromPhone = ArrayList<Int>()
    @Volatile private var open = true
    private var count = 0

    val phoneIn = object : InputStream() {
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val first = toPhone.poll(5, TimeUnit.SECONDS) ?: return if (open) 0 else -1
            if (first < 0) return -1
            b[off] = first.toByte()
            var n = 1
            while (n < len) {
                val next = toPhone.poll() ?: break
                b[off + n++] = next.toByte()
            }
            return n
        }
    }
    val phoneOut = object : OutputStream() {
        override fun write(b: Int) { toHeadset.put(b and 0xFF) }
    }

    private val decoder = FrameDecoder(object : FrameDecoder.Sink {
        override fun onFrame(frame: Frame) {
            val index = count++
            received += frame
            if (index in dropFrames) return
            if (ack) send(Wire.encodeAck(frame.seq))
            reply(frame)?.let { send(Wire.encode(it, frame.table, 0)) }
        }

        override fun onAck(seq: Int) { synchronized(acksFromPhone) { acksFromPhone += seq } }
    })

    private val thread = Thread {
        while (open) {
            val v = toHeadset.poll(100, TimeUnit.MILLISECONDS) ?: continue
            decoder.feed(byteArrayOf(v.toByte()))
        }
    }.apply { isDaemon = true; start() }

    fun send(bytes: ByteArray) = bytes.forEach { toPhone.put(it.toInt() and 0xFF) }
    fun hangUp() { open = false; toPhone.put(-1) }
}

class MdrLinkTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After fun tearDown() = scope.cancel()

    private fun link(h: FakeHeadset) = MdrLink(h.phoneIn, h.phoneOut, scope, { h.hangUp() })

    private fun echo(table: Table = Table.T1): (Frame) -> ByteArray? = { f ->
        if (f.table == table) byteArrayOf((f.command + 1).toByte(), f.payload[1], 0x42) else null
    }

    @Test
    fun `request returns the matching reply and the sequence bit alternates from the ACKs`() = runBlocking {
        val h = FakeHeadset(reply = echo())
        val l = link(h)
        val r1 = l.request(Cmd.battery())
        val r2 = l.request(Cmd.noiseGet())
        val r3 = l.request(Cmd.battery())
        assertArrayEquals(byteArrayOf(0x23, 0x00, 0x42), r1)
        assertNotNull(r2); assertNotNull(r3)
        assertEquals(listOf(0, 1, 0), h.received.map { it.seq })
    }

    @Test
    fun `a lost frame is retransmitted with the same sequence bit`() = runBlocking {
        val h = FakeHeadset(dropFrames = setOf(0), reply = echo())
        val l = link(h)
        val r = l.request(Cmd.battery())
        assertNotNull(r)
        assertEquals(2, h.received.size)
        assertEquals(h.received[0].seq, h.received[1].seq)
        // and the next request carries the flipped bit
        l.request(Cmd.noiseGet())
        assertEquals(1 - h.received[1].seq, h.received[2].seq)
    }

    @Test
    fun `once ACKed, a request that gets no reply is never re-sent`() = runBlocking {
        val h = FakeHeadset(reply = { null })
        val l = link(h)
        assertNull(l.request(Cmd.battery(), attempts = 3))
        assertEquals(1, h.received.size)
    }

    @Test
    fun `a headset that never ACKs still works, toggling the bit locally`() = runBlocking {
        val h = FakeHeadset(ack = false, reply = echo())
        val l = link(h)
        assertNotNull(l.request(Cmd.battery()))
        assertNotNull(l.request(Cmd.noiseGet()))
        assertNotNull(l.request(Cmd.battery()))
        assertEquals(listOf(0, 1, 0), h.received.map { it.seq })
    }

    @Test
    fun `unsolicited frames are ACKed with the flipped bit and surfaced`() = runBlocking {
        val h = FakeHeadset()
        val l = link(h)
        val seen = scope.launch { }
        val got = scope.run {
            val d = kotlinx.coroutines.CompletableDeferred<Frame>()
            launch { d.complete(l.frames.first()) }
            kotlinx.coroutines.delay(50)
            h.send(Wire.encode(byteArrayOf(0x69, 0x19, 1, 1, 0, 0, 20, 0, 0), Table.T1, 1))
            withTimeout(2000) { d.await() }
        }
        seen.cancel()
        assertEquals(0x69, got.command)
        kotlinx.coroutines.delay(100)
        assertEquals(listOf(0), synchronized(h.acksFromPhone) { h.acksFromPhone.toList() })
    }

    @Test
    fun `a reply on the other table does not satisfy the request`() = runBlocking {
        // T2 requests are answered, T1 requests are not.
        val h = FakeHeadset(reply = { f -> if (f.table == Table.T2) byteArrayOf((f.command + 1).toByte(), 0, 0) else null })
        val l = link(h)
        // wear is a T2 request; answer arrives on T2 -> ok
        assertNotNull(l.request(Cmd.wearGet()))
        // battery is T1; the fake answers nothing on T1 -> null
        assertNull(l.request(Cmd.battery(), attempts = 1))
    }

    @Test
    fun `close ends the link and unblocks awaitClosed`() = runBlocking {
        val h = FakeHeadset()
        val l = link(h)
        l.close()
        withTimeout(3000) { l.awaitClosed() }
        assertTrue(!l.isOpen)
        assertNull(l.request(Cmd.battery()))
    }

    @Test
    fun `rapid chat edits preserve the other field without waiting for UI state`() = runBlocking {
        var config = byteArrayOf(0, 1)
        val h = FakeHeadset { f ->
            if (f.command == 0xFC) config = f.payload.copyOfRange(2, 4)
            byteArrayOf((f.command + 1).toByte(), 12) + config
        }
        val l = link(h)
        val edits = SoundEdits()
        launch { edits.chat(l, sensitivity = 2) }
        launch { edits.chat(l, timeout = 3) }.join()
        assertEquals(listOf(0xFA, 0xFC, 0xFA, 0xFC), h.received.map { it.command })
        assertArrayEquals(byteArrayOf(2, 3), config)
    }

    @Test
    fun `room edits preserve room on toggle and never guess an unknown size`() = runBlocking {
        val rooms = listOf(2, 1, 4, 4, 99).iterator()
        val h = FakeHeadset { f ->
            if (f.command == 0xE6) byteArrayOf(0xE7.toByte(), 9, 0, rooms.next().toByte())
            else byteArrayOf(0xE9.toByte()) + f.payload.copyOfRange(1, 4)
        }
        val l = link(h)
        val edits = SoundEdits()
        edits.bgm(l, false)
        edits.bgm(l, true, 0)
        edits.bgm(l, false)
        edits.bgm(l, true, 2)
        edits.bgm(l, false)
        val writes = h.received.filter { it.command == 0xE8 }
        assertEquals(3, writes.size)
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 9, 1, 2), writes[0].payload)
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 9, 0, 0), writes[1].payload)
        assertArrayEquals(byteArrayOf(0xE8.toByte(), 9, 1, 4), writes[2].payload)
    }

    @Test
    fun `invalid config never generates a SET`() = runBlocking {
        val h = FakeHeadset { byteArrayOf(0xFB.toByte(), 12, 4, 1) }
        SoundEdits().chat(link(h), timeout = 2)
        assertEquals(listOf(0xFA), h.received.map { it.command })
    }
}
