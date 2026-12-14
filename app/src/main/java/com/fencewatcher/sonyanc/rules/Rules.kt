package com.fencewatcher.sonyanc.rules

import java.util.Calendar

/**
 * User-defined "when X, do Y" rules. A rule binds one trigger to an ordered
 * action list and optional conditions. Rules are evaluated in order and the
 * first enabled match wins, so order is part of the behaviour.
 *
 * The ids below are persisted; do not rename them.
 */
enum class Trigger(val id: String, val label: String) {
    PLAYBACK_START("playback_start", "Playback starts"),
    PLAYBACK_STOP("playback_stop", "Playback stops"),
    DEVICE_CONNECTED("device_connected", "Headphones connect"),
    DEVICE_DISCONNECTED("device_disconnected", "Headphones disconnect"),
    BATTERY_LOW("battery_low", "Battery drops below 20%"),
    HEADPHONES_ON("headphones_on", "Headphones put on"),
    HEADPHONES_OFF("headphones_off", "Headphones taken off"),
    ACTIVITY_STILL("activity_still", "Sitting still"),
    ACTIVITY_WALK("activity_walk", "Walking"),
    ACTIVITY_RUN("activity_run", "Running"),
    ACTIVITY_VEHICLE("activity_vehicle", "In a vehicle"),
    ;

    val isActivity: Boolean get() = id.startsWith("activity_")

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: PLAYBACK_START
    }
}

enum class ActionType(val id: String, val label: String) {
    NONE("none", "Do nothing"),
    SET_MODE("set_mode", "Noise control"),
    SET_AMBIENT_LEVEL("set_ambient_level", "Ambient level"),
    SET_EQ_PRESET("set_eq_preset", "EQ preset"),
    SET_SPEAK_TO_CHAT("speak_to_chat", "Speak-to-chat"),
    SET_PAUSE_TAKEN_OFF("pause_taken_off", "Pause when taken off"),
    SET_DSEE("dsee", "DSEE Extreme"),
    SET_BGM("bgm", "BGM"),
    SET_UPMIX("upmix", "Upmix / Cinema"),
    SET_VOICE_PASSTHROUGH("voice_passthrough", "Voice passthrough"),
    SET_AUTO_AMBIENT("auto_ambient", "Noise adaptive"),
    SET_ADAPTIVE_SENSITIVITY("adaptive_sensitivity", "Adaptive sensitivity"),
    SET_AUTO_POWER("auto_power", "Auto power off"),
    SET_VOICE_GUIDANCE("voice_guidance", "Voice guidance volume"),
    ;

    val isToggle: Boolean get() = this in TOGGLES

    companion object {
        private val TOGGLES = setOf(
            SET_SPEAK_TO_CHAT, SET_PAUSE_TAKEN_OFF, SET_DSEE, SET_BGM,
            SET_UPMIX, SET_VOICE_PASSTHROUGH, SET_AUTO_AMBIENT,
        )

        fun from(id: String) = entries.firstOrNull { it.id == id } ?: NONE
    }
}

enum class RuleMode(val id: String, val label: String) {
    NC("nc", "Noise cancelling"),
    AMBIENT("ambient", "Ambient"),
    OFF("off", "Off"),
    ;

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: NC
    }
}

enum class AutoPowerMode(val id: String, val label: String) {
    NEVER("never", "Never"),
    WHEN_TAKEN_OFF("taken_off", "When taken off"),
    ;

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: WHEN_TAKEN_OFF
    }
}

enum class ConditionType(val id: String, val label: String) {
    TIME_WINDOW("time_window", "Time window"),
    WORN("worn", "Worn state"),
    BATTERY_ABOVE("battery_above", "Battery above"),
    ;

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: TIME_WINDOW
    }
}

data class Action(
    val type: ActionType = ActionType.NONE,
    val mode: RuleMode = RuleMode.NC,
    val value: Int = 0,
    val presetId: Int = 0,
    val power: AutoPowerMode = AutoPowerMode.WHEN_TAKEN_OFF,
)

data class Condition(
    val type: ConditionType = ConditionType.TIME_WINDOW,
    /** ISO days, 1 = Monday … 7 = Sunday. Empty = every day. */
    val days: Set<Int> = emptySet(),
    val startMinute: Int = 22 * 60,
    val endMinute: Int = 6 * 60,
    val worn: Boolean = true,
    val percent: Int = 50,
)

data class Rule(
    val id: String,
    val trigger: Trigger,
    val actions: List<Action> = listOf(Action()),
    val conditions: List<Condition> = emptyList(),
    val enabled: Boolean = true,
)

data class RuleContext(
    val worn: Boolean? = null,
    val batteryPercent: Int? = null,
    val now: Long = System.currentTimeMillis(),
)

object RuleEngine {
    fun firstMatch(rules: List<Rule>, trigger: Trigger, context: RuleContext): Rule? =
        rules.firstOrNull { it.enabled && it.trigger == trigger && conditionsMet(it.conditions, context) }

    fun conditionsMet(conditions: List<Condition>, context: RuleContext): Boolean =
        conditions.all { met(it, context) }

    fun hasActivityRules(rules: List<Rule>) = rules.any { it.enabled && it.trigger.isActivity }

    private fun met(c: Condition, ctx: RuleContext): Boolean = when (c.type) {
        // Unknown wear must not read as "not worn": that would fire the wrong
        // branch before the headphones have answered.
        ConditionType.WORN -> ctx.worn != null && ctx.worn == c.worn
        ConditionType.BATTERY_ABOVE -> ctx.batteryPercent != null && ctx.batteryPercent >= c.percent
        ConditionType.TIME_WINDOW -> inWindow(c, ctx.now)
    }

    private fun inWindow(c: Condition, now: Long): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val day = if (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) 7 else cal.get(Calendar.DAY_OF_WEEK) - 1
        val start = c.startMinute.coerceIn(0, 1439)
        val end = c.endMinute.coerceIn(0, 1439)
        fun ok(d: Int) = c.days.isEmpty() || d in c.days

        if (start == end) return ok(day)
        if (start < end) return ok(day) && minute in start until end
        // Overnight window: the early-morning half belongs to the previous day.
        val yesterday = if (day == 1) 7 else day - 1
        return (ok(day) && minute >= start) || (ok(yesterday) && minute < end)
    }
}
