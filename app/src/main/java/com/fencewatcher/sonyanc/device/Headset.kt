package com.fencewatcher.sonyanc.device

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.fencewatcher.sonyanc.data.ActivityDetector
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.data.BatterySample
import com.fencewatcher.sonyanc.data.PlaybackWatcher
import com.fencewatcher.sonyanc.data.SourceFilter
import com.fencewatcher.sonyanc.data.Prefs
import com.fencewatcher.sonyanc.protocol.PanelOption
import com.fencewatcher.sonyanc.protocol.PanelSwitch
import com.fencewatcher.sonyanc.protocol.Xm6
import com.fencewatcher.sonyanc.protocol.Cmd
import com.fencewatcher.sonyanc.protocol.Decode
import com.fencewatcher.sonyanc.protocol.DeviceEvent
import com.fencewatcher.sonyanc.protocol.Frame
import com.fencewatcher.sonyanc.protocol.NoiseMode
import com.fencewatcher.sonyanc.protocol.NoiseState
import com.fencewatcher.sonyanc.protocol.Playback
import com.fencewatcher.sonyanc.protocol.Request
import com.fencewatcher.sonyanc.protocol.Table
import com.fencewatcher.sonyanc.rules.Action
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
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

/** What the UI can ask of the headset. The real implementation is [Headset]; debug builds can swap in a demo. */
interface HeadsetApi {
    val state: StateFlow<HeadsetState>
    val frameLog: FrameLog

    fun start(address: String)
    fun stop()
    fun reconnectNow()
    fun selectDevice(address: String)

    fun setMode(mode: NoiseMode)
    fun setAmbientLevel(level: Int)
    fun setVoicePassthrough(on: Boolean)
    fun setAdaptive(on: Boolean)
    fun setSensitivity(value: Int)

    fun setEqPreset(id: Int)
    fun setEqBands(profile: Int, bands: IntArray)

    fun setSpeakSensitivity(value: Int)
    fun setSpeakTimeout(value: Int)
    fun setHeadGestures(on: Boolean)
    fun setBgmRoom(room: Int)
    fun skipHeadsetTrack(next: Boolean)
    fun setSpeakToChat(on: Boolean)
    fun setPauseOnRemoval(on: Boolean)
    fun setDsee(on: Boolean)
    fun setBgm(on: Boolean)
    fun setUpmix(on: Boolean)
    fun setPanel(option: PanelOption, on: Boolean)
    fun setAutoPower(value: Int)
    fun setVoiceGuidance(value: Int)
    fun setQuickAccess(slot: Int, value: Int)

    fun refreshAll()
    fun refreshBattery()
    /** Forgets the stored battery history for the selected headset and recomputes the estimate. */
    fun resetBatteryHistory()
    fun refreshSources()
    fun switchSource(mac: String)
    fun unpair(mac: String)
    fun setPairingMode(enter: Boolean)
    fun setFixPlayback(fixed: Boolean)

    fun powerOff()
    fun toggleHeadsetPlayback()
    fun setAutomationsPaused(paused: Boolean)
    fun reloadRules()
    /** The playback-source filter in [Prefs] changed, or notification access did. */
    fun reloadSourceFilter()
    fun sendRaw(hex: String, table: Table): Boolean
}

/**
 * Owns the headset link and every piece of state the UI shows.
 *
 * One instance lives for the process; the foreground service only starts and
 * stops it. Connection handling is a single supervisor coroutine: broadcasts
 * and the UI never mutate connection state, they only wake it. That removes the
 * pile of "connect in progress" flags and cross-cancelling jobs the old
 * controller needed to stay consistent.
 */
