package com.fencewatcher.sonyanc.data

import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Is audio playing" for rules.
 *
 * Event-driven: the audio framework calls us when a player starts, pauses or
 * stops, and the state is committed only after it has held for [DEBOUNCE_MS].
 * (The previous implementation polled `isMusicActive` every 200 ms on the main
 * thread for as long as the service lived.)
 *
 * No state is reported straight away on [start]: right after a connect,
 * `isMusicActive` can read true while the route settles, and trusting that one
 * sample made a rule fire "playback started" and then undo itself. The first
 * state also goes through the debounce.
 *
 * With an app filter set ([SourceFilter]) the answer comes from per-app media
 * sessions instead (see [PlaybackDecision]). If notification access is missing
 * the filter cannot be honoured, so it falls back to counting all audio rather
 * than leaving the headset stuck in one mode; [filtering] says which is in force.
 */
class PlaybackWatcher(
    private val context: Context,
    private val scope: CoroutineScope,
    private val filter: () -> SourceFilter,
    /** Audio the phone cannot attribute to an app: the headset reporting playback from its active source. */
    private val headsetPlaying: () -> Boolean,
    private val onChange: (playing: Boolean) -> Unit,
) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var settle: Job? = null
    private var reported: Boolean? = null
    private var registered = false
    private var tracker: SessionTracker? = null

    /** True while per-app attribution is actually in force. */
    @Volatile var filtering = false
        private set

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = evaluate()
    }

    fun start() {
        if (registered) return
        registered = true
        reported = null
        audio.registerAudioPlaybackCallback(callback, main)
        reconfigure()
    }

    fun stop() {
        if (!registered) return
        registered = false
        audio.unregisterAudioPlaybackCallback(callback)
        tracker?.stop(); tracker = null
        filtering = false
        settle?.cancel()
        reported = null
    }

    /** The filter changed, or notification access may have changed. */
    fun reconfigure() {
        if (!registered) return
        if (filter().active) {
            val t = tracker ?: SessionTracker(context) { evaluate() }.also { tracker = it }
            filtering = t.start()
        } else {
            tracker?.stop(); tracker = null
            filtering = false
        }
        evaluate()
    }

    /** Something outside the audio framework changed (the headset's own playback status). */
    fun poke() = evaluate()

    private fun evaluate() {
        settle?.cancel()
        settle = scope.launch {
            delay(DEBOUNCE_MS)
            val raw = audio.isMusicActive
            val t = tracker
            val now = if (filtering && t != null) {
                PlaybackDecision.playing(filter(), t.playing, raw || headsetPlaying())
            } else raw
            if (now != reported) {
                reported = now
                onChange(now)
            }
        }
    }

    private companion object {
        const val DEBOUNCE_MS = 900L
    }
}
