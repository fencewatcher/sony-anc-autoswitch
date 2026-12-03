package com.fencewatcher.sonyanc.data

import android.content.Context

/**
 * Small, per-device settings store. The noise-control preferences live here
 * because the ambient payload carries level, voice passthrough and auto ambient
 * together; the headset remembers them by itself, but the app needs a local
 * copy to rebuild that payload after a reconnect.
 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("anc_settings", Context.MODE_PRIVATE)

    var selectedAddress: String?
        get() = prefs.getString(KEY_SELECTED, null)
        set(value) = prefs.edit().putString(KEY_SELECTED, value).apply()

    var automationsPaused: Boolean
        get() = prefs.getBoolean(KEY_PAUSED, false)
        set(value) = prefs.edit().putBoolean(KEY_PAUSED, value).apply()

    fun ambientLevel(address: String?): Int =
        prefs.getInt("ambient_level_${address.orEmpty()}", 20).coerceIn(1, 20)

    fun setAmbientLevel(address: String?, value: Int) {
        prefs.edit().putInt("ambient_level_${address.orEmpty()}", value.coerceIn(1, 20)).apply()
    }

    fun voicePassthrough(address: String?): Boolean =
        prefs.getBoolean("voice_passthrough_${address.orEmpty()}", false)

    fun setVoicePassthrough(address: String?, value: Boolean) {
        prefs.edit().putBoolean("voice_passthrough_${address.orEmpty()}", value).apply()
    }

    fun autoAmbient(address: String?): Boolean =
        prefs.getBoolean("auto_ambient_${address.orEmpty()}", false)

    fun setAutoAmbient(address: String?, value: Boolean) {
        prefs.edit().putBoolean("auto_ambient_${address.orEmpty()}", value).apply()
    }

    /** 0 standard, 1 high, 2 low — the noise-adaptive sensitivity byte. */
    fun adaptiveSensitivity(address: String?): Int =
        prefs.getInt("adaptive_sensitivity_${address.orEmpty()}", 0).coerceIn(0, 2)

    fun setAdaptiveSensitivity(address: String?, value: Int) {
        prefs.edit().putInt("adaptive_sensitivity_${address.orEmpty()}", value.coerceIn(0, 2)).apply()
    }

    private companion object {
        const val KEY_SELECTED = "selected_address"
        const val KEY_PAUSED = "automations_paused"
    }
}
