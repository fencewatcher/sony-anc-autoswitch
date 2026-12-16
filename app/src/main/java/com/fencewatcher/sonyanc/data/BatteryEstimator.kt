package com.fencewatcher.sonyanc.data

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure time-to-empty math, kept out of [BatteryHistory] so it can be tested
 * without a Context or a history file.
 *
 * Two estimators, chosen by how much the current discharge has shown:
 *
 *  - **Plenty of data** (≥ 45 min, ≥ 3 % drop, no long gaps): a
 *    recency-weighted least-squares fit over the current discharge segment,
 *    context-matched when possible. Its range comes from the slope's standard
 *    error.
 *  - **Little data**: the headset reports whole percent, so a short stretch is
 *    a handful of 1 % ticks and a straight-line fit over it swings wildly.
 *    Each tick is instead treated as an event of a Poisson process, with a
 *    Gamma prior on the drain rate. The prior is the drain this headset has
 *    shown before in the same noise mode, or Sony's rated life when there is
 *    no history. With no ticks at all yet, the estimate is the prior; every
 *    observed minute pulls it toward what this discharge is actually doing.
 *
 * Charging is found two ways: readings the headset flags as charging, and a
 * rise in level against the previous reading *from the same source*. The
 * XM6 usually charges while disconnected, so the second is the common case:
 * the first reading after a reconnect is higher than the last one before it.
 */
object BatteryEstimator {

    enum class Basis {
        /** Fitted from this discharge alone. */
        MEASURED,
        /** This discharge, blended with earlier drain or the rated life. */
        LEARNING,
        /** No drain seen yet: earlier discharges or the rated life only. */
        TYPICAL,
    }

    data class Result(
        val minutes: Int,
        val reliable: Boolean,
        val perHour: Double,
        val observedMinutes: Int,
        val lowMinutes: Int,
        val highMinutes: Int,
        val basis: Basis = if (reliable) Basis.MEASURED else Basis.LEARNING,
    )

    /** A charge found in the history: when discharge resumed, and the levels around it. */
    data class Charge(val t: Long, val from: Int, val to: Int, val flagged: Boolean)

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
    private const val MAX_MINUTES = 72 * 60

    /**
     * Longest step between two readings that still counts as listening time.
     * While connected the app stores a reading at least every ~12 min; a longer
     * silence means the headset was off or elsewhere, and both its time and
     * its drop are left out rather than guessed.
     */
    const val ACTIVE_GAP_MS = 30L * 60 * 1000
    private const val CORROBORATE_MS = 20L * 60 * 1000
    private const val HISTORY_PRIOR_STRENGTH_H = 2.0
    private const val RATED_PRIOR_STRENGTH_H = 1.0
    private const val MIN_HISTORY_H = 1.0
    private const val MIN_HISTORY_DROP = 3

    /** WH-1000XM6 rated life: 30 h with noise cancelling, 40 h with it off. Ambient is close to NC. */
    fun ratedPerHour(mode: Int): Double = when (mode) {
        3 -> 100.0 / 40.0
        else -> 100.0 / 30.0
    }

    fun modeOf(ctx: Int) = (ctx shr 2) and 3

    fun estimate(
        samples: List<BatterySample>,
        now: Long,
        currentContext: Int,
    ): Result? {
        if (samples.isEmpty()) return null
        val last = samples.last()
        if (now - last.t > STALE_MS) return null
        if (isCharging(last)) return null

        val level = currentLevel(samples)
        if (level !in 1..100) return null

        val start = segmentStart(samples)
        if (start > samples.lastIndex) return null
        val segment = samples.subList(start, samples.size)
        val mode = if (currentContext >= 0) modeOf(currentContext) else modeOf(last.ctx)

        // Rich data: trust the fit.
        var fitStart = 0
        while (fitStart < segment.lastIndex && segment[fitStart].p == segment[fitStart + 1].p) fitStart++
        val fitted = segment.subList(fitStart, segment.size)
        val current = if (fitted.size >= 3) fit(fitted, now, currentContext) else null
        if (current != null &&
            current.spanMs >= RELIABLE_SPAN_MS &&
            current.drop >= RELIABLE_DROP &&
            now - last.t <= FRESH_MS &&
            maxGapMs(fitted) <= MAX_GAP_MS &&
            current.ciPerHour / current.perHour <= 0.6
        ) {
            return result(level, current.perHour, current.ciPerHour, current.spanMs, true, Basis.MEASURED)
        }

        // Little data: Gamma-Poisson posterior around a prior.
        val prior = prior(samples.subList(0, start), mode)
        val obs = exposure(segment, null)
        val alpha = prior.perHour * prior.strengthH + obs.drop
        val beta = prior.strengthH + obs.hours
        var rate = alpha / beta
        // Two sources of doubt: the prior itself (±20 %, shrinking as observed
        // time outweighs it) and the Poisson count of observed ticks.
        val priorSd = 0.2 * prior.perHour * prior.strengthH / beta
        val countVar = obs.stepSize * obs.drop / (beta * beta)
        var ci = 1.96 * sqrt(priorSd * priorSd + countVar)

        // A young fit with real ticks in it still says something about slope;
        // fold it in by how much of the reliable span it covers.
        if (current != null && obs.drop >= 2) {
            val w = (current.spanMs.toDouble() / RELIABLE_SPAN_MS).coerceIn(0.0, 1.0) * 0.5
            rate = (1 - w) * rate + w * current.perHour
            ci = max(ci, current.ciPerHour * w)
        }
        if (rate <= 0.0) return null
        val basis = if (obs.hours <= 0.0 && obs.drop == 0) Basis.TYPICAL else Basis.LEARNING
        val spanMs = segment.last().t - segment.first().t
        return result(level, rate, ci, spanMs, false, basis)
    }

