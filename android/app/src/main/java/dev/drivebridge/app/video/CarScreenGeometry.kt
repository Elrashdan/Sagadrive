package dev.drivebridge.app.video

import dev.drivebridge.app.settings.FillMode
import kotlin.math.roundToInt

/**
 * Pure-Kotlin automotive screen geometry & 7-inch head-unit scaling calculations.
 * Kept free of Android framework types so every resolution, DPI normalization, safe inset,
 * and hit-test box can be unit-tested on the JVM.
 */
object CarScreenGeometry {

    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        fun contains(x: Int, y: Int): Boolean = x in left until right && y in top until bottom
        fun overlaps(other: Box): Boolean =
            left < other.right && right > other.left && top < other.bottom && bottom > other.top
    }

    data class Point(val x: Int, val y: Int)

    data class AaRadioMiniBarLayout(
        val container: Box,
        val prevButton: Box,
        val playPauseButton: Box,
        val nextButton: Box,
        val labelBox: Box,
    )

    /**
     * Calibrated 7-inch automotive cockpit sizing tokens for a given physical resolution,
     * VirtualDisplay densityDpi, and user-adjustable scale multiplier (0.85x / 1.0x / 1.15x).
     */
    data class DashboardUiScale(
        val displayWidth: Int,
        val displayHeight: Int,
        val densityDpi: Int,
        val uiScaleMultiplier: Float,
        val dpScale: Float,
        val bezelInsetPx: Int,
        val railWidthPx: Int,
        val primaryTargetPx: Int,
        val secondaryTargetPx: Int,
        val spacingPx: Int,
        val cardPaddingPx: Int,
        val headsUpMaxHeightPx: Int,
        val keyboardKeyHeightPx: Int,
        val keyboardMaxHeightPx: Int,
        val speedometerSp: Float,
        val titleSp: Float,
        val bodySp: Float,
        val metaFloorSp: Float,
    ) {
        fun dp(value: Float): Int = (value * dpScale * uiScaleMultiplier).roundToInt().coerceAtLeast(1)
        fun rawDp(value: Float): Int = (value * dpScale).roundToInt().coerceAtLeast(1)
    }

    /**
     * Normalizes VirtualDisplay densityDpi so 7-inch head units always target a logical canvas
     * of approximately 800–853 dp × 480 dp across WVGA, WSVGA, and HD panels:
     * - 800×480  -> 160 dpi (800×480 dp)
     * - 1024×600 -> 200 dpi (819×480 dp)
     * - 1280×720 -> 240 dpi (853×480 dp)
     */
    fun recommendedDensityDpi(width: Int, height: Int): Int {
        val w = maxOf(width, height)
        val h = minOf(width, height)
        return when {
            w <= 820 && h <= 500 -> 160
            w in 980..1080 && h in 560..640 -> 200
            w >= 1240 && h >= 700 -> 240
            h > 0 -> ((h / 480f) * 160f).roundToInt().coerceIn(140, 320)
            else -> 160
        }
    }

    /**
     * Computes 7-inch automotive layout metrics with enforced ergonomic touch and typography floors.
     */
    fun computeDashboardUiScale(
        displayWidth: Int,
        displayHeight: Int,
        densityDpi: Int = recommendedDensityDpi(displayWidth, displayHeight),
        uiScaleMultiplier: Float = 1.0f,
    ): DashboardUiScale {
        val safeDpi = densityDpi.coerceIn(120, 320)
        val dpScale = safeDpi / 160f
        val mult = uiScaleMultiplier.coerceIn(0.85f, 1.15f)

        val bezelInsetPx = (10f * dpScale).roundToInt().coerceAtLeast(8)
        val railWidthPx = (68f * dpScale * mult).roundToInt().coerceIn((58f * dpScale).roundToInt(), (84f * dpScale).roundToInt())
        val primaryTargetPx = (66f * dpScale * mult).roundToInt().coerceAtLeast((64f * dpScale).roundToInt())
        val secondaryTargetPx = (56f * dpScale * mult).roundToInt().coerceAtLeast((56f * dpScale).roundToInt())
        val spacingPx = (10f * dpScale * mult).roundToInt().coerceAtLeast((10f * dpScale).roundToInt())
        val cardPaddingPx = (12f * dpScale * mult).roundToInt().coerceAtLeast((10f * dpScale).roundToInt())
        val headsUpMaxHeightPx = (84f * dpScale).roundToInt()
        val keyboardKeyHeightPx = (46f * dpScale * mult).roundToInt()
            .coerceIn((44f * dpScale).roundToInt(), (52f * dpScale).roundToInt())
        val keyboardMaxHeightPx = (displayHeight * 0.51f).roundToInt()
            .coerceIn((displayHeight * 0.48f).roundToInt(), (displayHeight * 0.52f).roundToInt().coerceAtLeast(180))

        val speedometerSp = (60f * mult).coerceIn(56f, 64f)
        val titleSp = (21f * mult).coerceIn(20f, 24f)
        val bodySp = (16.5f * mult).coerceIn(16f, 18f)
        val metaFloorSp = (13.5f * mult).coerceAtLeast(13f)

        return DashboardUiScale(
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            densityDpi = safeDpi,
            uiScaleMultiplier = mult,
            dpScale = dpScale,
            bezelInsetPx = bezelInsetPx,
            railWidthPx = railWidthPx,
            primaryTargetPx = primaryTargetPx,
            secondaryTargetPx = secondaryTargetPx,
            spacingPx = spacingPx,
            cardPaddingPx = cardPaddingPx,
            headsUpMaxHeightPx = headsUpMaxHeightPx,
            keyboardKeyHeightPx = keyboardKeyHeightPx,
            keyboardMaxHeightPx = keyboardMaxHeightPx,
            speedometerSp = speedometerSp,
            titleSp = titleSp,
            bodySp = bodySp,
            metaFloorSp = metaFloorSp,
        )
    }

    /** Mode-switch button in the top-right safe inset of the Android Auto display. */
    fun switchButton(
        displayWidth: Int,
        displayHeight: Int,
        densityDpi: Int = recommendedDensityDpi(displayWidth, displayHeight),
    ): Box {
        val dpScale = densityDpi.coerceIn(120, 320) / 160f
        val margin = (10f * dpScale).roundToInt().coerceAtLeast(8)
        val h = (48f * dpScale).roundToInt().coerceIn(40, (displayHeight * 0.14f).toInt().coerceAtLeast(44))
        val w = (124f * dpScale).roundToInt().coerceAtMost((displayWidth * 0.22f).toInt().coerceAtLeast(100))
        return Box(displayWidth - w - margin, margin, displayWidth - margin, margin + h)
    }

    /**
     * Compact Top-Center floating Live Radio mini-bar inside the 10 dp top bezel safe inset
     * over Android Auto. Guaranteed not to overlap [switchButton] at 800×480, 1024×600, or 1280×720.
     */
    fun aaRadioMiniBar(
        displayWidth: Int,
        displayHeight: Int,
        densityDpi: Int = recommendedDensityDpi(displayWidth, displayHeight),
    ): AaRadioMiniBarLayout {
        val dpScale = densityDpi.coerceIn(120, 320) / 160f
        val margin = (10f * dpScale).roundToInt().coerceAtLeast(8)
        val switchBox = switchButton(displayWidth, displayHeight, densityDpi)
        val h = switchBox.height
        val btnW = (46f * dpScale).roundToInt().coerceAtLeast(40)
        val gap = (6f * dpScale).roundToInt().coerceAtLeast(4)

        val desiredW = (displayWidth * 0.44f).roundToInt()
            .coerceIn((290f * dpScale).roundToInt(), (420f * dpScale).roundToInt())
        val maxRight = switchBox.left - margin
        val maxAvailW = (maxRight - margin).coerceAtLeast(btnW * 3 + gap * 4 + 60)
        val pillW = desiredW.coerceAtMost(maxAvailW)

        // Center horizontally in the full display, nudging left only if needed to clear switchBox.
        val centeredLeft = (displayWidth - pillW) / 2
        val left = centeredLeft.coerceAtMost(maxRight - pillW).coerceAtLeast(margin)
        val top = margin
        val right = left + pillW
        val bottom = top + h

        val nextRight = right - gap
        val nextLeft = nextRight - btnW
        val playRight = nextLeft - gap
        val playLeft = playRight - btnW
        val prevRight = playLeft - gap
        val prevLeft = prevRight - btnW

        val labelBox = Box(left + gap * 2, top, (prevLeft - gap).coerceAtLeast(left + gap * 2), bottom)

        return AaRadioMiniBarLayout(
            container = Box(left, top, right, bottom),
            prevButton = Box(prevLeft, top, prevRight, bottom),
            playPauseButton = Box(playLeft, top, playRight, bottom),
            nextButton = Box(nextLeft, top, nextRight, bottom),
            labelBox = labelBox,
        )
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
