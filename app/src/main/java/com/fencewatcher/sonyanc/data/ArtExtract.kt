package com.fencewatcher.sonyanc.data

import android.graphics.Bitmap
import androidx.palette.graphics.Palette

/**
 * Three swatches from a cover. A gradient sleeve is quantised into many near
 * neighbours, each with a small population, so judging swatches one by one
 * lets a small flat-coloured dot beat the whole sleeve. Swatches are grouped
 * by hue first; the accent comes from the hue that covers the most colourful
 * area, and the second colour from the next-heaviest hue.
 */
fun ArtColors.Companion.from(bitmap: Bitmap): ArtColors? {
    val p = Palette.from(bitmap).maximumColorCount(24).generate()
    val colourful = p.swatches.filter { it.hsl[1] > 0.22f && it.hsl[2] in 0.18f..0.90f }

    fun bucket(s: Palette.Swatch) = ((s.hsl[0] + 20f) % 360f / 40f).toInt()
    val weight = colourful.groupBy(::bucket).mapValues { (_, list) -> list.sumOf { (it.population * it.hsl[1]).toDouble() } }
    val ranked = weight.entries.sortedByDescending { it.value }.map { it.key }

    val accent = ranked.firstOrNull()
        ?.let { b -> colourful.filter { bucket(it) == b }.maxByOrNull { it.population * it.hsl[1] } }
        ?: p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.mutedSwatch ?: p.dominantSwatch
    accent ?: return null

    val primary = ranked.getOrNull(1)
        ?.let { b -> colourful.filter { bucket(it) == b }.maxByOrNull { it.population } }
        ?: p.dominantSwatch ?: accent
    val secondary = p.darkVibrantSwatch ?: p.darkMutedSwatch ?: p.mutedSwatch ?: primary

    val opaque = 0xFF shl 24
    return ArtColors(accent.rgb or opaque, primary.rgb or opaque, secondary.rgb or opaque)
}
