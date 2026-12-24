package dev.openboxauto.car

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import dev.openboxauto.CardSettings
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioDirectory
import dev.openboxauto.radio.RadioPrefs
import dev.openboxauto.radio.Station

/**
 * La pagina della radio via internet: a sinistra (in alto dove e' stretto) quella che suona coi comandi, accanto l'elenco:
 * preferiti, tutte le stazioni del paese, ricerca. Il paese si cambia da qui o dalle impostazioni ([RadioPrefs]).
 * Uscendo la radio continua. Una per riquadro, e sul telefono [PhoneRadioActivity].
 */
open class CarRadioActivity : Activity() {

    private enum class Tab { FAVORITES, ALL, SEARCH }

    protected open val phone get() = false
    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var root: FrameLayout
    private val art by lazy { StationArt(this) }
    private val name by lazy { TextView(this).apply { RadioUi.line(this, 19f, Color.WHITE, true); maxLines = 2 } }
    private val song by lazy { TextView(this).apply { RadioUi.line(this, 15f, 0xFFC8D0DA.toInt()); maxLines = 2 } }
    private val play by lazy { RadioUi.button(this, R.drawable.ic_radio_play, R.string.radio_play, true) { Radio.toggle() } }
    private val chips = HashMap<Tab, TextView>()
    private lateinit var country: TextView
    private lateinit var field: EditText
    private lateinit var list: ListView
    private lateinit var note: TextView

    private var tab: Tab? = null
    private var shown: List<Station> = emptyList()
    private var total = 0
    /** La richiesta in corso: una risposta arrivata tardi non copre quella dopo. */
    private var asked = 0
    private var countryShown = ""
    private var wide: Boolean? = null
    private val changed: () -> Unit = { refresh() }
    private val typed = Runnable { load() }

