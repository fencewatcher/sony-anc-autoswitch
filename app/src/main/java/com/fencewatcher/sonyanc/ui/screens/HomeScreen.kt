package com.fencewatcher.sonyanc.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Battery5Bar
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fencewatcher.sonyanc.R
import com.fencewatcher.sonyanc.data.BatteryChartData
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.data.EqPreset
import com.fencewatcher.sonyanc.data.NowPlaying
import com.fencewatcher.sonyanc.data.NowPlayingMerge
import com.fencewatcher.sonyanc.protocol.HeadsetMetadata
import com.fencewatcher.sonyanc.data.NowPlayingState
import com.fencewatcher.sonyanc.device.ConnectionStatus
import com.fencewatcher.sonyanc.device.HeadphoneState
import com.fencewatcher.sonyanc.protocol.NoiseMode
import com.fencewatcher.sonyanc.ui.components.AppCard
import com.fencewatcher.sonyanc.ui.components.BatterySparkline
import com.fencewatcher.sonyanc.ui.components.ModeButton
import com.fencewatcher.sonyanc.ui.components.SectionLabel
import com.fencewatcher.sonyanc.ui.components.StatusDot
import com.fencewatcher.sonyanc.ui.theme.Mint
import com.fencewatcher.sonyanc.ui.theme.Rose
import com.fencewatcher.sonyanc.ui.theme.SurfaceHigh
import com.fencewatcher.sonyanc.ui.theme.TextPrimary
import com.fencewatcher.sonyanc.ui.theme.TextSecondary
import com.fencewatcher.sonyanc.ui.theme.TextTertiary

@Composable
fun HomeScreen(
    state: HeadphoneState,
    nowPlaying: NowPlayingState,
    onRequestMediaAccess: () -> Unit,
    onTogglePlayback: () -> Unit,
    onToggleHeadsetPlayback: () -> Unit,
    onOpenPlayer: (String?) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onMode: (NoiseMode) -> Unit,
    onTogglePause: () -> Unit,
    onPowerOff: () -> Unit,
    onBatteryHistory: () -> Unit,
    onOpenDebug: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { HeroCard(state, onBatteryHistory, onPowerOff, onOpenDebug) }

        item {
            NowPlayingSection(
                phone = nowPlaying,
                headsetTrack = state.headsetTrack,
                headsetStatus = state.headsetPlaybackStatus,
                onRequestAccess = onRequestMediaAccess,
                onTogglePhone = onTogglePlayback,
                onToggleHeadset = onToggleHeadsetPlayback,
                onOpenPlayer = onOpenPlayer,
            )
        }

        item {
            SectionLabel("Noise control")
            AppCard {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModeButton(
                        mode = NoiseMode.NC,
                        selected = state.noise?.mode == NoiseMode.NC,
                        enabled = state.isConnected,
                        onClick = { onMode(NoiseMode.NC) },
                        modifier = Modifier.weight(1f),
                    )
                    ModeButton(
                        mode = NoiseMode.AMBIENT,
                        selected = state.noise?.mode == NoiseMode.AMBIENT,
                        enabled = state.isConnected,
                        onClick = { onMode(NoiseMode.AMBIENT) },
                        modifier = Modifier.weight(1f),
                    )
                    ModeButton(
                        mode = NoiseMode.OFF,
                        selected = state.noise?.mode == NoiseMode.OFF,
                        enabled = state.isConnected,
                        onClick = { onMode(NoiseMode.OFF) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (state.noise?.mode == NoiseMode.AMBIENT) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Ambient level ${state.noise.ambientLevel} of 20",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        }

        item { BatteryCard(state, onBatteryHistory) }

        item {
            AppCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (state.mediaPlaying) "Media playing" else "No media",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            if (state.automationsPaused) "Rules are paused" else "Rules run on playback, wear and activity",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary,
                        )
                    }
                    Switch(
                        checked = !state.automationsPaused,
                        enabled = state.running,
                        onCheckedChange = { onTogglePause() },
                    )
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = if (state.running) onStop else onStart,
                    modifier = Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.running) SurfaceHigh else Mint,
                        contentColor = if (state.running) TextPrimary else MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        if (state.running) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (state.running) "Stop service" else "Start service")
                }
                if (state.running && !state.isConnected) {
                    OutlinedButton(
                        onClick = onRetry,
                        modifier = Modifier.height(52.dp),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry")
                    }
                }
            }
        }

        if (state.isWaiting) {
            item {
                Text(
                    "The service is running and will reconnect when the headphones come back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun NowPlayingSection(
    phone: NowPlayingState,
    headsetTrack: HeadsetMetadata?,
    headsetStatus: Int?,
    onRequestAccess: () -> Unit,
    onTogglePhone: () -> Unit,
    onToggleHeadset: () -> Unit,
    onOpenPlayer: (String?) -> Unit,
) {
    val track = NowPlayingMerge.merge(phone.track, headsetTrack, headsetStatus)
    when {
        track != null -> TrackCard(
            track = track,
            // With a headset status, control the active AVRCP source; a phone
            // transport only makes sense when the card is phone-only.
            onTogglePlayback = if (headsetTrack != null && headsetStatus != null) {
                onToggleHeadset
            } else {
                onTogglePhone
            },
            onOpenPlayer = onOpenPlayer,
        )
        !phone.access -> MediaAccessCard(onRequestAccess)
        else -> NothingPlayingCard()
    }
}

@Composable
private fun MediaAccessCard(onRequestAccess: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Mint,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Show what's playing",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Text(
                    "Album art and a tint that follows the cover. Track names come from the headphones; art needs local media access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onRequestAccess, modifier = Modifier.fillMaxWidth()) {
            Text("Allow notification access")
        }
    }
}

