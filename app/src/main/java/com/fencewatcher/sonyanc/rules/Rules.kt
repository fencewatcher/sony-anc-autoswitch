package com.fencewatcher.sonyanc.rules

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * User-defined "when X, do Y" rules. The original hard-coded policy
 * (play → NC, pause → ambient) is simply the default rule set.
 *
 * A rule binds one trigger to an ordered action list and optional conditions.
 * Rules are evaluated in order and the first enabled match wins, so ordering is
 * part of the behaviour, not decoration.
 */
enum class Trigger(val id: String, val label: String) {
    PLAYBACK_START("playback_start", "Playback starts"),
    PLAYBACK_STOP("playback_stop", "Playback stops"),
    DEVICE_CONNECTED("device_connected", "Headphones connect"),
    DEVICE_DISCONNECTED("device_disconnected", "Headphones disconnect"),
    BATTERY_LOW("battery_low", "Battery drops below 20%"),
    HEADPHONES_ON("headphones_on", "Headphones put on"),
    HEADPHONES_OFF("headphones_off", "Headphones taken off"),
    ACTIVITY_STILL("activity_still", "Activity: sitting still"),
    ACTIVITY_WALK("activity_walk", "Activity: walking"),
    ACTIVITY_RUN("activity_run", "Activity: running"),
    ACTIVITY_VEHICLE("activity_vehicle", "Activity: in a vehicle"),
    ;

    companion object {
        fun from(id: String) = entries.firstOrNull { it.id == id } ?: PLAYBACK_START
    }
}

enum class ActionType(val id: String, val label: String) {
    NONE("none", "Do nothing"),
    SET_MODE("set_mode", "Set noise control"),
    SET_AMBIENT_LEVEL("set_ambient_level", "Set ambient level"),
    SET_EQ_PRESET("set_eq_preset", "Set EQ preset"),
    SET_SPEAK_TO_CHAT("speak_to_chat", "Speak-to-chat"),
    SET_PAUSE_TAKEN_OFF("pause_taken_off", "Pause when taken off"),
    SET_DSEE("dsee", "DSEE Extreme"),
    SET_BGM("bgm", "BGM"),
    SET_UPMIX("upmix", "Upmix / Cinema"),
    SET_VOICE_PASSTHROUGH("voice_passthrough", "Voice passthrough"),
    SET_AUTO_AMBIENT("auto_ambient", "Noise adaptive"),
    SET_ADAPTIVE_SENSITIVITY("adaptive_sensitivity", "Noise adaptive sensitivity"),
    SET_AUTO_POWER("auto_power", "Auto power off"),
    SET_VOICE_GUIDANCE("voice_guidance", "Voice guidance volume"),
    ;

    companion object {
        val TOGGLES = setOf(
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
    NEVER("never", "Never turn off"),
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
        rules.firstOrNull { rule ->
            rule.enabled && rule.trigger == trigger && conditionsMet(rule.conditions, context)
        }

    fun conditionsMet(conditions: List<Condition>, context: RuleContext): Boolean =
        conditions.all { met(it, context) }

    private fun met(condition: Condition, context: RuleContext): Boolean = when (condition.type) {
        // Unknown wear must not read as "not worn": that would fire the wrong
        // branch before the headphones answer.
        ConditionType.WORN -> context.worn != null && context.worn == condition.worn
        ConditionType.BATTERY_ABOVE ->
            context.batteryPercent != null && context.batteryPercent >= condition.percent
        ConditionType.TIME_WINDOW -> inWindow(condition, context.now)
    }

    private fun inWindow(condition: Condition, now: Long): Boolean {
        val calendar = Calendar.getInstance().apply { timeInMillis = now }
        val minute = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val isoDay = if (calendar.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY) {
            7
        } else {
            calendar.get(Calendar.DAY_OF_WEEK) - 1
        }
        val start = condition.startMinute.coerceIn(0, 1439)
        val end = condition.endMinute.coerceIn(0, 1439)
        fun dayOk(day: Int) = condition.days.isEmpty() || day in condition.days

        if (start == end) return dayOk(isoDay)
        if (start < end) return dayOk(isoDay) && minute in start until end

        val previousDay = if (isoDay == 1) 7 else isoDay - 1
        return (dayOk(isoDay) && minute >= start) || (dayOk(previousDay) && minute < end)
    }
}

object RulesStore {
    private const val PREFS = "anc_automation"
    private const val KEY_RULES = "rules"
    private const val KEY_REPAIRED = "rules_repaired_v3"

    fun defaultRules(): List<Rule> = listOf(
        Rule("start", Trigger.PLAYBACK_START, listOf(Action(ActionType.SET_MODE, RuleMode.NC))),
        Rule("stop", Trigger.PLAYBACK_STOP, listOf(Action(ActionType.SET_MODE, RuleMode.AMBIENT))),
    )

    fun load(context: Context): List<Rule> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RULES, null) ?: return defaultRules()
        val parsed = runCatching { parse(JSONArray(raw)) }.getOrElse { return defaultRules() }
        return repairOnce(context, prefs, parsed)
    }

