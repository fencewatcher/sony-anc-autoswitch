package com.fencewatcher.sonyanc.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.fencewatcher.sonyanc.data.ActivityDetector
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.data.MediaPlaybackMonitor
import com.fencewatcher.sonyanc.data.Settings
import com.fencewatcher.sonyanc.protocol.Commands
import com.fencewatcher.sonyanc.protocol.DeviceEvent
import com.fencewatcher.sonyanc.protocol.FrameEvents
import com.fencewatcher.sonyanc.protocol.MdrFrame
import com.fencewatcher.sonyanc.protocol.MdrRequest
import com.fencewatcher.sonyanc.protocol.MdrTable
import com.fencewatcher.sonyanc.protocol.NoiseMode
import com.fencewatcher.sonyanc.protocol.NoiseState
import com.fencewatcher.sonyanc.protocol.Payloads
import com.fencewatcher.sonyanc.rules.ActionType
import com.fencewatcher.sonyanc.rules.AutoPowerMode
import com.fencewatcher.sonyanc.rules.Rule
import com.fencewatcher.sonyanc.rules.RuleContext
import com.fencewatcher.sonyanc.rules.RuleEngine
import com.fencewatcher.sonyanc.rules.RuleMode
import com.fencewatcher.sonyanc.rules.RulesStore
import com.fencewatcher.sonyanc.rules.Trigger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * Owns the headset link and every piece of state the UI shows.
 *
 * One instance lives for the process (created by [SonyAncApp]); the foreground
 * service only starts/stops it and renders a notification. That removes the
 * broadcast protocol that used to carry dozens of extras between the service and
 * the activity, and gives both one authoritative snapshot.
 */
@SuppressLint("MissingPermission")
class HeadphoneController(context: Context) {

