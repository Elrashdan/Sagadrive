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
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.radio.RadioEngine
import dev.drivebridge.app.radio.RadioState
import dev.drivebridge.app.radio.RadioStation
import dev.drivebridge.app.video.keyboard.DashboardKeyboardController
import dev.drivebridge.app.video.keyboard.KeyboardActionKind
import dev.drivebridge.app.video.keyboard.KeyboardInputMode

/**
 * Media & Internet Radio screen: now playing on the start side, stations (favourites, Egyptian
 * presets, live Radio Browser search, custom stream URL) on the end side.
 */
@SuppressLint("ViewConstructor")
class CarMediaPanel(
    private val kit: CarKit,
    private val isAr: Boolean,
    private val keyboard: DashboardKeyboardController,
    private val onVolume: (Boolean) -> Unit,
    private val volumeText: () -> String,
    private val onBanner: (String) -> Unit,
) : LinearLayout(kit.context) {

    private val logo = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val name = kit.text("", 22f, bold = true)
    private val now = kit.secondary("", 14f, 2)
    private val eq = EqualizerBarsView(context)
    private val playBtn: ImageView
    private val favBtn: ImageView
    private val vol = kit.text("", 15f, bold = true).apply { gravity = Gravity.CENTER; textDirection = View.TEXT_DIRECTION_LTR }
    private val listTitle = kit.sectionLabel("")
    private val grid = GridLayout(context).apply { columnCount = 2 }
    private val search: EditText
    private var results: List<RadioStation>? = null
    private var lastKey = ""

    private fun t(ar: String, en: String) = if (isAr) ar else en

    init {
        orientation = HORIZONTAL

        // ---- Now playing
        val np = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = kit.glassBg(this, 24f)
            setPadding(kit.dp(14f), kit.dp(18f), kit.dp(14f), kit.dp(14f))
        }
        val art = FrameLayout(context).apply {
            background = kit.rounded(Color.parseColor("#2C2C2E"), 22f)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_radio); setColorFilter(Color.parseColor(Tokens.TEXT_3)) },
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
        transport.addView(kit.iconButton(R.drawable.ic_pd_prev, 52f) { RadioEngine.previous() })
        playBtn = kit.iconButton(R.drawable.ic_pd_play, 64f, kit.onAccent, kit.accent) { RadioEngine.togglePlay() }
        transport.addView(playBtn, LayoutParams(kit.dp(64f), kit.dp(64f)).apply { setMargins(kit.dp(18f), 0, kit.dp(18f), 0) })
        transport.addView(kit.iconButton(R.drawable.ic_pd_next, 52f) { RadioEngine.next() })
        np.addView(transport)

        // Volume − [speaker 33%] +   ·   favourite   ·   stop
        val bottom = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_LTR }
        bottom.addView(kit.iconButton(R.drawable.ic_pd_vol_down, 38f) { onVolume(false); vol.text = volumeText() })
        bottom.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_speaker); setColorFilter(Color.parseColor(Tokens.TEXT_2)) },
                LayoutParams(kit.dp(18f), kit.dp(18f)).apply { marginEnd = kit.dp(4f) })
            addView(vol)
        }, LayoutParams(kit.dp(66f), LayoutParams.WRAP_CONTENT))
        bottom.addView(kit.iconButton(R.drawable.ic_pd_vol_up, 38f) { onVolume(true); vol.text = volumeText() })
        bottom.addView(View(context), LayoutParams(0, 1, 1f))
        favBtn = kit.iconButton(R.drawable.ic_pd_star, 38f) {
            RadioEngine.state.value.station?.let { RadioEngine.toggleFavorite(it); lastKey = "" }
        }
        bottom.addView(favBtn)
        bottom.addView(kit.iconButton(R.drawable.ic_pd_close, 38f) { RadioEngine.close() }.apply {
            (layoutParams as LayoutParams).marginStart = kit.dp(8f)
        })
        np.addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(14f) })
        addView(np, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = kit.dp(10f) })

        // ---- Stations
        val stations = LinearLayout(context).apply {
            orientation = VERTICAL
            background = kit.glassBg(this, 24f)
            setPadding(kit.dp(12f), kit.dp(12f), kit.dp(12f), 0)
        }
        val searchRow = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        search = EditText(context).apply {
            hint = t("دوّر على محطة (نجوم، قرآن، BBC…)", "Find a station (Nogoum, Quran, BBC…)")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor(Tokens.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            showSoftInputOnFocus = false
            background = kit.rounded(Color.argb(40, 255, 255, 255), 21f)
            setPadding(kit.dp(16f), 0, kit.dp(16f), 0)
        }
        keyboard.attachEditText(search, KeyboardInputMode.SEARCH, KeyboardActionKind.SEARCH, search.hint.toString()) { q -> runSearch(q) }
        searchRow.addView(search, LayoutParams(0, kit.dp(42f), 1f))
        searchRow.addView(kit.pill(t("+ رابط", "+ URL")) { askCustomUrl() }.apply {
            (layoutParams as LayoutParams).marginStart = kit.dp(8f)
        })
        stations.addView(searchRow)
        stations.addView(listTitle.apply { setPadding(kit.dp(6f), kit.dp(12f), kit.dp(6f), kit.dp(4f)) })
        val sc = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, kit.dp(20f))
            addView(grid)
        }
        stations.addView(sc, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(stations, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.35f))
    }

    private fun runSearch(q: String) {
        val query = q.trim()
        keyboard.hide()
        if (query.isEmpty()) { results = null; lastKey = ""; return }
        onBanner(t("بدوّر على «$query»…", "Searching \"$query\"…"))
        RadioEngine.searchAsync(query) { list ->
            results = list
            lastKey = ""
            if (list.isEmpty()) onBanner(t("مالقيتش محطات بالاسم ده", "No stations found"))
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

    fun bind(state: RadioState) {
        val st = state.station
        name.text = st?.name ?: t("راديو الإنترنت", "Internet radio")
        now.text = when {
            state.error == "NOT_FOUND" -> t("المحطة مش متاحة دلوقتي، جرّب غيرها", "Station unavailable, try another")
            state.error != null -> t("البث وقف. دوس تشغيل تاني", "Stream stopped. Tap play to retry")
            state.isBuffering -> t("بيحمّل…", "Buffering…")
            state.nowPlaying.isNotBlank() -> state.nowPlaying
            st == null -> t("اختار محطة من القايمة", "Pick a station from the list")
            else -> if (state.isPlaying) t("على الهوا", "Live") else t("متوقف", "Paused")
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
        listTitle.text = if (results != null) t("نتايج البحث (${shown.size})", "Results (${shown.size})") else t("المفضلة والمحطات المصرية", "Favourites & Egyptian stations")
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
            background = kit.rounded(Color.parseColor("#2C2C2E"), 10f)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        addView(img, LayoutParams(kit.dp(38f), kit.dp(38f)).apply { marginEnd = kit.dp(8f) })
        LogoLoader.load(s.logoUrl, img)
        addView(TextView(context).apply {
            text = s.name
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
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
            onBanner(if (RadioEngine.isFavorite(s.id)) t("اتضافت للمفضلة", "Added to favourites") else t("اتشالت من المفضلة", "Removed from favourites"))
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
