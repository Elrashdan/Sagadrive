package dev.drivebridge.app.video

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import dev.drivebridge.app.MainActivity
import dev.drivebridge.app.R
import dev.drivebridge.app.contacts.CarContact
import dev.drivebridge.app.contacts.CarContacts
import dev.drivebridge.app.dashboard.Tokens
import dev.drivebridge.app.video.keyboard.DashboardKeyboardController
import dev.drivebridge.app.video.keyboard.KeyboardActionKind
import dev.drivebridge.app.video.keyboard.KeyboardInputMode

/** Phone: the contacts list with search on one side, a dial pad with a big call button on the other. */
@SuppressLint("ViewConstructor")
class PhonePanel(
    private val kit: CarKit,
    private val isAr: Boolean,
    keyboard: DashboardKeyboardController,
    private val onBanner: (String) -> Unit,
) : LinearLayout(kit.context) {
    private var all: List<CarContact> = emptyList()
    private var shown: List<CarContact> = emptyList()
    private var number = ""
    private var loadedAt = 0L

    private val search: EditText
    private val list = ListView(context)
    private val empty = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER }
    private val emptyText = kit.text("", 18f, Color.parseColor(Tokens.TEXT_2), lines = 4).apply { gravity = Gravity.CENTER }
    private val allow = kit.pill(t("السماح من الهاتف", "Allow on the phone"), filled = true) { askOnPhone() }
    private val numberView = kit.text("", 30f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        textDirection = View.TEXT_DIRECTION_LTR
        ellipsize = TextUtils.TruncateAt.START
    }

    private fun t(ar: String, en: String) = if (isAr) ar else en
    private lateinit var numberRow: LinearLayout
    private val simRow = LinearLayout(kit.context).apply { gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
    private val closeSims = Runnable { showSims(false) }
    private var askedSims = false

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView as? ContactRow ?: ContactRow()
            row.bind(shown[position])
            return row
        }
    }

    private inner class ContactRow : LinearLayout(kit.context) {
        private val badge = kit.text("", 20f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }
        private val name = kit.text("", 19f, Color.WHITE, bold = true).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        private val num = kit.text("", 16f, Color.parseColor(Tokens.TEXT_2)).apply { textAlignment = View.TEXT_ALIGNMENT_VIEW_START }
        private val star = ImageView(context).apply { setImageResource(R.drawable.ic_pd_star_filled); setColorFilter(Color.parseColor(Tokens.WARN)) }
        private val call = kit.iconButton(R.drawable.ic_pd_phone, 48f, Color.WHITE, Color.parseColor("#16803C")) { }

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(4f), kit.dp(6f), kit.dp(4f), kit.dp(6f))
            addView(badge, LayoutParams(kit.dp(46f), kit.dp(46f)).apply { marginEnd = kit.dp(12f) })
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(name)
                addView(num)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(star, LayoutParams(kit.dp(18f), kit.dp(18f)).apply { marginEnd = kit.dp(10f) })
            addView(call)
        }

        fun bind(c: CarContact) {
            badge.text = c.name.firstOrNull { it.isLetterOrDigit() }?.toString()?.uppercase() ?: "#"
            badge.background = kit.rounded(COLORS[Math.floorMod(c.name.hashCode(), COLORS.size)], 23f)
            name.text = c.name
            num.text = "⁦${c.number}⁩ · ${c.label}"
            star.visibility = if (c.starred) View.VISIBLE else View.GONE
            call.contentDescription = t("اتصال بـ ${c.name}", "Call ${c.name}")
            call.setOnClickListener { dial(c.number, c.name) }
            setOnClickListener { setNumber(c.number) }
        }
    }

    init {
        orientation = HORIZONTAL

        // ---- Contacts
        val left = LinearLayout(context).apply {
            orientation = VERTICAL
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(kit.dp(12f), kit.dp(12f), kit.dp(12f), 0)
        }
        search = EditText(context).apply {
            typeface = CarType.regular(context)
            hint = t("ابحث بالاسم أو الرقم", "Search name or number")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor(Tokens.TEXT_2))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            showSoftInputOnFocus = false
            background = kit.searchBg(this, 23f)
            setPadding(kit.dp(16f), 0, kit.dp(16f), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) = applyFilter()
            })
        }
        keyboard.attachEditText(search, KeyboardInputMode.SEARCH, KeyboardActionKind.SEARCH, search.hint.toString()) { keyboard.hide() }
        left.addView(kit.withMic(search, t("بحث صوتي", "Voice search"), 36f) { keyboard.dictateInto(search) }, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(46f)))
        list.adapter = adapter
        list.divider = null
        list.isVerticalScrollBarEnabled = false
        list.selector = android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
        empty.addView(emptyText)
        empty.addView(allow, LayoutParams(LayoutParams.WRAP_CONTENT, kit.dp(48f)).apply { topMargin = kit.dp(14f) })
        left.addView(FrameLayout(context).apply {
            addView(list, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(empty, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = kit.dp(8f) })
        addView(left, LayoutParams(0, LayoutParams.MATCH_PARENT, 1.25f).apply { marginEnd = kit.dp(10f) })

        // ---- Dial pad (a phone keypad is left-to-right in every language)
        val pad = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = kit.glassBg(this, 28f, soft = true)
            setPadding(kit.dp(12f), kit.dp(10f), kit.dp(12f), kit.dp(12f))
        }
        pad.addView(simRow, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(56f)))
        pad.addView(LinearLayout(context).apply {
            numberRow = this
            gravity = Gravity.CENTER_VERTICAL
            addView(numberView, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(kit.iconButton(R.drawable.ic_pd_backspace, 48f, Color.WHITE, Color.TRANSPARENT) { setNumber(number.dropLast(1)) }.apply {
                contentDescription = t("حذف رقم", "Delete digit")
                setOnLongClickListener { setNumber(""); true }
            })
        }, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(52f)))
        KEYS.forEach { row ->
            pad.addView(LinearLayout(context).apply {
                row.forEach { (digit, letters) ->
                    val small = if (letters.isEmpty()) null else kit.text(letters, 12f, Color.parseColor(Tokens.TEXT_2)).apply { gravity = Gravity.CENTER; includeFontPadding = false }
                    // While an alert bar takes the bottom of the screen the keys are shorter: the letters go, never cut in half.
                    addView(object : LinearLayout(context) {
                        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                            val h = MeasureSpec.getSize(heightMeasureSpec)
                            small?.let { val v = if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED && h < kit.dp(50f)) GONE else VISIBLE; if (it.visibility != v) it.visibility = v }
                            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                        }
                    }.apply {
                        orientation = VERTICAL
                        gravity = Gravity.CENTER
                        background = kit.rounded(Color.argb(38, 255, 255, 255), 18f)
                        contentDescription = digit
                        addView(kit.text(digit, 25f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER; includeFontPadding = false })
                        small?.let { addView(it) }
                        setOnClickListener { setNumber(number + digit) }
                        if (digit == "0") setOnLongClickListener { setNumber("$number+"); true }
                    }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(kit.dp(4f), kit.dp(3f), kit.dp(4f), kit.dp(3f)) })
                }
            }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        pad.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = kit.rounded(Color.parseColor("#16803C"), 27f) // white on it reads 5:1
            contentDescription = t("اتصال", "Call")
            addView(ImageView(context).apply { setImageResource(R.drawable.ic_pd_phone); setColorFilter(Color.WHITE) }, LayoutParams(kit.dp(26f), kit.dp(26f)).apply { marginEnd = kit.dp(10f) })
            addView(kit.text(t("اتصال", "Call"), 20f, Color.WHITE, bold = true))
            setOnClickListener { if (number.isBlank()) onBanner(t("اكتب رقمًا أو اختر جهة اتصال", "Type a number or pick a contact")) else dial(number, number) }
        }, LayoutParams(LayoutParams.MATCH_PARENT, kit.dp(54f)).apply { topMargin = kit.dp(6f) })
        addView(pad, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        applyFilter()
    }

    /** "Call Ahmed" by voice: the list opens already filtered; the driver presses the green button. */
    fun find(name: String) {
        refresh()
        search.setText(name)
    }

    /** Called when the screen opens. */
    fun refresh() {
        applyFilter()
        if (System.currentTimeMillis() - loadedAt < 60_000L || !CarContacts.canRead(context)) return
        loadedAt = System.currentTimeMillis()
        val app = context.applicationContext ?: context
        Thread {
            val loaded = runCatching { CarContacts.load(app) }.getOrDefault(emptyList())
            post { setContacts(loaded) }
        }.start()
    }

    fun setContacts(contacts: List<CarContact>) {
        all = contacts
        applyFilter()
    }

    private fun applyFilter() {
        shown = CarContacts.filter(all, search.text?.toString().orEmpty())
        adapter.notifyDataSetChanged()
        val allowed = CarContacts.canRead(context)
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        allow.visibility = if (allowed) View.GONE else View.VISIBLE
        emptyText.text = when {
            !allowed -> t("اسمح للتطبيق بقراءة جهات الاتصال وإجراء المكالمات لتظهر هنا", "Allow contacts and calls for this app to see them here")
            all.isEmpty() -> t("لا توجد جهات اتصال", "No contacts")
            else -> t("لا توجد نتائج", "No results")
        }
    }

    private fun setNumber(value: String) {
        number = value.filter { it.isDigit() || it in "+*#" }.take(20)
        numberView.text = number
    }

    private fun dial(to: String, name: String) {
        if (!CarContacts.canCall(context)) {
            onBanner(t("اسمح للتطبيق بإجراء المكالمات من الهاتف", "Allow this app to make calls on the phone"))
            askOnPhone()
            return
        }
        val sims = CarContacts.sims(context)
        val canRead = CarContacts.canReadSims(context)
        (context.applicationContext as? dev.drivebridge.app.DriveBridgeApp)?.logger?.i("Call", "dial: ${sims.size} SIMs ${sims.map { it.second }}, phone state + numbers allowed=$canRead (${CarContacts.simNote})")
        // Owner 2026-12-09: no SIM choice appeared. Without the phone-state permission the SIM list is empty: ask once.
        if (!canRead && !askedSims) {
            askedSims = true
            onBanner(t("للاختيار بين الشريحتين اسمح على الهاتف بأذونات المكالمات، ثم اتصل مرة أخرى", "To choose a SIM here, allow the call permissions on the phone, then call again"))
            askOnPhone()
            return
        }
        if (sims.size < 2) return place(to, name, null)
        // Two SIMs (owner 2026-12-09): pick one; the one last used for this number is the filled button.
        val last = CarContacts.lastSim(context, to)
        simRow.removeAllViews()
        sims.forEach { (h, label) ->
            simRow.addView(kit.pill(label, filled = h.id == last) { showSims(false); place(to, name, h) }.apply {
                contentDescription = t("اتصال بـ $name من $label", "Call $name with $label")
            }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = kit.dp(8f) })
        }
        showSims(true)
    }

    private fun showSims(show: Boolean) {
        removeCallbacks(closeSims)
        simRow.visibility = if (show) View.VISIBLE else View.GONE
        numberRow.visibility = if (show) View.GONE else View.VISIBLE
        if (show) postDelayed(closeSims, 10_000L)
    }

    private fun place(to: String, name: String, sim: android.telecom.PhoneAccountHandle?) {
        onBanner(if (CarContacts.call(context, to, sim)) t("جارٍ الاتصال بـ $name", "Calling $name") else t("تعذر الاتصال", "Couldn't place the call"))
    }

    private fun askOnPhone() {
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_ASK_PERMISSIONS, true))
        }.onFailure { onBanner(t("افتح التطبيق على الهاتف ثم الإعدادات ← المكالمات", "Open the app on the phone: Settings → Calls")) }
    }

    private companion object {
        val KEYS = listOf(
            listOf("1" to "", "2" to "ABC", "3" to "DEF"),
            listOf("4" to "GHI", "5" to "JKL", "6" to "MNO"),
            listOf("7" to "PQRS", "8" to "TUV", "9" to "WXYZ"),
            listOf("*" to "", "0" to "+", "#" to ""),
        )
        val COLORS = intArrayOf(0xFF2563EB.toInt(), 0xFF7C3AED.toInt(), 0xFFBE185D.toInt(), 0xFFB45309.toInt(), 0xFF0F766E.toInt(), 0xFF475569.toInt())
    }
}
