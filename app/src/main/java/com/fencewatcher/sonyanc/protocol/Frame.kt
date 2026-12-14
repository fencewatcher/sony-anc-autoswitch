package com.fencewatcher.sonyanc.protocol

/** The two Sony MDR-v2 command tables. The frame type byte selects the table. */
enum class Table(val type: Int) {
    T1(0x0C),
    T2(0x0E),
    ;

    companion object {
        fun of(type: Int): Table? = when (type) {
            0x0C -> T1
            0x0E -> T2
            else -> null
        }
    }
}

/** A decoded application frame. ACKs are reported separately by [FrameDecoder]. */
class Frame(val table: Table, val seq: Int, val payload: ByteArray) {
    val command: Int get() = if (payload.isEmpty()) -1 else payload[0].toInt() and 0xFF
}

/**
 * MDR-v2 framing.
 *
 * ```
 * 3E | TYPE | SEQ | LEN(4, BE) | PAYLOAD | SUM | 3C
 * ```
 *
 * Everything between the delimiters is escaped (3E/3C/3D → 3D, byte & 0xEF) and
 * SUM is the 8-bit sum of TYPE..PAYLOAD. ACKs are TYPE 0x01 with an empty
 * payload and the sequence bit flipped from the frame they acknowledge.
 */
object Wire {
    const val SOF = 0x3E
    const val EOF = 0x3C
    const val ESC = 0x3D
    const val TYPE_ACK = 0x01

    /** No genuine MDR payload comes close; a longer length is line noise. */
    const val MAX_PAYLOAD = 2048

    fun encode(payload: ByteArray, table: Table, seq: Int): ByteArray =
        build(table.type, seq, payload)

    fun encodeAck(receivedSeq: Int): ByteArray = build(TYPE_ACK, receivedSeq xor 1, ByteArray(0))

    private fun build(type: Int, seq: Int, payload: ByteArray): ByteArray {
        val raw = ByteArray(7 + payload.size)
        raw[0] = type.toByte()
        raw[1] = (seq and 1).toByte()
        raw[2] = (payload.size ushr 24).toByte()
        raw[3] = (payload.size ushr 16).toByte()
        raw[4] = (payload.size ushr 8).toByte()
        raw[5] = payload.size.toByte()
        payload.copyInto(raw, 6)
        var sum = 0
        for (i in 0 until raw.size - 1) sum += raw[i].toInt() and 0xFF
        raw[raw.size - 1] = sum.toByte()

        var escapes = 0
        for (b in raw) if (needsEscape(b.toInt() and 0xFF)) escapes++
        val out = ByteArray(raw.size + escapes + 2)
        var o = 0
        out[o++] = SOF.toByte()
        for (b in raw) {
            val v = b.toInt() and 0xFF
            if (needsEscape(v)) {
                out[o++] = ESC.toByte()
                out[o++] = (v and 0xEF).toByte()
            } else {
                out[o++] = b
            }
        }
        out[o] = EOF.toByte()
        return out
    }

    private fun needsEscape(v: Int) = v == SOF || v == EOF || v == ESC

    fun hex(bytes: ByteArray, from: Int = 0, to: Int = bytes.size): String {
        val sb = StringBuilder((to - from) * 3)
        for (i in from until to) {
            if (i > from) sb.append(' ')
            val v = bytes[i].toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 15])
        }
        return sb.toString()
    }

    private val HEX = "0123456789abcdef".toCharArray()
}

/**
 * Incremental decoder: one byte at a time, no per-frame allocation beyond the
 * payload itself. A frame with a bad length or checksum is dropped and the
 * decoder resynchronises on the next SOF, so one corrupt byte never costs the
 * link.
 */
class FrameDecoder(private val sink: Sink) {

    interface Sink {
        fun onFrame(frame: Frame)
        fun onAck(seq: Int)
    }

    private val buf = ByteArray(Wire.MAX_PAYLOAD + 7)
    private var n = 0
    private var inFrame = false
    private var escaping = false

    fun feed(bytes: ByteArray, length: Int = bytes.size) {
        for (i in 0 until length) push(bytes[i].toInt() and 0xFF)
    }

    private fun push(v: Int) {
        if (!inFrame) {
            if (v == Wire.SOF) begin()
            return
        }
        when {
            escaping -> {
                escaping = false
                append(v or 0x10)
            }
            v == Wire.ESC -> escaping = true
            v == Wire.EOF -> {
                inFrame = false
                finish()
            }
            v == Wire.SOF -> begin()
            else -> append(v)
        }
    }

    private fun begin() {
        inFrame = true
        escaping = false
        n = 0
    }

    private fun append(v: Int) {
        if (n == buf.size) {
            inFrame = false // oversize: noise, wait for the next SOF
            return
        }
        buf[n++] = v.toByte()
    }

    private fun finish() {
        if (n < 7) return
        val length = ((buf[2].toInt() and 0xFF) shl 24) or ((buf[3].toInt() and 0xFF) shl 16) or
            ((buf[4].toInt() and 0xFF) shl 8) or (buf[5].toInt() and 0xFF)
        if (length < 0 || n != 7 + length) return
        var sum = 0
        for (i in 0 until n - 1) sum += buf[i].toInt() and 0xFF
        if ((sum and 0xFF) != (buf[n - 1].toInt() and 0xFF)) return
        val type = buf[0].toInt() and 0xFF
        val seq = buf[1].toInt() and 1
        if (type == Wire.TYPE_ACK) {
            sink.onAck(seq)
            return
        }
        val table = Table.of(type) ?: return
        sink.onFrame(Frame(table, seq, buf.copyOfRange(6, 6 + length)))
    }
}
