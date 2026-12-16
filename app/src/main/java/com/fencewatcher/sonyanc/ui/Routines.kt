package com.fencewatcher.sonyanc.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.data.SourceFilter
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.device.HeadsetState
import com.fencewatcher.sonyanc.protocol.Cmd
import com.fencewatcher.sonyanc.protocol.EqPresets
import com.fencewatcher.sonyanc.rules.Action
import com.fencewatcher.sonyanc.rules.ActionType
import com.fencewatcher.sonyanc.rules.AutoPowerMode
import com.fencewatcher.sonyanc.rules.Condition
import com.fencewatcher.sonyanc.rules.ConditionType
import com.fencewatcher.sonyanc.rules.Rule
import com.fencewatcher.sonyanc.rules.RuleMode
import com.fencewatcher.sonyanc.rules.RulesStore
import com.fencewatcher.sonyanc.rules.Trigger
import java.util.UUID

/** Triggers worth offering. DEVICE_DISCONNECTED stays loadable but can't act: the link is already gone. */
private val OfferedTriggers = Trigger.entries.filter { it != Trigger.DEVICE_DISCONNECTED }

private sealed interface Page {
    data object List : Page
    data object Apps : Page
    data class Edit(val rule: Rule, val isNew: Boolean) : Page
}

@Composable
fun RoutinesScreen(
    rules: List<Rule>,
    h: HeadsetState,
    api: HeadsetApi,
    onRules: (List<Rule>) -> Unit,
    sources: SourceFilter,
    onSources: (SourceFilter) -> Unit,
    seenApps: List<String>,
    mediaAccess: Boolean,
    onRequestAccess: () -> Unit,
    contentPadding: PaddingValues,
) {
    var page by remember { mutableStateOf<Page>(Page.List) }
    AnimatedContent(
        page,
        transitionSpec = {
            if (targetState != Page.List) (slideInHorizontally { it / 4 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 6 } + fadeOut())
            else (slideInHorizontally { -it / 6 } + fadeIn()) togetherWith (slideOutHorizontally { it / 4 } + fadeOut())
        },
        contentKey = { if (it is Page.Edit) "edit" else it },
        label = "routines",
    ) { p ->
        when (p) {
            Page.List -> RuleList(
                rules, h, api, onRules, contentPadding,
                onEdit = { page = Page.Edit(it, false) },
                onNew = { page = Page.Edit(Rule(UUID.randomUUID().toString(), Trigger.PLAYBACK_START), true) },
                sources = sources, onSources = onSources, mediaAccess = mediaAccess, onRequestAccess = onRequestAccess,
                onPick = { page = Page.Apps },
            )
            Page.Apps -> {
                BackHandler { page = Page.List }
                AppPickerPage(sources, seenApps, onSources, { page = Page.List }, contentPadding)
            }
            is Page.Edit -> {
                RuleEditor(
                    p.rule, p.isNew, contentPadding,
                    onSave = { saved ->
                        onRules(if (rules.any { it.id == saved.id }) rules.map { if (it.id == saved.id) saved else it } else rules + saved)
                        page = Page.List
                    },
                    onDelete = { onRules(rules.filterNot { it.id == p.rule.id }); page = Page.List },
                    onClose = { page = Page.List },
                )
            }
        }
    }
}

@Composable
private fun RuleList(
    rules: List<Rule>, h: HeadsetState, api: HeadsetApi, onRules: (List<Rule>) -> Unit,
    contentPadding: PaddingValues, onEdit: (Rule) -> Unit, onNew: () -> Unit,
    sources: SourceFilter, onSources: (SourceFilter) -> Unit, mediaAccess: Boolean, onRequestAccess: () -> Unit, onPick: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt("Routines", Type.headline, modifier = Modifier.weight(1f))
                IconButton(Glyph.Plus, onNew, filled = true)
            }
        }
        item {
            Panel(padding = PaddingValues(horizontal = 20.dp, vertical = 4.dp)) {
                ToggleRow(
                    "Run routines", !h.automationsPaused, { api.setAutomationsPaused(!it) },
                    if (h.automationsPaused) "Paused — nothing changes automatically" else "The first matching rule wins, top to bottom",
                )
            }
        }
        item { PlaybackSourceCard(sources, onSources, mediaAccess, onRequestAccess, onPick) }
        if (rules.isEmpty()) item { Txt("No routines yet. Tap + to add one.", Type.caption, Ink.Text3, Modifier.padding(6.dp)) }
        itemsIndexed(rules, key = { _, r -> r.id }) { i, rule ->
            Panel(
                Modifier.animateItem(),
                onClick = { onEdit(rule) },
                padding = PaddingValues(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Txt("When ${rule.trigger.label.replaceFirstChar { it.lowercase() }}", Type.bodyMedium)
                        Txt(RulesStore.describe(rule), Type.caption, Ink.Text2, Modifier.padding(top = 3.dp))
                    }
                    // Order decides which rule wins, so it has to be editable.
                    if (rules.size > 1) {
                        Column(Modifier.padding(end = 8.dp)) {
                            OrderButton(Glyph.Up, "Move up", i > 0) { onRules(rules.move(i, i - 1)) }
                            OrderButton(Glyph.Down, "Move down", i < rules.lastIndex) { onRules(rules.move(i, i + 1)) }
                        }
                    }
                    Toggle(rule.enabled, { on -> onRules(rules.map { if (it.id == rule.id) it.copy(enabled = on) else it }) })
                }
            }
        }
    }
}

