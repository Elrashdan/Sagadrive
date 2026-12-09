package dev.drivebridge.app.safety

import kotlin.math.roundToInt

/**
 * Log lines that show, after a real drive, how well limits and camera alerts worked:
 * every road's limit and where it came from, every camera alert (how early, how close, speed at it),
 * cameras passed without an alert, over-speed episodes, and a summary every 10 minutes of driving.
 * No car coordinates are written: cameras by id (their place is in OpenStreetMap or the saved list).
 */
class SafetyLog(private val out: (String) -> Unit) {
    /** A camera within [MISS_M] of the car, with how far off the car's heading it lay. */
    data class Near(val point: RadarPoint, val distanceM: Double, val offDeg: Double)

    private var lastAt = 0L
    private var roadKey: Long? = null
    private var overSince = 0L
    private var overMax = 0
    private var alertId: String? = null
    private var alertStart = 0L
    private var alertFirstM = 0
    private var alertMinM = Int.MAX_VALUE
    private var alertSpeedAtMin = 0
    private var alertLimit: Int? = null
    private val warned = LinkedHashMap<String, Long>() // camera id → when its alert ended
    private val missed = HashSet<String>()
    /** Why a camera was not warned about (other direction / off the road ahead), for the MISSED line. */
    private val notWarnedWhy = HashMap<String, String>()
    private var skippedOther = 0
    private var skippedOffRoad = 0
    private val missedWhy = LinkedHashMap<String, Int>()

    private val sourceS = LongArray(LimitSource.values().size)
    private var drivenM = 0.0
    private var alerts = 0
    private var misses = 0
    private var overs = 0
    private var summaryS = 0L

    /** A camera ahead that the picker left out: [otherDirection] = the other carriageway, else off the road ahead. */
    fun notWarned(id: String, otherDirection: Boolean, why: String) {
        if (notWarnedWhy.put(id, why) != null) return
        if (otherDirection) skippedOther++ else skippedOffRoad++
    }

    fun step(now: Long, speedKmh: Int, road: RoadWay?, limit: Int?, source: LimitSource, over: Boolean, alert: RadarAlert?, near: List<Near>) {
        val dtS = if (lastAt == 0L) 0L else ((now - lastAt) / 1000).coerceIn(0, 5)
        lastAt = now
        val moving = speedKmh >= 8
        if (moving) {
            sourceS[source.ordinal] += dtS
            drivenM += speedKmh / 3.6 * dtS
            summaryS += dtS
        }

        if (road?.id != roadKey) {
            roadKey = road?.id
            if (road != null) out("Limit: road \"${road.name.ifBlank { "-" }}\" (${road.highway}, osm ${road.id}) limit ${limit ?: "-"} from ${source.name.lowercase()}")
        }

        if (over && overSince == 0L) {
            overSince = now
            overMax = speedKmh
            overs++
            out("Overspeed: start $speedKmh km/h, limit ${limit ?: "-"}")
        } else if (over) {
            overMax = maxOf(overMax, speedKmh)
        } else if (overSince != 0L) {
            out("Overspeed: end after ${(now - overSince) / 1000} s, top $overMax km/h, limit ${limit ?: "-"}")
            overSince = 0L
        }

        val id = alert?.point?.id
        if (id != alertId) {
            endAlert(now)
            if (alert != null) {
                alertId = id
                alertStart = now
                alertFirstM = alert.distanceM
                alertMinM = alert.distanceM
                alertSpeedAtMin = speedKmh
                alertLimit = alert.limitKmh
                alerts++
                out("Radar: alert ${alert.point.kind.name.lowercase()} ${alert.point.id} at ${alert.distanceM} m, $speedKmh km/h, limit ${alert.limitKmh ?: "-"} (${secondsAway(alert.distanceM, speedKmh)})")
            }
        } else if (alert != null && alert.distanceM < alertMinM) {
            alertMinM = alert.distanceM
            alertSpeedAtMin = speedKmh
        }

        warned.entries.removeAll { now - it.value > 180_000L }
        if (speedKmh >= 15) for (n in near) {
            val pid = n.point.id
            if (n.distanceM > MISS_M || pid == alertId || pid in warned || !missed.add(pid)) continue
            misses++
            val why = notWarnedWhy[pid] ?: "never picked (no road line, or beyond the cone)"
            missedWhy[why.substringBefore(" (")] = (missedWhy[why.substringBefore(" (")] ?: 0) + 1
            out("Radar: MISSED ${n.point.kind.name.lowercase()} $pid passed ${n.distanceM.roundToInt()} m away at $speedKmh km/h, ${n.offDeg.roundToInt()}° off the heading; why: $why")
        }

        if (summaryS >= SUMMARY_S) {
            summaryS = 0
            val total = sourceS.sum().coerceAtLeast(1)
            fun pct(s: LimitSource) = sourceS[s.ordinal] * 100 / total
            out("Safety summary: ${(drivenM / 1000 * 10).roundToInt() / 10.0} km, limit posted ${pct(LimitSource.ROAD)}% / estimated ${pct(LimitSource.ESTIMATE)}% / none ${pct(LimitSource.UNKNOWN)}% of driving time, camera alerts $alerts, missed $misses" +
                (if (missedWhy.isEmpty()) "" else " (" + missedWhy.entries.joinToString(", ") { "${it.value} ${it.key}" } + ")") +
                ", skipped $skippedOther other direction + $skippedOffRoad off the road ahead, over-speed $overs")
        }
    }

    private fun endAlert(now: Long) {
        val id = alertId ?: return
        alertId = null
        warned[id] = now
        val passed = alertMinM <= 80
        out("Radar: ${if (passed) "passed" else "alert ended (turned away?)"} $id, warned ${(now - alertStart) / 1000} s / $alertFirstM m before, closest $alertMinM m at $alertSpeedAtMin km/h, limit ${alertLimit ?: "-"}" +
            (alertLimit?.let { if (alertSpeedAtMin > it + 3) ", OVER at camera" else ", under" } ?: ""))
    }

    private fun secondsAway(m: Int, kmh: Int) = if (kmh < 5) "stopped" else "${(m / (kmh / 3.6)).roundToInt()} s away"

    companion object {
        const val MISS_M = 35.0
        private const val SUMMARY_S = 600L
    }
}
