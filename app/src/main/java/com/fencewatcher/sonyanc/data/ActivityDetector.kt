package com.fencewatcher.sonyanc.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * On-device activity classification (still / walk / run / vehicle) from the
 * accelerometer and step detector. No Play Services, no location, no network.
 *
 * Power: the step detector is a low-power hardware sensor and stays on with
 * batching. The accelerometer is duty-cycled: a [BURST_MS] sample every
 * [CYCLE_MS], rather than continuously at game rate as before. A class must
 * win two cycles in a row before it is emitted (~30 s), and VEHICLE stays
 * best-effort: a bus and a bumpy walk can look alike to one accelerometer.
 */
class ActivityDetector(
    context: Context,
    private val onActivity: (Activity) -> Unit,
) {
    enum class Activity { STILL, WALK, RUN, VEHICLE }

    private val sensors = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accel: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val stepSensor: Sensor? = sensors.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val thread = HandlerThread("activity").apply { start() }
    private val handler = Handler(thread.looper)

    // Running moments of |a| for the current burst (Welford).
    private var n = 0
    private var mean = 0.0
    private var m2 = 0.0
    private val stepTimes = ArrayDeque<Long>()

    private var running = false
    private var sampling = false
    private var emitted: Activity? = null
    private var candidate: Activity? = null
    private var candidateCount = 0

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            if (e.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                if (!sampling) return
                val v = sqrt((e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]).toDouble())
                n++
                val d = v - mean
                mean += d / n
                m2 += d * (v - mean)
            } else {
                stepTimes.addLast(e.timestamp / 1_000_000L) // elapsed-realtime ms; correct even when batched
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val beginBurst: Runnable = Runnable {
        if (!running) return@Runnable
        n = 0; mean = 0.0; m2 = 0.0
        sampling = true
        sensors.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI, handler)
        handler.postDelayed(endBurst, BURST_MS)
    }

    private val endBurst: Runnable = Runnable {
        if (!running) return@Runnable
        sampling = false
        sensors.unregisterListener(listener, accel)
        evaluate()
        handler.postDelayed(beginBurst, CYCLE_MS - BURST_MS)
    }

    fun start() {
        if (running || accel == null) return
        running = true
        stepSensor?.let { sensors.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL, 10_000_000, handler) }
        handler.postDelayed(beginBurst, 1_000)
    }

    fun stop() {
        if (!running) return
        running = false
        handler.removeCallbacksAndMessages(null)
        sensors.unregisterListener(listener)
        stepTimes.clear()
        candidate = null
        candidateCount = 0
        emitted = null
    }

    fun release() {
        stop()
        thread.quitSafely()
    }

    private fun evaluate() {
        val now = SystemClock.elapsedRealtime()
        while (stepTimes.isNotEmpty() && stepTimes.first() < now - CYCLE_MS) stepTimes.removeFirst()
        if (n < 20) return
        val deviation = sqrt(m2 / n)
        val cadence = stepTimes.size * 60_000.0 / CYCLE_MS
        val observed = when {
            cadence >= RUN_CADENCE -> Activity.RUN
            cadence >= WALK_CADENCE -> Activity.WALK
            deviation < STILL_DEVIATION -> Activity.STILL
            deviation > MOTION_DEVIATION -> Activity.VEHICLE
            else -> emitted ?: Activity.STILL // in between: keep the class, do not flap
        }
        if (observed == candidate) candidateCount++ else { candidate = observed; candidateCount = 1 }
        if (candidateCount >= 2 && observed != emitted) {
            emitted = observed
            onActivity(observed)
        }
    }

    private companion object {
        const val CYCLE_MS = 15_000L
        const val BURST_MS = 5_000L
        const val RUN_CADENCE = 110.0
        const val WALK_CADENCE = 30.0
        const val STILL_DEVIATION = 0.25
        const val MOTION_DEVIATION = 0.60
    }
}
