package com.fencewatcher.sonyanc.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The page background: near-black, lit by two soft radial glows taken from
 * the cover. Colours are read in the draw phase, so a track change repaints
 * this layer without recomposing anything above it.
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val ink = ink
    Box(
        modifier
            .fillMaxSize()
            .background(Ink.Bg)
            .drawBehind {
                val w = size.width
                val h = size.height
                drawRect(
                    Brush.radialGradient(
                        listOf(ink.glowA.copy(alpha = 0.62f), Color.Transparent),
                        center = Offset(w * 0.12f, h * 0.04f), radius = w * 1.15f,
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(ink.glowB.copy(alpha = 0.50f), Color.Transparent),
                        center = Offset(w * 1.0f, h * 0.30f), radius = w * 0.95f,
                    ),
                )
                // Settle to black toward the bottom so lists never sit on a bright wash.
                drawRect(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Ink.Bg.copy(alpha = 0.85f)))
            },
    ) { content() }
}

enum class Tab(val label: String, val glyph: Glyph) {
    Home("Home", Glyph.Home),
    Sound("Sound", Glyph.Sound),
    Codec("Codec", Glyph.Codec),
    Devices("Devices", Glyph.Devices),
    Routines("Routines", Glyph.Routines),
}

val NavBarHeight = 68.dp

@Composable
fun NavBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val ink = ink
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.22f to Ink.Bg.copy(0.94f), 0.4f to Ink.Bg))
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(top = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(NavBarHeight).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            for (tab in Tab.entries) {
                val on = tab == selected
                val color by animateColorAsState(if (on) ink.accent else Ink.Text3, label = "navTint")
                val pill by animateFloatAsState(if (on) 1f else 0f, spring(stiffness = Spring.StiffnessMedium), label = "navPill")
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(role = Role.Tab, indication = null, interactionSource = remember { MutableInteractionSource() }) { onSelect(tab) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.height(30.dp).size(width = 58.dp, height = 30.dp)
                            .drawBehind {
                                drawRoundRect(
                                    ink.accent.copy(alpha = 0.16f * pill),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2),
                                    size = androidx.compose.ui.geometry.Size(size.width * (0.45f + 0.55f * pill), size.height),
                                    topLeft = Offset(size.width * 0.275f * (1f - pill), 0f),
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) { Icon(tab.glyph, color, 23.dp, Modifier.graphicsLayer { translationY = -1f * pill }) }
                    Txt(tab.label, Type.label.copy(fontSize = 11.sp, letterSpacing = 0.3.sp), color)
                }
            }
        }
    }
}
