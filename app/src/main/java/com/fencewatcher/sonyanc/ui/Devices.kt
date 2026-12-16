package com.fencewatcher.sonyanc.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.device.HeadsetState
import com.fencewatcher.sonyanc.device.Link
import com.fencewatcher.sonyanc.protocol.Source

class PairedDevice(val name: String, val address: String)

@Composable
fun DevicesScreen(
    h: HeadsetState,
    api: HeadsetApi,
    paired: List<PairedDevice>,
    onStart: (String) -> Unit,
    onStop: () -> Unit,
    contentPadding: PaddingValues,
    bluetoothAllowed: Boolean = true,
    onRequestBluetooth: () -> Unit = {},
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Txt("Devices", Type.headline, modifier = Modifier.padding(start = 6.dp, top = 6.dp)) }

        item {
            Panel {
                Txt("HEADPHONES", Type.label, Ink.Text3)
                Spacer(Modifier.height(6.dp))
                if (!bluetoothAllowed) {
                    // Without the permission the paired list is always empty; don't blame the pairing.
                    Txt("The app needs the Nearby devices permission to see and control your headphones.", Type.caption, Ink.Text2, Modifier.padding(vertical = 8.dp))
                    Pill("Allow", onRequestBluetooth, Modifier.padding(bottom = 8.dp), primary = true)
                } else if (paired.isEmpty() && h.address == null) {
                    Txt("No paired WH-1000XM headphones found. Pair them in Android's Bluetooth settings first.", Type.caption, Ink.Text2, Modifier.padding(vertical = 8.dp))
                }
                val shown = if (h.address != null && paired.none { it.address == h.address }) paired + PairedDevice(h.name ?: "WH-1000XM6", h.address) else paired
                shown.forEachIndexed { i, d ->
                    if (i > 0) Divider()
                    val selected = d.address == h.address
                    val active = selected && h.running
                    SettingRow(
                        d.name,
                        subtitle = when {
                            active -> when (h.link) {
                                Link.CONNECTED -> "Connected"
                                Link.CONNECTING -> "Connecting…"
                                Link.WAITING -> "Waiting for the headphones"
                                Link.ERROR -> h.message ?: "Connection problem"
                                Link.STOPPED -> "Stopped"
                            }
                            selected -> "Selected · stopped"
                            else -> d.address
                        },
                    ) {
                        if (active) Pill("Stop", onStop, Modifier.height(38.dp))
                        else Pill("Connect", { onStart(d.address) }, Modifier.height(38.dp), primary = true)
                    }
                }
            }
        }

        item {
            Panel {
                Txt("MULTIPOINT", Type.label, Ink.Text3)
                Spacer(Modifier.height(4.dp))
                when {
                    !h.isConnected -> Txt("Connect to see the devices paired with the headphones.", Type.caption, Ink.Text3, Modifier.padding(vertical = 8.dp))
                    h.peripheral != true -> Txt("These headphones don't report a device list.", Type.caption, Ink.Text3, Modifier.padding(vertical = 8.dp))
                    h.sources.isEmpty() -> Txt("No other devices are paired.", Type.caption, Ink.Text3, Modifier.padding(vertical = 8.dp))
                    else -> h.sources.forEachIndexed { i, s ->
                        if (i > 0) Divider()
                        SourceRow(s, api)
                    }
                }
                h.multiStatus?.let { Txt(it, Type.caption, ink.accent, Modifier.padding(top = 8.dp)) }
            }
        }

        item {
            val on = h.isConnected
            Panel {
                Txt("OPTIONS", Type.label, Ink.Text3)
                Spacer(Modifier.height(4.dp))
                ToggleRow("Keep playback on this device", h.playbackFixed, api::setFixPlayback, "Stops another device taking over mid-song", on && h.playbackFixed != null)
                Divider()
                SettingRow("Pairing mode", subtitle = "Make the headphones discoverable", onClick = null) {
                    Pill(if (h.pairing == true) "Leave" else "Enter", { api.setPairingMode(h.pairing != true) }, Modifier.height(38.dp), enabled = on)
                }
                Divider()
                SettingRow("Power off", subtitle = "Switches the headphones off until you turn them on") {
                    ConfirmPill("Power off", "Tap to confirm", api::powerOff, Modifier.height(38.dp), enabled = on)
                }
            }
        }
    }
}

@Composable
private fun SourceRow(s: Source, api: HeadsetApi) {
    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        val laptop = (s.classOfDevice shr 8) and 0x1F == 0x01
        Icon(if (laptop) Glyph.Laptop else Glyph.Phone, if (s.isActive) ink.accent else Ink.Text2, 24.dp)
        Spacer(Modifier.width(14.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Txt(s.name.ifBlank { s.mac }, Type.bodyMedium, maxLines = 1)
                Txt(
                    when {
                        s.isActive -> "Playing"
                        s.isConnected -> "Connected"
                        else -> "Paired"
                    },
                    Type.caption, if (s.isActive) ink.accent else Ink.Text2,
                )
            }
            if (!s.isActive) Pill("Switch", { api.switchSource(s.mac) }, Modifier.height(36.dp))
            Spacer(Modifier.width(6.dp))
            // Unpairing removes the device from the headphones; it has to be paired again from scratch.
            ConfirmPill("Unpair", "Confirm", { api.unpair(s.mac) }, Modifier.height(36.dp))
        }
    }
}
