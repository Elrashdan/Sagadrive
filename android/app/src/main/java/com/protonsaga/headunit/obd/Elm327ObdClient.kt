package com.protonsaga.headunit.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Bluetooth Classic SPP client for standard ELM327 OBD2 adapters.
 * Initializes with ATZ/ATE0/ATL0/ATS0/ATH0/ATSP0 and polls 010D, 010C, 0105, and ATRV.
 */
class Elm327ObdClient(
    private val scope: CoroutineScope
) {
    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private val _telemetry = MutableStateFlow(Obd2Telemetry(isConnected = false, isDemoMode = false))
    val telemetry: StateFlow<Obd2Telemetry> = _telemetry.asStateFlow()

    private var socket: BluetoothSocket? = null
    private var pollingJob: Job? = null

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, autoReconnect: Boolean = true) {
        disconnect()
        pollingJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    val btSocket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                    btSocket.connect()
                    socket = btSocket

                    val input = btSocket.inputStream
                    val output = btSocket.outputStream

                    initializeElm327(input, output)
                    _telemetry.value = _telemetry.value.copy(isConnected = true, isDemoMode = false)

                    while (isActive && btSocket.isConnected) {
                        val speed = parseSpeed(sendCommand(input, output, "010D")) ?: _telemetry.value.speedKmh
                        val rpm = parseRpm(sendCommand(input, output, "010C")) ?: _telemetry.value.rpm
                        val coolant = parseCoolant(sendCommand(input, output, "0105")) ?: _telemetry.value.coolantTempC
                        val throttle = parseThrottle(sendCommand(input, output, "0111")) ?: _telemetry.value.throttlePct
                        val voltage = parseVoltage(sendCommand(input, output, "ATRV")) ?: _telemetry.value.batteryVoltage
                        val (consumptionL100, fuelRateLph) = calculateFuelEfficiency(speed, throttle)

                        _telemetry.value = _telemetry.value.copy(
                            speedKmh = speed,
                            rpm = rpm,
                            coolantTempC = coolant,
                            batteryVoltage = voltage,
                            throttlePct = throttle,
                            fuelConsumptionLPer100Km = consumptionL100,
                            fuelRateLPerHour = fuelRateLph,
                            isConnected = true,
                            isDemoMode = false
                        )
                        delay(250L)
                    }
                } catch (_: IOException) {
                    closeSocket()
                    _telemetry.value = _telemetry.value.copy(isConnected = false)
                    if (!autoReconnect) break
                    delay(4000L)
                }
            }
        }
    }

    private suspend fun initializeElm327(input: InputStream, output: OutputStream) {
        val initCommands = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")
        for (cmd in initCommands) {
            sendCommand(input, output, cmd)
            delay(if (cmd == "ATZ") 800L else 120L)
        }
    }

    private suspend fun sendCommand(
        input: InputStream,
        output: OutputStream,
        command: String
    ): String = withContext(Dispatchers.IO) {
        output.write("$command\r".toByteArray())
        output.flush()
        val builder = StringBuilder()
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < 1200L) {
            if (input.available() > 0) {
                val ch = input.read().toChar()
                if (ch == '>') break
                builder.append(ch)
            } else {
                delay(15L)
            }
        }
        builder.toString().replace("\r", "").replace("\n", "").trim()
    }

    private fun parseSpeed(resp: String): Int? {
        val clean = resp.replace(" ", "")
        val idx = clean.indexOf("410D")
        if (idx == -1 || clean.length < idx + 6) return null
        return clean.substring(idx + 4, idx + 6).toIntOrNull(16)
    }

    private fun parseRpm(resp: String): Int? {
        val clean = resp.replace(" ", "")
        val idx = clean.indexOf("410C")
        if (idx == -1 || clean.length < idx + 8) return null
        val a = clean.substring(idx + 4, idx + 6).toIntOrNull(16) ?: return null
        val b = clean.substring(idx + 6, idx + 8).toIntOrNull(16) ?: return null
        return ((a * 256) + b) / 4
    }

    private fun parseCoolant(resp: String): Int? {
        val clean = resp.replace(" ", "")
        val idx = clean.indexOf("4105")
        if (idx == -1 || clean.length < idx + 6) return null
        val a = clean.substring(idx + 4, idx + 6).toIntOrNull(16) ?: return null
        return a - 40
    }

    private fun parseThrottle(resp: String): Int? {
        val clean = resp.replace(" ", "")
        val idx = clean.indexOf("4111")
        if (idx == -1 || clean.length < idx + 6) return null
        val a = clean.substring(idx + 4, idx + 6).toIntOrNull(16) ?: return null
        return (a * 100) / 255
    }

    private fun parseVoltage(resp: String): Float? {
        return Regex("""(\d+\.\d+)""").find(resp)?.groupValues?.get(1)?.toFloatOrNull()
    }

    fun disconnect() {
        pollingJob?.cancel()
        pollingJob = null
        closeSocket()
        _telemetry.value = _telemetry.value.copy(isConnected = false)
    }

    private fun closeSocket() {
        try {
            socket?.close()
        } catch (_: IOException) {
        } finally {
            socket = null
        }
    }
}
