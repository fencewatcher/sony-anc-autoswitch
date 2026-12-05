package com.fencewatcher.sonyanc.data

import org.junit.Assert.assertEquals
import kotlin.math.abs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryEstimatorTest {

    private val now = 1_000_000_000L
    private val hour = 60 * 60 * 1000L

    private fun sample(t: Long, p: Int, charging: Int = 0, source: Int = BatteryHistory.SOURCE_MDR) =
        BatteryHistory.Sample(t, p, source, ctx = 1, charging = charging)

    private fun linear(from: Int, to: Int, hours: Int, end: Long = now): List<BatteryHistory.Sample> {
        val start = end - hours * hour
        return (0..hours).map { i ->
            sample(start + i * hour, from + (to - from) * i / hours)
        }
    }

    @Test
    fun `steady discharge gives a measured estimate`() {
        val samples = linear(80, 60, 6)
        val result = BatteryEstimator.estimate(samples, now, currentContext = 1)!!
        assertTrue(result.reliable)
        assertEquals(3.3, result.perHour, 0.2)
        assertTrue(abs(result.minutes - 18 * 60) <= 40)
        assertEquals(360, result.observedMinutes)
        assertTrue(result.lowMinutes <= result.minutes)
        assertTrue(result.highMinutes >= result.minutes)
    }

    @Test
    fun `a charging reading suppresses the estimate`() {
        val samples = linear(80, 60, 6) + sample(now + 1, 60, charging = 1)
        assertNull(BatteryEstimator.estimate(samples, now + 1, 1))
    }

    @Test
    fun `young segment blends with the previous one and says rough`() {
        val old = linear(100, 90, 6, end = now - 3 * hour)
        val current = listOf(
            sample(now - 3 * hour, 90, charging = 1),
            sample(now - 2 * hour, 90),
            sample(now - hour, 89),
            sample(now, 88),
        )
        val result = BatteryEstimator.estimate(old + current, now, 1)!!
        assertFalse(result.reliable)
        assertTrue(result.minutes > 0)
        assertTrue(result.perHour > 0)
    }

    @Test
    fun `a lone blip does not become a charge boundary`() {
        val samples = listOf(
            sample(now - 6 * hour, 80),
            sample(now - 4 * hour, 79),
            sample(now - 2 * hour, 80), // lone +1 blip
            sample(now - hour, 79),
            sample(now, 78),
        )
        val result = BatteryEstimator.estimate(samples, now, 1)
        assertTrue(result != null)
        assertTrue(result!!.observedMinutes >= 360)
    }

    @Test
    fun `chart buckets fourteen days into a readable series`() {
        val from = now - 14 * 24 * hour
        val samples = (0..336).map { i ->
            sample(from + i * hour, 100 - i / 10, charging = if (i in 24..30) 1 else 0)
        }
        val series = BatteryChartData.build(samples, from, now)
        assertTrue(series.points.size <= 60)
        assertTrue(series.points.any { it.charging })
        assertTrue(series.points.first().level > series.points.last().level)
    }
}
