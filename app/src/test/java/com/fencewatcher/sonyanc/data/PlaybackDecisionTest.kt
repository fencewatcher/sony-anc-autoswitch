package com.fencewatcher.sonyanc.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackDecisionTest {
    private val spotify = "com.spotify.music"
    private val youtube = "com.google.android.youtube"
    private fun only(vararg p: String) = SourceFilter(SourceMode.ONLY, p.toSet())
    private fun except(vararg p: String) = SourceFilter(SourceMode.EXCEPT, p.toSet())

    @Test fun onlyCountsAllowedApps() {
        assertEquals(true, PlaybackDecision.playing(only(spotify), setOf(spotify), false))
        assertEquals(false, PlaybackDecision.playing(only(spotify), setOf(youtube), true))
        assertEquals(true, PlaybackDecision.playing(only(spotify), setOf(youtube, spotify), false))
    }

    @Test fun onlyIgnoresUnattributedAudio() {
        // A laptop on the headset, or an app with no media session, must not count for a whitelist.
        assertEquals(false, PlaybackDecision.playing(only(spotify), emptySet(), true))
    }

    @Test fun onlyWithNothingSelectedNeverPlays() {
        assertEquals(false, PlaybackDecision.playing(only(), setOf(spotify), true))
    }

    @Test fun exceptIgnoresBlockedApps() {
        assertEquals(false, PlaybackDecision.playing(except(youtube), setOf(youtube), true))
        assertEquals(true, PlaybackDecision.playing(except(youtube), setOf(youtube, spotify), true))
        assertEquals(true, PlaybackDecision.playing(except(youtube), setOf(spotify), false))
    }

    @Test fun exceptCountsUnattributedAudioOnlyWhenNoSessionPlays() {
        assertEquals(true, PlaybackDecision.playing(except(youtube), emptySet(), true))
        assertEquals(false, PlaybackDecision.playing(except(youtube), emptySet(), false))
    }

    @Test fun allowsByMode() {
        assertEquals(true, SourceFilter().allows("x"))
        assertEquals(true, only("x").allows("x"))
        assertEquals(false, only("x").allows("y"))
        assertEquals(false, except("x").allows("x"))
        assertEquals(true, except("x").allows("y"))
    }
}
