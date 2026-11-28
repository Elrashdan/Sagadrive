package dev.drivebridge.app.video

import dev.drivebridge.app.settings.FillMode

/** Car-screen layout math, kept free of Android types so it is unit-tested. */
object CarScreenGeometry {

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        fun contains(x: Int, y: Int) = x in left until right && y in top until bottom
    }

    data class Point(val x: Int, val y: Int)

    /** Mode-switch button in the top-right corner of the car display. */
    fun switchButton(displayWidth: Int, displayHeight: Int): Box {
        val h = (displayHeight * 0.11f).toInt().coerceAtLeast(40)
        val w = (h * 2.6f).toInt()
        val margin = h / 4
        return Box(displayWidth - w - margin, margin, displayWidth - margin, margin + h)
    }

    /** Where the Android Auto picture lands: FILL stretches, FIT letterboxes, AUTO_CROP covers and crops. */
    fun videoBox(displayWidth: Int, displayHeight: Int, videoWidth: Int, videoHeight: Int, fillMode: FillMode): Box {
        if (fillMode == FillMode.FILL || videoWidth <= 0 || videoHeight <= 0) {
            return Box(0, 0, displayWidth, displayHeight)
        }
        val sx = displayWidth.toFloat() / videoWidth
        val sy = displayHeight.toFloat() / videoHeight
        val scale = if (fillMode == FillMode.FIT) minOf(sx, sy) else maxOf(sx, sy)
        val w = (videoWidth * scale).toInt()
        val h = (videoHeight * scale).toInt()
        val left = (displayWidth - w) / 2
        val top = (displayHeight - h) / 2
        return Box(left, top, left + w, top + h)
    }

    /** Maps a car-display touch into Android Auto video coordinates (clamped to the picture). */
    fun displayToVideo(
        x: Int,
        y: Int,
        displayWidth: Int,
        displayHeight: Int,
        videoWidth: Int,
        videoHeight: Int,
        fillMode: FillMode,
    ): Point {
        val box = videoBox(displayWidth, displayHeight, videoWidth, videoHeight, fillMode)
        if (box.width <= 0 || box.height <= 0) return Point(0, 0)
        return Point(
            ((x - box.left).toLong() * videoWidth / box.width).toInt().coerceIn(0, videoWidth - 1),
            ((y - box.top).toLong() * videoHeight / box.height).toInt().coerceIn(0, videoHeight - 1),
        )
    }
}
