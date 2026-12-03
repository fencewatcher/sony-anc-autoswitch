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
import com.fencewatcher.sonyanc.R
import com.fencewatcher.sonyanc.SonyAncApp
import com.fencewatcher.sonyanc.data.Settings
import com.fencewatcher.sonyanc.device.ConnectionStatus
import com.fencewatcher.sonyanc.device.HeadphoneController
import com.fencewatcher.sonyanc.device.HeadphoneState
import com.fencewatcher.sonyanc.protocol.NoiseMode
import com.fencewatcher.sonyanc.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps the controller alive in the background and gives the user one persistent
 * surface to stop it or change the mode. All state lives in the controller; this
 * class only renders it.
 */
class AncService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var renderJob: Job? = null
    private lateinit var controller: HeadphoneController
    private lateinit var notifications: NotificationManager

    override fun onCreate() {
        super.onCreate()
        controller = (application as SonyAncApp).controller
        notifications = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        createChannel()
        renderJob = scope.launch {
            controller.state.collectLatest { state ->
                if (!state.running) return@collectLatest
                notifications.notify(NOTIFICATION_ID, buildNotification(state))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startForeground(NOTIFICATION_ID, buildNotification(controller.state.value))
                intent.getStringExtra(EXTRA_ADDRESS)?.let(controller::start)
            }
            ACTION_STOP -> {
                controller.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_TOGGLE_PAUSE -> {
                controller.toggleAutomations()
                controller.state.value.let {
                    notifications.notify(NOTIFICATION_ID, buildNotification(it))
                }
            }
            ACTION_MODE_NC -> controller.setMode(NoiseMode.NC)
            ACTION_MODE_AMBIENT -> controller.setMode(NoiseMode.AMBIENT)
            ACTION_MODE_OFF -> controller.setMode(NoiseMode.OFF)
            ACTION_RECONNECT -> controller.reconnectNow()
            ACTION_POWER_OFF -> controller.powerOff()
            else -> {
                // A re-delivery after the process was killed: resume the last
                // selected device rather than coming back dead.
                startForeground(NOTIFICATION_ID, buildNotification(controller.state.value))
                Settings(applicationContext).selectedAddress?.let(controller::start)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        controller.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        notifications.createNotificationChannel(channel)
    }

    private fun buildNotification(state: HeadphoneState): Notification {
        val paused = state.automationsPaused
        val title = state.name?.takeIf { it.isNotBlank() } ?: "WH-1000XM6"
        val primary = when {
            paused -> "Automations paused"
            state.status == ConnectionStatus.WAITING -> "Waiting — headphones off"
            state.status == ConnectionStatus.CONNECTING ->
                state.statusMessage ?: "Connecting…"
            state.status == ConnectionStatus.CONNECTED ->
                if (state.mediaPlaying) "Playing" else "Idle"
            state.status == ConnectionStatus.ERROR -> state.statusMessage ?: "Error"
            else -> "Stopped"
        }
        val meta = buildList {
            state.battery?.let { add("$it%") }
            state.noise?.mode?.let { mode ->
                add(
                    when (mode) {
                        NoiseMode.NC -> "Noise cancelling"
                        NoiseMode.AMBIENT -> "Ambient ${state.noise.ambientLevel}"
                        NoiseMode.OFF -> "Off"
                    },
                )
            }
        }.joinToString(" · ")

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(primary)
            .apply { if (meta.isNotEmpty()) setSubText(meta) }
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (meta.isEmpty()) primary else "$primary\n$meta"))
            .setSmallIcon(R.drawable.ic_stat_headphones)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)

        if (state.status == ConnectionStatus.WAITING) {
            builder.addAction(0, "Retry now", action(ACTION_RECONNECT, 10))
        }
        builder.addAction(
            0,
            if (paused) "Resume" else "Pause",
            action(ACTION_TOGGLE_PAUSE, 1),
        )
        builder.addAction(0, "Noise cancelling", action(ACTION_MODE_NC, 2))
        builder.addAction(0, "Ambient", action(ACTION_MODE_AMBIENT, 3))
        builder.addAction(
            0,
            "Stop",
            action(ACTION_STOP, 4),
        )
        return builder.build()
    }

    private fun action(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, AncService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHANNEL_ID = "headphone_control"
        const val NOTIFICATION_ID = 1

        const val ACTION_START = "com.fencewatcher.sonyanc.action.START"
        const val ACTION_STOP = "com.fencewatcher.sonyanc.action.STOP"
        const val ACTION_TOGGLE_PAUSE = "com.fencewatcher.sonyanc.action.TOGGLE_PAUSE"
        const val ACTION_MODE_NC = "com.fencewatcher.sonyanc.action.MODE_NC"
        const val ACTION_MODE_AMBIENT = "com.fencewatcher.sonyanc.action.MODE_AMBIENT"
        const val ACTION_MODE_OFF = "com.fencewatcher.sonyanc.action.MODE_OFF"
        const val ACTION_RECONNECT = "com.fencewatcher.sonyanc.action.RECONNECT"
        const val ACTION_POWER_OFF = "com.fencewatcher.sonyanc.action.POWER_OFF"
        const val EXTRA_ADDRESS = "address"
    }
}
