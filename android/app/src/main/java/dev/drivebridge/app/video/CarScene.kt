package dev.drivebridge.app.video

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import dev.drivebridge.app.safety.RoadSafetyEngine
import kotlin.math.min

/**
 * The car on its road, seen from behind and above, for the Tesla-like home screen (owner 2026-12-07, beta). The lane
 * lines run past at the car's speed; standing still, nothing moves and nothing is redrawn. Drawn here: no pictures.
 */
class CarSceneView(context: Context) : View(context) {
    private val road = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 255, 255, 255); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(210, 255, 255, 255) }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1B2333") }
    private val lamp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF3B30") }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 0, 0, 0) }
    private val path = Path()
    private val box = RectF()
    private var offset = 0f
    private var lastMs = 0L

    init {
        contentDescription = null
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f
        val horizon = h * 0.08f
        val topHalf = w * 0.07f
        val bottomHalf = w * 0.46f

        // Road in perspective
        road.shader = LinearGradient(0f, horizon, 0f, h, Color.argb(30, 120, 140, 170), Color.argb(110, 60, 70, 90), Shader.TileMode.CLAMP)
        path.reset()
        path.moveTo(cx - topHalf, horizon)
        path.lineTo(cx + topHalf, horizon)
        path.lineTo(cx + bottomHalf, h)
        path.lineTo(cx - bottomHalf, h)
        path.close()
        c.drawPath(path, road)
        edge.strokeWidth = w * 0.008f
        c.drawLine(cx - topHalf, horizon, cx - bottomHalf, h, edge)
        c.drawLine(cx + topHalf, horizon, cx + bottomHalf, h, edge)

        // Lane dashes on both thirds, moving towards the car with its speed
        val now = android.os.SystemClock.uptimeMillis()
        val kmh = RoadSafetyEngine.state.value.speedKmh
        if (lastMs != 0L) offset = (offset + kmh / 40f * (now - lastMs) / 1_000f) % 1f // 60 km/h: 1.5 dashes a second
        lastMs = now
        for (lane in listOf(-1f / 3f, 1f / 3f)) {
            var t = offset * 0.125f
            while (t < 1f) {
                val t2 = min(1f, t + 0.06f)
                fun at(f: Float): Pair<Float, Float> {
                    val p = f * f // closer = bigger steps, like a real road
                    val y = horizon + (h - horizon) * p
                    val half = topHalf + (bottomHalf - topHalf) * p
                    return cx + lane * half to y
                }
                val (x1, y1) = at(t)
                val (x2, y2) = at(t2)
                val wd = w * (0.004f + 0.014f * t)
                path.reset()
                path.moveTo(x1 - wd, y1); path.lineTo(x1 + wd, y1); path.lineTo(x2 + wd * 1.2f, y2); path.lineTo(x2 - wd * 1.2f, y2); path.close()
                c.drawPath(path, dash)
                t += 0.125f
            }
        }

        // The car, from behind
        val carW = min(w * 0.34f, h * 0.46f)
        val carH = carW * 0.78f
        val left = cx - carW / 2f
        val top = h - carH - h * 0.08f
        box.set(left + carW * 0.06f, top + carH * 0.9f, left + carW * 0.94f, top + carH * 1.06f)
        c.drawOval(box, shadow)
        body.shader = LinearGradient(0f, top, 0f, top + carH, Color.parseColor("#F4F6FA"), Color.parseColor("#A9B3C2"), Shader.TileMode.CLAMP)
        box.set(left, top + carH * 0.32f, left + carW, top + carH * 0.95f)
        c.drawRoundRect(box, carW * 0.16f, carW * 0.16f, body)
        path.reset() // the cabin, narrower at the top
        path.moveTo(left + carW * 0.16f, top + carH * 0.38f)
        path.lineTo(left + carW * 0.27f, top + carH * 0.04f)
        path.lineTo(left + carW * 0.73f, top + carH * 0.04f)
        path.lineTo(left + carW * 0.84f, top + carH * 0.38f)
        path.close()
        c.drawPath(path, body)
        path.reset() // rear window
        path.moveTo(left + carW * 0.22f, top + carH * 0.34f)
        path.lineTo(left + carW * 0.3f, top + carH * 0.1f)
        path.lineTo(left + carW * 0.7f, top + carH * 0.1f)
        path.lineTo(left + carW * 0.78f, top + carH * 0.34f)
        path.close()
        c.drawPath(path, glass)
        val lampH = carH * 0.07f // the light bar across the back
        box.set(left + carW * 0.06f, top + carH * 0.5f, left + carW * 0.94f, top + carH * 0.5f + lampH)
        c.drawRoundRect(box, lampH, lampH, lamp)

        if (kmh > 0 && isShown) postInvalidateDelayed(33L) else lastMs = 0L
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Wakes up once a second to start moving again when the car pulls away.
        post(object : Runnable {
            override fun run() {
                if (!isAttachedToWindow) return
                if (lastMs == 0L) invalidate()
                postDelayed(this, 1_000L)
            }
        })
    }
}
