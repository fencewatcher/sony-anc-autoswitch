package com.fencewatcher.sonyanc.device

import com.fencewatcher.sonyanc.protocol.Frame
import com.fencewatcher.sonyanc.protocol.FrameDecoder
import com.fencewatcher.sonyanc.protocol.Request
import com.fencewatcher.sonyanc.protocol.Table
import com.fencewatcher.sonyanc.protocol.Wire
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * One live MDR link over any pair of streams.
 *
 * The protocol is stop-and-wait with a one-bit sequence number:
 *
 *  - Every frame we receive is ACKed at once, with the sequence bit flipped;
 *    the headset drops the channel when an ACK does not land.
 *  - Our next sequence bit is taken from the ACK the headset sends us
 *    (Gadgetbridge and libmdr do the same), so a lost frame cannot leave the
 *    two ends out of step. If the headset never ACKs, a reply is accepted as
 *    proof of delivery and the bit is toggled locally, which is what the
 *    previous implementation always did.
 *  - A request is retransmitted with the *same* sequence bit when nothing at
 *    all came back within [ACK_TIMEOUT_MS]. Once the headset has ACKed, the
 *    command is never re-sent: only the reply is awaited. That removes the
 *    duplicated SETs a blind retry used to cause.
 *
 * Requests are serialised by a fair mutex, so a user's tap waits at most for
 * the single request in flight, never for a whole refresh burst.
 */
class MdrLink(
    private val input: InputStream,
    private val output: OutputStream,
    scope: CoroutineScope,
    private val closeTransport: () -> Unit,
    private val log: FrameLog? = null,
) {
    private class Waiter(val request: Request) {
        /** Completed by an ACK or by the reply itself: the headset has the command. */
        val delivered = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<ByteArray>()
        @Volatile var acked = false
    }

    private val requestLock = Mutex()
    private val writeLock = Any()
    private val seqLock = Any()
    private var sendSeq = 0
    @Volatile private var waiter: Waiter? = null
    @Volatile private var closed = false

    private val _frames = MutableSharedFlow<Frame>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    /** Every application frame, requested or not, after it has been ACKed. */
    val frames: SharedFlow<Frame> = _frames.asSharedFlow()

    private val closedSignal = CompletableDeferred<Unit>()
    suspend fun awaitClosed() = closedSignal.await()
    val isOpen: Boolean get() = !closed

    private val decoder = FrameDecoder(object : FrameDecoder.Sink {
        override fun onFrame(frame: Frame) = handleFrame(frame)
        override fun onAck(seq: Int) = handleAck(seq)
    })

    init {
        scope.launch(Dispatchers.IO) { readLoop() }
    }

    /** Sends [request]; returns the matching reply payload, or null if none came. */
    suspend fun request(request: Request, attempts: Int = 2): ByteArray? = requestLock.withLock {
        repeat(attempts) { attempt ->
            if (closed) return null
            val w = Waiter(request)
            waiter = w
            try {
                val seq = synchronized(seqLock) { sendSeq }
                if (!write(Wire.encode(request.payload, request.table, seq), request.table, request.payload)) return null
                if (withTimeoutOrNull(ACK_TIMEOUT_MS) { w.delivered.await() } == null) {
                    log?.note("no ACK for ${Wire.hex(request.payload)} (${attempt + 1}/$attempts)")
                    return@repeat // retransmit with the same sequence bit
                }
                val reply = withTimeoutOrNull(request.timeoutMs) { w.reply.await() }
                if (reply == null) log?.note("no reply to ${Wire.hex(request.payload)}")
                return reply
            } finally {
                if (waiter === w) waiter = null
            }
        }
        null
    }

    /** Fire-and-forget (debug console). The ACK still advances the sequence bit. */
    fun send(payload: ByteArray, table: Table): Boolean {
        val seq = synchronized(seqLock) { sendSeq }
        return write(Wire.encode(payload, table, seq), table, payload)
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { closeTransport() }
    }

    private fun write(bytes: ByteArray, table: Table, payload: ByteArray): Boolean {
        if (closed) return false
        return try {
            synchronized(writeLock) {
                output.write(bytes)
                output.flush()
            }
            log?.record('→', table.name, payload)
            true
        } catch (e: IOException) {
            log?.note("write failed: ${e.message}")
            close()
            false
        }
    }

    private fun handleAck(seq: Int) {
        val w = waiter
        synchronized(seqLock) {
            // An ACK carries the bit of our *next* frame. Equal to ours means
            // it is stale or a duplicate.
            if (seq == sendSeq) return
            sendSeq = seq
        }
        if (w != null) {
            w.acked = true
            w.delivered.complete(Unit)
        }
    }

    private fun handleFrame(frame: Frame) {
        // ACK first: the headset will not send anything else until it lands.
        try {
            synchronized(writeLock) {
                output.write(Wire.encodeAck(frame.seq))
                output.flush()
            }
        } catch (_: IOException) {
            close()
        }
        log?.record('←', frame.table.name, frame.payload)
        _frames.tryEmit(frame)
        val w = waiter ?: return
        if (w.request.table == frame.table && w.request.accepts(frame.command) && w.reply.complete(frame.payload)) {
            if (!w.acked) synchronized(seqLock) { sendSeq = sendSeq xor 1 } // legacy: no ACK seen
            w.delivered.complete(Unit)
        }
    }

    private fun readLoop() {
        val buffer = ByteArray(1024)
        try {
            while (!closed) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) decoder.feed(buffer, n)
            }
        } catch (e: IOException) {
            if (!closed) log?.note("read failed: ${e.message}")
        } catch (_: Exception) {
            // A decoder or stream failure ends this link; the supervisor reconnects.
        } finally {
            closed = true
            runCatching { closeTransport() }
            closedSignal.complete(Unit)
        }
    }

    companion object {
        const val ACK_TIMEOUT_MS = 700L
    }
}
