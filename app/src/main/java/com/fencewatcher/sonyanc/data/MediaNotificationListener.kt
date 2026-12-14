package com.fencewatcher.sonyanc.data

import android.service.notification.NotificationListenerService

/**
 * The permission handle for media-session metadata. Android only lets a
 * notification listener component call `getActiveSessions`, so this exists to
 * be enabled by the user; it never reads a notification.
 */
class MediaNotificationListener : NotificationListenerService()
