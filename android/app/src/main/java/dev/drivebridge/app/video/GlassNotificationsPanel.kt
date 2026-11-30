package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.notifications.CarNotification
import dev.drivebridge.app.notifications.NotificationBridge
import dev.drivebridge.app.safety.RoadSafetyEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * iOS-style "liquid glass" notification centre: grouped by app, translucent layered cards with a
 * specular rim, swipe to dismiss, and "Read aloud" for hands-free listening while driving.
 */
@SuppressLint("ViewConstructor")
class GlassNotificationsPanel(
    private val kit: CarKit,
    private val isAr: Boolean,
    private val onVoiceReply: (CarNotification) -> Unit,
    private val onTypeReply: (CarNotification) -> Unit,
    private val onBanner: (String) -> Unit,
) : FrameLayout(kit.context) {

    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val scroll = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        setPadding(0, 0, 0, kit.dp(24f))
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private val empty = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }
    private var lastHash = 0

    init {
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(empty, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER))
    }

    private fun t(ar: String, en: String) = if (isAr) ar else en

    fun bind(items: List<CarNotification>, quickReplies: List<String>, accessEnabled: Boolean, dictation: String?) {
        val hash = items.hashCode() * 31 + quickReplies.hashCode() + (dictation?.hashCode() ?: 0) + if (accessEnabled) 1 else 0
        if (hash == lastHash) return
        lastHash = hash
        list.removeAllViews()

        if (!accessEnabled) {
            showEmpty(R.drawable.ic_pd_warning, t("قراءة الإشعارات مقفولة", "Notification access is off"),
                t("من الموبايل: الإعداد ← اسمح بقراءة الإشعارات، عشان رسايل واتساب وتليجرام تظهر هنا.",
                    "On the phone: Setup → allow notification access, so WhatsApp and Telegram messages show here."))
            return
        }
        if (items.isEmpty() && dictation == null) {
            showEmpty(R.drawable.ic_pd_bell, t("لا توجد رسائل جديدة حالياً", "No new messages"),
                t("الرسايل الجديدة هتظهر هنا وفوق الشاشة.", "New messages appear here and at the top of the screen."))
            return
        }
        empty.visibility = View.GONE
        scroll.visibility = View.VISIBLE

        list.addView(kit.text(t("الإشعارات", "Notifications"), 22f, bold = true).apply {
            setPadding(kit.dp(6f), 0, kit.dp(6f), kit.dp(10f))
        })
        if (dictation != null) {
            list.addView(kit.text("🎙 " + dictation.ifBlank { t("بسمعك…", "Listening…") }, 15f, kit.accent).apply {
                setPadding(kit.dp(14f), kit.dp(10f), kit.dp(14f), kit.dp(10f))
                background = glassCard(this)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = kit.dp(10f) })
        }

        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        items.groupBy { it.appName }.forEach { (appName, group) ->
            // Group header: app icon badge + name + count
            list.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(kit.dp(6f), kit.dp(6f), kit.dp(6f), kit.dp(6f))
                group.first().appIcon?.let { icon ->
                    addView(ImageView(context).apply { setImageBitmap(icon) }, LinearLayout.LayoutParams(kit.dp(20f), kit.dp(20f)).apply { marginEnd = kit.dp(8f) })
                }
                addView(kit.text(appName.uppercase(Locale.getDefault()), 12f, Color.parseColor(Tokens.TEXT_2), bold = true).apply { letterSpacing = 0.06f },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (group.size > 1) addView(kit.text("${group.size}", 12f, Color.parseColor(Tokens.TEXT_2)))
            })
            group.forEach { n -> list.addView(card(n, quickReplies, timeFmt)) }
        }
    }

    private fun showEmpty(icon: Int, title: String, body: String) {
        scroll.visibility = View.GONE
        empty.visibility = View.VISIBLE
        empty.removeAllViews()
        // Frosted glass badge holding the icon, centred in the panel.
        val badge = FrameLayout(context).apply {
            background = kit.glassBg(this, 40f, strong = true)
            addView(ImageView(context).apply {
                setImageResource(icon)
                setColorFilter(Color.parseColor(Tokens.TEXT_2))
            }, LayoutParams(kit.dp(34f), kit.dp(34f), Gravity.CENTER))
        }
        empty.addView(badge, LinearLayout.LayoutParams(kit.dp(80f), kit.dp(80f)))
        empty.addView(kit.text(title, 18f, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, kit.dp(16f), 0, kit.dp(4f)) })
        empty.addView(kit.secondary(body, 14f, 3).apply { gravity = Gravity.CENTER; maxWidth = kit.dp(360f) })
    }

    /** Layered glass: blurred wallpaper + white vertical sheen (14% → 5%) + specular rim. */
    private fun glassCard(host: View): android.graphics.drawable.Drawable {
        val sheen = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(36, 255, 255, 255), Color.argb(13, 255, 255, 255))).apply {
            cornerRadius = kit.dpF(20f)
        }
        return LayerDrawable(arrayOf(kit.glassBg(host, 20f), sheen))
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun card(n: CarNotification, quickReplies: List<String>, fmt: SimpleDateFormat): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCard(this)
            elevation = kit.dpF(6f)
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            setPadding(kit.dp(16f), kit.dp(12f), kit.dp(16f), kit.dp(12f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = kit.dp(10f)
            }
        }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(kit.text(n.sender, 16f, bold = true), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(kit.text(fmt.format(Date(n.timestampMs)), 13f, Color.parseColor(Tokens.TEXT_2)))
        card.addView(top)
        card.addView(kit.text(n.message, 15f, Color.parseColor(Tokens.TEXT), lines = 3).apply { setPadding(0, kit.dp(4f), 0, kit.dp(10f)) })

        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        actions.addView(action(R.drawable.ic_pd_speaker, t("قراءة صوتية", "Read aloud"), true) {
            RoadSafetyEngine.readAloud(if (isAr) "${n.sender} بيقول: ${n.message}" else "${n.sender} says: ${n.message}")
        })
        if (n.canDirectReply) {
            actions.addView(action(R.drawable.ic_pd_mic, t("رد صوتي", "Voice"), false) { onVoiceReply(n) })
            actions.addView(action(R.drawable.ic_pd_message, t("كتابة", "Type"), false) { onTypeReply(n) })
        }
        actions.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        actions.addView(kit.iconButton(R.drawable.ic_pd_close, 36f) { NotificationBridge.dismiss(n.key) })
        card.addView(actions)

        if (n.canDirectReply && quickReplies.isNotEmpty()) {
            val quick = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, kit.dp(8f), 0, 0) }
            quickReplies.take(3).forEach { qr ->
                quick.addView(kit.text(qr, 13f).apply {
                    gravity = Gravity.CENTER
                    setPadding(kit.dp(10f), 0, kit.dp(10f), 0)
                    background = kit.rounded(Color.argb(30, 255, 255, 255), 16f)
                    setOnClickListener {
                        val ok = NotificationBridge.sendDirectReply(context, n.key, qr)
                        onBanner(if (ok) t("اتبعت الرد", "Reply sent") else t("مقدرتش أبعت الرد", "Couldn't send"))
                    }
                }, LinearLayout.LayoutParams(0, kit.dp(36f), 1f).apply { marginEnd = kit.dp(6f) })
            }
            card.addView(quick)
        }

        // Swipe sideways to dismiss.
        var downX = 0f
        card.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; true }
                MotionEvent.ACTION_MOVE -> { v.translationX = e.rawX - downX; v.alpha = 1f - (abs(v.translationX) / v.width).coerceIn(0f, 0.7f); true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (abs(v.translationX) > v.width * 0.33f) {
                        v.animate().translationX(if (v.translationX > 0) v.width.toFloat() else -v.width.toFloat()).alpha(0f).setDuration(160)
                            .withEndAction { NotificationBridge.dismiss(n.key) }.start()
                    } else {
                        v.animate().translationX(0f).alpha(1f).setDuration(160).start()
                    }
                    true
                }
                else -> false
            }
        }
        return card
    }

    private fun action(icon: Int, label: String, primary: Boolean, onClick: () -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(kit.dp(12f), 0, kit.dp(14f), 0)
        background = if (primary) kit.rounded(kit.accent, 18f) else kit.rounded(Color.argb(40, 255, 255, 255), 18f)
        val tint = if (primary) kit.onAccent else Color.WHITE
        addView(ImageView(context).apply { setImageResource(icon); setColorFilter(tint) }, LinearLayout.LayoutParams(kit.dp(18f), kit.dp(18f)).apply { marginEnd = kit.dp(6f) })
        addView(kit.text(label, 13f, tint, bold = true))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, kit.dp(38f)).apply { marginEnd = kit.dp(8f) }
        setOnClickListener { onClick() }
    }
}
