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
                // A change in charging state is news even at the same level: it starts or ends a segment.
                if (last.p == percent && last.source == source && last.charging == charging && now - last.t < DEDUPE_MS) return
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
     * Charging stretches and silences (headset off or out of range) are
     * excluded: a slope across a charge or an absence describes nothing.
     */
    fun drainByMode(address: String, since: Long): List<DrainStat> {
        val list = samples(address, since)
        if (list.size < 2) return emptyList()
        val bounds = BatteryEstimator.chargeBoundaries(list) + list.size
        val drop = HashMap<Int, Int>()
        val hours = HashMap<Int, Double>()
        var from = 0
        for (end in bounds) {
            if (end - from >= 2) {
                val segment = list.subList(from, end)
                for (mode in 1..3) {
                    val e = BatteryEstimator.exposure(segment, mode)
                    if (e.hours <= 0.0) continue
                    drop[mode] = (drop[mode] ?: 0) + e.drop
                    hours[mode] = (hours[mode] ?: 0.0) + e.hours
                }
            }
            from = end
        }
        return hours.mapNotNull { (mode, h) ->
            val d = drop[mode] ?: 0
            // Under 30 min or no full percent yet is not a measurement.
            if (h < 0.5 || d < 1) null else DrainStat(mode, d / h, (h * 3_600_000).toLong())
        }.sortedBy { it.mode }
    }

    /** The newest charge the history shows for [address], flagged by the headset or inferred from a rise. */
    fun lastCharge(address: String): BatteryEstimator.Charge? =
        BatteryEstimator.lastCharge(samples(address))

    /** Forgets every stored reading for [address], or for every device when null. */
    fun clear(address: String? = null) {
        synchronized(lock) {
            load()
            if (address == null) byDevice.clear() else byDevice.remove(address)
            rewrite()
        }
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

        fun format(r: BatteryEstimator.Result): String {
            if (r.minutes >= 72 * 60) return "72h+"
            val h = r.minutes / 60
            val m = r.minutes % 60
            return when {
                r.reliable -> if (h > 0) "${h}h ${m}m" else "${m}m"
                r.minutes < 60 -> "~${(r.minutes / 5 * 5).coerceAtLeast(5)}m"
                r.minutes < 10 * 60 -> "~${"%.1f".format(r.minutes / 60.0).removeSuffix(".0")}h".replace(',', '.')
                else -> "~${kotlin.math.round(r.minutes / 60.0).toInt()}h"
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
