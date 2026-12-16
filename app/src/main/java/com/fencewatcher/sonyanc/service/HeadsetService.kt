package com.fencewatcher.sonyanc.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.fencewatcher.sonyanc.App
import com.fencewatcher.sonyanc.MainActivity
import com.fencewatcher.sonyanc.R
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.device.Link
import com.fencewatcher.sonyanc.protocol.NoiseMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the headset alive in the background and renders one persistent
 * notification. All state lives in [com.fencewatcher.sonyanc.device.Headset];
 * this only draws it, and only when something the notification shows changed.
 */
class HeadsetService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var headset: HeadsetApi
    private lateinit var manager: NotificationManager

    /** The only fields the notification depends on; battery ticks do not re-post it unless the number changes. */
    private data class Model(
        val title: String, val line: String, val detail: String, val paused: Boolean, val waiting: Boolean,
    )

    override fun onCreate() {
        super.onCreate()
        val app = application as App
        headset = app.headset
        manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW)
                .apply { description = getString(R.string.notification_channel_description); setShowBadge(false) },
        )
        scope.launch {
            headset.state.map(::model).distinctUntilChanged().collect { m ->
                if (headset.state.value.running) manager.notify(ID, build(m))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                (application as App).prefs.serviceWanted = true
                startForeground(ID, build(model(headset.state.value)))
                intent.getStringExtra(EXTRA_ADDRESS)?.let(headset::start)
            }
            ACTION_STOP -> {
                (application as App).prefs.serviceWanted = false
                headset.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_TOGGLE_PAUSE -> headset.setAutomationsPaused(!headset.state.value.automationsPaused)
            ACTION_NC -> headset.setMode(NoiseMode.NC)
            ACTION_AMBIENT -> headset.setMode(NoiseMode.AMBIENT)
            ACTION_RECONNECT -> headset.reconnectNow()
            else -> {
                // Re-delivery after the process was killed: resume the last device rather than coming back dead.
                startForeground(ID, build(model(headset.state.value)))
                (application as App).prefs.selectedAddress?.let(headset::start)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        headset.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun model(s: com.fencewatcher.sonyanc.device.HeadsetState): Model {
        val status = when {
            s.link == Link.CONNECTED -> if (s.playing) "Playing" else "Idle"
            else -> s.message ?: "Stopped"
        }
        // Paused must not hide the connection state: both matter.
        val line = if (s.automationsPaused) "Paused · $status" else status
        val detail = buildList {
            s.battery?.let { add("${it.level}%") }
            s.noise?.let {
                add(when (it.mode) {
                    NoiseMode.NC -> "Noise cancelling"
                    NoiseMode.AMBIENT -> "Ambient ${it.ambientLevel}"
                    NoiseMode.OFF -> "Off"
                })
            }
        }.joinToString(" · ")
        return Model(s.name ?: "WH-1000XM6", line, detail, s.automationsPaused, s.link == Link.WAITING)
    }

    private fun build(m: Model): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(m.title)
            .setContentText(m.line)
            .setSubText(m.detail.ifEmpty { null })
            .setSmallIcon(R.drawable.ic_stat_headphones)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (m.waiting) b.addAction(0, "Retry", act(ACTION_RECONNECT, 1))
        b.addAction(0, if (m.paused) "Resume" else "Pause", act(ACTION_TOGGLE_PAUSE, 2))
        b.addAction(0, "Noise cancelling", act(ACTION_NC, 3))
        b.addAction(0, "Ambient", act(ACTION_AMBIENT, 4))
        b.addAction(0, "Stop", act(ACTION_STOP, 5))
        return b.build()
    }

    private fun act(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, HeadsetService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val CHANNEL = "headphone_control"
        private const val ID = 1
        const val ACTION_START = "com.fencewatcher.sonyanc.action.START"
        const val ACTION_STOP = "com.fencewatcher.sonyanc.action.STOP"
        private const val ACTION_TOGGLE_PAUSE = "com.fencewatcher.sonyanc.action.TOGGLE_PAUSE"
        private const val ACTION_NC = "com.fencewatcher.sonyanc.action.MODE_NC"
        private const val ACTION_AMBIENT = "com.fencewatcher.sonyanc.action.MODE_AMBIENT"
        private const val ACTION_RECONNECT = "com.fencewatcher.sonyanc.action.RECONNECT"
        const val EXTRA_ADDRESS = "address"
    }
}
