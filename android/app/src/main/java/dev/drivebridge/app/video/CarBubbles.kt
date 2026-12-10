package dev.drivebridge.app.video

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.widget.TextView
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.media.MediaPlaybackState
import dev.drivebridge.app.notifications.CallControl
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.radio.RadioState
import dev.drivebridge.app.safety.RoadSafetyState
import kotlin.math.abs

/**
 * A black bubble over Android Auto, like a phone's "island", that opens downwards: [header] is the bubble,
 * [body] slides out below it. [onMoved] runs whenever its place or size changes.
 */
@SuppressLint("ViewConstructor")
abstract class BubbleView(protected val kit: CarKit, private val onMoved: () -> Unit) : FrameLayout(kit.context) {
    protected val header = FrameLayout(context)
    protected val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(0, 0, 0, kit.dp(6f))
    }
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(header, LinearLayout.LayoutParams(size, size))
        addView(body, LinearLayout.LayoutParams(size, LinearLayout.LayoutParams.WRAP_CONTENT))
    }
    val size: Int get() = kit.dp(SIZE_DP)
    /** In the strip beside Android Auto: stays in its slot (no drag, no saved spot) and opens inside the strip. */
    var docked = false
    var isOpen = false
        private set
    private var grow: ValueAnimator? = null

    init {
        visibility = View.GONE
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = kit.rounded(Color.BLACK, SIZE_DP / 2, Color.argb(70, 255, 255, 255))
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, size / 2f)
        }
        elevation = kit.dpF(12f)
        addView(column, LayoutParams(size, LayoutParams.WRAP_CONTENT))
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> onMoved() }
    }

    fun openHeight(): Int {
        column.measure(MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY), MeasureSpec.UNSPECIFIED)
        return column.measuredHeight
    }

    fun setOpen(open: Boolean, animate: Boolean = true) {
        if (open == isOpen) return
        isOpen = open
        val full = openHeight()
        column.layoutParams.height = full // the body is always laid out whole; the bubble only uncovers it
        grow?.cancel()
        val from = layoutParams.height.takeIf { it > 0 } ?: size
        val to = if (open) full else size
        if (!animate) return setHeight(to)
        grow = ValueAnimator.ofInt(from, to).apply {
            duration = if (open) 340L else 240L
            interpolator = if (open) OvershootInterpolator(0.9f) else DecelerateInterpolator()
            addUpdateListener { setHeight(it.animatedValue as Int) }
            start()
        }
    }

    private fun setHeight(h: Int) {
        layoutParams.height = h.coerceAtLeast(size)
        requestLayout()
    }

    protected fun moved() = onMoved()

    /** At the saved spot (a fraction of the free area); open, it moves up if it would not fit below. */
    fun place() {
        if (docked) { translationX = 0f; translationY = 0f; moved(); return }
        val area = parent as? View ?: return
        if (area.width == 0) return
        val p = DashboardPrefs.current
        val h = if (isOpen) openHeight() else size
        translationX = (p.capsuleX * (area.width - size)).coerceIn(0f, (area.width - size).toFloat().coerceAtLeast(0f))
        translationY = (kit.dp(10f) + p.capsuleY * (area.height - size)).coerceIn(0f, (area.height - h).toFloat().coerceAtLeast(0f))
        moved()
    }

    protected fun popIn() {
        animate().cancel()
        visibility = View.VISIBLE
        alpha = 0f
        scaleX = 0.3f
        scaleY = 0.3f
        pivotX = size / 2f
        pivotY = size / 2f
        animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(OvershootInterpolator(1.6f)).withEndAction { }.start()
    }

    protected fun popOut() {
        animate().cancel()
        animate().alpha(0f).scaleX(0.3f).scaleY(0.3f).setDuration(200).setInterpolator(DecelerateInterpolator()).withEndAction { visibility = View.GONE; moved() }.start()
    }

    fun bounds(): Rect? {
        if (visibility != View.VISIBLE || width == 0) return null
        // Explicit layout + translation (getHitRect may ignore the drag translation).
        val l = (left + translationX).toInt()
        val t = (top + translationY).toInt()
        return Rect(l, t, l + width, t + height)
    }

    companion object {
        const val SIZE_DP = 60f
    }
}

