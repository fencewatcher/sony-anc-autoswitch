package com.fencewatcher.sonyanc.device

import com.fencewatcher.sonyanc.data.BatteryEstimator
import com.fencewatcher.sonyanc.protocol.PanelOption
import com.fencewatcher.sonyanc.protocol.PanelSwitch
import com.fencewatcher.sonyanc.protocol.LinkPriority
import com.fencewatcher.sonyanc.protocol.Battery
import com.fencewatcher.sonyanc.protocol.Codecs
import com.fencewatcher.sonyanc.protocol.DeviceEvent
import com.fencewatcher.sonyanc.protocol.EqReading
import com.fencewatcher.sonyanc.protocol.NAME_NOTHING
import com.fencewatcher.sonyanc.protocol.NoiseState
import com.fencewatcher.sonyanc.protocol.QuickAccess
import com.fencewatcher.sonyanc.protocol.Source
import com.fencewatcher.sonyanc.protocol.TrackNames

enum class Link { STOPPED, CONNECTING, CONNECTED, WAITING, ERROR }

/**
 * Everything the UI needs, as one immutable snapshot. The service and the
 * activity observe the same flow; there is no second copy of the truth.
 * Nullable fields mean "not read from the headset yet".
 */
data class HeadsetState(
    val running: Boolean = false,
    val link: Link = Link.STOPPED,
    val message: String? = null,
    val address: String? = null,
    val name: String? = null,

    val battery: Battery? = null,
    val batteryAt: Long? = null,
    val estimate: BatteryEstimator.Result? = null,

    val noise: NoiseState? = null,
    val worn: Boolean? = null,
    val codec: Int? = null,
    val eq: EqReading? = null,
    val eqBusy: Boolean = false,

    /** Audio is playing, as the rules see it (headset status wins over the phone). */
    val playing: Boolean = false,
    val automationsPaused: Boolean = false,
    val track: TrackNames? = null,
    val playbackStatus: Int? = null,

    val autoPower: Int? = null,
    val speakToChat: Boolean? = null,
    val speakSensitivity: Int? = null,
    val speakTimeout: Int? = null,
    val gestureAvailable: Boolean? = null,
    val headGestures: Boolean? = null,
    val bgmRoom: Int? = null,
    val pauseOnRemoval: Boolean? = null,
    val dsee: Boolean? = null,
    val bgm: Boolean? = null,
    val upmix: Boolean? = null,
    val soundQuality: Boolean? = null,
    val voiceGuidance: Int? = null,
    val upscalingEffect: Int? = null,
    val upscalingStatus: Int? = null,
    val panels: Map<PanelOption, PanelSwitch> = emptyMap(),
    val priorities: Set<LinkPriority> = emptySet(),
    val priority: LinkPriority? = null,
    val linkAvailability: DeviceEvent.LinkAvailability? = null,
    val priorityBusy: Boolean = false,
    val quickAccess: QuickAccess = QuickAccess(null, null),

    val sources: List<Source> = emptyList(),
    val peripheral: Boolean? = null,
    val playbackFixed: Boolean? = null,
    val pairing: Boolean? = null,
    val multiStatus: String? = null,
) {
    fun canSetPriority(mode: LinkPriority) =
        isConnected && !priorityBusy && linkAvailability?.enabled == true &&
            priority in priorities && mode in priorities && priority != mode

    val isConnected: Boolean get() = link == Link.CONNECTED
    val isCharging: Boolean get() = battery?.isCharging == true
    val isLdac: Boolean get() = codec == Codecs.LDAC

    /** State that belongs to a live link and is meaningless once it drops. */
    fun withoutLinkReadouts() = copy(
        codec = null, worn = null, noise = null, eq = null, soundQuality = null,
        panels = emptyMap(), priorities = emptySet(), priority = null, linkAvailability = null, priorityBusy = false,
        upscalingEffect = null, upscalingStatus = null, track = null, playbackStatus = null,
        gestureAvailable = null, headGestures = null, bgmRoom = null, bgm = null,
        speakSensitivity = null, speakTimeout = null, speakToChat = null,
        eqBusy = false,
    )

    /** Back to a blank slate for [Headset.stop]; keeps only identity and user settings. */
    fun cleared() = HeadsetState(
        address = address, automationsPaused = automationsPaused, message = "Stopped",
    )

    /** Pure reduction of one decoded event. Side effects (history, rules) live in [Headset]. */
    fun reduce(e: DeviceEvent): HeadsetState = when (e) {
        is DeviceEvent.BatteryReading -> copy(battery = e.battery)
        is DeviceEvent.Noise -> copy(noise = e.state)
        is DeviceEvent.Equalizer -> copy(eq = e.reading)
        is DeviceEvent.AutoPower -> copy(autoPower = e.mode)
        is DeviceEvent.HeadGestures -> copy(headGestures = e.on)
        is DeviceEvent.GestureAvailable -> copy(gestureAvailable = e.available)
        is DeviceEvent.PauseOnRemoval -> copy(pauseOnRemoval = e.on)
        is DeviceEvent.SpeakToChat -> copy(speakToChat = e.on)
        is DeviceEvent.SpeakToChatConfig -> copy(speakSensitivity = e.sensitivity, speakTimeout = e.timeout)
        is DeviceEvent.QuickAccessEnabled -> copy(quickAccess = quickAccess.copy(enabled = e.on))
        is DeviceEvent.QuickAccessFunctions -> copy(quickAccess = quickAccess.copy(functions = e.functions))
        is DeviceEvent.Dsee -> copy(dsee = e.on)
        is DeviceEvent.Bgm -> copy(bgm = e.on, bgmRoom = e.room)
        is DeviceEvent.Upmix -> copy(upmix = e.on)
        is DeviceEvent.SoundQualityPriority -> copy(soundQuality = e.on)
        is DeviceEvent.LinkAvailability -> copy(linkAvailability = e)
        is DeviceEvent.Priority -> copy(priority = e.mode)
        is DeviceEvent.PanelStatus -> copy(panels = panels.mapValues { (_, v) ->
            if (v.slot == e.slot) v.copy(available = e.available) else v
        })
        is DeviceEvent.PanelValue -> copy(panels = panels.mapValues { (_, v) ->
            if (v.slot == e.slot) v.copy(on = e.on) else v
        })
        is DeviceEvent.Codec -> copy(codec = e.id)
        is DeviceEvent.Upscaling -> copy(upscalingEffect = e.effect, upscalingStatus = e.status)
        is DeviceEvent.VoiceGuidance -> copy(voiceGuidance = e.level)
        is DeviceEvent.Wear -> copy(worn = e.code == 0x00)
        is DeviceEvent.Sources -> copy(sources = e.list, peripheral = true)
        DeviceEvent.PeripheralSupported -> copy(peripheral = true)
        is DeviceEvent.PlaybackFixed -> copy(playbackFixed = e.fixed)
        is DeviceEvent.PairingMode -> copy(pairing = e.active)
        is DeviceEvent.Track -> when {
            e.names.settled -> copy(track = e.names)
            e.names.trackStatus == NAME_NOTHING -> copy(track = null)
            else -> this
        }
        is DeviceEvent.PlaybackStatus -> copy(playbackStatus = e.status)
        is DeviceEvent.SourceSwitch -> {
            val who = sources.firstOrNull { it.mac == e.mac }?.name ?: e.mac
            copy(multiStatus = if (e.ok) "Switched to $who" else "Switch to $who refused (0x%02x)".format(e.code))
        }
        DeviceEvent.WearHint, is DeviceEvent.ProtocolInfo -> this
    }
}
