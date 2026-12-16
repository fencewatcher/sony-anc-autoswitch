package com.fencewatcher.sonyanc.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fencewatcher.sonyanc.device.FrameLog
import com.fencewatcher.sonyanc.device.HeadsetApi
import com.fencewatcher.sonyanc.protocol.Table

@Composable
fun DebugScreen(api: HeadsetApi, onBack: () -> Unit) {
    val log = api.frameLog
    DisposableEffect(log) { log.observed = true; onDispose { log.observed = false } }
    val version by log.version.collectAsState()
    val lines = remember(version) { log.snapshot().map { it to FrameLog.format(it) } }
    val listState = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex) }
    var hex by remember { mutableStateOf("") }
    var table by remember { mutableStateOf(Table.T1) }
    var result by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().imePadding()) {
        val context = androidx.compose.ui.platform.LocalContext.current
        OverlayHeader("Frame log", onBack) {
            // Share as plain text, so a log can go into a bug report or a chat.
            IconButton(Glyph.Share, {
                val text = log.snapshot().joinToString("\n") { FrameLog.format(it) }
                val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "Sony ANC Auto-Switch frame log")
                    .putExtra(android.content.Intent.EXTRA_TEXT, text)
                runCatching { context.startActivity(android.content.Intent.createChooser(send, "Share frame log")) }
            }, tint = Ink.Text2)
            IconButton(Glyph.Trash, { log.clear() }, tint = Ink.Text2)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(lines.size) { i ->
                val (e, text) = lines[i]
                Txt(
                    text,
                    Type.caption.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
                    when (e.dir) { '→', '>' -> ink.accent; '←', '<' -> Ink.Text; else -> Ink.Text3 },
                )
            }
        }
        Column(Modifier.fillMaxWidth().background(Ink.Bg).navigationBarsPadding().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Segmented(Table.entries, table, { table = it }, height = 36.dp) { t, s -> SegLabel(if (t == Table.T1) "T1 · 0x0C" else "T2 · 0x0E", s) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(23.dp)).background(Ink.Fill).border(1.dp, Ink.Line, RoundedCornerShape(23.dp)).padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (hex.isEmpty()) Txt("payload hex, e.g. 66 19", Type.body, Ink.Text3)
                    BasicTextField(
                        hex, { hex = it; result = null }, singleLine = true,
                        textStyle = Type.body.copy(color = Ink.Text, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(ink.accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Pill("Send", { result = if (api.sendRaw(hex, table)) "Sent" else "Invalid hex, or not connected" }, primary = true, enabled = hex.isNotBlank())
            }
            result?.let { Txt(it, Type.caption, Ink.Text2) }
        }
    }
}

