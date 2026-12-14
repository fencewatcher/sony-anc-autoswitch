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
 * "Is audio playing" for rules, with no permission.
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
 */
class PlaybackWatcher(
    context: Context,
    private val scope: CoroutineScope,
    private val onChange: (playing: Boolean) -> Unit,
) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var settle: Job? = null
    private var reported: Boolean? = null
    private var registered = false

    private val callback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = evaluate()
    }

    fun start() {
        if (registered) return
        registered = true
        reported = null
        audio.registerAudioPlaybackCallback(callback, main)
        evaluate()
    }

    fun stop() {
        if (!registered) return
        registered = false
        audio.unregisterAudioPlaybackCallback(callback)
        settle?.cancel()
        reported = null
    }

    private fun evaluate() {
        settle?.cancel()
        settle = scope.launch {
            delay(DEBOUNCE_MS)
            val now = audio.isMusicActive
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
