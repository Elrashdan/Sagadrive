package dev.drivebridge.app.telemetry

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Snapshot produced by [SpeedKalmanFilter] combining GNSS velocity with IMU sensors.
 */
data class SpeedFusionSnapshot(
    val speedKmh: Float = 0f,
    val speedMph: Float = 0f,
    val longitudinalAccelMps2: Float = 0f,
    val gForce: Float = 0f,
    val yawRateDegPerSec: Float = 0f,
    val isDeadReckoning: Boolean = false,
)

/**
 * Lightweight 1D Kalman + complementary filter fusing high-accuracy GNSS speed with
 * [android.hardware.Sensor.TYPE_LINEAR_ACCELERATION] and [android.hardware.Sensor.TYPE_GYROSCOPE].
 *
 * - Delivers smooth, low-latency speedometer readings and live G-force dynamics.
 * - Bridges brief GNSS dropouts (tunnels/overpasses) via bounded dead-reckoning for up to 6 seconds.
 */
class SpeedKalmanFilter {

    private var speedMps: Double = 0.0
    private var variance: Double = 4.0
    private var lastSensorMs: Long = 0L
    private var lastGnssMs: Long = 0L
    private var smoothedAccelMps2: Float = 0f
    private var smoothedGForce: Float = 0f
    private var smoothedYawDegPerSec: Float = 0f
    private var deadReckoning: Boolean = false

    @Synchronized
    fun reset() {
        speedMps = 0.0
        variance = 4.0
        lastSensorMs = 0L
        lastGnssMs = 0L
        smoothedAccelMps2 = 0f
        smoothedGForce = 0f
        smoothedYawDegPerSec = 0f
        deadReckoning = false
    }

    /**
     * Prediction step driven by hardware IMU linear acceleration (m/s^2) and gyroscope yaw rate (rad/s).
     */
    @Synchronized
    fun onImuSample(
        ax: Float,
        ay: Float,
        az: Float,
        gyroYawRadPerSec: Float,
        nowMs: Long,
    ): SpeedFusionSnapshot {
        val rawMag = sqrt((ax * ax + ay * ay + az * az).toDouble()).toFloat()
        val gVal = (rawMag / GRAVITY_MPS2).coerceIn(0f, 3.5f)
        smoothedGForce = smoothedGForce * 0.78f + gVal * 0.22f

        // Dominant horizontal acceleration axis (handles portrait or landscape phone mounting).
        val horizontalAccel = if (abs(ay) >= abs(ax)) ay else ax
        val deadbandedAccel = if (abs(horizontalAccel) < ACCEL_DEADBAND_MPS2) 0f else horizontalAccel
        smoothedAccelMps2 = smoothedAccelMps2 * 0.75f + deadbandedAccel * 0.25f

        val yawDeg = Math.toDegrees(gyroYawRadPerSec.toDouble()).toFloat()
        smoothedYawDegPerSec = smoothedYawDegPerSec * 0.75f + yawDeg * 0.25f

        if (lastSensorMs > 0L) {
            val dt = ((nowMs - lastSensorMs) / 1000.0).coerceIn(0.0, 0.25)
            if (dt > 0.0) {
                val gnssAgeMs = if (lastGnssMs > 0L) nowMs - lastGnssMs else Long.MAX_VALUE
                val inGnssDropout = lastGnssMs > 0L && gnssAgeMs > GNSS_DROPOUT_THRESHOLD_MS

                if (inGnssDropout && gnssAgeMs <= MAX_DEAD_RECKONING_MS) {
                    deadReckoning = true
                    // Bounded dead-reckoning with gentle damping so speed stays plausible in tunnels.
                    val deltaV = smoothedAccelMps2.toDouble() * dt * 0.45
                    speedMps = ((speedMps + deltaV) * 0.996).coerceIn(0.0, MAX_SPEED_MPS)
                    variance = (variance + PROCESS_NOISE_DROPOUT * dt).coerceAtMost(25.0)
                } else if (inGnssDropout && gnssAgeMs > MAX_DEAD_RECKONING_MS) {
                    deadReckoning = true
                    // Beyond 6s without GNSS lock, decay smoothly to avoid phantom speed.
                    speedMps = (speedMps * 0.92).let { if (it < 0.25) 0.0 else it }
                    variance = (variance + PROCESS_NOISE_DROPOUT * dt).coerceAtMost(36.0)
                } else if (lastGnssMs > 0L) {
                    deadReckoning = false
                    // Between 1 Hz GNSS fixes, predict gentle acceleration trends only while moving.
                    if (speedMps > 0.6 || abs(smoothedAccelMps2) > 0.55f) {
                        val deltaV = smoothedAccelMps2.toDouble() * dt * 0.30
                        speedMps = (speedMps + deltaV).coerceIn(0.0, MAX_SPEED_MPS)
                    }
                    variance = (variance + PROCESS_NOISE_NORMAL * dt).coerceAtMost(16.0)
                }
            }
        }
        lastSensorMs = nowMs
        return snapshotLocked()
    }

    /**
     * Measurement update driven by GNSS [android.location.Location].
     */
    @Synchronized
    fun onGnssSample(
        gnssSpeedMps: Float,
        accuracyMeters: Float,
        nowMs: Long,
    ): SpeedFusionSnapshot {
        val measured = gnssSpeedMps.coerceIn(0f, MAX_SPEED_MPS.toFloat()).toDouble()
        val acc = accuracyMeters.coerceIn(1f, 60f).toDouble()

        // Higher measurement confidence when GNSS accuracy is tight (< 10 m).
        val measurementNoise = (0.18 + (acc / 18.0) * (acc / 18.0)).coerceIn(0.18, 9.0)

        if (lastGnssMs == 0L || (nowMs - lastGnssMs) > MAX_DEAD_RECKONING_MS) {
            speedMps = measured
            variance = measurementNoise
        } else {
            val gain = variance / (variance + measurementNoise)
            speedMps = (speedMps + gain * (measured - speedMps)).coerceIn(0.0, MAX_SPEED_MPS)
            variance = ((1.0 - gain) * variance).coerceAtLeast(0.05)
        }

        // Clamp stationary jitter cleanly to zero.
        if (measured < STATIONARY_THRESHOLD_MPS && speedMps < STATIONARY_THRESHOLD_MPS) {
            speedMps = 0.0
        }

        lastGnssMs = nowMs
        deadReckoning = false
        return snapshotLocked()
    }

    @Synchronized
    fun currentSnapshot(): SpeedFusionSnapshot = snapshotLocked()

    private fun snapshotLocked(): SpeedFusionSnapshot {
        val kmh = (speedMps * 3.6).toFloat().coerceAtLeast(0f)
        val mph = kmh * 0.621371f
        return SpeedFusionSnapshot(
            speedKmh = kmh,
            speedMph = mph,
            longitudinalAccelMps2 = smoothedAccelMps2,
            gForce = smoothedGForce,
            yawRateDegPerSec = smoothedYawDegPerSec,
            isDeadReckoning = deadReckoning,
        )
    }

    companion object {
        private const val GRAVITY_MPS2 = 9.80665f
        private const val ACCEL_DEADBAND_MPS2 = 0.22f
        private const val STATIONARY_THRESHOLD_MPS = 0.35
        private const val MAX_SPEED_MPS = 85.0 // 306 km/h safety ceiling
        private const val PROCESS_NOISE_NORMAL = 0.55
        private const val PROCESS_NOISE_DROPOUT = 1.8
        private const val GNSS_DROPOUT_THRESHOLD_MS = 2_500L
        private const val MAX_DEAD_RECKONING_MS = 6_000L
    }
}
