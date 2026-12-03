package com.fencewatcher.sonyanc.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.device.HeadphoneState
import com.fencewatcher.sonyanc.protocol.Commands
import com.fencewatcher.sonyanc.rules.Action
import com.fencewatcher.sonyanc.rules.ActionType
import com.fencewatcher.sonyanc.rules.AutoPowerMode
import com.fencewatcher.sonyanc.rules.Condition
import com.fencewatcher.sonyanc.rules.ConditionType
import com.fencewatcher.sonyanc.rules.RuleMode
import com.fencewatcher.sonyanc.rules.Rule
import com.fencewatcher.sonyanc.rules.RulesStore
import com.fencewatcher.sonyanc.rules.Trigger
import com.fencewatcher.sonyanc.ui.components.AppCard
import com.fencewatcher.sonyanc.ui.components.EmptyHint
import com.fencewatcher.sonyanc.ui.components.SectionLabel
import com.fencewatcher.sonyanc.ui.components.SelectableChip
import com.fencewatcher.sonyanc.ui.components.SelectionRow
import com.fencewatcher.sonyanc.ui.components.SwitchRow
import com.fencewatcher.sonyanc.ui.theme.Mint
import com.fencewatcher.sonyanc.ui.theme.Rose
import com.fencewatcher.sonyanc.ui.theme.SurfaceHigh
import com.fencewatcher.sonyanc.ui.theme.TextPrimary
import com.fencewatcher.sonyanc.ui.theme.TextSecondary
import com.fencewatcher.sonyanc.ui.theme.TextTertiary

private val quickAccessValues = listOf(
    Commands.QA_NONE,
    Commands.QA_SPOTIFY,
    Commands.QA_ENDEL,
    Commands.QA_AMAZON_MUSIC,
    Commands.QA_YOUTUBE_MUSIC,
)

private val eqIds = listOf(0x00, 0x30, 0x31, 0x32, 0x33, 0xA0, 0xA1, 0xA2)
private val levelOptions = listOf(5, 10, 15, 20)
private val voiceOptions = listOf(-2, -1, 0, 1, 2)
private val sensitivityOptions = listOf(0, 1, 2)

@Composable
fun RoutinesScreen(
    state: HeadphoneState,
    rules: List<Rule>,
    onTogglePause: () -> Unit,
    onRulesChange: (List<Rule>) -> Unit,
    onQuickAccessSlot: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<Rule?>(null) }
    var creating by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionLabel("Behavior")
            AppCard {
                SwitchRow(
                    title = "Automations",
                    subtitle = if (state.automationsPaused) {
                        "Paused — no rule will fire"
                    } else {
                        "Playback, wear, battery and activity rules"
                    },
                    checked = !state.automationsPaused,
                    onCheckedChange = { onTogglePause() },
                )
                Text(
                    "Order matters: the first matching rule for a trigger wins.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                )
            }
        }

        item {
            SectionLabel("Quick Access")
            AppCard {
                val functions = state.quickAccess.functions
                if (functions == null) {
                    EmptyHint("The headset has not reported its Quick Access assignment yet.")
                } else {
                    val slotOptions = quickAccessValues
                    SelectionRow(
                        label = "Slot 1",
                        value = quickAccessLabel(functions.getOrNull(0) ?: Commands.QA_NONE),
                        options = slotOptions,
                        optionLabel = ::quickAccessLabel,
                        enabled = state.isConnected,
                        onSelect = { onQuickAccessSlot(0, it) },
                    )
                    Spacer(Modifier.height(8.dp))
                    SelectionRow(
                        label = "Slot 2",
                        value = quickAccessLabel(functions.getOrNull(1) ?: Commands.QA_NONE),
                        options = slotOptions,
                        optionLabel = ::quickAccessLabel,
                        enabled = state.isConnected,
                        onSelect = { onQuickAccessSlot(1, it) },
                    )
                    Text(
                        "Assignments Sony does not expose here are left untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextTertiary,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("Rules", Modifier.weight(1f))
                TextButton(onClick = { creating = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.width(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add")
                }
            }
        }

        if (rules.isEmpty()) {
            item {
                AppCard {
                    EmptyHint("No rules yet — nothing changes automatically.")
                }
            }
        } else {
            itemsIndexed(rules) { index, rule ->
                RuleRow(
                    index = index,
                    rule = rule,
                    canMoveUp = index > 0,
                    canMoveDown = index < rules.lastIndex,
                    onToggle = { enabled ->
                        onRulesChange(rules.toMutableList().also { it[index] = rule.copy(enabled = enabled) })
                    },
                    onEdit = { editing = rule },
                    onDelete = {
                        onRulesChange(rules.filterNot { it.id == rule.id })
                    },
                    onMoveUp = {
                        val list = rules.toMutableList()
                        val item = list.removeAt(index)
                        list.add(index - 1, item)
                        onRulesChange(list)
                    },
                    onMoveDown = {
                        val list = rules.toMutableList()
                        val item = list.removeAt(index)
                        list.add(index + 1, item)
                        onRulesChange(list)
                    },
                )
            }
        }
    }

    if (creating) {
        RuleEditor(
            initial = Rule("rule-${System.currentTimeMillis()}", Trigger.PLAYBACK_START),
            onDismiss = { creating = false },
            onSave = { rule ->
                creating = false
                onRulesChange(rules + rule)
            },
        )
    }
    editing?.let { rule ->
        RuleEditor(
            initial = rule,
            onDismiss = { editing = null },
            onSave = { next ->
                editing = null
                onRulesChange(rules.map { if (it.id == rule.id) next else it })
            },
        )
    }
}

@Composable
private fun RuleRow(
    index: Int,
    rule: Rule,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp)),
        color = if (rule.enabled) SurfaceHigh else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.height(28.dp)) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", tint = TextTertiary)
                }
                Text("${index + 1}", style = MaterialTheme.typography.bodySmall, color = TextTertiary)
                IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.height(28.dp)) {
                    Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", tint = TextTertiary)
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onEdit),
            ) {
                Text(
                    rule.trigger.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                )
                Text(
                    RulesStore.describe(rule),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (rule.enabled) TextPrimary else TextTertiary,
                )
            }
            IconButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = TextSecondary)
            }
            Switch(checked = rule.enabled, onCheckedChange = onToggle)
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = Rose)
            }
        }
    }
}

