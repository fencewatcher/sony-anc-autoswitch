package com.fencewatcher.sonyanc.rules

import android.content.Context
import com.fencewatcher.sonyanc.protocol.EqPresets
import org.json.JSONArray
import org.json.JSONObject

/** Persistence (JSON in SharedPreferences, format unchanged from v3) and plain-language descriptions. */
object RulesStore {
    private const val PREFS = "anc_automation"
    private const val KEY_RULES = "rules"

    fun defaults(): List<Rule> = listOf(
        Rule("start", Trigger.PLAYBACK_START, listOf(Action(ActionType.SET_MODE, RuleMode.NC))),
        Rule("stop", Trigger.PLAYBACK_STOP, listOf(Action(ActionType.SET_MODE, RuleMode.AMBIENT))),
    )

    fun load(context: Context): List<Rule> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_RULES, null)
            ?: return defaults()
        return runCatching { decode(JSONArray(raw)) }.getOrElse { defaults() }
    }

    fun save(context: Context, rules: List<Rule>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_RULES, encode(rules).toString()).apply()
    }

    fun encode(rules: List<Rule>): JSONArray = JSONArray().apply {
        for (rule in rules) put(
            JSONObject()
                .put("id", rule.id)
                .put("trigger", rule.trigger.id)
                .put("enabled", rule.enabled)
                .put("actions", JSONArray().apply { rule.actions.forEach { put(it.toJson()) } })
                .put("conditions", JSONArray().apply { rule.conditions.forEach { put(it.toJson()) } }),
        )
    }

    fun decode(array: JSONArray): List<Rule> = (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i) ?: return@mapNotNull null
        val actions = o.optJSONArray("actions")?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it)?.toAction() } }
            ?: listOfNotNull(o.optJSONObject("action")?.toAction())
        Rule(
            id = o.optString("id", "rule$i"),
            trigger = Trigger.from(o.optString("trigger")),
            actions = actions.ifEmpty { listOf(Action()) },
            conditions = o.optJSONArray("conditions")?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it)?.toCondition() } }
                ?: emptyList(),
            enabled = o.optBoolean("enabled", true),
        )
    }

    private fun Action.toJson() = JSONObject()
        .put("type", type.id).put("mode", mode.id).put("value", value)
        .put("presetId", presetId).put("power", power.id)

    private fun Condition.toJson() = JSONObject()
        .put("type", type.id)
        .put("days", JSONArray().apply { days.sorted().forEach { put(it) } })
        .put("startMinute", startMinute).put("endMinute", endMinute)
        .put("worn", worn).put("percent", percent)

    private fun JSONObject.toAction() = Action(
        type = ActionType.from(optString("type", "none")),
        mode = RuleMode.from(optString("mode", "nc")),
        value = optInt("value", 0),
        presetId = optInt("presetId", 0),
        power = AutoPowerMode.from(optString("power", "taken_off")),
    )

    private fun JSONObject.toCondition(): Condition {
        val days = mutableSetOf<Int>()
        optJSONArray("days")?.let { for (i in 0 until it.length()) days += it.optInt(i, 0) }
        return Condition(
            type = ConditionType.from(optString("type", "time_window")),
            days = days.filter { it in 1..7 }.toSet(),
            startMinute = optInt("startMinute", 22 * 60),
            endMinute = optInt("endMinute", 6 * 60),
            worn = optBoolean("worn", true),
            percent = optInt("percent", 50),
        )
    }

    // ---- Descriptions ----

    fun describe(rule: Rule): String {
        val body = rule.actions.filter { it.type != ActionType.NONE }.joinToString(" + ") { describe(it) }.ifEmpty { "Do nothing" }
        val cond = describe(rule.conditions)
        return if (cond.isEmpty()) body else "$body, $cond"
    }

    fun describe(a: Action): String = when {
        a.type.isToggle -> "${a.type.label} ${if (a.value != 0) "on" else "off"}"
        else -> when (a.type) {
            ActionType.NONE -> "Do nothing"
            ActionType.SET_MODE -> a.mode.label
            ActionType.SET_AMBIENT_LEVEL -> "Ambient level ${a.value}"
            ActionType.SET_EQ_PRESET -> "EQ ${EqPresets.label(a.presetId)}"
            ActionType.SET_ADAPTIVE_SENSITIVITY -> "Adaptive sensitivity ${sensitivity(a.value).lowercase()}"
            ActionType.SET_AUTO_POWER -> "Auto power off ${a.power.label.lowercase()}"
            ActionType.SET_VOICE_GUIDANCE -> "Voice guidance ${a.value}"
            else -> a.type.label
        }
    }

    fun describe(conditions: List<Condition>): String {
        if (conditions.isEmpty()) return ""
        return "only " + conditions.joinToString(" and ") { c ->
            when (c.type) {
                ConditionType.WORN -> if (c.worn) "when worn" else "when taken off"
                ConditionType.BATTERY_ABOVE -> "above ${c.percent}%"
                ConditionType.TIME_WINDOW -> "${clock(c.startMinute)}–${clock(c.endMinute)} ${daysLabel(c.days)}"
            }
        }
    }

    fun daysLabel(days: Set<Int>): String = when {
        days.isEmpty() || days.size == 7 -> "every day"
        days == setOf(1, 2, 3, 4, 5) -> "weekdays"
        days == setOf(6, 7) -> "weekends"
        else -> days.sorted().joinToString(", ") { DAYS[it - 1] }
    }

    val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    fun clock(minuteOfDay: Int): String {
        val m = ((minuteOfDay % 1440) + 1440) % 1440
        return "%02d:%02d".format(m / 60, m % 60)
    }

    fun sensitivity(value: Int) = when (value) { 1 -> "High"; 2 -> "Low"; else -> "Standard" }
}