@SuppressLint("MissingPermission")
class Headset(
    context: Context,
    private val prefs: Prefs,
    private val history: BatteryHistory,
    override val frameLog: FrameLog = FrameLog(),
) : HeadsetApi {

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(
        HeadsetState(address = prefs.selectedAddress, automationsPaused = prefs.automationsPaused),
    )
    override val state: StateFlow<HeadsetState> = _state.asStateFlow()

    @Volatile private var link: MdrLink? = null
    private var supervisor: Job? = null
    private var rfcomm: Rfcomm? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var latchedOff = false      // we powered it off: wait for the next real connection
    @Volatile private var powerOffRequested = false
    /** When the headset's ACL last came up: a freshly booted XM6 refuses RFCOMM until its profiles settle. */
    @Volatile private var aclUpAt = 0L
    private var batteryLowFired = false
    private var playbackSupported = false
    private var lastEstimateAt = 0L

    private var rules: List<Rule> = RulesStore.load(app)
    private var watcher: PlaybackWatcher? = null
    @Volatile private var sourceFilter: SourceFilter = prefs.sourceFilter
    private var activity: ActivityDetector? = null

    private val soundEdits = SoundEdits()
    private val refreshLock = Mutex()
    private val automationLock = Mutex()
    private val latestJobs = HashMap<String, Job>()

    // ---- System broadcasts: they only wake the supervisor ----

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                    BluetoothAdapter.STATE_OFF -> link?.close()
                    BluetoothAdapter.STATE_ON -> wake.trySend(Unit)
                }
                return
            }
            val device = deviceExtra(intent) ?: return
            if (device.address != _state.value.address) return
            when (action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    latchedOff = false
                    aclUpAt = System.currentTimeMillis()
                    wake.trySend(Unit)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED ->
                    if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED) wake.trySend(Unit)
                // A refreshed SDP record after a failed open: worth trying again now rather than after the backoff.
                BluetoothDevice.ACTION_UUID -> if (link == null) wake.trySend(Unit)
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    latchedOff = false
                    link?.close() // ACL loss invalidates the socket even if its read has not noticed yet
                }
                ACTION_BATTERY_LEVEL_CHANGED -> {
                    val level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1)
                    if (level in 1..100) onSystemBattery(device.address, level)
                }
            }
        }
    }

    init {
        runCatching {
            ContextCompat.registerReceiver(
                app, receiver,
                IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                    addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                    addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                    addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                    addAction(BluetoothDevice.ACTION_UUID)
                    addAction(ACTION_BATTERY_LEVEL_CHANGED)
                },
                ContextCompat.RECEIVER_EXPORTED, // all of these are protected system broadcasts
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun deviceExtra(i: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    // ---- Lifecycle ----

    override fun start(address: String) {
        val s = _state.value
        if (s.running && s.address == address && supervisor?.isActive == true) {
            wake.trySend(Unit)
            return
        }
        teardown()
        prefs.selectedAddress = address
        latchedOff = false
        powerOffRequested = false
        _state.value = HeadsetState(
            running = true, link = Link.CONNECTING, message = "Connecting…",
            address = address, automationsPaused = prefs.automationsPaused,
        )
        watcher = PlaybackWatcher(
            app, scope, { sourceFilter }, { _state.value.playbackStatus == Playback.PLAY }, ::onPhonePlayback,
        ).also { it.start() }
        syncActivity()
        supervisor = scope.launch {
            try {
                supervise(address)
            } catch (e: SecurityException) {
                // Bluetooth permission revoked while running: report it rather than crash the process.
                link?.close()
                setLink(Link.ERROR, "Bluetooth permission needed — allow Nearby devices")
            }
        }
    }

    override fun stop() {
        teardown()
        _state.update { it.cleared() }
    }

    private fun teardown() {
        supervisor?.cancel()
        supervisor = null
        rfcomm?.cancelPending()
        link?.close()
        link = null
        latestJobs.values.forEach { it.cancel() }
        latestJobs.clear()
        watcher?.stop(); watcher = null
        activity?.release(); activity = null
        playbackSupported = false
    }

    override fun selectDevice(address: String) {
        if (_state.value.running) return
        prefs.selectedAddress = address
        _state.update { it.copy(address = address) }
    }

    override fun reconnectNow() {
        val s = _state.value
        if (!s.running) return
        // After an error the supervisor has ended; waking it would do nothing.
        if (supervisor?.isActive != true) {
            s.address?.let(::start)
            return
        }
        latchedOff = false
        link?.close()
        wake.trySend(Unit)
    }

    override fun setAutomationsPaused(paused: Boolean) {
        prefs.automationsPaused = paused
        _state.update { it.copy(automationsPaused = paused) }
    }

    override fun reloadSourceFilter() {
        sourceFilter = prefs.sourceFilter
        watcher?.reconfigure()
    }

    override fun reloadRules() {
        rules = RulesStore.load(app)
        syncActivity()
    }

    // ---- Connection supervisor ----

    private fun setLink(link: Link, message: String?) = _state.update { it.copy(link = link, message = message) }

    /** Parks until something wakes the supervisor, or [timeoutMs] passes (null = until woken). */
    private suspend fun awaitWake(timeoutMs: Long?) {
        if (timeoutMs == null) wake.receive() else withTimeoutOrNull(timeoutMs) { wake.receive() }
    }

    private suspend fun supervise(address: String) {
        var failures = 0
        // Look for the headset often right after start or a lost link (a phone
        // that just booted may have connected it before our receiver existed),
        // then settle into the slow watchdog.
        var absentSince = 0L
        while (currentCoroutineContext().isActive) {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                setLink(Link.ERROR, "No Bluetooth adapter")
                return
            }
            if (!adapter.isEnabled) {
                setLink(Link.WAITING, "Waiting — Bluetooth is off")
                awaitWake(null)
                continue
            }
            val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
            if (device == null) {
                setLink(Link.ERROR, "Invalid device address")
                return
            }
            val name = displayName(device)
            if (name.contains("XM5", ignoreCase = true)) {
                setLink(Link.ERROR, "WH-1000XM5 is not supported — this app is XM6 only")
                return
            }
            if (latchedOff) {
                setLink(Link.WAITING, "Waiting — headphones powered off")
                awaitWake(null)
                continue
            }
            val rf = rfcomm ?: Rfcomm(app, adapter).also { rfcomm = it }
            if (!rf.isPresent(device)) {
                failures = 0
                val now = System.currentTimeMillis()
                if (absentSince == 0L) absentSince = now
                setLink(Link.WAITING, "Waiting — headphones off")
                // ACL / A2DP / HFP broadcasts wake us sooner.
                awaitWake(if (now - absentSince < EAGER_PRESENCE_MS) EAGER_WATCHDOG_MS else ABSENT_WATCHDOG_MS)
                continue
            }
            absentSince = 0L

            // A headset that has only just connected is still bringing up A2DP
            // and HFP; an RFCOMM open in that window is refused or hangs.
            val settle = ACL_SETTLE_MS - (System.currentTimeMillis() - aclUpAt)
            if (settle > 0) {
                setLink(Link.CONNECTING, "Connecting…")
                delay(settle)
            }

            setLink(Link.CONNECTING, if (failures == 0) "Connecting…" else "Reconnecting…")
            val socket = try {
                rf.open(device)
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                failures++
                if (!rf.isPresent(device)) failures = 0
                else if (failures >= MAX_FAILURES) {
                    failures = 0
                    setLink(Link.WAITING, "Waiting — can't reach headphones")
                    awaitWake(UNREACHABLE_WATCHDOG_MS)
                    continue
                }
                val wait = BACKOFF_MS[(failures - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
                setLink(Link.CONNECTING, "Retrying in ${wait / 1000 + 1}s — ${(e.message ?: "refused").take(48)}")
                awaitWake(wait)
                continue
            }

            val answered = session(socket, name)
            if (powerOffRequested) {
                powerOffRequested = false
                latchedOff = true
                failures = 0
            } else if (!answered) {
                // The socket opened but the MDR service never answered: typical
                // right after the headset boots. Back off like a failed open.
                failures++
                if (failures >= MAX_FAILURES) {
                    failures = 0
                    setLink(Link.WAITING, "Waiting — headphones not answering")
                    awaitWake(UNREACHABLE_WATCHDOG_MS)
                } else {
                    val wait = BACKOFF_MS[(failures - 1).coerceIn(0, BACKOFF_MS.lastIndex)]
                    setLink(Link.CONNECTING, "Headphones not answering yet — retrying in ${wait / 1000 + 1}s")
                    awaitWake(wait)
                }
            } else {
                failures = 0
                absentSince = System.currentTimeMillis()
                // Dropped while the headset is still around: reconnect quickly once.
                delay(600)
            }
        }
    }

    /**
     * Runs one link from open to close. Returns whether the headset answered
     * the handshake; a socket that opens onto a silent MDR service is closed
     * and reported as a failed attempt.
     */
    private suspend fun session(socket: BluetoothSocket, name: String): Boolean = coroutineScope {
        val l = MdrLink(socket.inputStream, socket.outputStream, this, { runCatching { socket.close() } }, frameLog)
        val answered = java.util.concurrent.atomic.AtomicBoolean(false)
        link = l
        setLink(Link.CONNECTING, "Connecting…")
        frameLog.note("socket open to $name")
        launch(start = CoroutineStart.UNDISPATCHED) {
            l.frames.collect { f -> runCatching { onFrame(f) } }
        }
        launch {
            // A just-booted XM6 accepts the socket before its MDR service runs.
            // Ask a few times, spaced out, before calling the link dead.
            for (wait in HANDSHAKE_DELAYS_MS) {
                delay(wait)
                if (!l.isOpen) break
                // Protocol-info opens the session as libmdr does; any reply to a
                // command the XM6 is known to answer proves the service is up too.
                if (l.request(Cmd.protocolInfo(), 2) != null || l.request(Cmd.noiseGet(), 1) != null) {
                    answered.set(true)
                    break
                }
            }
            if (!answered.get()) {
                frameLog.note("no handshake reply — closing")
                l.close()
                return@launch
            }
            _state.update { it.copy(link = Link.CONNECTED, message = "Connected", name = name) }
            frameLog.note("connected to $name")
            val functions = l.request(Cmd.supportFunctions(), 1)?.let(Xm6::functions).orEmpty()
            refreshEverything(l)
            runAutomation(Trigger.DEVICE_CONNECTED)
            // Optional probes come after connect routines and never run in the poll loop.
            probeOptions(l, functions)
            pollLoop(l)
        }
        l.awaitClosed()
        coroutineContext.cancelChildren()
        link = null
        playbackSupported = false
        _state.update { it.withoutLinkReadouts() }
        frameLog.note("link closed")
        answered.get()
    }

    private suspend fun probeOptions(l: MdrLink, functions: Set<Int>) {
        val identified = functions.filter { it in Xm6.slots }.mapNotNull { slot ->
            val bytes = l.request(Cmd.panelCapability(slot), 1) ?: return@mapNotNull null
            Xm6.option(bytes, slot)?.let { it to PanelSwitch(slot) }
        }
        // Never pick between duplicate titles. Status and value arrive independently.
        val panels = identified.filter { pair -> identified.count { it.first == pair.first } == 1 }.toMap()
        if (link !== l) return
        _state.update { it.copy(panels = panels) }
        for (panel in panels.values) {
            l.request(Cmd.panelStatus(panel.slot), 1)
            l.request(Cmd.panelGet(panel.slot), 1)
        }
        if (l.request(Cmd.gestureStatus(), 1) != null) l.request(Cmd.gestureGet(), 1)
    }

    private suspend fun refreshEverything(l: MdrLink) {
        if (!refreshLock.tryLock()) return
        try {
            for (r in FULL_REFRESH) {
                if (!l.isOpen) return
                l.request(r(), 1)
            }
        } finally {
            refreshLock.unlock()
        }
    }

    /**
     * The headset pushes most changes itself (noise, battery, EQ, flags), so
     * polling is only a safety net: wear and playback status every 30 s, the
     * slower readouts every 150 s.
     */
    private suspend fun pollLoop(l: MdrLink) {
        var tick = 0
        while (l.isOpen) {
            delay(30_000)
            tick++
            if (!refreshLock.tryLock()) continue
            try {
                l.request(Cmd.wearGet(), 1)
                if (playbackSupported) l.request(Cmd.playbackGet(), 1)
                if (tick % 5 == 0) for (r in SLOW_REFRESH) l.request(r(), 1)
            } finally {
                refreshLock.unlock()
            }
        }
    }

    // ---- Incoming frames ----

    private fun onFrame(f: Frame) {
        Decode.frame(f)?.let(::apply)
    }

    private fun apply(e: DeviceEvent) {
        when (e) {
            is DeviceEvent.BatteryReading -> {
                _state.update { it.copy(battery = e.battery, batteryAt = System.currentTimeMillis()) }
                _state.value.address?.let {
                    history.record(it, e.battery.level, BatterySample.SOURCE_MDR, batteryContext(), e.battery.charging)
                }
                refreshEstimate(force = true)
                val low = e.battery.level < 20 && !e.battery.isCharging
                if (low && !batteryLowFired) {
                    batteryLowFired = true
                    scope.launch { runAutomation(Trigger.BATTERY_LOW) }
                } else if (e.battery.level >= 20) {
                    batteryLowFired = false
                }
            }
            is DeviceEvent.Noise -> {
                _state.update { it.reduce(e) }
                refreshEstimate()
            }
            is DeviceEvent.Wear -> {
                val worn = e.code == 0x00
                val changed = worn != _state.value.worn
                _state.update { it.reduce(e) }
                refreshEstimate(force = true)
                if (changed) scope.launch { runAutomation(if (worn) Trigger.HEADPHONES_ON else Trigger.HEADPHONES_OFF) }
            }
            DeviceEvent.WearHint -> scope.launch { link?.request(Cmd.wearGet(), 1) }
            is DeviceEvent.Track -> {
                playbackSupported = true
                _state.update { it.reduce(e) }
            }
            is DeviceEvent.PlaybackStatus -> {
                playbackSupported = true
                val changed = _state.value.playbackStatus != e.status
                _state.update { it.reduce(e) }
                // With an app filter the watcher decides; it reads the headset status as one input.
                if (watcher?.filtering == true) watcher?.poke() else applyPlaying(e.status == Playback.PLAY)
                if (changed) scope.launch { link?.request(Cmd.trackGet(), 1) }
            }
            is DeviceEvent.SourceSwitch -> {
                _state.update { it.reduce(e) }
                if (e.ok) refreshSources()
            }
            else -> _state.update { it.reduce(e) }
        }
    }

    // ---- Commands ----

    /** Run [block] against the live link, off the caller's thread. */
    private fun withLink(block: suspend (MdrLink) -> Unit) {
        scope.launch { link?.let { block(it) } }
    }

    /** Coalesce rapid-fire changes (sliders): only the newest value for [key] is sent. */
    private fun latest(key: String, block: suspend (MdrLink) -> Unit) {
        synchronized(latestJobs) {
            latestJobs[key]?.cancel()
            latestJobs[key] = scope.launch {
                delay(70)
                link?.let { block(it) }
            }
        }
    }

    private fun baseNoise(): NoiseState = _state.value.noise ?: prefs.noise(_state.value.address)

    private suspend fun sendNoise(l: MdrLink, s: NoiseState) {
        prefs.remember(_state.value.address, s)
        _state.update { it.copy(noise = s) } // optimistic: the selector reacts at once
        l.request(Cmd.noiseSet(s), 1)
        l.request(Cmd.noiseGet(), 1) // confirm: this is the control people notice when it is wrong
    }

    override fun setMode(mode: NoiseMode) {
        val next = baseNoise().copy(mode = mode)
        _state.update { it.copy(noise = next) }
        latest("noise") { sendNoise(it, next) }
    }

    private fun changeNoise(change: (NoiseState) -> NoiseState) {
        val next = change(baseNoise())
        prefs.remember(_state.value.address, next)
        if (_state.value.noise?.mode == NoiseMode.AMBIENT) {
            _state.update { it.copy(noise = next) }
            latest("noise") { sendNoise(it, next) }
        }
    }

    override fun setAmbientLevel(level: Int) = changeNoise { it.copy(ambientLevel = level) }
    override fun setVoicePassthrough(on: Boolean) = changeNoise { it.copy(voicePassthrough = on) }
    override fun setAdaptive(on: Boolean) = changeNoise { it.copy(adaptive = on) }
    override fun setSensitivity(value: Int) = changeNoise { it.copy(sensitivity = value) }

    override fun setEqPreset(id: Int) = withLink { l ->
        _state.update { it.copy(eqBusy = true) }
        l.request(Cmd.eqSetPreset(id), 1)
        delay(120)
        l.request(Cmd.eqGet(), 1)
        _state.update { it.copy(eqBusy = false) }
    }

    override fun setEqBands(profile: Int, bands: IntArray) = latest("eq") { l ->
        _state.update { it.copy(eqBusy = true) }
        l.request(Cmd.eqSetBands(profile, bands), 1)
        delay(120)
        l.request(Cmd.eqGet(), 1)
        _state.update { it.copy(eqBusy = false) }
    }

    override fun setSpeakToChat(on: Boolean) = flag(DeviceEvent.SpeakToChat(on), Cmd.speakToChatSet(on), Cmd.speakToChatGet())
    override fun setPauseOnRemoval(on: Boolean) = flag(DeviceEvent.PauseOnRemoval(on), Cmd.pauseOnRemovalSet(on), Cmd.pauseOnRemovalGet())
    override fun setDsee(on: Boolean) = flag(DeviceEvent.Dsee(on), Cmd.dseeSet(on), Cmd.dseeGet())
    override fun setHeadGestures(on: Boolean) = withLink { l ->
        val h = _state.value
        if (h.gestureAvailable == true && h.headGestures != null && h.headGestures != on) {
            l.setAndVerify(Cmd.gestureSet(on), Cmd.gestureGet())
        }
    }

    override fun setSpeakSensitivity(value: Int) = editChat(sensitivity = value)
    override fun setSpeakTimeout(value: Int) = editChat(timeout = value)

    private fun editChat(sensitivity: Int? = null, timeout: Int? = null) = withLink { l ->
        if (_state.value.speakToChat == true) {
            soundEdits.chat(l, sensitivity, timeout)
        }
    }

    override fun setBgm(on: Boolean) = withLink { soundEdits.bgm(it, on) }
    override fun setBgmRoom(room: Int) = withLink { soundEdits.bgm(it, true, room) }

    override fun setUpmix(on: Boolean) = flag(DeviceEvent.Upmix(on), Cmd.upmixSet(on), Cmd.upmixGet())
    override fun setPanel(option: PanelOption, on: Boolean) = withLink { l ->
        val panel = _state.value.panels[option] ?: return@withLink
        if (panel.available != true || panel.on == null || panel.on == on) return@withLink
        val slot = panel.slot
        val title = l.request(Cmd.panelCapability(slot), 1) ?: return@withLink
        if (Xm6.option(title, slot) != option) return@withLink
        val status = l.request(Cmd.panelStatus(slot), 1) ?: return@withLink
        if (Xm6.event(status) != DeviceEvent.PanelStatus(slot, true)) return@withLink
        l.setAndVerify(Cmd.panelSet(slot, on), Cmd.panelGet(slot))
    }

    private fun flag(optimistic: DeviceEvent, set: Request, get: Request) {
        _state.update { it.reduce(optimistic) }
        withLink { it.setAndVerify(set, get) }
    }

    override fun setAutoPower(value: Int) {
        _state.update { it.copy(autoPower = value) }
        withLink { it.setAndVerify(Cmd.autoPowerSet(value), Cmd.autoPowerGet()) }
    }

    override fun setVoiceGuidance(value: Int) {
        _state.update { it.copy(voiceGuidance = value) }
        latest("voice") { it.setAndVerify(Cmd.voiceSet(value), Cmd.voiceGet(), attempts = 2) }
    }

    override fun setQuickAccess(slot: Int, value: Int) {
        val current = _state.value.quickAccess.functions ?: intArrayOf(Cmd.QA_NONE, Cmd.QA_NONE)
        // Whole-array write: unknown values in the readback are carried through, never replaced.
        val next = current.copyOf(maxOf(2, current.size)).also { it[slot] = value }
        withLink { it.setAndVerify(Cmd.quickAccessSet(next), Cmd.quickAccessGet()) }
    }

    override fun refreshAll() {
        withLink {
            refreshEverything(it)
            it.request(Cmd.supportFunctions(), 1)?.let { bytes -> probeOptions(it, Xm6.functions(bytes)) }
        }
    }

    override fun refreshBattery() {
        withLink { l -> if (refreshLock.tryLock()) try { l.request(Cmd.battery(), 1) } finally { refreshLock.unlock() } }
    }

    override fun refreshSources() = withLink { it.request(Cmd.deviceList(), 1) }

    override fun switchSource(mac: String) {
        val r = Cmd.switchTo(mac) ?: return
        withLink {
            it.request(r, 2)
            delay(400)
            it.request(Cmd.deviceList(), 1)
        }
    }

    override fun unpair(mac: String) {
        val r = Cmd.deviceAction(Cmd.ACTION_UNPAIR, mac) ?: return
        withLink {
            it.request(r, 2)
            delay(400)
            it.request(Cmd.deviceList(), 1)
        }
    }

    override fun setPairingMode(enter: Boolean) = withLink {
        it.request(Cmd.pairingModeSet(enter), 2)
        delay(200)
        it.request(Cmd.pairingModeGet(), 1)
    }

    override fun setFixPlayback(fixed: Boolean) = withLink {
        it.request(Cmd.sourceSwitchSet(fixed), 2)
        delay(150)
        it.request(Cmd.sourceSwitchGet(), 1)
    }

    override fun powerOff() {
        powerOffRequested = true
        withLink {
            it.request(Cmd.powerOff(), 1)
            // The headset closes the channel itself; this is the local safety net.
            delay(250)
            it.close()
        }
    }

    override fun skipHeadsetTrack(next: Boolean) = withLink { l ->
        // Never retry a relative action. A track change need not change PLAY status.
        l.request(Cmd.playbackControl(if (next) Cmd.TRACK_UP else Cmd.TRACK_DOWN), 1)
        delay(250)
        l.request(Cmd.trackGet(), 1)
    }

    override fun toggleHeadsetPlayback() {
        val control = if (_state.value.playbackStatus == Playback.PLAY) Cmd.PLAYBACK_PAUSE else Cmd.PLAYBACK_PLAY
        withLink {
            it.request(Cmd.playbackControl(control), 1)
            delay(120)
            it.request(Cmd.playbackGet(), 1)
        }
    }

    override fun sendRaw(hex: String, table: Table): Boolean {
        val bytes = parseHex(hex) ?: return false
        if (link == null) return false
        withLink { it.send(bytes, table) }
        return true
    }

    // ---- Automation ----

    private suspend fun runAutomation(trigger: Trigger) = automationLock.withLock {
        val s = _state.value
        val l = link
        if (s.automationsPaused || !s.running || l == null) return
        val rule = RuleEngine.firstMatch(rules, trigger, RuleContext(s.worn, s.battery?.level, System.currentTimeMillis())) ?: return
        frameLog.note("rule: ${trigger.id} → ${RulesStore.describe(rule)}")
        for (action in rule.actions) {
            if (!l.isOpen) break
            runAction(l, action)
        }
        refreshEstimate(force = true)
    }

    private suspend fun runAction(l: MdrLink, a: Action) {
        when (a.type) {
            ActionType.NONE -> Unit
            ActionType.SET_MODE -> {
                val target = when (a.mode) { RuleMode.NC -> NoiseMode.NC; RuleMode.AMBIENT -> NoiseMode.AMBIENT; RuleMode.OFF -> NoiseMode.OFF }
                // Ask the headset, not the remembered state: the wearer may have
                // changed the mode on the ear cup, and a rule must not fight that.
                val actual = l.request(Cmd.noiseGet(), 1)?.let(Decode::noise)?.also { n -> _state.update { it.copy(noise = n) } }
                if (actual?.mode != target) sendNoise(l, (actual ?: baseNoise()).copy(mode = target))
            }
            // The next three change a *setting* and keep the current mode; they
            // used to flip the headset into ambient as a side effect.
            ActionType.SET_AMBIENT_LEVEL -> noiseSetting(l) { it.copy(ambientLevel = a.value.coerceIn(1, 20)) }
            ActionType.SET_VOICE_PASSTHROUGH -> noiseSetting(l) { it.copy(voicePassthrough = a.value != 0) }
            ActionType.SET_AUTO_AMBIENT -> noiseSetting(l) { it.copy(adaptive = a.value != 0) }
            ActionType.SET_ADAPTIVE_SENSITIVITY -> noiseSetting(l) { it.copy(sensitivity = a.value) }
            ActionType.SET_EQ_PRESET -> {
                l.request(Cmd.eqSetPreset(a.presetId), 1)
                delay(120)
                l.request(Cmd.eqGet(), 1)
            }
            ActionType.SET_SPEAK_TO_CHAT -> l.setAndVerify(Cmd.speakToChatSet(a.value != 0), Cmd.speakToChatGet())
            ActionType.SET_PAUSE_TAKEN_OFF -> l.setAndVerify(Cmd.pauseOnRemovalSet(a.value != 0), Cmd.pauseOnRemovalGet())
            ActionType.SET_DSEE -> l.setAndVerify(Cmd.dseeSet(a.value != 0), Cmd.dseeGet())
            ActionType.SET_BGM -> soundEdits.bgm(l, a.value != 0)
            ActionType.SET_UPMIX -> l.setAndVerify(Cmd.upmixSet(a.value != 0), Cmd.upmixGet())
            ActionType.SET_AUTO_POWER -> {
                val v = if (a.power == AutoPowerMode.NEVER) Cmd.AUTO_POWER_NEVER else Cmd.AUTO_POWER_TAKEN_OFF
                l.setAndVerify(Cmd.autoPowerSet(v), Cmd.autoPowerGet())
            }
            ActionType.SET_VOICE_GUIDANCE -> l.setAndVerify(Cmd.voiceSet(a.value), Cmd.voiceGet(), attempts = 2)
        }
    }

    private suspend fun noiseSetting(l: MdrLink, change: (NoiseState) -> NoiseState) {
        val current = _state.value.noise
        val next = change(current ?: prefs.noise(_state.value.address))
        prefs.remember(_state.value.address, next)
        // With the mode unknown there is nothing safe to send: the payload always carries one.
        if (current != null) sendNoise(l, next)
    }

    // ---- Playback / activity sources ----

    private fun onPhonePlayback(playing: Boolean) {
        // When the headset reports its active source it is authoritative: the
        // phone may be silent while a laptop plays through the XM6.
        if (watcher?.filtering != true && _state.value.playbackStatus != null) return
        applyPlaying(playing)
    }

    private fun applyPlaying(playing: Boolean) {
        if (_state.value.playing == playing) return
        _state.update { it.copy(playing = playing) }
        refreshEstimate(force = true)
        if (_state.value.automationsPaused) return
        scope.launch {
            delay(300)
            runAutomation(if (playing) Trigger.PLAYBACK_START else Trigger.PLAYBACK_STOP)
        }
    }

    private fun syncActivity() {
        val wanted = _state.value.running && RuleEngine.hasActivityRules(rules)
        if (wanted && activity == null) {
            activity = ActivityDetector(app) { a ->
                val t = when (a) {
                    ActivityDetector.Activity.STILL -> Trigger.ACTIVITY_STILL
                    ActivityDetector.Activity.WALK -> Trigger.ACTIVITY_WALK
                    ActivityDetector.Activity.RUN -> Trigger.ACTIVITY_RUN
                    ActivityDetector.Activity.VEHICLE -> Trigger.ACTIVITY_VEHICLE
                }
                scope.launch { runAutomation(t) }
            }.also { it.start() }
        } else if (!wanted) {
            activity?.release()
            activity = null
        }
    }

    // ---- Battery ----

    private fun batteryContext(): Int {
        val s = _state.value
        val mode = when (s.noise?.mode) { NoiseMode.NC -> 1; NoiseMode.AMBIENT -> 2; NoiseMode.OFF -> 3; null -> 0 }
        return (if (s.playing) 1 else 0) or (if (s.worn == true) 2 else 0) or (mode shl 2)
    }

    private fun refreshEstimate(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastEstimateAt < 3_000) return
        lastEstimateAt = now
        val address = _state.value.address ?: return
        val estimate = history.estimate(address, batteryContext())
        _state.update { if (it.estimate == estimate) it else it.copy(estimate = estimate) }
    }

    override fun resetBatteryHistory() {
        val s = _state.value
        val address = s.address ?: return
        history.clear(address)
        // Keep the reading we have, so the estimate has a level to start from.
        s.battery?.takeIf { link != null }?.let {
            history.record(address, it.level, BatterySample.SOURCE_MDR, batteryContext(), it.charging)
        }
        refreshEstimate(force = true)
        frameLog.note("battery history reset")
    }

    /** The Bluetooth stack's coarse (~10%) reading, used while MDR has nothing fresh. */
    private fun onSystemBattery(address: String, level: Int) {
        history.record(address, level, BatterySample.SOURCE_SYSTEM)
        val s = _state.value
        if (s.address != address) return
        val now = System.currentTimeMillis()
        if (link != null && now - (s.batteryAt ?: 0L) < 10 * 60_000L) return
        _state.update { it.copy(battery = com.fencewatcher.sonyanc.protocol.Battery(level, it.battery?.charging ?: 0), batteryAt = now) }
        refreshEstimate(force = true)
    }

    // ---- Helpers ----

    private fun displayName(device: BluetoothDevice): String {
        val alias = if (Build.VERSION.SDK_INT >= 30) runCatching { device.alias }.getOrNull() else null
        return alias?.takeIf { it.isNotBlank() }
            ?: runCatching { device.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: "WH-1000XM6"
    }

    private fun parseHex(input: String): ByteArray? {
        val parts = input.replace(",", " ").replace("-", " ").trim().let {
            if (it.contains(' ')) it.split(Regex("\\s+")) else it.chunked(2)
        }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        return ByteArray(parts.size) { i ->
            val v = parts[i].toIntOrNull(16)
            if (v == null || v !in 0..0xFF) return null
            v.toByte()
        }
    }

    private companion object {
        const val ABSENT_WATCHDOG_MS = 5 * 60_000L
        const val EAGER_WATCHDOG_MS = 10_000L
        const val EAGER_PRESENCE_MS = 2 * 60_000L
        const val UNREACHABLE_WATCHDOG_MS = 30_000L
        const val ACL_SETTLE_MS = 2_500L
        const val MAX_FAILURES = 6
        val BACKOFF_MS = longArrayOf(1_000, 2_000, 3_500, 5_000, 8_000)
        val HANDSHAKE_DELAYS_MS = longArrayOf(150, 600, 1_200, 2_000)

        const val ACTION_BATTERY_LEVEL_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        const val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

        /** Everything read at connect, most important first. */
        val FULL_REFRESH: List<() -> Request> = listOf(
            Cmd::noiseGet, Cmd::battery, Cmd::eqGet, Cmd::autoPowerGet, Cmd::speakToChatGet,
            Cmd::pauseOnRemovalGet, Cmd::speakToChatConfigGet, Cmd::dseeGet, Cmd::bgmGet, Cmd::upmixGet,
            Cmd::upscalingGet, Cmd::wearGet,
            Cmd::quickAccessEnabledGet, Cmd::quickAccessGet, Cmd::peripheralCapability, Cmd::deviceList,
            Cmd::musicHandoverGet, Cmd::sourceSwitchGet, Cmd::pairingModeGet, Cmd::voiceGet,
            Cmd::trackGet, Cmd::playbackGet,
        )

        val SLOW_REFRESH: List<() -> Request> = listOf(
            Cmd::battery, Cmd::quickAccessEnabledGet,
            Cmd::quickAccessGet, Cmd::upscalingGet, Cmd::trackGet,
        )
    }
}
