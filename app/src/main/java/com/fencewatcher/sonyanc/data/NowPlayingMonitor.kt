package com.fencewatcher.sonyanc.data

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.palette.graphics.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Reads the active media session for the Home now-playing card.
 *
 * This is intentionally separate from [MediaPlaybackMonitor]: that one answers
 * "is audio playing" for rules with no permission at all, while metadata needs
 * notification-listener access. Keeping them apart means a missing permission
 * only removes the card, never the automation.
 */
class NowPlayingMonitor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Handler(Looper.getMainLooper())
    private val component = ComponentName(context, MediaNotificationListener::class.java)
    private val labels = mutableMapOf<String, String>()

    private val _state = MutableStateFlow(NowPlayingState(access = hasAccess()))
    val state: StateFlow<NowPlayingState> = _state.asStateFlow()

    private var manager: MediaSessionManager? = null
    private var listening = false
    private var lastController: MediaController? = null
    private var lastArtKey = 0
    private var lastColor = DEFAULT_COLOR
    private val controllers = LinkedHashMap<MediaSession.Token, MediaController>()

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { refreshSessions() }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = refreshSessions()
    }

    fun start() {
        if (!hasAccess()) {
            _state.value = NowPlayingState(access = false)
            return
        }
        if (listening) {
            refreshSessions()
            return
        }
        manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        val sessions = manager ?: return
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsListener, component)
            listening = true
            _state.value = NowPlayingState(access = true)
            refreshSessions()
        } catch (_: SecurityException) {
            _state.value = NowPlayingState(access = false)
        }
    }

    fun stop() {
        if (listening) {
            runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        }
        listening = false
        controllers.values.forEach { controller ->
            runCatching { controller.unregisterCallback(callback) }
        }
        controllers.clear()
        lastController = null
        _state.value = NowPlayingState(access = hasAccess())
    }

    /** Call after returning from the notification-access settings screen. */
    fun refreshAccess() {
        if (!hasAccess()) {
            stop()
            _state.value = NowPlayingState(access = false)
        } else {
            start()
        }
    }

    fun togglePlayback() {
        val controller = lastController ?: pickController() ?: return
        try {
            if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                controller.transportControls.pause()
            } else {
                controller.transportControls.play()
            }
        } catch (_: Exception) {
            // A session can die between the tap and the call.
        }
    }

    private fun refreshSessions() {
        val sessions = manager ?: return
        val tokens = try {
            sessions.getActiveSessions(component)
        } catch (_: SecurityException) {
            _state.value = NowPlayingState(access = false)
            return
        }

        val live = tokens.map { it.sessionToken }.toSet()
        val removed = controllers.keys.filterNot { it in live }
        removed.forEach { token ->
            controllers.remove(token)?.let { runCatching { it.unregisterCallback(callback) } }
        }
        tokens.forEach { session ->
            if (!controllers.containsKey(session.sessionToken)) {
                val controller = MediaController(context, session.sessionToken)
                controller.registerCallback(callback, main)
                controllers[session.sessionToken] = controller
            }
        }
        publish()
    }

    private fun pickController(): MediaController? {
        val all = controllers.values
        val playing = all.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        }
        // Keep the last card while it still has metadata; jumping to another
        // paused session when the current one pauses looks like a track change.
        if (playing != null) return playing
        val previous = lastController
        if (previous != null && controllers.containsKey(previous.sessionToken) &&
            previous.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) != null
        ) {
            return previous
        }
        return all.firstOrNull { it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) != null }
            ?: all.firstOrNull()
    }

    private fun publish() {
        val controller = pickController()
        if (controller == null) {
            lastController = null
            _state.value = NowPlayingState(access = true)
            return
        }
        lastController = controller
        val metadata = controller.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()
        if (title.isNullOrBlank()) {
            _state.value = NowPlayingState(access = true)
            return
        }
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val packageName = controller.packageName
        val appLabel = packageName?.let(::appLabel)
        val artwork = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING

        val artKey = artwork?.let(System::identityHashCode) ?: 0
        if (artKey != lastArtKey) {
            lastArtKey = artKey
            lastColor = DEFAULT_COLOR
            if (artwork != null) {
                val requestedArt = artKey
                scope.launch {
                    val color = paletteColor(artwork)
                    if (lastArtKey == requestedArt) {
                        lastColor = color
                        _state.update { state ->
                            val track = state.track
                            if (track != null && System.identityHashCode(track.artwork) == requestedArt) {
                                state.copy(track = track.copy(color = color))
                            } else {
                                state
                            }
                        }
                    }
                }
            }
        }

        _state.value = NowPlayingState(
            access = true,
            track = NowPlaying(
                title = title,
                artist = artist,
                album = album,
                packageName = packageName,
                appLabel = appLabel,
                artwork = artwork,
                color = lastColor,
                isPlaying = playing,
            ),
        )
    }

    private fun paletteColor(artwork: Bitmap): Int {
        val palette = Palette.from(artwork).maximumColorCount(24).generate()
        val swatch = palette.vibrantSwatch
            ?: palette.lightVibrantSwatch
            ?: palette.mutedSwatch
            ?: palette.dominantSwatch
        return swatch?.rgb ?: DEFAULT_COLOR
    }

    private fun appLabel(packageName: String): String? {
        labels[packageName]?.let { return it }
        return runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrNull()?.also { labels[packageName] = it }
    }

    fun hasAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.isNotificationListenerAccessGranted(component)
        } else {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            ).orEmpty()
            enabled.split(':').any { it.contains(component.flattenToString()) }
        }
    }

    private companion object {
        const val DEFAULT_COLOR = 0xFF2E323A.toInt()
    }
}
