package com.fencewatcher.sonyanc

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.fencewatcher.sonyanc.data.NowPlayingMerge
import com.fencewatcher.sonyanc.rules.RulesStore
import com.fencewatcher.sonyanc.service.HeadsetService
import com.fencewatcher.sonyanc.ui.AmbientBackground
import com.fencewatcher.sonyanc.ui.AppTheme
import com.fencewatcher.sonyanc.ui.BatteryScreen
import com.fencewatcher.sonyanc.ui.DebugScreen
import com.fencewatcher.sonyanc.ui.DevicesScreen
import com.fencewatcher.sonyanc.ui.HomeActions
import com.fencewatcher.sonyanc.ui.HomeScreen
import com.fencewatcher.sonyanc.ui.Ink
import com.fencewatcher.sonyanc.ui.NavBar
import com.fencewatcher.sonyanc.ui.NavBarHeight
import com.fencewatcher.sonyanc.ui.PairedDevice
import com.fencewatcher.sonyanc.ui.RoutinesScreen
import com.fencewatcher.sonyanc.ui.SoundScreen
import com.fencewatcher.sonyanc.ui.Tab

class MainActivity : ComponentActivity() {

    private val app get() = application as App

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        com.fencewatcher.sonyanc.demo.Demo.install(app, intent)
        setContent { Root() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        com.fencewatcher.sonyanc.demo.Demo.install(app, intent)
    }

    override fun onStart() {
        super.onStart()
        app.nowPlaying.start()
        // Notification access may have been granted or revoked while we were away.
        app.headset.reloadSourceFilter()
    }

    override fun onStop() {
        app.nowPlaying.stop()
        super.onStop()
    }

    private fun hasBluetooth() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun pairedDevices(): List<PairedDevice> {
        if (!hasBluetooth()) return emptyList()
        val adapter = (getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty()
                .filter { d -> d.name?.let { it.contains("WH-1000XM", true) && !it.contains("XM5", true) } == true }
                .map { PairedDevice(it.name, it.address) }
        }.getOrDefault(emptyList())
    }

    private fun startService(address: String) {
        ContextCompat.startForegroundService(
            this,
            Intent(this, HeadsetService::class.java).setAction(HeadsetService.ACTION_START).putExtra(HeadsetService.EXTRA_ADDRESS, address),
        )
    }

    private fun stopService() {
        startService(Intent(this, HeadsetService::class.java).setAction(HeadsetService.ACTION_STOP))
    }

    @Composable
    private fun Root() {
        val h by app.headset.state.collectAsState()
        val phone by app.playing.collectAsState()
        val track = remember(phone.track, h.track, h.playbackStatus) { NowPlayingMerge.merge(phone.track, h.track, h.playbackStatus) }

        AppTheme(track?.colors) {
            var tab by rememberSaveable { mutableStateOf(Tab.entries.getOrElse(intent.getIntExtra("tab", 0)) { Tab.Home }) }
            var overlay by rememberSaveable { mutableStateOf<String?>(intent.getStringExtra("overlay")) }
            var paired by remember { mutableStateOf(pairedDevices()) }
            var rules by remember { mutableStateOf(RulesStore.load(this)) }
            var sources by remember { mutableStateOf(app.prefs.sourceFilter) }

            var bluetooth by remember { mutableStateOf(hasBluetooth()) }
            val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
                bluetooth = hasBluetooth()
                paired = pairedDevices()
            }
            fun askPermissions() {
                val wanted = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(Manifest.permission.BLUETOOTH_CONNECT)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
                }.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                if (wanted.isNotEmpty()) permissions.launch(wanted.toTypedArray()) else paired = pairedDevices()
            }
            LaunchedEffect(Unit) { askPermissions() }
            // Pick up headphones paired in Android settings since the app opened.
            LaunchedEffect(tab) {
                if (tab == Tab.Devices) {
                    bluetooth = hasBluetooth()
                    paired = pairedDevices()
                }
            }
            // Back from another tab returns Home before it leaves the app.
            BackHandler(enabled = tab != Tab.Home && overlay == null) { tab = Tab.Home }

            val actions = remember {
                HomeActions(
                    start = {
                        val address = app.headset.state.value.address ?: pairedDevices().firstOrNull()?.address
                        if (address != null) startService(address) else tab = Tab.Devices
                    },
                    stop = { stopService() },
                    requestMediaAccess = {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    togglePhonePlayback = { app.demoTransport?.invoke(0) ?: app.nowPlaying.togglePlayback() },
                    skipPhoneTrack = { next -> app.demoTransport?.invoke(if (next) 1 else -1) ?: app.nowPlaying.skip(next) },
                    openPlayer = { pkg ->
                        pkg?.let { packageManager.getLaunchIntentForPackage(it) }?.let { startActivity(it) }
                    },
                    openBattery = { overlay = "battery" },
                    openLog = { overlay = "log" },
                )
            }

            val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            val pad = PaddingValues(start = 18.dp, end = 18.dp, top = top + 10.dp, bottom = NavBarHeight + bottom + 20.dp)

            AmbientBackground {
              Box(Modifier.fillMaxSize()) {
                Crossfade(tab, animationSpec = tween(220), label = "tab") { t ->
                    when (t) {
                        Tab.Home -> HomeScreen(h, track, phone.access, sources, app.headset, app.history, actions, pad)
                        Tab.Sound -> SoundScreen(h, app.headset, pad)
                        Tab.Devices -> DevicesScreen(
                            h, app.headset, paired, { startService(it) }, { stopService() }, pad,
                            bluetoothAllowed = bluetooth,
                            onRequestBluetooth = {
                                // Once denied twice Android stops asking; send people to the app's settings instead.
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                    !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT) &&
                                    app.prefs.askedBluetooth
                                ) {
                                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
                                } else {
                                    app.prefs.askedBluetooth = true
                                    askPermissions()
                                }
                            },
                        )
                        Tab.Routines -> RoutinesScreen(
                            rules, h, app.headset, { rules = it; RulesStore.save(this@MainActivity, it); app.headset.reloadRules() },
                            sources = sources,
                            onSources = { sources = it; app.prefs.sourceFilter = it; app.headset.reloadSourceFilter() },
                            seenApps = app.prefs.seenApps,
                            mediaAccess = phone.access,
                            onRequestAccess = actions.requestMediaAccess,
                            contentPadding = pad,
                        )
                    }
                }
                // Keeps scrolled content from running under the clock and status icons.
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(top + 14.dp)
                        .background(Brush.verticalGradient(listOf(Ink.Bg.copy(alpha = 0.78f), Color.Transparent))),
                )
                NavBar(tab, { tab = it }, Modifier.align(Alignment.BottomCenter))

                AnimatedVisibility(
                    overlay != null,
                    enter = slideInVertically(tween(280)) { it / 8 } + fadeIn(tween(240)),
                    exit = slideOutVertically(tween(220)) { it / 8 } + fadeOut(tween(180)),
                ) {
                    // Keep drawing the last overlay while it animates out.
                    var shown by remember { mutableStateOf(overlay) }
                    if (overlay != null) shown = overlay
                    BackHandler { overlay = null }
                    Box(Modifier.fillMaxSize().background(Ink.Bg)) {
                        when (shown) {
                            "battery" -> BatteryScreen(h, app.history, onReset = app.headset::resetBatteryHistory) { overlay = null }
                            "log" -> DebugScreen(app.headset) { overlay = null }
                        }
                    }
                }
              }
            }
        }
    }
}
