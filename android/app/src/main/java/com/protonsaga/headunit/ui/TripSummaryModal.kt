package com.protonsaga.headunit.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.max
import kotlin.math.roundToInt

data class TripSummaryStats(
    val distanceKm: Double = 0.0,
    val movingSeconds: Double = 0.0,
    val maxRpm: Int = 0,
    val maxSpeedKmh: Int = 0,
    val shouldShowModal: Boolean = false
) {
    val averageSpeedKmh: Int
        get() = if (movingSeconds > 0.5) ((distanceKm / (movingSeconds / 3600.0)).roundToInt()) else 0
}

/**
 * Tracks session distance, average speed, and peak RPM.
 * Automatically triggers [TripSummaryStats.shouldShowModal] when speed stays at 0 km/h
 * continuously for more than 5 minutes (300,000 ms) after movement occurred.
 */
class TripSessionTracker(
    private val stationaryThresholdMs: Long = 5 * 60 * 1000L
) {
    private val _stats = MutableStateFlow(TripSummaryStats())
    val stats: StateFlow<TripSummaryStats> = _stats.asStateFlow()

    private var lastSampleTimeMs: Long? = null
    private var stationaryStartMs: Long? = null
    private var triggeredForCurrentStop: Boolean = false

    fun onTelemetryTick(speedKmh: Int, rpm: Int, nowMs: Long = System.currentTimeMillis()) {
        val prevMs = lastSampleTimeMs
        lastSampleTimeMs = nowMs
        val deltaSec = if (prevMs != null) ((nowMs - prevMs).coerceIn(0L, 5000L)) / 1000.0 else 0.0

        val current = _stats.value
        val nextMaxRpm = max(current.maxRpm, rpm)
        val nextMaxSpeed = max(current.maxSpeedKmh, speedKmh)

        if (speedKmh > 0) {
            stationaryStartMs = null
            triggeredForCurrentStop = false
            val deltaKm = speedKmh * (deltaSec / 3600.0)
            _stats.value = current.copy(
                distanceKm = current.distanceKm + deltaKm,
                movingSeconds = current.movingSeconds + deltaSec,
                maxRpm = nextMaxRpm,
                maxSpeedKmh = nextMaxSpeed
            )
        } else {
            val stopStart = stationaryStartMs ?: nowMs.also { stationaryStartMs = it }
            val stationaryElapsed = nowMs - stopStart
            val hasDriven = current.distanceKm >= 0.05 || current.movingSeconds >= 3.0
            val shouldTrigger = hasDriven && !triggeredForCurrentStop && stationaryElapsed >= stationaryThresholdMs

            if (shouldTrigger) {
                triggeredForCurrentStop = true
            }
            _stats.value = current.copy(
                maxRpm = nextMaxRpm,
                shouldShowModal = current.shouldShowModal || shouldTrigger
            )
        }
    }

    fun dismissModal() {
        _stats.value = _stats.value.copy(shouldShowModal = false)
    }

    fun resetSession() {
        lastSampleTimeMs = null
        stationaryStartMs = null
        triggeredForCurrentStop = false
        _stats.value = TripSummaryStats()
    }
}

@Composable
fun TripSummaryModal(
    stats: TripSummaryStats,
    isArabic: Boolean,
    onResetTrip: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = if (isArabic) "ملخص الرحلة الحالية" else "Trip Summary",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TripMetricCard(
                        label = if (isArabic) "المسافة المقطوعة" else "Distance Covered",
                        value = String.format("%.2f %s", stats.distanceKm, if (isArabic) "كم" else "km"),
                        modifier = Modifier.weight(1f)
                    )
                    TripMetricCard(
                        label = if (isArabic) "متوسط السرعة" else "Average Speed",
                        value = "${stats.averageSpeedKmh} ${if (isArabic) "كم/س" else "km/h"}",
                        modifier = Modifier.weight(1f)
                    )
                    TripMetricCard(
                        label = if (isArabic) "أقصى RPM" else "Max RPM",
                        value = "${stats.maxRpm} RPM",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onResetTrip,
                        modifier = Modifier
                            .height(56.dp)
                            .padding(end = 8.dp)
                    ) {
                        Text(if (isArabic) "بدء رحلة جديدة" else "New Trip", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.height(56.dp)
                    ) {
                        Text(if (isArabic) "متابعة القيادة" else "Continue", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TripMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = value, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}
