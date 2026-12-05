package com.fencewatcher.sonyanc.device

import com.fencewatcher.sonyanc.protocol.EqReading
import com.fencewatcher.sonyanc.protocol.HeadsetMetadata
import com.fencewatcher.sonyanc.protocol.MultipointDevice
import com.fencewatcher.sonyanc.protocol.NoiseState
import com.fencewatcher.sonyanc.protocol.QuickAccessState

enum class ConnectionStatus { STOPPED, CONNECTING, CONNECTED, WAITING, ERROR }

/**
 * Everything the UI needs, in one immutable snapshot. The service and the
 * activity both observe the same flow, so there is no broadcast protocol to
 * keep in sync and no second copy of the truth.
 */
data class HeadphoneState(
    val running: Boolean = false,
    val status: ConnectionStatus = ConnectionStatus.STOPPED,
    val statusMessage: String? = null,
    val address: String? = null,
    val name: String? = null,

    val battery: Int? = null,
    val charging: Boolean? = null,
    val batteryUpdatedAt: Long? = null,
    val batteryEstimate: String = "--",
    val batteryEstimateReliable: Boolean? = null,
    val batteryEstimateLowMinutes: Int? = null,
    val batteryEstimateHighMinutes: Int? = null,
    val batteryEstimateObservedMinutes: Int? = null,
    val batteryRatePerHour: Double? = null,
    val noise: NoiseState? = null,
    val wearCode: Int? = null,
    val worn: Boolean? = null,

    val codec: Int? = null,
    val ldac: Boolean? = null,
    val eq: EqReading? = null,
    val eqBusy: Boolean = false,

    val mediaPlaying: Boolean = false,
    val automationsPaused: Boolean = false,
    /** Track names relayed by the headset for its active AVRCP source. */
    val headsetTrack: HeadsetMetadata? = null,
    /** 1 play, 2 pause, 3 stop. */
    val headsetPlaybackStatus: Int? = null,

    val autoPower: Int? = null,
    val speakToChat: Boolean? = null,
    val speakToChatSensitivity: Int? = null,
    val speakToChatTimeout: Int? = null,
    val pauseWhenTakenOff: Boolean? = null,
    val dsee: Boolean? = null,
    val bgm: Boolean? = null,
    val upmix: Boolean? = null,
    val connectionSoundQuality: Boolean? = null,
    val voiceGuidance: Int? = null,
    val upscalingStatus: Int? = null,
    val upscalingEffect: Int? = null,

    val quickAccess: QuickAccessState = QuickAccessState(null, null),
    val peripherals: List<MultipointDevice> = emptyList(),
    val peripheralSupported: Boolean? = null,
    val playbackFixed: Boolean? = null,
    val pairingMode: Boolean? = null,
    val multiStatus: String? = null,
    val leAudio: Boolean? = null,
) {
    val isConnected: Boolean get() = status == ConnectionStatus.CONNECTED
    val isWaiting: Boolean get() = status == ConnectionStatus.WAITING
}
