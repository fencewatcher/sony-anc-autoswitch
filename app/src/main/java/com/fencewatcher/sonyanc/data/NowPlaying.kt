package com.fencewatcher.sonyanc.data

import android.graphics.Bitmap
import com.fencewatcher.sonyanc.protocol.Playback
import com.fencewatcher.sonyanc.protocol.TrackNames

/** What the card shows. Art, package and colours are phone-side; names may come from the headset. */
data class NowPlaying(
    val title: String,
    val artist: String?,
    val album: String?,
    val packageName: String?,
    val appLabel: String?,
    val artwork: Bitmap?,
    val colors: ArtColors,
    val isPlaying: Boolean,
    /** Playback control goes to the headset (the active source is not this phone). */
    val viaHeadset: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
)

data class NowPlayingState(val access: Boolean, val track: NowPlaying? = null)

/**
 * Chooses what the card should show. The headset is authoritative for names
 * because it follows the active AVRCP source, which may be a laptop with the
 * phone silent. Phone artwork/colour are used only when its title matches.
 */
object NowPlayingMerge {
    /** AVRCP placeholders are not track names. */
    private fun clean(v: String) =
        v.trim().takeUnless { it.equals("Not Provided", true) || it.equals("Unavailable", true) }.orEmpty()

    fun merge(phone: NowPlaying?, headset: TrackNames?, headsetStatus: Int?): NowPlaying? {
        val h = headset?.takeIf { it.settled && clean(it.track).isNotEmpty() } ?: return phone
        val title = clean(h.track)
        val album = clean(h.album).ifBlank { null }
        val match = phone?.takeIf { it.title.trim().equals(title, ignoreCase = true) }
        return NowPlaying(
            title = title,
            artist = clean(h.artist).ifBlank { null },
            album = album,
            packageName = match?.packageName,
            appLabel = match?.appLabel,
            artwork = match?.artwork,
            colors = match?.colors ?: ArtColors.fromSeed(album ?: title),
            isPlaying = when (headsetStatus) {
                Playback.PLAY -> true
                Playback.PAUSE, Playback.STOP -> false
                else -> phone?.isPlaying ?: false
            },
            viaHeadset = match == null,
            canPrevious = match?.canPrevious ?: true,
            canNext = match?.canNext ?: true,
        )
    }
}