@Composable
private fun RuleEditor(
    initial: Rule,
    onDismiss: () -> Unit,
    onSave: (Rule) -> Unit,
) {
    var trigger by remember { mutableStateOf(initial.trigger) }
    val actions = remember { mutableStateListOf<Action>().also { it.addAll(initial.actions) } }
    val conditions = remember { mutableStateListOf<Condition>().also { it.addAll(initial.conditions) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(onClick = {
                onSave(
                    initial.copy(
                        trigger = trigger,
                        actions = actions.toList().ifEmpty { listOf(Action()) },
                        conditions = conditions.toList(),
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text(if (initial.id.startsWith("rule-")) "New rule" else "Edit rule") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SelectionRow(
                    label = "When",
                    value = trigger.label,
                    options = Trigger.entries,
                    optionLabel = { it.label },
                    onSelect = { trigger = it },
                )

                SectionLabel("Do — applied in order")
                actions.forEachIndexed { index, action ->
                    ActionEditor(
                        index = index,
                        action = action,
                        canRemove = actions.size > 1,
                        onChange = { actions[index] = it },
                        onRemove = { actions.removeAt(index) },
                    )
                }
                OutlinedButton(
                    onClick = { actions.add(Action()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.width(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add action")
                }

                SectionLabel("Only if — all must hold")
                conditions.forEachIndexed { index, condition ->
                    ConditionEditor(
                        condition = condition,
                        onChange = { conditions[index] = it },
                        onRemove = { conditions.removeAt(index) },
                    )
                }
                OutlinedButton(
                    onClick = { conditions.add(Condition()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.width(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add condition")
                }

                Text(
                    "When ${trigger.label.lowercase()}, the actions run in order.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Mint,
                )
            }
        },
    )
}

@Composable
private fun ActionEditor(
    index: Int,
    action: Action,
    canRemove: Boolean,
    onChange: (Action) -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Action ${index + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                    modifier = Modifier.weight(1f),
                )
                if (canRemove) {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = Rose)
                    }
                }
            }
            SelectionRow(
                label = "Type",
                value = action.type.label,
                options = ActionType.entries,
                optionLabel = { it.label },
                onSelect = { type ->
                    onChange(
                        when (type) {
                            ActionType.SET_MODE -> action.copy(type = type, mode = RuleMode.NC)
                            ActionType.SET_AMBIENT_LEVEL -> action.copy(type = type, value = 10)
                            ActionType.SET_EQ_PRESET -> action.copy(type = type, presetId = 0x30)
                            ActionType.SET_VOICE_GUIDANCE -> action.copy(type = type, value = 0)
                            ActionType.SET_ADAPTIVE_SENSITIVITY -> action.copy(type = type, value = 0)
                            ActionType.SET_AUTO_POWER -> action.copy(type = type, power = AutoPowerMode.WHEN_TAKEN_OFF)
                            in ActionType.TOGGLES -> action.copy(type = type, value = 1)
                            else -> action.copy(type = type)
                        },
                    )
                },
            )
            when (action.type) {
                ActionType.SET_MODE -> SelectionRow(
                    label = "Mode",
                    value = action.mode.label,
                    options = RuleMode.entries,
                    optionLabel = { it.label },
                    onSelect = { onChange(action.copy(mode = it)) },
                )
                ActionType.SET_AMBIENT_LEVEL -> SelectionRow(
                    label = "Level",
                    value = "${action.value}",
                    options = levelOptions,
                    optionLabel = { "$it" },
                    onSelect = { onChange(action.copy(value = it)) },
                )
                ActionType.SET_EQ_PRESET -> SelectionRow(
                    label = "Preset",
                    value = RulesStore.presetName(action.presetId),
                    options = eqIds,
                    optionLabel = { RulesStore.presetName(it) },
                    onSelect = { onChange(action.copy(presetId = it)) },
                )
                ActionType.SET_ADAPTIVE_SENSITIVITY -> SelectionRow(
                    label = "Sensitivity",
                    value = RulesStore.sensitivityLabel(action.value),
                    options = sensitivityOptions,
                    optionLabel = { RulesStore.sensitivityLabel(it) },
                    onSelect = { onChange(action.copy(value = it)) },
                )
                ActionType.SET_AUTO_POWER -> SelectionRow(
                    label = "State",
                    value = action.power.label,
                    options = AutoPowerMode.entries,
                    optionLabel = { it.label },
                    onSelect = { onChange(action.copy(power = it)) },
                )
                ActionType.SET_VOICE_GUIDANCE -> SelectionRow(
                    label = "Level",
                    value = "${action.value}",
                    options = voiceOptions,
                    optionLabel = { "$it" },
                    onSelect = { onChange(action.copy(value = it)) },
                )
                in ActionType.TOGGLES -> SelectionRow(
                    label = "State",
                    value = if (action.value != 0) "On" else "Off",
                    options = listOf(1, 0),
                    optionLabel = { if (it == 1) "On" else "Off" },
                    onSelect = { onChange(action.copy(value = it)) },
                )
                else -> Unit
            }
        }
    }
}

@Composable
private fun ConditionEditor(
    condition: Condition,
    onChange: (Condition) -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Condition",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRemove) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = Rose)
                }
            }
            SelectionRow(
                label = "Type",
                value = condition.type.label,
                options = ConditionType.entries,
                optionLabel = { it.label },
                onSelect = { onChange(condition.copy(type = it)) },
            )
            when (condition.type) {
                ConditionType.TIME_WINDOW -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SelectableChip(
                            text = "Every day",
                            selected = condition.days.isEmpty(),
                            onClick = { onChange(condition.copy(days = emptySet())) },
                        )
                        SelectableChip(
                            text = "Weekdays",
                            selected = condition.days == setOf(1, 2, 3, 4, 5),
                            onClick = { onChange(condition.copy(days = setOf(1, 2, 3, 4, 5))) },
                        )
                        SelectableChip(
                            text = "Weekends",
                            selected = condition.days == setOf(6, 7),
                            onClick = { onChange(condition.copy(days = setOf(6, 7))) },
                        )
                    }
                    SelectionRow(
                        label = "From",
                        value = RulesStore.clock(condition.startMinute),
                        options = (0 until 48).map { it * 30 },
                        optionLabel = { RulesStore.clock(it) },
                        onSelect = { onChange(condition.copy(startMinute = it)) },
                    )
                    SelectionRow(
                        label = "To",
                        value = RulesStore.clock(condition.endMinute),
                        options = (0 until 48).map { it * 30 },
                        optionLabel = { RulesStore.clock(it) },
                        onSelect = { onChange(condition.copy(endMinute = it)) },
                    )
                }
                ConditionType.WORN -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SelectableChip(
                        text = "Worn",
                        selected = condition.worn,
                        onClick = { onChange(condition.copy(worn = true)) },
                    )
                    SelectableChip(
                        text = "Taken off",
                        selected = !condition.worn,
                        onClick = { onChange(condition.copy(worn = false)) },
                    )
                }
                ConditionType.BATTERY_ABOVE -> SelectionRow(
                    label = "Battery above",
                    value = "${condition.percent}%",
                    options = listOf(10, 20, 30, 40, 50, 60, 70, 80, 90),
                    optionLabel = { "above $it%" },
                    onSelect = { onChange(condition.copy(percent = it)) },
                )
            }
        }
    }
}

private fun quickAccessLabel(value: Int): String = when (value) {
    Commands.QA_NONE -> "None"
    Commands.QA_SPOTIFY -> "Spotify Tap"
    Commands.QA_ENDEL -> "Endel"
    Commands.QA_AMAZON_MUSIC -> "Amazon Music"
    Commands.QA_YOUTUBE_MUSIC -> "YouTube Music"
    Commands.QA_XIAO -> "Xiaowei (Tencent)"
    Commands.QA_QMSC_DIRECT -> "Tencent Q Music"
    else -> "0x%02x (set by Sony app)".format(value)
}
