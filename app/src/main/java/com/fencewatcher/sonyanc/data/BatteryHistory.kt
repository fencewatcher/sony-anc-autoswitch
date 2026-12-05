package com.fencewatcher.sonyanc.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent battery samples per device, and the time-to-empty estimator
 * built on top of them.
 *
 * Samples come from two sources: the MDR poll (precise, but only while the
 * RFCOMM link is up) and the Android Bluetooth stack, which receives battery
 * over the standard profiles whenever the headphones are connected at all —
 * including when the MDR link is down or the service is stopped.
 *
 * The estimator itself lives in [BatteryEstimator]: it only trusts the
 * discharge since the last charge (or a corroborated rise), context-matches
 * the current noise mode, blends a young segment with the previous one, and
 * carries a fitted range. This file only stores samples and formats the
 * result.
 */
object BatteryHistory {

    const val SOURCE_MDR = 0
    const val SOURCE_SYSTEM = 1

    private const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
    private const val MAX_SAMPLES_PER_DEVICE = 3000

    /** Identical level inside this window adds no information. */
    private const val DEDUPE_WINDOW_MS = 10L * 60 * 1000

    /** A same-source drop this steep inside [IMPLAUSIBLE_WINDOW_MS] is a
     *  misread, not a discharge: at any real drain rate the level cannot fall
     *  ten points in five minutes. Keeping such a sample poisons both the
     *  segment and the slope. */
    private const val IMPLAUSIBLE_DROP = 10
    private const val IMPLAUSIBLE_WINDOW_MS = 5L * 60 * 1000

    /** A silent stretch this long inside a segment means the headphones were
     *  away; a slope across it underestimates the drain. */
    private const val MAX_GAP_MS = 2L * 60 * 60 * 1000

    /** A same-source rise this large is charging, not a noisy reading. */
    private const val CHARGE_MIN_JUMP = 2

    data class Sample(
        val t: Long,
        val p: Int,
        val source: Int,
        val ctx: Int = 0,
        /** 0 not charging, 1 charging, 2 unknown, 3 charged, -1 no report. */
        val charging: Int = -1,
    )

    data class Estimate(
        val minutes: Int,
        val reliable: Boolean,
        val perHour: Double = 0.0,
        val observedMinutes: Int = 0,
        val lowMinutes: Int = minutes,
        val highMinutes: Int = minutes,
    )

    /** Measured drain for one noise-control mode, over the sampled window. */
    data class DrainStat(val mode: Int, val perHour: Double, val observedMs: Long)

    private val lock = Any()
    private val byDevice = LinkedHashMap<String, MutableList<Sample>>()
    private var loaded = false

    fun record(
        context: Context,
        address: String,
        percent: Int,
        source: Int,
        ctx: Int = 0,
        charging: Int = -1,
    ) {
        if (percent !in 1..100 || address.isBlank()) return
        synchronized(lock) {
            loadLocked(context)
            val list = byDevice.getOrPut(address) { mutableListOf() }
            val now = System.currentTimeMillis()
            if (list.isNotEmpty()) {
                val last = list.last()
                if (last.p == percent && last.source == source &&
                    now - last.t < DEDUPE_WINDOW_MS
                ) return
                if (last.source == source && last.p - percent > IMPLAUSIBLE_DROP &&
                    now - last.t < IMPLAUSIBLE_WINDOW_MS
                ) return
            }
            list.add(Sample(now, percent, source, ctx, charging))
            while (list.isNotEmpty() && now - list.first().t > MAX_AGE_MS) list.removeAt(0)
            while (list.size > MAX_SAMPLES_PER_DEVICE) list.removeAt(0)
            saveLocked(context)
        }
    }

    /**
     * Time-to-empty in minutes for [address], or null when it cannot be
     * provided.
     *
     * [currentContext] is the compact context marker the headphones are in
     * right now (see the service). When set, the drain rate is computed from
     * samples taken under the same context — playing-with-NC drains roughly
     * twice as fast as idle-with-ambient, so this is the biggest accuracy
     * lever — falling back to the blended segment rate when the matching set
     * is too thin. The *level* is always the freshest reading overall.
     */
    fun estimate(address: String, currentContext: Int = -1): Estimate? {
        synchronized(lock) {
            val list = byDevice[address] ?: return null
            val now = System.currentTimeMillis()
            val r = BatteryEstimator.estimate(list, now, currentContext) ?: return null
            return Estimate(
                minutes = r.minutes,
                reliable = r.reliable,
                perHour = r.perHour,
                observedMinutes = r.observedMinutes,
                lowMinutes = r.lowMinutes,
                highMinutes = r.highMinutes,
            )
        }
    }