    private val appContext = context.applicationContext
    private val settings = Settings(appContext)
    private val btManager = appContext.getSystemService(BluetoothManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(
        HeadphoneState(
            automationsPaused = settings.automationsPaused,
            address = settings.selectedAddress,
        ),
    )
    val state: StateFlow<HeadphoneState> = _state.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log.asStateFlow()

    private var link: MdrLink? = null
    private var framesJob: Job? = null
    private var connectionJob: Job? = null
    private var pollJob: Job? = null
    private var slowPollJob: Job? = null
    private var trackPollJob: Job? = null
    private val queryMutex = Mutex()

    private var connector: BluetoothConnector? = null
    private var mediaMonitor: MediaPlaybackMonitor? = null
    private var activityDetector: ActivityDetector? = null

    private var rules: List<Rule> = RulesStore.load(appContext)
    private var failures = 0
    private var connectInProgress = false
    private var devicePresent: Boolean? = null
    private var lastAclReconnectAt = 0L
    private var powerOffRequested = false
    private var poweredOffByUs = false
    private var batteryLowFired = false
    private var playbackSupported = false

    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val aclCooldownMs = 2_000L
    private val absentRetryMs = 30_000L
    private val maxRetries = 3

    private val aclReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return

            if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_OFF -> {
                        devicePresent = false
                        link?.close()
                        link = null
                        if (_state.value.running) {
                            update {
                                it.copy(
                                    status = ConnectionStatus.WAITING,
                                    statusMessage = "Waiting — Bluetooth is off",
                                )
                            }
                            startSlowPoll()
                        }
                    }
                    BluetoothAdapter.STATE_ON -> {
                        if (!_state.value.running) return
                        devicePresent = null
                        failures = 0
                        update {
                            it.copy(
                                status = ConnectionStatus.CONNECTING,
                                statusMessage = "Bluetooth on — connecting…",
                            )
                        }
                        ensureConnecting()
                    }
                }
                return
            }

            @Suppress("DEPRECATION")
            val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                ?: return
            val address = _state.value.address ?: return
            if (device.address != address) return
            when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    devicePresent = true
                    if (poweredOffByUs) return
                    if (!_state.value.running || connectInProgress) return
                    if (link != null) return
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastAclReconnectAt < aclCooldownMs) return
                    lastAclReconnectAt = now
                    failures = 0
                    // If the supervisor is already in a connect attempt or a
                    // short backoff, let it finish. A sleeping loop is the only
                    // case where a fresh job is needed.
                    slowPollJob?.cancel()
                    slowPollJob = null
                    ensureConnecting()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    devicePresent = false
                    poweredOffByUs = false
                    if (!_state.value.running) return
                    // ACL loss invalidates the RFCOMM socket even if its read
                    // loop has not noticed yet.
                    link?.close()
                    link = null
                    update {
                        it.copy(
                            status = ConnectionStatus.WAITING,
                            statusMessage = "Waiting — headphones powered off",
                        )
                    }
                    if (connectInProgress) {
                        // The in-flight attempt will see devicePresent == false
                        // and close whatever socket it manages to open.
                        return
                    }
                    startSlowPoll()
                }
            }
        }
    }

    init {
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                aclReceiver,
                IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                    addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                },
                ContextCompat.RECEIVER_EXPORTED,
            )
        }
    }

    // ---- Lifecycle ----

    fun start(address: String) {
        val current = _state.value
        if (current.running && current.address == address) {
            devicePresent = null
            ensureConnecting()
            return
        }
        if (current.running) {
            // Switching devices while running: tear the old link down before the
            // loop starts on the new address.
            connectionJob?.cancel()
            connectionJob = null
            slowPollJob?.cancel()
            slowPollJob = null
            framesJob?.cancel()
            framesJob = null
            link?.close()
            link = null
        }
        failures = 0
        powerOffRequested = false
        poweredOffByUs = false
        devicePresent = null
        BatteryHistory.ensureLoaded(appContext)
        settings.selectedAddress = address
        _state.update {
            it.copy(
                running = true,
                address = address,
                status = ConnectionStatus.CONNECTING,
                statusMessage = "Connecting…",
                name = null,
                battery = null,
                charging = null,
                batteryUpdatedAt = null,
                batteryEstimate = "--",
                batteryEstimateReliable = null,
                batteryEstimateLowMinutes = null,
                batteryEstimateHighMinutes = null,
                batteryEstimateObservedMinutes = null,
                batteryRatePerHour = null,
                codec = null,
                ldac = null,
                eq = null,
                wearCode = null,
                worn = null,
                dsee = null,
                upscalingStatus = null,
                upscalingEffect = null,
                leAudio = null,
            )
        }
        startMediaMonitor()
        syncActivityMonitor()
        ensureConnecting()
    }

    /** Remember a device for the next Start without starting anything. */
    fun selectDevice(address: String) {
        if (_state.value.running) return
        settings.selectedAddress = address
        _state.update { it.copy(address = address) }
    }

    fun stop() {
        _state.update {
            it.copy(
                running = false,
                status = ConnectionStatus.STOPPED,
                statusMessage = "Stopped",
                battery = null,
                charging = null,
                batteryUpdatedAt = null,
                batteryEstimate = "--",
                batteryEstimateReliable = null,
                batteryEstimateLowMinutes = null,
                batteryEstimateHighMinutes = null,
                batteryEstimateObservedMinutes = null,
                batteryRatePerHour = null,
                noise = null,
                wearCode = null,
                worn = null,
                codec = null,
                ldac = null,
                eq = null,
                eqBusy = false,
                name = null,
                headsetTrack = null,
                headsetPlaybackStatus = null,
                autoPower = null,
                speakToChat = null,
                speakToChatSensitivity = null,
                speakToChatTimeout = null,
                pauseWhenTakenOff = null,
                dsee = null,
                bgm = null,
                upmix = null,
                connectionSoundQuality = null,
                voiceGuidance = null,
                upscalingStatus = null,
                upscalingEffect = null,
                quickAccess = com.fencewatcher.sonyanc.protocol.QuickAccessState(null, null),
                peripherals = emptyList(),
                peripheralSupported = null,
                playbackFixed = null,
                pairingMode = null,
                multiStatus = null,
                leAudio = null,
            )
        }
        connectionJob?.cancel()
        connectionJob = null
        slowPollJob?.cancel()
        slowPollJob = null
        pollJob?.cancel()
        pollJob = null
        trackPollJob?.cancel()
        trackPollJob = null
        framesJob?.cancel()
        framesJob = null
        link?.close()
        link = null
        mediaMonitor?.stop()
        mediaMonitor = null
        stopActivityMonitor()
        devicePresent = null
    }

    fun toggleAutomations(): Boolean {
        val paused = !_state.value.automationsPaused
        settings.automationsPaused = paused
        _state.update { it.copy(automationsPaused = paused) }
        return paused
    }

    fun setAutomationsPaused(paused: Boolean) {
        settings.automationsPaused = paused
        _state.update { it.copy(automationsPaused = paused) }
    }

    fun reloadRules() {
        rules = RulesStore.load(appContext)
        syncActivityMonitor()
    }

    fun reconnectNow() {
        if (!_state.value.running) return
        failures = 0
        lastAclReconnectAt = 0L
        poweredOffByUs = false
        devicePresent = null
        link?.close()
        link = null
        connectionJob?.cancel()
        connectionJob = null
        _state.update {
            it.copy(status = ConnectionStatus.CONNECTING, statusMessage = "Retrying…")
        }
        ensureConnecting()
    }

    // ---- Connection ----

    private fun ensureConnecting() {
        if (!_state.value.running) return
        if (connectionJob?.isActive == true) return
        connectionJob = scope.launch { connectLoop() }
    }

    private suspend fun connectLoop() {
        failures = 0
        while (scope.isActive && _state.value.running) {
            val address = _state.value.address ?: return
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                _state.update {
                    it.copy(status = ConnectionStatus.ERROR, statusMessage = "No Bluetooth adapter")
                }
                return
            }
            if (!adapter.isEnabled) {
                _state.update {
                    it.copy(status = ConnectionStatus.ERROR, statusMessage = "Bluetooth is off")
                }
                startSlowPoll()
                return
            }

            val device = adapter.getRemoteDevice(address)
            val name = bluetoothDisplayName(device)
            if (name.contains("XM5", ignoreCase = true)) {
                _state.update {
                    it.copy(
                        status = ConnectionStatus.ERROR,
                        statusMessage = "WH-1000XM5 is not supported — this app is XM6 only",
                    )
                }
                return
            }
            val conn = connector ?: BluetoothConnector(adapter, btManager).also { connector = it }

            val present = devicePresent == true ||
                runCatching { conn.isDevicePresent(device) }.getOrDefault(false)
            devicePresent = present
            if (!present) {
                // Do not page a headset that is off. ACL_CONNECTED will wake
                // this loop when it comes back; the slow poll is only a
                // watchdog for missed broadcasts.
                enterWaiting("Waiting — headphones off")
                return
            }

            connectInProgress = true
            try {
                update { it.copy(status = ConnectionStatus.CONNECTING, statusMessage = "Connecting…") }
                try {
                    if (adapter.isDiscovering) {
                        adapter.cancelDiscovery()
                        delay(400)
                    }
                } catch (_: Exception) {
                }

                val socket = connectOrThrow(device, if (failures == 0) 8_000L else 4_000L)
                if (!_state.value.running || devicePresent == false) {
                    runCatching { socket.close() }
                    if (!_state.value.running) return
                    enterWaiting("Waiting — headphones off")
                    return
                }

                val newLink = MdrLink(
                    socket = socket,
                    scope = scope,
                    onLog = ::appendLog,
                )
                link = newLink
                framesJob?.cancel()
                framesJob = scope.launch { newLink.frames.collect { frame -> runCatching { handleFrame(frame) } } }
                newLink.start()

                failures = 0
                connectInProgress = false
                slowPollJob?.cancel()
                slowPollJob = null
                _state.update {
                    it.copy(
                        status = ConnectionStatus.CONNECTED,
                        statusMessage = "Connected",
                        name = name,
                        batteryEstimate = estimateText(),
                        batteryEstimateReliable = estimateReliable(),
                        batteryEstimateLowMinutes = null,
                        batteryEstimateHighMinutes = null,
                        batteryEstimateObservedMinutes = null,
                        batteryRatePerHour = null,
                    )
                }
                appendLog("connected to $name")

                // Refresh the remote name once the link is up; some stacks keep
                // serving the bonded cache until an SDP lookup nudges them.
                runCatching { device.fetchUuidsWithSdp() }
                scope.launch {
                    delay(1_500)
                    val fresh = bluetoothDisplayName(device)
                    if (fresh.isNotBlank() && fresh != _state.value.name && link === newLink) {
                        update { it.copy(name = fresh) }
                    }
                }

                delay(150)
                // Keep the supervisor free while the first loud queryAll runs.
                // Otherwise a disconnect during those 25 stop-and-wait
                // requests would not be noticed until the whole burst ended.
                val initJob = scope.launch {
                    try {
                        handshake(newLink)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                    }
                    if (link === newLink && _state.value.running) queryAll()
                    if (link === newLink && _state.value.running) {
                        startPolling()
                        startTrackPolling()
                        runAutomation(Trigger.DEVICE_CONNECTED)
                    }
                }

                newLink.awaitClosed()
                initJob.cancel()

                framesJob?.cancel()
                framesJob = null
                if (link === newLink) link = null
                pollJob?.cancel()
                pollJob = null
                trackPollJob?.cancel()
                trackPollJob = null
                resetLinkReadouts()

                if (!_state.value.running) return

                if (powerOffRequested) {
                    powerOffRequested = false
                    poweredOffByUs = true
                    devicePresent = false
                    update {
                        it.copy(
                            status = ConnectionStatus.WAITING,
                            statusMessage = "Waiting — headphones powered off",
                        )
                    }
                    startSlowPoll()
                    return
                }

                runAutomation(Trigger.DEVICE_DISCONNECTED)

                val stillPresent = runCatching { conn.isDevicePresent(device) }.getOrDefault(false)
                devicePresent = stillPresent
                if (!stillPresent) {
                    failures = 0
                    enterWaiting("Waiting — headphones off")
                    return
                }

                failures += 1
                if (failures >= maxRetries) {
                    enterWaiting("Waiting — can't reach headphones")
                    return
                }
                val wait = if (failures == 1) 600L else retryDelay(failures)
                update {
                    it.copy(
                        status = ConnectionStatus.CONNECTING,
                        statusMessage = "Reconnecting in ${wait / 1000}s…",
                    )
                }
                delay(wait)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                connectInProgress = false
                if (!_state.value.running) return

                val presentNow = runCatching { conn.isDevicePresent(device) }.getOrDefault(false)
                devicePresent = presentNow
                if (!presentNow) {
                    failures = 0
                    enterWaiting("Waiting — headphones off")
                    return
                }

                failures += 1
                if (failures >= maxRetries) {
                    enterWaiting("Waiting — can't reach headphones")
                    return
                }
                val wait = if (failures == 1) 500L else retryDelay(failures)
                val reason = (e.message ?: e.javaClass.simpleName).take(60)
                update {
                    it.copy(
                        status = ConnectionStatus.CONNECTING,
                        statusMessage = "Reconnecting in ${wait / 1000}s — $reason",
                    )
                }
                delay(wait)
            } finally {
                connectInProgress = false
            }
        }
    }

    private fun enterWaiting(message: String) {
        update {
            it.copy(
                status = ConnectionStatus.WAITING,
                statusMessage = message,
            )
        }
        startSlowPoll()
    }

    private suspend fun connectOrThrow(device: BluetoothDevice, profileTimeoutMs: Long) =
        (connector ?: BluetoothConnector(BluetoothAdapter.getDefaultAdapter()!!, btManager))
            .connect(device, profileTimeoutMs)

    private fun retryDelay(failures: Int): Long {
        val shift = (failures - 1).coerceIn(0, 4)
        return 3_000L * (1L shl shift)
    }

    private fun startSlowPoll() {
        slowPollJob?.cancel()
        slowPollJob = scope.launch {
            while (scope.isActive && _state.value.running && link == null) {
                delay(absentRetryMs)
                if (!scope.isActive || !_state.value.running || link != null) break
                if (connectionJob?.isActive == true) continue
                if (powerOffRequested || poweredOffByUs) continue
                // This probe opens no socket. If the headphones are still off,
                // there is nothing to page; ACL_CONNECTED will wake us first.
                if (!deviceIsPresentNow()) continue
                failures = 0
                ensureConnecting()
            }
        }
    }

    private fun deviceIsPresentNow(): Boolean {
        if (devicePresent == false) return false
        val address = _state.value.address ?: return false
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return false
        if (!adapter.isEnabled) return false
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull() ?: return false
        val conn = connector ?: BluetoothConnector(adapter, btManager).also { connector = it }
        return runCatching { conn.isDevicePresent(device) }.getOrDefault(false)
    }

    private suspend fun handshake(newLink: MdrLink) {
        newLink.request(Commands.protocolInfo(), attempts = 1)
        newLink.request(Commands.supportFunctions(), attempts = 1)
        newLink.request(Commands.battery(), attempts = 1)
        newLink.request(Commands.noiseGet(), attempts = 1)
        newLink.request(Commands.eqGet(), attempts = 1)
    }

    private suspend fun queryAll() {
        if (!queryMutex.tryLock()) return
        try {
            val requests = listOf(
                Commands.battery(),
                Commands.noiseGet(),
                Commands.autoPowerGet(),
                Commands.speakToChatGet(),
                Commands.pauseWhenTakenOffGet(),
                Commands.speakToChatConfigGet(),
                Commands.dseeGet(),
                Commands.bgmGet(),
                Commands.upmixGet(),
                Commands.connectionModeGet(),
                Commands.codecGet(),
                Commands.upscalingStatusGet(),
                Commands.wearGet(),
                Commands.leAudioGet(),
                Commands.quickAccessEnabledGet(),
                Commands.quickAccessFunctionsGet(),
                Commands.eqGet(),
                Commands.peripheralCapability(),
                Commands.deviceList(),
                Commands.musicHandoverGet(),
                Commands.sourceSwitchGet(),
                Commands.pairingModeGet(),
                Commands.voiceGuidanceGet(),
                Commands.playbackMetadataGet(),
                Commands.playbackStatusGet(),
            )
            for (request in requests) {
                if (link == null) return
                link?.request(request, attempts = 1)
            }
        } finally {
            queryMutex.unlock()
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (scope.isActive && _state.value.running && link != null) {
                delay(60_000)
                if (!scope.isActive || link == null) break
                if (!queryMutex.tryLock()) continue
                try {
                    val requests = listOf(
                        Commands.battery(),
                        Commands.codecGet(),
                        Commands.wearGet(),
                        Commands.leAudioGet(),
                        Commands.quickAccessEnabledGet(),
                        Commands.quickAccessFunctionsGet(),
                        Commands.upscalingStatusGet(),
                        Commands.playbackMetadataGet(),
                        Commands.playbackStatusGet(),
                    )
                    for (request in requests) {
                        if (link == null) break
                        link?.request(request, attempts = 1)
                    }
                } finally {
                    queryMutex.unlock()
                }
            }
        }
    }

    private fun startTrackPolling() {
        trackPollJob?.cancel()
        trackPollJob = scope.launch {
            while (scope.isActive && _state.value.running && link != null) {
                delay(15_000)
                if (!scope.isActive || link == null) break
                if (!playbackSupported) break
                link?.request(Commands.playbackMetadataGet(), attempts = 1)
                link?.request(Commands.playbackStatusGet(), attempts = 1)
            }
        }
    }

    private fun resetLinkReadouts() {
        _state.update {
            it.copy(
                codec = null,
                ldac = null,
                wearCode = null,
                worn = null,
                noise = null,
                eq = null,
                leAudio = null,
                upscalingStatus = null,
                upscalingEffect = null,
                headsetTrack = null,
                headsetPlaybackStatus = null,
            )
        }
        playbackSupported = false
    }

    // ---- Incoming frames ----

    private fun handleFrame(frame: MdrFrame) {
        for (event in FrameEvents.decode(frame)) applyEvent(event)
    }

    private fun applyEvent(event: DeviceEvent) {
        when (event) {
            is DeviceEvent.Battery -> {
                _state.update {
                    it.copy(
                        battery = event.level,
                        charging = event.charging == 1,
                        batteryUpdatedAt = System.currentTimeMillis(),
                    )
                }
                val address = _state.value.address
                if (address != null) {
                    BatteryHistory.record(
                        appContext,
                        address,
                        event.level,
                        BatteryHistory.SOURCE_MDR,
                        batteryContext(),
                        event.charging,
                    )
                    applyEstimate()
                }
                val low = event.level < 20
                if (low && !batteryLowFired) {
                    batteryLowFired = true
                    scope.launch { runAutomation(Trigger.BATTERY_LOW) }
                } else if (!low) {
                    batteryLowFired = false
                }
            }
            is DeviceEvent.Noise -> {
                _state.update { it.copy(noise = event.state) }
                applyEstimate()
            }
            is DeviceEvent.Equalizer -> _state.update { it.copy(eq = event.reading) }
            is DeviceEvent.AutoPower -> _state.update { it.copy(autoPower = event.mode) }
            is DeviceEvent.PauseWhenTakenOff -> _state.update { it.copy(pauseWhenTakenOff = event.on) }
            is DeviceEvent.SpeakToChat -> _state.update { it.copy(speakToChat = event.on) }
            is DeviceEvent.SpeakToChatConfig -> _state.update {
                it.copy(
                    speakToChatSensitivity = event.sensitivity,
                    speakToChatTimeout = event.timeout,
                )
            }
            is DeviceEvent.QuickAccessEnabled -> _state.update {
                it.copy(quickAccess = it.quickAccess.copy(enabled = event.on))
            }
            is DeviceEvent.QuickAccessFunctions -> _state.update {
                it.copy(quickAccess = it.quickAccess.copy(functions = event.functions))
            }
            is DeviceEvent.Dsee -> _state.update { it.copy(dsee = event.on) }
            is DeviceEvent.Bgm -> _state.update { it.copy(bgm = event.on) }
            is DeviceEvent.Upmix -> _state.update { it.copy(upmix = event.on) }
            is DeviceEvent.ConnectionPriority -> _state.update {
                it.copy(connectionSoundQuality = event.soundQuality)
            }
            is DeviceEvent.LeAudio -> _state.update { it.copy(leAudio = event.on) }
            is DeviceEvent.Codec -> _state.update {
                it.copy(codec = event.id, ldac = event.id == 0x10)
            }
            is DeviceEvent.Upscaling -> _state.update {
                it.copy(upscalingEffect = event.effect, upscalingStatus = event.status)
            }
            is DeviceEvent.VoiceGuidance -> _state.update { it.copy(voiceGuidance = event.level) }
            is DeviceEvent.Wear -> applyWear(event.code)
            DeviceEvent.WearHint -> scope.launch {
                link?.request(Commands.wearGet(), attempts = 1)
            }
            is DeviceEvent.DeviceList -> _state.update {
                it.copy(peripherals = event.devices, peripheralSupported = true)
            }
            DeviceEvent.PeripheralSupported -> _state.update {
                it.copy(peripheralSupported = true)
            }
            is DeviceEvent.PlaybackFixed -> _state.update { it.copy(playbackFixed = event.fixed) }
            is DeviceEvent.SourceSwitch -> {
                val name = _state.value.peripherals.firstOrNull { it.mac == event.result.targetMac }?.name
                    ?: event.result.targetMac
                _state.update {
                    it.copy(
                        multiStatus = if (event.result.ok) {
                            "Switched to $name"
                        } else {
                            "Switch to $name refused (0x%02x)".format(event.result.result)
                        },
                    )
                }
                if (event.result.ok) scope.launch { requestDeviceList() }
            }
            is DeviceEvent.PairingMode -> _state.update { it.copy(pairingMode = event.active) }
            is DeviceEvent.HeadsetTrack -> {
                if (!playbackSupported) {
                    playbackSupported = true
                    startTrackPolling()
                }
                val metadata = event.metadata
                if (metadata.trackSettled) {
                    _state.update { it.copy(headsetTrack = metadata) }
                } else if (metadata.trackStatus == com.fencewatcher.sonyanc.protocol.NAME_NOTHING) {
                    _state.update { it.copy(headsetTrack = null) }
                }
            }
            is DeviceEvent.HeadsetPlayback -> {
                if (!playbackSupported) {
                    playbackSupported = true
                    startTrackPolling()
                }
                _state.update { it.copy(headsetPlaybackStatus = event.status) }
                applyMediaPlaying(event.status == 1)
            }
        }
    }

    private fun applyWear(code: Int) {
        val worn = code == 0x00
        val changed = worn != _state.value.worn
        _state.update { it.copy(wearCode = code, worn = worn) }
        applyEstimate()
        if (changed) {
            scope.launch {
                runAutomation(if (worn) Trigger.HEADPHONES_ON else Trigger.HEADPHONES_OFF)
            }
        }
    }

    // ---- Commands ----

    fun setMode(mode: NoiseMode) {
        val current = _state.value.noise
        val address = _state.value.address
        val level = current?.ambientLevel ?: settings.ambientLevel(address)
        val voice = current?.voicePassthrough ?: settings.voicePassthrough(address)
        val adaptive = current?.autoAmbient ?: settings.autoAmbient(address)
        val sensitivity = current?.adaptiveSensitivity ?: settings.adaptiveSensitivity(address)
        // Optimistic: the selector should react immediately, then the readback
        // confirms or corrects it.
        _state.update {
            it.copy(noise = NoiseState(mode, level, voice, adaptive, sensitivity))
        }
        scope.launch {
            link?.request(
                Commands.noiseSet(mode, level, voice, adaptive, sensitivity),
                attempts = 1,
            )
            link?.request(Commands.noiseGet(), attempts = 1)
        }
    }

    fun setAmbientLevel(level: Int) {
        val address = _state.value.address
        settings.setAmbientLevel(address, level)
        val current = _state.value.noise ?: return
        if (current.mode == NoiseMode.AMBIENT) {
            applyAmbient(level, current.voicePassthrough, current.autoAmbient, current.adaptiveSensitivity)
        }
    }

    fun setVoicePassthrough(on: Boolean) {
        settings.setVoicePassthrough(_state.value.address, on)
        val current = _state.value.noise ?: return
        if (current.mode == NoiseMode.AMBIENT) {
            applyAmbient(current.ambientLevel, on, current.autoAmbient, current.adaptiveSensitivity)
        }
    }

    fun setAutoAmbient(on: Boolean) {
        settings.setAutoAmbient(_state.value.address, on)
        val current = _state.value.noise ?: return
        if (current.mode == NoiseMode.AMBIENT) {
            applyAmbient(current.ambientLevel, current.voicePassthrough, on, current.adaptiveSensitivity)
        }
    }

    /** 0 standard, 1 high, 2 low. Applied immediately when ambient is active. */
    fun setAdaptiveSensitivity(value: Int) {
        val address = _state.value.address
        settings.setAdaptiveSensitivity(address, value)
        val current = _state.value.noise ?: return
        if (current.mode == NoiseMode.AMBIENT) {
            applyAmbient(current.ambientLevel, current.voicePassthrough, current.autoAmbient, value)
        }
    }

    private fun applyAmbient(level: Int, voice: Boolean, adaptive: Boolean, sensitivity: Int) {
        _state.update {
            it.copy(noise = NoiseState(NoiseMode.AMBIENT, level, voice, adaptive, sensitivity))
        }
        scope.launch {
            link?.request(
                Commands.noiseSet(NoiseMode.AMBIENT, level, voice, adaptive, sensitivity),
                attempts = 1,
            )
            link?.request(Commands.noiseGet(), attempts = 1)
        }
    }

    fun setEqPreset(presetId: Int) {
        scope.launch {
            _state.update { it.copy(eqBusy = true) }
            link?.request(Commands.eqSetPreset(presetId), attempts = 1)
            delay(120)
            link?.request(Commands.eqGet(), attempts = 1)
            _state.update { it.copy(eqBusy = false) }
        }
    }

    fun setEqBands(profileId: Int, bands: IntArray) {
        scope.launch {
            _state.update { it.copy(eqBusy = true) }
            link?.request(Commands.eqSetBands(profileId, bands), attempts = 1)
            delay(120)
            link?.request(Commands.eqGet(), attempts = 1)
            _state.update { it.copy(eqBusy = false) }
        }
    }

    fun setSpeakToChat(on: Boolean) = setFlag(Commands.speakToChatSet(on))
    fun setPauseWhenTakenOff(on: Boolean) = setFlag(Commands.pauseWhenTakenOffSet(on))
    fun setDsee(on: Boolean) = setFlag(Commands.dseeSet(on))
    fun setBgm(on: Boolean) = setFlag(Commands.bgmSet(on))
    fun setUpmix(on: Boolean) = setFlag(Commands.upmixSet(on))

    fun setConnectionPriority(soundQuality: Boolean) {
        scope.launch {
            link?.request(Commands.connectionModeSet(soundQuality), attempts = 1)
            delay(150)
            link?.request(Commands.connectionModeGet(), attempts = 1)
        }
    }

    fun setAutoPower(value: Int) {
        scope.launch {
            link?.request(Commands.autoPowerSet(value), attempts = 1)
            delay(120)
            link?.request(Commands.autoPowerGet(), attempts = 1)
        }
    }

    fun setVoiceGuidance(value: Int) {
        scope.launch {
            link?.request(Commands.voiceGuidanceSet(value), attempts = 2)
            delay(120)
            link?.request(Commands.voiceGuidanceGet(), attempts = 1)
        }
    }

    fun setQuickAccessSlot(index: Int, value: Int) {
        val current = _state.value.quickAccess.functions
            ?: intArrayOf(Commands.QA_NONE, Commands.QA_NONE)
        val size = max(2, current.size)
        val next = current.copyOf(size)
        next[index] = value
        scope.launch {
            link?.request(Commands.quickAccessFunctionsSet(next), attempts = 1)
            delay(150)
            link?.request(Commands.quickAccessFunctionsGet(), attempts = 1)
        }
    }

    fun refreshAll() {
        scope.launch { queryAll() }
    }

    fun refreshDevices() {
        scope.launch { requestDeviceList() }
    }

    private suspend fun requestDeviceList() {
        link?.request(Commands.deviceList(), attempts = 1)
    }

    fun switchSource(mac: String) {
        val request = Commands.sourceSwitchTo(mac) ?: return
        scope.launch {
            link?.request(request, attempts = 2)
            delay(400)
            requestDeviceList()
        }
    }

    fun unpair(mac: String) {
        val request = Commands.pairedDeviceAction(Commands.CONN_ACTION_UNPAIR, mac) ?: return
        scope.launch {
            link?.request(request, attempts = 2)
            delay(400)
            requestDeviceList()
        }
    }

    fun setPairingMode(enter: Boolean) {
        scope.launch {
            link?.request(Commands.pairingModeSet(enter), attempts = 2)
            delay(200)
            link?.request(Commands.pairingModeGet(), attempts = 1)
        }
    }

    fun setFixPlayback(fixed: Boolean) {
        scope.launch {
            link?.request(Commands.sourceSwitchSet(fixed), attempts = 2)
            delay(150)
            link?.request(Commands.sourceSwitchGet(), attempts = 1)
        }
    }

    fun powerOff() {
        powerOffRequested = true
        poweredOffByUs = true
        devicePresent = false
        scope.launch {
            link?.request(Commands.powerOff(), attempts = 1)
            // The headset closes the channel itself; this is the local safety
            // net so the supervisor cannot keep a half-dead link.
            delay(250)
            link?.close()
        }
    }

    fun sendRaw(hex: String, table: MdrTable): Boolean {
        val payload = parseHex(hex) ?: return false
        scope.launch {
            if (table == MdrTable.T1) link?.send(payload, table) else link?.send(payload, table)
        }
        return true
    }

    fun clearLog() {
        _log.value = emptyList()
    }

    private fun setFlag(request: MdrRequest) {
        scope.launch { link?.request(request, attempts = 1) }
    }

    // ---- Automations ----

    private suspend fun runAutomation(trigger: Trigger) {
        val snapshot = _state.value
        if (snapshot.automationsPaused || !snapshot.running || link == null) return
        val match = RuleEngine.firstMatch(
            rules,
            trigger,
            RuleContext(
                worn = snapshot.worn,
                batteryPercent = snapshot.battery,
                now = System.currentTimeMillis(),
            ),
        ) ?: return
        appendLog("rule: ${trigger.id} → ${RulesStore.describe(match)}")
        for (action in match.actions) executeAction(action)
        applyEstimate()
    }

    private suspend fun executeAction(action: com.fencewatcher.sonyanc.rules.Action) {
        val address = _state.value.address
        when (action.type) {
            ActionType.NONE -> Unit
            ActionType.SET_MODE -> {
                val target = when (action.mode) {
                    RuleMode.NC -> NoiseMode.NC
                    RuleMode.AMBIENT -> NoiseMode.AMBIENT
                    RuleMode.OFF -> NoiseMode.OFF
                }
                // Ask the headset, not the remembered state: the user may have
                // changed the mode on-device since the last poll, and a rule
                // should not fight a change it has not seen.
                val same = queryNoise()?.mode == target
                if (!same) {
                    val level = _state.value.noise?.ambientLevel
                        ?: settings.ambientLevel(address)
                    val voice = _state.value.noise?.voicePassthrough
                        ?: settings.voicePassthrough(address)
                    val adaptive = _state.value.noise?.autoAmbient
                        ?: settings.autoAmbient(address)
                    val sensitivity = _state.value.noise?.adaptiveSensitivity
                        ?: settings.adaptiveSensitivity(address)
                    link?.request(
                        Commands.noiseSet(target, level, voice, adaptive, sensitivity),
                        attempts = 1,
                    )
                    link?.request(Commands.noiseGet(), attempts = 1)
                }
            }
            ActionType.SET_AMBIENT_LEVEL -> {
                settings.setAmbientLevel(address, action.value)
                val current = _state.value.noise
                link?.request(
                    Commands.noiseSet(
                        NoiseMode.AMBIENT,
                        action.value,
                        current?.voicePassthrough ?: settings.voicePassthrough(address),
                        current?.autoAmbient ?: settings.autoAmbient(address),
                        current?.adaptiveSensitivity ?: settings.adaptiveSensitivity(address),
                    ),
                    attempts = 1,
                )
                link?.request(Commands.noiseGet(), attempts = 1)
            }
            ActionType.SET_EQ_PRESET -> {
                link?.request(Commands.eqSetPreset(action.presetId), attempts = 1)
                delay(120)
                link?.request(Commands.eqGet(), attempts = 1)
            }
            ActionType.SET_SPEAK_TO_CHAT ->
                link?.request(Commands.speakToChatSet(action.value != 0), attempts = 1)
            ActionType.SET_PAUSE_TAKEN_OFF ->
                link?.request(Commands.pauseWhenTakenOffSet(action.value != 0), attempts = 1)
            ActionType.SET_DSEE ->
                link?.request(Commands.dseeSet(action.value != 0), attempts = 1)
            ActionType.SET_BGM ->
                link?.request(Commands.bgmSet(action.value != 0), attempts = 1)
            ActionType.SET_UPMIX ->
                link?.request(Commands.upmixSet(action.value != 0), attempts = 1)
            ActionType.SET_VOICE_PASSTHROUGH -> {
                settings.setVoicePassthrough(address, action.value != 0)
                val current = _state.value.noise ?: return
                link?.request(
                    Commands.noiseSet(
                        NoiseMode.AMBIENT,
                        current.ambientLevel,
                        action.value != 0,
                        current.autoAmbient,
                        current.adaptiveSensitivity,
                    ),
                    attempts = 1,
                )
            }
            ActionType.SET_AUTO_AMBIENT -> {
                settings.setAutoAmbient(address, action.value != 0)
                val current = _state.value.noise ?: return
                link?.request(
                    Commands.noiseSet(
                        NoiseMode.AMBIENT,
                        current.ambientLevel,
                        current.voicePassthrough,
                        action.value != 0,
                        current.adaptiveSensitivity,
                    ),
                    attempts = 1,
                )
            }
            ActionType.SET_ADAPTIVE_SENSITIVITY -> {
                settings.setAdaptiveSensitivity(address, action.value)
                val current = _state.value.noise ?: return
                link?.request(
                    Commands.noiseSet(
                        NoiseMode.AMBIENT,
                        current.ambientLevel,
                        current.voicePassthrough,
                        current.autoAmbient,
                        action.value,
                    ),
                    attempts = 1,
                )
                link?.request(Commands.noiseGet(), attempts = 1)
            }
            ActionType.SET_AUTO_POWER -> {
                val value = if (action.power == AutoPowerMode.NEVER) {
                    Commands.AUTO_POWER_NEVER
                } else {
                    Commands.AUTO_POWER_WHEN_TAKEN_OFF
                }
                link?.request(Commands.autoPowerSet(value), attempts = 1)
            }
            ActionType.SET_VOICE_GUIDANCE -> {
                link?.request(Commands.voiceGuidanceSet(action.value), attempts = 1)
                delay(120)
                link?.request(Commands.voiceGuidanceGet(), attempts = 1)
            }
        }
    }

    fun togglePlayback() {
        val control = if (_state.value.headsetPlaybackStatus == 1) {
            Commands.PLAYBACK_CONTROL_PAUSE
        } else {
            Commands.PLAYBACK_CONTROL_PLAY
        }
        scope.launch {
            link?.request(Commands.playbackControl(control), attempts = 1)
            delay(120)
            link?.request(Commands.playbackStatusGet(), attempts = 1)
        }
    }

    private suspend fun queryNoise(): NoiseState? {
        val reply = link?.request(Commands.noiseGet(), attempts = 1) ?: return null
        val noise = Payloads.noise(reply) ?: return null
        _state.update { it.copy(noise = noise) }
        return noise
    }

    // ---- Media / activity ----

    private fun startMediaMonitor() {
        if (mediaMonitor != null) return
        mediaMonitor = MediaPlaybackMonitor(appContext) { playing -> onMediaChanged(playing) }
            .also { it.start() }
    }

    private fun onMediaChanged(playing: Boolean) {
        // When the headset reports the active source, it is authoritative:
        // the phone may be silent while a laptop is playing through the XM6.
        if (_state.value.headsetPlaybackStatus != null) return
        applyMediaPlaying(playing)
    }

    private fun applyMediaPlaying(playing: Boolean) {
        if (_state.value.mediaPlaying == playing) return
        _state.update { it.copy(mediaPlaying = playing, batteryEstimate = estimateText()) }
        if (_state.value.automationsPaused) return
        scope.launch {
            delay(300)
            link?.request(Commands.codecGet(), attempts = 1)
            runAutomation(if (playing) Trigger.PLAYBACK_START else Trigger.PLAYBACK_STOP)
        }
    }

    private fun syncActivityMonitor() {
        val wanted = rules.any { it.enabled && it.trigger in ACTIVITY_TRIGGERS }
        val running = _state.value.running
        if (wanted && running) startActivityMonitor() else stopActivityMonitor()
    }

    private fun startActivityMonitor() {
        if (activityDetector != null) return
        activityDetector = ActivityDetector(appContext) { activity ->
            val trigger = when (activity) {
                ActivityDetector.Activity.STILL -> Trigger.ACTIVITY_STILL
                ActivityDetector.Activity.WALK -> Trigger.ACTIVITY_WALK
                ActivityDetector.Activity.RUN -> Trigger.ACTIVITY_RUN
                ActivityDetector.Activity.VEHICLE -> Trigger.ACTIVITY_VEHICLE
            }
            scope.launch { runAutomation(trigger) }
        }.also { it.start() }
    }

    private fun stopActivityMonitor() {
        activityDetector?.stop()
        activityDetector = null
    }

    // ---- Helpers ----

    private fun update(transform: (HeadphoneState) -> HeadphoneState) {
        _state.update(transform)
    }

    private fun batteryContext(): Int {
        val snapshot = _state.value
        val modeBits = when (snapshot.noise?.mode) {
            NoiseMode.NC -> 1
            NoiseMode.AMBIENT -> 2
            NoiseMode.OFF -> 3
            null -> 0
        }
        return (if (snapshot.mediaPlaying) 1 else 0) or
            (if (snapshot.worn == true) 2 else 0) or
            (modeBits shl 2)
    }

    private fun estimateText(): String {
        val address = _state.value.address ?: return "--"
        return BatteryHistory.estimate(address, batteryContext())
            ?.let { BatteryHistory.format(it) }
            ?: "--"
    }

    private fun estimateReliable(): Boolean? {
        val address = _state.value.address ?: return null
        return BatteryHistory.estimate(address, batteryContext())?.reliable
    }

    private fun applyEstimate() {
        val address = _state.value.address ?: return
        val estimate = BatteryHistory.estimate(address, batteryContext())
        _state.update {
            it.copy(
                batteryEstimate = estimate?.let(BatteryHistory::format) ?: "--",
                batteryEstimateReliable = estimate?.reliable,
                batteryEstimateLowMinutes = estimate?.lowMinutes,
                batteryEstimateHighMinutes = estimate?.highMinutes,
                batteryEstimateObservedMinutes = estimate?.observedMinutes,
                batteryRatePerHour = estimate?.perHour,
            )
        }
    }

    /** Refresh the MDR battery on demand, e.g. when the UI comes back to the foreground. */
    fun refreshBattery() {
        val current = link ?: return
        scope.launch {
            queryMutex.withLock {
                current.request(Commands.battery(), attempts = 1)
            }
        }
    }

    /** Use the Bluetooth stack's coarse reading when MDR has none or is stale. */
    fun onSystemBattery(address: String, level: Int) {
        if (_state.value.address != address) return
        val now = System.currentTimeMillis()
        val lastMdr = _state.value.batteryUpdatedAt ?: 0L
        if (link != null && now - lastMdr < 10 * 60 * 1000) return
        _state.update {
            it.copy(
                battery = level,
                batteryUpdatedAt = now,
                batteryEstimate = it.batteryEstimate,
            )
        }
        applyEstimate()
    }

    private fun appendLog(line: String) {
        val stamp = clock.format(Date())
        _log.update { existing ->
            (existing + "$stamp  $line").takeLast(400)
        }
    }

    private fun parseHex(input: String): ByteArray? {
        val cleaned = input.replace(",", " ").replace("-", " ").trim()
        if (cleaned.isEmpty()) return null
        val parts = if (cleaned.contains(' ')) cleaned.split(Regex("\\s+")) else cleaned.chunked(2)
        val bytes = ArrayList<Byte>(parts.size)
        for (part in parts) {
            if (part.isEmpty()) continue
            val value = part.toIntOrNull(16) ?: return null
            if (value !in 0..0xFF) return null
            bytes.add(value.toByte())
        }
        return bytes.takeIf { it.isNotEmpty() }?.toByteArray()
    }

    /**
     * The user-visible Bluetooth name: the local alias when one exists, otherwise
     * the advertised name. `getAlias` is reflective because it is not in every SDK.
     */
    @SuppressLint("MissingPermission")
    private fun bluetoothDisplayName(device: BluetoothDevice): String {
        val alias = runCatching {
            device.javaClass.getMethod("getAlias").invoke(device) as? String
        }.getOrNull()
        return alias?.takeIf { it.isNotBlank() }
            ?: runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "WH-1000XM6"
    }

    private companion object {
        val ACTIVITY_TRIGGERS = setOf(
            Trigger.ACTIVITY_STILL,
            Trigger.ACTIVITY_WALK,
            Trigger.ACTIVITY_RUN,
            Trigger.ACTIVITY_VEHICLE,
        )
    }
}
