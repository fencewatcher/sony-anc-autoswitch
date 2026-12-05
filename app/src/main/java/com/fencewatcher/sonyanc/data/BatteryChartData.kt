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
    )

    fun build(
        samples: List<BatteryHistory.Sample>,
        from: Long,
        to: Long,
        targetPoints: Int = 56,
    ): Series {
        if (samples.isEmpty() || to <= from) return Series(emptyList(), from, to, 6 * 60 * 60 * 1000)
        val ideal = (to - from) / targetPoints.coerceAtLeast(1)
        val bucketMs = NICE_BUCKETS.firstOrNull { it >= ideal } ?: DAY
        val groups = LinkedHashMap<Long, MutableList<BatteryHistory.Sample>>()
        for (s in samples) {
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
                charging = list.any { it.charging == 1 || it.charging == 3 },
                samples = list.size,
            )
        }
        return Series(points, from, to, bucketMs)
    }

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