    fun save(context: Context, rules: List<Rule>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RULES, encode(rules).toString())
            .apply()
    }

    /**
     * One-time repair for the 2.04/2.05 editor bug that saved "playback stops"
     * as noise cancelling. Narrow on purpose: factory ids, both halves equal,
     * only once.
     */
    private fun repairOnce(
        context: Context,
        prefs: android.content.SharedPreferences,
        rules: List<Rule>,
    ): List<Rule> {
        if (prefs.getBoolean(KEY_REPAIRED, false)) return rules
        prefs.edit().putBoolean(KEY_REPAIRED, true).apply()
        val start = rules.firstOrNull { it.id == "start" }
        val stop = rules.firstOrNull { it.id == "stop" }
        val bothNc = start?.actions?.singleOrNull()?.let {
            it.type == ActionType.SET_MODE && it.mode == RuleMode.NC
        } == true && stop?.actions?.singleOrNull()?.let {
            it.type == ActionType.SET_MODE && it.mode == RuleMode.NC
        } == true
        if (!bothNc) return rules
        val fixed = rules.map {
            if (it.id == "stop") {
                it.copy(actions = listOf(Action(ActionType.SET_MODE, RuleMode.AMBIENT)))
            } else {
                it
            }
        }
        save(context, fixed)
        return fixed
    }

    private fun encode(rules: List<Rule>): JSONArray = JSONArray().apply {
        rules.forEach { rule ->
            put(JSONObject().apply {
                put("id", rule.id)
                put("trigger", rule.trigger.id)
                put("enabled", rule.enabled)
                put("actions", JSONArray().apply { rule.actions.forEach { put(it.toJson()) } })
                put("conditions", JSONArray().apply { rule.conditions.forEach { put(it.toJson()) } })
            })
        }
    }

    private fun Action.toJson(): JSONObject = JSONObject().apply {
        put("type", type.id)
        put("mode", mode.id)
        put("value", value)
        put("presetId", presetId)
        put("power", power.id)
    }

    private fun Condition.toJson(): JSONObject = JSONObject().apply {
        put("type", type.id)
        put("days", JSONArray().apply { days.sorted().forEach { put(it) } })
        put("startMinute", startMinute)
        put("endMinute", endMinute)
        put("worn", worn)
        put("percent", percent)
    }

    private fun parse(array: JSONArray): List<Rule> = (0 until array.length()).mapNotNull { index ->
        val obj = array.optJSONObject(index) ?: return@mapNotNull null
        val actions = obj.optJSONArray("actions")?.let { list ->
            (0 until list.length()).mapNotNull { list.optJSONObject(it)?.toAction() }
        } ?: listOfNotNull(obj.optJSONObject("action")?.toAction())
        Rule(
            id = obj.optString("id", "rule$index"),
            trigger = Trigger.from(obj.optString("trigger")),
            actions = actions.ifEmpty { listOf(Action()) },
            conditions = obj.optJSONArray("conditions")?.let { list ->
                (0 until list.length()).mapNotNull { list.optJSONObject(it)?.toCondition() }
            } ?: emptyList(),
            enabled = obj.optBoolean("enabled", true),
        )
    }

    private fun JSONObject.toAction(): Action = Action(
        type = ActionType.from(optString("type", "none")),
        mode = RuleMode.from(optString("mode", "nc")),
        value = optInt("value", 0),
        presetId = optInt("presetId", 0),
        power = AutoPowerMode.from(optString("power", "taken_off")),
    )

    private fun JSONObject.toCondition(): Condition {
        val days = mutableSetOf<Int>()
        optJSONArray("days")?.let { array ->
            for (i in 0 until array.length()) days += array.optInt(i, 0)
        }
        return Condition(
            type = ConditionType.from(optString("type", "time_window")),
            days = days.filter { it in 1..7 }.toSet(),
            startMinute = optInt("startMinute", 22 * 60),
            endMinute = optInt("endMinute", 6 * 60),
            worn = optBoolean("worn", true),
            percent = optInt("percent", 50),
        )
    }

    fun describe(rule: Rule): String {
        val body = rule.actions.filter { it.type != ActionType.NONE }
            .joinToString(" + ") { describeAction(it) }
            .ifEmpty { "Do nothing" }
        val condition = describeConditions(rule.conditions)
        return if (condition.isEmpty()) body else "$body, $condition"
    }

    fun describeAction(action: Action): String {
        if (action.type in ActionType.TOGGLES) {
            return "${action.type.label}: ${if (action.value != 0) "on" else "off"}"
        }
        return when (action.type) {
            ActionType.NONE -> "Do nothing"
            ActionType.SET_MODE -> "Set ${action.mode.label.lowercase()}"
            ActionType.SET_AMBIENT_LEVEL -> "Set ambient level to ${action.value}"
            ActionType.SET_EQ_PRESET -> "Set EQ to ${presetName(action.presetId)}"
            ActionType.SET_ADAPTIVE_SENSITIVITY ->
                "Noise adaptive sensitivity: ${sensitivityLabel(action.value)}"
            ActionType.SET_AUTO_POWER -> "Auto power off: ${action.power.label.lowercase()}"
            ActionType.SET_VOICE_GUIDANCE -> "Voice guidance volume ${action.value}"
            else -> action.type.label
        }
    }

    fun describeConditions(conditions: List<Condition>): String {
        if (conditions.isEmpty()) return ""
        val parts = conditions.map { condition ->
            when (condition.type) {
                ConditionType.WORN -> if (condition.worn) "when worn" else "when taken off"
                ConditionType.BATTERY_ABOVE -> "above ${condition.percent}%"
                ConditionType.TIME_WINDOW ->
                    "${clock(condition.startMinute)}–${clock(condition.endMinute)} on ${daysLabel(condition.days)}"
            }
        }
        return "only " + parts.joinToString(" and ")
    }

    fun daysLabel(days: Set<Int>): String = when {
        days.isEmpty() || days.size == 7 -> "every day"
        days == setOf(1, 2, 3, 4, 5) -> "weekdays"
        days == setOf(6, 7) -> "weekends"
        else -> days.sorted().joinToString(", ") {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")[it - 1]
        }
    }

    fun clock(minuteOfDay: Int): String {
        val minute = ((minuteOfDay % 1440) + 1440) % 1440
        return "%02d:%02d".format(minute / 60, minute % 60)
    }

    fun sensitivityLabel(value: Int): String = when (value) {
        1 -> "High"
        2 -> "Low"
        else -> "Standard"
    }

    fun presetName(id: Int): String = when (id) {
        0x00 -> "Off"
        0x30 -> "Heavy"
        0x31 -> "Clear"
        0x32 -> "Hard"
        0x33 -> "Soft"
        0xA0 -> "Custom"
        0xA1 -> "User 1"
        0xA2 -> "User 2"
        else -> "0x%02x".format(id)
    }
}
