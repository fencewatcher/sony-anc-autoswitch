package com.fencewatcher.sonyanc.data

import android.content.Context
import com.fencewatcher.sonyanc.protocol.NoiseMode
import com.fencewatcher.sonyanc.protocol.NoiseState

/**
 * Small per-device settings store. The headset remembers its noise-control
 * preferences, but the SET payload carries all of them at once, so the app
 * keeps a local copy to rebuild it after a reconnect.
 */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("anc_settings", Context.MODE_PRIVATE)

    var selectedAddress: String?
        get() = p.getString("selected_address", null)
        set(v) = p.edit().putString("selected_address", v).apply()

    /** The user started the service and has not stopped it: bring it back after a reboot or an update. */
    var serviceWanted: Boolean
        get() = p.getBoolean("service_wanted", false)
        set(v) = p.edit().putBoolean("service_wanted", v).apply()

    var askedBluetooth: Boolean
        get() = p.getBoolean("asked_bluetooth", false)
        set(v) = p.edit().putBoolean("asked_bluetooth", v).apply()

    var automationsPaused: Boolean
        get() = p.getBoolean("automations_paused", false)
        set(v) = p.edit().putBoolean("automations_paused", v).apply()

    var sourceFilter: SourceFilter
        get() = SourceFilter(
            SourceMode.from(p.getString("source_mode", null)),
            p.getStringSet("source_packages", emptySet()).orEmpty().toSet(),
        )
        set(v) = p.edit().putString("source_mode", v.mode.id).putStringSet("source_packages", v.packages).apply()

    /** Packages that have had a media session while the app was looking, newest first. Feeds the app picker. */
    val seenApps: List<String>
        get() = p.getString("seen_apps", "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun noteSeen(pkg: String) {
        val list = seenApps
        if (list.firstOrNull() == pkg) return
        p.edit().putString("seen_apps", (listOf(pkg) + list.filter { it != pkg }).take(30).joinToString("\n")).apply()
    }

    /** The last-known noise preferences for [address], as an NC state to build on. */
    fun noise(address: String?, mode: NoiseMode = NoiseMode.NC): NoiseState {
        val a = address.orEmpty()
        return NoiseState(
            mode = mode,
            ambientLevel = p.getInt("ambient_level_$a", 20).coerceIn(1, 20),
            voicePassthrough = p.getBoolean("voice_passthrough_$a", false),
            adaptive = p.getBoolean("auto_ambient_$a", false),
            sensitivity = p.getInt("adaptive_sensitivity_$a", 0).coerceIn(0, 2),
        )
    }

    fun remember(address: String?, s: NoiseState) {
        val a = address.orEmpty()
        p.edit()
            .putInt("ambient_level_$a", s.ambientLevel.coerceIn(1, 20))
            .putBoolean("voice_passthrough_$a", s.voicePassthrough)
            .putBoolean("auto_ambient_$a", s.adaptive)
            .putInt("adaptive_sensitivity_$a", s.sensitivity.coerceIn(0, 2))
            .apply()
    }
}
