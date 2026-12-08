package dev.drivebridge.app.safety

/** How far ahead a camera is announced: 6 m per km/h (about 22 s of travel), recomputed on every reading. */
object RadarLead {
    const val MIN_M = 300
    const val MAX_M = 1200

    fun forSpeed(speedKmh: Int): Int = (speedKmh * 6).coerceIn(MIN_M, MAX_M)

    /** Second warning: at a third of the first distance. */
    fun second(leadM: Int): Int = leadM / 3

    /**
     * The distance used to pick cameras. A camera already announced stays picked when the car slows and the
     * distance shrinks below where it is (no card that vanishes and comes back).
     */
    fun pickRange(speedKmh: Int, heldDistanceM: Double?): Int {
        val lead = forSpeed(speedKmh)
        return if (heldDistanceM != null && heldDistanceM + 50 > lead) (heldDistanceM + 50).toInt().coerceAtMost(MAX_M + 50) else lead
    }
}
