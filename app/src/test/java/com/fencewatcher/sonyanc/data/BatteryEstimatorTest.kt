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

    private fun sample(t: Long, p: Int, charging: Int = 0, source: Int = BatterySample.SOURCE_MDR) =
        BatterySample(t, p, source, ctx = 1, charging = charging)

    private fun linear(from: Int, to: Int, hours: Int, end: Long = now): List<BatterySample> {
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

    private val min = 60_000L
    private val NC = 1 shl 2

    /** Realistic cadence: a reading every 10 minutes while connected. */
    private fun drain(from: Int, perHour: Double, minutes: Int, end: Long, ctx: Int = NC or 3, source: Int = BatterySample.SOURCE_MDR): List<BatterySample> {
        val start = end - minutes * min
        return (0..minutes / 10).map { i ->
            val t = start + i * 10 * min
            BatterySample(t, (from - perHour * (i * 10) / 60.0).toInt(), source, ctx, 0)
        }
    }

    @Test
    fun `a single fresh reading gives a typical estimate from the rated life`() {
        val r = BatteryEstimator.estimate(listOf(BatterySample(now, 80, BatterySample.SOURCE_MDR, NC, 0)), now, NC)!!
        assertEquals(BatteryEstimator.Basis.TYPICAL, r.basis)
        assertFalse(r.reliable)
        // 30 h rated with NC: 80 % lasts ~24 h.
        assertTrue(abs(r.minutes - 24 * 60) <= 30)
        assertTrue(r.lowMinutes < r.minutes && r.highMinutes > r.minutes)
    }

    @Test
    fun `a fast start does not produce a wild estimate`() {
        // Two ticks in 15 minutes is 8 %/h taken literally.
        val samples = listOf(
            BatterySample(now - 15 * min, 80, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now - 5 * min, 79, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now, 78, BatterySample.SOURCE_MDR, NC, 0),
        )
        val r = BatteryEstimator.estimate(samples, now, NC)!!
        assertEquals(BatteryEstimator.Basis.LEARNING, r.basis)
        assertTrue("rate ${r.perHour}", r.perHour in 3.0..6.0)
    }

    @Test
    fun `the estimate converges on the measured rate`() {
        val samples = drain(90, 6.0, 240, now)
        val r = BatteryEstimator.estimate(samples, now, NC or 3)!!
        assertTrue(r.reliable)
        assertEquals(6.0, r.perHour, 0.6)
    }

    @Test
    fun `a charge while disconnected starts a new segment`() {
        val before = drain(90, 5.0, 480, now - 4 * hour) // ends around 50 %
        val after = listOf(
            BatterySample(now - 20 * min, 100, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now - 10 * min, 100, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now, 99, BatterySample.SOURCE_MDR, NC, 0),
        )
        val all = before + after
        assertEquals(before.size, BatteryEstimator.segmentStart(all))
        val charge = BatteryEstimator.lastCharge(all)!!
        assertEquals(100, charge.to)
        assertEquals(before.last().p, charge.from)
        assertFalse(charge.flagged)
        val r = BatteryEstimator.estimate(all, now, NC or 3)!!
        // Learnt 5 %/h from the earlier charge, not the rated 3.3 %/h.
        assertTrue("rate ${r.perHour}", r.perHour in 4.0..6.0)
    }

    @Test
    fun `a charge is seen even when sources interleave across the gap`() {
        val before = drain(60, 4.0, 120, now - 5 * hour) +
            BatterySample(now - 5 * hour + min, 50, BatterySample.SOURCE_SYSTEM, NC, -1)
        val after = listOf(
            BatterySample(now - 10 * min, 100, BatterySample.SOURCE_SYSTEM, NC, -1),
            BatterySample(now - 9 * min, 97, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now, 97, BatterySample.SOURCE_MDR, NC, 0),
        )
        val all = before + after
        assertTrue(BatteryEstimator.segmentStart(all) >= before.size)
        assertEquals(97, BatteryEstimator.lastCharge(all)!!.to)
    }

    @Test
    fun `a charging flag at the same level still ends the segment`() {
        val before = drain(70, 4.0, 120, now - hour)
        val plug = BatterySample(now - 50 * min, before.last().p, BatterySample.SOURCE_MDR, NC, 1)
        val unplug = BatterySample(now, before.last().p + 20, BatterySample.SOURCE_MDR, NC, 0)
        val all = before + plug + unplug
        assertEquals(all.lastIndex, BatteryEstimator.segmentStart(all))
        assertTrue(BatteryEstimator.lastCharge(all)!!.flagged)
    }

    @Test
    fun `an offline gap is not counted as listening time`() {
        val seg = listOf(
            BatterySample(now - 5 * hour, 80, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now - 5 * hour + 10 * min, 79, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now - 10 * min, 79, BatterySample.SOURCE_MDR, NC, 0),
            BatterySample(now, 78, BatterySample.SOURCE_MDR, NC, 0),
        )
        val e = BatteryEstimator.exposure(seg, null)
        assertEquals(20.0 / 60, e.hours, 0.001)
        assertEquals(2, e.drop)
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
        assertTrue(series.charges.isNotEmpty())
        assertTrue(series.points.first().level > series.points.last().level)
    }

    @Test
    fun `the graph drops stack readings that overlap headset readings`() {
        val samples = listOf(
            BatterySample(now - 3 * hour, 80, BatterySample.SOURCE_MDR),
            BatterySample(now - 3 * hour + 5 * min, 70, BatterySample.SOURCE_SYSTEM), // overlaps: dropped
            BatterySample(now - 2 * hour + 10 * min, 60, BatterySample.SOURCE_SYSTEM), // alone: kept
            BatterySample(now, 58, BatterySample.SOURCE_MDR),
        )
        val shown = BatteryChartData.display(samples)
        assertEquals(listOf(80, 60, 58), shown.map { it.p })
    }
}
