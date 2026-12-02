package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.media.MediaLibrary
import dev.drivebridge.app.media.MediaPlaybackState
import dev.drivebridge.app.media.MediaSessionController

/** The phone's music apps in the Media screen: pick an app, then its play queue or its playlists. */
@SuppressLint("ViewConstructor")
class PhoneMusicView(
    private val kit: CarKit,
    private val isAr: Boolean,
    private val controller: MediaSessionController,
    private val iconOf: (String) -> Drawable?,
    private val onOpenApp: (String) -> Unit,
) : LinearLayout(kit.context) {

    private val chips = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val bar = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val heading = kit.sectionLabel("")
    private val back = kit.iconButton(if (isAr) R.drawable.ic_pd_arrow_forward else R.drawable.ic_pd_arrow_back, 40f) { up() }.apply { contentDescription = t("رجوع", "Back") }
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(rows) }

    private var app = ""
    private var apps: List<String> = emptyList()
    private val path = ArrayList<Pair<String?, String>>() // folders open now: id to title
    private var library: List<MediaLibrary.Entry>? = null
    private var loading = false
    private var shownKey: Any? = null

    private fun t(ar: String, en: String) = if (isAr) ar else en

    init {
        orientation = VERTICAL
        setPadding(0, kit.dp(10f), 0, 0)
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(chips) }, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(60f)))
        bar.addView(back)
        bar.addView(heading, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(kit.pill(t("افتح التطبيق", "Open app"), heightDp = 48f) { if (app.isNotBlank()) onOpenApp(app) })
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(48f)))
        addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun bind(m: MediaPlaybackState) {
        if (apps.isEmpty()) {
            apps = controller.library.apps().sortedByDescending { it == m.lastPackage }
            if (apps.isEmpty() && m.packageName.isNotBlank()) apps = listOf(m.packageName)
        }
        if (app.isBlank()) (m.packageName.ifBlank { m.lastPackage }).ifBlank { apps.firstOrNull().orEmpty() }.takeIf { it.isNotBlank() }?.let { choose(it) }
        val key = listOf(app, apps, path.lastOrNull()?.first, library, loading, if (path.isEmpty() && m.packageName == app) m.queue to m.activeQueueId else null)
        if (key == shownKey) return
        shownKey = key
        renderChips()
        renderRows(m)
    }

    private fun choose(pkg: String) {
        app = pkg
        path.clear()
        load { controller.library.connect(pkg) { c -> if (c == null) loaded(null) else controller.library.children(null, ::loaded) } }
    }

    private fun load(start: () -> Unit) {
        loading = true
        library = null
        start()
    }

    private fun loaded(list: List<MediaLibrary.Entry>?) {
        loading = false
        library = list
    }

    private fun up() {
        path.removeLastOrNull() ?: return
        load { controller.library.children(path.lastOrNull()?.first, ::loaded) }
    }

    private fun open(e: MediaLibrary.Entry) {
        if (e.folder) {
            path += e.id to e.title
            load { controller.library.children(e.id, ::loaded) }
        } else {
            controller.playFrom(app, e.id)
        }
    }

    private fun renderChips() {
        chips.removeAllViews()
        apps.forEach { pkg ->
            chips.addView(FrameLayout(context).apply {
                background = if (pkg == app) kit.rounded(Color.argb(60, 255, 255, 255), 16f, kit.accent) else null
                contentDescription = pkg
                addView(ImageView(context).apply { setImageDrawable(iconOf(pkg)) }, FrameLayout.LayoutParams(kit.dp(44f), kit.dp(44f), Gravity.CENTER))
                setOnClickListener { choose(pkg) }
            }, LayoutParams(kit.dp(56f), kit.dp(56f)).apply { marginEnd = kit.dp(8f) })
        }
    }

    private fun renderRows(m: MediaPlaybackState) {
        back.visibility = if (path.isEmpty()) View.GONE else View.VISIBLE
        rows.removeAllViews()
        scroll.scrollTo(0, 0)
        heading.text = path.lastOrNull()?.second ?: controller.appLabel(app)
        val queue = if (path.isEmpty() && m.packageName == app) m.queue else emptyList()
        if (queue.isNotEmpty()) {
            rows.addView(kit.sectionLabel(t("قائمة التشغيل الحالية", "Playing now")))
            queue.take(60).forEach { q -> rows.addView(row(q.title, q.subtitle, R.drawable.ic_pd_music, q.id == m.activeQueueId) { controller.skipTo(q.id) }) }
        }
        val list = library
        when {
            loading -> rows.addView(note(t("جارٍ التحميل…", "Loading…")))
            !list.isNullOrEmpty() -> {
                if (path.isEmpty()) rows.addView(kit.sectionLabel(t("المكتبة", "Library")))
                list.take(80).forEach { e -> rows.addView(row(e.title, e.subtitle, if (e.folder) R.drawable.ic_pd_apps else R.drawable.ic_pd_play, false) { open(e) }) }
            }
            list != null -> rows.addView(note(t("لا يوجد شيء هنا", "Nothing here")))
            queue.isEmpty() -> rows.addView(note(t("هذا التطبيق لا يسمح بعرض قوائمه هنا. شغّله وستظهر قائمة التشغيل الحالية إن أتاحها.", "This app does not share its playlists here. Play it and its current queue appears if it offers one.")))
        }
    }

    private fun note(s: String) = kit.secondary(s, 17f, 4).apply { setPadding(kit.dp(8f), kit.dp(14f), kit.dp(8f), kit.dp(14f)) }

    private fun row(title: String, sub: String, icon: Int, active: Boolean, onClick: () -> Unit): View = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(kit.dp(12f), kit.dp(6f), kit.dp(12f), kit.dp(6f))
        minimumHeight = kit.dp(56f)
        background = kit.rounded(Color.argb(if (active) 60 else 26, 255, 255, 255), 16f, if (active) kit.accent else null)
        addView(ImageView(context).apply { setImageResource(icon); setColorFilter(if (active) kit.accent else Color.parseColor(Tokens.TEXT_2)) },
            LayoutParams(kit.dp(22f), kit.dp(22f)).apply { marginEnd = kit.dp(12f) })
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(kit.text(title, 18f, bold = active))
            if (sub.isNotBlank()) addView(kit.secondary(sub, 15f, 1))
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        setOnClickListener { onClick() }
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = kit.dp(6f) }
    }
}
