package com.fencewatcher.sonyanc.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Three colours pulled from a cover (or, when there is no cover, derived from
 * the track's album name so the UI still changes with the music). Plain ARGB
 * ints so the maths below is testable without Android or Compose.
 */
data class ArtColors(val accent: Int, val primary: Int, val secondary: Int) {

    /** What the UI actually paints with: each colour pulled into a range that works on a near-black background. */
    data class Look(val accent: Int, val glowA: Int, val glowB: Int)

    fun look(): Look {
        val accentHue = hueOf(accent)
        return Look(
            accent = hsl(accentHue, sat(accent).coerceIn(0.38f, 0.85f), light(accent).coerceIn(0.58f, 0.74f)),
            glowA = hsl(near(hueOf(primary), accentHue), sat(primary).coerceIn(0.30f, 0.75f), light(primary).coerceIn(0.26f, 0.40f)),
            glowB = hsl(near(hueOf(secondary), accentHue), sat(secondary).coerceIn(0.25f, 0.65f), light(secondary).coerceIn(0.18f, 0.30f)),
        )
    }

    companion object {
        /** A calm teal, used when nothing is playing. */
        val Idle = ArtColors(
            accent = hsl(168f, 0.55f, 0.62f),
            primary = hsl(190f, 0.40f, 0.30f),
            secondary = hsl(220f, 0.35f, 0.22f),
        )

        /** Deterministic colours for a title/album with no artwork. Deliberately muted. */
        fun fromSeed(seed: String): ArtColors {
            var h = 17
            for (c in seed.lowercase()) h = h * 31 + c.code
            val hue = ((h and 0x7FFFFFFF) % 360).toFloat()
            return ArtColors(
                accent = hsl(hue, 0.50f, 0.64f),
                primary = hsl(hue, 0.40f, 0.32f),
                secondary = hsl((hue + 40f) % 360f, 0.35f, 0.22f),
            )
        }

        /**
         * A cover's dominant colour can sit far from its accent (a dark blob on
         * an orange sleeve). Hues further than [MAX_SPREAD] from the accent are
         * pulled back to it, so the glows and the controls read as one palette.
         */
        private const val MAX_SPREAD = 45f

        private fun near(hue: Float, anchor: Float): Float {
            val d = ((hue - anchor + 540f) % 360f) - 180f
            return if (abs(d) <= MAX_SPREAD) hue else ((anchor + 20f * (if (d > 0) 1f else -1f) + 360f) % 360f)
        }

        // ---- HSL helpers ----

        fun hsl(h: Float, s: Float, l: Float): Int {
            val c = (1f - abs(2f * l - 1f)) * s
            val x = c * (1f - abs((h / 60f) % 2f - 1f))
            val m = l - c / 2f
            val (r, g, b) = when {
                h < 60f -> Triple(c, x, 0f)
                h < 120f -> Triple(x, c, 0f)
                h < 180f -> Triple(0f, c, x)
                h < 240f -> Triple(0f, x, c)
                h < 300f -> Triple(x, 0f, c)
                else -> Triple(c, 0f, x)
            }
            fun ch(v: Float) = ((v + m) * 255f + 0.5f).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
        }

        private fun comps(argb: Int) = floatArrayOf(
            (argb shr 16 and 0xFF) / 255f, (argb shr 8 and 0xFF) / 255f, (argb and 0xFF) / 255f,
        )

        fun hueOf(argb: Int): Float {
            val (r, g, b) = comps(argb)
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val d = mx - mn
            if (d == 0f) return 0f
            val h = when (mx) {
                r -> ((g - b) / d) % 6f
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            } * 60f
            return if (h < 0f) h + 360f else h
        }

        fun light(argb: Int): Float {
            val (r, g, b) = comps(argb)
            return (max(r, max(g, b)) + min(r, min(g, b))) / 2f
        }

        fun sat(argb: Int): Float {
            val (r, g, b) = comps(argb)
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val d = mx - mn
            if (d == 0f) return 0f
            return d / (1f - abs(mx + mn - 1f))
        }
    }
}