private fun <T> List<T>.move(from: Int, to: Int): List<T> =
    toMutableList().also { it.add(to, it.removeAt(from)) }

@Composable
private fun OrderButton(glyph: Glyph, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = label }
            .tap(enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, if (enabled) Ink.Text2 else Ink.Text3.copy(alpha = 0.35f), 20.dp) }
}

// ---- Editor ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditor(
    initial: Rule, isNew: Boolean, contentPadding: PaddingValues,
    onSave: (Rule) -> Unit, onDelete: () -> Unit, onClose: () -> Unit,
) {
    var rule by remember { mutableStateOf(initial) }
    var askDiscard by remember { mutableStateOf(false) }
    val dirty = rule != initial
    // Leaving with edits asks first; leaving a clean editor just closes it.
    val leave = { if (dirty) askDiscard = true else onClose() }
    BackHandler(onBack = leave)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                IconButton(Glyph.Back, leave)
                Txt(if (isNew) "New routine" else "Edit routine", Type.title, modifier = Modifier.weight(1f).padding(start = 6.dp))
                Pill("Save", { onSave(rule) }, Modifier.height(40.dp), primary = true)
            }
        }
        if (askDiscard) item {
            Panel {
                Txt("Discard your changes to this routine?", Type.bodyMedium)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("Keep editing", { askDiscard = false }, Modifier.weight(1f))
                    Pill("Discard", onClose, Modifier.weight(1f))
                }
            }
        }
        item {
            Panel {
                Txt("WHEN", Type.label, Ink.Text3)
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val list = if (rule.trigger == Trigger.DEVICE_DISCONNECTED) OfferedTriggers + rule.trigger else OfferedTriggers
                    list.forEach { t -> Chip(t.label, rule.trigger == t, { rule = rule.copy(trigger = t) }) }
                }
                if (rule.trigger.isActivity) Txt("Uses the phone's motion sensors in short bursts while this routine is on.", Type.caption, Ink.Text3, Modifier.padding(top = 12.dp))
                if (rule.trigger == Trigger.DEVICE_DISCONNECTED) Txt("This can't act: the connection is already gone when it fires.", Type.caption, Ink.Warn, Modifier.padding(top = 12.dp))
            }
        }
        item {
            Panel {
                Txt("DO", Type.label, Ink.Text3)
                rule.actions.forEachIndexed { i, a ->
                    Spacer(Modifier.height(12.dp))
                    ActionEditor(a, onChange = { n -> rule = rule.copy(actions = rule.actions.toMutableList().also { it[i] = n }) },
                        onRemove = if (rule.actions.size > 1) ({ rule = rule.copy(actions = rule.actions.filterIndexed { j, _ -> j != i }) }) else null)
                    if (i < rule.actions.lastIndex) { Spacer(Modifier.height(12.dp)); Divider() }
                }
                Spacer(Modifier.height(14.dp))
                Pill("Add action", { rule = rule.copy(actions = rule.actions + Action(ActionType.SET_MODE)) }, leading = { Icon(Glyph.Plus, Ink.Text, 18.dp) })
            }
        }
        item {
            Panel {
                Txt("ONLY IF", Type.label, Ink.Text3)
                rule.conditions.forEachIndexed { i, c ->
                    Spacer(Modifier.height(12.dp))
                    ConditionEditor(c, onChange = { n -> rule = rule.copy(conditions = rule.conditions.toMutableList().also { it[i] = n }) },
                        onRemove = { rule = rule.copy(conditions = rule.conditions.filterIndexed { j, _ -> j != i }) })
                    if (i < rule.conditions.lastIndex) { Spacer(Modifier.height(12.dp)); Divider() }
                }
                if (rule.conditions.isEmpty()) Txt("Always", Type.body, Ink.Text2, Modifier.padding(top = 8.dp))
                Spacer(Modifier.height(14.dp))
                Pill("Add condition", { rule = rule.copy(conditions = rule.conditions + Condition()) }, leading = { Icon(Glyph.Plus, Ink.Text, 18.dp) })
            }
        }
        if (!isNew) item {
            ConfirmPill("Delete routine", "Tap again to delete", onDelete, Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionEditor(a: Action, onChange: (Action) -> Unit, onRemove: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(RulesStore.describe(a), Type.bodyMedium, modifier = Modifier.weight(1f))
            if (onRemove != null) IconButton(Glyph.Close, onRemove, tint = Ink.Text3, size = 36.dp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionType.entries.filter { it != ActionType.NONE }.forEach { t ->
                Chip(t.label, a.type == t, { onChange(a.copy(type = t, value = if (t.isToggle) 1 else a.value.coerceAtLeast(if (t == ActionType.SET_AMBIENT_LEVEL) 1 else 0))) })
            }
        }
        when {
            a.type.isToggle -> Segmented(listOf(true, false), a.value != 0, { onChange(a.copy(value = if (it) 1 else 0)) }, height = 40.dp) { v, s -> SegLabel(if (v) "On" else "Off", s) }
            a.type == ActionType.SET_MODE -> Segmented(RuleMode.entries, a.mode, { onChange(a.copy(mode = it)) }, height = 40.dp) { m, s ->
                SegLabel(when (m) { RuleMode.NC -> "NC"; RuleMode.AMBIENT -> "Ambient"; RuleMode.OFF -> "Off" }, s)
            }
            a.type == ActionType.SET_AMBIENT_LEVEL -> NumberSlider("Level", a.value.coerceIn(1, 20), 1..20) { onChange(a.copy(value = it)) }
            a.type == ActionType.SET_VOICE_GUIDANCE -> NumberSlider("Volume", a.value.coerceIn(-2, 2), -2..2) { onChange(a.copy(value = it)) }
            a.type == ActionType.SET_ADAPTIVE_SENSITIVITY -> Segmented(listOf(2, 0, 1), a.value.coerceIn(0, 2), { onChange(a.copy(value = it)) }, height = 40.dp) { v, s -> SegLabel(RulesStore.sensitivity(v), s) }
            a.type == ActionType.SET_AUTO_POWER -> Segmented(AutoPowerMode.entries, a.power, { onChange(a.copy(power = it)) }, height = 40.dp) { v, s -> SegLabel(v.label, s) }
            a.type == ActionType.SET_EQ_PRESET -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                (EqPresets.fixed + EqPresets.editable).forEach { p -> Chip(p.label, a.presetId == p.id, { onChange(a.copy(presetId = p.id)) }) }
            }
        }
    }
}

