package com.fencewatcher.sonyanc.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What the phone can tell us about the Bluetooth audio link. */
sealed interface PhoneReadout {
    /** DUMP has not been granted; the phone's codec config cannot be read. */
    data object NoPermission : PhoneReadout
    /** Permission is there but no A2DP device block was found (not connected, or LE Audio). */
    data object NoDevice : PhoneReadout
    data class Failed(val reason: String) : PhoneReadout
    data class Ok(val status: A2dpStatus) : PhoneReadout
}

enum class Route { NONE, A2DP, LE_AUDIO }

/**
 * Android does not let a normal app read or set the A2DP codec: the public
 * `BluetoothA2dp` API has no codec calls and the system ones need privileged
 * permissions. What it does allow is `dumpsys` for an app that holds
 * `android.permission.DUMP`, which the user can grant once over ADB. The
 * Bluetooth service prints its current codec config there.
 *
 * Nothing runs unless the Codec screen is open.
 */
object CodecProbe {

    /** Debug builds can inject a canned readout; release builds never set this. */
    @Volatile var override: PhoneReadout? = null

    const val GRANT_COMMAND = "adb shell pm grant com.fencewatcher.sonyanc android.permission.DUMP"

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED

    suspend fun read(context: Context, address: String?): PhoneReadout {
        override?.let { return it }
        if (!hasPermission(context)) return PhoneReadout.NoPermission
        val text = withContext(Dispatchers.IO) {
            withTimeoutOrNull(4_000) { runDumpsys() }
        } ?: return PhoneReadout.Failed("dumpsys did not answer")
        val status = A2dpDump.parse(text, address) ?: return PhoneReadout.NoDevice
        return PhoneReadout.Ok(status)
    }

    private fun runDumpsys(): String? = runCatching {
        val p = ProcessBuilder("dumpsys", "bluetooth_manager").redirectErrorStream(true).start()
        try {
            p.inputStream.bufferedReader().use { it.readText() }
        } finally {
            p.destroy()
        }
    }.getOrNull()

    /** The audio route Android is using for Bluetooth output, from public APIs only. */
    fun route(context: Context): Route {
        override?.let { return Route.A2DP }
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return when {
            Build.VERSION.SDK_INT >= 31 && outputs.any { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET } -> Route.LE_AUDIO
            outputs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP } -> Route.A2DP
            else -> Route.NONE
        }
    }
}
