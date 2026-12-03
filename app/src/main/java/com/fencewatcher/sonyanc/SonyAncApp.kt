package com.fencewatcher.sonyanc

import android.app.Application
import com.fencewatcher.sonyanc.device.HeadphoneController

class SonyAncApp : Application() {
    lateinit var controller: HeadphoneController
        private set

    override fun onCreate() {
        super.onCreate()
        controller = HeadphoneController(this)
    }
}
