package dev.drivebridge.app.snap

import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import dev.drivebridge.app.apps.InstalledAppsRepository
import dev.drivebridge.app.care.LiveCarState
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.ConnectionSnapshot
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.connection.TransportKind
import dev.drivebridge.app.diagnostics.DiagnosticLogger
import dev.drivebridge.app.media.MediaSessionController
import dev.drivebridge.app.settings.AppSettings
import dev.drivebridge.app.settings.SettingsRepository
import dev.drivebridge.app.telemetry.PhoneTelemetryRepository
import dev.drivebridge.app.ui.screens.HomeScreen
import dev.drivebridge.app.ui.theme.DriveBridgeTheme
import dev.drivebridge.app.video.InfotainmentDashboardView
import org.junit.Rule
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import org.junit.Test

class CarSnapshotTest {
    private val car = DeviceConfig.NEXUS_7.copy(screenWidth = 1024, screenHeight = 592, xdpi = 200, ydpi = 200, density = Density.create(200), locale = "ar", softButtons = false, orientation = com.android.resources.ScreenOrientation.LANDSCAPE)

    @get:Rule
    val paparazzi = Paparazzi(
        environment = snapEnvironment(),
        deviceConfig = car,
        theme = "android:Theme.Material.NoActionBar",
    )

    private fun clearRadar() {
        val f = dev.drivebridge.app.safety.RoadSafetyEngine::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (f.get(dev.drivebridge.app.safety.RoadSafetyEngine) as kotlinx.coroutines.flow.MutableStateFlow<dev.drivebridge.app.safety.RoadSafetyState>).value = dev.drivebridge.app.safety.RoadSafetyState(limitKmh = 80)
    }

    @org.junit.Before fun reset() {
        clearRadar()
        dev.drivebridge.app.video.Motion.enabled = false // Paparazzi runs no animations
    }

    private lateinit var media: MediaSessionController

    private fun dash(lang: dev.drivebridge.app.settings.AppLanguage = dev.drivebridge.app.settings.AppLanguage.AR, carKmh: Int = 0): InfotainmentDashboardView {
        val ctx = paparazzi.context
        ctx.applicationInfo.flags = ctx.applicationInfo.flags or android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL
        val logger = DiagnosticLogger(ctx)
        return InfotainmentDashboardView(
            context = ctx,
            telemetryRepository = PhoneTelemetryRepository(ctx, SettingsRepository(ctx), logger),
            mediaController = MediaSessionController(ctx, logger).also { media = it },
            appsRepository = InstalledAppsRepository(ctx, logger),
            liveCarStateProvider = { LiveCarState(speedKmh = carKmh) },
            settingsProvider = { AppSettings(language = lang) },
            onSwitchDisplayMode = {},
            onLaunchApp = { _, _ -> throw IllegalStateException() },
        )
    }

    private fun InfotainmentDashboardView.tab(name: String) {
        val m = InfotainmentDashboardView::class.java.getDeclaredMethod("selectTab", dev.drivebridge.app.video.InfotainmentTab::class.java)
        m.isAccessible = true
        m.invoke(this, dev.drivebridge.app.video.InfotainmentTab.valueOf(name))
    }

    @Test
    fun dashboard() = paparazzi.snapshot(dash())

    /** Owner 1.27.0 drawing: weather and battery filled in (the test phone has neither). */
    private fun InfotainmentDashboardView.withWeather(day: Boolean = true) = apply {
        val repo = InfotainmentDashboardView::class.java.getDeclaredField("telemetryRepository").apply { isAccessible = true }.get(this)
        @Suppress("UNCHECKED_CAST")
        val flow = repo.javaClass.getDeclaredField("_state").apply { isAccessible = true }.get(repo) as kotlinx.coroutines.flow.MutableStateFlow<dev.drivebridge.app.telemetry.TelemetryState>
        val c = dev.drivebridge.app.telemetry.WeatherSnapshot.mapWmoCode(2, day)
        flow.value = flow.value.copy(
            batteryPercent = 82,
            weather = dev.drivebridge.app.telemetry.WeatherSnapshot(18.0, 2, 9.0, day, c.ar, c.en, c.iconKey, 30.0, 31.0, 0L),
        )
        syncAll(this)
    }

    @Test fun dashboardWeather() = paparazzi.snapshot(dash().withWeather())
    @Test fun dashboardWeatherEnglish() = paparazzi.snapshot(dash(dev.drivebridge.app.settings.AppLanguage.EN).withWeather())
    @Test fun navigatingWeather() = withNav(driving) { paparazzi.snapshot(dash().withWeather(day = false)) }

    @Test
    fun appsGrid() = paparazzi.snapshot(dash().apply { tab("APPS") })