@Composable
private fun NothingPlayingCard() {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = TextTertiary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                "Nothing playing",
                style = MaterialTheme.typography.bodyMedium,
                color = TextTertiary,
            )
        }
    }
}

@Composable
private fun TrackCard(
    track: NowPlaying,
    onTogglePlayback: () -> Unit,
    onOpenPlayer: (String?) -> Unit,
) {
    val base by animateColorAsState(Color(track.color), label = "now-playing-tint")
    val shape = RoundedCornerShape(24.dp)
    val deep = base.copy(alpha = 0.52f).compositeOver(Color(0xFF0E0F11))
    val highlight = base.copy(alpha = 0.28f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(deep, Color(0xFF17191D)),
                ),
            )
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(highlight, Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.1f, 0f),
                        radius = size.width * 0.9f,
                    ),
                )
            }
            .border(1.dp, base.copy(alpha = 0.42f), shape)
            .clickable { onOpenPlayer(track.packageName) },
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AlbumArt(track.artwork, base)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    (track.appLabel ?: "Headphones").uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.66f),
                    letterSpacing = 1.1.sp,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    track.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                track.artist?.takeIf { it.isNotBlank() }?.let { artist ->
                    Text(
                        artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                track.album?.takeIf { it.isNotBlank() && it != track.artist }?.let { album ->
                    Text(
                        album,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.14f),
                modifier = Modifier.size(44.dp).clickable(onClick = onTogglePlayback),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (track.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (track.isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumArt(artwork: Bitmap?, accent: Color) {
    val artShape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .size(82.dp)
            .clip(artShape)
            .background(Color.Black.copy(alpha = 0.28f))
            .border(1.dp, Color.White.copy(alpha = 0.12f), artShape),
    ) {
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(82.dp),
            )
        } else {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = accent.copy(alpha = 0.9f),
                modifier = Modifier.size(32.dp).align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun HeroCard(
    state: HeadphoneState,
    onBatteryHistory: () -> Unit,
    onPowerOff: () -> Unit,
    onOpenDebug: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(state.status)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        state.statusMessage ?: when (state.status) {
                            ConnectionStatus.CONNECTED -> "Connected"
                            ConnectionStatus.CONNECTING -> "Connecting"
                            ConnectionStatus.WAITING -> "Waiting for headphones"
                            ConnectionStatus.ERROR -> "Error"
                            ConnectionStatus.STOPPED -> "Service stopped"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "WH-1000XM6",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                val subtitle = state.name?.replace("WH-1000XM6", "", ignoreCase = true)
                    ?.trim()?.trim(',', '·', '-')?.trim()
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Image(
                painter = painterResource(R.drawable.model_xm6),
                contentDescription = null,
                modifier = Modifier.height(104.dp).padding(end = 4.dp),
            )
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Battery history") },
                        onClick = {
                            menu = false
                            onBatteryHistory()
                        },
                        enabled = state.address != null,
                    )
                    DropdownMenuItem(
                        text = { Text("Power off headphones") },
                        onClick = {
                            menu = false
                            onPowerOff()
                        },
                        enabled = state.isConnected,
                    )
                    DropdownMenuItem(
                        text = { Text("Frame log") },
                        onClick = {
                            menu = false
                            onOpenDebug()
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.codec?.let { CodecChip(it) }
            state.worn?.let { worn ->
                Text(
                    if (worn) "On head" else "Off head",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (worn) Mint else TextTertiary,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.small)
                        .padding(horizontal = 2.dp),
                )
            }
            state.eq?.let { eq ->
                Text(
                    "EQ ${EqPreset.label(eq.presetId)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
            }
        }
        if (state.address == null && !state.running) {
            Spacer(Modifier.height(12.dp))
            Text(
                "Pair the headphones in Settings → Bluetooth, then choose them in Devices.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}

@Composable
private fun CodecChip(codec: Int) {
    val (label, color) = when (codec) {
        0x10 -> "LDAC" to Mint
        0x02 -> "AAC" to Color(0xFFE8A25C)
        0x01 -> "SBC" to TextSecondary
        0x20, 0x21 -> "aptX" to Color(0xFF8FB8E8)
        0x30 -> "LC3" to Color(0xFFB79BE0)
        else -> "0x%02x".format(codec) to TextTertiary
    }
    Text(
        label,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .padding(horizontal = 2.dp),
    )
}

@Composable
private fun BatteryCard(state: HeadphoneState, onClick: () -> Unit) {
    val context = LocalContext.current
    val now = remember(state.batteryUpdatedAt) { System.currentTimeMillis() }
    val samples = remember(state.address, state.batteryUpdatedAt) {
        val address = state.address.orEmpty()
        if (address.isBlank()) emptyList()
        else BatteryHistory.historyFor(context, address, now - 24L * 60 * 60 * 1000)
    }
    val series = remember(samples, now) {
        BatteryChartData.build(samples, now - 24L * 60 * 60 * 1000, now, targetPoints = 32)
    }
    val level = state.battery ?: samples.lastOrNull()?.p
    val updated = state.batteryUpdatedAt ?: samples.lastOrNull()?.t
    val localEstimate = remember(state.address, samples) {
        state.address?.let { BatteryHistory.estimate(it) }
    }
    val estimate = state.batteryEstimate.takeUnless { it == "--" }
        ?: localEstimate?.let { BatteryHistory.format(it) }
    val reliable = state.batteryEstimateReliable ?: localEstimate?.reliable == true
    AppCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Battery5Bar,
                contentDescription = null,
                tint = if ((level ?: 100) <= 20) Rose else Mint,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    level?.let { "$it%" } ?: "—",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                )
                Text(
                    when {
                        state.charging == true -> "Charging"
                        estimate != null -> "$estimate to empty · " + if (reliable) "measured" else "rough"
                        else -> "No estimate yet"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
                updated?.let {
                    Text(
                        "Updated ${ageText(now, it)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                    )
                }
            }
            Text(
                "History",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
        level?.let { percent ->
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = percent / 100f,
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(MaterialTheme.shapes.small),
                color = if (percent <= 20) Rose else Mint,
                trackColor = SurfaceHigh,
            )
        }
        if (series.points.size >= 2) {
            Spacer(Modifier.height(8.dp))
            BatterySparkline(series, modifier = Modifier.fillMaxWidth())
            Text(
                "Last 24 hours",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary,
            )
        }
    }
}

private fun ageText(now: Long, then: Long): String {
    val minutes = ((now - then) / 60_000L).coerceAtLeast(0)
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 24 * 60 -> "${minutes / 60}h ${minutes % 60}m ago"
        else -> "${minutes / (24 * 60)}d ago"
    }
}
