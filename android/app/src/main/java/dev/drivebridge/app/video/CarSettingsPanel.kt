package dev.drivebridge.app.video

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
            background = kit.glassBg(this, 24f)
            setPadding(kit.dp(8f), kit.dp(12f), kit.dp(8f), kit.dp(12f))
            addView(kit.text(if (isAr) "الإعدادات" else "Settings", 22f, bold = true).apply {
                setPadding(kit.dp(10f), 0, kit.dp(10f), kit.dp(12f))
            })
            addView(catList)
        }
        addView(side, LayoutParams(kit.dp(232f), LayoutParams.MATCH_PARENT).apply { marginEnd = kit.dp(10f) })
        scroll.setPadding(0, 0, 0, kit.dp(24f))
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
                addView(kit.text(if (isAr) c.ar else c.en, 15f, if (on) Color.WHITE else Color.parseColor(Tokens.TEXT_2), bold = on))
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
        body.addView(kit.sectionLabel(t("خلفية الداشبورد", "Wallpaper")))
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
                addView(kit.text(if (isAr) b.nameAr else b.nameEn, 12f, if (on) Color.WHITE else Color.parseColor(Tokens.TEXT_2)).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(4f), 0, 0)
                })
                setOnClickListener { DashboardWallpaper.setChoice(context, b.id); renderBody() }
            }
            grid.addView(tile, GridLayout.LayoutParams().apply { width = 0; columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f) })
        }
        body.addView(kit.group(grid.apply { setPadding(kit.dp(8f), kit.dp(8f), kit.dp(8f), kit.dp(4f)) },
            kit.settingRow(t("صورة من الموبايل", "Photo from your phone"),
                t("اختارها من الموبايل: الرئيسية ← خلفية الداشبورد ← من المعرض", "Pick it on the phone: Home → Dashboard wallpaper → Gallery"), null)))

        body.addView(kit.sectionLabel(t("شفافية الزجاج", "Glass translucency")))
        val label = kit.secondary(opacityLabel(), 13f, 1)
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
                addView(kit.text(if (isAr) a.labelAr else a.labelEn, 12f, if (on) Color.WHITE else Color.parseColor(Tokens.TEXT_2)).apply {
                    gravity = Gravity.CENTER; setPadding(0, kit.dp(6f), 0, 0)
                })
                setOnClickListener { DashboardPrefs.update { it.copy(accent = a) }; renderCats(); renderBody(); invalidateTree(rootView) }
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        }
        body.addView(kit.group(swatches))
    }

    private fun opacityLabel(): String {
        val pct = (DashboardPrefs.current.glassOpacity * 100).toInt()
        return t("كثافة الزجاج: $pct٪ (أعلى = أوضح للقراءة)", "Glass density: $pct% (higher = easier to read)")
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
        body.addView(kit.sectionLabel(t("مكان الشريط الجانبي", "Dock position")))
        val dock = kit.segmented(
            listOf(t("تلقائي", "Auto"), t("شمال (جنب السواق)", "Left (driver)"), t("يمين", "Right")),
            { DashboardPrefs.current.dockSide.ordinal },
        ) { i -> DashboardPrefs.update { it.copy(dockSide = DockSide.values()[i]) } }
        body.addView(kit.group(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
            addView(dock)
            addView(kit.secondary(t("الخريطة بتفضل جنب الشريط، أقرب حاجة لإيدك.", "The map always sits next to the dock, closest to your hand.")).apply {
                setPadding(kit.dp(4f), kit.dp(10f), 0, 0)
            })
        }))
        body.addView(kit.sectionLabel(t("حجم الكلام والأيقونات", "Text & icon size")))
        val sizes = listOf(0.9f, 1.0f, 1.15f)
        body.addView(kit.group(LinearLayout(context).apply {
            setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
            addView(kit.segmented(listOf(t("صغير", "Small"), t("عادي", "Normal"), t("كبير", "Large")),
                { sizes.indexOfFirst { kotlin.math.abs(it - DashboardPrefs.current.textScale) < 0.03f }.coerceAtLeast(1) },
            ) { i -> DashboardPrefs.update { it.copy(textScale = sizes[i]) } }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }))
    }

    // ------------------------------------------------------------------ Media & YouTube

    private fun media() {
        body.addView(kit.sectionLabel(t("يوتيوب والفيديو", "YouTube & video")))
        body.addView(kit.group(
            kit.toggleRow(
                t("إلغاء حماية وتشغيل يوتيوب أثناء القيادة", "Bypass YouTube playback & driving lock"),
                t("يشغّل الفيديو والصوت وإنت ماشي، ومايوقفش يوتيوب لما الصفحة تختفي. للراكب أو للاستماع بس — عينك على الطريق.",
                    "Plays video and audio while moving and stops YouTube pausing in the background. For passengers or listening only: eyes on the road."),
                { DashboardPrefs.current.youtubeUnlock },
            ) { v -> DashboardPrefs.update { it.copy(youtubeUnlock = v) } },
        ))
        body.addView(kit.sectionLabel(t("كارت الميديا في الرئيسية", "Home media card")))
        body.addView(kit.group(
            LinearLayout(context).apply {
                setPadding(kit.dp(14f), kit.dp(14f), kit.dp(14f), kit.dp(14f))
                addView(kit.segmented(listOf(t("ميديا الموبايل", "Phone media"), t("راديو الإنترنت", "Internet radio")),
                    { if (DashboardPrefs.current.mediaSourceRadio) 1 else 0 },
                ) { i -> DashboardPrefs.update { it.copy(mediaSourceRadio = i == 1) } }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            },
        ))
    }

    // ------------------------------------------------------------------ Radar & speed

    private fun radar() {
        val p = DashboardPrefs.current
        body.addView(kit.sectionLabel(t("تنبيهات الرادار", "Speed camera alerts")))
        body.addView(kit.group(
            kit.toggleRow(t("تنبيه الرادارات اللي قدامك", "Alert for cameras ahead"),
                t("من خرايط OpenStreetMap المجانية، وبس الرادارات اللي في اتجاهك.", "From free OpenStreetMap data, only cameras in your direction."),
                { DashboardPrefs.current.radarEnabled }) { v -> DashboardPrefs.update { it.copy(radarEnabled = v) } },
            LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(kit.dp(16f), kit.dp(10f), kit.dp(16f), kit.dp(14f))
                addView(kit.text(t("نبّهني قبلها بـ", "Warn me at"), 16f, bold = true).apply { setPadding(0, 0, 0, kit.dp(8f)) })
                val leads = listOf(300, 500, 800)
                addView(kit.segmented(leads.map { "$it ${t("م", "m")}" }, { leads.indexOf(DashboardPrefs.current.radarLeadMeters).coerceAtLeast(1) }) { i ->
                    DashboardPrefs.update { it.copy(radarLeadMeters = leads[i]) }
                })
            },
            kit.toggleRow(t("تنبيه صوتي بالكلام", "Spoken warning"), t("«تحذير: رادار ثابت بعد 400 متر»", "\"Speed camera in 400 meters\""),
                { DashboardPrefs.current.radarVoice }) { v -> DashboardPrefs.update { it.copy(radarVoice = v) } },
            kit.toggleRow(t("نغمة التنبيه", "Alert chime"), null, { DashboardPrefs.current.radarChime }) { v ->
                DashboardPrefs.update { it.copy(radarChime = v) }
            },
            kit.toggleRow(t("نغمة لما أعدّي السرعة", "Chime when over the limit"), null, { DashboardPrefs.current.overspeedChime }) { v ->
                DashboardPrefs.update { it.copy(overspeedChime = v) }
            },
        ))

        body.addView(kit.sectionLabel(t("حد السرعة", "Speed limit")))
        val limitTv = kit.text("${p.fallbackLimitKmh}", 20f, bold = true).apply { gravity = Gravity.CENTER; minWidth = kit.dp(56f) }
        val stepper = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            addView(kit.iconButton(R.drawable.ic_pd_remove, 40f) {
                DashboardPrefs.update { it.copy(fallbackLimitKmh = (it.fallbackLimitKmh - 10).coerceAtLeast(30)) }
                limitTv.text = "${DashboardPrefs.current.fallbackLimitKmh}"
            })
            addView(limitTv)
            addView(kit.iconButton(R.drawable.ic_pd_add, 40f) {
                DashboardPrefs.update { it.copy(fallbackLimitKmh = (it.fallbackLimitKmh + 10).coerceAtMost(140)) }
                limitTv.text = "${DashboardPrefs.current.fallbackLimitKmh}"
            })
        }
        body.addView(kit.group(
            kit.settingRow(t("الحد الافتراضي", "Default limit"), t("لما الطريق مالوش حد سرعة في الخريطة (كم/س)", "Used when the road has no limit on the map (km/h)"), stepper),
        ))

        body.addView(kit.sectionLabel(t("الرحلة ونقاط الرادار", "Trip & radar points")))
        val saved = RoadSafetyEngine.userPoints().size
        body.addView(kit.group(
            kit.settingRow(t("عدّاد الرحلة", "Trip meter"), null, kit.pill(t("تصفير الرحلة", "Reset trip")) {
                RoadSafetyEngine.resetTrip(); onBanner(t("اتصفّر عدّاد الرحلة", "Trip reset"))
            }),
            kit.settingRow(t("رادار مش على الخريطة؟", "Camera missing from the map?"),
                t("احفظ مكانك الحالي كرادار. محفوظ: $saved", "Save where you are as a camera. Saved: $saved"),
                kit.pill(t("رادار هنا", "Camera here"), filled = true) {
                    onBanner(if (RoadSafetyEngine.markRadarHere()) t("اتحفظ الرادار هنا", "Camera saved here") else t("مستني إشارة GPS", "Waiting for GPS"))
                    renderBody()
                }),
        ))
    }

    // ------------------------------------------------------------------ Connection & diagnostics

    private fun link() {
        val snap = app.connectionState.snapshot.value
        val perf = app.logger.perf.value
        val linked = snap.carScreenLinked || snap.phase == ConnectionPhase.CONNECTED
        body.addView(kit.sectionLabel(t("الحالة دلوقتي", "Live status")))
        body.addView(kit.group(
            statusRow(t("شاشة العربية (USB)", "Car screen (USB)"), if (linked) t("متصلة", "Linked") else t("مش متصلة", "Not linked"), linked,
                snap.connectedCarName.ifBlank { "${snap.carWidth}×${snap.carHeight}" }),
            statusRow("Android Auto", if (snap.aaServerReachable) t("شغّال", "Running") else t("مش شغّال", "Not running"), snap.aaServerReachable,
                if (snap.displayMode == DisplayMode.ANDROID_AUTO) t("معروض دلوقتي", "On screen now") else null),
            statusRow(t("الصورة", "Video"), "${perf.carEncodeFps} fps · ${perf.txKbps} kbps", perf.carEncodeFps > 0, null),
        ))
        val logBox = kit.text("", 12f, Color.parseColor(Tokens.TEXT_2), lines = 400).apply {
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
            })
            addView(View(context), LayoutParams(kit.dp(10f), 1))
            addView(kit.pill(t("افتح Android Auto", "Open Android Auto"), filled = true) { onSwitchMode(DisplayMode.ANDROID_AUTO) })
        }
        body.addView(kit.group(actions, logBox))
    }

    private fun statusRow(title: String, value: String, ok: Boolean, sub: String?): LinearLayout {
        val pillView = TextView(context).apply {
            text = value
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
            textDirection = View.TEXT_DIRECTION_LOCALE
            setPadding(kit.dp(12f), kit.dp(4f), kit.dp(12f), kit.dp(4f))
            background = kit.rounded(Color.parseColor(if (ok) "#3330D158" else "#33FF9F0A"), 12f, Color.parseColor(if (ok) Tokens.OK else Tokens.WARN))
        }
        return kit.settingRow(title, sub, pillView)
    }
}
