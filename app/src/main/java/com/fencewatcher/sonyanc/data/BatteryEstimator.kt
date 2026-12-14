package com.fencewatcher.sonyanc.data

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure time-to-empty math, kept out of [BatteryHistory] so it can be tested
 * without a Context or a history file.
 *
 * The rate is a recency-weighted least-squares fit over the current discharge
 * segment, context-matched when possible. A young segment is blended with the
 * newest earlier segment instead of being trusted on its own, and a robust
 * second pass drops isolated misreads. The returned range is not decoration:
 * it comes from the slope's standard error, widened when a historical rate is
 * mixed in.
 */
object BatteryEstimator {

    data class Result(
        val minutes: Int,
        val reliable: Boolean,
        val perHour: Double,
        val observedMinutes: Int,
        val lowMinutes: Int,
        val highMinutes: Int,
    )

    private const val STALE_MS = 6L * 60 * 60 * 1000
    private const val FRESH_MS = 30L * 60 * 1000
    private const val MAX_GAP_MS = 2L * 60 * 60 * 1000
    private const val MDR_LEVEL_WINDOW_MS = 15L * 60 * 1000
    private const val MIN_SEGMENT_SPAN_MS = 15L * 60 * 1000
    private const val RELIABLE_SPAN_MS = 45L * 60 * 1000
    private const val RELIABLE_DROP = 3
    private const val RECENT_HORIZON_MS = 12L * 60 * 60 * 1000
    private const val HALF_LIFE_MS = 6L * 60 * 60 * 1000
    private const val MAX_FIT_POINTS = 240

    private data class Fit(
        val perHour: Double,
        val ciPerHour: Double,
        val spanMs: Long,
        val drop: Int,
    )

    fun estimate(
        samples: List<BatterySample>,
        now: Long,
        currentContext: Int,
    ): Result? {
        if (samples.size < 3) return null
        val last = samples.last()
        if (now - last.t > STALE_MS) return null
        if (isCharging(last)) return null

        val level = currentLevel(samples)
        if (level !in 1..100) return null

        val lastCharge = samples.indexOfLast { isCharging(it) }
        val chargeStart = if (lastCharge >= 0) {
            lastCharge + 1
        } else {
            lastInferredCharge(samples)?.plus(1) ?: 0
        }
        if (chargeStart >= samples.lastIndex) return null

        var start = chargeStart
        while (start < samples.lastIndex && samples[start].p == samples[start + 1].p) start++
        val segment = samples.subList(start, samples.size)
        if (segment.size < 3) return null

        val current = fit(segment, now, currentContext)
        val fallback = earlierFit(samples, start, now, currentContext)

        if (current == null && fallback == null) return null

        val rate: Double
        val observedMs: Long
        val ciPerHour: Double
        val reliable: Boolean
        if (current != null) {
            val w = (current.spanMs.toDouble() / RELIABLE_SPAN_MS).coerceIn(0.0, 1.0)
            if (fallback != null && w < 1.0) {
                rate = w * current.perHour + (1.0 - w) * fallback.perHour
                observedMs = current.spanMs
                ciPerHour = max(current.ciPerHour, fallback.ciPerHour * 1.4) * (2.0 - w)
                reliable = false
            } else {
                rate = current.perHour
                observedMs = current.spanMs
                ciPerHour = current.ciPerHour
                reliable = current.spanMs >= RELIABLE_SPAN_MS &&
                    current.drop >= RELIABLE_DROP &&
                    now - last.t <= FRESH_MS &&
                    maxGapMs(segment) <= MAX_GAP_MS &&
                    current.ciPerHour / current.perHour <= 0.6
            }
        } else {
            rate = fallback!!.perHour
            observedMs = fallback.spanMs
            ciPerHour = fallback.ciPerHour * 1.5
            reliable = false
        }

        if (rate <= 0.0) return null
        val minutes = (level / rate * 60.0).toInt().coerceIn(0, 72 * 60)
        val fast = (level / (rate + ciPerHour) * 60.0).toInt().coerceIn(0, 72 * 60)
        val slow = (level / max(0.05, rate - ciPerHour) * 60.0).toInt().coerceIn(0, 72 * 60)
        return Result(
            minutes = minutes,
            reliable = reliable,
            perHour = rate,
            observedMinutes = (observedMs / 60_000L).toInt(),
            lowMinutes = min(fast, minutes).coerceAtLeast(0),
            highMinutes = max(slow, minutes).coerceAtMost(72 * 60),
        )
    }

    private fun isCharging(sample: BatterySample): Boolean =
        sample.charging == 1 || sample.charging == 3

    private fun currentLevel(samples: List<BatterySample>): Int {
        val last = samples.last()
        val mdr = samples.lastOrNull { it.source == BatterySample.SOURCE_MDR }
        return if (mdr != null && last.t - mdr.t <= MDR_LEVEL_WINDOW_MS) mdr.p else last.p
    }

