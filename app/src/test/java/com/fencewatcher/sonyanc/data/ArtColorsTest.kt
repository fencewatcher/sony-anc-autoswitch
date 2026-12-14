package com.fencewatcher.sonyanc.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtColorsTest {

    @Test
    fun `hsl round-trips through hue, saturation and lightness`() {
        val c = ArtColors.hsl(210f, 0.6f, 0.5f)
        assertEquals(210f, ArtColors.hueOf(c), 1.5f)
        assertEquals(0.6f, ArtColors.sat(c), 0.02f)
        assertEquals(0.5f, ArtColors.light(c), 0.01f)
    }

    @Test
    fun `look pulls a near-black or near-white cover into a usable range`() {
        val dark = ArtColors(0xFF050505.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt()).look()
        val white = ArtColors(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()).look()
        for (l in listOf(dark, white)) {
            assertTrue(ArtColors.light(l.accent) in 0.57f..0.75f)
            assertTrue(ArtColors.light(l.glowA) in 0.25f..0.41f)
            assertTrue(ArtColors.light(l.glowB) in 0.17f..0.31f)
        }
    }

    @Test
    fun `the same album always gets the same colours, different albums differ`() {
        assertEquals(ArtColors.fromSeed("Blonde"), ArtColors.fromSeed("blonde"))
        assertNotEquals(ArtColors.fromSeed("Blonde").accent, ArtColors.fromSeed("Kid A").accent)
    }
}
