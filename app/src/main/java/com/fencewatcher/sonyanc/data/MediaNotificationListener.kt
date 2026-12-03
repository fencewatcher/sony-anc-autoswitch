package com.fencewatcher.sonyanc.data

import android.service.notification.NotificationListenerService
import com.fencewatcher.sonyanc.SonyAncApp

/**
 * The permission handle for media-session metadata.
 *
 * It intentionally does nothing with notifications. Android only allows
 * `MediaSessionManager.getActiveSessions` to a notification listener component,
 * so this service exists to be enabled by the user; [NowPlayingMonitor] reads
 * the sessions directly and keeps the notification list untouched.
 */
class MediaNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        (application as? SonyAncApp)?.nowPlaying?.refreshAccess()
    }

    override fun onListenerDisconnected() {
        (application as? SonyAncApp)?.nowPlaying?.refreshAccess()
    }
}
