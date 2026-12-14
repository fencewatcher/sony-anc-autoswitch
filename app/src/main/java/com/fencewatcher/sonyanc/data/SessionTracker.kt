package com.fencewatcher.sonyanc.data

import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper

/**
 * Which apps currently have a media session in the PLAYING state.
 *
 * This is the only way to attribute audio to an app without privileged APIs
 * (`AudioPlaybackConfiguration` does not expose the owning package to normal
 * apps). It needs notification-listener access, and it only sees apps that
 * publish a media session. It is event-driven: a session list listener plus a
 * callback per controller, nothing polls.
 */
class SessionTracker(private val context: Context, private val onChange: () -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private val prefs = Prefs(context)
    private val component = MediaNotificationListener.component(context)
    private val controllers = LinkedHashMap<MediaSession.Token, MediaController>()
    private var manager: MediaSessionManager? = null

    @Volatile var playing: Set<String> = emptySet()
        private set

    var running = false
        private set

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { sync(it.orEmpty()) }
    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = recompute()
        override fun onSessionDestroyed() = refresh()
    }

    /** Returns false when access is missing, in which case nothing is tracked. */
    fun start(): Boolean {
        if (running) return true
        if (!MediaNotificationListener.hasAccess(context)) return false
        val m = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return false
        return try {
            m.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            manager = m
            running = true
            refresh()
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controllers.values.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers.clear()
        playing = emptySet()
    }

    private fun refresh() {
        val list = try {
            manager?.getActiveSessions(component).orEmpty()
        } catch (_: SecurityException) {
            stop()
            onChange()
            return
        }
        sync(list)
    }

    private fun sync(list: List<MediaController>) {
        if (!running) return
        val live = list.map { it.sessionToken }.toSet()
        controllers.keys.filterNot { it in live }.forEach { token ->
            controllers.remove(token)?.let { runCatching { it.unregisterCallback(callback) } }
        }
        for (c in list) {
            if (controllers.containsKey(c.sessionToken)) continue
            c.registerCallback(callback, main)
            controllers[c.sessionToken] = c
            c.packageName?.let(prefs::noteSeen)
        }
        recompute()
    }

    private fun recompute() {
        val now = controllers.values
            .filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            .mapNotNull { it.packageName }
            .toSet()
        if (now != playing) {
            playing = now
            onChange()
        }
    }
}
