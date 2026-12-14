package com.fencewatcher.sonyanc.data

import com.fencewatcher.sonyanc.protocol.TrackNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingMergeTest {

    private val COLORS = ArtColors(0xFF123456.toInt(), 0xFF223344.toInt(), 0xFF112233.toInt())

    private fun metadata(track: String, album: String = "LP", artist: String = "Me") =
        TrackNames(track, album, artist, "Pop", 2)

    private fun phone(title: String, packageName: String = "com.spotify.music") =
        NowPlaying(
            title = title,
            artist = "Phone Artist",
            album = "Phone Album",
            packageName = packageName,
            appLabel = "Spotify",
            artwork = null,
            colors = COLORS,
            isPlaying = true,
        )

    @Test
    fun `headset names win and phone art is kept only when titles match`() {
        val merged = NowPlayingMerge.merge(phone("Song"), metadata("Song"), 1)
        assertEquals("Song", merged?.title)
        assertEquals("Me", merged?.artist)
        assertEquals("Spotify", merged?.appLabel)
        assertEquals(COLORS, merged?.colors)
        assertTrue(merged?.isPlaying == true)

        val different = NowPlayingMerge.merge(phone("Other Song"), metadata("Song"), 2)
        assertEquals("Song", different?.title)
        assertNull(different?.appLabel)
        assertNull(different?.packageName)
        assertFalse(different?.isPlaying == true)
    }

    @Test
    fun `without settled headset names the phone session is used`() {
        val p = phone("Song")
        val empty = TrackNames("", "", "", "", 1)
        assertEquals(p, NowPlayingMerge.merge(p, empty, 1))
        assertEquals(p, NowPlayingMerge.merge(p, null, null))
    }

    @Test
    fun `avrcp placeholders are not shown`() {
        val placeholder = TrackNames("Not Provided", "Unavailable", "Unavailable", "Unavailable", 2)
        assertEquals(phone("Song"), NowPlayingMerge.merge(phone("Song"), placeholder, 1))
        assertNull(NowPlayingMerge.merge(null, placeholder, 1))
    }

    @Test
    fun `headset playback status controls the play glyph`() {
        val meta = metadata("Song")
        assertTrue(NowPlayingMerge.merge(null, meta, 1)?.isPlaying == true)
        assertFalse(NowPlayingMerge.merge(phone("Song"), meta, 3)?.isPlaying == true)
    }

    @Test
    fun `skip controls follow the source and phone capabilities`() {
        val local = phone("Song").copy(canNext = true)
        val same = requireNotNull(NowPlayingMerge.merge(local, metadata("Song"), 1))
        assertFalse(same.viaHeadset)
        assertFalse(same.canPrevious)
        assertTrue(same.canNext)
        val remote = requireNotNull(NowPlayingMerge.merge(local, metadata("Laptop"), 1))
        assertTrue(remote.viaHeadset && remote.canNext && remote.canPrevious)
    }
}
