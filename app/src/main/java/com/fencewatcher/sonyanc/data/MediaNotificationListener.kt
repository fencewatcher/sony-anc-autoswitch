package com.fencewatcher.sonyanc.data

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * The permission handle for media-session access. Android only lets a
 * notification listener component call `getActiveSessions`, so this exists to
 * be enabled by the user; it never reads a notification.
 */
class MediaNotificationListener : NotificationListenerService() {
    companion object {
        fun component(context: Context) = ComponentName(context, MediaNotificationListener::class.java)

        /** Works on every API level the app supports (the platform call needs API 27). */
        fun hasAccess(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}
