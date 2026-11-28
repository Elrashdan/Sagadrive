package com.protonsaga.headunit.obd

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

data class Obd2Telemetry(
    val speedKmh: Int = 0,
    val rpm: Int = 820,
    val coolantTempC: Int = 90,
    val batteryVoltage: Float = 14.2f,
    val throttlePct: Int = 10,
    val fuelConsumptionLPer100Km: Float? = null,
    val fuelRateLPerHour: Float = 0.8f,
    val simulatedSpeedLimitKmh: Int = 80,
    val isConnected: Boolean = false,
    val isDemoMode: Boolean = false
)

fun calculateFuelEfficiency(speedKmh: Int, throttlePct: Int): Pair<Float?, Float> {
    val t = throttlePct.coerceIn(0, 100) / 100f
    val s = speedKmh.coerceAtLeast(0).toFloat()
    val lph = 0.75f + (t * 11.4f) + ((s / 140f) * t * 3.8f)
    val roundedLph = (lph * 10f).roundToInt() / 10f
    if (speedKmh < 3) return Pair(null, roundedLph)
    val l100 = ((lph / s) * 100f).coerceIn(3.2f, 22.0f)
    return Pair((l100 * 10f).roundToInt() / 10f, roundedLph)
}

/**
 * Toggleable Kotlin Coroutine OBD2 Mock Service for testing the Proton Saga 2025 dashboard gauges.
 * Cycles smoothly through realistic vehicle speed (0–115 km/h), RPM (800–4200+),
 * throttle position (PID 0111), current fuel consumption (L/100km), coolant temp (~90°C),
 * battery voltage (~14.2V), and road speed limits (80 / 100 km/h).
 */
class Obd2MockService(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private val _telemetry = MutableStateFlow(Obd2Telemetry(isDemoMode = true, isConnected = true))
    val telemetry: StateFlow<Obd2Telemetry> = _telemetry.asStateFlow()

    private val _demoEnabled = MutableStateFlow(true)
    val demoEnabled: StateFlow<Boolean> = _demoEnabled.asStateFlow()

    private var simulationJob: Job? = null

    fun setDemoMode(enabled: Boolean) {
        _demoEnabled.value = enabled
        if (enabled) {
            startSimulation()
        } else {
            stopSimulation()
        }
    }

    fun startSimulation() {
        if (simulationJob?.isActive == true) return
        _demoEnabled.value = true

        simulationJob = scope.launch {
            var elapsedSec = 0f
            val tickMs = 200L

            while (isActive && _demoEnabled.value) {
                val cyclePhase = (elapsedSec % 48f) / 48f
                val targetSpeed = when {
                    cyclePhase < 0.18f -> {
                        val p = cyclePhase / 0.18f
                        (12f + 62f * sin(p * PI / 2.0)).toFloat()
                    }
                    cyclePhase < 0.45f -> {
                        val p = (cyclePhase - 0.18f) / 0.27f
                        (74f + 41f * sin(p * PI / 2.0)).toFloat()
                    }
                    cyclePhase < 0.65f -> {
                        val p = (cyclePhase - 0.45f) / 0.20f
                        (115f - 27f * p + sin(elapsedSec * 1.4) * 2.0).toFloat()
                    }
                    cyclePhase < 0.86f -> {
                        val p = (cyclePhase - 0.65f) / 0.21f
                        88f - 56f * p
                    }
                    else -> {
                        val p = (cyclePhase - 0.86f) / 0.14f
                        (32f * (1f - p)).coerceAtLeast(0f)
                    }
                }.roundToInt().coerceIn(0, 115)

                val rpmRatio = when {
                    targetSpeed < 26 -> 74f
                    targetSpeed < 54 -> 49f
                    targetSpeed < 86 -> 36f
                    else -> 30f
                }
                val rpm = if (targetSpeed <= 1) {
                    820
                } else {
                    (800 + (targetSpeed * rpmRatio).roundToInt()).coerceIn(800, 4400)
                }

                val throttlePct = if (targetSpeed <= 1) 6 else ((targetSpeed / 120f) * 65f).roundToInt().coerceIn(12, 92)
                val (consumptionL100, fuelRateLph) = calculateFuelEfficiency(targetSpeed, throttlePct)

                val coolantTemp = (90 + (sin(elapsedSec * 0.15) * 2.0).roundToInt())
                    .coerceIn(87, 94)

                val batteryVoltage = (14.2f + (sin(elapsedSec * 0.4) * 0.12).toFloat())
                val roadLimit = if (cyclePhase in 0.30f..0.72f) 100 else 80

                _telemetry.value = Obd2Telemetry(
                    speedKmh = targetSpeed,
                    rpm = rpm,
                    coolantTempC = coolantTemp,
                    batteryVoltage = (batteryVoltage * 10f).roundToInt() / 10f,
                    throttlePct = throttlePct,
                    fuelConsumptionLPer100Km = consumptionL100,
                    fuelRateLPerHour = fuelRateLph,
                    simulatedSpeedLimitKmh = roadLimit,
                    isConnected = true,
                    isDemoMode = true
                )

                delay(tickMs)
                elapsedSec += tickMs / 1000f
            }
        }
    }

    fun stopSimulation() {
        simulationJob?.cancel()
        simulationJob = null
        _telemetry.value = _telemetry.value.copy(isDemoMode = false, isConnected = false)
    }

    fun release() {
        stopSimulation()
    }
}
