package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import dev.drivebridge.app.R
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.video.keyboard.CarDashboardWebView
import dev.drivebridge.app.video.keyboard.DashboardKeyboardController
import dev.drivebridge.app.video.keyboard.KeyboardActionKind
import dev.drivebridge.app.video.keyboard.KeyboardInputMode

/**
 * Chrome-style multi-tab browser for the car screen: a tab strip (favicon, title, ×, +), a
 * toolbar merged with the active tab (back, forward, reload, omnibox, bookmark star), a thin
 * accent progress line, and a bookmarks bar. The omnibox is always left-to-right so URLs typed
 * on the Arabic keyboard keep their order.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class ChromeBrowserPanel(
    private val kit: CarKit,
    private val isAr: Boolean,
    private val keyboard: DashboardKeyboardController,
    private val videoAllowed: () -> Boolean,
    private val onVideoFullscreen: (Boolean) -> Unit,
    private val onMessage: (String) -> Unit,
) : LinearLayout(kit.context) {

    private class Tab(val web: CarDashboardWebView) {
        var title: String = ""
        var icon: Bitmap? = null
        var desktop: Boolean = false
    }

    private val tabs = ArrayList<Tab>()
    private var active = -1
    private val chromeBg = Color.parseColor("#2B2E33") // toolbar + active tab (one surface)
    private val stripBg = Color.parseColor("#1C1E21")

    private val tabStrip = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.BOTTOM }
    private val webHost = PageHost(context) { widthPx, density -> pageScale(widthPx, density) }
    /** Our own full screen (the video's box stretched over the page) when the site's full screen did not come. */
    private var pseudoHost: FrameLayout? = null
    private var videoHost: FrameLayout? = null
    private var videoCallback: WebChromeClient.CustomViewCallback? = null
    private var browserBars: List<View> = emptyList()
    private val omnibox: EditText
    private val loadBar: ProgressBar
    private val btnBack: ImageView
    private val btnFwd: ImageView
    private val btnStar: ImageView
    private val bookmarksBar = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private val bookmarksScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
    private val prefs = context.getSharedPreferences("car_browser", Context.MODE_PRIVATE)

    /** The driver's zoom (owner 1.27.1: "add a zoom button"), 1 = pages as wide as [PAGE_CSS_WIDTH]. */
    private var zoom: Float = prefs.getFloat("zoom", 1f).coerceIn(ZOOM_STEPS.first(), ZOOM_STEPS.last())

    /**
     * How much the page is shrunk so the site sees about [PAGE_CSS_WIDTH] / [zoom] CSS pixels across, whatever the
     * screen's density. The WebView takes its density from the real display, not from the dashboard: the phone
     * preview (~2.75) gave sites only ~370 px, the phone layout blown up (owner 1.27.1 video).
     */
    private fun pageScale(widthPx: Int, density: Float): Float =
        (widthPx * zoom / (density * PAGE_CSS_WIDTH)).coerceIn(0.25f, 1f)

    private fun stepZoom(dir: Int) {
        val i = ZOOM_STEPS.indexOfFirst { it >= zoom - 0.001f }.coerceAtLeast(0)
        zoom = ZOOM_STEPS[(i + dir).coerceIn(0, ZOOM_STEPS.size - 1)]
        prefs.edit().putFloat("zoom", zoom).apply()
        webHost.requestLayout()
        onMessage((if (isAr) "تكبير الصفحة " else "Page zoom ") + "${(zoom * 100).toInt()}%")
    }

    init {
        orientation = VERTICAL
        // The browser is a left-to-right surface: tabs, arrows and URLs keep Chrome's layout in Arabic too.
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        background = kit.rounded(stripBg, 20f)
        clipToOutline = true
        outlineProvider = android.view.ViewOutlineProvider.BACKGROUND

        // ---- Tab strip
        val stripRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(kit.dp(8f), kit.dp(6f), kit.dp(8f), 0)
        }
        val stripScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(tabStrip) }
        stripRow.addView(stripScroll, LayoutParams(0, kit.dp(40f), 1f))
        stripRow.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_pd_add)
            setColorFilter(Color.parseColor(Tokens.TEXT_2))
            val p = kit.dp(8f); setPadding(p, p, p, p)
            setOnClickListener { newTab("https://www.google.com") }
        }, LayoutParams(kit.dp(40f), kit.dp(40f)))
        addView(stripRow)

        // ---- Toolbar (same colour as the active tab, so they read as one piece)
        val toolbar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(chromeBg)
            setPadding(kit.dp(6f), kit.dp(6f), kit.dp(6f), kit.dp(6f))
        }
        btnBack = toolButton(R.drawable.ic_pd_arrow_back) { current()?.web?.let { if (it.canGoBack()) it.goBack() } }
        btnFwd = toolButton(R.drawable.ic_pd_arrow_forward) { current()?.web?.let { if (it.canGoForward()) it.goForward() } }
        toolbar.addView(btnBack)
        toolbar.addView(btnFwd)
        toolbar.addView(toolButton(R.drawable.ic_pd_refresh) { current()?.web?.reload() })
        omnibox = EditText(context).apply {
                typeface = CarType.regular(context)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor(Tokens.TEXT_2))
            hint = if (isAr) "ابحث في Google أو اكتب عنوانًا" else "Search Google or type a URL"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            showSoftInputOnFocus = false
            // Forced LTR: typing "/" on the Arabic layout must not reorder the URL.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textDirection = View.TEXT_DIRECTION_LTR
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            background = kit.rounded(Color.parseColor("#1C1E21"), 20f)
            setPadding(kit.dp(16f), 0, kit.dp(16f), 0)
        }
        keyboard.attachEditText(
            editText = omnibox,
            inputMode = KeyboardInputMode.URL,
            actionKind = KeyboardActionKind.GO,
            hint = omnibox.hint.toString(),
            onSubmit = { raw -> navigate(raw) },
        )
        toolbar.addView(kit.withMic(omnibox, if (isAr) "بحث صوتي" else "Voice search", 32f) { keyboard.dictateInto(omnibox) }, LayoutParams(0, kit.dp(40f), 1f).apply { setMargins(kit.dp(6f), 0, kit.dp(6f), 0) })
        toolbar.addView(toolButton(R.drawable.ic_pd_remove) { stepZoom(-1) }.apply { contentDescription = if (isAr) "تصغير الصفحة" else "Zoom out" })
        toolbar.addView(toolButton(R.drawable.ic_pd_add) { stepZoom(1) }.apply { contentDescription = if (isAr) "تكبير الصفحة" else "Zoom in" })
        toolbar.addView(toolButton(R.drawable.ic_pd_fullscreen) { requestVideo() }.apply {
            contentDescription = if (isAr) "عرض الفيديو بملء الشاشة" else "Full-screen video"
        })
        btnStar = toolButton(R.drawable.ic_pd_star) { toggleBookmark() }
        toolbar.addView(btnStar)
        addView(toolbar)

        loadBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(kit.accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(chromeBg)
            visibility = View.INVISIBLE
        }
        addView(loadBar, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(3f)).apply { topMargin = -kit.dp(1f) })

        bookmarksScroll.addView(bookmarksBar)
        bookmarksScroll.setBackgroundColor(chromeBg)
        bookmarksScroll.setPadding(kit.dp(8f), 0, kit.dp(8f), kit.dp(4f))
        addView(bookmarksScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        renderBookmarks()

        addView(webHost, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun toolButton(res: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(res)
        setColorFilter(Color.WHITE)
        val p = kit.dp(10f); setPadding(p, p, p, p)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.TRANSPARENT) }
        layoutParams = LayoutParams(kit.dp(44f), kit.dp(44f))
        setOnClickListener { onClick() }
    }

    // ------------------------------------------------------------------ full-screen video

    /**
     * Toolbar button: the video fills the browser inside the page. No touch is faked any more: the old fake tap in
     * the middle of the page paused and played YouTube (owner 1.27.1 video).
     */
    private fun requestVideo() {
        val web = current()?.web ?: return
        if (pseudoHost != null) { exitVideo(); return }
        pseudoFullscreen(web) { onMessage(if (isAr) "لا يوجد فيديو في هذه الصفحة" else "No video on this page") }
    }

    private fun pseudoFullscreen(web: WebView, noVideo: () -> Unit = {}) {
        if (!videoAllowed()) return
        web.evaluateJavascript(PSEUDO_FS_JS) { ok ->
            if (ok != "true") { noVideo(); return@evaluateJavascript }
            if (pseudoHost != null) return@evaluateJavascript
            keyboard.hide()
            browserBars = (0 until childCount).map { getChildAt(it) }.filter { it !== webHost && it.visibility == View.VISIBLE }
            browserBars.forEach { it.visibility = View.GONE }
            pseudoHost = FrameLayout(context).apply {
                addView(toolButton(R.drawable.ic_pd_arrow_back) { exitVideo() }.apply {
                    contentDescription = if (isAr) "الخروج من ملء الشاشة" else "Exit full screen"
                    val p = kit.dp(13f); setPadding(p, p, p, p)
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(190, 20, 22, 26)) }
                }, FrameLayout.LayoutParams(kit.dp(54f), kit.dp(54f), Gravity.CENTER_VERTICAL or Gravity.LEFT).apply { leftMargin = kit.dp(12f) })
            }.also { webHost.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.LEFT)) }
            onVideoFullscreen(true)
        }
    }

    /**
     * The site's player asked for full screen. Its own full-screen view came out black (owner 1.27.1 video: a
     * separate video surface under the dashboard's scaling), so it is refused and the video is stretched inside the
     * page instead, which draws like the rest of the page. Pressed again while stretched, it goes back.
     */
    private fun enterVideo(@Suppress("UNUSED_PARAMETER") video: View, callback: WebChromeClient.CustomViewCallback) {
        val web = current()?.web
        post { runCatching { callback.onCustomViewHidden() } }
        if (web == null) return
        if (pseudoHost != null) { exitVideo(); return }
        postDelayed({ if (current()?.web === web) pseudoFullscreen(web) }, 200L)
    }

    /** The old way (the site's own full-screen view in our box); kept for a player that cannot be stretched. */
    @Suppress("unused")
    private fun enterNativeVideo(video: View, callback: WebChromeClient.CustomViewCallback) {
        if (videoHost != null || !videoAllowed()) {
            callback.onCustomViewHidden()
            return
        }
        keyboard.hide()
        // The page stays visible underneath: hiding its WebView would pause the video.
        browserBars = (0 until childCount).map { getChildAt(it) }.filter { it !== webHost && it.visibility == View.VISIBLE }
        browserBars.forEach { it.visibility = View.GONE }
        videoCallback = callback
        videoHost = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(video, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(toolButton(R.drawable.ic_pd_arrow_back) { exitVideo() }.apply {
                contentDescription = if (isAr) "الخروج من ملء الشاشة" else "Exit full screen"
                val p = kit.dp(13f); setPadding(p, p, p, p)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(190, 20, 22, 26)) }
            }, FrameLayout.LayoutParams(kit.dp(54f), kit.dp(54f), Gravity.CENTER_VERTICAL or Gravity.LEFT).apply { leftMargin = kit.dp(12f) }) // the corners hold the players' own buttons
        }.also { webHost.addView(it, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)) }
        onVideoFullscreen(true)
    }

    /** Back to the page; the video keeps playing there. False when no video was full screen. */
    fun exitVideo(): Boolean {
        pseudoHost?.let { p ->
            pseudoHost = null
            webHost.removeView(p)
            current()?.web?.evaluateJavascript(UNDO_PSEUDO_FS_JS, null)
            browserBars.forEach { it.visibility = View.VISIBLE }
            onVideoFullscreen(false)
            return true
        }
        val host = videoHost ?: return false
        videoHost = null
        host.removeAllViews()
        webHost.removeView(host)
        browserBars.forEach { it.visibility = View.VISIBLE }
        videoCallback?.onCustomViewHidden()
        videoCallback = null
        onVideoFullscreen(false)
        return true
    }

    private fun current(): Tab? = tabs.getOrNull(active)

    // ------------------------------------------------------------------ public API

    /** Opens [url] in the current tab (or a new one). [desktop] = desktop site (Spotify, Anghami…). */
    fun open(url: String, desktop: Boolean = false, inNewTab: Boolean = false) {
        if (tabs.isEmpty() || inNewTab) newTab(url, desktop) else {
            val t = current() ?: return
            if (t.desktop != desktop) { t.desktop = desktop; applyUa(t) }
            navigate(url)
        }
    }

    fun ensureTab() {
        if (tabs.isEmpty()) newTab("https://www.google.com")
    }

    fun canGoBack(): Boolean = current()?.web?.canGoBack() == true
    fun goBack() { current()?.web?.goBack() }

    fun pauseAll() {
        tabs.forEach { runCatching { it.web.stopLoading() } }
    }

    // ------------------------------------------------------------------ tabs

    private fun newTab(url: String, desktop: Boolean = false) {
        if (tabs.size >= 6) closeTab(0)
        val web = buildWebView()
        val tab = Tab(web).apply { this.desktop = desktop }
        tabs.add(tab)
        applyUa(tab)
        webHost.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        select(tabs.size - 1)
        navigate(url)
    }

    private fun closeTab(i: Int) {
        val t = tabs.getOrNull(i) ?: return
        exitVideo()
        runCatching { t.web.stopLoading(); t.web.destroy() }
        webHost.removeView(t.web)
        tabs.removeAt(i)
        if (tabs.isEmpty()) { active = -1; newTab("https://www.google.com"); return }
        select(active.coerceAtMost(tabs.size - 1).let { if (i < active) it - 1 else it }.coerceIn(0, tabs.size - 1))
    }

    private fun select(i: Int) {
        exitVideo()
        active = i
        tabs.forEachIndexed { idx, t -> t.web.visibility = if (idx == i) View.VISIBLE else View.GONE }
        omnibox.setText(current()?.web?.url.orEmpty())
        renderTabs()
        updateNavButtons()
    }

    private fun renderTabs() {
        tabStrip.removeAllViews()
        tabs.forEachIndexed { i, t ->
            val on = i == active
            val pill = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                // Active tab: rounded top corners only, same fill as the toolbar → seamless merge.
                background = GradientDrawable().apply {
                    val r = kit.dpF(12f)
                    cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                    setColor(if (on) chromeBg else Color.TRANSPARENT)
                }
                setPadding(kit.dp(12f), 0, kit.dp(4f), 0)
                addView(ImageView(context).apply {
                    if (t.icon != null) setImageBitmap(t.icon) else { setImageResource(R.drawable.ic_pd_search); setColorFilter(Color.parseColor(Tokens.TEXT_2)) }
                }, LayoutParams(kit.dp(16f), kit.dp(16f)).apply { marginEnd = kit.dp(8f) })
                addView(kit.text(t.title.ifBlank { hostOf(t.web.url) }, 16f, if (on) Color.WHITE else Color.parseColor(Tokens.TEXT_2)),
                    LayoutParams(kit.dp(118f), LayoutParams.WRAP_CONTENT))
                addView(ImageView(context).apply {
                    setImageResource(R.drawable.ic_pd_close)
                    setColorFilter(Color.parseColor(Tokens.TEXT_2))
                    val p = kit.dp(9f); setPadding(p, p, p, p)
                    setOnClickListener { closeTab(i) }
                }, LayoutParams(kit.dp(34f), kit.dp(34f)))
                setOnClickListener { select(i) }
            }
            tabStrip.addView(pill, LayoutParams(LayoutParams.WRAP_CONTENT, kit.dp(40f)).apply { marginEnd = kit.dp(2f) })
        }
    }

    private fun hostOf(url: String?): String = runCatching { Uri.parse(url).host?.removePrefix("www.") }.getOrNull().orEmpty()
        .ifBlank { if (isAr) "تبويب جديد" else "New tab" }

    private fun updateNavButtons() {
        val w = current()?.web
        btnBack.alpha = if (w?.canGoBack() == true) 1f else 0.35f
        btnFwd.alpha = if (w?.canGoForward() == true) 1f else 0.35f
        val bookmarked = bookmarks().contains(w?.url.orEmpty())
        btnStar.setImageResource(if (bookmarked) R.drawable.ic_pd_star_filled else R.drawable.ic_pd_star)
        btnStar.setColorFilter(if (bookmarked) kit.accent else Color.WHITE)
    }

    fun navigate(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        keyboard.hide()
        val target = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
            trimmed.contains('.') && !trimmed.contains(' ') -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
        omnibox.setText(target)
        current()?.web?.loadUrl(target)
    }

    // ------------------------------------------------------------------ bookmarks

    private fun bookmarks(): List<String> = prefs.getString("bookmarks", null)?.split('\n')?.filter { it.isNotBlank() }
        ?: listOf("https://www.google.com/maps", "https://m.youtube.com", "https://open.spotify.com", "https://ar.wikipedia.org")

    private fun toggleBookmark() {
        val url = current()?.web?.url ?: return
        val list = bookmarks().toMutableList()
        if (!list.remove(url)) list.add(url)
        prefs.edit().putString("bookmarks", list.joinToString("\n")).apply()
        renderBookmarks()
        updateNavButtons()
    }

    private fun renderBookmarks() {
        bookmarksBar.removeAllViews()
        bookmarks().take(10).forEach { url ->
            bookmarksBar.addView(kit.text(hostOf(url), 15f, Color.parseColor(Tokens.TEXT)).apply {
                gravity = Gravity.CENTER
                setPadding(kit.dp(12f), 0, kit.dp(12f), 0)
                background = kit.rounded(Color.argb(30, 255, 255, 255), 14f)
                setOnClickListener { navigate(url) }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, kit.dp(30f)).apply { marginEnd = kit.dp(6f) })
        }
        bookmarksScroll.visibility = if (bookmarksBar.childCount == 0) View.GONE else View.VISIBLE
    }

    // ------------------------------------------------------------------ WebView

    private fun applyUa(t: Tab) {
        val s = t.web.settings
        val base = WebSettings.getDefaultUserAgent(context)
        s.userAgentString = when {
            t.desktop -> DESKTOP_UA
            // Unlock: a plain Chrome-for-Android UA (no "; wv" WebView marker) so sites don't restrict playback.
            DashboardPrefs.current.youtubeUnlock -> base.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")
            else -> null
        }
    }

    private fun buildWebView(): CarDashboardWebView = CarDashboardWebView(context).apply {
        setBackgroundColor(Color.parseColor("#0E0F11"))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.mediaPlaybackRequiresUserGesture = false
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        keyboard.attachWebView(this)
        val self = this
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (current()?.web !== self) return
                loadBar.progressTintList = android.content.res.ColorStateList.valueOf(kit.accent)
                loadBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.INVISIBLE
                loadBar.progress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                tabs.firstOrNull { it.web === self }?.title = title.orEmpty()
                renderTabs()
            }

            override fun onReceivedIcon(view: WebView?, icon: Bitmap?) {
                tabs.firstOrNull { it.web === self }?.icon = icon
                renderTabs()
            }

            // Without these two, sites get no full-screen button at all.
            override fun onShowCustomView(view: View, callback: CustomViewCallback) = enterVideo(view, callback)

            override fun onHideCustomView() {
                if (videoHost != null) exitVideo() // our own stretched video stays until Back
            }

            // Spotify / Anghami web players need protected media (Widevine).
            override fun onPermissionRequest(request: PermissionRequest?) {
                val wanted = request?.resources ?: return
                val ok = wanted.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (ok.isNotEmpty()) request.grant(ok.toTypedArray()) else request.deny()
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                view?.evaluateJavascript(KEEP_PLAYING_JS, null) // always (owner 1.27.0: YouTube paused by itself)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (current()?.web === self && !url.isNullOrBlank()) omnibox.setText(url)
                if (view != null) {
                    keyboard.injectWebViewInputBridge(view)
                    view.evaluateJavascript(KEEP_PLAYING_JS, null)
                }
                updateNavButtons()
                renderTabs()
            }
        }
    }

    /**
     * Holds the tabs' pages drawn at [scale] (owner 1.27.0: pages looked zoomed in). The page is laid out larger and
     * shrunk back to the box, so sites get a wider window (more like a tablet than a big phone); touches follow the
     * scale on their own. The site's full-screen video is not a WebView and stays at full size.
     */
    private class PageHost(context: Context, private val scaleFor: (widthPx: Int, density: Float) -> Float) : FrameLayout(context) {
        private var scale = 1f

        /** The density the WebView really uses: the display's, not the dashboard's own setting. */
        private fun realDensity(): Float {
            val d = display ?: return resources.displayMetrics.density
            val dm = android.util.DisplayMetrics()
            @Suppress("DEPRECATION") d.getRealMetrics(dm)
            return dm.density.takeIf { it > 0f } ?: resources.displayMetrics.density
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val bw = MeasureSpec.getSize(widthMeasureSpec)
            scale = scaleFor(bw, realDensity())
            val w = (bw / scale).toInt()
            val h = (MeasureSpec.getSize(heightMeasureSpec) / scale).toInt()
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                if (c is WebView) c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            }
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                if (c !is WebView) continue
                c.layout(0, 0, c.measuredWidth, c.measuredHeight)
                c.pivotX = 0f
                c.pivotY = 0f
                c.scaleX = scale
                c.scaleY = scale
            }
        }
    }

    companion object {
        /** CSS pixels a page sees across at zoom 100 %: a tablet's width, so sites stop using the big phone layout. */
        const val PAGE_CSS_WIDTH = 900f
        val ZOOM_STEPS = floatArrayOf(0.67f, 0.75f, 0.85f, 1f, 1.15f, 1.3f, 1.5f)

        /**
         * Our full screen: the biggest video's player box covers the page (the site's own controls stay).
         * The video is drawn at 99 % opacity on purpose: a video covering the whole page is handed by Chrome to a
         * separate video layer, which does not follow the dashboard's scaling and came out black (owner 1.27.2).
         * A video that is not fully opaque is never handed over, so it is drawn with the page.
         */
        const val PSEUDO_FS_JS = """
            (function(){
              var all = [].slice.call(document.querySelectorAll('video')).filter(function(v){ return v.offsetWidth > 0; });
              all.sort(function(a, b){ return b.offsetWidth * b.offsetHeight - a.offsetWidth * a.offsetHeight; });
              if (!all.length) return false;
              var el = document.querySelector('#player-container-id') || all[0].closest('.html5-video-player') || all[0];
              if (!document.getElementById('__pddFs')) {
                var st = document.createElement('style'); st.id = '__pddFs';
                // Every box between the container and the video is stretched too: YouTube's video box kept a
                // height of 0 inside the stretched player, so the video played at zero size and the screen was
                // black (seen on the owner's phone through the page inspector, 1.27.3).
                st.textContent = '.__pddFs{position:fixed!important;inset:0!important;width:auto!important;height:auto!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;transform:none!important;z-index:2147483647!important;background:#000!important}'
                  + '.__pddFs #player,.__pddFs .html5-video-player,.__pddFs .html5-video-container{position:absolute!important;inset:0!important;width:100%!important;height:100%!important;padding:0!important;margin:0!important}'
                  + '.__pddFs video{position:absolute!important;inset:0!important;width:100%!important;height:100%!important;object-fit:contain!important;opacity:.99!important}'
                  + 'html.__pddFsOn,html.__pddFsOn body{overflow:hidden!important}';
                (document.head || document.documentElement).appendChild(st);
              }
              el.classList.add('__pddFs'); document.documentElement.classList.add('__pddFsOn'); window.scrollTo(0, 0);
              return true;
            })();
        """

        const val UNDO_PSEUDO_FS_JS = """
            (function(){
              var s = document.getElementById('__pddFs'); if (s) s.remove();
              [].slice.call(document.querySelectorAll('.__pddFs')).forEach(function(e){ e.classList.remove('__pddFs'); });
              document.documentElement.classList.remove('__pddFsOn');
            })();
        """

        const val DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36"

        /** Swallows the next touch and uses it to put the page's biggest video (with its player controls) in full screen. */
        const val FULLSCREEN_JS = """
            (function(){
              var all = [].slice.call(document.querySelectorAll('video')).filter(function(v){ return v.offsetWidth > 0; });
              all.sort(function(a, b){ return b.offsetWidth * b.offsetHeight - a.offsetWidth * a.offsetHeight; });
              if (!all.length) return false;
              var el = document.querySelector('#player-container-id') || all[0].closest('.html5-video-player') || all[0];
              var types = ['touchstart', 'touchend', 'pointerdown', 'pointerup', 'mousedown', 'mouseup', 'click'];
              var done = function(){ types.forEach(function(t){ window.removeEventListener(t, on, true); }); };
              var on = function(e){
                e.preventDefault(); e.stopImmediatePropagation();
                if (e.type === 'touchend') { el.requestFullscreen().catch(function(){}); setTimeout(done, 350); }
              };
              types.forEach(function(t){ window.addEventListener(t, on, {capture: true, passive: false}); });
              setTimeout(done, 1500);
              return true;
            })();
        """

        /** Page always reports itself visible and focused, so YouTube does not pause in the background. */
        const val KEEP_PLAYING_JS = """
            (function(){
              if (window.__pddKeepPlaying) return; window.__pddKeepPlaying = true;
              try {
                Object.defineProperty(document, 'hidden', {get: function(){return false;}, configurable: true});
                Object.defineProperty(document, 'visibilityState', {get: function(){return 'visible';}, configurable: true});
                Object.defineProperty(document, 'webkitVisibilityState', {get: function(){return 'visible';}, configurable: true});
                document.hasFocus = function(){ return true; };
              } catch (e) {}
              var stop = function(e){ e.stopImmediatePropagation(); };
              document.addEventListener('visibilitychange', stop, true);
              document.addEventListener('webkitvisibilitychange', stop, true);
              window.addEventListener('pagehide', stop, true);
              window.addEventListener('blur', stop, true);
              // Every video drawn with the page (see PSEUDO_FS_JS): a big one was moved to its own layer and went black.
              var vs = document.createElement('style');
              vs.textContent = 'video{opacity:.99!important}';
              (document.head || document.documentElement).appendChild(vs);
              // A pause nobody touched the screen for (the site's "still watching?", a lost focus) is undone;
              // a pause the driver asked for (a touch or key just before) is kept. At most 3 tries a minute.
              var lastUser = 0, tries = [];
              var mark = function(){ lastUser = Date.now(); };
              ['touchstart', 'mousedown', 'keydown', 'click'].forEach(function(t){ document.addEventListener(t, mark, true); });
              document.addEventListener('pause', function(e){
                var v = e.target;
                if (!v || v.tagName !== 'VIDEO' || v.ended || v.currentTime < 1) return;
                if (Date.now() - lastUser < 2000) return;
                setTimeout(function(){
                  var now = Date.now();
                  tries = tries.filter(function(t){ return now - t < 60000; });
                  if (!v.paused || v.ended || !v.isConnected || now - lastUser < 2000 || tries.length >= 3) return;
                  tries.push(now);
                  var b = document.querySelector('yt-confirm-dialog-renderer #confirm-button, ytm-confirm-dialog-renderer button, .ytp-pause-overlay-container button');
                  if (b) b.click();
                  var p = v.play(); if (p && p.catch) p.catch(function(){});
                }, 400);
              }, true);
            })();
        """
    }
}
