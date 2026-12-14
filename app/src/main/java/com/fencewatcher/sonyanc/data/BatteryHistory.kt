package com.fencewatcher.sonyanc.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * Persistent battery samples per device.
 *
 * Samples are appended to a small CSV (`address,t,p,source,ctx,charging`), one
 * line per sample. The old store re-serialised up to 3000 samples as JSON on
 * every reading; this one writes ~30 bytes. The file is compacted only when
 * old samples have actually aged out. A v3 `battery_history.json` is imported
 * once on first load.
 */
class BatteryHistory(context: Context) {

    /** Measured drain for one noise-control mode, over the sampled window. */
    data class DrainStat(val mode: Int, val perHour: Double, val observedMs: Long)

    private val dir = context.filesDir
    private val csv = File(dir, "battery_history.csv")
    private val legacy = File(dir, "battery_history.json")
    private val lock = Any()
    private val byDevice = LinkedHashMap<String, MutableList<BatterySample>>()
    private var loaded = false

    fun record(address: String, percent: Int, source: Int, ctx: Int = 0, charging: Int = -1, at: Long = System.currentTimeMillis()) {
        if (percent !in 1..100 || address.isBlank()) return
        synchronized(lock) {
            load()
            val list = byDevice.getOrPut(address) { mutableListOf() }
            val now = at
            list.lastOrNull()?.let { last ->
                if (last.p == percent && last.source == source && now - last.t < DEDUPE_MS) return
                // A drop this steep this fast is a misread, not a discharge.
                if (last.source == source && last.p - percent > IMPLAUSIBLE_DROP && now - last.t < IMPLAUSIBLE_MS) return
            }
            val sample = BatterySample(now, percent, source, ctx, charging)
            list += sample
            val aged = list.first().t < now - MAX_AGE_MS || list.size > MAX_SAMPLES
            if (aged) {
                list.removeAll { it.t < now - MAX_AGE_MS }
                while (list.size > MAX_SAMPLES) list.removeAt(0)
                rewrite()
            } else {
                runCatching { csv.appendText(line(address, sample)) }
            }
        }
    }

    fun estimate(address: String, context: Int = -1): BatteryEstimator.Result? = synchronized(lock) {
        load()
        val list = byDevice[address] ?: return null
        BatteryEstimator.estimate(list, System.currentTimeMillis(), context)
    }

    /** A copy of the samples for [address], oldest first. */
    fun samples(address: String, since: Long = 0L): List<BatterySample> = synchronized(lock) {
        load()
        byDevice[address]?.filter { it.t >= since } ?: emptyList()
    }

    /**
     * Drain per noise-control mode, measured within discharge segments only.
     * Charging stretches and long silent gaps are excluded: a slope across a
     * charge or an absence describes nothing.
     */
    fun drainByMode(address: String, since: Long): List<DrainStat> {
        val list = samples(address, since)
        if (list.size < 4) return emptyList()
        val bounds = chargeEvents(list).toMutableList().also { it.add(list.size) }
        val drop = HashMap<Int, Int>()
        val span = HashMap<Int, Long>()
        var from = 0
        for (end in bounds) {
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
        return drop.mapNotNull { (mode, d) ->
            val ms = span[mode] ?: return@mapNotNull null
            if (ms < 20L * 60 * 1000) null else DrainStat(mode, d / (ms / 3_600_000.0), ms)
        }.sortedBy { it.mode }
    }

    /**
     * Indices where a discharge segment ends: a rise that is evidence of
     * charging. Both samples must share a source (the stack reports ~10% steps
     * while MDR reports 1%, so mixing them fakes jumps), and a single-point
     * rise needs the next reading to hold it.
     */
    private fun chargeEvents(list: List<BatterySample>): List<Int> {
        val out = ArrayList<Int>()
        for (i in 1 until list.size) {
            val prev = list[i - 1]
            val cur = list[i]
            if (cur.p <= prev.p || cur.source != prev.source) continue
            val corroborated = list.getOrNull(i + 1)?.let { it.source == cur.source && it.p >= cur.p } == true
            if (cur.p - prev.p >= CHARGE_MIN_JUMP || corroborated) out += i
        }
        return out
    }

    // ---- Storage ----

    private fun line(address: String, s: BatterySample) = "$address,${s.t},${s.p},${s.source},${s.ctx},${s.charging}\n"

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            if (csv.exists()) {
                csv.forEachLine { l ->
                    val f = l.split(',')
                    if (f.size == 6) {
                        val s = BatterySample(f[1].toLong(), f[2].toInt(), f[3].toInt(), f[4].toInt(), f[5].toInt())
                        byDevice.getOrPut(f[0]) { mutableListOf() } += s
                    }
                }
            } else if (legacy.exists()) {
                val obj = JSONObject(legacy.readText())
                for (key in obj.keys()) {
                    val arr = obj.optJSONArray(key) ?: continue
                    val list = byDevice.getOrPut(key) { mutableListOf() }
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        list += BatterySample(s.optLong("t"), s.optInt("p"), s.optInt("s", 0), s.optInt("c", 0), s.optInt("ch", -1))
                    }
                }
                rewrite()
                legacy.renameTo(File(dir, "battery_history.json.migrated"))
            }
        }
        // Age out on load too, so a long-idle install starts clean.
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        var pruned = false
        for (l in byDevice.values) pruned = l.removeAll { it.t < cutoff } || pruned
        if (pruned) rewrite()
    }

    private fun rewrite() {
        runCatching {
            val tmp = File(dir, "battery_history.csv.tmp")
            tmp.bufferedWriter().use { w ->
                for ((address, list) in byDevice) for (s in list) w.write(line(address, s))
            }
            if (!tmp.renameTo(csv)) { csv.delete(); tmp.renameTo(csv) }
        }
    }

    companion object {
        private const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
        private const val MAX_SAMPLES = 3000
        private const val DEDUPE_MS = 10L * 60 * 1000
        private const val IMPLAUSIBLE_DROP = 10
        private const val IMPLAUSIBLE_MS = 5L * 60 * 1000
        private const val MAX_GAP_MS = 2L * 60 * 60 * 1000
        private const val CHARGE_MIN_JUMP = 2

        fun format(r: BatteryEstimator.Result): String {
            if (r.minutes >= 72 * 60) return "72h+"
            val h = r.minutes / 60
            val m = r.minutes % 60
            return if (r.reliable) {
                if (h > 0) "${h}h ${m}m" else "${m}m"
            } else {
                "~${kotlin.math.ceil(r.minutes / 60.0).toInt().coerceAtLeast(1)}h"
            }
        }

        /** Mode bits (0 unknown, 1 NC, 2 ambient, 3 off) → label. */
        fun modeLabel(mode: Int) = when (mode) {
            1 -> "Noise cancelling"
            2 -> "Ambient"
            3 -> "Off"
            else -> "Unknown"
        }
    }
}
