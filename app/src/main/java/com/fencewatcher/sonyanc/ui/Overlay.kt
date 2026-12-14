package com.fencewatcher.sonyanc.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Title row for full-screen pages that sit above the tabs. */
@Composable
fun OverlayHeader(title: String, onBack: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Glyph.Back, onBack)
        Txt(title, Type.title, modifier = Modifier.weight(1f).padding(start = 6.dp))
        trailing()
    }
}

fun overlayPadding(bottom: androidx.compose.ui.unit.Dp = 28.dp) = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = bottom)
