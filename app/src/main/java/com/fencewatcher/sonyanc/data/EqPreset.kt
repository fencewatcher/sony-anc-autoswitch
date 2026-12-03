package com.fencewatcher.sonyanc.data

/** EQ presets exposed by the XM6, from the decompiled app and the hardware capture. */
enum class EqPreset(val id: Int, val label: String) {
    OFF(0x00, "Off"),
    HEAVY(0x30, "Heavy"),
    CLEAR(0x31, "Clear"),
    HARD(0x32, "Hard"),
    SOFT(0x33, "Soft"),
    CUSTOM(0xA0, "Custom"),
    USER1(0xA1, "User 1"),
    USER2(0xA2, "User 2"),
    USER3(0xA3, "User 3"),
    USER4(0xA4, "User 4"),
    USER5(0xA5, "User 5"),
    ;

    companion object {
        fun fromId(id: Int): EqPreset? = entries.firstOrNull { it.id == id }

        fun label(id: Int): String =
            fromId(id)?.label ?: "Unknown (0x%02x)".format(id)

        /** Only the Custom and User slots hold a writable curve. */
        fun isEditable(id: Int): Boolean = id >= CUSTOM.id
    }
}
