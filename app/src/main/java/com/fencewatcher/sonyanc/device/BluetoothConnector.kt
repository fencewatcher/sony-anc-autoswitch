package com.fencewatcher.sonyanc.device

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.os.SystemClock
import kotlinx.coroutines.delay
import java.io.IOException
import java.util.UUID

/**
 * RFCOMM connection strategies.
 *
 * The SDP UUID path is the normal route. Reflection channels exist only as a
 * fallback for stacks that refuse the UUID socket; they remain last because a
 * reflection channel can connect while not being the MDR service, which looks
 * like a healthy socket and then dies on the first read.
 */
@android.annotation.SuppressLint("MissingPermission")
class BluetoothConnector(
    private val adapter: BluetoothAdapter,
    private val manager: BluetoothManager? = null,
) {

    private val serviceUuid: UUID = UUID.fromString("956c7b26-d49a-4ba8-b03f-b17d393cb6e2")

    /** Cheap presence probe used by the reconnect loop; opens no socket. */
    fun isDevicePresent(device: BluetoothDevice): Boolean {
        val acl = runCatching {
            device.javaClass.getMethod("isConnected").invoke(device) as? Boolean
        }.getOrNull()
        val profile = manager?.let { isManagerConnected(it, device) }
        if (profile != null) return acl == true || profile
        if (acl != null) return acl
        val method = profileMethod() ?: return true
        return isProfileConnected(device, method)
    }

    private fun isManagerConnected(manager: BluetoothManager, device: BluetoothDevice): Boolean =
        PROFILES.any { profile ->
            runCatching {
                manager.getConnectedDevices(profile).any { it.address == device.address }
            }.getOrDefault(false)
        }

    suspend fun connect(device: BluetoothDevice, profileTimeoutMs: Long = 8_000L): BluetoothSocket {
        val profileReady = awaitProfileReady(device, profileTimeoutMs)
        val failures = mutableListOf<String>()

        for (secure in listOf(true, false)) {
            val label = if (secure) "secure UUID" else "insecure UUID"
            val socket = try {
                if (secure) device.createRfcommSocketToServiceRecord(serviceUuid)
                else device.createInsecureRfcommSocketToServiceRecord(serviceUuid)
            } catch (e: Exception) {
                failures += "$label create: ${e.message}"
                continue
            }
            try {
                socket.connect()
                return socket
            } catch (e: IOException) {
                failures += "$label connect: ${e.message}"
                runCatching { socket.close() }
            }
        }

        // When the profile probe still says "not connected", the headphones are
        // probably off. Do not spend half a minute paging every channel: one
        // refusal is enough for the caller to back off.
        if (!profileReady) {
            throw IOException("headphones unreachable (${failures.joinToString("; ")})")
        }

        val createChannel = try {
            device.javaClass.getMethod("createRfcommSocket", Int::class.java)
        } catch (e: Exception) {
            throw IOException("no RFCOMM strategy: ${e.message}", e)
        }
        for (channel in intArrayOf(1, 10, 2, 3, 5, 15, 20)) {
            val socket = try {
                createChannel.invoke(device, channel) as BluetoothSocket
            } catch (e: Exception) {
                failures += "channel $channel create: ${e.message}"
                continue
            }
            try {
                socket.connect()
                return socket
            } catch (e: IOException) {
                failures += "channel $channel connect: ${e.message}"
                runCatching { socket.close() }
            }
        }
        throw IOException("no RFCOMM channel accepted (${failures.joinToString("; ")})")
    }

    /**
     * ACL up does not mean the RFCOMM channel is registered yet. The two-arg
     * profile query is reflective because it is absent from some SDK stubs; when
     * reflection fails we fall back to a short settle rather than blocking.
     */
    private suspend fun awaitProfileReady(device: BluetoothDevice, timeoutMs: Long): Boolean {
        val method = profileMethod() ?: run {
            delay(400)
            return true
        }
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isProfileConnected(device, method)) return true
            delay(150)
        }
        return false
    }

    private fun profileMethod(): java.lang.reflect.Method? =
        runCatching {
            adapter.javaClass.getMethod(
                "getProfileConnectionState",
                BluetoothDevice::class.java,
                Int::class.javaPrimitiveType!!,
            )
        }.getOrNull()

    private fun isProfileConnected(device: BluetoothDevice, method: java.lang.reflect.Method): Boolean =
        PROFILES.any { profile ->
            runCatching {
                method.invoke(adapter, device, profile) as? Int
            }.getOrNull() == BluetoothProfile.STATE_CONNECTED
        }

    private companion object {
        val PROFILES = intArrayOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
    }
}
