package com.fencewatcher.sonyanc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The sample text follows BluetoothCodecConfig.toString() and
 * A2dpStateMachine.dump() as read from AOSP. It is NOT a capture from a
 * device, so these tests pin the parser to the documented format only.
 */
class A2dpDumpTest {
    private val ldac = "{codecName:LDAC,mCodecType:4,mCodecPriority:1000001,mSampleRate:0x8(96000),mBitsPerSample:0x2(24),mChannelMode:0x2(STEREO),mCodecSpecific1:1003,mCodecSpecific2:0,mCodecSpecific3:0,mCodecSpecific4:0}"
    private val sbc = "{codecName:SBC,mCodecType:0,mCodecPriority:1001,mSampleRate:0x3(44100|48000),mBitsPerSample:0x1(16),mChannelMode:0x3(MONO|STEREO),mCodecSpecific1:0,mCodecSpecific2:0,mCodecSpecific3:0,mCodecSpecific4:0}"

    private fun block(addr: String, active: Boolean, connected: Boolean = true, cfg: String = ldac) = """
=== A2dpStateMachine for $addr${if (active) " (Active)" else ""} ===
 getConnectionPolicy: 100
 mConnectionState: ${if (connected) "Connected" else "Disconnected"}, mLastConnectionState: Connecting
 mIsPlaying: true
 getSupportsOptionalCodecs: 1, getOptionalCodecsEnabled: -1
 mCodecConfig: $cfg
 mCodecsSelectableCapabilities:
   $sbc
   $ldac
 StateMachine: x
""".trimStart()

    @Test fun parsesCurrentConfig() {
        val s = A2dpDump.parse("Profile: A2dpService\n  mActiveDevice: x\n" + block("AA:BB:CC:DD:EE:01", true))!!
        val c = s.config!!
        assertEquals("LDAC", c.name)
        assertEquals(96000, c.sampleRate)
        assertEquals(24, c.bitDepth)
        assertEquals("Stereo", c.channelMode)
        assertEquals(LdacMode.ADAPTIVE, c.ldacMode)
        assertEquals(true, s.playing)
        assertEquals(true, s.active)
    }

    @Test fun parsesSelectableCapabilityMasks() {
        val sel = A2dpDump.parse(block("AA:BB:CC:DD:EE:01", true))!!.selectable
        assertEquals(listOf("SBC", "LDAC"), sel.map { it.name })
        assertEquals(listOf(44100, 48000), sel[0].sampleRates)
        assertEquals(listOf("Mono", "Stereo"), sel[0].channels)
        assertNull(sel[0].sampleRate)
    }

    @Test fun ldacModesNeedTheThousandsBase() {
        fun mode(v: Int) = A2dpDump.parseConfig(ldac.replace("mCodecSpecific1:1003", "mCodecSpecific1:$v"))!!.ldacMode
        assertEquals(LdacMode.HIGH, mode(1000))
        assertEquals(LdacMode.MID, mode(1001))
        assertEquals(LdacMode.LOW, mode(1002))
        assertNull(mode(0))
        assertNull(A2dpDump.parseConfig(sbc)!!.ldacMode)
    }

    @Test fun prefersTheRequestedAddressThenTheActiveDevice() {
        val two = block("11:11:11:11:11:11", false, cfg = sbc) + block("22:22:22:22:22:22", true)
        assertEquals("22:22:22:22:22:22", A2dpDump.parse(two)!!.device)
        assertEquals("11:11:11:11:11:11", A2dpDump.parse(two, "11:11:11:11:11:11")!!.device)
        assertEquals("SBC", A2dpDump.parse(two, "11:11:11:11:11:11")!!.config!!.name)
    }

    @Test fun ignoresDisconnectedDevicesWhenAConnectedOneExists() {
        val two = block("11:11:11:11:11:11", true, connected = false) + block("22:22:22:22:22:22", false)
        assertEquals("22:22:22:22:22:22", A2dpDump.parse(two)!!.device)
    }

    @Test fun softFailures() {
        assertNull(A2dpDump.parse("Profile: A2dpService\n  mActiveDevice: null\n"))
        val odd = A2dpDump.parse(block("AA:BB:CC:DD:EE:01", true, cfg = "{something else}"))!!
        assertNull(odd.config)
        assertNotNull(odd.rawConfig)
        assertNull(A2dpDump.parseConfig("{codecName:LDAC}"))
    }
}
