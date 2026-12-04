package com.fencewatcher.sonyanc.protocol

/** One decoded, semantically meaningful piece of a frame. */
sealed interface DeviceEvent {
    data class Battery(val level: Int, val charging: Int) : DeviceEvent
    data class Noise(val state: NoiseState) : DeviceEvent
    data class Equalizer(val reading: EqReading) : DeviceEvent
    data class AutoPower(val mode: Int) : DeviceEvent

    data class PauseWhenTakenOff(val on: Boolean) : DeviceEvent
    data class SpeakToChat(val on: Boolean) : DeviceEvent
    data class SpeakToChatConfig(val sensitivity: Int, val timeout: Int) : DeviceEvent
    data class QuickAccessEnabled(val on: Boolean) : DeviceEvent
    data class QuickAccessFunctions(val functions: IntArray) : DeviceEvent

    data class Dsee(val on: Boolean) : DeviceEvent
    data class Bgm(val on: Boolean) : DeviceEvent
    data class Upmix(val on: Boolean) : DeviceEvent
    data class ConnectionPriority(val soundQuality: Boolean) : DeviceEvent
    data class LeAudio(val on: Boolean) : DeviceEvent

    data class Codec(val id: Int) : DeviceEvent
    data class Upscaling(val effect: Int, val status: Int) : DeviceEvent
    data class VoiceGuidance(val level: Int) : DeviceEvent
    data class Wear(val code: Int) : DeviceEvent

    /** A T1 head-gesture notification: ask T2 for the authoritative wear state. */
    data object WearHint : DeviceEvent

    data class DeviceList(val devices: List<MultipointDevice>) : DeviceEvent
    data object PeripheralSupported : DeviceEvent
    data class PlaybackFixed(val fixed: Boolean) : DeviceEvent
    data class SourceSwitch(val result: SourceSwitchResult) : DeviceEvent
    data class PairingMode(val active: Boolean) : DeviceEvent

    /** Names/status of the active AVRCP source, relayed by the headset. */
    data class HeadsetTrack(val metadata: com.fencewatcher.sonyanc.protocol.HeadsetMetadata) : DeviceEvent
    /** 1 play, 2 pause, 3 stop. */
    data class HeadsetPlayback(val status: Int) : DeviceEvent
}

/**
 * Turns a raw MDR frame into zero or more [DeviceEvent]s.
 *
 * Pure and table-aware: the two tables share command bytes, so the dispatch
 * always checks `frame.table` before interpreting a payload. Anything that does
 * not match a known shape produces no event, which is deliberate — a malformed
 * or unsupported frame must not turn into confident state on screen.
 */
object FrameEvents {

    fun decode(frame: MdrFrame): List<DeviceEvent> {
        val p = frame.payload
        if (p.size < 2) return emptyList()
        return when (p[0].toInt() and 0xFF) {
            0x23, 0x25 -> Payloads.battery(p)
                ?.let { listOf(DeviceEvent.Battery(it.percent, it.charging)) }
                ?: emptyList()

            0x67, 0x69 -> Payloads.noise(p)
                ?.let { listOf(DeviceEvent.Noise(it)) }
                ?: emptyList()

            0x57, 0x59 -> Payloads.eq(p)
                ?.let { listOf(DeviceEvent.Equalizer(it)) }
                ?: emptyList()

            0x27, 0x29 -> Payloads.autoPower(p)
                ?.let { listOf(DeviceEvent.AutoPower(it)) }
                ?: emptyList()

            0xF7, 0xF9 -> systemParam(p)

            0xFB, 0xFD -> Payloads.speakToChatConfig(p)
                ?.let { listOf(DeviceEvent.SpeakToChatConfig(it.first, it.second)) }
                ?: emptyList()

            0xE7, 0xE9 -> audioParam(p)

            0xE3 -> {
                if ((p[1].toInt() and 0xFF) != Commands.AUDIO_TYPE_LE_AUDIO) {
                    emptyList()
                } else {
                    Payloads.leAudio(p)
                        ?.let { listOf(DeviceEvent.LeAudio(it)) }
                        ?: emptyList()
                }
            }

            0x13, 0x15 -> common(p)

            0xF3 -> {
                if (frame.table == MdrTable.T2) {
                    Payloads.wear(p)
                        ?.let { listOf(DeviceEvent.Wear(it)) }
                        ?: emptyList()
                } else {
                    Payloads.invertedFlag(p, Commands.SYSTEM_TYPE_QUICK_ACCESS)
                        ?.let { listOf(DeviceEvent.QuickAccessEnabled(it)) }
                        ?: emptyList()
                }
            }

            0xF5 -> {
                val type = p[1].toInt() and 0xFF
                when (type) {
                    Commands.SYSTEM_TYPE_HEAD_GESTURE -> listOf(DeviceEvent.WearHint)
                    Commands.SYSTEM_TYPE_QUICK_ACCESS ->
                        Payloads.invertedFlag(p, Commands.SYSTEM_TYPE_QUICK_ACCESS)
                            ?.let { listOf(DeviceEvent.QuickAccessEnabled(it)) }
                            ?: emptyList()
                    else -> emptyList()
                }
            }

            0x47 -> {
                if (frame.table != MdrTable.T2) emptyList()
                else Payloads.voiceGuidance(p)
                    ?.let { listOf(DeviceEvent.VoiceGuidance(it)) }
                    ?: emptyList()
            }

            0x31 -> listOf(DeviceEvent.PeripheralSupported)

            0x37, 0x39 -> peripheral(p)

            0x3D -> Payloads.sourceSwitchResult(p)
                ?.let { listOf(DeviceEvent.SourceSwitch(it)) }
                ?: emptyList()

            0x35, 0x33 -> Payloads.pairingMode(p)
                ?.let { listOf(DeviceEvent.PairingMode(it)) }
                ?: emptyList()

            0xA7, 0xA9 -> playbackMetadata(p)
                ?.let { listOf(DeviceEvent.HeadsetTrack(it)) }
                ?: emptyList()

            0xA3, 0xA5 -> playbackStatus(p)
                ?.let { listOf(DeviceEvent.HeadsetPlayback(it)) }
                ?: emptyList()

            else -> emptyList()
        }
    }