    @Test fun settings() = paparazzi.snapshot(dash().apply { tab("SETTINGS") })
    @Test fun media() {
        setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs(mediaSourceRadio = true))
        try {
            paparazzi.snapshot(dash().apply { tab("MEDIA") })
        } finally {
            setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs())
        }
    }
    @Test fun notifications() = paparazzi.snapshot(dash().apply { tab("NOTIFICATIONS") })

    /** Owner 2026-12-07 (beta): the Nayl home screen, the dock along the bottom and the car on its road. */
    @Test fun naylHome() {
        setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs(dashStyle = 1))
        try {
            paparazzi.snapshot(dash().withWeather())
        } finally {
            setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs())
        }
    }

    @Test fun naylRadar() {
        setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs(dashStyle = 1))
        try {
            withNav(driving) {
                injectRadar()
                val d = settled(dash())
                assertOverSpeedCard(d)
                paparazzi.snapshot(d)
            }
        } finally {
            clearRadar()
            setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs())
        }
    }

    /** Phase 5: a three-digit speed is never cut with "…", in the Nayl header and in the radar card's small column. */
    @Test fun naylFastOverLimit() {
        setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs(dashStyle = 1))
        try {
            setFlow(dev.drivebridge.app.safety.RoadSafetyEngine, "_state", dev.drivebridge.app.safety.RoadSafetyState(speedKmh = 188, limitKmh = 120, overLimit = true))
            val d = settled(dash(carKmh = 188))
            assertWholeNumber(d, "188", 1)
            paparazzi.snapshot(d)
        } finally {
            setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs())
        }
    }

    @Test fun radarCardFastSpeed() {
        setFlow(dev.drivebridge.app.safety.RoadSafetyEngine, "_state", dev.drivebridge.app.safety.RoadSafetyState(
            speedKmh = 188, limitKmh = 80, overLimit = true,
            radar = dev.drivebridge.app.safety.RadarAlert(dev.drivebridge.app.safety.RadarPoint("x", 30.0, 31.0, 80, false), 430, 80), radarShown = true,
        ))
        val d = settled(dash())
        assertWholeNumber(d, "188", 1)
        paparazzi.snapshot(d)
    }

    /** Phase 5: the battery is a ring with its number, and stays clear of a long road name beside it. */
    @Test fun naylHeaderBattery() {
        val ctx = paparazzi.context
        val scale = dev.drivebridge.app.video.CarScreenGeometry.computeDashboardUiScale(1024, 592, 160)
        val col = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL; setBackgroundColor(android.graphics.Color.parseColor("#16181C")) }
        val kit = dev.drivebridge.app.video.CarKit(ctx, { scale }, null, { col })
        val road = "شارع مصطفى النحاس الطويل جدًا في مدينة نصر"
        listOf(82, 23, 9, 100).forEach { pct ->
            val h = dev.drivebridge.app.video.NaylSpeedHeader(kit, true)
            h.bind(if (pct == 100) 120 else 64, "km/h", 80, pct == 100, false, road, pct)
            col.addView(h, android.widget.LinearLayout.LayoutParams(380, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val px = { n: Int -> android.view.View.MeasureSpec.makeMeasureSpec(n, android.view.View.MeasureSpec.EXACTLY) }
        col.measure(px(380), android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED))
        col.layout(0, 0, 380, col.measuredHeight)
        for (i in 0 until col.childCount) {
            val h = col.getChildAt(i) as android.view.ViewGroup
            val ring = dev.drivebridge.app.video.NaylSpeedHeader::class.java.getDeclaredField("battery").apply { isAccessible = true }.get(h) as android.view.View
            val status = dev.drivebridge.app.video.NaylSpeedHeader::class.java.getDeclaredField("status").apply { isAccessible = true }.get(h) as android.view.View
            fun rect(v: android.view.View) = android.graphics.Rect(0, 0, v.width, v.height).also { h.offsetDescendantRectToMyCoords(v, it) }
            org.junit.Assert.assertFalse("ring over the road name", android.graphics.Rect.intersects(rect(ring), rect(status)))
            org.junit.Assert.assertTrue(ring.width > 0)
        }
        assertWholeNumber(col, "120", 1)
        paparazzi.snapshot(col)
    }

    /** At least [min] shown TextViews hold exactly [text], and none of them is cut ("…" or wider than its box). */
    private fun assertWholeNumber(root: android.view.View, text: String, min: Int) {
        val hits = ArrayList<android.widget.TextView>()
        fun walk(v: android.view.View) {
            if (v.visibility != android.view.View.VISIBLE) return // not attached in tests, so not isShown
            if (v is android.widget.TextView && v.text.toString() == text) hits += v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        org.junit.Assert.assertTrue("found ${hits.size} \"$text\"", hits.size >= min)
        hits.forEach { tv ->
            org.junit.Assert.assertEquals("ellipsis in $tv", 0, tv.layout?.getEllipsisCount(0) ?: 0)
            org.junit.Assert.assertEquals("wrapped in $tv", 1, tv.lineCount)
            val room = tv.width - tv.compoundPaddingLeft - tv.compoundPaddingRight
            org.junit.Assert.assertTrue("$text needs ${tv.paint.measureText(text)} px, has $room", tv.paint.measureText(text) <= room + 1)
        }
    }

    /** Owner 2026-12-07: tapping the weather widget opens the full weather screen. */
    @Test fun weatherScreen() {
        val hours = (0 until 12).map { dev.drivebridge.app.telemetry.ForecastHour("%02d:00".format(14 + it % 10), 18.0 - it * 0.6, if (it < 4) "PARTLY" else "MOON", if (it == 6) 30 else 0) }
        val names = listOf("SUN", "PARTLY", "CLOUD", "RAIN", "SUN", "SUN", "STORM")
        val days = (0 until 7).map { dev.drivebridge.app.telemetry.ForecastDay("2026-12-%02d".format(7 + it), 11.0 + it % 3, 19.0 + it % 4, names[it], if (names[it] == "RAIN") 60 else 0, "06:31", "16:58") }
        val f = dev.drivebridge.app.telemetry.WeatherForecast(18.0, 17.0, 55, 9.0, 2, true, hours, days, System.currentTimeMillis())
        dev.drivebridge.app.telemetry.WeatherForecastClient::class.java.getDeclaredField("last").apply { isAccessible = true }.set(dev.drivebridge.app.telemetry.WeatherForecastClient, f)
        val d = dash().withWeather()
        field<android.view.View>(d, "weatherCard").performClick()
        val panel = field<android.view.View>(d, "weatherPanel")
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, panel.visibility)
        paparazzi.snapshot(syncAll(d))
    }

    /** Beta strip beside Android Auto: speed, the camera, the music, with Android Auto's room shown grey. */
    @Test fun aaSideStrip() {
        injectRadar()
        try {
            val ctx = paparazzi.context
            val scale = dev.drivebridge.app.video.CarScreenGeometry.computeDashboardUiScale(1024, 592, 160)
            val strip = dev.drivebridge.app.video.AaStrip.stripWidth(1024)
            val root = android.widget.FrameLayout(ctx).apply { setBackgroundColor(android.graphics.Color.parseColor("#3A3F47")) }
            val v = dev.drivebridge.app.video.AaSideStripView(ctx, true, scale, 70)
            root.addView(v, android.widget.FrameLayout.LayoutParams(strip, android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.view.Gravity.END))
            val m = dev.drivebridge.app.video.AaSideStripView::class.java.getDeclaredMethod("sync").apply { isAccessible = true }
            m.invoke(v)
            paparazzi.snapshot(root)
        } finally {
            clearRadar()
        }
    }

    // ---- Owner 2026-12-07: every screen in the Nayl style (nothing cut, nothing in a random place) ----
    private fun nayl(prefs: dev.drivebridge.app.dashboard.DashPrefs = dev.drivebridge.app.dashboard.DashPrefs(), block: () -> Unit) {
        setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", prefs.copy(dashStyle = 1))
        try { block() } finally { setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs()) }
    }
    @Test fun naylApps() = nayl { paparazzi.snapshot(settled(dash().apply { tab("APPS") })) }
    @Test fun naylSettings() = nayl { paparazzi.snapshot(settled(dash().apply { tab("SETTINGS") })) }
    @Test fun naylNotifications() = nayl { paparazzi.snapshot(settled(dash().apply { tab("NOTIFICATIONS") })) }
    @Test fun naylMediaRadio() = nayl(dev.drivebridge.app.dashboard.DashPrefs(mediaSourceRadio = true)) { paparazzi.snapshot(settled(dash().apply { tab("MEDIA") })) }
    @Test fun naylMediaPhone() = nayl { val d = dash(); setFlow(media, "_state", ytMusic()); paparazzi.snapshot(settled(d.apply { tab("MEDIA") })) }
    @Test fun naylPhone() = nayl {
        val d = dash().apply { tab("PHONE") }
        field<dev.drivebridge.app.video.PhonePanel>(d, "phonePanel").setContacts(listOf(
            dev.drivebridge.app.contacts.CarContact("أحمد محمود", "0100 123 4567", "جوال", true),
            dev.drivebridge.app.contacts.CarContact("Mohamed Work", "+20 2 2575 0000", "العمل", false),
        ))
        paparazzi.snapshot(settled(d))
    }
    @Test fun naylIncomingCall() = nayl { setFlow(bridge, "_call", ringing); paparazzi.snapshot(settled(dash())) }
    @Test fun naylNewMessage() = nayl { setFlow(bridge, "_latestHeadsUp", message()); paparazzi.snapshot(opaque(settled(dash()))) }
    /** Phase 6: while navigating, the car panel shows only the car; the one turn banner on screen is the map's. */
    @Test fun naylNavigating() = nayl {
        withNav(driving) {
            val d = settled(dash().withWeather())
            fun shown(v: android.view.View): Boolean = v.visibility == android.view.View.VISIBLE && ((v.parent as? android.view.View)?.let(::shown) ?: true)
            val banners = mutableListOf<android.view.View>()
            fun walk(v: android.view.View) {
                if (v is dev.drivebridge.app.video.NavBannerView && shown(v)) banners += v
                (v as? android.view.ViewGroup)?.let { g -> for (i in 0 until g.childCount) walk(g.getChildAt(i)) }
            }
            walk(d)
            org.junit.Assert.assertEquals(1, banners.size)
            paparazzi.snapshot(d)
        }
    }
    @Test fun naylNavigatingMessage() = nayl { withNav(driving) { setFlow(bridge, "_latestHeadsUp", message()); paparazzi.snapshot(opaque(settled(dash()))) } }
    @Test fun naylNavigatingCall() = nayl { withNav(driving) { setFlow(bridge, "_call", ringing); paparazzi.snapshot(settled(dash())) } }
    @Test fun naylOverspeed() = nayl {
        setFlow(dev.drivebridge.app.safety.RoadSafetyEngine, "_state",
            dev.drivebridge.app.safety.RoadSafetyState(speedKmh = 141, limitKmh = 120, limitSource = dev.drivebridge.app.safety.LimitSource.ESTIMATE, roadName = "محور 26 يوليو", overLimit = true))
        paparazzi.snapshot(settled(dash()))
    }
    @Test fun naylRouteChoices() = nayl {
        fun r(m: Double, s: Double) = dev.drivebridge.app.nav.NavRoute(listOf(30.0 to 31.0, 30.01 to 31.01), emptyList(), m, s)
        val routes = listOf(r(14_800.0, 954.0), r(13_900.0, 1_140.0), r(15_300.0, 1_026.0))
        withNav(driving.copy(phase = dev.drivebridge.app.nav.NavPhase.PREVIEW, step = null, route = routes[0], routes = routes, remainingM = 14_800.0, remainingS = 954.0)) { paparazzi.snapshot(settled(dash())) }
    }
    @Test fun naylNearby() = nayl {
        val d = dash()
        val fuel = dev.drivebridge.app.video.PoiKind.FUEL
        field<dev.drivebridge.app.video.PlacesListView>(d, "placesList").show("أقرب محطة وقود", listOf(
            dev.drivebridge.app.video.Poi("مصر للبترول", 30.0681, 31.3359, fuel, "شارع عباس العقاد، القاهرة"),
            dev.drivebridge.app.video.Poi("Total", 30.0650, 31.3443, fuel, "مدينة نصر"),
        ), 30.0626, 31.3360)
        paparazzi.snapshot(settled(d))
    }
    /** Phase 8: on the Nayl home the music is the Android Auto media bubble under the battery, always there (owner 2026-12-08). */
    private fun naylBubble(v: android.view.View): dev.drivebridge.app.video.MediaBubbleView? {
        if (v is dev.drivebridge.app.video.MediaBubbleView) return v
        return (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { naylBubble(g.getChildAt(it)) } }
    }
    @Test fun naylMusicHome() = nayl {
        val quiet = dash()
        setFlow(media, "_state", dev.drivebridge.app.media.MediaPlaybackState()) // another test may leave music or radio playing
        setFlow(dev.drivebridge.app.radio.RadioEngine, "_state", dev.drivebridge.app.radio.RadioState())
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, naylBubble(settled(quiet))!!.visibility) // nothing ever played: still there
        val d = dash().withWeather(); setFlow(media, "_state", ytMusic())
        settled(d)
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, naylBubble(d)!!.visibility)
        paparazzi.snapshot(d)
    }
    /** Nothing running, YT Music played last: the bubble stays, open shows play (which resumes that app). */
    @Test fun naylMusicLast() = nayl {
        val d = dash().withWeather()
        setFlow(dev.drivebridge.app.radio.RadioEngine, "_state", dev.drivebridge.app.radio.RadioState())
        setFlow(media, "_state", dev.drivebridge.app.media.MediaPlaybackState(
            lastPackage = "com.google.android.apps.youtube.music", lastApp = "YT Music", lastTitle = "أنت عمري", lastArtist = "أم كلثوم",
        ))
        settled(d)
        val b = naylBubble(d)!!
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, b.visibility)
        b.setOpen(true, animate = false)
        paparazzi.snapshot(settled(d))
    }
    @Test fun naylMusicOpen() = nayl {
        val d = dash().withWeather(); setFlow(media, "_state", ytMusic())
        settled(d)
        naylBubble(d)!!.setOpen(true, animate = false)
        paparazzi.snapshot(settled(d))
    }
    @Test fun naylMusicOpenEnglish() = nayl {
        val d = dash(dev.drivebridge.app.settings.AppLanguage.EN).withWeather(); setFlow(media, "_state", ytMusic())
        settled(d)
        naylBubble(d)!!.setOpen(true, animate = false)
        paparazzi.snapshot(settled(d))
    }
    @Test fun naylNight() = nayl { val d = dash(); syncAll(d); d.applyNight(true); paparazzi.snapshot(settled(d)) }
    @Test fun naylLargestText() = nayl {
        paparazzi.unsafeUpdateConfig(car.copy(fontScale = 1.25f))
        val d = dash(); setFlow(media, "_state", ytMusic()); paparazzi.snapshot(settled(d.withWeather()))
    }
    @Test fun naylWeather() = nayl { weatherScreen() }
    @Test fun naylEnglish() = nayl { withNav(driving) { paparazzi.snapshot(settled(dash(dev.drivebridge.app.settings.AppLanguage.EN).withWeather())) } }

    /** Owner 2026-12-07: the tail light leaves a long-exposure red trail while the car moves. */
    @Test fun naylCarTrail() {
        injectRadar() // 92 km/h
        try {
            val v = dev.drivebridge.app.video.CarSceneView(paparazzi.context)
            paparazzi.snapshot(android.widget.FrameLayout(paparazzi.context).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                addView(v, android.widget.FrameLayout.LayoutParams(900, 560))
            })
        } finally {
            clearRadar()
        }
    }

    private fun injectRadar() {
        val f = dev.drivebridge.app.safety.RoadSafetyEngine::class.java.getDeclaredField("_state").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val flow = f.get(dev.drivebridge.app.safety.RoadSafetyEngine) as kotlinx.coroutines.flow.MutableStateFlow<dev.drivebridge.app.safety.RoadSafetyState>
        flow.value = dev.drivebridge.app.safety.RoadSafetyState(
            speedKmh = 92, limitKmh = 80, overLimit = true,
            radar = dev.drivebridge.app.safety.RadarAlert(dev.drivebridge.app.safety.RadarPoint("x", 30.0, 31.0, 80, false), 430, 80), radarShown = true,
        )
    }

    private fun <T> setFlow(owner: Any, field: String, value: T) {
        @Suppress("UNCHECKED_CAST")
        (owner.javaClass.getDeclaredField(field).apply { isAccessible = true }.get(owner) as kotlinx.coroutines.flow.MutableStateFlow<T>).value = value
    }

    private val bridge = dev.drivebridge.app.notifications.NotificationBridge

    private fun message(reply: Boolean = true) = dev.drivebridge.app.notifications.CarNotification(
        key = "k$reply", packageName = "com.whatsapp", appName = "واتساب", sender = "أحمد محمود",
        message = "وصلت؟ أنا منتظرك أمام البوابة الرئيسية", timestampMs = 1_796_059_000_000L, appIcon = null,
        canDirectReply = reply, canMarkAsRead = true,
    )

    private fun syncAll(d: InfotainmentDashboardView) = d.apply {
        InfotainmentDashboardView::class.java.getDeclaredMethod("syncUi").apply { isAccessible = true }.invoke(this)
    }

    @org.junit.After fun clearAlerts() {
        setFlow<Any?>(bridge, "_call", null)
        setFlow<Any?>(bridge, "_latestHeadsUp", null)
    }

    @Test fun incomingCall() {
        setFlow(bridge, "_call", dev.drivebridge.app.notifications.CarCall("c", "com.android.server.telecom", "أحمد محمود", "0100 123 4567", true, 0L, null, null, null, null))
        paparazzi.snapshot(settled(dash()))
    }

    @Test fun newMessage() {
        setFlow(bridge, "_latestHeadsUp", message())
        paparazzi.snapshot(opaque(settled(dash())))
    }

    @Test fun messagesList() {
        val d = dash()
        val panel = InfotainmentDashboardView::class.java.getDeclaredField("notificationsContainer").apply { isAccessible = true }.get(d) as dev.drivebridge.app.video.GlassNotificationsPanel
        (panel.parent as android.view.ViewGroup).removeView(panel) // the live dashboard would re-bind it
        panel.visibility = android.view.View.VISIBLE
        panel.bind(listOf(message(), message(false)), listOf("أقود السيارة الآن", "أنا في الطريق الآن", "سأرد عليك بعد قليل"), true, null)
        paparazzi.snapshot(android.widget.FrameLayout(paparazzi.context).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#1B2145"))
            setPadding(24, 24, 24, 24)
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
            addView(panel, android.widget.FrameLayout.LayoutParams(-1, -1))
        })
    }

    private fun <T> field(d: InfotainmentDashboardView, name: String): T {
        @Suppress("UNCHECKED_CAST")
        return InfotainmentDashboardView::class.java.getDeclaredField(name).apply { isAccessible = true }.get(d) as T
    }

    private val driving = dev.drivebridge.app.nav.NavState(
        phase = dev.drivebridge.app.nav.NavPhase.DRIVING, destination = "ميدان التحرير",
        step = dev.drivebridge.app.nav.NavStep("turn", "right", "شارع عباس العقاد", "", 0, 1_000.0),
        toStepM = 350.0, remainingM = 14_600.0, remainingS = 1_560.0,
    )

    private fun withNav(state: dev.drivebridge.app.nav.NavState, block: () -> Unit) {
        setFlow(dev.drivebridge.app.nav.Navigator, "_state", state)
        try { block() } finally { setFlow(dev.drivebridge.app.nav.Navigator, "_state", dev.drivebridge.app.nav.NavState()) }
    }

    /** Lays the dashboard out, binds it, and lays it out again: card positions depend on each other's heights. */
    private fun settled(d: InfotainmentDashboardView) = d.apply {
        val px = { n: Int -> android.view.View.MeasureSpec.makeMeasureSpec(n, android.view.View.MeasureSpec.EXACTLY) }
        repeat(2) {
            syncAll(d)
            d.measure(px(1024), px(592))
            d.layout(0, 0, 1024, 592)
        }
        syncAll(d)
    }

    /** The alert card sits exactly where the drive card is, and nowhere else. */
    private fun assertInDriveCard(d: InfotainmentDashboardView, name: String) {
        val card = field<android.view.View>(d, name)
        val drive = field<android.view.View>(d, "driveCard")
        fun rect(v: android.view.View) = android.graphics.Rect(0, 0, v.width, v.height).also { d.offsetDescendantRectToMyCoords(v, it) }
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, card.visibility)
        org.junit.Assert.assertEquals(android.view.View.INVISIBLE, drive.visibility)
        org.junit.Assert.assertEquals(rect(drive), rect(card))
    }

    /** Owner 2026-12-07: the camera card covers only the speed card (the top card), not the whole widget column. */
    private fun assertOverSpeedCard(d: InfotainmentDashboardView) {
        val card = field<android.view.View>(d, "radarCard")
        val speed = field<android.view.View>(d, "speedWidget")
        fun rect(v: android.view.View) = android.graphics.Rect(0, 0, v.width, v.height).also { d.offsetDescendantRectToMyCoords(v, it) }
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, card.visibility)
        org.junit.Assert.assertEquals(android.view.View.INVISIBLE, speed.visibility)
        org.junit.Assert.assertEquals(rect(speed), rect(card))
    }

    private fun opaque(d: InfotainmentDashboardView) = d.apply { field<android.view.View>(d, "messageCard").let { it.animate().cancel(); it.alpha = 1f } }

    @Test fun navigatingMessage() = withNav(driving) {
        setFlow(bridge, "_latestHeadsUp", message())
        val d = opaque(settled(dash()))
        assertInDriveCard(d, "messageCard")
        paparazzi.snapshot(d)
    }

    @Test fun navigatingCall() = withNav(driving) {
        setFlow(bridge, "_call", ringing)
        val d = settled(dash())
        assertInDriveCard(d, "callCard")
        paparazzi.snapshot(d)
    }

    private val ringing get() = dev.drivebridge.app.notifications.CarCall("c", "com.android.server.telecom", "أحمد محمود", "0100 123 4567", true, 0L, null, null, null, null)

    @Test fun messageGivesTheDriveCardBack() {
        setFlow(bridge, "_latestHeadsUp", message())
        val d = settled(dash())
        assertInDriveCard(d, "messageCard")
        field<android.view.View>(d, "messageCard").let { c -> c.javaClass.getDeclaredField("hideAt").apply { isAccessible = true }.setLong(c, System.currentTimeMillis() - 1) }
        settled(d)
        org.junit.Assert.assertEquals(android.view.View.GONE, field<android.view.View>(d, "messageCard").visibility)
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, field<android.view.View>(d, "driveCard").visibility)
    }

    private val answered get() = dev.drivebridge.app.notifications.CarCall("c", "com.android.server.telecom", "أحمد محمود", "0100 123 4567", false, System.currentTimeMillis() - 84_000L, null, null, null, null)

    private fun openPad(d: InfotainmentDashboardView, digits: String): android.view.View {
        val card = field<android.view.View>(d, "callCard")
        card.javaClass.getDeclaredMethod("showPad", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(card, true)
        (card.javaClass.getDeclaredField("typed").apply { isAccessible = true }.get(card) as android.widget.TextView).text = digits
        settled(d)
        return card
    }

    /** Owner 2026-12-10: digits during a call ("press 1"); the whole keypad fits inside the call card, never cut. */
    @Test fun callKeypadFitsTheCard() {
        setFlow(bridge, "_call", answered)
        val d = settled(dash())
        val card = openPad(d, "12")
        val pad = card.javaClass.getDeclaredField("pad").apply { isAccessible = true }.get(card) as android.view.ViewGroup
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, pad.visibility)
        org.junit.Assert.assertTrue("pad inside the card: ${pad.bottom} <= ${card.height}", pad.bottom <= card.height - card.paddingBottom + 1)
        paparazzi.snapshot(d)
        setFlow(bridge, "_call", null)
        settled(d)
    }

    @Test fun callKeypadInTheBar() {
        setFlow(bridge, "_call", answered)
        val d = settled(dash())
        d.tab("MEDIA")
        settled(d)
        openPad(d, "")
        assertBar(d, "callCard")
        paparazzi.snapshot(d)
        setFlow(bridge, "_call", null)
        settled(d)
    }

    @Test fun callCardStaysForTheWholeCall() {
        setFlow(bridge, "_call", ringing)
        val d = settled(dash())
        assertInDriveCard(d, "callCard") // ringing: waits for a decision
        setFlow(bridge, "_call", dev.drivebridge.app.notifications.CarCall("c", "com.android.server.telecom", "أحمد محمود", "0100 123 4567", false, System.currentTimeMillis() - 84_000L, null, null, null, null))
        settled(d)
        assertInDriveCard(d, "callCard") // answered: volume, mic and end stay (owner 2026-12-03)
        paparazzi.snapshot(d)
        setFlow(bridge, "_call", null)
        settled(d)
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, field<android.view.View>(d, "driveCard").visibility)
    }

    /** Other screens: the alert is a wide bar at the bottom of the screen area (not the dock), and the screen makes room. */
    private fun assertBar(d: InfotainmentDashboardView, name: String) {
        val card = field<android.view.View>(d, name)
        val pane = field<android.view.ViewGroup>(d, "contentPaneRoot")
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, card.visibility)
        org.junit.Assert.assertEquals("as wide as the screen area", pane.width, card.width)
        org.junit.Assert.assertEquals("at its bottom", pane.height, card.bottom)
        org.junit.Assert.assertTrue("the screen made room", pane.paddingBottom >= card.height)
    }

    @Test fun callBarOnMediaScreen() {
        setFlow(bridge, "_call", ringing)
        val d = settled(dash())
        d.tab("MEDIA")
        settled(d)
        assertBar(d, "callCard")
        paparazzi.snapshot(d)
        setFlow(bridge, "_call", null)
        settled(d)
        org.junit.Assert.assertEquals("room given back", 0, field<android.view.ViewGroup>(d, "contentPaneRoot").paddingBottom)
    }

    @Test fun radarBarOnAppsScreenEnglish() {
        injectRadar()
        val d = settled(dash(dev.drivebridge.app.settings.AppLanguage.EN))
        d.tab("APPS")
        settled(d)
        assertBar(d, "radarCard")
        paparazzi.snapshot(d)
    }

    @Test fun messageOnAnotherScreen() {
        setFlow(bridge, "_latestHeadsUp", message())
        val d = settled(dash())
        d.tab("PHONE")
        settled(d)
        // Item 32: a small island at the top centre, over the page; the page keeps its full size.
        val card = field<android.view.View>(d, "messageCard")
        val pane = field<android.view.ViewGroup>(d, "contentPaneRoot")
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, card.visibility)
        org.junit.Assert.assertTrue("narrower than the screen area", card.width < pane.width)
        org.junit.Assert.assertEquals("centred", (pane.width - card.width) / 2, card.left)
        org.junit.Assert.assertTrue("near the top", card.top in 1 until card.height)
        org.junit.Assert.assertEquals("nothing moved", 0, pane.paddingBottom)
        paparazzi.snapshot(opaque(settled(d)))
    }

    @Test fun replyCanBeCancelled() {
        val d = settled(dash())
        val pending = InfotainmentDashboardView::class.java.getDeclaredField("pendingReply").apply { isAccessible = true }
        InfotainmentDashboardView::class.java.getDeclaredMethod("confirmReply", String::class.java, String::class.java, String::class.java, Boolean::class.java)
            .apply { isAccessible = true }.invoke(d, "key", "أحمد محمود", "أنا في الطريق، عشر دقائق وأصل", true)
        settled(d)
        assertInDriveCard(d, "messageCard")
        org.junit.Assert.assertNotNull(pending.get(d))
        InfotainmentDashboardView::class.java.getDeclaredMethod("cancelReply").apply { isAccessible = true }.invoke(d)
        org.junit.Assert.assertNull("cancelled", pending.get(d))
        InfotainmentDashboardView::class.java.getDeclaredField("reply").apply { isAccessible = true }
            .set(d, dev.drivebridge.app.video.ReplyState("أحمد محمود", "أنا في الطريق، عشر دقائق وأصل", System.currentTimeMillis() + 5_000L, 6_000L))
        paparazzi.snapshot(opaque(settled(d)))
        org.junit.Assert.assertTrue(dev.drivebridge.app.video.replyWaitMs("نعم") >= 4_000L && dev.drivebridge.app.video.replyWaitMs("x".repeat(500)) == 12_000L)
    }

    @Test fun navigating() = withNav(driving) { paparazzi.snapshot(syncAll(dash())) }

    @Test fun navigatingRadar() = withNav(driving) {
        injectRadar()
        val d = settled(dash())
        assertOverSpeedCard(d)
        paparazzi.snapshot(d)
    }

    @Test fun radarPassesAndTheMessageKeepsItsTime() {
        setFlow(bridge, "_latestHeadsUp", message())
        val d = settled(dash())
        assertInDriveCard(d, "messageCard")
        injectRadar()
        settled(d)
        assertOverSpeedCard(d)
        val card = field<android.view.View>(d, "messageCard")
        val hideAt = card.javaClass.getDeclaredField("hideAt").apply { isAccessible = true }
        card.javaClass.getDeclaredField("pausedAt").apply { isAccessible = true }.setLong(card, System.currentTimeMillis() - 5_000L)
        val before = hideAt.getLong(card)
        clearRadar()
        settled(d)
        assertInDriveCard(d, "messageCard")
        org.junit.Assert.assertTrue(hideAt.getLong(card) >= before + 5_000L)
    }

    @Test fun radarNeverHidesARingingCall() {
        setFlow(bridge, "_call", ringing)
        injectRadar()
        assertInDriveCard(settled(dash()), "callCard")
    }

    @Test fun navigatingFullscreen() = withNav(driving) {
        val d = dash()
        InfotainmentDashboardView::class.java.getDeclaredMethod("setMapFullscreen", Boolean::class.java).apply { isAccessible = true }.invoke(d, true)
        paparazzi.snapshot(syncAll(d))
        org.junit.Assert.assertTrue("Back leaves full screen", d.navigateBack())
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, field<android.view.View>(d, "dockRow").visibility)
    }

    @Test fun routeChoices() {
        fun r(m: Double, s: Double) = dev.drivebridge.app.nav.NavRoute(listOf(30.0 to 31.0, 30.01 to 31.01), emptyList(), m, s)
        val routes = listOf(r(14_800.0, 954.0), r(13_900.0, 1_140.0), r(15_300.0, 1_026.0))
        withNav(driving.copy(phase = dev.drivebridge.app.nav.NavPhase.PREVIEW, step = null, route = routes[0], routes = routes, remainingM = 14_800.0, remainingS = 954.0)) { paparazzi.snapshot(syncAll(dash())) }
    }
    @Test fun routePreview() = withNav(driving.copy(phase = dev.drivebridge.app.nav.NavPhase.PREVIEW, step = null)) { paparazzi.snapshot(syncAll(dash())) }

    @Test fun nearbyList() {
        val d = dash()
        val fuel = dev.drivebridge.app.video.PoiKind.FUEL
        field<dev.drivebridge.app.video.PlacesListView>(d, "placesList").show("أقرب محطة وقود", listOf(
            dev.drivebridge.app.video.Poi("مصر للبترول", 30.0681, 31.3359, fuel, "شارع عباس العقاد، القاهرة"),
            dev.drivebridge.app.video.Poi("Total", 30.0650, 31.3443, fuel, "مدينة نصر"),
            dev.drivebridge.app.video.Poi("كالتكس", 30.0542, 31.3379, fuel, "شارع مكرم عبيد"),
        ), 30.0626, 31.3360)
        paparazzi.snapshot(d)
    }

    @Test fun phone() {
        val d = dash().apply { tab("PHONE") }
        field<dev.drivebridge.app.video.PhonePanel>(d, "phonePanel").apply {
            setContacts(listOf(
                dev.drivebridge.app.contacts.CarContact("أحمد محمود", "0100 123 4567", "جوال", true),
                dev.drivebridge.app.contacts.CarContact("إيمان علي", "0122 555 8899", "جوال", true),
                dev.drivebridge.app.contacts.CarContact("Mohamed Work", "+20 2 2575 0000", "العمل", false),
                dev.drivebridge.app.contacts.CarContact("ورشة الصيانة", "0111 222 3344", "العمل", false),
            ))
            dev.drivebridge.app.video.PhonePanel::class.java.getDeclaredMethod("setNumber", String::class.java).apply { isAccessible = true }.invoke(this, "01001234567")
        }
        paparazzi.snapshot(d)
    }

    @Test fun mediaPlaying() {
        val d = dash()
        setFlow(media, "_state", dev.drivebridge.app.media.MediaPlaybackState(
            hasActiveSession = true, needsNotificationAccess = false, appName = "Spotify", title = "أنت عمري (تسجيل حفلة الأزبكية)", artist = "أم كلثوم",
            isPlaying = true, durationMs = 240_000L, positionMs = 90_000L,
        ))
        paparazzi.snapshot(syncAll(d))
    }

    @Test fun mediaRadio() {
        setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs(mediaSourceRadio = true))
        setFlow(
            dev.drivebridge.app.radio.RadioEngine, "_state",
            dev.drivebridge.app.radio.RadioState(station = dev.drivebridge.app.radio.RadioEngine.presets.first { it.id == "p-quran" }, isPlaying = true, sessionActive = true),
        )
        try {
            paparazzi.snapshot(syncAll(dash()))
        } finally {
            setFlow(dev.drivebridge.app.dashboard.DashboardPrefs, "_state", dev.drivebridge.app.dashboard.DashPrefs())
        }
    }

    /** The warning distance follows the speed (phase 4): the radar settings explain it instead of offering a choice. */
    @Test fun radarDistanceIsExplained() {
        val d = dash()
        val panel = InfotainmentDashboardView::class.java.getDeclaredField("settingsPanel").apply { isAccessible = true }.get(d) as dev.drivebridge.app.video.CarSettingsPanel
        val cat = panel.javaClass.getDeclaredField("current").apply { isAccessible = true }
        cat.set(panel, cat.type.enumConstants!!.first { (it as Enum<*>).name == "RADAR" })
        panel.refresh()
        val texts = ArrayList<String>()
        fun walk(v: android.view.View) {
            if (v is android.widget.TextView) texts += v.text.toString()
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(panel)
        org.junit.Assert.assertTrue(texts.toString(), texts.any { "6 أمتار لكل كم/س" in it })
        org.junit.Assert.assertFalse("no fixed distance choice left", texts.any { it == "500 م" })
        InfotainmentDashboardView::class.java.getDeclaredMethod("selectTab", dev.drivebridge.app.video.InfotainmentTab::class.java).apply { isAccessible = true }.invoke(d, dev.drivebridge.app.video.InfotainmentTab.SETTINGS)
        paparazzi.snapshot(syncAll(d))
    }

    /** Every control on the home screen is named for a screen reader; the ones used while driving are finger-sized. */
    @Test fun homeTargetsAreNamedAndLarge() {
        val d = dash()
        setFlow(media, "_state", dev.drivebridge.app.media.MediaPlaybackState(hasActiveSession = true, appName = "Spotify", title = "أنت عمري", isPlaying = true))
        paparazzi.snapshot(syncAll(d))
        val small = ArrayList<String>()
        val unnamed = ArrayList<String>()
        var seen = 0
        var comfortable = 0
        fun walk(v: android.view.View) {
            if (v.visibility != android.view.View.VISIBLE) return
            if (v.hasOnClickListeners() && v.width > 0) {
                val label = v.contentDescription?.toString() ?: (v as? android.widget.TextView)?.let { it.text.ifBlank { it.hint } }?.toString().orEmpty()
                seen++

                if (maxOf(v.width, v.height) >= 95 && minOf(v.width, v.height) >= 60) comfortable++
                if (label.isBlank()) unnamed += "${v.javaClass.simpleName} ${v.width}x${v.height}"
                if (minOf(v.width, v.height) < 60) small += "$label ${v.width}x${v.height}"
            }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(d)
        println("TARGETS seen=$seen comfortable=$comfortable small=$small unnamed=$unnamed")
        org.junit.Assert.assertTrue("unnamed: $unnamed", unnamed.isEmpty())
        // Lines of text that are also tappable: the song's source, the trip status, the alert badge, the clock.
        org.junit.Assert.assertTrue("small: $small", small.size <= 4)
    }

    @Test fun nightDrive() {
        val d = dash()
        syncAll(d)
        d.applyNight(true)
        paparazzi.snapshot(syncAll(d))
    }

    @Test fun largestText() {
        paparazzi.unsafeUpdateConfig(car.copy(fontScale = 1.25f))
        val d = dash()
        setFlow(media, "_state", dev.drivebridge.app.media.MediaPlaybackState(
            hasActiveSession = true, appName = "Spotify", title = "أنت عمري (تسجيل حفلة الأزبكية)", artist = "أم كلثوم",
            isPlaying = true, durationMs = 240_000L, positionMs = 90_000L,
        ))
        paparazzi.snapshot(syncAll(d))
    }

    @Test fun overspeed() {
        setFlow(
            dev.drivebridge.app.safety.RoadSafetyEngine, "_state",
            dev.drivebridge.app.safety.RoadSafetyState(speedKmh = 141, limitKmh = 120, limitSource = dev.drivebridge.app.safety.LimitSource.ESTIMATE, roadName = "محور 26 يوليو", overLimit = true),
        )
        paparazzi.snapshot(syncAll(dash()))
    }

    private fun ytMusic(playing: Boolean = true) = dev.drivebridge.app.media.MediaPlaybackState(
        hasActiveSession = true, packageName = "com.google.android.apps.youtube.music", appName = "YT Music", title = "أنت عمري", artist = "أم كلثوم",
        isPlaying = playing, durationMs = 240_000L, positionMs = 90_000L, activeQueueId = 2L,
        queue = listOf("ألف ليلة وليلة", "أنت عمري", "سيرة الحب", "بعيد عنك", "الأطلال").mapIndexed { i, s -> dev.drivebridge.app.media.QueueEntry(i + 1L, s, "أم كلثوم") },
    )

    @Test fun mediaPhone() {
        val d = dash()
        setFlow(media, "_state", ytMusic())
        paparazzi.snapshot(syncAll(d.apply { tab("MEDIA") }))
    }

    @Test fun lastPlayedWhenNothingRuns() {
        val d = dash()
        setFlow(media, "_state", dev.drivebridge.app.media.MediaPlaybackState(lastPackage = "com.google.android.apps.youtube.music", lastApp = "YT Music", lastTitle = "أنت عمري", lastArtist = "أم كلثوم"))
        paparazzi.snapshot(syncAll(d))
    }

    @Test fun swipeOnTheMediaCardChangesTheSource() {
        val d = dash()
        val prefs = dev.drivebridge.app.dashboard.DashboardPrefs
        prefs.init(paparazzi.context)
        val card = InfotainmentDashboardView::class.java.getDeclaredField("mediaCard").apply { isAccessible = true }.get(d) as android.view.View
        fun touch(action: Int, x: Float, y: Float) = card.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, action, x, y, 0))
        val before = prefs.current.mediaSourceRadio
        fun swipe(dx: Float, dy: Float) {
            touch(0, 150f, 40f)
            touch(2, 150f + dx / 2, 40f + dy / 2)
            touch(1, 150f + dx, 40f + dy)
        }
        swipe(-110f, 8f)
        org.junit.Assert.assertEquals(!before, prefs.current.mediaSourceRadio)
        swipe(10f, 3f) // a tap is not a swipe
        swipe(20f, 100f)
        org.junit.Assert.assertEquals(!before, prefs.current.mediaSourceRadio)
        swipe(110f, 0f)
        org.junit.Assert.assertEquals(before, prefs.current.mediaSourceRadio)

        // A swipe that starts on a volume key switches too, and leaves the volume alone; a tap there changes it.
        setFlow(media, "_state", dev.drivebridge.app.media.MediaPlaybackState(hasActiveSession = true, appName = "Spotify", title = "أنت عمري", isPlaying = true))
        paparazzi.snapshot(syncAll(d))
        val shownUntil = card.javaClass.getDeclaredField("volumeShownUntil").apply { isAccessible = true }
        var key: android.view.View? = null
        fun find(v: android.view.View) {
            if (v.contentDescription == "خفض الصوت") key = v
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i))
        }
        find(card)
        val r = android.graphics.Rect().also { key!!.getDrawingRect(it); (card as android.view.ViewGroup).offsetDescendantRectToMyCoords(key, it) }
        val x = r.exactCenterX()
        val y = r.exactCenterY()
        touch(0, x, y); touch(2, x + 60f, y); touch(1, x + 120f, y)
        org.junit.Assert.assertEquals(!before, prefs.current.mediaSourceRadio)
        org.junit.Assert.assertEquals("no volume step", 0L, shownUntil.get(card))
        touch(0, x, y); touch(1, x, y)
        org.junit.Assert.assertTrue("a tap changes the volume", (shownUntil.get(card) as Long) > 0L)
        prefs.update { it.copy(mediaSourceRadio = before) }
    }

    @Test fun dashboardRadar() {
        injectRadar()
        paparazzi.snapshot(settled(dash()))
    }

    private fun aaLayer(): Pair<android.widget.FrameLayout, dev.drivebridge.app.video.AaOverlayLayer> {
        setFlow(dev.drivebridge.app.radio.RadioEngine, "_state", dev.drivebridge.app.radio.RadioState(station = dev.drivebridge.app.radio.RadioStation("p", "نجوم إف إم"), isPlaying = true, sessionActive = true))
        val layer = dev.drivebridge.app.video.AaOverlayLayer(paparazzi.context, true, dev.drivebridge.app.video.CarScreenGeometry.computeDashboardUiScale(1024, 592, 200))
        val root = android.widget.FrameLayout(paparazzi.context).apply {
            setBackgroundColor(android.graphics.Color.parseColor("#2B3A2E"))
            addView(layer, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        return root to layer
    }

    private fun lay(root: android.widget.FrameLayout, layer: dev.drivebridge.app.video.AaOverlayLayer) {
        val px = { n: Int -> android.view.View.MeasureSpec.makeMeasureSpec(n, android.view.View.MeasureSpec.EXACTLY) }
        repeat(2) {
            layer.javaClass.getDeclaredMethod("sync").apply { isAccessible = true }.invoke(layer)
            root.measure(px(1024), px(592))
            root.layout(0, 0, 1024, 592)
            (layer.getChildAt(0) as dev.drivebridge.app.video.MediaBubbleView).place()
        }
        for (i in listOf(0, layer.childCount - 1)) layer.getChildAt(i).let { it.animate().cancel(); it.alpha = 1f; it.scaleX = 1f; it.scaleY = 1f }
    }

    private val switchButton = dev.drivebridge.app.video.CarScreenGeometry.switchButton(1024, 592, 200)

    private fun assertFreeOfEachOther(layer: dev.drivebridge.app.video.AaOverlayLayer) {
        val media = (layer.getChildAt(0) as dev.drivebridge.app.video.BubbleView).bounds()!!
        val radar = (layer.getChildAt(layer.childCount - 1) as dev.drivebridge.app.video.BubbleView).bounds()!!
        val button = android.graphics.Rect(switchButton.left, switchButton.top, switchButton.right, switchButton.bottom)
        org.junit.Assert.assertFalse("$media $radar", android.graphics.Rect.intersects(media, radar))
        org.junit.Assert.assertFalse("$media $button", android.graphics.Rect.intersects(media, button))
        org.junit.Assert.assertFalse("$radar $button", android.graphics.Rect.intersects(radar, button))
        // Android Auto's map and turn card end at 708; its media buttons start near 390 down.
        listOf(media, radar).forEach { org.junit.Assert.assertTrue("$it", it.left > 716 && it.bottom < 390) }
    }

    @Test fun aaOverlay() {
        val (root, layer) = aaLayer()
        clearRadar()
        lay(root, layer)
        injectRadar()
        lay(root, layer)
        val radar = layer.getChildAt(layer.childCount - 1) as dev.drivebridge.app.video.RadarBubbleView
        org.junit.Assert.assertEquals(dev.drivebridge.app.video.RadarBubbleView.Stage.BUBBLE_IN, radar.stage)
        assertFreeOfEachOther(layer)
        val b = (layer.getChildAt(0) as dev.drivebridge.app.video.BubbleView).bounds()!!
        org.junit.Assert.assertTrue("the media bubble takes its own touches", layer.hitTest(b.centerX(), b.centerY()))
        org.junit.Assert.assertFalse("the dashboard button is free", layer.hitTest(switchButton.left + switchButton.width / 2, switchButton.top + switchButton.height / 2))
        org.junit.Assert.assertFalse("map area stays with Android Auto", layer.hitTest(512, 300))
        org.junit.Assert.assertFalse("left edge stays with Android Auto", layer.hitTest(20, 300))
        paparazzi.snapshot(root)
    }

    @Test fun aaCallBubble() {
        val (root, layer) = aaLayer()
        clearRadar()
        injectRadar()
        val call = layer.getChildAt(1) as dev.drivebridge.app.video.CallBubbleView
        fun settle() {
            lay(root, layer)
            call.removeCallbacks(call.javaClass.getDeclaredField("collapse").apply { isAccessible = true }.get(call) as Runnable) // the render would run the 8 s close
            call.animate().cancel(); call.alpha = 1f; call.scaleX = 1f; call.scaleY = 1f
            call.javaClass.superclass.getDeclaredField("grow").apply { isAccessible = true }.let { (it.get(call) as? android.animation.ValueAnimator)?.cancel() }
            call.layoutParams.height = call.openHeight()
            call.requestLayout()
            lay(root, layer)
            call.place()
        }
        setFlow(bridge, "_call", ringing)
        settle()
        org.junit.Assert.assertEquals("media gives its place to the call", android.view.View.GONE, layer.getChildAt(0).visibility)
        paparazzi.snapshot(root, "ringing")
        setFlow(bridge, "_call", dev.drivebridge.app.notifications.CarCall("c", "com.android.server.telecom", "أحمد محمود", "0100 123 4567", false, 0L, null, null, null, null))
        settle()
        val b = call.bounds()!!
        org.junit.Assert.assertTrue("answered call fits above Android Auto's media buttons: $b", b.left > 716 && b.bottom < 390)
        org.junit.Assert.assertTrue("open: the buttons show $b open=${call.isOpen} oh=${call.openHeight()} lp=${call.layoutParams.height} vis=${call.visibility}", b.height() > call.size * 4)
        org.junit.Assert.assertTrue("the call bubble takes its own touches", layer.hitTest(b.centerX(), b.top + 10))
        paparazzi.snapshot(root, "answered")
        setFlow<Any?>(bridge, "_call", null)
    }

    @Test fun aaBubblesOpenDownwards() {
        val (root, layer) = aaLayer()
        clearRadar()
        lay(root, layer)
        injectRadar()
        lay(root, layer)
        val media = layer.getChildAt(0) as dev.drivebridge.app.video.MediaBubbleView
        val radar = layer.getChildAt(layer.childCount - 1) as dev.drivebridge.app.video.RadarBubbleView
        val closed = media.bounds()!!
        media.setOpen(true, animate = false)
        radar.javaClass.getDeclaredMethod("advance").apply { isAccessible = true }.invoke(radar)
        org.junit.Assert.assertEquals(dev.drivebridge.app.video.RadarBubbleView.Stage.OPEN, radar.stage)
        // Animations do not run in a snapshot: finish the radar's at once.
        radar.javaClass.superclass.getDeclaredField("grow").apply { isAccessible = true }.let { (it.get(radar) as android.animation.ValueAnimator).cancel() }
        radar.layoutParams.height = radar.openHeight()
        lay(root, layer)
        val open = media.bounds()!!
        org.junit.Assert.assertEquals("same width", closed.width(), open.width())
        org.junit.Assert.assertEquals("same place", closed.top, open.top)
        org.junit.Assert.assertTrue("taller", open.height() > closed.height() * 3)
        assertFreeOfEachOther(layer)
        paparazzi.snapshot(root)
    }

    @Test fun radarBubbleClosesAgainThenGoes() {
        val (root, layer) = aaLayer()
        clearRadar()
        lay(root, layer)
        injectRadar()
        lay(root, layer)
        val radar = layer.getChildAt(layer.childCount - 1) as dev.drivebridge.app.video.RadarBubbleView
        val advance = radar.javaClass.getDeclaredMethod("advance").apply { isAccessible = true }
        advance.invoke(radar)
        clearRadar() // camera passed
        lay(root, layer)
        org.junit.Assert.assertEquals(dev.drivebridge.app.video.RadarBubbleView.Stage.BUBBLE_OUT, radar.stage)
        org.junit.Assert.assertFalse(radar.isOpen)
        radar.performClick()
        org.junit.Assert.assertEquals("a tap opens it again", dev.drivebridge.app.video.RadarBubbleView.Stage.OPEN, radar.stage)
        advance.invoke(radar)
        advance.invoke(radar)
        org.junit.Assert.assertEquals(dev.drivebridge.app.video.RadarBubbleView.Stage.HIDDEN, radar.stage)
    }

    @Test fun phoneMusicBubbleComesWithMusicAndStaysClosedAfterX() {
        val kit = dev.drivebridge.app.video.CarKit(paparazzi.context, { dev.drivebridge.app.video.CarScreenGeometry.computeDashboardUiScale(1024, 592, 200) }, null, { null })
        val bubble = dev.drivebridge.app.video.MediaBubbleView(kit, true, null) {}
        bubble.layoutParams = android.widget.FrameLayout.LayoutParams(75, 75)
        val off = dev.drivebridge.app.radio.RadioState()
        bubble.bind(off, ytMusic(playing = false))
        org.junit.Assert.assertEquals(android.view.View.GONE, bubble.visibility)
        bubble.bind(off, ytMusic())
        org.junit.Assert.assertEquals(android.view.View.VISIBLE, bubble.visibility)
        bubble.bind(off, ytMusic(playing = false))
        org.junit.Assert.assertEquals("paused: the bubble waits", android.view.View.VISIBLE, bubble.visibility)
        bubble.javaClass.getDeclaredField("hiddenPkg").apply { isAccessible = true }.set(bubble, ytMusic().packageName)
        bubble.bind(off, ytMusic())
        org.junit.Assert.assertEquals("closed by hand", android.view.View.GONE, bubble.visibility)
        bubble.bind(off, ytMusic().copy(packageName = "com.spotify.music"))
        org.junit.Assert.assertEquals("another app", android.view.View.VISIBLE, bubble.visibility)
    }

    /**
     * Exactly the car's path: the head unit reports car pixels (1024x600) → UsbLinkForegroundService
     * scales them to the encoder size (1024x592) → CarDisplay.dispatchCarTouch builds a MotionEvent
     * and dispatches it to the dashboard window's root.
     */
    private fun carTouch(root: android.view.View, encX: Int, encY: Int, action: Int, downTime: Long) {
        val cw = 1024; val ch = 600; val dw = 1024; val dh = 592
        val carX = (encX * cw + dw - 1) / dw
        val carY = (encY * ch + dh - 1) / dh
        val x = carX * dw / cw
        val y = carY * dh / ch
        val ev = android.view.MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
        root.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun centerIn(root: android.view.View, v: android.view.View): Pair<Int, Int> {
        var x = v.width / 2f
        var y = v.height / 2f
        var cur: android.view.View? = v
        while (cur != null && cur !== root) {
            x += cur.left + cur.translationX - cur.scrollX
            y += cur.top + cur.translationY - cur.scrollY
            cur = cur.parent as? android.view.View
        }
        return x.toInt() to y.toInt()
    }

    private fun anyPressed(v: android.view.View): Boolean =
        v.isPressed || (v is android.view.ViewGroup && (0 until v.childCount).any { anyPressed(v.getChildAt(it)) })

    @Test
    fun carTouchesReachDashboardControls() {
        val d = dash()
        d.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1024, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(592, android.view.View.MeasureSpec.EXACTLY),
        )
        d.layout(0, 0, 1024, 592)
        @Suppress("UNCHECKED_CAST")
        val items = InfotainmentDashboardView::class.java.getDeclaredField("dockTabItems").apply { isAccessible = true }
            .get(d) as Map<dev.drivebridge.app.video.InfotainmentTab, android.view.View>
        for ((tab, v) in items) {
            val (cx, cy) = centerIn(d, v)
            org.junit.Assert.assertTrue("$tab is on screen at ($cx,$cy)", cx in 0 until 1024 && cy in 0 until 592)
            val down = android.os.SystemClock.uptimeMillis()
            carTouch(d, cx, cy, android.view.MotionEvent.ACTION_DOWN, down)
            org.junit.Assert.assertTrue("car touch DOWN at ($cx,$cy) presses $tab", anyPressed(v))
            carTouch(d, cx, cy, android.view.MotionEvent.ACTION_CANCEL, down)
            org.junit.Assert.assertFalse("CANCEL releases $tab", anyPressed(v))
        }
        // A tap on empty map must not press any dock control.
        val down = android.os.SystemClock.uptimeMillis()
        carTouch(d, 400, 300, android.view.MotionEvent.ACTION_DOWN, down)
        org.junit.Assert.assertFalse(items.values.any { anyPressed(it) })
        carTouch(d, 400, 300, android.view.MotionEvent.ACTION_UP, down)
    }

    @Test
    fun dashboardEnglish() = paparazzi.snapshot(dash(dev.drivebridge.app.settings.AppLanguage.EN))

    @Test fun keyboardEnglish() = paparazzi.snapshot(dash(dev.drivebridge.app.settings.AppLanguage.EN).apply { showKeyboard(this, en = true) })

    private fun showKeyboard(d: InfotainmentDashboardView, en: Boolean = false) = d.run {
        // Lay out once at the screenshot's size first: a new size rebuilds the keys inside a layout pass, and keys
        // added then are only placed on the next frame, which a screenshot never draws.
        measure(android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(578, android.view.View.MeasureSpec.EXACTLY))
        layout(0, 0, 1000, 578)
        keyboardController.openCallbackSession(hint = if (en) "Where to?" else "إلى أين؟", onSubmit = {})
        val kb = dev.drivebridge.app.video.keyboard.DashboardKeyboardPopupView::class.java
        val field = InfotainmentDashboardView::class.java.getDeclaredField("keyboardPopupView").apply { isAccessible = true }
        val m = kb.declaredMethods.first { it.name == "renderState" && it.parameterCount == 2 }
        m.isAccessible = true
        val popup = field.get(this)
        m.invoke(popup, keyboardController.state.value, true)
        // The sheet slides up with an animation, which screenshots do not run.
        kb.getDeclaredField("sheetContainer").apply { isAccessible = true }.let { (it.get(popup) as android.view.View).apply { animate().cancel(); translationY = 0f } }
        measure(android.view.View.MeasureSpec.makeMeasureSpec(1000, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(578, android.view.View.MeasureSpec.EXACTLY))
        layout(0, 0, 1000, 578)
        // Paparazzi lays the screen out again and the keys miss that frame; this picture is drawn straight from the view.
        val bmp = android.graphics.Bitmap.createBitmap(1000, 578, android.graphics.Bitmap.Config.ARGB_8888)
        draw(android.graphics.Canvas(bmp))
        java.io.File("build/keyboard-${if (en) "en" else "ar"}.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun keyboard() = paparazzi.snapshot(dash().apply { showKeyboard(this) })
}

class PhoneSnapshotTest {
    @get:Rule
    val paparazzi = Paparazzi(environment = snapEnvironment(), deviceConfig = DeviceConfig.PIXEL_5.copy(locale = "ar", softButtons = false))

    private fun home(s: ConnectionSnapshot) = paparazzi.snapshot {
        DriveBridgeTheme {
            Box(Modifier.fillMaxSize().background(dev.drivebridge.app.ui.theme.DriveBridgeColors.BgCanvas)) {
                HomeScreen(true, s, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
    }

    private fun shell(tab: dev.drivebridge.app.ui.screens.PhoneTab, content: @androidx.compose.runtime.Composable () -> Unit) = paparazzi.snapshot {
        DriveBridgeTheme {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
                androidx.compose.material3.Scaffold(containerColor = dev.drivebridge.app.ui.theme.DriveBridgeColors.BgCanvas, bottomBar = { dev.drivebridge.app.ui.screens.PhoneTabBar(true, tab) {} }) { p ->
                    Box(Modifier.fillMaxSize().then(androidx.compose.ui.Modifier.padding(p))) { content() }
                }
            }
        }
    }

    @Test fun settingsTab() = shell(dev.drivebridge.app.ui.screens.PhoneTab.SETTINGS) {
        dev.drivebridge.app.ui.screens.SettingsScreen(AppSettings(), dev.drivebridge.app.aa.IdentityLoadResult.Invalid("x", "y"), null, true, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }

    @Test fun dashboardTab() = shell(dev.drivebridge.app.ui.screens.PhoneTab.DASHBOARD) {
        dev.drivebridge.app.ui.screens.DashboardTabScreen(true, {}, {})
    }

    @Test fun dashboardTabLook() = shell(dev.drivebridge.app.ui.screens.PhoneTab.DASHBOARD) { dev.drivebridge.app.ui.screens.DashboardTabScreen(true, {}, {}, 1) }
    @Test fun dashboardTabSound() = shell(dev.drivebridge.app.ui.screens.PhoneTab.DASHBOARD) { dev.drivebridge.app.ui.screens.DashboardTabScreen(true, {}, {}, 2) }
    @Test fun dashboardTabSafety() = shell(dev.drivebridge.app.ui.screens.PhoneTab.DASHBOARD) { dev.drivebridge.app.ui.screens.DashboardTabScreen(true, {}, {}, 3) }

    @Test fun homeTab() = shell(dev.drivebridge.app.ui.screens.PhoneTab.HOME) {
        HomeScreen(true, ConnectionSnapshot(aaServerReachable = true), {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    }

    /** The Dashvia launcher icon (its two adaptive-icon layers, masked like a launcher), the themed icon, the emblem, the notification icon. */
    @Test fun launcherIcon() {
        val ctx = paparazzi.context
        val d = ctx.resources.displayMetrics.density
        fun image(res: Int, sizeDp: Int) = android.widget.ImageView(ctx).apply {
            setImageResource(res)
            scaleType = android.widget.ImageView.ScaleType.FIT_XY
            layoutParams = android.widget.LinearLayout.LayoutParams((sizeDp * d).toInt(), (sizeDp * d).toInt()).apply { setMargins(24, 24, 24, 24) }
        }
        // Layoutlib cannot inflate <adaptive-icon>: draw its two layers, masked like a launcher (circle or rounded square).
        fun launcher(sizeDp: Int, round: Boolean) = image(dev.drivebridge.app.R.drawable.ic_dashvia_fg, sizeDp).apply {
            setBackgroundResource(dev.drivebridge.app.R.drawable.ic_dashvia_bg)
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: android.view.View, o: android.graphics.Outline) =
                    o.setRoundRect(0, 0, v.width, v.height, if (round) v.width / 2f else v.width * 0.22f)
            }
            clipToOutline = true
        }
        val col = android.widget.LinearLayout(ctx).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(0xFFECEFF3.toInt())
            setPadding(24, 24, 24, 24)
            addView(launcher(192, false))
            addView(android.widget.LinearLayout(ctx).apply {
                addView(launcher(72, true))
                addView(launcher(48, true))
            })
            addView(android.widget.LinearLayout(ctx).apply {
                setBackgroundColor(0xFF181B1F.toInt())
                addView(image(dev.drivebridge.app.R.drawable.ic_dashvia_mono, 72))
                addView(image(dev.drivebridge.app.R.drawable.ic_pd_emblem, 48))
                addView(image(dev.drivebridge.app.R.drawable.ic_launcher_drivebridge, 24))
            })
        }
        paparazzi.snapshot(col)
    }

    @Test fun ready() = home(ConnectionSnapshot(aaServerReachable = true))
    @Test fun notConnectedEnglish() = paparazzi.snapshot { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(androidx.compose.ui.platform.LocalDensity.current.density, 1.15f)) {
        HomeScreen(false, ConnectionSnapshot(), {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
    } }

    @Test fun readyEnglish() = paparazzi.snapshot {
        DriveBridgeTheme {
            Box(Modifier.fillMaxSize().background(dev.drivebridge.app.ui.theme.DriveBridgeColors.BgCanvas)) {
                HomeScreen(false, ConnectionSnapshot(aaServerReachable = true, usbCableAttached = true), {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
    }
    @Test fun connected() = home(ConnectionSnapshot(phase = ConnectionPhase.CONNECTED, aaServerReachable = true, usbCableAttached = true, carScreenLinked = true, transportKind = TransportKind.USB_ACCESSORY, displayMode = DisplayMode.ANDROID_AUTO, connectedCarName = "JSBD36-PROT", carWidth = 1024, carHeight = 600))
    @Test fun attention() = home(ConnectionSnapshot(phase = ConnectionPhase.NEEDS_TAP, usbCableAttached = true, carScreenLinked = false, transportKind = TransportKind.USB_ACCESSORY, detailAr = "Android Auto مش بيرد. افتح Android Auto ← القائمة ⋮ ← Stop ثم Start head unit server.", detailEn = ""))
}

