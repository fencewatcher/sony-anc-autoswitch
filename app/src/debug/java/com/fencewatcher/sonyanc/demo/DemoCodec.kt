package com.fencewatcher.sonyanc.demo

import com.fencewatcher.sonyanc.data.A2dpCodecConfig
import com.fencewatcher.sonyanc.data.A2dpStatus
import com.fencewatcher.sonyanc.data.PhoneReadout

/** Canned phone-side readouts for the demo, shaped like what the Bluetooth stack reports. */
object DemoCodec {
    private val stereo = listOf("Stereo")
    private val sbc = A2dpCodecConfig("SBC", 0, listOf(44100, 48000), listOf(16), listOf("Mono", "Stereo"), 0)
    private val aac = A2dpCodecConfig("AAC", 1, listOf(44100, 48000), listOf(16), stereo, 0)
    private val ldac = A2dpCodecConfig("LDAC", 4, listOf(44100, 48000, 88200, 96000), listOf(16, 24, 32), stereo, 0)

    fun readout(codecId: Int): PhoneReadout {
        val active = when (codecId) {
            0x01 -> sbc.copy(sampleRates = listOf(48000))
            0x02 -> aac.copy(sampleRates = listOf(44100))
            else -> ldac.copy(sampleRates = listOf(96000), bitDepths = listOf(24), specific1 = 1003)
        }
        return PhoneReadout.Ok(A2dpStatus("AA:BB:CC:DD:EE:FF", true, true, active, listOf(sbc, aac, ldac), null))
    }
}
