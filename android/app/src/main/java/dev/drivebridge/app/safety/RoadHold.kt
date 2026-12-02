package dev.drivebridge.app.safety

import kotlin.math.cos
import kotlin.math.hypot

/**
 * Which road the limit sign follows. Next to a junction the matcher can swing between the main road and the side
 * street every second (owner's 1.19.1 log: 60 / none / 60 …); a new road is taken only once it has held for
 * [HOLD_MS] while moving, or the car has gone [MOVE_M] since it first appeared. Stopped, only distance counts.
 */
internal class RoadHold {
    private var pendingId: Long? = null
    private var since = 0L
    private var atLat = 0.0
    private var atLng = 0.0

    fun pick(current: RoadWay?, matched: RoadWay, lat: Double, lng: Double, speedKmh: Int, now: Long): RoadWay {
        if (current == null || current.id == matched.id) {
            pendingId = null
            return matched
        }
        if (pendingId != matched.id) {
            pendingId = matched.id
            since = now
            atLat = lat
            atLng = lng
            return current
        }
        val movedM = hypot((lat - atLat) * RoadMatcher.M_LAT, (lng - atLng) * RoadMatcher.M_LAT * cos(Math.toRadians(lat)))
        if ((speedKmh >= 8 && now - since >= HOLD_MS) || movedM >= MOVE_M) {
            pendingId = null
            return matched
        }
        return current
    }

    companion object {
        const val HOLD_MS = 3_000L
        const val MOVE_M = 25.0
    }
}
