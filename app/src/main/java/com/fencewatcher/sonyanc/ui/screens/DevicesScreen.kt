package com.fencewatcher.sonyanc.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.device.HeadphoneState
import com.fencewatcher.sonyanc.protocol.MultipointDevice
import com.fencewatcher.sonyanc.ui.components.AppCard
import com.fencewatcher.sonyanc.ui.components.EmptyHint
import com.fencewatcher.sonyanc.ui.components.SectionLabel
import com.fencewatcher.sonyanc.ui.components.SelectableChip
import com.fencewatcher.sonyanc.ui.theme.Mint
import com.fencewatcher.sonyanc.ui.theme.Sky
import com.fencewatcher.sonyanc.ui.theme.SurfaceHigh
import com.fencewatcher.sonyanc.ui.theme.TextPrimary
import com.fencewatcher.sonyanc.ui.theme.TextSecondary
import com.fencewatcher.sonyanc.ui.theme.TextTertiary

data class PairedHeadphone(val name: String, val address: String)

@Composable
fun DevicesScreen(
    state: HeadphoneState,
    paired: List<PairedHeadphone>,
    onRefreshPaired: () -> Unit,
    onSelectDevice: (String) -> Unit,
    onRefreshMultipoint: () -> Unit,
    onSwitchSource: (String) -> Unit,
    onUnpair: (String) -> Unit,
    onFixPlayback: (Boolean) -> Unit,
    onPairingMode: (Boolean) -> Unit,
    onConnectionPriority: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val connected = state.isConnected
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionLabel("Headphones")
            AppCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Paired devices",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onRefreshPaired) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                }
                if (paired.isEmpty()) {
                    EmptyHint("No WH-1000XM6 found. Pair it in Settings → Bluetooth, then refresh.")
                } else {
                    paired.forEach { device ->
                        val selected = device.address == state.address
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onSelectDevice(device.address) },
                            color = if (selected) SurfaceHigh else Color.Transparent,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Bluetooth,
                                    contentDescription = null,
                                    tint = if (selected) Mint else TextTertiary,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        device.name,
                                        color = TextPrimary,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        device.address,
                                        color = TextTertiary,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (selected) {
                                    Text(
                                        "Selected",
                                        color = Mint,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        "Starting the service uses the selected device; changing it while running restarts the service.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        item {
            SectionLabel("Multipoint")
            AppCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Connected sources",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onRefreshMultipoint, enabled = connected) {
                        Icon(Icons.Rounded.Sync, contentDescription = "Refresh")
                    }
                }
                when {
                    state.peripheralSupported == false ->
                        EmptyHint("This headset did not report the multipoint family.")
                    state.peripherals.isEmpty() ->
                        EmptyHint("No paired sources reported. Enable multipoint in the Sony app and connect a second device.")
                    else -> state.peripherals.forEach { device ->
                        MultipointRow(
                            device = device,
                            playbackFixed = state.playbackFixed == true,
                            connected = connected,
                            onSwitch = { onSwitchSource(device.mac) },
                            onUnpair = { onUnpair(device.mac) },
                            onFixPlayback = onFixPlayback,
                        )
                    }
                }
                state.multiStatus?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        item {
            SectionLabel("Pairing")
            AppCard {
                Text(
                    if (state.pairingMode == true) "Pairing mode is active" else "Not in pairing mode",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text(
                    "Pairing mode makes the headphones discoverable for a new device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onPairingMode(state.pairingMode != true) },
                    enabled = connected,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (state.pairingMode == true) "Leave pairing mode" else "Enter pairing mode")
                }
            }
        }

        item {
            SectionLabel("Connection")
            AppCard {
                val quality = state.connectionSoundQuality
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectableChip(
                        text = "Sound quality",
                        selected = quality == true,
                        enabled = connected && quality != null,
                        onClick = { onConnectionPriority(true) },
                    )
                    SelectableChip(
                        text = "Connection priority",
                        selected = quality == false,
                        enabled = connected && quality != null,
                        onClick = { onConnectionPriority(false) },
                    )
                }
                Text(
                    "Chooses a priority, not a codec. The codec is negotiated with the phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun MultipointRow(
    device: MultipointDevice,
    playbackFixed: Boolean,
    connected: Boolean,
    onSwitch: () -> Unit,
    onUnpair: () -> Unit,
    onFixPlayback: (Boolean) -> Unit,
) {
    val active = device.isActive
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = connected && device.isConnected && !active, onClick = onSwitch),
        color = if (active) SurfaceHigh else Color.Transparent,
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(10.dp),
                shape = CircleShape,
                color = when {
                    active -> Mint
                    device.isConnected -> Sky
                    else -> TextTertiary
                },
            ) {}
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, color = if (active) Mint else TextPrimary)
                Text(
                    when {
                        active && playbackFixed -> "Active · playback locked"
                        active -> "Active"
                        device.isConnected -> "Connected · tap to switch"
                        else -> "Not connected"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
                Text(device.mac, style = MaterialTheme.typography.bodySmall, color = TextTertiary)
            }
            if (active) {
                IconButton(onClick = { onFixPlayback(!playbackFixed) }, enabled = connected) {
                    Icon(
                        if (playbackFixed) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = if (playbackFixed) "Unlock playback" else "Lock playback",
                        tint = if (playbackFixed) Mint else TextSecondary,
                    )
                }
            } else {
                IconButton(onClick = onUnpair, enabled = connected) {
                    Icon(
                        Icons.Rounded.LinkOff,
                        contentDescription = "Unpair",
                        tint = Color(0xFFE28080),
                    )
                }
            }
        }
    }
}
