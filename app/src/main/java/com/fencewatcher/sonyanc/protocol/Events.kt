package com.fencewatcher.sonyanc.protocol

/** One decoded, meaningful piece of a frame. */
sealed interface DeviceEvent {
    data class BatteryReading(val battery: Battery) : DeviceEvent
    data class Noise(val state: NoiseState) : DeviceEvent
    data class Equalizer(val reading: EqReading) : DeviceEvent
    data class AutoPower(val mode: Int) : DeviceEvent

    data class GestureAvailable(val available: Boolean) : DeviceEvent
    data class HeadGestures(val on: Boolean) : DeviceEvent
    data class PauseOnRemoval(val on: Boolean) : DeviceEvent
    data class SpeakToChat(val on: Boolean) : DeviceEvent
    data class SpeakToChatConfig(val sensitivity: Int, val timeout: Int) : DeviceEvent
    data class QuickAccessEnabled(val on: Boolean) : DeviceEvent
    class QuickAccessFunctions(val functions: IntArray) : DeviceEvent

    data class Dsee(val on: Boolean) : DeviceEvent
    data class Bgm(val on: Boolean, val room: Int? = null) : DeviceEvent
    data class Upmix(val on: Boolean) : DeviceEvent
    data class SoundQualityPriority(val on: Boolean) : DeviceEvent
    data class LinkAvailability(val enabled: Boolean, val secondary: Boolean) : DeviceEvent
    data class Priority(val mode: LinkPriority) : DeviceEvent
    data class PanelStatus(val slot: Int, val available: Boolean) : DeviceEvent
    data class PanelValue(val slot: Int, val on: Boolean) : DeviceEvent

    data class Codec(val id: Int) : DeviceEvent
    data class Upscaling(val effect: Int, val status: Int) : DeviceEvent
    data class VoiceGuidance(val level: Int) : DeviceEvent
    data class Wear(val code: Int) : DeviceEvent

    /** A T1 head-gesture notification: ask T2 for the authoritative wear state. */
    data object WearHint : DeviceEvent

    data class Sources(val list: List<Source>) : DeviceEvent
    data object PeripheralSupported : DeviceEvent
    data class PlaybackFixed(val fixed: Boolean) : DeviceEvent
    data class SourceSwitch(val ok: Boolean, val code: Int, val mac: String) : DeviceEvent
    data class PairingMode(val active: Boolean) : DeviceEvent

    data class Track(val names: TrackNames) : DeviceEvent
    data class PlaybackStatus(val status: Int) : DeviceEvent

    /** Reply to the protocol-info handshake: payload length distinguishes v1 (4) from v2 (8). */
    data class ProtocolInfo(val size: Int) : DeviceEvent
}
