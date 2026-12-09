package dev.drivebridge.app.video

import dev.drivebridge.app.telemetry.TelemetryState

/** What the cockpit needs from a map, so the vector map and the raster OSM fallback are interchangeable. */
interface CockpitMap {
    fun updateLocation(state: TelemetryState, arabic: Boolean)
    fun adjustZoom(delta: Int)
    fun recenter()
    fun showPin(lat: Double, lng: Double, label: String)
    fun setPois(list: List<Poi>)
    /** [frame] zooms out to show all of it; an empty list removes the route. */
    fun showRoute(points: List<Pair<Double, Double>>, frame: Boolean = true, jams: List<dev.drivebridge.app.nav.NavJam> = emptyList()) = Unit
    /** Other routes the driver can pick, drawn grey under the chosen one; call before [showRoute] so framing includes them. */
    fun showAlternatives(routes: List<List<Pair<Double, Double>>>) = Unit
    /** Back to following the car, keeping pins and the route. */
    fun resumeFollow() = recenter()
    /** Turn-by-turn under way: closer camera, bigger arrow, driven part of the route grey. */
    fun setDriving(on: Boolean) = Unit
    /** Dark style after sunset. */
    fun setNight(on: Boolean) = Unit
    /** Pixels the search bar, trip bar and buttons cover on each side, so framing keeps pins and routes visible. */
    fun setFrameInsets(left: Int, top: Int, right: Int, bottom: Int) = Unit
    /** Speed cameras around the car; [alertId] is the one being warned about now (drawn larger, glowing). */
    fun setCameras(list: List<dev.drivebridge.app.safety.RadarPoint>, alertId: String?) = Unit
}
