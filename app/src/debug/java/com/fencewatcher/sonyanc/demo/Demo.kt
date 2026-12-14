package com.fencewatcher.sonyanc.demo

import android.content.Intent
import com.fencewatcher.sonyanc.App

/**
 * Debug-only: `am start -n …/.MainActivity --ez demo true --ei track 1` swaps
 * in a canned headset and tracks so the UI can be exercised on an emulator.
 */
object Demo {
    private var headset: DemoHeadset? = null
    private var media: DemoMedia? = null

    fun install(app: App, intent: Intent) {
        if (!intent.getBooleanExtra("demo", false) && headset == null) return
        val h = headset ?: DemoHeadset(app.history).also { headset = it; app.headset = it }
        val m = media ?: DemoMedia().also { media = it; app.playingOverride = it.state }
        app.demoTransport = { step ->
            m.transport(step)
            h.setDemoPlaying(m.state.value.track?.isPlaying == true)
        }
        if (intent.hasExtra("track")) m.select(intent.getIntExtra("track", 0))
        h.setDemoPlaying(m.state.value.track?.isPlaying == true)
        if (intent.hasExtra("link")) h.setDemoLink(intent.getStringExtra("link"))
    }
}
