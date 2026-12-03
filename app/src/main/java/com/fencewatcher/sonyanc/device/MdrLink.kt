package com.fencewatcher.sonyanc.device

import com.fencewatcher.sonyanc.protocol.MdrFrame
import com.fencewatcher.sonyanc.protocol.MdrFrameCodec
import com.fencewatcher.sonyanc.protocol.MdrRequest
import com.fencewatcher.sonyanc.protocol.MdrTable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.io.IOException
import android.bluetooth.BluetoothSocket

/**
 * One live MDR link.
 *
 * The protocol is strictly stop-and-wait: one payload out, its reply in, then
 * the next. [request] therefore serialises every command and waits for a frame
 * whose table and command match `reply = command + 1`. Incoming frames are
 * acknowledged immediately with the flipped sequence bit, because the headset
 * closes the channel when an ACK does not land.
 *
 * The sequence bit is shared by both tables. That is what the Sony app's own
 * sender does (one byte, passed for every data type inside one synchronized
 * method), and the alternating values seen across T1/T2 in captures are the
 * expected result, not a collision.
 */
class MdrLink(
    private val socket: BluetoothSocket,
    private val scope: CoroutineScope,
    private val onLog: (String) -> Unit = {},
) {
    private val input = socket.inputStream
    private val output = socket.outputStream
    private data class Pending(
        val table: MdrTable,
        val command: Int,
        val reply: CompletableDeferred<ByteArray>,
    )

    private val writeMutex = Mutex()
    private val commandMutex = Mutex()
    private val pendingLock = Any()
    private var pending: Pending? = null
    private var sequence = 0
    private var closed = false

    private val framesMutable = MutableSharedFlow<MdrFrame>(extraBufferCapacity = 128)
    val frames: SharedFlow<MdrFrame> = framesMutable.asSharedFlow()

    /** Completes when the read loop ends, for any reason. */
    private val closedSignal = CompletableDeferred<Unit>()

    suspend fun awaitClosed() = closedSignal.await()

    fun start() {
        scope.launch { readLoop() }
    }

    /** Send one request and return its reply payload, or null on timeout. */
    suspend fun request(request: MdrRequest, attempts: Int = 2): ByteArray? {
        commandMutex.withLock {
            repeat(attempts) { attempt ->
                val waiter = Pending(
                    table = request.table,
                    command = request.expectedReply,
                    reply = CompletableDeferred(),
                )
                synchronized(pendingLock) { pending = waiter }
                if (!writeFrame(request.payload, request.table)) {
                    synchronized(pendingLock) { pending = null }
                    return null
                }
                try {
                    return withTimeout(request.timeoutMs) { waiter.reply.await() }
                } catch (_: TimeoutCancellationException) {
                    onLog("no reply to ${MdrFrameCodec.hex(request.payload)} (${attempt + 1}/$attempts)")
                    synchronized(pendingLock) {
                        if (pending === waiter) pending = null
                    }
                }
            }
        }
        return null
    }

    /** Fire-and-forget payload; still consumes a sequence bit. */
    suspend fun send(payload: ByteArray, table: MdrTable): Boolean =
        writeFrame(payload, table)

    fun close() {
        closed = true
        runCatching { socket.close() }
    }

    private suspend fun writeFrame(payload: ByteArray, table: MdrTable): Boolean =
        writeMutex.withLock {
            if (closed) return false
            try {
                val seq = sequence
                output.write(MdrFrameCodec.encode(payload, table, seq))
                output.flush()
                sequence = (sequence xor 1) and 0x01
                onLog("→ [${table.name}] ${MdrFrameCodec.hex(payload)} seq=$seq")
                true
            } catch (e: IOException) {
                onLog("write failed: ${e.message}")
                false
            }
        }

    private suspend fun readLoop() {
        val decoder = MdrFrameCodec.Decoder()
        val buffer = ByteArray(1024)
        try {
            while (!closed) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                for (frame in decoder.feed(buffer.copyOfRange(0, read))) {
                    // ACK first: the device is waiting for it before it will accept
                    // another frame.
                    writeMutex.withLock {
                        runCatching {
                            output.write(MdrFrameCodec.encodeAck(frame.sequence))
                            output.flush()
                        }
                    }
                    onLog("← [${frame.table.name}] ${MdrFrameCodec.hex(frame.payload)}")
                    framesMutable.emit(frame)
                    synchronized(pendingLock) {
                        val waiter = pending
                        if (waiter != null &&
                            waiter.table == frame.table &&
                            waiter.command == frame.command
                        ) {
                            pending = null
                            waiter.reply.complete(frame.payload)
                        }
                    }
                }
            }
        } catch (e: IOException) {
            if (!closed) onLog("read failed: ${e.message}")
        } catch (_: Exception) {
            // A decoder or socket failure ends this link; the controller reconnects.
        } finally {
            closedSignal.complete(Unit)
        }
    }
}
