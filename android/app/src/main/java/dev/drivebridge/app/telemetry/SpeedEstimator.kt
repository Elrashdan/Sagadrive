package dev.drivebridge.app.telemetry

import kotlin.math.pow

/**
 * Live speed from GNSS Doppler speed (accurate to well under 1 km/h on its own). Fixes arrive about
 * once a second, so the current acceleration carries the reading forward to "now" between them;
 * without that the dial ran 5-10 km/h behind while speeding up.
 */
class SpeedEstimator {
    private var speed = 0.0 // m/s at the last fix
    private var accel = 0.0 // m/s²
    private var fixMs = 0L

    @Synchronized
    fun reset() {
        speed = 0.0
        accel = 0.0
        fixMs = 0L
    }

    @Synchronized
    fun onFix(speedMps: Float, nowMs: Long) {
        val measured = speedMps.toDouble().coerceIn(0.0, MAX_MPS)
        val dt = (nowMs - fixMs) / 1000.0
        accel = if (fixMs == 0L || dt !in 0.15..2.5) 0.0
        else (0.4 * accel + 0.6 * (measured - speed) / dt).coerceIn(-6.0, 4.0)
        if (measured < STATIONARY_MPS) accel = 0.0
        speed = if (measured < STATIONARY_MPS) 0.0 else measured
        fixMs = nowMs
    }

    @Synchronized
    fun kmhAt(nowMs: Long): Float {
        if (fixMs == 0L) return 0f
        val age = (nowMs - fixMs).coerceAtLeast(0L)
        val mps = if (age <= HOLD_MS) speed + accel * age.coerceAtMost(PREDICT_MS) / 1000.0
        else speed * 0.6.pow((age - HOLD_MS) / 1000.0) // long tunnel: fade out instead of a frozen number
        return (mps * 3.6).coerceIn(0.0, MAX_MPS * 3.6).toFloat()
    }

    /** True while the number is carried through a GNSS gap (tunnel, overpass). */
    @Synchronized
    fun isDeadReckoning(nowMs: Long): Boolean = fixMs != 0L && nowMs - fixMs > GAP_MS

    private companion object {
        const val STATIONARY_MPS = 0.5
        const val MAX_MPS = 85.0
        const val PREDICT_MS = 1_000L
        const val GAP_MS = 2_500L
        const val HOLD_MS = 6_000L
    }
}
