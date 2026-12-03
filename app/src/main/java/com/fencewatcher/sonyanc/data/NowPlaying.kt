package com.fencewatcher.sonyanc.data

import android.graphics.Bitmap

/** What the media session says is playing right now. */
data class NowPlaying(
    val title: String,
    val artist: String?,
    val album: String?,
    val packageName: String?,
    val appLabel: String?,
    val artwork: Bitmap?,
    /** A colour sampled from the artwork, ARGB. */
    val color: Int,
    val isPlaying: Boolean,
)

data class NowPlayingState(
    val access: Boolean,
    val track: NowPlaying? = null,
)