    private fun result(level: Int, rate: Double, ciPerHour: Double, observedMs: Long, reliable: Boolean, basis: Basis): Result {
        val minutes = (level / rate * 60.0).toInt().coerceIn(0, MAX_MINUTES)
        val fast = (level / (rate + ciPerHour) * 60.0).toInt().coerceIn(0, MAX_MINUTES)
        val slow = (level / max(0.05, rate - ciPerHour) * 60.0).toInt().coerceIn(0, MAX_MINUTES)
        return Result(
            minutes = minutes,
            reliable = reliable,
            perHour = rate,
            observedMinutes = (observedMs / 60_000L).toInt(),
            lowMinutes = min(fast, minutes).coerceAtLeast(0),
            highMinutes = max(slow, minutes).coerceAtMost(MAX_MINUTES),
            basis = basis,
        )
    }

    fun isCharging(sample: BatterySample): Boolean =
        sample.charging == 1 || sample.charging == 3

    private fun currentLevel(samples: List<BatterySample>): Int {
        val last = samples.last()
        val mdr = samples.lastOrNull { it.source == BatterySample.SOURCE_MDR }
        return if (mdr != null && last.t - mdr.t <= MDR_LEVEL_WINDOW_MS) mdr.p else last.p
    }

    // ---- Charge detection ----

    /**
     * Indices where a discharge segment begins after a charge: the first
     * reading after a run of flagged charging readings, or a reading higher
     * than the previous one from the same source. The stack reports in ~10 %
     * steps while MDR reports 1 %, so sources are never compared with each
     * other. A rise of one step needs the next reading to hold it, or must
     * follow a silence (the headset was off, which is when an XM6 charges).
     */
    fun chargeBoundaries(samples: List<BatterySample>): List<Int> {
        val out = ArrayList<Int>()
        val lastBySource = HashMap<Int, BatterySample>()
        for (i in samples.indices) {
            val cur = samples[i]
            val prevAny = samples.getOrNull(i - 1)
            val prev = lastBySource[cur.source]
            lastBySource[cur.source] = cur
            if (isCharging(cur)) continue
            if (prevAny != null && isCharging(prevAny)) { out += i; continue }
            if (prev == null || cur.p <= prev.p) continue
            val rise = cur.p - prev.p
            val step = if (cur.source == BatterySample.SOURCE_SYSTEM) 10 else 1
            val silent = cur.t - prev.t > ACTIVE_GAP_MS
            val next = samples.subList(i + 1, samples.size).firstOrNull { it.source == cur.source }
            val corroborated = next != null && next.p >= cur.p && next.t - cur.t <= CORROBORATE_MS
            val charged = when {
                rise >= 2 * step -> true
                rise >= step -> corroborated || (silent && step > 1) || (silent && rise >= 2)
                else -> false
            }
            if (charged) out += i
        }
        return out
    }

    /** Where the current discharge segment starts; may equal [samples].size while still charging. */
    fun segmentStart(samples: List<BatterySample>): Int {
        val lastFlagged = samples.indexOfLast { isCharging(it) }
        val inferred = chargeBoundaries(samples).lastOrNull() ?: 0
        return max(lastFlagged + 1, inferred)
    }

