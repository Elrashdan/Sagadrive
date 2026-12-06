package dev.drivebridge.app.video

import android.animation.TimeInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.cos
import kotlin.math.exp

/**
 * The dashboard's motion, closer to iOS (owner 1.25.2): things arrive with a soft spring (a touch past, then
 * settle), sizes change with a long gentle ease-out, nothing bounces hard. Short enough for a driver's glance.
 */
object Motion {
    /** Off in screenshot tests (Paparazzi does not run animations): everything is drawn where it ends. */
    @Volatile var enabled = true

    /** A damped spring: about 3 % past the end at half the time, settled by the end. */
    val spring: TimeInterpolator = TimeInterpolator { t -> (1 - exp(-7.0 * t) * cos(6.5 * t)).toFloat() }

    /** For a size or a place that changes (a screen making room): fast start, long soft landing. */
    val easeOut: TimeInterpolator = PathInterpolator(0.32f, 0.72f, 0f, 1f)

    /** For something leaving: starts gently, ends quickly. */
    val easeIn: TimeInterpolator = PathInterpolator(0.4f, 0f, 1f, 1f)

    const val ARRIVE_MS = 420L
    const val RESIZE_MS = 380L
    const val LEAVE_MS = 260L
}