@Composable
private fun NumberSlider(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Column {
        Row { Txt(label, Type.caption, Ink.Text2, Modifier.weight(1f)); Txt(value.toString(), Type.number, ink.accent) }
        AppSlider(value.toFloat(), { onChange(it.toInt()) }, range.first.toFloat()..range.last.toFloat(), steps = range.last - range.first - 1)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConditionEditor(c: Condition, onChange: (Condition) -> Unit, onRemove: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ConditionType.entries.forEach { t -> Chip(t.label.replace(" state", ""), c.type == t, { onChange(c.copy(type = t)) }) }
            }
            IconButton(Glyph.Close, onRemove, tint = Ink.Text3, size = 36.dp)
        }
        when (c.type) {
            ConditionType.WORN -> Segmented(listOf(true, false), c.worn, { onChange(c.copy(worn = it)) }, height = 40.dp) { v, s -> SegLabel(if (v) "Worn" else "Taken off", s) }
            ConditionType.BATTERY_ABOVE -> NumberSlider("At least", c.percent, 5..95) { onChange(c.copy(percent = it / 5 * 5)) }
            ConditionType.TIME_WINDOW -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RulesStore.DAYS.forEachIndexed { i, d ->
                        val day = i + 1
                        Chip(d, day in c.days, { onChange(c.copy(days = if (day in c.days) c.days - day else c.days + day)) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Stepper("From", c.startMinute, Modifier.weight(1f)) { onChange(c.copy(startMinute = it)) }
                    Stepper("Until", c.endMinute, Modifier.weight(1f)) { onChange(c.copy(endMinute = it)) }
                }
                if (c.days.isEmpty()) Txt("No days picked means every day.", Type.caption, Ink.Text3)
            }
        }
    }
}

@Composable
private fun Stepper(label: String, minute: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    fun step(d: Int) = onChange(((minute + d) % 1440 + 1440) % 1440)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Txt(label, Type.caption, Ink.Text3)
        Row(
            Modifier.fillMaxWidth().height(46.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(23.dp))
                .background(Ink.Fill),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(44.dp).fillMaxSize().tap { step(-15) }, contentAlignment = Alignment.Center) { Txt("−", Type.title, Ink.Text2) }
            // Tapping the time opens the system picker; the ± buttons nudge by 15 minutes.
            val context = androidx.compose.ui.platform.LocalContext.current
            Txt(
                RulesStore.clock(minute), Type.number,
                modifier = Modifier.weight(1f).fillMaxSize().tap {
                    android.app.TimePickerDialog(
                        context, { _, hh, mm -> onChange(hh * 60 + mm) }, minute / 60, minute % 60,
                        android.text.format.DateFormat.is24HourFormat(context),
                    ).show()
                }.wrapContentHeight(),
                align = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Box(Modifier.width(44.dp).fillMaxSize().tap { step(15) }, contentAlignment = Alignment.Center) { Txt("+", Type.title, Ink.Text2) }
        }
    }
}
