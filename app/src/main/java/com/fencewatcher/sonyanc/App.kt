package com.fencewatcher.sonyanc

import android.app.Application
import com.fencewatcher.sonyanc.data.BatteryHistory
import com.fencewatcher.sonyanc.data.NowPlayingMonitor
import com.fencewatcher.sonyanc.data.Prefs
import com.fencewatcher.sonyanc.device.Headset
import com.fencewatcher.sonyanc.device.HeadsetApi

/** Process-wide singletons. Nothing here touches Bluetooth until the service starts the headset. */
class App : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var history: BatteryHistory
        private set
    lateinit var headset: HeadsetApi
        internal set
    lateinit var nowPlaying: NowPlayingMonitor
        private set

    /** Debug builds can replace the media feed with canned tracks; release builds never set this. */
    var playingOverride: kotlinx.coroutines.flow.StateFlow<com.fencewatcher.sonyanc.data.NowPlayingState>? = null
        internal set

    internal var demoTransport: ((Int) -> Unit)? = null

    val playing get() = playingOverride ?: nowPlaying.state

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        history = BatteryHistory(this)
        headset = Headset(this, prefs, history)
        nowPlaying = NowPlayingMonitor(this)
    }
}
