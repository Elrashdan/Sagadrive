package dev.drivebridge.app.telemetry

import dev.drivebridge.app.notifications.NotificationBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedKalmanFilterTest {

    @Test
    fun gnssUpdateConvergesAndComputesMph() {
        val filter = SpeedKalmanFilter()
        val s1 = filter.onGnssSample(gnssSpeedMps = 20f, accuracyMeters = 4f, nowMs = 1_000L)
        assertEquals(72f, s1.speedKmh, 0.5f)
        assertEquals(44.7f, s1.speedMph, 0.5f)
        assertFalse(s1.isDeadReckoning)

        val s2 = filter.onGnssSample(gnssSpeedMps = 22f, accuracyMeters = 5f, nowMs = 2_000L)
        assertTrue(s2.speedKmh > 72f && s2.speedKmh <= 79.5f)
    }

    @Test
    fun deadReckoningBridgesShortTunnelDropoutAndDecaysAfterTimeout() {
        val filter = SpeedKalmanFilter()
        filter.onGnssSample(gnssSpeedMps = 15f, accuracyMeters = 5f, nowMs = 1_000L)
        filter.onImuSample(ax = 0f, ay = 0f, az = 0f, gyroYawRadPerSec = 0f, nowMs = 1_100L)

        // 3 seconds without GNSS -> enters bounded dead-reckoning while holding speed smoothly.
        val dr = filter.onImuSample(ax = 0f, ay = 0.5f, az = 0f, gyroYawRadPerSec = 0f, nowMs = 4_000L)
        assertTrue(dr.isDeadReckoning)
        assertTrue(dr.speedKmh > 40f)

        // Beyond 6 seconds without GNSS -> decays gently instead of running away.
        var last = dr
        var t = 7_500L
        repeat(40) {
            last = filter.onImuSample(ax = 0f, ay = 0f, az = 0f, gyroYawRadPerSec = 0f, nowMs = t)
            t += 200L
        }
        assertTrue(last.speedKmh < 10f)
    }

    @Test
    fun sensitiveOtpFilterCatchesEnglishAndArabicCodesOnly() {
        assertTrue(NotificationBridge.isSensitiveOtpContent("Bank Alert", "Your OTP verification code is 482910"))
        assertTrue(NotificationBridge.isSensitiveOtpContent("رسالة بنكية", "رمز التحقق الخاص بك هو 654321"))
        assertFalse(NotificationBridge.isSensitiveOtpContent("Ahmed", "See you at the coffee shop at 7"))
        assertFalse(NotificationBridge.isSensitiveOtpContent("محمد", "أنا وصلت البيت الحمد لله"))
    }
}
