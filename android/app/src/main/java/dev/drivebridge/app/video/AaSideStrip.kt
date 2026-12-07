package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.safety.LimitSource
import dev.drivebridge.app.safety.RoadSafetyEngine

/**
 * Beta thin strip on the right of Android Auto (owner 2026-12-07, second look: "a thin bar holding all the bubbles,
 * opening inside it, calls too"). The same bubbles that used to float over Android Auto sit here one under the other
 * (speed, the road's limit, camera, call, music) and open downwards inside the strip. Nothing is drawn on top of
 * Android Auto ([AaStrip]). The dashboard button keeps its place at the top ([topRoomPx]).
 */
@SuppressLint("ViewConstructor")
class AaSideStripView(context: Context, private val isAr: Boolean, scale: CarScreenGeometry.DashboardUiScale, topRoomPx: Int) : FrameLayout(context) {
    private val kit = CarKit(context, { scale }, null, { this })
    private val main = Handler(Looper.getMainLooper())
    private val app = context.applicationContext as? dev.drivebridge.app.DriveBridgeApp
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    private val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER }

    private val media: MediaBubbleView = MediaBubbleView(kit, isAr, app?.mediaController) { }.apply { docked = true }
    private val radar: RadarBubbleView = RadarBubbleView(kit, isAr) { }.apply { docked = true }
    private val call: CallBubbleView = CallBubbleView(kit, isAr) { }.apply { docked = true }
    private val bubble = kit.dp(BubbleView.SIZE_DP)

    private val speed = kit.text("0", 24f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        textDirection = View.TEXT_DIRECTION_LTR
        background = kit.rounded(Color.BLACK, BubbleView.SIZE_DP / 2, Color.argb(70, 255, 255, 255))
    }
    private val limitSign = SpeedLimitBadgeView(context)
    private val limit = FrameLayout(context).apply {
        background = kit.rounded(Color.BLACK, BubbleView.SIZE_DP / 2, Color.argb(70, 255, 255, 255))
        addView(limitSign, LayoutParams(kit.dp(50f), kit.dp(50f), Gravity.CENTER))
    }
    /** Nothing playing: one tap starts the radio (the music bubble takes over once something plays). */
    private val radio = FrameLayout(context).apply {
        background = kit.rounded(Color.BLACK, BubbleView.SIZE_DP / 2, Color.argb(70, 255, 255, 255))
        addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_radio); setColorFilter(Color.WHITE) }, LayoutParams(kit.dp(26f), kit.dp(26f), Gravity.CENTER))
        contentDescription = if (isAr) "تشغيل الراديو" else "Play the radio"
        setOnClickListener { RadioEngine.togglePlay() }
    }

    init {
        setBackgroundColor(Color.parseColor("#05070B"))
        setPadding(0, topRoomPx, 0, 0)
        fun slot(v: View) = column.addView(v, LinearLayout.LayoutParams(bubble, bubble).apply { topMargin = kit.dp(8f) })
        slot(speed)
        slot(limit)
        slot(radar)
        slot(call)
        slot(media)
        slot(radio)
        scroll.addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private val tick = object : Runnable {
        override fun run() {
            if (isShown) sync()
            main.postDelayed(this, 250L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        main.post(tick)
    }

    override fun onDetachedFromWindow() {
        main.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    private fun sync() {
        val c = dev.drivebridge.app.notifications.NotificationBridge.call.value
        if (c != null) media.visibility = View.GONE else media.bind(RadioEngine.state.value, app?.mediaController?.state?.value)
        call.bind(c)
        val s = RoadSafetyEngine.state.value
        radar.bind(s)
        speed.text = "${s.speedKmh}"
        speed.setTextColor(if (s.overLimit) Color.parseColor(Tokens.DANGER) else Color.WHITE)
        speed.contentDescription = if (isAr) "السرعة ${s.speedKmh} كم/س" else "Speed ${s.speedKmh} km/h"
        limitSign.limitKmh = s.limitKmh
        limitSign.estimated = s.limitSource == LimitSource.ESTIMATE
        limitSign.overLimit = s.overLimit
        limitSign.invalidate()
        // An open bubble needs the room: speed and limit step aside (the camera card shows its own limit).
        val opened = listOf(media, radar, call).any { it.visibility == View.VISIBLE && it.isOpen }
        speed.visibility = if (opened) View.GONE else View.VISIBLE
        limit.visibility = if (opened || s.limitKmh == null) View.GONE else View.VISIBLE
        radio.visibility = if (media.visibility == View.VISIBLE || c != null) View.GONE else View.VISIBLE
        dev.drivebridge.app.notifications.NotificationBridge.clearHeadsUp() // Android Auto shows messages itself
    }
}
