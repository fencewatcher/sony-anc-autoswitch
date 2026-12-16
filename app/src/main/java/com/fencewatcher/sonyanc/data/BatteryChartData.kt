package com.fencewatcher.sonyanc.data

import kotlin.math.roundToInt

/**
 * Buckets raw samples into an evenly spaced series so a 14-day graph has a
 * readable shape instead of a hairball of one-minute polls.
 */
object BatteryChartData {

    data class Point(
        val t: Long,
        val level: Float,
        val min: Int,
        val max: Int,
        val charging: Boolean,
        val samples: Int,
    )

    data class Series(
        val points: List<Point>,
        val from: Long,
        val to: Long,
        val bucketMs: Long,
        /** Stretches spent charging: flagged by the headset, or inferred from a rise across a silence. */
        val charges: List<LongRange> = emptyList(),
    )

    /**
     * The readings worth drawing. The Bluetooth stack reports in ~10 % steps
     * and the headset in 1 %, so drawn together they zigzag. A stack reading is
     * kept only where no headset reading lies within [OVERLAP_MS] of it: it
     * fills gaps, it never competes.
     */
    fun display(samples: List<BatterySample>): List<BatterySample> {
        val mdr = samples.filter { it.source == BatterySample.SOURCE_MDR }.map { it.t }
        if (mdr.isEmpty()) return samples
        return samples.filter { s ->
            if (s.source == BatterySample.SOURCE_MDR) return@filter true
            val i = mdr.binarySearch(s.t).let { if (it < 0) -it - 1 else it }
            val near = listOfNotNull(mdr.getOrNull(i), mdr.getOrNull(i - 1)).any { kotlin.math.abs(it - s.t) <= OVERLAP_MS }
            !near
        }
    }

    private const val OVERLAP_MS = 30 * 60 * 1000L

    fun build(
        samples: List<BatterySample>,
        from: Long,
        to: Long,
        targetPoints: Int = 56,
    ): Series {
        if (samples.isEmpty() || to <= from) return Series(emptyList(), from, to, 6 * 60 * 60 * 1000)
        val ideal = (to - from) / targetPoints.coerceAtLeast(1)
        val bucketMs = NICE_BUCKETS.firstOrNull { it >= ideal } ?: DAY
        val groups = LinkedHashMap<Long, MutableList<BatterySample>>()
        for (s in display(samples)) {
            if (s.t < from || s.t > to) continue
            val index = (s.t - from) / bucketMs
            groups.getOrPut(index) { mutableListOf() }.add(s)
        }
        val points = groups.entries.map { (index, list) ->
            val level = list.map { it.p }.average().roundToInt()
            Point(
                t = list.map { it.t }.average().toLong(),
                level = level.toFloat(),
                min = list.minOf { it.p },
                max = list.maxOf { it.p },
                charging = list.any { BatteryEstimator.isCharging(it) },
                samples = list.size,
            )
        }
        return Series(points, from, to, bucketMs, chargeSpans(samples, from, to, bucketMs))
    }

    private fun chargeSpans(samples: List<BatterySample>, from: Long, to: Long, bucketMs: Long): List<LongRange> {
        val spans = ArrayList<LongRange>()
        // Flagged runs.
        var runStart: Long? = null
        for (s in samples) {
            val start = runStart
            if (BatteryEstimator.isCharging(s)) {
                if (start == null) runStart = s.t
            } else if (start != null) {
                spans += start..s.t
                runStart = null
            }
        }
        runStart?.let { spans += it..to }
        // Inferred: the charge happened somewhere in the silence before the higher reading.
        for (i in BatteryEstimator.chargeBoundaries(samples)) {
            val cur = samples[i]
            if (i > 0 && BatteryEstimator.isCharging(samples[i - 1])) continue
            val prev = samples.subList(0, i).lastOrNull { it.source == cur.source } ?: continue
            val start = if (cur.t - prev.t <= MAX_INFERRED_SPAN) prev.t else cur.t - bucketMs
            spans += start..cur.t
        }
        return spans
            .map { maxOf(it.first, from)..minOf(it.last, to) }
            .filter { it.last >= it.first }
            .sortedBy { it.first }
    }

    private const val MAX_INFERRED_SPAN = 12 * 60 * 60 * 1000L

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    private val NICE_BUCKETS = longArrayOf(
        5 * MINUTE,
        10 * MINUTE,
        15 * MINUTE,
        30 * MINUTE,
        HOUR,
        2 * HOUR,
        3 * HOUR,
        6 * HOUR,
        12 * HOUR,
        DAY,
    )
}
