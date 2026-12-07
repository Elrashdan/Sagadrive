package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.graphics.Color
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.media.MediaPlaybackState
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.radio.RadioState
import dev.drivebridge.app.radio.RadioStation
import dev.drivebridge.app.video.keyboard.DashboardKeyboardController
import dev.drivebridge.app.video.keyboard.KeyboardActionKind
import dev.drivebridge.app.video.keyboard.KeyboardInputMode

/**
 * Media screen: now playing on the start side; on the end side radio stations (favourites, Egyptian
 * presets, live Radio Browser search, custom stream URL) or the phone's music apps.
 */
@SuppressLint("ViewConstructor")
class CarMediaPanel(
    private val kit: CarKit,
    private val isAr: Boolean,
    private val keyboard: DashboardKeyboardController,
    private val onVolume: (Boolean) -> Unit,
    private val volumeText: () -> String,
    private val phone: MediaSessionController,
    iconOf: (String) -> android.graphics.drawable.Drawable?,
    private val onOpenApp: (String) -> Unit,
    private val onBanner: (String) -> Unit,
) : LinearLayout(kit.context) {

    private val logo = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val name = kit.text("", 22f, bold = true)
    private val now = kit.secondary("", 17f, 2)
    private val eq = EqualizerBarsView(context)
    private val playBtn: ImageView
    private val favBtn: ImageView
    private val closeBtn: ImageView
    private val glyph = ImageView(context)
    private val stationsCol = LinearLayout(context).apply { orientation = VERTICAL }
    private val phoneMusic = PhoneMusicView(kit, isAr, phone, iconOf, onOpenApp)
    private val sourceBar: LinearLayout
    private val radio: Boolean get() = DashboardPrefs.current.mediaSourceRadio
    private var barRadio = radio
    private val vol = kit.text("", 18f, bold = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }
    private val listTitle = kit.sectionLabel("")
    private val grid = GridLayout(context).apply { columnCount = 2 }
    private val search: EditText
    private var results: List<RadioStation>? = null
    private var lastKey = ""

    private fun t(ar: String, en: String) = if (isAr) ar else en

    init {
        orientation = HORIZONTAL

        // ---- Now playing
        lateinit var art: FrameLayout
        // A short screen (the Tesla-like bottom bar takes room, or large text): the cover shrinks, then goes, so the
        // buttons at the bottom are never cut off (owner 2026-12-07).
        val np = object : LinearLayout(context) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                val full = kit.dp(112f)
                art.visibility = View.VISIBLE
                eq.visibility = View.VISIBLE
                (art.layoutParams as LayoutParams).let { it.width = full; it.height = full }
                super.onMeasure(widthSpec, heightSpec)
                if (MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED) return
                var need = paddingTop + paddingBottom
                for (i in 0 until childCount) {
                    val c = getChildAt(i)
                    if (c.visibility == View.GONE) continue
                    val lp = c.layoutParams as LayoutParams
                    if (lp.weight > 0f) continue
                    need += c.measuredHeight + lp.topMargin + lp.bottomMargin
                }
                val over = need - MeasureSpec.getSize(heightSpec)
                if (over <= 0) return
                val size = full - over
                if (size >= kit.dp(56f)) {
                    (art.layoutParams as LayoutParams).let { it.width = size; it.height = size }
                } else {
                    art.visibility = View.GONE
                    if (over - full > 0) eq.visibility = View.GONE
                }
                super.onMeasure(widthSpec, heightSpec)
            }
        }.apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(kit.dp(14f), kit.dp(18f), kit.dp(14f), kit.dp(14f))
        }
        art = FrameLayout(context).apply {
            background = kit.rounded(Color.argb(46, 255, 255, 255), 22f)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            addView(glyph.apply { setColorFilter(Color.parseColor(Tokens.TEXT_3)) },
                FrameLayout.LayoutParams(kit.dp(44f), kit.dp(44f), Gravity.CENTER))
            addView(logo, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        np.addView(art, LayoutParams(kit.dp(112f), kit.dp(112f)))
        np.addView(name.apply { gravity = Gravity.CENTER; setPadding(0, kit.dp(12f), 0, kit.dp(2f)) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        np.addView(now.apply { gravity = Gravity.CENTER }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        np.addView(eq.apply { color = kit.accent }, LayoutParams(kit.dp(44f), kit.dp(22f)).apply { topMargin = kit.dp(10f) })
        np.addView(View(context), LayoutParams(1, 0, 1f))

        // Transport: previous station · play/pause · next station (never mirrored)
        val transport = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        transport.addView(kit.iconButton(R.drawable.ic_pd_prev, 60f) { if (radio) RadioEngine.previous() else phone.previous() }.apply { contentDescription = t("السابق", "Previous") })
        playBtn = kit.iconButton(R.drawable.ic_pd_play, 64f, kit.onAccent, kit.accent) {
            when {
                radio -> RadioEngine.togglePlay()
                phone.state.value.isPlaying -> phone.pause()
                else -> phone.play(onOpenApp)
            }
        }.apply { contentDescription = t("تشغيل أو إيقاف", "Play or pause") }
        transport.addView(playBtn, LayoutParams(kit.dp(64f), kit.dp(64f)).apply { setMargins(kit.dp(18f), 0, kit.dp(18f), 0) })
        transport.addView(kit.iconButton(R.drawable.ic_pd_next, 60f) { if (radio) RadioEngine.next() else phone.next() }.apply { contentDescription = t("التالي", "Next") })
        np.addView(transport)

        // Volume − [speaker 33%] +   ·   favourite   ·   stop
        val bottom = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        bottom.addView(kit.iconButton(R.drawable.ic_pd_vol_down, 46f) { onVolume(false); vol.text = volumeText() }.apply { contentDescription = t("خفض الصوت", "Volume down") })
        bottom.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(vol)
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(kit.iconButton(R.drawable.ic_pd_vol_up, 46f) { onVolume(true); vol.text = volumeText() }.apply { contentDescription = t("رفع الصوت", "Volume up") })
        favBtn = kit.iconButton(R.drawable.ic_pd_star, 46f) {
            RadioEngine.state.value.station?.let { RadioEngine.toggleFavorite(it); lastKey = "" }
        }.apply { contentDescription = t("المفضلة", "Favourite") }
        bottom.addView(favBtn.apply { (layoutParams as LayoutParams).marginStart = kit.dp(4f) })
        closeBtn = kit.iconButton(R.drawable.ic_pd_close, 46f) { RadioEngine.close() }.apply {
            contentDescription = t("إيقاف الراديو", "Stop the radio")
            (layoutParams as LayoutParams).marginStart = kit.dp(8f)
        }
        bottom.addView(closeBtn)
        np.addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(14f) })
        addView(np, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = kit.dp(10f) })

        // ---- Stations
        val stations = LinearLayout(context).apply {
            orientation = VERTICAL
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(kit.dp(12f), kit.dp(12f), kit.dp(12f), 0)
        }
        sourceBar = kit.segmented(listOf(t("الهاتف", "Phone"), t("الراديو", "Radio")), { if (radio) 1 else 0 }) { i ->
            DashboardPrefs.update { it.copy(mediaSourceRadio = i == 1) }
            barRadio = radio
        }
        stations.addView(sourceBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val searchRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        search = EditText(context).apply {
                typeface = CarType.regular(context)
            hint = t("ابحث عن محطة", "Find a station")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor(Tokens.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            showSoftInputOnFocus = false
            background = kit.searchBg(this, 21f)
            setPadding(kit.dp(16f), 0, kit.dp(16f), 0)
        }
        keyboard.attachEditText(search, KeyboardInputMode.SEARCH, KeyboardActionKind.SEARCH, search.hint.toString()) { q -> runSearch(q) }
        searchRow.addView(kit.withMic(search, t("بحث صوتي", "Voice search"), 32f) { keyboard.dictateInto(search) }, LayoutParams(0, kit.dp(42f), 1f))
        searchRow.addView(kit.pill(t("+ رابط", "+ URL")) { askCustomUrl() }.apply {
            (layoutParams as LayoutParams).marginStart = kit.dp(8f)
        })
        stationsCol.addView(searchRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(10f) })
        stationsCol.addView(listTitle.apply { setPadding(kit.dp(6f), kit.dp(12f), kit.dp(6f), kit.dp(4f)) })
        val sc = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, kit.dp(20f))
            addView(grid)
        }
        stationsCol.addView(sc, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        stations.addView(stationsCol, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        stations.addView(phoneMusic, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(stations, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.35f))
    }

    private fun runSearch(q: String) {
        val query = q.trim()
        keyboard.hide()
        if (query.isEmpty()) { results = null; lastKey = ""; return }
        onBanner(t("جارٍ البحث عن «$query»…", "Searching \"$query\"…"))
        RadioEngine.searchAsync(query) { list ->
            results = list
            lastKey = ""
            if (list.isEmpty()) onBanner(t("لم يُعثر على محطات بهذا الاسم", "No stations found"))
        }
    }

    private fun askCustomUrl() {
        keyboard.openCallbackSession(
            initialText = "https://",
            hint = t("رابط البث (mp3 / aac / m3u8)", "Stream URL (mp3 / aac / m3u8)"),
            inputMode = KeyboardInputMode.URL,
            actionKind = KeyboardActionKind.GO,
            onSubmit = { url ->
                if (url.startsWith("http")) {
                    val st = RadioEngine.customStation("", url)
                    RadioEngine.toggleFavorite(st)
                    RadioEngine.play(st)
                    lastKey = ""
                }
            },
        )
    }

    fun bind(state: RadioState, media: MediaPlaybackState) {
        if (barRadio != radio) { // switched from the card: show it on the bar too
            barRadio = radio
            kit.renderSegmented(sourceBar, if (radio) 1 else 0)
        }
        stationsCol.visibility = if (radio) View.VISIBLE else View.GONE
        phoneMusic.visibility = if (radio) View.GONE else View.VISIBLE
        favBtn.visibility = if (radio) View.VISIBLE else View.GONE
        closeBtn.visibility = favBtn.visibility
        glyph.setImageResource(if (radio) R.drawable.ic_pd_radio else R.drawable.ic_pd_music)
        if (radio) bindRadio(state) else bindPhone(media)
    }

    private fun bindPhone(m: MediaPlaybackState) {
        name.text = when {
            m.needsNotificationAccess -> t("فعّل قراءة الإشعارات", "Turn on notification access")
            m.hasActiveSession -> m.title.ifBlank { m.appName }
            else -> m.lastTitle.ifBlank { t("لا يوجد تشغيل", "Not playing") }
        }
        now.text = if (m.hasActiveSession) listOf(m.artist, m.appName).filter { it.isNotBlank() }.joinToString(" · ")
        else listOf(m.lastArtist, m.lastApp).filter { it.isNotBlank() }.joinToString(" · ")
        logo.tag = m.albumArt ?: "phone" // anything but a station's address, so a late logo is not drawn here
        logo.setImageBitmap(m.albumArt)
        eq.color = kit.accent
        eq.playing = m.isPlaying
        playBtn.setImageResource(if (m.isPlaying) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
        vol.text = volumeText()
        phoneMusic.bind(m)
    }

    private fun bindRadio(state: RadioState) {
        val st = state.station
        name.text = st?.name ?: t("راديو الإنترنت", "Internet radio")
        now.text = when {
            state.error == "NOT_FOUND" -> t("المحطة غير متاحة الآن، جرّب غيرها", "Station unavailable, try another")
            state.error != null -> t("توقف البث. اضغط تشغيل مرة أخرى", "Stream stopped. Tap play to retry")
            state.isBuffering -> t("جارٍ التحميل…", "Buffering…")
            state.nowPlaying.isNotBlank() -> state.nowPlaying
            st == null -> t("اختر محطة من القائمة", "Pick a station from the list")
            else -> if (state.isPlaying) t("على الهواء", "Live") else t("متوقف", "Paused")
        }
        if (logo.tag != st?.logoUrl) LogoLoader.load(st?.logoUrl.orEmpty(), logo)
        eq.color = kit.accent
        eq.playing = state.isPlaying
        playBtn.setImageResource(if (state.isPlaying) R.drawable.ic_pd_pause else R.drawable.ic_pd_play)
        val fav = st != null && RadioEngine.isFavorite(st.id)
        favBtn.setImageResource(if (fav) R.drawable.ic_pd_star_filled else R.drawable.ic_pd_star)
        favBtn.setColorFilter(if (fav) kit.accent else Color.WHITE)
        vol.text = volumeText()

        val shown = results ?: (state.favorites + RadioEngine.presets.filterNot { p -> state.favorites.any { it.id == p.id } })
        val key = shown.joinToString { it.id } + "|" + st?.id + state.favorites.size + (results != null)
        if (key == lastKey) return
        lastKey = key
        listTitle.text = if (results != null) t("نتائج البحث (${shown.size})", "Results (${shown.size})") else t("المفضلة والمحطات المصرية", "Favourites & Egyptian stations")
        grid.removeAllViews()
        shown.take(48).forEach { s -> grid.addView(tile(s, s.id == st?.id), GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) }) }
    }

    private fun tile(s: RadioStation, playing: Boolean): View = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(kit.dp(8f), 0, kit.dp(8f), 0)
        background = if (playing) kit.rounded(Color.argb(60, 255, 255, 255), 16f, kit.accent) else kit.rounded(Color.argb(26, 255, 255, 255), 16f)
        val img = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = kit.rounded(Color.argb(46, 255, 255, 255), 10f)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        addView(img, LayoutParams(kit.dp(38f), kit.dp(38f)).apply { marginEnd = kit.dp(8f) })
        LogoLoader.load(s.logoUrl, img)
        addView(TextView(context).apply {
                typeface = CarType.regular(context)
            text = s.name
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (RadioEngine.isFavorite(s.id)) addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_pd_star_filled); setColorFilter(kit.accent)
        }, LayoutParams(kit.dp(14f), kit.dp(14f)))
        setOnClickListener {
            DashboardPrefs.update { it.copy(mediaSourceRadio = true) }
            RadioEngine.play(s)
        }
        setOnLongClickListener {
            RadioEngine.toggleFavorite(s)
            onBanner(if (RadioEngine.isFavorite(s.id)) t("أُضيفت إلى المفضلة", "Added to favourites") else t("أُزيلت من المفضلة", "Removed from favourites"))
            lastKey = ""
            true
        }
    }.let { inner ->
        FrameLayout(context).apply {
            setPadding(kit.dp(4f), kit.dp(4f), kit.dp(4f), kit.dp(4f))
            addView(inner, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, kit.dp(58f)))
        }
    }
}
