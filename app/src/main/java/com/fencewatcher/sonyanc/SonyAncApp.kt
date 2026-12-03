package com.fencewatcher.sonyanc

import android.app.Application
import com.fencewatcher.sonyanc.data.NowPlayingMonitor
import com.fencewatcher.sonyanc.device.HeadphoneController

class SonyAncApp : Application() {
    lateinit var controller: HeadphoneController
        private set

    lateinit var nowPlaying: NowPlayingMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        controller = HeadphoneController(this)
        nowPlaying = NowPlayingMonitor(this).also { it.start() }
    }
}
