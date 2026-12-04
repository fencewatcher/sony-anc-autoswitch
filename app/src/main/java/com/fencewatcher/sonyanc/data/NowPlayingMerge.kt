package com.fencewatcher.sonyanc.data

import com.fencewatcher.sonyanc.protocol.HeadsetMetadata

/**
 * Chooses what the card should show.
 *
 * The headset is authoritative for names because it follows the active AVRCP
 * source, which may be a laptop with the phone silent. The phone media session
 * is only trusted for artwork/colour when its title matches the headset's.
 */
object NowPlayingMerge {
    private const val FALLBACK_COLOR = 0xFF2E323A.toInt()

    fun merge(
        phone: NowPlaying?,
        headset: HeadsetMetadata?,
        headsetStatus: Int?,
    ): NowPlaying? {
        val h = headset?.takeIf { it.trackSettled }
        if (h == null) return phone

        val matches = phone != null && phone.title.trim().equals(h.track.trim(), ignoreCase = true)
        val matchedPhone = if (matches) phone else null
        return NowPlaying(
            title = h.track,
            artist = h.artist.ifBlank { null },
            album = h.album.ifBlank { null },
            packageName = matchedPhone?.packageName,
            appLabel = matchedPhone?.appLabel,
            artwork = matchedPhone?.artwork,
            color = matchedPhone?.color ?: FALLBACK_COLOR,
            isPlaying = when (headsetStatus) {
                1 -> true
                2, 3 -> false
                else -> phone?.isPlaying ?: false
            },
        )
    }
}
