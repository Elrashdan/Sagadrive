package dev.drivebridge.app.diagnostics

/**
 * Diagnostics for car touches (multi-car work): logs the first presses after each connect with the raw car
 * coordinates and where they land on our screen, and warns once when a touch falls outside the screen size the
 * car reported (a sign the car uses another coordinate system, so the driver could press the wrong button).
 */
object TouchAudit {
    private const val LOGGED_PRESSES = 5

    @Volatile private var presses = 0
    @Volatile private var warned = false
    @Volatile private var carSize = 0 to 0

    fun carTouch(logger: DiagnosticLogger, action: Int, x: Int, y: Int, carW: Int, carH: Int, ourW: Int, ourH: Int) {
        if (carSize != carW to carH) { // a new connect or a new screen size: start again
            carSize = carW to carH
            presses = 0
            warned = false
        }
        if (!warned && (x < 0 || y < 0 || x >= carW || y >= carH)) {
            warned = true
            logger.w("TouchAudit", "Touch ($x,$y) is outside the car's reported screen ${carW}x$carH: touch mapping may be wrong")
        }
        if (action == 0 && presses < LOGGED_PRESSES) {
            presses++
            logger.i("TouchAudit", "Press $presses: car ($x,$y) of ${carW}x$carH -> screen (${x * ourW / carW},${y * ourH / carH}) of ${ourW}x$ourH")
        }
    }
}
