package com.fencewatcher.sonyanc.demo

import com.fencewatcher.sonyanc.data.BatteryEstimator
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.data.BatterySample
import com.fencewatcher.sonyanc.device.FrameLog
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.device.HeadsetState
import com.fencewatcher.sonyanc.device.Link
import com.fencewatcher.sonyanc.protocol.PanelOption
import com.fencewatcher.sonyanc.protocol.PanelSwitch
import com.fencewatcher.sonyanc.protocol.LinkPriority
import com.fencewatcher.sonyanc.protocol.Battery
import com.fencewatcher.sonyanc.protocol.EqReading
import com.fencewatcher.sonyanc.protocol.NoiseMode
import com.fencewatcher.sonyanc.protocol.NoiseState
import com.fencewatcher.sonyanc.protocol.QuickAccess
import com.fencewatcher.sonyanc.protocol.Source
import com.fencewatcher.sonyanc.protocol.Table
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.sin

/** A headset that exists only in memory, so the UI can be driven without hardware. */
class DemoHeadset(history: BatteryHistory) : HeadsetApi {

    private val address = "DE:MO:00:00:00:01"
    private val _state = MutableStateFlow(initial())
    override val state: StateFlow<HeadsetState> = _state.asStateFlow()
    override val frameLog = FrameLog().also { log ->
        log.note("demo headset — nothing here touches Bluetooth")
        log.record('>', "T1", byteArrayOf(0x3E, 0x0C, 0x00, 0, 0, 0, 2, 0x66, 0x19, 0x7F, 0x3C), null)
        log.record('<', "T1", byteArrayOf(0x3E, 0x01, 0x01, 0, 0, 0, 0, 0x02, 0x3C), null)
        log.record('<', "T1", byteArrayOf(0x3E, 0x0C, 0x01, 0, 0, 0, 8, 0x69, 0x19, 0x01, 0x01, 0x01, 0x00, 0x0C, 0x01, 0x00, 0x3C), null)
    }

    init {
        // Two weeks of plausible listening: ~4%/h while worn, charged overnight on a few days.
        val now = System.currentTimeMillis()
        var level = 62.0
        var t = now - 14L * 24 * 3_600_000
        while (t < now) {
            val hour = ((t / 3_600_000) % 24).toInt()
            val charging = hour in 1..3
            level = when {
                charging -> minOf(100.0, level + 16)
                hour in 9..17 -> level - 3.2 - 1.0 * sin(t / 3.6e6)
                else -> level - 0.3
            }.coerceIn(20.0, 100.0)
            history.record(address, level.toInt(), BatterySample.SOURCE_MDR, ctx = (1 shl 2) or 1 or 2, charging = if (charging) 1 else 0, at = t)
            t += 55L * 60_000
        }
        _state.update { it.copy(estimate = history.estimate(address)) }
    }

    private fun initial() = HeadsetState(
        running = true, link = Link.CONNECTED, address = address, name = "WH-1000XM6",
        battery = Battery(72, 0), batteryAt = System.currentTimeMillis(),
        estimate = BatteryEstimator.Result(minutes = 1710, reliable = true, perHour = 3.9, observedMinutes = 4200, lowMinutes = 1500, highMinutes = 1950),
        noise = NoiseState(NoiseMode.NC, ambientLevel = 12),
        worn = true, codec = 0x10, upscalingEffect = 3, upscalingStatus = 1,
        eq = EqReading(0xA0, intArrayOf(2, 1, 0, -1, -1, 0, 1, 2, 3, 2)),
        playing = true,
        gestureAvailable = true, headGestures = true, speakSensitivity = 0, speakTimeout = 1, bgmRoom = 1,
        autoPower = 0x10, speakToChat = true, pauseOnRemoval = true, dsee = true, bgm = false, upmix = false,
        soundQuality = true, voiceGuidance = 0,
        panels = mapOf(
            PanelOption.TOUCH to PanelSwitch(0xD2, true, true),
            PanelOption.SIDETONE to PanelSwitch(0xD3, true, false),
        ),
        priorities = LinkPriority.entries.toSet(), priority = LinkPriority.QUALITY,
        linkAvailability = com.fencewatcher.sonyanc.protocol.DeviceEvent.LinkAvailability(true, true),
        quickAccess = QuickAccess(true, intArrayOf(0x01, 0x0C)),
        sources = listOf(
            Source("AA:BB:CC:00:00:01", "Pixel", 1, 0x020C, true),
            Source("AA:BB:CC:00:00:02", "Work laptop", 1, 0x010C, false),
            Source("AA:BB:CC:00:00:03", "Tablet", 0, 0x020C, false),
        ),
        peripheral = true, playbackFixed = false, pairing = false,
    )

    fun setDemoPlaying(playing: Boolean) = upd { copy(playing = playing) }

    fun setDemoCodec(id: Int) = _state.update { it.copy(codec = id) }

