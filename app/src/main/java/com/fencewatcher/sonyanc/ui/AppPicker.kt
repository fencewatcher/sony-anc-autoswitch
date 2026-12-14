package com.fencewatcher.sonyanc.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fencewatcher.sonyanc.data.AppEntry
import com.fencewatcher.sonyanc.data.InstalledApps
import com.fencewatcher.sonyanc.data.SourceFilter
import com.fencewatcher.sonyanc.data.SourceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** An app's launcher icon, loaded off the main thread and cached; a letter tile while it loads. */
@Composable
fun AppIcon(pkg: String, size: Dp = 36.dp) {
    val context = LocalContext.current
    var bitmap by remember(context, pkg) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(context, pkg) {
        bitmap = withContext(Dispatchers.IO) { InstalledApps.icon(context, pkg) }
    }
    val shape = RoundedCornerShape(size / 4)
    val b = bitmap
    if (b != null) {
        Image(remember(b) { b.asImageBitmap() }, null, Modifier.size(size).clip(shape))
    } else {
        Box(Modifier.size(size).clip(shape).background(Ink.FillHi), contentAlignment = Alignment.Center) {
            Txt(pkg.substringAfterLast('.').take(1).uppercase(), Type.bodyMedium, Ink.Text2)
        }
    }
}

// ---- The card on the Routines tab ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybackSourceCard(
    filter: SourceFilter,
    onFilter: (SourceFilter) -> Unit,
    mediaAccess: Boolean,
    onRequestAccess: () -> Unit,
    onPick: () -> Unit,
) {
    val context = LocalContext.current
    Panel {
        Txt("PLAYBACK SOURCE", Type.label, Ink.Text3)
        Txt("Which apps count as playback for the “Playback starts” and “Playback stops” triggers.", Type.caption, Ink.Text2, Modifier.padding(top = 6.dp, bottom = 14.dp))
        Segmented(SourceMode.entries, filter.mode, { onFilter(filter.copy(mode = it)) }, height = 42.dp) { m, sel ->
            SegLabel(when (m) { SourceMode.ANY -> "Any app"; SourceMode.ONLY -> "Only these"; SourceMode.EXCEPT -> "All but these" }, sel)
        }
        if (filter.active) {
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filter.packages.sorted().forEach { pkg ->
                    AppChip(pkg, InstalledApps.label(context, pkg)) { onFilter(filter.copy(packages = filter.packages - pkg)) }
                }
                Pill(if (filter.packages.isEmpty()) "Choose apps" else "Add", onPick, Modifier.height(38.dp), leading = { Icon(Glyph.Plus, Ink.Text, 16.dp) })
            }
            val note = when {
                filter.mode == SourceMode.ONLY && filter.packages.isEmpty() -> "Nothing is selected, so playback will never trigger."
                filter.mode == SourceMode.ONLY -> "Audio from other apps and from other devices on the headphones is ignored."
                filter.packages.isEmpty() -> "Nothing is excluded yet."
                else -> "Audio that can't be tied to an app still counts, unless a listed app is the one playing."
            }
            Txt(note, Type.caption, Ink.Text3, Modifier.padding(top = 12.dp))
            if (!mediaAccess) {
                Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ink.Warn.copy(0.10f)).border(1.dp, Ink.Warn.copy(0.25f), RoundedCornerShape(18.dp)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Txt("Needs notification access to see which app is playing. Until you allow it, all audio counts.", Type.caption, Ink.Text)
                    Pill("Allow access", onRequestAccess, Modifier.height(38.dp))
                }
            }
        }
    }
}

@Composable
private fun AppChip(pkg: String, label: String, onRemove: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.height(38.dp).clip(shape).background(Ink.Fill).border(1.dp, Ink.Line, shape).tap(onClick = onRemove).padding(start = 6.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(pkg, 26.dp)
        Spacer(Modifier.width(8.dp))
        Txt(label, Type.bodyMedium, maxLines = 1, modifier = Modifier.padding(end = 6.dp))
        Icon(Glyph.Close, Ink.Text3, 14.dp)
    }
}

