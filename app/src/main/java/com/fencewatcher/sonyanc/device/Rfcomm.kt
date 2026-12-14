package com.fencewatcher.sonyanc.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.resume

/**
 * RFCOMM access to the headset: a socket to the MDR service, and a presence
 * probe that opens nothing.
 *
 * Presence uses the public profile-proxy API (A2DP / HEADSET connected
 * devices). The old probe leaned on hidden `isConnected()` and a hidden
 * two-argument `getProfileConnectionState`, both blocked on recent Android,
 * so on those releases it quietly answered "not present" forever.
 */
@SuppressLint("MissingPermission")
class Rfcomm(private val context: Context, private val adapter: BluetoothAdapter) {

    @Volatile private var pending: BluetoothSocket? = null

    /** Whether [device] has a live link to this phone: ACL up, or a connected audio profile. */
    suspend fun isPresent(device: BluetoothDevice): Boolean {
        val acl = runCatching { device.javaClass.getMethod("isConnected").invoke(device) as? Boolean }.getOrNull()
        if (acl == true) return true
        return PROFILES.any { profileConnected(it, device) }
    }

    private suspend fun profileConnected(profile: Int, device: BluetoothDevice): Boolean =
        withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { cont ->
                val listener = object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                        val hit = runCatching { proxy.connectedDevices.any { it.address == device.address } }.getOrDefault(false)
                        runCatching { adapter.closeProfileProxy(p, proxy) }
                        if (cont.isActive) cont.resume(hit)
                    }

                    override fun onServiceDisconnected(p: Int) = Unit
                }
                if (!runCatching { adapter.getProfileProxy(context, listener, profile) }.getOrDefault(false) && cont.isActive) {
                    cont.resume(false)
                }
            }
        } ?: false

    /**
     * Opens the MDR socket. The service UUID is read from the headset's cached
     * SDP record: v2 (XM4/XM5/XM6 family) first, v1 only when that is all the
     * record offers. A failure refreshes the SDP cache for the next attempt.
     */
    suspend fun open(device: BluetoothDevice): BluetoothSocket = withContext(Dispatchers.IO) {
        runCatching { if (adapter.isDiscovering) adapter.cancelDiscovery() }
        val advertised = runCatching { device.uuids?.map { it.uuid } }.getOrNull().orEmpty()
        val uuid = if (V2 !in advertised && V1 in advertised) V1 else V2
        val failures = ArrayList<String>(2)
        for (secure in booleanArrayOf(true, false)) {
            val socket = try {
                if (secure) device.createRfcommSocketToServiceRecord(uuid) else device.createInsecureRfcommSocketToServiceRecord(uuid)
            } catch (e: Exception) {
                failures += "create: ${e.message}"
                continue
            }
            pending = socket
            try {
                socket.connect()
                pending = null
                return@withContext socket
            } catch (e: IOException) {
                failures += "${if (secure) "secure" else "insecure"}: ${e.message}"
                runCatching { socket.close() }
            } finally {
                pending = null
            }
        }
        runCatching { device.fetchUuidsWithSdp() }
        throw IOException(failures.joinToString("; "))
    }

    /** Unblocks an in-flight [open]: closing the socket makes `connect()` throw. */
    fun cancelPending() {
        runCatching { pending?.close() }
    }

    private companion object {
        val V2: UUID = UUID.fromString("956c7b26-d49a-4ba8-b03f-b17d393cb6e2")
        val V1: UUID = UUID.fromString("96cc203e-5068-46ad-b32d-e316f5e069ba")
        val PROFILES = intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
    }
}