    /** A rise only splits a segment once it persists; a lone +1 is noise. */
    private fun lastInferredCharge(samples: List<BatterySample>): Int? {
        var last: Int? = null
        for (i in 1 until samples.size) {
            val prev = samples[i - 1]
            val cur = samples[i]
            if (cur.p <= prev.p || cur.source != prev.source) continue
            val jump = cur.p - prev.p
            val next = samples.getOrNull(i + 1)
            val corroborated = next != null &&
                next.source == cur.source &&
                next.p >= cur.p &&
                next.t - cur.t <= 20L * 60 * 1000
            if (jump >= 2 || (jump == 1 && corroborated)) last = i
        }
        return last
    }

    /**
     * Fit the newest earlier discharge segment, used when the current one is
     * too young to stand on its own.
     */
    private fun earlierFit(
        samples: List<BatterySample>,
        currentStart: Int,
        now: Long,
        currentContext: Int,
    ): Fit? {
        val events = mutableListOf<Int>()
        for (i in 1 until samples.size) {
            if (isCharging(samples[i]) && !isCharging(samples[i - 1])) events.add(i)
        }
        var end = currentStart
        for (start in events.asReversed()) {
            if (start >= end) continue
            if (end - start >= 3) {
                fit(samples.subList(start, end), now, currentContext)?.let { return it }
            }
            end = start
        }
        return if (end >= 3) fit(samples.subList(0, end), now, currentContext) else null
    }

    private fun fit(
        raw: List<BatterySample>,
        now: Long,
        currentContext: Int,
    ): Fit? {
        if (raw.size < 3) return null
        val horizon = max(raw.first().t, now - RECENT_HORIZON_MS)
        val recent = raw.filter { it.t >= horizon }
        val pool = if (recent.size >= 3) recent else raw

        val matched = if (currentContext >= 0) pool.filter { it.ctx == currentContext } else emptyList()
        val matchedViable = matched.size >= 3 &&
            matched.last().t - matched.first().t >= 20L * 60 * 1000 &&
            matched.first().p - matched.last().p >= 1
        var used = if (matchedViable) matched else pool

        val spanMs = used.last().t - used.first().t
        if (spanMs < MIN_SEGMENT_SPAN_MS) return null
        val drop = used.first().p - used.last().p
        if (drop < 1) return null

        val points = downsample(used, MAX_FIT_POINTS)
        val fit = weightedFit(points, now) ?: return null
        if (fit.perHour <= 0.0) return null
        return Fit(
            perHour = fit.perHour.coerceIn(0.05, 60.0),
            ciPerHour = fit.ciPerHour.coerceIn(0.02, 30.0),
            spanMs = spanMs,
            drop = drop,
        )
    }

    private data class WeightedFit(
        val perHour: Double,
        val ciPerHour: Double,
    )
    private fun weightedFit(
        points: List<BatterySample>,
        now: Long,
    ): WeightedFit? {
        if (points.size < 2) return null
        val t0 = points.first().t
        var sw = 0.0
        var sx = 0.0
        var sy = 0.0
        for (s in points) {
            val w = exp(-((now - s.t).coerceAtLeast(0).toDouble() / HALF_LIFE_MS))
            sw += w
            sx += w * ((s.t - t0) / 3_600_000.0)
            sy += w * s.p
        }
        if (sw <= 0.0) return null
        val mx = sx / sw
        val my = sy / sw
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (s in points) {
            val w = exp(-((now - s.t).coerceAtLeast(0).toDouble() / HALF_LIFE_MS))
            val dx = (s.t - t0) / 3_600_000.0 - mx
            val dy = s.p - my
            sxx += w * dx * dx
            sxy += w * dx * dy
            syy += w * dy * dy
        }
        if (sxx <= 0.0) return null
        val slope = sxy / sxx
        val perHour = -slope
        if (perHour <= 0.0) return null
        val intercept = my - slope * mx
        val rss = (syy - slope * sxy).coerceAtLeast(0.0)
        val se = sqrt((rss / sw) / sxx)
        return WeightedFit(
            perHour = perHour,
            ciPerHour = 1.96 * se,
        )
    }

    private fun downsample(samples: List<BatterySample>, maxPoints: Int): List<BatterySample> {
        if (samples.size <= maxPoints) return samples
        val out = ArrayList<BatterySample>(maxPoints)
        for (i in 0 until maxPoints) {
            val index = (i.toLong() * (samples.size - 1) / (maxPoints - 1)).toInt()
            out.add(samples[index])
        }
        return out
    }

    private fun maxGapMs(samples: List<BatterySample>): Long {
        var max = 0L
        for (i in 1 until samples.size) max = maxOf(max, samples[i].t - samples[i - 1].t)
        return max
    }
}

/** One stored battery reading. `charging`: 0 not, 1 charging, 2 unknown, 3 charged, -1 not reported. */
data class BatterySample(
    val t: Long,
    val p: Int,
    val source: Int,
    /** Context bits: playing (1), worn (2), noise mode (<< 2). */
    val ctx: Int = 0,
    val charging: Int = -1,
) {
    companion object {
        const val SOURCE_MDR = 0
        const val SOURCE_SYSTEM = 1
    }
}
