package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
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
            showEmpty(R.drawable.ic_pd_warning, t("قراءة الإشعارات متوقفة", "Notification access is off"),
                t("من الهاتف: الإعداد ← اسمح بقراءة الإشعارات لتظهر هنا رسائل واتساب وتليجرام.",
                    "On the phone: Setup → allow notification access, so WhatsApp and Telegram messages show here."))
            return
        }
        if (items.isEmpty() && dictation == null) {
            showEmpty(R.drawable.ic_pd_bell, t("لا توجد رسائل جديدة حاليًا", "No new messages"),
                t("تظهر الرسائل الجديدة هنا وفي أعلى الشاشة.", "New messages appear here and at the top of the screen."))
            return
        }
        empty.visibility = View.GONE
        scroll.visibility = View.VISIBLE

        list.addView(kit.text(t("الرسائل", "Messages"), 26f, bold = true).apply {
            setPadding(kit.dp(6f), 0, kit.dp(6f), kit.dp(10f))
        })
        if (dictation != null) {
            list.addView(kit.text("🎙 " + dictation.ifBlank { t("جارٍ الاستماع…", "Listening…") }, 15f, kit.accent).apply {
                setPadding(kit.dp(14f), kit.dp(10f), kit.dp(14f), kit.dp(10f))
                background = glassCard(this)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = kit.dp(10f) })
        }

        val timeFmt = SimpleDateFormat(dev.drivebridge.app.dashboard.DashboardPrefs.clockPattern, Locale.US)
        items.groupBy { it.appName }.forEach { (appName, group) ->
            // Group header: app icon badge + name + count
            list.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(kit.dp(6f), kit.dp(6f), kit.dp(6f), kit.dp(6f))
                group.first().appIcon?.let { icon ->
                    addView(ImageView(context).apply { setImageBitmap(icon) }, LinearLayout.LayoutParams(kit.dp(28f), kit.dp(28f)).apply { marginEnd = kit.dp(10f) })
                }
                addView(kit.text(appName, 16f, Color.parseColor(Tokens.TEXT_2), bold = true).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (group.size > 1) addView(kit.text("${group.size}", 16f, Color.parseColor(Tokens.TEXT_2)))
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
            background = kit.glassBg(this, 40f, soft = true)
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
        return LayerDrawable(arrayOf(kit.glassBg(host, 28f, soft = true), sheen))
    }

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
        // Line up with the screen's side even when the name is Latin ("011 offers") or the text starts with digits (owner photo 2026-12-03).
        top.addView(kit.text(n.sender, 21f, bold = true).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = kit.dp(12f) })
        top.addView(kit.text("⁨" + fmt.format(Date(n.timestampMs)) + "⁩", 16f, Color.parseColor(Tokens.TEXT_2)))
        card.addView(top)
        card.addView(kit.text(n.message, 19f, Color.parseColor(Tokens.TEXT), lines = 4).apply {
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            if (dev.drivebridge.app.safety.RoadSafetyEngine.isArabic(n.message)) textDirection = View.TEXT_DIRECTION_RTL
            setPadding(0, kit.dp(4f), 0, kit.dp(10f))
        })

        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        actions.addView(action(R.drawable.ic_pd_speaker, t("قراءة صوتية", "Read aloud"), true) {
            RoadSafetyEngine.readAloud(dev.drivebridge.app.notifications.MessageSpeech.spoken(n.sender, n.message, RoadSafetyEngine.isArabic(n.message)))
        })
        if (n.canDirectReply) {
            actions.addView(action(R.drawable.ic_pd_mic, t("رد صوتي", "Voice"), false) { onVoiceReply(n) })
            actions.addView(action(R.drawable.ic_pd_message, t("كتابة", "Type"), false) { onTypeReply(n) })
        } else {
            actions.addView(kit.secondary(t("هذا الإشعار لا يسمح بالرد", "This notification can't be replied to"), 15f, 1))
        }
        actions.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        actions.addView(kit.iconButton(R.drawable.ic_pd_close, 50f) { NotificationBridge.dismiss(n.key) }.apply { contentDescription = if (isAr) "إخفاء الإشعار" else "Dismiss" })
        card.addView(actions)

        if (n.canDirectReply && quickReplies.isNotEmpty()) {
            val quick = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, kit.dp(8f), 0, 0) }
            quickReplies.take(3).forEach { qr ->
                quick.addView(kit.text(qr, 16f).apply {
                    gravity = Gravity.CENTER
                    setPadding(kit.dp(10f), 0, kit.dp(10f), 0)
                    background = kit.rounded(Color.argb(30, 255, 255, 255), 24f)
                    setOnClickListener {
                        val ok = NotificationBridge.sendDirectReply(context, n.key, qr)
                        onBanner(if (ok) t("تم إرسال الرد", "Reply sent") else t("تعذر إرسال الرد", "Couldn't send"))
                    }
                }, LinearLayout.LayoutParams(0, kit.dp(48f), 1f).apply { marginEnd = kit.dp(8f) })
            }
            card.addView(quick)
        }

        card.swipeToDismiss { NotificationBridge.dismiss(n.key) }
        return card
    }

    private fun action(icon: Int, label: String, primary: Boolean, onClick: () -> Unit): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(kit.dp(12f), 0, kit.dp(14f), 0)
        background = if (primary) kit.rounded(kit.accent, 25f) else kit.rounded(Color.argb(40, 255, 255, 255), 25f)
        val tint = if (primary) kit.onAccent else Color.WHITE
        addView(ImageView(context).apply { setImageResource(icon); setColorFilter(tint) }, LinearLayout.LayoutParams(kit.dp(22f), kit.dp(22f)).apply { marginEnd = kit.dp(8f) })
        addView(kit.text(label, 17f, tint, bold = true))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, kit.dp(50f)).apply { marginEnd = kit.dp(8f) }
        setOnClickListener { onClick() }
    }
}
