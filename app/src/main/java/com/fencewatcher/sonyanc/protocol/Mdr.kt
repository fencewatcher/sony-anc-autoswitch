package com.fencewatcher.sonyanc.protocol

import java.io.ByteArrayOutputStream

/** The two Sony MDR-v2 command tables. The frame type byte selects the table. */
enum class MdrTable(val frameType: Int) {
    T1(0x0C),
    T2(0x0E),
    ;

    companion object {
        fun fromFrameType(value: Int): MdrTable? =
            entries.firstOrNull { it.frameType == value }
    }
}

/** One decoded MDR frame. ACK frames are consumed by the link and never surfaced. */
data class MdrFrame(
    val table: MdrTable,
    val sequence: Int,
    val payload: ByteArray,
) {
    val command: Int get() = payload.firstOrNull()?.toInt()?.and(0xFF) ?: -1
}

/** A stop-and-wait request: what to send, on which table, and what answers it. */
data class MdrRequest(
    val payload: ByteArray,
    val table: MdrTable,
    val timeoutMs: Long = 900L,
    /** Replies that are functionally equivalent to `reply = request + 1`. */
    val alternateReplies: Set<Int> = emptySet(),
) {
    val command: Int get() = payload[0].toInt() and 0xFF

    /**
     * Every MDR request/reply pair is `reply = request + 1`, including SET
     * commands whose acknowledgement is a NTFY. Matching the table as well is
     * deliberate: the tables share command bytes, so a notification on the other
     * table must not satisfy a pending request.
     */
    val expectedReply: Int get() = (command + 1) and 0xFF

    fun accepts(command: Int): Boolean =
        command == expectedReply || command in alternateReplies

    init {
        require(payload.isNotEmpty()) { "An MDR payload cannot be empty" }
    }
}

/**
 * MDR-v2 framing.
 *
 * ```
 * SOF(0x3E) | TYPE | SEQ | LEN(4, big-endian) | PAYLOAD | CHECKSUM | EOF(0x3C)
 * ```
 *
 * The body and checksum are escaped: a literal SOF, EOF or ESC inside them is
 * written as ESC followed by the byte with bit 4 cleared. The checksum is the
 * sum of all body bytes modulo 256.
 */
object MdrFrameCodec {
    private const val SOF = 0x3E
    private const val EOF = 0x3C
    private const val ESC = 0x3D

    fun encode(payload: ByteArray, table: MdrTable, sequence: Int): ByteArray {
        val body = ByteArrayOutputStream(payload.size + 6).apply {
            write(table.frameType)
            write(sequence and 0x01)
            write((payload.size ushr 24) and 0xFF)
            write((payload.size ushr 16) and 0xFF)
            write((payload.size ushr 8) and 0xFF)
            write(payload.size and 0xFF)
            write(payload)
        }.toByteArray()
        val checksum = body.sumOf { it.toInt() and 0xFF } and 0xFF
        return byteArrayOf(SOF.toByte()) + escape(body + checksum.toByte()) + byteArrayOf(EOF.toByte())
    }

    /** ACK: TYPE=0x01, empty payload, the sequence bit flipped from the incoming frame. */
    fun encodeAck(incomingSequence: Int): ByteArray {
        val sequence = (incomingSequence xor 1) and 0x01
        val body = byteArrayOf(0x01, sequence.toByte(), 0, 0, 0, 0)
        val checksum = (0x01 + sequence) and 0xFF
        return byteArrayOf(SOF.toByte()) +
            escape(body + checksum.toByte()) +
            byteArrayOf(EOF.toByte())
    }

    private fun escape(data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(data.size * 2)
        for (b in data) {
            when (val v = b.toInt() and 0xFF) {
                SOF -> { out.write(ESC); out.write(0x2E) }
                EOF -> { out.write(ESC); out.write(0x2C) }
                ESC -> { out.write(ESC); out.write(0x2D) }
                else -> out.write(v)
            }
        }
        return out.toByteArray()
    }

    /**
     * Incremental decoder. It validates the length and checksum, resynchronises
     * on an unexpected SOF and ignores malformed frames instead of letting one
     * bad byte close the link.
     */
    class Decoder {
        private val body = ByteArrayOutputStream()
        private var inFrame = false
        private var escaping = false

        fun feed(bytes: ByteArray): List<MdrFrame> {
            val frames = ArrayList<MdrFrame>()
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                if (!inFrame) {
                    if (v == SOF) {
                        inFrame = true
                        escaping = false
                        body.reset()
                    }
                    continue
                }
                when {
                    escaping -> {
                        body.write((v + 0x10) and 0xFF)
                        escaping = false
                    }
                    v == ESC -> escaping = true
                    v == EOF -> {
                        inFrame = false
                        parse(body.toByteArray())?.let(frames::add)
                    }
                    v == SOF -> {
                        escaping = false
                        body.reset()
                    }
                    else -> body.write(v)
                }
            }
            return frames
        }

        private fun parse(raw: ByteArray): MdrFrame? {
            if (raw.size < 7) return null
            val length = ((raw[2].toInt() and 0xFF) shl 24) or
                ((raw[3].toInt() and 0xFF) shl 16) or
                ((raw[4].toInt() and 0xFF) shl 8) or
                (raw[5].toInt() and 0xFF)
            if (raw.size != 6 + length + 1) return null
            val checksum = raw.last().toInt() and 0xFF
            val sum = raw.dropLast(1).sumOf { it.toInt() and 0xFF } and 0xFF
            if (sum != checksum) return null
            val dataType = raw[0].toInt() and 0xFF
            // ACK frames are handled by the link; they are not application frames.
            if (dataType == 0x01) return null
            val table = MdrTable.fromFrameType(dataType) ?: return null
            return MdrFrame(
                table = table,
                sequence = raw[1].toInt() and 0x01,
                payload = raw.copyOfRange(6, 6 + length),
            )
        }
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02x".format(it) }
}
