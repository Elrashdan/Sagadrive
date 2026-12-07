package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.safety.LimitSource
import dev.drivebridge.app.safety.RoadSafetyEngine

/**
 * Beta strip on the right of Android Auto (owner 2026-12-07): speed and the road's limit, the next speed camera, and
 * the music or radio with its buttons. It sits beside Android Auto, never on top of it ([AaStrip]). The dashboard
 * button keeps its place at the top of the strip ([topRoomPx]).
 */
@SuppressLint("ViewConstructor")
class AaSideStripView(context: Context, private val isAr: Boolean, scale: CarScreenGeometry.DashboardUiScale, topRoomPx: Int) : LinearLayout(context) {
    private val kit = CarKit(context, { scale }, null, { this })
    private val main = Handler(Looper.getMainLooper())
    private val app = context.applicationContext as? dev.drivebridge.app.DriveBridgeApp

    private val speed = kit.text("0", 34f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR; includeFontPadding = false }
    private val unit = kit.text(if (isAr) "كم/س" else "km/h", 14f, Color.parseColor(Tokens.TEXT_2)).apply { gravity = Gravity.CENTER }
    private val limit = SpeedLimitBadgeView(context)

    private val camBox = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER; visibility = View.GONE }
    private val camDistance = kit.text("", 24f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; includeFontPadding = false }
    private val camKind = kit.text("", 14f, Color.parseColor(Tokens.TEXT_2), lines = 2).apply { gravity = Gravity.CENTER }

    private val cover = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true }
    private val title = kit.text("", 14f, Color.WHITE, bold = true, lines = 2).apply { gravity = Gravity.CENTER }
    private val play: ImageView
    private val source = kit.text("", 14f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }
    private var radio = false

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setBackgroundColor(Color.parseColor("#0B0F17"))
        setPadding(kit.dp(6f), topRoomPx, kit.dp(6f), kit.dp(8f))

        // Speed and the road's limit
        val now = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        now.addView(LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            addView(speed)
            addView(unit)
        })
        now.addView(limit, LayoutParams(kit.dp(46f), kit.dp(46f)).apply { marginStart = kit.dp(6f) })
        addView(now, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // The next camera, in a red-edged box
        camBox.background = kit.rounded(Color.parseColor("#2A0E10"), 16f, Color.parseColor(Tokens.DANGER))
        camBox.setPadding(kit.dp(4f), kit.dp(6f), kit.dp(4f), kit.dp(6f))
        camBox.addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_camera); setColorFilter(Color.parseColor(Tokens.DANGER)) }, LayoutParams(kit.dp(24f), kit.dp(24f)))
        camBox.addView(camDistance)
        camBox.addView(camKind)
        addView(camBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(8f) })

        addView(View(context), LayoutParams(1, 0, 1f)) // room between the speed and the music

        // Music or radio
        cover.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, kit.dpF(12f))
        }
        addView(cover, LayoutParams(kit.dp(64f), kit.dp(64f)))
        addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(4f) })
        val buttons = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER }
        val phone = app?.mediaController
        fun button(res: Int, label: String, tint: Int = Color.WHITE, fill: Int? = null, click: () -> Unit) =
            kit.iconButton(res, 40f, tint, fill, click).apply { contentDescription = label }.also { buttons.addView(it, LayoutParams(kit.dp(40f), kit.dp(40f))) }
        // Previous | play | next, left to right as on every player.
        button(R.drawable.ic_pd_prev, if (isAr) "السابق" else "Previous") { if (radio) RadioEngine.previous() else phone?.previous() }
        play = button(R.drawable.ic_pd_play, if (isAr) "تشغيل أو إيقاف" else "Play or pause", Color.BLACK, Color.WHITE) {
            when {
                radio -> RadioEngine.togglePlay()
                phone?.state?.value?.isPlaying == true -> phone.pause()
                else -> phone?.play { }
            }
        }
        button(R.drawable.ic_pd_next, if (isAr) "التالي" else "Next") { if (radio) RadioEngine.next() else phone?.next() }
        buttons.layoutDirection = View.LAYOUT_DIRECTION_LTR // media buttons are never mirrored
        addView(buttons, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(4f) })
        // Radio <-> phone music
        source.background = kit.rounded(Color.argb(40, 255, 255, 255), 18f)
        source.setPadding(kit.dp(6f), kit.dp(8f), kit.dp(6f), kit.dp(8f))
        source.setOnClickListener {
            if (radio) {
                RadioEngine.close()
                phone?.play { }
            } else {
                if (phone?.state?.value?.isPlaying == true) phone.pause()
                RadioEngine.togglePlay()
            }
        }
        addView(source, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(6f) })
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
        val s = RoadSafetyEngine.state.value
        speed.text = "${s.speedKmh}"
        speed.setTextColor(if (s.overLimit) Color.parseColor(Tokens.DANGER) else Color.WHITE)
        limit.visibility = if (s.limitKmh == null) View.INVISIBLE else View.VISIBLE
        limit.limitKmh = s.limitKmh
        limit.estimated = s.limitSource == LimitSource.ESTIMATE
        limit.overLimit = s.overLimit
        limit.invalidate()

        val r = s.radar?.takeIf { s.radarShown }
        camBox.visibility = if (r == null) View.GONE else View.VISIBLE
        if (r != null) {
            camDistance.text = if (isAr) "${(r.distanceM / 10) * 10} م" else "${(r.distanceM / 10) * 10} m"
            camKind.text = if (isAr) r.point.kind.ar else r.point.kind.en
        }

        val rs = RadioEngine.state.value
        val m = app?.mediaController?.state?.value
        radio = rs.sessionActive && (rs.isPlaying || m?.isPlaying != true)
        val playing = if (radio) rs.isPlaying else m?.isPlaying == true
        if (radio) {
            val url = rs.station?.logoUrl.orEmpty()
            if (url.isEmpty()) { cover.tag = url; cover.setImageResource(R.drawable.ic_pd_radio) } else if (cover.tag != url) LogoLoader.load(url, cover)
            title.text = rs.station?.name ?: (if (isAr) "الراديو" else "Radio")
        } else {
            if (cover.tag !== m?.albumArt || m?.albumArt == null) {
                cover.tag = m?.albumArt
                if (m?.albumArt != null) cover.setImageBitmap(m.albumArt) else cover.setImageResource(R.drawable.ic_pd_play)
            }
            title.text = m?.title?.takeIf { it.isNotBlank() } ?: (if (isAr) "الموسيقى" else "Music")
        }
        cover.alpha = if (playing) 1f else 0.55f
        play.setImageResource(if (playing) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
        source.text = if (radio) (if (isAr) "موسيقى الهاتف" else "Phone music") else (if (isAr) "الراديو" else "Radio")
    }
}
