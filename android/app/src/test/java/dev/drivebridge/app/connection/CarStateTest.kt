package dev.drivebridge.app.connection

import org.junit.Assert.assertEquals
import org.junit.Test

class CarStateTest {
    @Test
    fun fiveStatesFromTheLiveSignalsOnly() {
        assertEquals(CarState.DISCONNECTED, ConnectionSnapshot().carState())
        assertEquals(CarState.CONNECTING, ConnectionSnapshot(phase = ConnectionPhase.SEARCHING).carState())
        val linked = ConnectionSnapshot(carScreenLinked = true, phase = ConnectionPhase.CONNECTING, reconnectAttempt = 1)
        assertEquals(CarState.CONNECTING, linked.carState())
        assertEquals(CarState.NOT_RUNNING, linked.copy(reconnectAttempt = 4).carState())
        assertEquals(CarState.NOT_RUNNING, linked.copy(phase = ConnectionPhase.NEEDS_TAP).carState())
        // A reachable server or the phone's own report is not proof: only a session that answers is.
        assertEquals(CarState.NOT_RUNNING, linked.copy(reconnectAttempt = 4, aaServerReachable = true).carState())
        assertEquals(CarState.CONNECTED, linked.copy(aaAlive = true).carState())
        assertEquals(CarState.DROPPED, linked.copy(aaDropped = "session").carState())
    }
}
