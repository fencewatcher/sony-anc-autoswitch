package com.fencewatcher.sonyanc.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.provider.Settings
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.fencewatcher.sonyanc.SonyAncApp
import com.fencewatcher.sonyanc.data.NowPlayingMonitor
import com.fencewatcher.sonyanc.data.Settings as AppSettings
import com.fencewatcher.sonyanc.device.HeadphoneController
import com.fencewatcher.sonyanc.rules.RulesStore
import com.fencewatcher.sonyanc.service.AncService
import com.fencewatcher.sonyanc.ui.screens.BatteryHistoryScreen
import com.fencewatcher.sonyanc.ui.screens.DebugScreen
import com.fencewatcher.sonyanc.ui.screens.DevicesScreen
import com.fencewatcher.sonyanc.ui.screens.HomeScreen
import com.fencewatcher.sonyanc.ui.screens.PairedHeadphone
import com.fencewatcher.sonyanc.ui.screens.RoutinesScreen
import com.fencewatcher.sonyanc.ui.screens.SoundScreen
import com.fencewatcher.sonyanc.ui.theme.SonyTheme
import com.fencewatcher.sonyanc.ui.theme.Surface

class MainActivity : ComponentActivity() {

    private lateinit var controller: HeadphoneController
    private lateinit var nowPlaying: NowPlayingMonitor
    private var permissionsGranted by mutableStateOf(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        permissionsGranted = hasPermissions()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = (application as SonyAncApp).controller
        nowPlaying = (application as SonyAncApp).nowPlaying
        permissionsGranted = hasPermissions()
        if (!permissionsGranted) permissionLauncher.launch(requiredPermissions())

        setContent {
            SonyTheme {
                AppRoot(
                    controller = controller,
                    nowPlaying = nowPlaying,
                    permissionsGranted = permissionsGranted,
                    requestPermissions = { permissionLauncher.launch(requiredPermissions()) },
                    startService = ::startService,
                    stopService = ::stopService,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        nowPlaying.refreshAccess()
        permissionsGranted = hasPermissions()
    }

    private fun hasPermissions(): Boolean =
        requiredPermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    private fun requiredPermissions(): Array<String> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(Manifest.permission.BLUETOOTH_CONNECT)
            add(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }.toTypedArray()

    private fun startService(address: String) {
        val intent = Intent(this, AncService::class.java)
            .setAction(AncService.ACTION_START)
            .putExtra(AncService.EXTRA_ADDRESS, address)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopService() {
        val intent = Intent(this, AncService::class.java).setAction(AncService.ACTION_STOP)
        ContextCompat.startForegroundService(this, intent)
    }
}

private enum class Tab(val label: String) {
    HOME("Home"),
    SOUND("Sound"),
    DEVICES("Devices"),
    ROUTINES("Routines"),
}

@Composable
private fun DebugOverlay(controller: HeadphoneController) {
    val log by controller.log.collectAsState()
    DebugScreen(
        log = log,
        onClear = controller::clearLog,
        onSendRaw = controller::sendRaw,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppRoot(
    controller: HeadphoneController,
    nowPlaying: NowPlayingMonitor,
    permissionsGranted: Boolean,
    requestPermissions: () -> Unit,
    startService: (String) -> Unit,
    stopService: () -> Unit,
) {
    val context = LocalContext.current
    val state by controller.state.collectAsState()
    val media by nowPlaying.state.collectAsState()
    val settings = remember { AppSettings(context) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var overlay by rememberSaveable { mutableStateOf<String?>(null) }
    var paired by remember { mutableStateOf(scanPaired(context)) }
    var rules by remember { mutableStateOf(RulesStore.load(context)) }

    LaunchedEffect(permissionsGranted) {
        paired = scanPaired(context)
        if (state.address == null && paired.isNotEmpty()) {
            controller.selectDevice(paired.first().address)
        }
    }

    BackHandler(enabled = overlay != null) { overlay = null }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    fun startWithPermissions(address: String?) {
        if (address == null) {
            toast("Choose the headphones in Devices first")
            return
        }
        if (!permissionsGranted) {
            requestPermissions()
            toast("Bluetooth permission is required")
            return
        }
        startService(address)
    }

    if (overlay != null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(if (overlay == "battery") "Battery history" else "Frame log")
                    },
                    navigationIcon = {
                        IconButton(onClick = { overlay = null }) {
                            Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                        navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when (overlay) {
                    "battery" -> BatteryHistoryScreen(
                        address = state.address ?: settings.selectedAddress ?: "",
                    )
                    "debug" -> DebugOverlay(controller)
                }
            }
        }
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = Surface) {
                Tab.entries.forEachIndexed { index, item ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = {
                            Icon(
                                when (item) {
                                    Tab.HOME -> Icons.Rounded.Home
                                    Tab.SOUND -> Icons.Rounded.GraphicEq
                                    Tab.DEVICES -> Icons.Rounded.Devices
                                    Tab.ROUTINES -> Icons.Rounded.AutoAwesome
                                },
                                contentDescription = item.label,
                            )
                        },
                        label = { Text(item.label) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        when (Tab.entries[tab]) {
            Tab.HOME -> HomeScreen(
                state = state,
                nowPlaying = media,
                onRequestMediaAccess = {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                },
                onTogglePlayback = nowPlaying::togglePlayback,
                onToggleHeadsetPlayback = controller::togglePlayback,
                onOpenPlayer = { packageName ->
                    packageName?.let { pkg ->
                        context.packageManager.getLaunchIntentForPackage(pkg)?.let {
                            context.startActivity(it)
                        }
                    }
                },
                onStart = { startWithPermissions(state.address ?: paired.firstOrNull()?.address) },
                onStop = stopService,
                onRetry = controller::reconnectNow,
                onMode = controller::setMode,
                onTogglePause = { controller.toggleAutomations() },
                onPowerOff = controller::powerOff,
                onBatteryHistory = { overlay = "battery" },
                onOpenDebug = { overlay = "debug" },
                modifier = modifier,
            )
            Tab.SOUND -> SoundScreen(
                state = state,
                onMode = controller::setMode,
                onAmbientLevel = controller::setAmbientLevel,
                onVoicePassthrough = controller::setVoicePassthrough,
                onAutoAmbient = controller::setAutoAmbient,
                onAdaptiveSensitivity = controller::setAdaptiveSensitivity,
                onEqPreset = controller::setEqPreset,
                onEqBands = { controller.setEqBands(state.eq?.presetId ?: 0xA0, it) },
                onSpeakToChat = controller::setSpeakToChat,
                onPauseTakenOff = controller::setPauseWhenTakenOff,
                onDsee = controller::setDsee,
                onBgm = controller::setBgm,
                onUpmix = controller::setUpmix,
                onConnectionPriority = controller::setConnectionPriority,
                onAutoPower = controller::setAutoPower,
                onVoiceGuidance = controller::setVoiceGuidance,
                modifier = modifier,
            )
            Tab.DEVICES -> DevicesScreen(
                state = state,
                paired = paired,
                onRefreshPaired = {
                    paired = scanPaired(context)
                    if (paired.isEmpty()) toast("No paired WH-1000XM6 found")
                },
                onSelectDevice = { address ->
                    if (state.running) controller.start(address) else {
                        controller.selectDevice(address)
                        settings.selectedAddress = address
                    }
                },
                onRefreshMultipoint = controller::refreshDevices,
                onSwitchSource = controller::switchSource,
                onUnpair = controller::unpair,
                onFixPlayback = controller::setFixPlayback,
                onPairingMode = controller::setPairingMode,
                onConnectionPriority = controller::setConnectionPriority,
                modifier = modifier,
            )
            Tab.ROUTINES -> RoutinesScreen(
                state = state,
                rules = rules,
                onTogglePause = { controller.toggleAutomations() },
                onRulesChange = { next ->
                    rules = next
                    RulesStore.save(context, next)
                    controller.reloadRules()
                },
                onQuickAccessSlot = controller::setQuickAccessSlot,
                modifier = modifier,
            )
        }
    }
}

@SuppressLint("MissingPermission")
private fun scanPaired(context: android.content.Context): List<PairedHeadphone> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT,
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return emptyList()
    }
    val adapter = BluetoothAdapter.getDefaultAdapter() ?: return emptyList()
    if (!adapter.isEnabled) return emptyList()
    return adapter.bondedDevices.orEmpty().mapNotNull { device ->
        val advertised = runCatching { device.name }.getOrNull().orEmpty()
        val alias = runCatching {
            device.javaClass.getMethod("getAlias").invoke(device) as? String
        }.getOrNull().orEmpty()
        val display = alias.ifBlank { advertised }
        val haystack = "$display $advertised"
        if (haystack.contains("WH-1000XM", ignoreCase = true) &&
            !haystack.contains("XM5", ignoreCase = true)
        ) {
            PairedHeadphone(display.ifBlank { advertised }, device.address)
        } else {
            null
        }
    }.sortedBy { it.name.lowercase() }
}
