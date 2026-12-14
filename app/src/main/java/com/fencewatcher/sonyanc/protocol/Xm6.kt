package com.fencewatcher.sonyanc.protocol

/** Slot numbers are device-specific. Only exact Sony enum titles are actionable. */
enum class PanelOption(val title: String) {
    TOUCH("TOUCH_PANEL_SETTING"),
    SIDETONE("SIDETONE_SETTING"),
}

data class PanelSwitch(val slot: Int, val available: Boolean? = null, val on: Boolean? = null)

enum class LinkPriority(val code: Int, val label: String) {
    QUALITY(0, "Sound quality"),
    STABLE(1, "Stable link"),
    LOW_LATENCY(2, "LE Audio"),
}

/** T1 only. Decoders also used directly on the response to a specific discovery GET. */
object Xm6 {
    const val DUAL_AUDIO = 0xE7
    val slots = 0xD1..0xD4
    private fun ByteArray.u(i: Int) = this[i].toInt() and 255

    // jn0.l: pairs of function ID and an extra byte, not a bitmap.
    fun functions(p: ByteArray): Set<Int> {
        if (p.size < 3 || p.u(0) != 7 || p.u(1) != 0 || p.size != 3 + 2 * p.u(2)) return emptySet()
        return (3 until p.size step 2).mapTo(mutableSetOf()) { p.u(it) }
    }

    fun option(p: ByteArray, slot: Int): PanelOption? {
        if (slot !in slots || p.size < 6 || p.u(0) != 0xD1 || p.u(1) != slot) return null
        if (p.u(2) != 0 || p.u(3) != 1) return null // Boolean, enum name
        val end = 5 + p.u(4)
        if (end >= p.size || end + 1 + p.u(end) != p.size) return null
        val title = p.decodeToString(5, end)
        return PanelOption.entries.firstOrNull { it.title == title }
    }

    // gn0.z: priority list followed by a separate list of LDAC exclusions.
    fun priorities(p: ByteArray): Set<LinkPriority> {
        if (p.size < 6 || p.u(0) != 0xE1 || p.u(1) != 5) return emptySet()
        val end = 3 + p.u(2)
        if (end !in 5..6 || end >= p.size || end + 1 + p.u(end) != p.size) return emptySet()
        val modes = mutableSetOf<LinkPriority>()
        for (i in 3 until end) {
            val mode = LinkPriority.entries.find { it.code == p.u(i) } ?: return emptySet()
            if (!modes.add(mode)) return emptySet()
        }
        return modes
    }

    fun event(p: ByteArray): DeviceEvent? {
        if (p.size < 3) return null
        val slot = p.u(1)
        val value = p.u(2)
        return when (p.u(0)) {
            0xD3, 0xD5 -> if (slot in slots && p.size == 3 && value <= 1)
                DeviceEvent.PanelStatus(slot, value == 0) else null
            0xD7, 0xD9 -> if (slot in slots && p.size == 4 && value == 0 && p.u(3) <= 1)
                DeviceEvent.PanelValue(slot, p.u(3) == 0) else null
            0xE3, 0xE5 -> if (slot == 5 && p.size == 4 && value <= 1 && p.u(3) <= 1)
                DeviceEvent.LinkAvailability(value == 0, p.u(3) == 0) else null
            0xE7, 0xE9 -> {
                if (slot != 5) return null
                val mode = LinkPriority.entries.find { it.code == value } ?: return null
                // SwitchingStream is a notification field, not the SET flag.
                if (p.u(0) == 0xE7 && p.size == 3) DeviceEvent.Priority(mode)
                else if (p.u(0) == 0xE9 && p.size == 4 && p.u(3) <= 2) DeviceEvent.Priority(mode)
                else null
            }
            else -> null
        }
    }
}