    private fun systemParam(p: ByteArray): List<DeviceEvent> {
        val type = p[1].toInt() and 0xFF
        return when (type) {
            Commands.SYSTEM_TYPE_PAUSE_BY_WEARING -> Payloads.invertedFlag(p, type)
                ?.let { listOf(DeviceEvent.PauseWhenTakenOff(it)) }
                ?: emptyList()
            Commands.SYSTEM_TYPE_SPEAK_TO_CHAT -> Payloads.invertedFlag(p, type)
                ?.let { listOf(DeviceEvent.SpeakToChat(it)) }
                ?: emptyList()
            Commands.SYSTEM_TYPE_QUICK_ACCESS -> Payloads.quickAccess(p)
                ?.let { listOf(DeviceEvent.QuickAccessFunctions(it)) }
                ?: emptyList()
            else -> emptyList()
        }
    }

    private fun audioParam(p: ByteArray): List<DeviceEvent> {
        val type = p[1].toInt() and 0xFF
        return when (type) {
            Commands.AUDIO_TYPE_UPSCALING -> Payloads.plainFlag(p, type)
                ?.let { listOf(DeviceEvent.Dsee(it)) }
                ?: emptyList()
            Commands.AUDIO_TYPE_UPMIX_CINEMA -> Payloads.invertedFlag(p, type)
                ?.let { listOf(DeviceEvent.Upmix(it)) }
                ?: emptyList()
            Commands.AUDIO_TYPE_BGM -> Payloads.invertedFlag(p, type)
                ?.let { listOf(DeviceEvent.Bgm(it)) }
                ?: emptyList()
            Commands.AUDIO_TYPE_CONNECTION_MODE,
            Commands.AUDIO_TYPE_LE_AUDIO,
            -> Payloads.connectionMode(p)
                ?.let { listOf(DeviceEvent.ConnectionPriority(it)) }
                ?: emptyList()
            else -> emptyList()
        }
    }

    private fun common(p: ByteArray): List<DeviceEvent> {
        val type = p.getOrNull(1)?.toInt()?.and(0xFF) ?: return emptyList()
        return when (type) {
            Commands.COMMON_TYPE_AUDIO_CODEC -> Payloads.codec(p)
                ?.let { listOf(DeviceEvent.Codec(it)) }
                ?: emptyList()
            Commands.COMMON_TYPE_UPSCALING -> Payloads.upscaling(p)
                ?.let { listOf(DeviceEvent.Upscaling(it.first, it.second)) }
                ?: emptyList()
            else -> emptyList()
        }
    }

    private fun peripheral(p: ByteArray): List<DeviceEvent> {
        val type = p[1].toInt() and 0xFF
        return when (type) {
            Commands.PERI_TYPE_DEVICE_MANAGEMENT,
            Commands.PERI_TYPE_DEVICE_MANAGEMENT_COD,
            -> Payloads.deviceList(p)
                ?.let { listOf(DeviceEvent.DeviceList(it)) }
                ?: emptyList()

            Commands.PERI_TYPE_SOURCE_SWITCH -> {
                if (p.size < 3) return emptyList()
                val enabled = (p[2].toInt() and 0xFF) != 0
                listOf(DeviceEvent.PlaybackFixed(!enabled))
            }

            else -> emptyList()
        }
    }
}