    /**
     * Indices where a discharge segment ends: a rise that is evidence of
     * charging. Two rules stop ordinary sampling from faking one:
     *  - both samples must come from the same source. The stack reports ~10%
     *    steps while MDR reports 1%, so a switch between them produces jumps in
     *    both directions that say nothing about the battery — this is what made
     *    the estimate reset every time the service restarted or the link
     *    reconnected with a coarse reading above the last MDR one.
     *  - a single-point rise needs corroboration: the next reading must hold
     *    the gain. A lone +1 that falls straight back is read noise, and
     *    splitting there would throw away hours of good slope.
     */
    private fun chargeEvents(list: List<Sample>): List<Int> {
        val out = mutableListOf<Int>()
        for (i in 1 until list.size) {
            val prev = list[i - 1]
            val cur = list[i]
            if (cur.p <= prev.p || cur.source != prev.source) continue
            val corroborated = i + 1 < list.size &&
                list[i + 1].source == cur.source && list[i + 1].p >= cur.p
            if (cur.p - prev.p >= CHARGE_MIN_JUMP || corroborated) out.add(i)
        }
        return out
    }

    fun format(e: Estimate): String {
        if (e.minutes >= 72 * 60) return "≈ 72h+"
        val h = e.minutes / 60
        val m = e.minutes % 60
        return if (e.reliable) {
            if (h > 0) "≈ ${h}h ${m}m" else "≈ ${m}m"
        } else {
            "≈ ${kotlin.math.ceil(e.minutes / 60.0).toInt().coerceAtLeast(1)}h"
        }
    }

    // ---- History access for the graph screen ----

    /** Load persisted history before an estimate that may run before any record. */
    fun ensureLoaded(context: Context) {
        synchronized(lock) { loadLocked(context) }
    }

    /** A copy of the samples for [address], oldest first. */
    fun historyFor(context: Context, address: String, since: Long = 0L): List<Sample> =
        synchronized(lock) {
            loadLocked(context)
            byDevice[address]?.filter { it.t >= since } ?: emptyList()
        }

    /**
     * Drain per noise-control mode, measured within discharge segments only.
     *
     * Charging stretches and long silent gaps are excluded for the same reason
     * the estimator excludes them: a slope taken across a charge or across an
     * absence describes nothing. This is the number behind the estimate, shown
     * so it can be argued with.
     */
    fun drainByMode(context: Context, address: String, since: Long): List<DrainStat> = synchronized(lock) {
        loadLocked(context)
        val list = (byDevice[address] ?: return emptyList()).filter { it.t >= since }
        if (list.size < 4) return emptyList()
        val events = chargeEvents(list)
        val bounds = events.toMutableList().also { it.add(list.size) }
        val drop = mutableMapOf<Int, Int>()
        val span = mutableMapOf<Int, Long>()
        var from = 0
        for (end in bounds) {
            // Walk one discharge segment [from, end).
            for (i in from + 1 until end) {
                val prev = list[i - 1]
                val cur = list[i]
                val dt = cur.t - prev.t
                if (dt <= 0 || dt > MAX_GAP_MS) continue
                if (prev.charging == 1 || cur.charging == 1) continue
                val mode = (prev.ctx shr 2) and 3
                if (mode == 0 || mode != ((cur.ctx shr 2) and 3)) continue
                val fall = prev.p - cur.p
                if (fall <= 0) continue
                drop[mode] = (drop[mode] ?: 0) + fall
                span[mode] = (span[mode] ?: 0L) + dt
            }
            from = end + 1
        }
        drop.mapNotNull { (mode, d) ->
            val ms = span[mode] ?: return@mapNotNull null
            if (ms < 20L * 60 * 1000) return@mapNotNull null
            DrainStat(mode, d.toDouble() / (ms / 3_600_000.0), ms)
        }.sortedBy { it.mode }
    }

    /** Mode bits (0 unknown, 1 NC, 2 ambient, 3 off) → label. */
    fun modeLabel(mode: Int): String = when (mode) {
        1 -> "Noise cancelling"
        2 -> "Ambient"
        3 -> "Off"
        else -> "Unknown"
    }

    private fun storeFile(context: Context) = File(context.filesDir, "battery_history.json")

    private fun loadLocked(context: Context) {
        if (loaded) return
        loaded = true
        try {
            val f = storeFile(context)
            if (!f.exists()) return
            val obj = JSONObject(f.readText())
            for (key in obj.keys()) {
                val arr = obj.optJSONArray(key) ?: continue
                val list = mutableListOf<Sample>()
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    list.add(Sample(
                        s.optLong("t"),
                        s.optInt("p"),
                        s.optInt("s", SOURCE_MDR),
                        s.optInt("c", 0),
                        s.optInt("ch", -1),
                    ))
                }
                byDevice[key] = list
            }
        } catch (_: Exception) {
            // A broken history file costs the estimate, not the app.
        }
    }

    private fun saveLocked(context: Context) {
        try {
            val obj = JSONObject()
            for ((key, list) in byDevice) {
                val arr = JSONArray()
                for (s in list) {
                    arr.put(
                        JSONObject()
                            .put("t", s.t)
                            .put("p", s.p)
                            .put("s", s.source)
                            .put("c", s.ctx)
                            .put("ch", s.charging),
                    )
                }
                obj.put(key, arr)
            }
            val f = storeFile(context)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(obj.toString())
            if (!tmp.renameTo(f)) {
                f.writeText(obj.toString())
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }
}
