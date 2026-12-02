package dev.drivebridge.app.video

import kotlin.math.abs

/**
 * Steadies the head unit's jittery digitizer. A finger resting on a button reports small MOVEs that
 * pass Android's touch slop, so lists start scrolling and the tap is lost. Until the finger really
 * travels [slopPx], MOVEs are dropped and UP lands on the DOWN point. Actions: 0 DOWN, 1 UP, 2 MOVE.
 */
class CarTouchFilter(private val slopPx: Int = 18) {
    private var downX = 0
    private var downY = 0
    private var slop = slopPx
    private var dragging = false

    /** The point to deliver, or null to swallow this event. [slop] counts on DOWN. */
    fun accept(action: Int, x: Int, y: Int, slop: Int = slopPx): CarScreenGeometry.Point? {
        if (action == 0) {
            downX = x
            downY = y
            this.slop = slop
            dragging = false
        } else if (!dragging && (abs(x - downX) > this.slop || abs(y - downY) > this.slop)) {
            dragging = true
        }
        if (dragging) return CarScreenGeometry.Point(x, y)
        return if (action == 2) null else CarScreenGeometry.Point(downX, downY)
    }
}

/**
 * Who gets a touch is decided once, when the finger lands, and holds until it lifts. Deciding per event
 * left the dashboard button's "swallow" flag set after the screen switched, which ate the next first tap.
 */
class CarTouchOwner {
    enum class Owner { DASHBOARD, SWITCH, OVERLAY, ANDROID_AUTO, NOBODY }

    private var owner = Owner.NOBODY

    fun of(action: Int, decide: () -> Owner): Owner {
        if (action == 0) owner = decide()
        return owner
    }
}