    private val swipe by lazy {
        PaneSwipe((CarDashboardActivity.SWIPE_DP * density), onLeft = { close("scorrimento") }, onRight = { close("scorrimento") })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this).apply {
            setBackgroundColor(0xFF0B0E12.toInt())
            isFocusableInTouchMode = true // la tastiera non si apre da sola
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob -> if (r - l != or_ - ol || b - t != ob - ot) post { build() } }
        }
        setContentView(root)
        if (!phone) CarTheme.applyNight(root)
        tab = if (RadioPrefs.favorites(this).isEmpty()) Tab.ALL else Tab.FAVORITES
    }

    override fun onStart() {
        super.onStart()
        Radio.addListener(changed)
        if (wide != null) { refresh(); load() }
    }

    override fun onStop() {
        Radio.removeListener(changed)
        super.onStop()
    }

    // ---- costruzione ----

    private fun build() {
        if (root.width == 0) return
        val w = root.width / density
        val now = w >= WIDE_DP && w > root.height / density
        if (now == wide) return
        wide = now
        val text = if (::field.isInitialized) field.text.toString() else ""
        for (v in listOf(art, name, song, play)) (v.parent as? ViewGroup)?.removeView(v)
        root.removeAllViews()
        root.addView(LinearLayout(this).apply {
            orientation = if (now) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), 0)
            if (now) addView(playerTall(), LinearLayout.LayoutParams(dp((w * 0.32f).toInt().coerceIn(190, 300)), MATCH).apply { marginEnd = dp(14); bottomMargin = dp(10) })
            else addView(playerFlat(), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
            addView(stations(text), if (now) LinearLayout.LayoutParams(0, MATCH, 1f) else LinearLayout.LayoutParams(MATCH, 0, 1f))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        refresh()
        load()
    }

    private fun panel() = LinearLayout(this).apply {
        background = GradientDrawable().apply { setColor(0xFF161B22.toInt()); cornerRadius = dp(18).toFloat() }
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    /** [side] in dp: larghi uguale quanto lo spazio (0) o quadrati di quella misura. */
    private fun controls(side: Int = 0) = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        fun add(v: View) = addView(v, (if (side == 0) LinearLayout.LayoutParams(0, dp(48), 1f) else LinearLayout.LayoutParams(dp(side), dp(side)))
            .apply { marginStart = dp(3); marginEnd = dp(3) })
        add(RadioUi.button(context, R.drawable.ic_radio_previous, R.string.radio_previous) { Radio.step(-1) })
        add(play)
        add(RadioUi.button(context, R.drawable.ic_radio_next, R.string.radio_next) { Radio.step(1) })
    }

    private fun playerTall() = panel().apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        val side = minOf((root.height / density - 190).toInt(), 150).coerceAtLeast(56)
        name.gravity = Gravity.CENTER
        song.gravity = Gravity.CENTER
        addView(art, LinearLayout.LayoutParams(dp(side), dp(side)))
        addView(name, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })
        addView(song, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2) })
        addView(controls(), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
    }

    private fun playerFlat() = panel().apply {
        orientation = LinearLayout.VERTICAL
        name.gravity = Gravity.START
        song.gravity = Gravity.START
        // Mezzo schermo dell'auto e' basso: tutto su una riga, il resto serve all'elenco.
        val low = root.height / density < 500
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(art, LinearLayout.LayoutParams(dp(52), dp(52)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(name)
                addView(song)
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (low) addView(controls(44))
        })
        if (!low) addView(controls(), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
    }

    private fun stations(text: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun chip(label: String, onClick: () -> Unit) = TextView(context).apply {
            RadioUi.line(this, 15f, Color.WHITE)
            this.text = label
            gravity = Gravity.CENTER
            minWidth = dp(48)
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { onClick() }
        }
        for ((t, label) in listOf(Tab.FAVORITES to R.string.radio_favorites, Tab.ALL to R.string.radio_all, Tab.SEARCH to R.string.radio_search)) {
            val c = chip(getString(label)) { choose(t) }
            chips[t] = c
            row.addView(c, LinearLayout.LayoutParams(WRAP, dp(42)).apply { marginEnd = dp(6) })
        }
        country = chip("") { CardSettings.chooseRadioCountry(this@CarRadioActivity) { load() } }
        country.background = chipShape(0xFF1C222B.toInt())
        row.addView(country, LinearLayout.LayoutParams(WRAP, dp(42)))
        // Nei riquadri stretti la fila non ci sta tutta: scorre.
        addView(android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) })
        field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setSingleLine()
            setText(text)
            textSize = 17f
            setTextColor(Color.WHITE)
            setHintTextColor(RadioUi.MUTED)
            background = GradientDrawable().apply { setColor(0xFF1C222B.toInt()); cornerRadius = dp(14).toFloat() }
            setPadding(dp(14), 0, dp(14), 0)
            setOnEditorActionListener { v, _, _ -> hideKeyboard(v); load(); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) { handler.removeCallbacks(typed); handler.postDelayed(typed, 350) }
            })
        }
        addView(field, LinearLayout.LayoutParams(MATCH, dp(48)).apply { bottomMargin = dp(6) })
        note = TextView(context).apply {
            textSize = 16f
            setTextColor(RadioUi.MUTED)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        addView(note, LinearLayout.LayoutParams(MATCH, WRAP))
        list = ListView(context).apply {
            divider = ColorDrawable(0x14FFFFFF)
            dividerHeight = maxOf(1, dp(1))
            clipToPadding = false
            setPadding(0, 0, 0, dp(10))
            adapter = this@CarRadioActivity.adapter
            setOnItemClickListener { _, _, i, _ -> shown.getOrNull(i)?.let { hideKeyboard(this); Radio.play(it, shown) } }
        }
        addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    private fun chipShape(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(21).toFloat() }

    // ---- contenuto ----

    private fun choose(t: Tab) {
        tab = t
        shown = emptyList()
        load()
        if (t == Tab.SEARCH) {
            field.requestFocus()
            getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
        } else hideKeyboard(field)
    }

    private fun hideKeyboard(v: View) {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
        root.requestFocus()
    }

    private fun load() {
        if (wide == null) return
        for ((t, c) in chips) {
            c.background = chipShape(if (t == tab) RadioCard.ACCENT else 0xFF262E39.toInt())
            c.setTextColor(if (t == tab) 0xFF1A1016.toInt() else Color.WHITE)
        }
        val code = RadioPrefs.country(this)
        countryShown = code
        country.text = RadioPrefs.countryName(code)
        field.visibility = if (tab == Tab.SEARCH) View.VISIBLE else View.GONE
        val n = ++asked
        fun answer(l: List<Station>?, empty: Int) {
            if (n != asked || isDestroyed) return
            show(l.orEmpty(), if (l == null) R.string.radio_no_list else if (l.isEmpty()) empty else null)
        }
        when (tab) {
            Tab.FAVORITES, null -> answer(RadioPrefs.favorites(this), R.string.radio_no_favorites)
            else -> {
                val text = if (tab == Tab.SEARCH) field.text.toString().trim() else ""
                if (shown.isEmpty()) show(emptyList(), R.string.radio_loading)
                if (tab == Tab.ALL || total == 0 || text.isEmpty()) RadioDirectory.all(this, code) { l ->
                    if (n == asked) { total = l?.size ?: 0; field.hint = getString(R.string.radio_search_hint, total) }
                    if (text.isEmpty()) answer(l, R.string.radio_none)
                }
                if (text.isNotEmpty()) RadioDirectory.search(this, code, text) { answer(it, R.string.radio_none) }
            }
        }
    }

    private fun show(l: List<Station>, message: Int?) {
        val top = l.firstOrNull()?.id != shown.firstOrNull()?.id
        shown = l
        note.visibility = if (message == null) View.GONE else View.VISIBLE
        message?.let { note.setText(it) }
        note.setOnClickListener(if (message == R.string.radio_no_list) View.OnClickListener { load() } else null)
        note.isClickable = message == R.string.radio_no_list
        list.visibility = if (message == null) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        if (top) list.setSelection(0)
    }

    /** La radio, i preferiti o il paese sono cambiati. */
    private fun refresh() {
        if (wide == null) return
        val s = Radio.station ?: RadioPrefs.last(this)
        art.set(s)
        name.text = s?.name ?: getString(R.string.radio_name)
        song.text = if (s == null) getString(R.string.radio_pick) else RadioUi.status(this)
        song.setTextColor(if (Radio.state == Radio.State.FAILED) FuelView.AMBER else 0xFFC8D0DA.toInt())
        RadioUi.playing(play)
        if (tab == Tab.FAVORITES || countryShown != RadioPrefs.country(this)) load() else adapter.notifyDataSetChanged()
    }

    private inner class Row {
        val art = StationArt(this@CarRadioActivity)
        val name = TextView(this@CarRadioActivity).apply { RadioUi.line(this, 17f, Color.WHITE) }
        val sub = TextView(this@CarRadioActivity).apply { RadioUi.line(this, 13f, RadioUi.MUTED) }
        val star = ImageView(this@CarRadioActivity).apply { scaleType = ImageView.ScaleType.CENTER; contentDescription = getString(R.string.radio_star) }
        val view = LinearLayout(this@CarRadioActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(62)
            // Senza, la stella si prenderebbe il tocco su tutta la riga.
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            addView(art, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(4) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(name)
                addView(sub)
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
            addView(star, LinearLayout.LayoutParams(dp(60), dp(60)))
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
            val row = old?.tag as? Row ?: Row().also { it.view.tag = it }
            val s = shown[i]
            val now = Radio.station?.id == s.id && Radio.state != Radio.State.OFF
            row.art.set(s)
            row.name.text = s.name
            row.name.setTextColor(if (now) RadioCard.ACCENT else Color.WHITE)
            row.name.typeface = if (now) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            // Fuori dal paese scelto si dice da dove viene.
            val from = s.country.takeIf { it.isNotEmpty() && it != countryShown }?.let { RadioPrefs.countryName(it) }
            row.sub.text = if (now) RadioUi.status(this@CarRadioActivity) else listOfNotNull(from, s.place.ifEmpty { null }, s.quality.ifEmpty { null }).joinToString(" · ")
            val fav = RadioPrefs.isFavorite(this@CarRadioActivity, s)
            row.star.setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_border)
            row.star.setColorFilter(if (fav) RadioCard.ACCENT else RadioUi.MUTED)
            row.star.setOnClickListener { RadioPrefs.toggleFavorite(this@CarRadioActivity, s) }
            return row.view
        }
    }

    // ---- uscita, come le altre schermate a tutto riquadro ----

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!phone) swipe.onTouch(ev)
        return super.dispatchTouchEvent(ev)
    }

    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() = close("Indietro")

    private fun close(why: String) {
        Diag.log("Pagina Radio: chiudo ($why)")
        if (!phone && isTaskRoot) {
            val service = ServiceBridge.service
            val displayId = CarPaneState.displayIdOf(this)
            if (service != null && displayId > 0) {
                val comp = CarDashboardActivity.component(if (this is CarRadioActivity2) 1 else 0)
                Thread { runCatching { service.launch(displayId, comp) }.onFailure { Diag.error("ritorno ai widget", it) } }.start()
            }
        }
        finish()
    }

    companion object {
        /** Da questa larghezza i comandi stanno accanto all'elenco. */
        private const val WIDE_DP = 520
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

        /** Come sta nei preferiti e fra le app recenti, qualunque sia il riquadro ([CarMirrorActivity.forPane]). */
        const val COMPONENT = "dev.openboxauto/dev.openboxauto.car.CarRadioActivity"
    }
}

/** Nel secondo riquadro: task e affinita' del secondo cruscotto. */
class CarRadioActivity2 : CarRadioActivity()

/** Sul telefono: dalla dashboard e dalla notifica. */
class PhoneRadioActivity : CarRadioActivity() {
    override val phone get() = true
}