/**
 * Radio, or the phone's music while it plays: cover in the bubble; tap for the buttons below it, drag to move it.
 * [fixed] (Nayl home, owner 2026-12-08, like Android Auto): always there, showing what played last, and play resumes
 * it (the radio's last station, or the last phone app through [openApp] when it does not wake by itself).
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class MediaBubbleView(
    kit: CarKit,
    private val isAr: Boolean,
    private val phone: MediaSessionController?,
    private val fixed: Boolean = false,
    private val openApp: (String) -> Unit = {},
    onMoved: () -> Unit,
) : BubbleView(kit, onMoved) {
    private val eq = EqualizerBarsView(context)
    private val cover = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val play: ImageView
    private var radio = true
    private var phonePkg = ""
    private var hiddenPkg = ""
    /** What played last: the radio or the phone (starts from the source the media card was left on). */
    private var lastRadio = DashboardPrefs.current.mediaSourceRadio
    private val collapse = Runnable { open(false) }

    // Volume ring (owner 2026-12-09, items 14-16): the phone's media volume around the bubble (green, red only when very loud) from 12 o'clock
    // clockwise, following the bubble from circle to capsule as it opens.
    private val audio = context.getSystemService(android.media.AudioManager::class.java)
    private var volume = -1
    private val ringEmpty = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = RingStyle.EMPTY }
    private val ringFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT; color = RingStyle.VOLUME }
    private val ringPath = Path()
    private val ringPart = Path()
    private val volLabel = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = 15f
        typeface = CarType.bold(context)
        background = kit.rounded(Color.argb(170, 0, 0, 0), 18f)
        alpha = 0f
    }
    private val mute = ImageView(context).apply { setImageResource(R.drawable.ic_pd_vol_mute); visibility = View.GONE }
    private val hideVol = Runnable { if (!isOpen) volLabel.animate().alpha(0f).setDuration(250).start() }
    private val pollVolume = object : Runnable {
        override fun run() {
            if (!isAttachedToWindow) return
            if (visibility == View.VISIBLE) readVolume()
            postDelayed(this, 500L)
        }
    }
    private lateinit var switch: ImageView

    init {
        header.addView(cover, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { val m = kit.dp(4f); setMargins(m, m, m, m) })
        cover.clipToOutline = true
        cover.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
        }
        header.addView(eq, LayoutParams(kit.dp(24f), kit.dp(20f), Gravity.CENTER))
        header.addView(mute, LayoutParams(kit.dp(26f), kit.dp(26f), Gravity.CENTER))
        header.addView(volLabel, LayoutParams(kit.dp(44f), kit.dp(26f), Gravity.CENTER))
        // 44 dp (was 52): five buttons with the source switch still end above Android Auto's media buttons.
        fun add(res: Int, label: String, tint: Int = Color.WHITE, fill: Int? = null, onClick: () -> Unit) = kit.iconButton(res, 44f, tint, fill) {
            onClick()
            open(true)
        }.apply { contentDescription = label }.also { body.addView(it, LinearLayout.LayoutParams(kit.dp(44f), kit.dp(44f)).apply { bottomMargin = kit.dp(2f) }) }
        play = add(R.drawable.ic_pd_play, if (isAr) "تشغيل أو إيقاف" else "Play or pause", Color.BLACK, Color.WHITE) {
            when {
                radio -> RadioEngine.togglePlay()
                phone?.state?.value?.isPlaying == true -> phone.pause()
                else -> phone?.play(openApp)
            }
        }
        add(R.drawable.ic_pd_next, if (isAr) "التالي" else "Next") { if (radio) RadioEngine.next() else phone?.next() }
        add(R.drawable.ic_pd_prev, if (isAr) "السابق" else "Previous") { if (radio) RadioEngine.previous() else phone?.previous() }
        // Item 17: radio <-> the phone's music in one tap. The icon is the source playing now.
        switch = add(R.drawable.ic_pd_radio, "") { switchSource() }
        body.addView(kit.iconButton(R.drawable.ic_pd_close, 44f, Color.parseColor(Tokens.TEXT_2)) {
            open(false)
            if (!fixed) { if (radio) RadioEngine.close() else hiddenPkg = phonePkg } // fixed: only closes back into the bubble
        }.apply { contentDescription = if (isAr) "إغلاق" else "Close" }, LinearLayout.LayoutParams(kit.dp(44f), kit.dp(44f)))

        var dx = 0f
        var dy = 0f
        var startX = 0f
        var startY = 0f
        var dragged = false
        header.setOnTouchListener { _, e ->
            val area = parent as? View ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX - translationX; dy = e.rawY - translationY
                    startX = e.rawX; startY = e.rawY
                    dragged = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!docked && abs(e.rawX - startX) + abs(e.rawY - startY) > kit.dp(16f)) dragged = true
                    if (dragged) {
                        translationX = (e.rawX - dx).coerceIn(0f, (area.width - width).toFloat().coerceAtLeast(0f))
                        translationY = (e.rawY - dy).coerceIn(0f, (area.height - height).toFloat().coerceAtLeast(0f))
                        moved()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragged) {
                        DashboardPrefs.update {
                            it.copy(
                                capsuleX = translationX / (area.width - size).coerceAtLeast(1),
                                capsuleY = (translationY - kit.dp(10f)) / (area.height - size).coerceAtLeast(1),
                            )
                        }
                        moved()
                    } else if (e.actionMasked == MotionEvent.ACTION_UP) open(!isOpen)
                }
            }
            true
        }
    }

    private fun open(open: Boolean) {
        removeCallbacks(collapse)
        setOpen(open)
        place()
        if (open) postDelayed(collapse, 8_000L)
        // Open: the percentage stays inside; closed: it fades after its 1.5 s.
        volLabel.animate().cancel()
        if (open) volLabel.alpha = 1f else { removeCallbacks(hideVol); postDelayed(hideVol, 300L) }
    }

    /** Pauses what plays and starts the other source: the radio's last station, or the phone app that played last. */
    private fun switchSource() {
        val toRadio = !radio
        (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Media", "bubble switch to ${if (toRadio) "radio" else "phone music"}")
        if (toRadio) {
            if (phone?.state?.value?.isPlaying == true) phone.pause()
            RadioEngine.togglePlay()
        } else {
            RadioEngine.pause()
            phone?.play(openApp)
        }
        lastRadio = toRadio
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        removeCallbacks(pollVolume)
        post(pollVolume)
    }

    /** The phone's media volume (never the car's), re-read every 500 ms while the bubble shows. */
    private fun readVolume() {
        val am = audio ?: return
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val pct = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100 / max
        if (pct == volume) return
        val first = volume < 0
        volume = pct
        volLabel.text = "$pct%"
        mute.visibility = if (pct == 0) View.VISIBLE else View.GONE
        if (pct == 0) eq.visibility = View.GONE else if (cover.drawable == null) eq.visibility = View.VISIBLE
        contentDescription = if (isAr) "مستوى الصوت $pct%" else "Volume $pct%"
        invalidate()
        if (first) return
        removeCallbacks(hideVol)
        volLabel.animate().cancel()
        volLabel.alpha = 1f
        postDelayed(hideVol, 1_500L)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (volume < 0 || width == 0) return
        // Drawn on the bubble's own edge, so it touches the outline with no gap; the cover sits 4 dp inside it.
        ringFill.color = RingStyle.volumeColor(volume / 100f)
        RingStyle.drawCapsule(canvas, width.toFloat(), height.toFloat(), kit.dpF(RingStyle.STROKE_DP), volume / 100f, ringEmpty, ringFill, ringPath, ringPart)
    }

    fun bind(r: RadioState, m: MediaPlaybackState?) {
        // Whatever is playing now: phone music that starts while the radio is paused takes the bubble.
        radio = r.sessionActive && (r.isPlaying || m?.isPlaying != true)
        if (r.isPlaying) lastRadio = true else if (m?.isPlaying == true) lastRadio = false
        // Fixed: with nothing running, the last source stands in (its play button resumes it).
        if (fixed && !radio && m?.hasActiveSession != true) radio = lastRadio
        if (m != null && m.packageName != hiddenPkg) hiddenPkg = "" // another app: show it
        phonePkg = m?.packageName.orEmpty()
        val show = fixed || radio || (m != null && m.packageName != hiddenPkg && (m.isPlaying || (visibility == View.VISIBLE && m.hasActiveSession)))
        if (show != (visibility == View.VISIBLE)) {
            visibility = if (show) View.VISIBLE else View.GONE
            if (!show) setOpen(false, animate = false)
            post { place() }
        }
        if (!show) return
        val playing = if (radio) r.isPlaying else m?.isPlaying == true
        header.contentDescription = if (radio) (if (isAr) "الراديو" else "Radio") else (if (isAr) "الموسيقى" else "Music")
        if (radio) {
            val url = r.station?.logoUrl.orEmpty()
            if (cover.tag != url) LogoLoader.load(url, cover)
        } else if (m?.albumArt == null && fixed && m?.lastPackage.orEmpty().isNotBlank()) {
            // Nothing running: the last app's icon, like Android Auto's media card.
            val pkg = m!!.lastPackage
            if (cover.tag != pkg) {
                cover.tag = pkg
                cover.setImageDrawable(runCatching { context.packageManager.getApplicationIcon(pkg) }.getOrNull())
            }
        } else if (cover.tag !== m?.albumArt || m?.albumArt == null) {
            cover.tag = m?.albumArt
            cover.setImageBitmap(m?.albumArt)
        }
        eq.visibility = if (cover.drawable == null && volume != 0) View.VISIBLE else View.GONE // muted: the glyph takes the middle
        cover.alpha = if (playing) 1f else 0.5f
        eq.color = kit.accent
        eq.playing = playing
        play.setImageResource(if (playing) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
        switch.setImageResource(if (radio) R.drawable.ic_pd_radio else R.drawable.ic_pd_music)
        switch.contentDescription = if (isAr) (if (radio) "الراديو يعمل: انتقل إلى الموسيقى" else "الموسيقى تعمل: انتقل إلى الراديو")
            else (if (radio) "Radio playing: switch to music" else "Music playing: switch to radio")
    }
}

/**
 * A call over Android Auto, in the media bubble's place (owner 2026-12-03): ringing = open with the name, answer and
 * decline; answered = end, volume, phone speaker and car speakers, closing into the bubble after 8 s; tap opens it again.
 * Stays for the whole call.
 */
@SuppressLint("ViewConstructor")
class CallBubbleView(kit: CarKit, private val isAr: Boolean, onMoved: () -> Unit) : BubbleView(kit, onMoved) {
    private val glow = EdgeGlow(kit.dpF(2.5f))
    private var key: String? = null
    private var ringing = false
    private var call: dev.drivebridge.app.notifications.CarCall? = null
    private val collapse = Runnable { setOpen(false); place() }
    private var lit = false
    /** Item 21: once a second while answered, the speaker button is redrawn if the phone's speaker state moved. */
    private val watchSpeaker = object : Runnable {
        override fun run() {
            if (key == null || ringing) return
            if (!CallControl.speakerBusy() && CallControl.speakerShown(context) != lit) build()
            postDelayed(this, 1_000L)
        }
    }

    private fun t(ar: String, en: String) = if (isAr) ar else en

    init {
        header.addView(FrameLayout(context).apply {
            background = kit.rounded(Color.parseColor(Tokens.OK), 25f)
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_phone); setColorFilter(Color.WHITE) }, LayoutParams(kit.dp(26f), kit.dp(26f), Gravity.CENTER))
        }, LayoutParams(kit.dp(50f), kit.dp(50f), Gravity.CENTER))
        header.setOnClickListener { if (!ringing) open(!isOpen) }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (ringing && visibility == View.VISIBLE) {
            glow.draw(canvas, width, height, kit.dpF(2.5f), size / 2f)
            postInvalidateDelayed(50L)
        }
    }

    private fun open(open: Boolean) {
        removeCallbacks(collapse)
        setOpen(open)
        place()
        if (open && !ringing) postDelayed(collapse, 8_000L)
    }

    fun bind(c: dev.drivebridge.app.notifications.CarCall?) {
        call = c
        if (c == null) {
            if (key != null) { key = null; ringing = false; removeCallbacks(collapse); setOpen(false, animate = false); popOut() }
            return
        }
        val k = "${c.key}${c.ringing}"
        if (k == key) return
        key = k
        ringing = c.ringing
        header.contentDescription = c.name
        if (visibility != View.VISIBLE) { popIn(); post { place() } }
        build()
        setOpen(false, animate = false) // re-measured with the new buttons
        open(true)
        invalidate()
        removeCallbacks(watchSpeaker)
        if (!ringing) postDelayed(watchSpeaker, 1_000L)
    }

    private fun build() {
        val c = call ?: return
        body.removeAllViews()
        if (ringing) {
            body.addView(kit.text(c.name, 12f, Color.WHITE, bold = true, lines = 3).apply { gravity = Gravity.CENTER; setPadding(kit.dp(2f), 0, kit.dp(2f), kit.dp(4f)) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            button(R.drawable.ic_pd_phone, t("رد", "Answer"), Color.parseColor("#16803C")) { CallControl.answer(context, c) }
            button(R.drawable.ic_pd_phone, t("رفض", "Decline"), Color.parseColor("#D92D20"), 135f) { CallControl.hangUp(context, c) }
        } else {
            button(R.drawable.ic_pd_phone, t("إنهاء المكالمة", "End call"), Color.parseColor("#D92D20"), 135f) { CallControl.hangUp(context, c) }
            button(R.drawable.ic_pd_vol_up, t("رفع صوت المكالمة", "Call volume up")) { CallControl.volume(context, true); true }
            button(R.drawable.ic_pd_vol_down, t("خفض صوت المكالمة", "Call volume down")) { CallControl.volume(context, false); true }
            val loud = CallControl.speakerShown(context)
            lit = loud
            button(R.drawable.ic_pd_loudspeaker, if (loud) t("سبيكر الهاتف", "Phone speaker") else t("سماعة الهاتف", "Earpiece"), if (loud) kit.accent else null) {
                if (CallControl.speakerBusy()) return@button true // the last tap is still being carried out
                // Lit at once with the choice, then redrawn with the phone's real state once the press is done.
                CallControl.setSpeaker(context, c, !loud).also { build(); postDelayed({ build() }, 4_200) }
            }
            val car = CallControl.carSpeakerOn()
            button(R.drawable.ic_pd_car, t("سماعات السيارة", "Car speakers"), if (car) kit.accent else null) {
                CallControl.setCarSpeaker(!car).also { if (it) build() }
            }
        }
    }

    /** [onClick] true = done; false flashes the button red (not allowed, or Shizuku is off). */
    private fun button(res: Int, label: String, fill: Int? = null, rotationDeg: Float = 0f, onClick: () -> Boolean) {
        val tint = if (fill != null && fill != kit.accent) Color.WHITE else if (fill == kit.accent) kit.onAccent else Color.WHITE
        val base = fill ?: Color.argb(60, 255, 255, 255)
        body.addView(kit.iconButton(res, 42f, tint, base) {}.apply {
            contentDescription = label
            rotation = rotationDeg
            setOnClickListener { v ->
                val ok = onClick()
                if (!ok) {
                    v.background = kit.rounded(Color.parseColor(Tokens.DANGER), 21f)
                    v.postDelayed({ v.background = kit.rounded(base, 21f) }, 1_500L)
                }
                if (!ringing) open(true) // keep it open a little longer after a press
            }
        }, LinearLayout.LayoutParams(kit.dp(42f), kit.dp(42f)).apply { bottomMargin = kit.dp(3f) }) // five must end above Android Auto's media buttons
    }
}

/** Speed camera: pops in as a bubble, opens with distance and limit, closes to a bubble again, and goes. */
@SuppressLint("ViewConstructor")
class RadarBubbleView(kit: CarKit, private val isAr: Boolean, onMoved: () -> Unit) : BubbleView(kit, onMoved) {
    enum class Stage { HIDDEN, BUBBLE_IN, OPEN, BUBBLE_OUT }

    private val distance = kit.text("", 22f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }
    private val sign = SpeedLimitBadgeView(context)
    private val glow = EdgeGlow(kit.dpF(2.5f))
    private var announced = false
    private val next = Runnable { advance() }
    var stage = Stage.HIDDEN
        private set

    init {
        // Same 50 dp face as the call bubble and the limit sign (owner 2026-12-03: all bubbles one size).
        header.addView(FrameLayout(context).apply {
            background = kit.rounded(Color.parseColor(Tokens.DANGER), 25f)
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_camera); setColorFilter(Color.WHITE) }, LayoutParams(kit.dp(26f), kit.dp(26f), Gravity.CENTER))
        }, LayoutParams(kit.dp(50f), kit.dp(50f), Gravity.CENTER))
        body.addView(distance, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        body.addView(kit.text(if (isAr) "متر" else "m", 15f, Color.parseColor(Tokens.TEXT_2)).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        body.addView(sign, LinearLayout.LayoutParams(kit.dp(48f), kit.dp(48f)).apply { topMargin = kit.dp(6f) })
        // Open again for another look, or close it.
        setOnClickListener { if (stage == Stage.OPEN) go(Stage.BUBBLE_OUT) else if (stage != Stage.HIDDEN) go(Stage.OPEN) }
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        glow.draw(canvas, width, height, kit.dpF(2.5f), size / 2f)
        if (stage != Stage.HIDDEN) postInvalidateDelayed(50L)
    }

    fun bind(s: RoadSafetyState) {
        s.radar?.let { r ->
            distance.text = "${(r.distanceM / 10) * 10}"
            sign.visibility = if (r.limitKmh == null) View.GONE else View.VISIBLE
            sign.limitKmh = r.limitKmh
            sign.overLimit = r.limitKmh != null && s.speedKmh > r.limitKmh + 3
            contentDescription = (if (isAr) r.point.kind.ar else r.point.kind.en) + " ${distance.text}"
        }
        // Open until the camera is passed (owner 2026-12-01), not only the dashboard's 5 s capsule.
        if ((s.radar != null) == announced) return
        announced = s.radar != null
        if (announced) go(Stage.BUBBLE_IN) else if (stage == Stage.OPEN || stage == Stage.BUBBLE_IN) go(Stage.BUBBLE_OUT)
    }

    private fun go(to: Stage) {
        removeCallbacks(next)
        stage = to
        when (to) {
            Stage.BUBBLE_IN -> {
                setOpen(false, animate = false)
                popIn()
                postDelayed(next, 450L)
            }
            Stage.OPEN -> {
                setOpen(true)
                if (!announced) postDelayed(next, 5_000L) // opened by hand; otherwise the warning itself ends it
            }
            Stage.BUBBLE_OUT -> {
                setOpen(false)
                postDelayed(next, 2_500L)
            }
            Stage.HIDDEN -> popOut()
        }
        invalidate()
    }

    private fun advance() = go(
        when (stage) {
            Stage.BUBBLE_IN -> Stage.OPEN
            Stage.OPEN -> Stage.BUBBLE_OUT
            Stage.BUBBLE_OUT, Stage.HIDDEN -> Stage.HIDDEN
        },
    )
}