    fun setDemoLink(name: String?) = _state.update {
        when (name) {
            "waiting" -> it.withoutLinkReadouts().copy(link = Link.WAITING, message = "Waiting for the headphones")
            "stopped" -> it.withoutLinkReadouts().copy(running = false, link = Link.STOPPED)
            "error" -> it.withoutLinkReadouts().copy(link = Link.ERROR, message = "Connection failed")
            else -> initial().copy(estimate = it.estimate)
        }
    }

    private fun upd(f: HeadsetState.() -> HeadsetState) = _state.update { it.f() }
    private fun noise(f: NoiseState.() -> NoiseState) = upd { copy(noise = (noise ?: NoiseState(NoiseMode.NC)).f()) }

    override fun start(address: String) = upd { copy(running = true, link = Link.CONNECTED) }
    override fun stop() = upd { withoutLinkReadouts().copy(running = false, link = Link.STOPPED) }
    override fun reconnectNow() = Unit
    override fun selectDevice(address: String) = Unit
    override fun setMode(mode: NoiseMode) = noise { copy(mode = mode) }
    override fun setAmbientLevel(level: Int) = noise { copy(ambientLevel = level) }
    override fun setVoicePassthrough(on: Boolean) = noise { copy(voicePassthrough = on) }
    override fun setAdaptive(on: Boolean) = noise { copy(adaptive = on) }
    override fun setSensitivity(value: Int) = noise { copy(sensitivity = value) }
    override fun setEqPreset(id: Int) = upd {
        val bands = when (id) {
            0x00 -> IntArray(10)
            0x30 -> intArrayOf(5, 4, 3, 1, 0, 0, 0, 0, 0, 0)
            0x31 -> intArrayOf(-2, -1, 0, 0, 1, 2, 3, 3, 3, 2)
            0x32 -> intArrayOf(4, 3, 1, 0, 0, 1, 3, 4, 4, 3)
            0x33 -> intArrayOf(1, 1, 0, 0, -1, -1, -2, -2, -3, -3)
            else -> eq?.bands ?: IntArray(10)
        }
        copy(eq = EqReading(id, bands))
    }
    override fun setEqBands(profile: Int, bands: IntArray) = upd { copy(eq = EqReading(profile, bands)) }
    override fun setSpeakSensitivity(value: Int) = upd { copy(speakSensitivity = value) }
    override fun setSpeakTimeout(value: Int) = upd { copy(speakTimeout = value) }
    override fun setHeadGestures(on: Boolean) = upd { copy(headGestures = on) }
    override fun setBgmRoom(room: Int) = upd { copy(bgmRoom = room) }
    override fun skipHeadsetTrack(next: Boolean) = Unit
    override fun setSpeakToChat(on: Boolean) = upd { copy(speakToChat = on) }
    override fun setPauseOnRemoval(on: Boolean) = upd { copy(pauseOnRemoval = on) }
    override fun setDsee(on: Boolean) = upd { copy(dsee = on) }
    override fun setBgm(on: Boolean) = upd { copy(bgm = on) }
    override fun setUpmix(on: Boolean) = upd { copy(upmix = on) }
    override fun setPanel(option: PanelOption, on: Boolean) = upd {
        copy(panels = panels.mapValues { (key, panel) -> if (key == option) panel.copy(on = on) else panel })
    }
    override fun setPriority(mode: LinkPriority) = upd { copy(priority = mode) }
    override fun setSoundQuality(on: Boolean) = upd { copy(soundQuality = on) }
    override fun setAutoPower(value: Int) = upd { copy(autoPower = value) }
    override fun setVoiceGuidance(value: Int) = upd { copy(voiceGuidance = value) }
    override fun setQuickAccess(slot: Int, value: Int) = upd {
        val f = (quickAccess.functions ?: intArrayOf(0, 0)).copyOf().also { it[slot] = value }
        copy(quickAccess = quickAccess.copy(functions = f))
    }
    override fun refreshAll() = Unit
    override fun refreshBattery() = Unit
    override fun refreshSources() = Unit
    override fun switchSource(mac: String) = upd {
        copy(sources = sources.map { it.copy(isActive = it.mac == mac, connectedStatus = if (it.mac == mac) 1 else it.connectedStatus) },
            multiStatus = "Switched to ${sources.firstOrNull { it.mac == mac }?.name}")
    }
    override fun unpair(mac: String) = upd { copy(sources = sources.filterNot { it.mac == mac }) }
    override fun setPairingMode(enter: Boolean) = upd { copy(pairing = enter) }
    override fun setFixPlayback(fixed: Boolean) = upd { copy(playbackFixed = fixed) }
    override fun powerOff() = stop()
    override fun toggleHeadsetPlayback() = upd { copy(playing = !playing) }
    override fun setAutomationsPaused(paused: Boolean) = upd { copy(automationsPaused = paused) }
    override fun reloadRules() = Unit
    override fun reloadSourceFilter() = Unit
    override fun sendRaw(hex: String, table: Table): Boolean { frameLog.record('>', table.name, ByteArray(0), "raw $hex"); return true }
}