// ---- Picker page ----

@Composable
fun AppPickerPage(
    filter: SourceFilter,
    seen: List<String>,
    onFilter: (SourceFilter) -> Unit,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    var apps by remember(context, seen) { mutableStateOf<List<AppEntry>?>(null) }
    LaunchedEffect(context, seen) {
        apps = withContext(Dispatchers.Default) { InstalledApps.load(context, seen, filter.packages) }
    }
    var query by remember { mutableStateOf("") }
    val shown = apps.orEmpty().filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }
    val chosen = shown.filter { it.pkg in filter.packages }
    val media = shown.filter { it.isMedia && it.pkg !in filter.packages }
    val other = shown.filter { !it.isMedia && it.pkg !in filter.packages }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(top = contentPadding.calculateTopPadding() - 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(Glyph.Back, onBack)
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Txt(if (filter.mode == SourceMode.ONLY) "Only these apps" else "All except these", Type.title)
                Txt(if (filter.mode == SourceMode.ONLY) "These apps trigger playback rules." else "These apps are ignored.", Type.caption, Ink.Text2)
            }
        }
        Box(
            Modifier.padding(horizontal = 18.dp, vertical = 12.dp).fillMaxWidth().height(46.dp)
                .clip(RoundedCornerShape(23.dp)).background(Ink.Fill).border(1.dp, Ink.Line, RoundedCornerShape(23.dp)).padding(horizontal = 18.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (query.isEmpty()) Txt("Search apps", Type.body, Ink.Text3)
            BasicTextField(query, { query = it }, singleLine = true, textStyle = Type.body.copy(color = Ink.Text), cursorBrush = SolidColor(ink.accent), modifier = Modifier.fillMaxWidth())
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = contentPadding.calculateBottomPadding())) {
            if (apps == null) item { Txt("Loading apps…", Type.caption, Ink.Text3, Modifier.padding(8.dp)) }
            if (chosen.isNotEmpty()) {
                item { SectionLabel("Selected") }
                items(chosen, key = { "s" + it.pkg }) { AppRow(it, true) { toggle(filter, it.pkg, onFilter) } }
            }
            if (media.isNotEmpty()) {
                item { SectionLabel("Media apps") }
                items(media, key = { "m" + it.pkg }) { AppRow(it, it.pkg in filter.packages) { toggle(filter, it.pkg, onFilter) } }
            }
            if (other.isNotEmpty()) {
                item { SectionLabel("Other apps") }
                items(other, key = { "o" + it.pkg }) { AppRow(it, it.pkg in filter.packages) { toggle(filter, it.pkg, onFilter) } }
            }
            if (apps != null && shown.isEmpty()) item { Txt("No apps match.", Type.caption, Ink.Text3, Modifier.padding(8.dp)) }
        }
    }
}

private fun toggle(f: SourceFilter, pkg: String, onFilter: (SourceFilter) -> Unit) =
    onFilter(f.copy(packages = if (pkg in f.packages) f.packages - pkg else f.packages + pkg))

@Composable
private fun SectionLabel(text: String) {
    Txt(text.uppercase(), Type.label, Ink.Text3, Modifier.padding(start = 4.dp, top = 18.dp, bottom = 6.dp))
}

@Composable
private fun AppRow(app: AppEntry, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().tap(onClick = onClick).padding(vertical = 9.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(app.pkg, 40.dp)
        Spacer(Modifier.width(14.dp))
        Txt(app.label, Type.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1)
        Box(
            Modifier.size(26.dp).clip(CircleShape)
                .background(if (selected) ink.accent else Color0)
                .border(1.5.dp, if (selected) ink.accent else Ink.Text3, CircleShape),
            contentAlignment = Alignment.Center,
        ) { if (selected) Icon(Glyph.Check, ink.onAccent, 16.dp) }
    }
}

private val Color0 = androidx.compose.ui.graphics.Color.Transparent
