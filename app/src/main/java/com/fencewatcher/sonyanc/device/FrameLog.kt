package com.fencewatcher.sonyanc.device

import com.fencewatcher.sonyanc.protocol.Wire
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A fixed ring of the most recent frames. Recording stores raw bytes only;
 * text is built when the debug screen asks for it, and [version] is bumped
 * only while that screen is open, so an idle link costs the UI nothing.
 */
class FrameLog(private val capacity: Int = 400) {

    class Entry(val time: Long, val dir: Char, val table: String, val bytes: ByteArray, val note: String?)

    private val ring = arrayOfNulls<Entry>(capacity)
    private var head = 0
    private var size = 0
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    @Volatile var observed = false

    @Synchronized
    fun record(dir: Char, table: String, bytes: ByteArray, note: String? = null) {
        ring[head] = Entry(System.currentTimeMillis(), dir, table, bytes, note)
        head = (head + 1) % capacity
        if (size < capacity) size++
        if (observed) _version.value++
    }

    fun note(text: String) = record('·', "", ByteArray(0), text)

    @Synchronized
    fun snapshot(): List<Entry> = List(size) { ring[(head - size + it + capacity) % capacity]!! }

    @Synchronized
    fun clear() {
        ring.fill(null); head = 0; size = 0
        _version.value++
    }

    companion object {
        private val clock = ThreadLocal.withInitial { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }

        fun format(e: Entry): String {
            val t = clock.get()!!.format(Date(e.time))
            val body = e.note ?: "${e.dir} [${e.table}] ${Wire.hex(e.bytes)}"
            return "$t  $body"
        }
    }
}
