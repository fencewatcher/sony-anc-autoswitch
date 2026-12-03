package com.fencewatcher.sonyanc.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.protocol.MdrTable
import com.fencewatcher.sonyanc.ui.components.AppCard
import com.fencewatcher.sonyanc.ui.components.EmptyHint
import com.fencewatcher.sonyanc.ui.components.SectionLabel
import com.fencewatcher.sonyanc.ui.components.SelectableChip
import com.fencewatcher.sonyanc.ui.theme.TextPrimary
import com.fencewatcher.sonyanc.ui.theme.TextSecondary
import com.fencewatcher.sonyanc.ui.theme.TextTertiary

@Composable
fun DebugScreen(
    log: List<String>,
    onClear: () -> Unit,
    onSendRaw: (String, MdrTable) -> Boolean,
) {
    var raw by remember { mutableStateOf("") }
    var table by remember { mutableStateOf(MdrTable.T1) }
    var error by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            SectionLabel("Raw payload")
            AppCard {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectableChip(
                        text = "Table 1",
                        selected = table == MdrTable.T1,
                        onClick = { table = MdrTable.T1 },
                    )
                    SelectableChip(
                        text = "Table 2",
                        selected = table == MdrTable.T2,
                        onClick = { table = MdrTable.T2 },
                    )
                }
                OutlinedTextField(
                    value = raw,
                    onValueChange = {
                        raw = it
                        error = null
                    },
                    label = { Text("Hex payload, e.g. 66 19") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    singleLine = true,
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        if (!onSendRaw(raw, table)) error = "Not a valid hex payload"
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    enabled = raw.isNotBlank(),
                ) {
                    Text("Send")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                SectionLabel("Frame log", Modifier.weight(1f))
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(log.joinToString("\n")))
                }) { Text("Copy") }
                TextButton(onClick = onClear) { Text("Clear") }
            }
        }

        if (log.isEmpty()) {
            item { EmptyHint("No frames yet. Connect the headphones and start the service.") }
        } else {
            items(log) { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = if (line.contains("→")) TextSecondary else TextPrimary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        item {
            Spacer(Modifier.height(8.dp))
            Text(
                "The log is the source of truth when the headset disagrees with the docs. " +
                    "Last 400 frames are kept in memory.",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
    }
}
