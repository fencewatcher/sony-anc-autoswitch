package com.fencewatcher.sonyanc.data

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.palette.graphics.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Reads the active media session for the now-playing card. Metadata needs
 * notification-listener access; "is audio playing" for rules does not (see
 * [PlaybackWatcher]), so a missing permission only removes the card.
 *
 * Runs only while the UI is visible: [start] in onStart, [stop] in onStop.
 */
class NowPlayingMonitor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val main = Handler(Looper.getMainLooper())
    private val component = MediaNotificationListener.component(context)
    private val prefs = Prefs(context)
    private val labels = HashMap<String, String>()
    private val colorCache = object : LinkedHashMap<String, ArtColors>(16, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ArtColors>) = size > 12
    }

    private val _state = MutableStateFlow(NowPlayingState(access = hasAccess()))
    val state: StateFlow<NowPlayingState> = _state.asStateFlow()

    private var manager: MediaSessionManager? = null
    private var listening = false
    private var last: MediaController? = null
    private var artKey: String? = null
    private val controllers = LinkedHashMap<MediaSession.Token, MediaController>()

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { refresh() }
    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    fun start() {
        if (!hasAccess()) {
            stop()
            return
        }
        if (listening) {
            refresh()
            return
        }
        val m = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        manager = m
        try {
            m.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            listening = true
            refresh()
        } catch (_: SecurityException) {
            _state.value = NowPlayingState(access = false)
        }
    }

    fun stop() {
        if (listening) runCatching { manager?.removeOnActiveSessionsChangedListener(sessionsListener) }
        listening = false
        controllers.values.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers.clear()
        last = null
        _state.value = NowPlayingState(access = hasAccess())
    }

    fun skip(next: Boolean) {
        val c = last ?: return
        runCatching {
            if (next) c.transportControls.skipToNext() else c.transportControls.skipToPrevious()
        }
    }

    fun togglePlayback() {
        val c = last ?: pick() ?: return
        runCatching {
            if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause()
            else c.transportControls.play()
        }
    }

    private fun refresh() {
        val m = manager ?: return
        val tokens = try {
            m.getActiveSessions(component)
        } catch (_: SecurityException) {
            _state.value = NowPlayingState(access = false)
            return
        }
        val live = tokens.map { it.sessionToken }.toSet()
        controllers.keys.filterNot { it in live }.forEach { token ->
            controllers.remove(token)?.let { runCatching { it.unregisterCallback(callback) } }
        }
        for (c in tokens) {
            if (!controllers.containsKey(c.sessionToken)) {
                c.registerCallback(callback, main)
                controllers[c.sessionToken] = c
            }
        }
        publish()
    }

    private fun title(c: MediaController) = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)

    private fun pick(): MediaController? {
        val all = controllers.values
        all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }?.let { return it }
        // Keep the current card while it still has metadata; hopping to another
        // paused session when this one pauses reads as a track change.
        last?.takeIf { controllers.containsKey(it.sessionToken) && title(it) != null }?.let { return it }
        return all.firstOrNull { title(it) != null } ?: all.firstOrNull()
    }

    private fun publish() {
        val c = pick()
        last = c
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim()
        if (c == null || md == null || title.isNullOrBlank()) {
            _state.value = NowPlayingState(access = true)
            return
        }
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val album = md.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val pkg = c.packageName
        pkg?.let(prefs::noteSeen)
        val art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
        val actions = c.playbackState?.actions ?: 0L
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING

        val key = "$title|$artist|$album|${art?.let(System::identityHashCode)}"
        val cached = synchronized(colorCache) { colorCache[key] }
        val seed = ArtColors.fromSeed(album ?: title)
        _state.value = NowPlayingState(
            access = true,
            track = NowPlaying(title, artist, album, pkg, pkg?.let(::appLabel), art, cached ?: seed, playing,
                canPrevious = actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
                canNext = actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            ),
        )
        if (cached == null && key != artKey) {
            artKey = key
            val uri = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI) ?: md.getString(MediaMetadata.METADATA_KEY_ART_URI)
            scope.launch {
                val bitmap = art ?: uri?.let(::loadLocal)
                val colors = bitmap?.let(ArtColors::from) ?: return@launch
                synchronized(colorCache) { colorCache[key] = colors }
                _state.update { s ->
                    val t = s.track
                    // The cover may have arrived after the text; keep it for the card too.
                    if (t != null && t.title == title && t.album == album) s.copy(track = t.copy(artwork = t.artwork ?: bitmap, colors = colors)) else s
                }
            }
        }
    }

    /** No INTERNET permission here by design: only content:// and file:// covers. */
    private fun loadLocal(uri: String): Bitmap? = runCatching {
        val u = Uri.parse(uri)
        if (u.scheme != "content" && u.scheme != "file") return null
        context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) }
    }.getOrNull()

    private fun appLabel(pkg: String): String? = labels[pkg] ?: runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull()?.also { labels[pkg] = it }

    fun hasAccess(): Boolean = MediaNotificationListener.hasAccess(context)
}
