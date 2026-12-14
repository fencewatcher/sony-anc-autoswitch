package com.fencewatcher.sonyanc.data

/**
 * Which apps count as "playback" for the Playback starts / stops triggers.
 * [ANY] is the old behaviour: any audio at all.
 */
enum class SourceMode(val id: String) {
    ANY("any"), ONLY("only"), EXCEPT("except");

    companion object {
        fun from(id: String?) = entries.firstOrNull { it.id == id } ?: ANY
    }
}

data class SourceFilter(val mode: SourceMode = SourceMode.ANY, val packages: Set<String> = emptySet()) {
    val active: Boolean get() = mode != SourceMode.ANY

    fun allows(pkg: String): Boolean = when (mode) {
        SourceMode.ANY -> true
        SourceMode.ONLY -> pkg in packages
        SourceMode.EXCEPT -> pkg !in packages
    }
}

/**
 * Pure decision, kept apart from Android so it can be tested.
 *
 * [sessionsPlaying] are the packages with a media session in the PLAYING state.
 * [otherAudio] is any audio the phone cannot attribute to an app: raw audio
 * activity, or the headset reporting playback from its active source.
 *
 * - ONLY: playing iff an allowed app has a playing session. Unattributable
 *   audio never counts, which is the point of a whitelist.
 * - EXCEPT: playing iff a non-blocked app is playing. Unattributable audio
 *   counts only when no session is playing at all (an app without a media
 *   session, or a laptop on the headset); while a blocked app is playing it is
 *   assumed to be the source of that audio.
 */
object PlaybackDecision {
    fun playing(filter: SourceFilter, sessionsPlaying: Set<String>, otherAudio: Boolean): Boolean = when (filter.mode) {
        SourceMode.ANY -> sessionsPlaying.isNotEmpty() || otherAudio
        SourceMode.ONLY -> sessionsPlaying.any(filter::allows)
        SourceMode.EXCEPT -> sessionsPlaying.any(filter::allows) || (sessionsPlaying.isEmpty() && otherAudio)
    }
}
