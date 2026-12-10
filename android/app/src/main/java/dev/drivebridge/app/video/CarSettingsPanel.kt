package dev.drivebridge.app.video

import dev.drivebridge.app.connection.carState
import dev.drivebridge.app.connection.words
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.drivebridge.app.DriveBridgeApp
import dev.drivebridge.app.R
import dev.drivebridge.app.connection.ConnectionPhase
import dev.drivebridge.app.connection.DisplayMode
import dev.drivebridge.app.dashboard.AccentPreset
import dev.drivebridge.app.dashboard.DashboardPrefs
import dev.drivebridge.app.dashboard.HomeStyleName
import dev.drivebridge.app.dashboard.indexOr
import dev.drivebridge.app.dashboard.DockSide
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.safety.RoadSafetyEngine
import kotlinx.coroutines.launch

/**
 * Car Settings: category list on the start side, the chosen category on the end side.
 * Everything here is also editable from the phone; both write the same [DashboardPrefs].
 */
class CarSettingsPanel(
    private val kit: CarKit,
    private val isAr: Boolean,
    private val onBanner: (String) -> Unit,
    private val onSwitchMode: (DisplayMode) -> Unit,
) : LinearLayout(kit.context) {

    private enum class Cat(val ar: String, val en: String, val icon: Int) {
        LOOK("المظهر والخلفيات", "Appearance", R.drawable.ic_pd_dashboard),
        LAYOUT("الشاشة والتخطيط", "Display & layout", R.drawable.ic_pd_apps),
        MEDIA("الوسائط ويوتيوب", "Media & YouTube", R.drawable.ic_pd_play),
        RADAR("الرادار والسرعة", "Radar & speed", R.drawable.ic_pd_speed),
        LINK("الاتصال والتشخيص", "Connection", R.drawable.ic_pd_settings),
    }

    private var current = Cat.LOOK
    private val catList = LinearLayout(context).apply { orientation = VERTICAL }
    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false; clipToPadding = false }
    private val app get() = context.applicationContext as DriveBridgeApp

    init {
        orientation = HORIZONTAL
        val side = LinearLayout(context).apply {
            orientation = VERTICAL
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(kit.dp(8f), kit.dp(12f), kit.dp(8f), kit.dp(12f))
            addView(kit.text(if (isAr) "الإعدادات" else "Settings", 22f, bold = true).apply {
                setPadding(kit.dp(10f), 0, kit.dp(10f), kit.dp(12f))
            })
            addView(catList)
        }
        addView(side, LayoutParams(kit.dp(232f), LayoutParams.MATCH_PARENT).apply { marginEnd = kit.dp(10f) })
        scroll.setPadding(0, 0, 0, kit.dp(24f))
        // The glass shows the wallpaper behind it: a card that moved must be drawn again, all of it.
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> for (i in 0 until body.childCount) body.getChildAt(i).invalidate() }
        scroll.addView(body, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        renderCats()
        renderBody()
    }

    fun refresh() = renderBody()

    private fun renderCats() {
        catList.removeAllViews()
        Cat.values().forEach { c ->
            val on = c == current
            catList.addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = if (on) kit.rounded(Color.argb(56, 255, 255, 255), 14f) else null
                setPadding(kit.dp(12f), 0, kit.dp(10f), 0)
                addView(ImageView(context).apply {
                    setImageResource(c.icon)
                    setColorFilter(if (on) kit.accent else Color.parseColor(Tokens.TEXT_2))
                }, LayoutParams(kit.dp(22f), kit.dp(22f)).apply { marginEnd = kit.dp(12f) })
                addView(kit.text(if (isAr) c.ar else c.en, 18f, if (on) Color.WHITE else Color.parseColor(Tokens.TEXT_2), bold = on))
                setOnClickListener { current = c; renderCats(); renderBody(); scroll.scrollTo(0, 0) }
            }, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(52f)).apply { bottomMargin = kit.dp(4f) })
        }
    }

    private fun renderBody() {
        body.removeAllViews()
        when (current) {
            Cat.LOOK -> look()
            Cat.LAYOUT -> layout()
            Cat.MEDIA -> media()
            Cat.RADAR -> radar()
            Cat.LINK -> link()
        }
    }

    private fun t(ar: String, en: String) = if (isAr) ar else en

    // ------------------------------------------------------------------ Appearance

    private fun look() {
        if (DashboardPrefs.current.dashStyle == 1) {
            // Nayl: the screen is always plain dark, so the wallpapers would change nothing.
            body.addView(kit.sectionLabel(t("خلفية لوحة القيادة", "Wallpaper")))
            body.addView(kit.group(kit.settingRow(t("خلفية داكنة ثابتة", "Plain dark background"),
                t("شكل «${HomeStyleName.AR}» يستخدم خلفية داكنة. لاختيار خلفية أخرى اختر الشكل الحالي من «الشاشة والتخطيط».",
                    "The ${HomeStyleName.EN} look uses a plain dark screen. To pick a wallpaper, choose the current look under Screen & layout."), null)))
            return
        }
        body.addView(kit.sectionLabel(t("خلفية لوحة القيادة", "Wallpaper")))
        val grid = GridLayout(context).apply { columnCount = 4 }
        val choice = DashboardWallpaper.choice(context)
        DashboardWallpaper.builtIns.forEach { b ->
            val on = b.id == choice
            val tile = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(kit.dp(4f), kit.dp(4f), kit.dp(4f), kit.dp(6f))
                addView(ImageView(context).apply {
                    setImageBitmap(DashboardWallpaper.generate(b.id, 160, 92))
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = kit.rounded(Color.BLACK, 12f, if (on) kit.accent else Color.argb(60, 255, 255, 255))
                    setPadding(if (on) kit.dp(3f) else 1, if (on) kit.dp(3f) else 1, if (on) kit.dp(3f) else 1, if (on) kit.dp(3f) else 1)
                    clipToOutline = true
                    outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                }, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(62f)))
                addView(kit.text(if (isAr) b.nameAr else b.nameEn, 15f, if (on) Color.WHITE else Color.parseColor(Tokens.TEXT_2)).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(4f), 0, 0)
                })
                setOnClickListener { DashboardWallpaper.setChoice(context, b.id); renderBody() }
            }
            grid.addView(tile, GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) })
        }
        body.addView(kit.group(grid.apply { setPadding(kit.dp(8f), kit.dp(8f), kit.dp(8f), kit.dp(4f)) },
            kit.settingRow(t("صورة من الهاتف", "Photo from your phone"),
                t("اخترها من الهاتف: لوحة القيادة ← المظهر ← صورة من المعرض", "Pick it on the phone: Dashboard → Look → From gallery"), null)))

        body.addView(kit.sectionLabel(t("القيادة ليلًا", "Night driving")))
        body.addView(kit.group(kit.toggleRow(t("وضع الليل التلقائي", "Automatic night mode"), t("تعتيم لوحة القيادة من الغروب إلى الشروق", "Dims the dashboard from sunset to sunrise"),
            { DashboardPrefs.current.nightDim }) { v -> DashboardPrefs.update { it.copy(nightDim = v) } }))
        body.addView(kit.sectionLabel(t("شفافية الزجاج", "Glass translucency")))
        val label = kit.secondary(opacityLabel(), 16f, 1)
        body.addView(kit.group(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(kit.dp(16f), kit.dp(12f), kit.dp(16f), kit.dp(12f))
            addView(label)
            addView(kit.slider(DashboardPrefs.current.glassOpacity) { v ->
                DashboardPrefs.update { it.copy(glassOpacity = v) }
                label.text = opacityLabel()
                rootView?.invalidate()
                invalidateTree(rootView)
            }, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(40f)))
        }))

        body.addView(kit.sectionLabel(t("لون التمييز", "Accent colour")))
        val swatches = LinearLayout(context).apply { orientation = HORIZONTAL; setPadding(kit.dp(12f), kit.dp(12f), kit.dp(12f), kit.dp(12f)) }
        AccentPreset.values().forEach { a ->
            val on = a == DashboardPrefs.current.accent
            swatches.addView(LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(View(context).apply {
                    background = kit.rounded(a.color, 20f, if (on) Color.WHITE else null).apply { if (on) setStroke(kit.dp(3f), Color.WHITE) }
                }, LayoutParams(kit.dp(40f), kit.dp(40f)))
                addView(kit.text(if (isAr) a.labelAr else a.labelEn, 15f, if (on) Color.WHITE else Color.parseColor(Tokens.TEXT_2)).apply {
                    gravity = Gravity.CENTER; setPadding(0, kit.dp(6f), 0, 0)
                })
                setOnClickListener { DashboardPrefs.update { it.copy(accent = a) }; renderCats(); renderBody(); invalidateTree(rootView) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        body.addView(kit.group(swatches))
    }

    private fun opacityLabel(): String {
        val pct = (DashboardPrefs.current.glassOpacity * 100).toInt()
        return t("كثافة الزجاج: $pct٪ (الأعلى أوضح للقراءة)", "Glass density: $pct% (higher = easier to read)")
    }

    private fun invalidateTree(v: View?) {
        v ?: return
        v.invalidate()
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) invalidateTree(v.getChildAt(i))
    }

    // ------------------------------------------------------------------ Display & layout

    private fun layout() {
        body.addView(kit.sectionLabel(t("لغة الواجهة", "Interface language")))
        body.addView(kit.group(LinearLayout(context).apply {
            setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
            addView(kit.segmented(listOf("العربية", "English"), { if (isAr) 0 else 1 }) { i ->
                val lang = if (i == 0) dev.drivebridge.app.settings.AppLanguage.AR else dev.drivebridge.app.settings.AppLanguage.EN
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
                    app.settingsRepository.updateSettings { it.copy(language = lang) }
                    kotlinx.coroutines.delay(400L) // let the service pick up the new language
                    DashboardPrefs.bumpRevision()
                }
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }))
        body.addView(kit.sectionLabel(t("شكل الشاشة الرئيسية", "Home screen style")))
        body.addView(kit.group(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
            addView(kit.segmented(listOf(t("الحالي", "Current"), t("${HomeStyleName.AR} (تجريبي)", "${HomeStyleName.EN} (beta)")),
                { DashboardPrefs.current.dashStyle },
            ) { i -> DashboardPrefs.update { it.copy(dashStyle = i) } }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(kit.secondary(t("${HomeStyleName.AR}: خريطة كبيرة، وشريط في الأسفل فيه الساعة والسرعة والتطبيقات.",
                "${HomeStyleName.EN}: a big map and a bar along the bottom with the clock, speed and apps.")).apply {
                setPadding(kit.dp(4f), kit.dp(10f), 0, 0)
            })
        }))
        body.addView(kit.sectionLabel(t("مكان الشريط الجانبي", "Dock position")))
        val dock = kit.segmented(
            listOf(t("تلقائي", "Auto"), t("يسار (جهة السائق)", "Left (driver)"), t("يمين", "Right")),
            { DashboardPrefs.current.dockSide.ordinal },
        ) { i -> DashboardPrefs.update { it.copy(dockSide = DockSide.values()[i]) } }
        body.addView(kit.group(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
            addView(dock)
            addView(kit.secondary(t("تبقى الخريطة بجوار الشريط، الأقرب إلى يدك.", "The map always sits next to the dock, closest to your hand.")).apply {
                setPadding(kit.dp(4f), kit.dp(10f), 0, 0)
            })
        }))
        body.addView(kit.group(
            kit.toggleRow(t("نظام 24 ساعة", "24-hour clock"), t("عند إيقافه تظهر الساعة بنظام 12 ساعة", "Off shows a 12-hour clock"),
                { DashboardPrefs.current.clock24h }) { v -> DashboardPrefs.update { it.copy(clock24h = v) } },
        ))
        body.addView(kit.sectionLabel(t("شريط بجانب Android Auto (تجريبي)", "Strip beside Android Auto (beta)")))
        body.addView(kit.group(kit.toggleRow(t("شريط على يمين Android Auto", "Strip on the right of Android Auto"),
            t("يصغر Android Auto قليلًا، وتظهر السرعة والرادار والموسيقى والراديو في شريط بجانبه بدل الأزرار العائمة فوقه. يُعاد تشغيل Android Auto مرة واحدة.",
                "Android Auto gets a little narrower; speed, cameras, music and radio sit in a strip beside it instead of floating on it. Android Auto restarts once."),
            { DashboardPrefs.current.aaSideStrip }) { v ->
            DashboardPrefs.update { it.copy(aaSideStrip = v) }
            dev.drivebridge.app.aa.AaReconnectBus.requestReconnect("Android Auto side strip")
        }))
        body.addView(kit.sectionLabel(t("حجم واجهة Android Auto", "Android Auto size")))
        val aaSizes = listOf(200, 240, 280)
        body.addView(kit.group(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
            addView(kit.segmented(listOf(t("صغير", "Small"), t("عادي", "Normal"), t("كبير", "Large")),
                { aaSizes.indexOr(DashboardPrefs.current.aaDpi, 1) },
            ) { i ->
                DashboardPrefs.update { it.copy(aaDpi = aaSizes[i]) }
                dev.drivebridge.app.aa.AaReconnectBus.requestReconnect("Android Auto size")
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(kit.secondary(t("يُعاد تشغيل Android Auto مرة واحدة لتطبيق الحجم.", "Android Auto restarts once to apply the size.")).apply {
                setPadding(kit.dp(4f), kit.dp(10f), 0, 0)
            })
        }))
        body.addView(kit.group(
            kit.toggleRow(t("Android Auto خفيف (800×480)", "Light Android Auto (800×480)"),
                t("أخف على الهاتف وصورة أنعم قليلًا. يُطبَّق عند التوصيل التالي بالسيارة.", "Easier on the phone, a slightly softer picture. Applies the next time you plug in."),
                { DashboardPrefs.current.aaLight }) { v -> DashboardPrefs.update { it.copy(aaLight = v) } },
        ))
        body.addView(kit.sectionLabel(t("حجم النص والأيقونات", "Text & icon size")))
        val sizes = listOf(0.9f, 1.0f, 1.12f, 1.25f)
        body.addView(kit.group(LinearLayout(context).apply {
            setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
            addView(kit.segmented(listOf(t("صغير", "Small"), t("عادي", "Normal"), t("كبير", "Large"), t("كبير جدًا", "Largest")),
                { sizes.indices.minByOrNull { kotlin.math.abs(sizes[it] - DashboardPrefs.current.textScale) } ?: 1 },
            ) { i -> DashboardPrefs.update { it.copy(textScale = sizes[i]) } }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }))
    }

    // ------------------------------------------------------------------ Media & YouTube

    private fun media() {
        body.addView(kit.sectionLabel(t("يوتيوب والفيديو", "YouTube & video")))
        body.addView(kit.group(
            kit.toggleRow(
                t("تشغيل يوتيوب أثناء القيادة", "Bypass YouTube playback & driving lock"),
                t("يشغّل الفيديو والصوت أثناء الحركة ولا يوقف يوتيوب عند إخفاء الصفحة. للراكب أو للاستماع فقط — انتبه للطريق.",
                    "Plays video and audio while moving and stops YouTube pausing in the background. For passengers or listening only: eyes on the road."),
                { DashboardPrefs.current.youtubeUnlock },
            ) { v -> DashboardPrefs.update { it.copy(youtubeUnlock = v) } },
        ))
        body.addView(kit.sectionLabel(t("بطاقة الوسائط في الرئيسية", "Home media card")))
        body.addView(kit.group(
            LinearLayout(context).apply {
                setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
                addView(kit.segmented(listOf(t("وسائط الهاتف", "Phone media"), t("راديو الإنترنت", "Internet radio")),
                    { if (DashboardPrefs.current.mediaSourceRadio) 1 else 0 },
                ) { i -> DashboardPrefs.update { it.copy(mediaSourceRadio = i == 1) } }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            },
        ))
    }

    // ------------------------------------------------------------------ Radar & speed

    private fun radar() {
        body.addView(kit.sectionLabel(t("تنبيهات الرادار", "Speed camera alerts")))
        body.addView(kit.group(
            kit.toggleRow(t("التنبيه إلى الرادارات أمامك", "Alert for cameras ahead"),
                t("من خرائط OpenStreetMap، للرادارات أمامك فقط. قد تنقص بعض الرادارات.", "OpenStreetMap data, only cameras ahead. Some may be missing."),
                { DashboardPrefs.current.radarEnabled }) { v -> DashboardPrefs.update { it.copy(radarEnabled = v) } },
            LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(kit.dp(16f), kit.dp(10f), kit.dp(16f), kit.dp(14f))
                addView(kit.text(t("مسافة التنبيه", "Warning distance"), 19f, bold = true).apply { setPadding(0, 0, 0, kit.dp(6f)) })
                addView(kit.text(t("المسافة تتبع سرعتك: 6 أمتار لكل كم/س (من 300 إلى 1200 م)، تنبيه واحد لكل كاميرا", "The distance follows your speed: 6 m per km/h (300 to 1,200 m), one warning per camera"), 16f, lines = 3))
            },
            kit.toggleRow(t("تحذير منطوق", "Spoken warning"), t("«انتبه، رادار سرعة ثابت بعد 400 متر»", "\"Speed camera in 400 meters\""),
                { DashboardPrefs.current.radarVoice }) { v -> DashboardPrefs.update { it.copy(radarVoice = v) } },
            kit.toggleRow(t("نغمة الاقتراب", "Approach beeps"), t("نغمة خفيفة قرب الرادار فقط، تعلو كلما اقتربت.", "Soft beeps near the camera only, louder as you get closer."), { DashboardPrefs.current.radarChime }) { v ->
                DashboardPrefs.update { it.copy(radarChime = v) }
            },
            kit.settingRow(t("تجربة التنبيه", "Try the alert"), t("رادار وهمي يقترب لمدة 15 ثانية.", "A pretend camera comes closer for 15 seconds."),
                rowButton(t("تجربة", "Try")) { RoadSafetyEngine.playDemo() }),
            kit.toggleRow(t("أصوات التنبيه", "Alert sounds"), t("صوت مختلف لكل تنبيه: جرس للرسائل، صفارة خفيفة للرادار، نغمتان لتجاوز السرعة.", "A different sound for each: a bell for messages, a soft siren for cameras, two beeps for over the limit."), { DashboardPrefs.current.alertBell }) { v ->
                DashboardPrefs.update { it.copy(alertBell = v) }
                dev.drivebridge.app.safety.AlertBell.ring()
            },
            kit.toggleRow(t("نغمة عند تجاوز السرعة", "Chime when over the limit"), null, { DashboardPrefs.current.overspeedChime }) { v ->
                DashboardPrefs.update { it.copy(overspeedChime = v) }
            },
        ))

        body.addView(kit.group(
            kit.settingRow(t("حد السرعة", "Speed limit"),
              t("يُقرأ من الخريطة للطريق الذي تسير عليه. الإطار المتقطع يعني حدًا تقديريًا، ولا يصدر عنه إنذار. اضغط مطولًا على العلامة لتصحيح الحد، وسيُحفظ لهذا الطريق.",
                "Read from the map for the road you are on. A dashed ring is an estimate and never warns. Long-press the sign to correct it; the road remembers."), null),
        ))

        body.addView(kit.group(
            kit.toggleRow(t("حالة المرور على الخريطة", "Traffic on the map"),
                if (DashboardPrefs.current.trafficKey.isBlank()) t("أضف مفتاح TomTom المجاني من الهاتف: لوحة القيادة ثم الأماكن.", "Add a free TomTom key on the phone: Dashboard, then Places.")
                else t("أخضر: سالك، برتقالي: بطيء، أحمر: مزدحم.", "Green: clear, orange: slow, red: jammed."),
                { DashboardPrefs.current.traffic }) { v -> DashboardPrefs.update { it.copy(traffic = v) } },
        ))

        body.addView(kit.sectionLabel(t("الرحلة ونقاط الرادار", "Trip & radar points")))
        val saved = RoadSafetyEngine.userPoints().size
        body.addView(kit.group(
            kit.settingRow(t("عدّاد الرحلة", "Trip meter"), null, rowButton(t("تصفير الرحلة", "Reset trip")) {
                RoadSafetyEngine.resetTrip(); onBanner(t("تم تصفير عدّاد الرحلة", "Trip reset"))
            }),
            kit.settingRow(t("رادار غير موجود على الخريطة؟", "Camera missing from the map?"),
                t("احفظ مكانك الحالي كرادار. محفوظ: $saved", "Save where you are as a camera. Saved: $saved"),
                rowButton(t("رادار هنا", "Camera here"), filled = true) {
                    onBanner(if (RoadSafetyEngine.markRadarHere()) t("تم حفظ الرادار هنا", "Camera saved here") else t("في انتظار إشارة GPS", "Waiting for GPS"))
                    renderBody()
                }),
        ))
    }

    // ------------------------------------------------------------------ Connection & diagnostics

    private fun link() {
        val snap = app.connectionState.snapshot.value
        val perf = app.logger.perf.value
        val linked = snap.carScreenLinked || snap.phase == ConnectionPhase.CONNECTED
        body.addView(kit.sectionLabel(t("الحالة الآن", "Live status")))
        body.addView(kit.group(
            statusRow(t("شاشة السيارة (USB)", "Car screen (USB)"), if (linked) t("متصلة", "Linked") else t("غير متصلة", "Not linked"), linked,
                snap.connectedCarName.ifBlank { "${snap.carWidth}×${snap.carHeight}" }),
            statusRow("Android Auto", snap.carState().words(isAr), snap.carState() == dev.drivebridge.app.connection.CarState.CONNECTED,
                if (snap.displayMode == DisplayMode.ANDROID_AUTO) t("معروض الآن", "On screen now") else null),
            statusRow(t("الصورة", "Video"), "${perf.carEncodeFps} fps · ${perf.txKbps} kbps", perf.carEncodeFps > 0, null),
        ))
        val logBox = kit.text("", 15f, Color.parseColor(Tokens.TEXT_2), lines = 400).apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textDirection = View.TEXT_DIRECTION_LTR
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            visibility = View.GONE
            setPadding(kit.dp(14f), kit.dp(10f), kit.dp(14f), kit.dp(10f))
        }
        val actions = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(kit.dp(14f), kit.dp(12f), kit.dp(14f), kit.dp(12f))
            addView(kit.pill(t("سجل التشخيص", "Diagnostics log")) {
                logBox.text = app.logger.logs.value.takeLast(60).joinToString("\n") { it.formatLine() }
                logBox.visibility = if (logBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }, LayoutParams(0, kit.dp(48f), 1f))
            addView(View(context), LayoutParams(kit.dp(10f), 1))
            addView(kit.pill(t("افتح Android Auto", "Open Android Auto"), filled = true) { onSwitchMode(DisplayMode.ANDROID_AUTO) }, LayoutParams(0, kit.dp(48f), 1f))
        }
        body.addView(kit.group(actions, logBox))
    }

    /** The button at the end of a settings row: one size in every row. */
    private fun rowButton(label: String, filled: Boolean = false, onClick: () -> Unit) =
        kit.pill(label, filled, 48f, onClick).apply { minWidth = kit.dp(132f); setPadding(kit.dp(12f), 0, kit.dp(12f), 0) }

    private fun statusRow(title: String, value: String, ok: Boolean, sub: String?): LinearLayout {
        val pillView = TextView(context).apply {
                typeface = CarType.regular(context)
            text = value
            minWidth = kit.dp(132f)
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            textDirection = (if (isAr) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR)
            setPadding(kit.dp(12f), kit.dp(4f), kit.dp(12f), kit.dp(4f))
            background = kit.rounded(Color.parseColor(if (ok) "#3330D158" else "#33FF9F0A"), 12f, Color.parseColor(if (ok) Tokens.OK else Tokens.WARN))
        }
        return kit.settingRow(title, sub, pillView)
    }
}
