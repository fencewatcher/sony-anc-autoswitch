package com.fencewatcher.sonyanc.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.fencewatcher.sonyanc.App

/**
 * Brings the service back after a reboot or an app update, if the user had it
 * running. Without this the headset was only picked up again once the app was
 * opened by hand.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = (context.applicationContext as App).prefs
        val address = prefs.selectedAddress ?: return
        if (!prefs.serviceWanted) return
        // A connected-device service may only start with the Bluetooth permission held.
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, HeadsetService::class.java)
                    .setAction(HeadsetService.ACTION_START)
                    .putExtra(HeadsetService.EXTRA_ADDRESS, address),
            )
        }
    }
}
