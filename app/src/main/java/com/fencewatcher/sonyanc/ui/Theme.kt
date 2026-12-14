package com.fencewatcher.sonyanc.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.fencewatcher.sonyanc.data.ArtColors

/**
 * The colours that follow the music. They are held as [State] so an animated
 * change redraws the places that read them (the ambient background reads them
 * in the draw phase) instead of recomposing the whole tree every frame.
 */
@Immutable
class Ink(
    private val accentState: State<Color>,
    private val glowAState: State<Color>,
    private val glowBState: State<Color>,
) {
    val accent: Color get() = accentState.value
    val glowA: Color get() = glowAState.value
    val glowB: Color get() = glowBState.value

    /** Text/icons that sit on top of a solid [accent] fill. */
    val onAccent: Color get() = if (accent.luminance() > 0.45f) Color(0xFF0B0C0E) else Color.White

    companion object {
        val Bg = Color(0xFF090A0C)
        val Text = Color(0xFFF1F2F4)
        val Text2 = Color.White.copy(alpha = 0.62f)
        val Text3 = Color.White.copy(alpha = 0.38f)
        val Line = Color.White.copy(alpha = 0.085f)
        val Fill = Color.White.copy(alpha = 0.055f)
        val FillHi = Color.White.copy(alpha = 0.10f)
        val Good = Color(0xFF7ED3A4)
        val Warn = Color(0xFFE9B86A)
        val Bad = Color(0xFFE5766E)
    }
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

val LocalInk = staticCompositionLocalOf<Ink> { error("AppTheme missing") }

/** Shorthand for `LocalInk.current`. */
val ink: Ink @Composable get() = LocalInk.current

@Composable
fun AppTheme(art: ArtColors?, content: @Composable () -> Unit) {
    val look = remember(art) { (art ?: ArtColors.Idle).look() }
    val spec = tween<Color>(durationMillis = 900)
    val accent = animateColorAsState(Color(look.accent), spec, label = "accent")
    val a = animateColorAsState(Color(look.glowA), spec, label = "glowA")
    val b = animateColorAsState(Color(look.glowB), spec, label = "glowB")
    val value = remember { Ink(accent, a, b) }
    CompositionLocalProvider(LocalInk provides value, content = content)
}

object Type {
    private val tnum = "tnum"
    val display = TextStyle(fontSize = 64.sp, lineHeight = 66.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp, fontFeatureSettings = tnum)
    val headline = TextStyle(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
    val title = TextStyle(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal)
    val bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal)
    val label = TextStyle(fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.1.sp)
    val number = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = tnum)
}

@Composable
fun Txt(
    text: String,
    style: TextStyle = Type.body,
    color: Color = Ink.Text,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color, textAlign = align ?: TextAlign.Unspecified),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

fun Color.over(bg: Color): Color = compositeOver(bg)
