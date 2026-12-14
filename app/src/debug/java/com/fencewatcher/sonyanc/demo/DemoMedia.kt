package com.fencewatcher.sonyanc.demo

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import com.fencewatcher.sonyanc.data.ArtColors
import com.fencewatcher.sonyanc.data.NowPlaying
import com.fencewatcher.sonyanc.data.NowPlayingState
import com.fencewatcher.sonyanc.data.from
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Three generated covers with very different palettes, to check the colour following. */
class DemoMedia {
    private class Spec(val title: String, val artist: String, val album: String, val c1: Int, val c2: Int, val dot: Int, val pkg: String, val app: String)

    private val specs = listOf(
        Spec("Golden Hour Static", "Marlow Vale", "Low Sun", 0xFFE8553D.toInt(), 0xFFF2A541.toInt(), 0xFF2B1B3D.toInt(), "com.spotify.music", "Spotify"),
        Spec("Undertow", "Nine Lanterns", "Salt & Glass", 0xFF0F4C5C.toInt(), 0xFF36B5C9.toInt(), 0xFFE36414.toInt(), "com.google.android.youtube", "YouTube"),
        Spec("Velvet Hours", "Ida Korsgaard", "After the Rain", 0xFF3A1C71.toInt(), 0xFFD76D77.toInt(), 0xFFFFAF7B.toInt(), "com.spotify.music", "Spotify"),
    )

    private val _state = MutableStateFlow(NowPlayingState(access = true, track = build(0)))
    val state: StateFlow<NowPlayingState> = _state

    fun transport(step: Int) {
        val track = _state.value.track ?: return
        val index = specs.indexOfFirst { it.title == track.title }
        if (step == 0) _state.value = _state.value.copy(track = track.copy(isPlaying = !track.isPlaying))
        else select((index + step + specs.size) % specs.size)
    }

    fun select(i: Int) {
        _state.value = if (i < 0) NowPlayingState(access = true, track = null) else NowPlayingState(access = true, track = build(i % specs.size))
    }

    private fun build(i: Int): NowPlaying {
        val s = specs[i]
        val bmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 400f, 400f, s.c1, s.c2, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 400f, 400f, p)
        p.shader = null
        p.color = s.dot
        c.drawCircle(280f, 150f, 80f, p)
        p.color = (s.dot and 0x00FFFFFF) or (0x66 shl 24)
        c.drawCircle(120f, 300f, 120f, p)
        return NowPlaying(
            title = s.title, artist = s.artist, album = s.album, packageName = s.pkg, appLabel = s.app,
            artwork = bmp, colors = ArtColors.from(bmp) ?: ArtColors.Idle, isPlaying = true, canPrevious = true, canNext = true,
        )
    }
}