    /** The newest charge, if the history holds one. */
    fun lastCharge(samples: List<BatterySample>): Charge? {
        val lastFlagged = samples.indexOfLast { isCharging(it) }
        val boundary = chargeBoundaries(samples).lastOrNull()
        if (boundary == null && lastFlagged < 0) return null
        if (boundary == null || lastFlagged >= boundary) {
            // Still on the cable, or flagged readings with no discharge after them yet.
            var first = lastFlagged
            while (first > 0 && isCharging(samples[first - 1])) first--
            val before = samples.getOrNull(first - 1)?.p ?: samples[first].p
            val after = samples.getOrNull(lastFlagged + 1)?.p ?: samples[lastFlagged].p
            return Charge(samples[min(lastFlagged + 1, samples.lastIndex)].t, before, after, true)
        }
        val cur = samples[boundary]
        val flagged = boundary > 0 && isCharging(samples[boundary - 1])
        var j = boundary - 1
        while (j >= 0 && (isCharging(samples[j]) || samples[j].source != cur.source)) j--
        val from = samples.getOrNull(j)?.p ?: samples.getOrNull(boundary - 1)?.p ?: cur.p
        return Charge(cur.t, from, cur.p, flagged)
    }

    // ---- Poisson exposure ----

    data class Exposure(val hours: Double, val drop: Int, val stepSize: Int)

    /**
     * Listening time and percent dropped across consecutive same-source
     * readings, skipping silences and charging. Uses MDR readings when the
     * segment has any pair of them, otherwise the stack's coarse ones.
     * [mode] limits it to steps spent in one noise mode (null: all).
     */
    fun exposure(segment: List<BatterySample>, mode: Int?): Exposure {
        val mdr = segment.count { it.source == BatterySample.SOURCE_MDR } >= 2
        val source = if (mdr) BatterySample.SOURCE_MDR else BatterySample.SOURCE_SYSTEM
        val pts = segment.filter { it.source == source }
        var ms = 0L
        var drop = 0
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            val dt = b.t - a.t
            if (dt <= 0 || dt > ACTIVE_GAP_MS) continue
            if (isCharging(a) || isCharging(b)) continue
            if (mode != null && (modeOf(a.ctx) != mode || modeOf(b.ctx) != mode)) continue
            ms += dt
            drop += (a.p - b.p).coerceAtLeast(0)
        }
        return Exposure(ms / 3_600_000.0, drop, if (mdr) 1 else 10)
    }

    private data class Prior(val perHour: Double, val strengthH: Double)

    /**
     * What this headset has drained before, in [mode] if there is enough of
     * it, else across modes; otherwise the rated life.
     */
    private fun prior(earlier: List<BatterySample>, mode: Int): Prior {
        if (earlier.size >= 3) {
            val bounds = chargeBoundaries(earlier) + earlier.size
            var from = 0
            var hMode = 0.0; var dMode = 0
            var hAll = 0.0; var dAll = 0
            for (end in bounds) {
                if (end - from >= 2) {
                    val seg = earlier.subList(from, end)
                    if (mode != 0) exposure(seg, mode).let { hMode += it.hours; dMode += it.drop }
                    exposure(seg, null).let { hAll += it.hours; dAll += it.drop }
                }
                from = end
            }
            val rated = ratedPerHour(mode)
            if (mode != 0 && hMode >= MIN_HISTORY_H && dMode >= MIN_HISTORY_DROP) {
                return Prior((dMode / hMode).coerceIn(rated / 3, rated * 3), HISTORY_PRIOR_STRENGTH_H)
            }
            if (hAll >= MIN_HISTORY_H && dAll >= MIN_HISTORY_DROP) {
                return Prior((dAll / hAll).coerceIn(rated / 3, rated * 3), HISTORY_PRIOR_STRENGTH_H * 0.75)
            }
        }
        return Prior(ratedPerHour(mode), RATED_PRIOR_STRENGTH_H)
    }

    // ---- Regression ----

    private data class Fit(
        val perHour: Double,
        val ciPerHour: Double,
        val spanMs: Long,
        val drop: Int,
    )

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
        val used = if (matchedViable) matched else pool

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

    private data class WeightedFit(val perHour: Double, val ciPerHour: Double)

    private fun weightedFit(points: List<BatterySample>, now: Long): WeightedFit? {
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
        val rss = (syy - slope * sxy).coerceAtLeast(0.0)
        val se = sqrt((rss / sw) / sxx)
        return WeightedFit(perHour = perHour, ciPerHour = 1.96 * se)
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
