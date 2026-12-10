package dev.drivebridge.app.diagnostics

/**
 * Owner, 1.25.1: "Android Auto is very heavy". Before changing anything, measure it: from a press sent to Android
 * Auto to the next picture Android Auto sends and we show (the car adds its own pull and encode on top). Each press
 * logs one line; with the "stats 5s" lines of the car link this tells a slow phone from a slow car link.
 */
object AaLatency {
    @Volatile private var pressedAtNs = 0L
    @Volatile private var logger: DiagnosticLogger? = null
    private var count = 0

    fun pressed(log: DiagnosticLogger) {
        logger = log
        pressedAtNs = System.nanoTime()
    }

    /** From the decoder's drain thread, once per picture shown. */
    fun pictureShown() {
        val at = pressedAtNs
        if (at == 0L) return
        pressedAtNs = 0L
        val ms = (System.nanoTime() - at) / 1_000_000
        if (ms > 3_000) return // nothing changed on screen after that press: not a measure
        count++
        logger?.i("AaLatency", "press → next Android Auto picture: $ms ms (#$count)")
    }
}
