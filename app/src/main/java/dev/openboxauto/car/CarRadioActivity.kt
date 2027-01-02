package dev.openboxauto.car

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.CardSettings
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.radio.AddRules
import dev.openboxauto.radio.Genre
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioAdd
import dev.openboxauto.radio.RadioCast
import dev.openboxauto.radio.RadioCheck
import dev.openboxauto.radio.RadioDirectory
import dev.openboxauto.radio.RadioEq
import dev.openboxauto.radio.RadioGroups
import dev.openboxauto.radio.RadioHealth
import dev.openboxauto.radio.RadioHistory
import dev.openboxauto.radio.RadioPrefs
import dev.openboxauto.radio.RadioShift
import dev.openboxauto.radio.RadioShortcuts
import dev.openboxauto.radio.Station
import dev.openboxauto.radio.StationList

/**
 * La pagina della radio via internet: sotto, la barra di quella che suona e i tre posti (radio, ricerca, preferite); toccando la
 * barra si apre il lettore a tutta pagina con lo stile animato e l'equalizzatore. In «Radio» le popolari e una scheda per
 * categoria ([Genre]), e con piu' nazioni la fila per passare dall'una all'altra.
 * Uscendo la radio continua. Una per riquadro, e sul telefono [PhoneRadioActivity]. La stessa pagina e' in OpenRadioTuner.
 */
open class CarRadioActivity : Activity() {

    /** Una scheda: quelle fisse o una categoria. */
    private data class Tab(val label: Int, val genre: Genre? = null)

    protected open val phone get() = false
    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var root: FrameLayout
    /** Quella che suona, nella barra in basso. */
    private lateinit var bar: Playing
    /** La pagina grande del lettore, finche' e' aperta: col disegno dello stile. */
    private var full: Playing? = null
    private var fx: RadioFxView? = null
    /** Dove e' largo: lo stile in grande a destra delle stazioni, col nome sotto, e in piccolo nella barra. */
    private var hero: Playing? = null
    private var heroFx: RadioFxView? = null
    private var smallFx: RadioFxView? = null
    /** Larghezza del riquadro di destra in dp, 0 se non c'e'. */
    private var side = 0
    /** Con «Pausa e torna indietro» acceso ci sono due tasti in piu': cambiandolo si rifa' la pagina. */
    private var shifts = false
    /** Lo stile di adesso: cambiandolo si rifa' la pagina. */
    private var style = RadioStyle.all.first()
    /** Il colore dei comandi, dallo stile o a scelta ([Skin]). */
    private var accent = 0
    /** Il tema con cui e' fatta la pagina. */
    private var bright = false
    /** Radio, ricerca, preferite: in basso, o a sinistra dove e' largo. */
    private val places = LinkedHashMap<Tab, TextView>()
    private val chips = LinkedHashMap<Tab, TextView>()
    private lateinit var tabs: LinearLayout
    /** I gruppi delle preferite, sopra di loro; [group] quello scelto, null = tutte. */
    private lateinit var groupRow: HorizontalScrollView
    private lateinit var groupTabs: LinearLayout
    private var group: String? = null
    private lateinit var country: TextView
    /** Impostazioni e categorie, e sopra, con piu' di una nazione, le nazioni. */
    private lateinit var genreRow: LinearLayout
    private lateinit var nationRow: LinearLayout
    private lateinit var nations: LinearLayout
    private val flags = LinkedHashMap<String, TextView>()
    private lateinit var field: EditText
    private lateinit var list: SortGrid
    /** Popolari e categorie a schede, il resto a righe. */
    private var cards: Boolean? = null
    private var columns = 1
    private var column = 0
    private lateinit var note: TextView

    private var tab = POPULAR
    /** L'ultima scheda guardata in «Radio». */
    private var home = POPULAR
    /** L'elenco del paese [countryShown], gia' diviso; null finche' non arriva. */
    private var lists: StationList? = null
    private var shown: List<Station> = emptyList()
    /** La richiesta in corso: una risposta arrivata tardi non copre quella dopo. */
    private var asked = 0
    /** I canali della stessa emittente di [familyOf], quella nel lettore; vuoto se e' sola o l'elenco non c'e' ancora. */
    private var family: List<Station> = emptyList()
    private var familyOf: String? = null
    private var mine: List<Station> = emptyList()
    private var countryShown = ""
    private var wide: Boolean? = null
    private var onTabs = false
    private val changed: () -> Unit = { refresh() }
    private val typed = Runnable { load() }

    private val swipe by lazy {
        PaneSwipe((CarDashboardActivity.SWIPE_DP * density), onLeft = { close("scorrimento") }, onRight = { close("scorrimento") })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Skin.look(this)
        bright = Skin.light
        root = FrameLayout(this).apply {
            setBackgroundColor(Skin.page)
            isFocusableInTouchMode = true // la tastiera non si apre da sola
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob -> if (r - l != or_ - ol || b - t != ob - ot) post { build() } }
        }
        setContentView(if (phone) dev.openboxauto.PhoneUi.betweenBars(root) else root)
        if (phone) Skin.bars(this) else CarTheme.applyNight(root)
        tab = if (RadioPrefs.favorites(this).isEmpty()) POPULAR else FAVORITES
        if (savedInstanceState == null) asked(intent)
    }

    /** Con lo schermo diviso di Android Auto la pagina sta nella parte che si vede ([CarPaneState.hiddenSides]). */
    private val fitVisible: () -> Unit = {
        if (!phone) CarPaneState.hidden(CarPaneState.displayIdOf(this)).let { (l, r) ->
            if (root.paddingLeft != l || root.paddingRight != r) { root.setPadding(l, 0, r, 0); build() }
        }
    }

    /** Col tema «come il telefono», al tramonto si rifa'. */
    override fun onConfigurationChanged(now: android.content.res.Configuration) {
        super.onConfigurationChanged(now)
        if (Skin.wantsLight(this) != bright) recreate()
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); asked(intent) }

    /** Una radio messa nella Home, o un indirizzo condiviso da un'altra app. */
    private fun asked(i: Intent?) {
        when (i?.action) {
            RadioShortcuts.ACTION -> RadioShortcuts.station(i)?.let { Radio.play(it, RadioPrefs.favorites(this)) }
            Intent.ACTION_SEND -> AddRules.shared(i.getStringExtra(Intent.EXTRA_TEXT).orEmpty())?.let { (url, name) -> SettingsUi.add(this, url, name.ifEmpty { i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty() }) }
        }
    }

    override fun onRequestPermissionsResult(code: Int, asked: Array<out String>, given: IntArray) {
        super.onRequestPermissionsResult(code, asked, given)
        SettingsUi.allowed(this, code, given.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    override fun onStart() {
        super.onStart()
        Radio.addListener(changed)
        CarPaneState.addListener(fitVisible)
        fitVisible()
        if (wide != null) { lists = null; refresh(); load() } // dalla cache, o di nuovo se e' vecchio
    }

    override fun onStop() {
        Radio.removeListener(changed)
        CarPaneState.removeListener(fitVisible)
        super.onStop()
    }

    // ---- costruzione ----

    private fun build() {
        if (root.width == 0) return
        val w = (root.width - root.paddingLeft - root.paddingRight) / density
        val now = w >= WIDE_DP && w > root.height / density
        val right = if (now && w >= HERO_DP) (w * 0.38f).toInt().coerceIn(280, 640) else 0
        val free = w - right - if (now) RAIL_DP + 24 else 24
        val fit = maxOf(2, (free / if (large) 150 else 116).toInt())
        if (now == wide && fit == columns && right == side) return
        wide = now
        side = right
        columns = fit
        column = dp((free / fit).toInt())
        cards = null
        style = RadioStyle.tuner(this)
        accent = Skin.accent(this)
        shifts = RadioShift.enabled(this)
        val open = full != null
        full = null
        fx = null
        hero = null
        heroFx = null
        smallFx = null
        val text = if (::field.isInitialized) field.text.toString() else ""
        root.removeAllViews()
        bar = Playing(false)
        val pages = places(now)
        val middle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(if (right == 0) stations(text) else LinearLayout(context).apply {
                addView(stations(text), LinearLayout.LayoutParams(0, MATCH, 1f))
                addView(heroPanel(), LinearLayout.LayoutParams(dp(right), MATCH).apply { setMargins(0, dp(8), dp(8), dp(4)) })
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(miniPlayer(now), LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(8), dp(4), dp(8), dp(if (now) 8 else 2)) })
        }
        root.addView(LinearLayout(this).apply {
            orientation = if (now) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (now) addView(pages, LinearLayout.LayoutParams(dp(RAIL_DP), MATCH))
            addView(middle, if (now) LinearLayout.LayoutParams(0, MATCH, 1f) else LinearLayout.LayoutParams(MATCH, 0, 1f))
            if (!now) addView(pages, LinearLayout.LayoutParams(MATCH, dp(if (large) 76 else 58)))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        if (open) openPlayer(false)
        refresh()
        load()
    }

    /** I tre posti dell'app. */
    private fun places(side: Boolean) = LinearLayout(this).apply {
        orientation = if (side) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        places.clear()
        for ((t, icon, label) in listOf(Triple(HOME, R.drawable.ic_radio, R.string.radio_name), Triple(SEARCH, R.drawable.ic_search, R.string.radio_search), Triple(FAVORITES, R.drawable.ic_star, R.string.radio_favorites))) {
            val v = TextView(context).apply {
                RadioUi.line(this, if (large) 14f else 12f, Skin.text)
                setText(label)
                gravity = Gravity.CENTER
                compoundDrawablePadding = dp(2)
                setCompoundDrawablesWithIntrinsicBounds(null, context.getDrawable(icon)!!.mutate(), null, null)
                setPadding(0, dp(if (large) 14 else 8), 0, dp(if (large) 12 else 6))
                setOnClickListener { choose(if (t == HOME) home else t) }
            }
            places[t] = v
            addView(v, if (side) LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6); bottomMargin = dp(6) } else LinearLayout.LayoutParams(0, MATCH, 1f))
        }
    }

    /** Logo, nome, brano e comandi di quella che suona: nella barra o, [big], nella pagina grande. */
    private inner class Playing(private val big: Boolean) {
        val art = StationArt(this@CarRadioActivity)
        val name = TextView(this@CarRadioActivity).apply { RadioUi.line(this, if (big) 24f else 15f, Skin.text, true); if (big) maxLines = 2 }
        val song = TextView(this@CarRadioActivity).apply { RadioUi.line(this, if (big) 16f else 13f, Skin.song); if (big) { minLines = 2; maxLines = 2 } }
        val words = LinearLayout(this@CarRadioActivity).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(song) }
        val star = plain(R.drawable.ic_star_border, R.string.radio_star) { (Radio.station ?: RadioPrefs.last(this@CarRadioActivity))?.let { SettingsUi.star(this@CarRadioActivity, it) } }
        val previous = plain(R.drawable.ic_radio_previous, R.string.radio_previous) { Radio.step(-1) }
        val next = plain(R.drawable.ic_radio_next, R.string.radio_next) { Radio.step(1) }
        val play = RadioUi.button(this@CarRadioActivity, R.drawable.ic_radio_play, R.string.radio_play, true, accent) { Radio.toggle() }
            .apply { background = RippleDrawable(ColorStateList.valueOf(Skin.ripple), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }, null) }
        val rewind = plain(R.drawable.ic_radio_back30, R.string.radio_back30) { Radio.rewind() }
        val live = RadioUi.live(this@CarRadioActivity, getString(R.string.radio_live), 13f) { Radio.goLive() }
        /** Sotto il disegno grande, solo se l'emittente ha altri canali. */
        val cast = plain(R.drawable.ic_cast, R.string.radio_cast) { CastUi.choose(this@CarRadioActivity) }.apply { if (!phone) visibility = View.GONE } // in auto non serve
        val channels = soft("") { SettingsUi.channels(this@CarRadioActivity, family) }.apply { visibility = View.GONE }

        fun paint() {
            val s = Radio.station ?: RadioPrefs.last(this@CarRadioActivity)
            art.set(s)
            name.text = s?.name ?: getString(R.string.radio_name)
            song.text = if (s == null) getString(R.string.radio_pick) else RadioUi.status(this@CarRadioActivity)
            if (!big) song.visibility = if (song.text.isEmpty()) View.GONE else View.VISIBLE
            song.setTextColor(if (Radio.state == Radio.State.FAILED) Skin.warn else Skin.song)
            val fav = s != null && RadioPrefs.isFavorite(this@CarRadioActivity, s)
            star.visibility = if (s == null) View.INVISIBLE else View.VISIBLE
            star.setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_border)
            star.setColorFilter(if (fav) accent else Skin.text)
            RadioUi.playing(play)
            rewind.isEnabled = Radio.canRewind
            rewind.alpha = if (Radio.canRewind) 1f else 0.4f
            RadioUi.live(live, Radio.lag() > 0, accent)
            cast.setColorFilter(if (RadioCast.on) accent else Skin.text)
            channels.visibility = if (family.isEmpty()) View.GONE else View.VISIBLE
            channels.text = getString(R.string.radio_channels, family.size)
        }
    }

    /** Lo stile in grande accanto alle stazioni. Un tocco apre il lettore, il pulsante sceglie un altro stile. */
    private fun heroPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = RadioFace.back(context, style, Skin.light)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        contentDescription = getString(R.string.radio_name)
        setOnClickListener { openPlayer() }
        val p = Playing(true)
        val low = root.height / density < 420
        p.name.textSize = if (large) 24f else 19f
        p.song.textSize = if (large) 17f else 14f
        if (low) { p.name.maxLines = 1; p.song.minLines = 1; p.song.maxLines = 1 }
        val drawing = RadioFxView(context, style)
        addView(drawing, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { bottomMargin = dp(10) })
        addView(p.channels, LinearLayout.LayoutParams(MATCH, dp(if (large) 56 else if (low) 36 else 44)).apply { bottomMargin = dp(10) })
        addView(p.words, LinearLayout.LayoutParams(MATCH, WRAP))
        if (!low) addView(soft(style.label) { CardSettings.chooseRadioStyle(this@CarRadioActivity, true) { refresh() } },
            LinearLayout.LayoutParams(MATCH, dp(if (large) 56 else 44)).apply { topMargin = dp(10) })
        hero = p
        heroFx = drawing
    }

    /** Un pulsante di testo su fondo leggero. */
    private fun soft(text: String, on: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        RadioUi.line(this, if (large) 17f else 14f, if (on) accent else Skin.text)
        this.text = text
        gravity = Gravity.CENTER
        setPadding(dp(10), 0, dp(10), 0)
        background = RippleDrawable(ColorStateList.valueOf(Skin.ripple), chipShape(Skin.soft), null)
        setOnClickListener { onClick() }
    }

    /** Un'icona senza fondo. */
    private fun plain(icon: Int, label: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        setColorFilter(Skin.text)
        contentDescription = getString(label)
        scaleType = ImageView.ScaleType.CENTER
        background = RippleDrawable(ColorStateList.valueOf(Skin.ripple), null, null)
        setOnClickListener { onClick() }
    }

    private fun tint(part: Int, corner: Int) = GradientDrawable().apply {
        val back = if (Skin.light) Color.WHITE else style.back
        fun mix(s: Int) = ((back shr s and 0xFF) * (100 - part) + (accent shr s and 0xFF) * part) / 100 shl s
        setColor(0xFF000000.toInt() or mix(16) or mix(8) or mix(0))
        cornerRadius = dp(corner).toFloat()
    }

    /** In auto si tocca guidando: dove c'e' posto i comandi sono piu' grandi. */
    private val large get() = !phone && root.height / density >= LARGE_DP && (root.width - root.paddingLeft - root.paddingRight) / density >= 480

    /** L'icona di [v], larga [icon] dentro un tasto di [side]. */
    private fun sized(v: View, side: Int, icon: Int) {
        if (v !is ImageView) return
        v.scaleType = ImageView.ScaleType.FIT_CENTER
        dp((side - icon) / 2).let { v.setPadding(it, it, it, it) }
    }

    private fun miniPlayer(roomy: Boolean) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = tint(22, 12)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        contentDescription = getString(R.string.radio_name)
        setOnClickListener { openPlayer() }
        val side = if (large) 60 else 44
        fun add(v: View, more: Int = 0) { if (large) sized(v, side, 32); addView(v, LinearLayout.LayoutParams(dp(side + more), dp(side))) }
        if (large) { bar.name.textSize = 18f; bar.song.textSize = 15f }
        // Lo stile in piccolo, se al nome resta posto. Il classico e' gia' il logo.
        if (this@CarRadioActivity.side > 0 && style.id != "classic" && (root.width - root.paddingLeft - root.paddingRight) / density >= if (large) 960 else HERO_DP)
            addView(RadioFxView(context, style).also { smallFx = it }, LinearLayout.LayoutParams(dp(side * 8 / 5), dp(side)).apply { marginEnd = dp(8) })
        add(bar.art)
        addView(bar.words, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12); marginEnd = dp(4) })
        add(bar.star)
        if (roomy) { if (shifts) add(bar.rewind); add(bar.previous, 4) }
        add(bar.play)
        if (roomy) { add(bar.next, 4); if (shifts) addView(bar.live, LinearLayout.LayoutParams(dp(if (large) 104 else 86), dp(if (large) 48 else 34)).apply { marginStart = dp(4) }) }
    }

    /** Il lettore a tutta pagina, col disegno dello stile che si muove. Si chiude con la freccia, indietro o scorrendo giu'. */
    private fun openPlayer(slide: Boolean = true) {
        if (full != null) return
        hideKeyboard(field)
        val p = Playing(true)
        val side = wide == true
        val drawing = RadioFxView(this, style)
        val large = large
        val part = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            if (side) gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(p.words, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (large) sized(p.star, 68, 36)
                addView(p.star, dp(if (large) 68 else 52).let { LinearLayout.LayoutParams(it, it) })
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                fun add(v: View, size: Int) { if (large) sized(v, size, size / 2); addView(v, LinearLayout.LayoutParams(dp(size), dp(size)).apply { marginStart = dp(8); marginEnd = dp(8) }) }
                if (large) { add(p.previous, 84); add(p.play, 100); add(p.next, 84) } else { add(p.previous, 56); add(p.play, 68); add(p.next, 56) }
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(if (side) 8 else 18) })
            fun row(vararg v: Pair<View, Float>) = addView(LinearLayout(context).apply {
                for ((x, much) in v) addView(x, LinearLayout.LayoutParams(0, dp(if (large) 60 else 44), much).apply { marginStart = dp(4); marginEnd = dp(4) })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(if (large) 14 else if (side) 8 else 14) })
            if (shifts) { p.rewind.background = chipShape(Skin.soft); row(p.rewind to 1f, p.live to 2f) }
            val eq = soft(getString(R.string.radio_eq), RadioEq.on(context)) { SettingsUi.equalizer(this@CarRadioActivity) { equalized?.setTextColor(if (RadioEq.on(this@CarRadioActivity)) accent else Skin.text) } }
            equalized = eq
            val label = soft(style.label) { CardSettings.chooseRadioStyle(this@CarRadioActivity, true) { refresh() } }
            val more = soft(getString(R.string.radio_more)) { (Radio.station ?: RadioPrefs.last(this@CarRadioActivity))?.let { ExtrasUi.station(this@CarRadioActivity, it) } }
            // Di lato l'altezza e' poca: una riga sola.
            if (side) row(eq to 1.5f, label to 1.1f, more to 0.7f) else { row(eq to 1f, label to 1f); row(more to 1f) }
        }
        val page = object : LinearLayout(this) {
            private val swipe = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float) = (vy > dp(500) && vy > Math.abs(vx)).also { if (it) closePlayer() }
            })
            override fun dispatchTouchEvent(e: MotionEvent): Boolean { swipe.onTouchEvent(e); return super.dispatchTouchEvent(e) }
        }.apply {
            isClickable = true // quello che sta sotto non riceve i tocchi
            clipChildren = false
            clipToPadding = false
            background = RadioFace.back(context, style, Skin.light).apply { cornerRadius = 0f }
            setPadding(dp(20), dp(6), dp(20), dp(18))
            val close = plain(R.drawable.ic_down, R.string.radio_close) { closePlayer() }
            if (side) {
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(close, LinearLayout.LayoutParams(dp(48), dp(48)))
                    addView(p.cast, LinearLayout.LayoutParams(dp(48), dp(48)).apply { topMargin = dp(4) })
                }, LinearLayout.LayoutParams(dp(48), WRAP).apply { gravity = Gravity.TOP; marginEnd = dp(6) })
                // Circa quadrato: in un riquadro alto il braccio del giradischi si allungherebbe troppo.
                val wide = (root.width - root.paddingLeft - root.paddingRight - dp(118)) / 2.1f
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    clipChildren = false
                    addView(drawing, LinearLayout.LayoutParams(MATCH, 0, 1f))
                    addView(p.channels, LinearLayout.LayoutParams(MATCH, dp(if (large) 60 else 40)).apply { topMargin = dp(8) })
                }, LinearLayout.LayoutParams(0, minOf(root.height - dp(36), (wide * 1.15f).toInt()), 1f).apply { topMargin = dp(12); marginEnd = dp(24) })
                addView(part, LinearLayout.LayoutParams(0, MATCH, 1.1f))
            } else {
                orientation = LinearLayout.VERTICAL
                addView(LinearLayout(context).apply {
                    clipChildren = false
                    addView(close, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = -dp(10) })
                    addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                    addView(p.cast, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = -dp(10) })
                }, LinearLayout.LayoutParams(MATCH, WRAP))
                addView(drawing, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(20) })
                addView(p.channels, LinearLayout.LayoutParams(MATCH, dp(if (large) 60 else 44)).apply { bottomMargin = dp(16) })
                addView(part, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }
        full = p
        fx = drawing
        root.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
        if (slide) { page.translationY = root.height.toFloat(); page.animate().translationY(0f).setDuration(220).start() }
        refresh()
    }
    private var equalized: TextView? = null

    private fun closePlayer() {
        if (full == null) return
        full = null
        fx = null
        equalized = null
        refresh() // quelli sotto ripartono
        val page = root.getChildAt(1) ?: return
        page.animate().translationY(root.height.toFloat()).setDuration(180).withEndAction { root.removeView(page) }.start()
    }

    private fun stations(text: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(10), dp(12), 0)
        // In auto, dove e' largo, in alto a sinistra passa la freccia «Indietro» di Android Auto: quello che sta in cima parte dopo.
        val after = if (!phone && wide == true) dp(24) else 0
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        fun chip(label: String, onClick: () -> Unit) = TextView(context).apply {
            RadioUi.line(this, 15f, Skin.text)
            this.text = label
            gravity = Gravity.CENTER
            minWidth = dp(48)
            setPadding(dp(14), 0, dp(14), 0)
            setOnClickListener { onClick() }
        }
        // Impostazioni e paese restano fermi a sinistra, le schede scorrono.
        row.addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageResource(R.drawable.ic_settings)
            setColorFilter(Skin.text)
            contentDescription = getString(R.string.radio_settings)
            background = chipShape(Skin.panel)
            setOnClickListener { SettingsUi.open(this@CarRadioActivity, true) { lists = null; refresh(); load() } }
        }, LinearLayout.LayoutParams(dp(46), dp(42)).apply { marginEnd = dp(6) })
        genreRow = row
        country = chip("") { SettingsUi.chooseCountries(this@CarRadioActivity) { lists = null; load() } }
        country.background = chipShape(Skin.panel)
        fun strip() = LinearLayout(context).apply { setPadding(0, 0, dp(64), 0) } // l'ultima scheda esce da sotto la freccia
        fun scroll(inside: View) = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(24))
            addView(inside)
        }
        tabs = strip()
        nations = strip()
        nationRow = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(scroll(nations), LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        flags.clear()
        addView(nationRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { marginStart = after; bottomMargin = dp(6) })
        row.addView(country, LinearLayout.LayoutParams(WRAP, dp(42)).apply { marginEnd = dp(6) })
        row.addView(scroll(tabs), LinearLayout.LayoutParams(0, WRAP, 1f))
        newFlag = { label, c -> chip(label) { RadioPrefs.show(this@CarRadioActivity, c); load() } }
        newChip = { label, t -> chip(label) { choose(t) } }
        fillTabs()
        addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { marginStart = after; bottomMargin = dp(8) })
        groupTabs = strip()
        groupRow = scroll(groupTabs)
        groupChip = { label, onClick -> chip(label, onClick) }
        addView(groupRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { marginStart = after; bottomMargin = dp(8) })
        field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setSingleLine()
            setText(text)
            textSize = 17f
            setTextColor(Skin.text)
            setHintTextColor(Skin.muted)
            background = GradientDrawable().apply { setColor(Skin.panel); cornerRadius = dp(14).toFloat() }
            setPadding(dp(14), 0, dp(14), 0)
            setOnEditorActionListener { v, _, _ -> hideKeyboard(v); load(); true }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun afterTextChanged(s: Editable?) { handler.removeCallbacks(typed); handler.postDelayed(typed, 350) }
            })
        }
        addView(field, LinearLayout.LayoutParams(MATCH, dp(48)).apply { marginStart = after; bottomMargin = dp(6) })
        note = TextView(context).apply {
            textSize = 16f
            setTextColor(Skin.muted)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        addView(note, LinearLayout.LayoutParams(MATCH, WRAP))
        list = SortGrid(context).apply {
            stretchMode = android.widget.GridView.STRETCH_COLUMN_WIDTH
            selector = ColorDrawable(Skin.soft)
            clipToPadding = false
            setPadding(0, 0, 0, dp(10))
            setOnItemClickListener { _, _, i, _ -> shown.getOrNull(i)?.let { hideKeyboard(this); start(it, shown) } }
            setOnItemLongClickListener { _, _, i, _ -> shown.getOrNull(i)?.let { ExtrasUi.station(this@CarRadioActivity, it) } != null }
            // Le preferite si ordinano dalla maniglia: finche' una e' in mano comanda [shown].
            grip = dp(if (large) 64 else 52)
            onMove = { from, to -> shown = shown.toMutableList().apply { add(to, removeAt(from)) }; this@CarRadioActivity.adapter.notifyDataSetChanged() }
            onDrop = { if (it) RadioPrefs.order(this@CarRadioActivity, shown.map(Station::id)); favorites() }
        }
        addView(list, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** Da un gruppo di preferite, avanti e indietro restano nel gruppo. */
    private fun start(s: Station, from: List<Station>) {
        Radio.play(s, from)
        RadioGroups.playing = group.takeIf { tab == FAVORITES }
    }

    /** Una stazione qualunque fra quelle in vista che suonano. */
    private fun random() = shown.filter { it.id != Radio.station?.id && !RadioHealth.muted(it) }.randomOrNull()?.let { start(it, shown) }

    private var groupChip: (String, () -> Unit) -> TextView = { _, _ -> TextView(this) }
    private fun fillGroups() {
        val all = RadioGroups.all(this).map { it.name }
        if (group !in all) group = null
        groupRow.visibility = if (tab == FAVORITES && (all.isNotEmpty() || RadioPrefs.favorites(this).size > 1)) View.VISIBLE else View.GONE
        groupTabs.removeAllViews()
        fun add(v: TextView, on: Boolean) {
            v.background = chipShape(if (on) accent else Skin.chip)
            v.setTextColor(if (on) Skin.ink else Skin.text)
            groupTabs.addView(v, LinearLayout.LayoutParams(WRAP, dp(42)).apply { marginEnd = dp(6) })
        }
        add(groupChip(getString(R.string.radio_random)) { random() }, false)
        if (all.isEmpty()) return
        for (g in listOf(null) + all) add(groupChip(g ?: getString(R.string.radio_all)) { group = g; load() }.apply {
            if (g != null) setOnLongClickListener { ExtrasUi.group(this@CarRadioActivity, g); true }
        }, g == group)
    }

    private var newFlag: (String, String) -> TextView = { _, _ -> TextView(this) }
    private var newChip: (String, Tab) -> TextView = { _, _ -> TextView(this) }

    /** Con piu' di una nazione, la fila sopra: ognuna ha le sue categorie. Con una sola resta il codice accanto alla ricerca. */
    private fun fillNations() {
        val codes = RadioPrefs.countries(this)
        val many = codes.size > 1
        nationRow.visibility = if (many) View.VISIBLE else View.GONE
        val home = if (many) nationRow else genreRow
        if (country.parent !== home) {
            (country.parent as? ViewGroup)?.removeView(country)
            home.addView(country, 0)
        }
        if (codes != flags.keys.toList()) {
            flags.clear()
            nations.removeAllViews()
            for (c in codes) newFlag(listOf(RadioUi.flag(c), RadioPrefs.countryName(c)).filter { it.isNotEmpty() }.joinToString(" "), c).let {
                flags[c] = it
                nations.addView(it, LinearLayout.LayoutParams(WRAP, dp(42)).apply { marginEnd = dp(6) })
            }
        }
        for ((c, v) in flags) {
            v.background = chipShape(if (c == countryShown) Skin.strong else Skin.panel)
            v.setTextColor(if (c == countryShown) Skin.page else Skin.text)
        }
        flags[countryShown]?.let { c -> c.post { c.requestRectangleOnScreen(android.graphics.Rect(-dp(40), 0, c.width + dp(40), c.height)) } }
    }

    /** Le schede fisse e, con l'elenco, le categorie che hanno qualcosa. */
    private fun fillTabs() {
        val wanted = listOf(POPULAR) + listOf(RECENT).filter { RadioHistory.stations(this).isNotEmpty() } + RANDOM + lists?.byGenre?.keys.orEmpty().map { Tab(it.label, it) } + ALL +
            listOf(MUTE).filter { lists?.all?.any(RadioHealth::muted) == true }
        if (tabs.childCount > 0 && wanted == chips.keys.toList()) return
        chips.clear()
        tabs.removeAllViews()
        for (t in wanted) newChip(getString(t.label), t).let {
            chips[t] = it
            tabs.addView(it, LinearLayout.LayoutParams(WRAP, dp(42)).apply { marginEnd = dp(6) })
        }
    }

    private fun paintTabs() {
        for ((t, c) in chips) {
            c.background = chipShape(if (t == tab) accent else Skin.chip)
            c.setTextColor(if (t == tab) Skin.ink else Skin.text)
        }
        val here = if (tab == SEARCH || tab == FAVORITES) tab else HOME
        for ((t, v) in places) {
            val color = if (t == here) Skin.text else Skin.muted
            v.setTextColor(color)
            v.compoundDrawables[1]?.setTint(if (t == here) accent else color)
        }
        // Le schede servono solo a sfogliare; ricerca e preferite sono pagine loro.
        genreRow.visibility = if (here == HOME) View.VISIBLE else View.GONE
        nationRow.visibility = if (here == HOME && flags.size > 1) View.VISIBLE else View.GONE
        chips[tab]?.let { c -> c.post { c.requestRectangleOnScreen(android.graphics.Rect(-dp(40), 0, c.width + dp(40), c.height)) } }
    }

    private fun chipShape(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(21).toFloat() }

    // ---- contenuto ----

    private fun choose(t: Tab) {
        if (t == RANDOM) { random(); return }
        tab = t
        if (t != SEARCH && t != FAVORITES) home = t
        shown = emptyList()
        load()
        if (t == SEARCH) {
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
        val code = RadioPrefs.country(this)
        if (code != countryShown) { lists = null; shown = emptyList() }
        countryShown = code
        fillNations()
        paintCountry()
        country.contentDescription = RadioPrefs.countryName(code)
        groupRow.visibility = View.GONE
        field.visibility = if (tab == SEARCH) View.VISIBLE else View.GONE
        val n = ++asked
        lists?.let { fill(it, n); return }
        paintTabs()
        if (tab == FAVORITES) favorites() else if (shown.isEmpty()) show(emptyList(), R.string.radio_loading)
        RadioDirectory.lists(this, code) { l ->
            if (n != asked || isDestroyed) return@lists
            lists = l
            if (l != null && family.isEmpty()) findFamily() // col primo elenco si puo' dire
            if (l != null) fill(l, n) else if (tab != FAVORITES) show(emptyList(), R.string.radio_no_list)
        }
    }

    private fun paintCountry() { country.text = (if (flags.size > 1) "" else countryShown).ifEmpty { "\uD83C\uDF10" } + (if (RadioCheck.running) " ${RadioCheck.percent}%" else if (RadioDirectory.downloading) " \u21BB" else "") }

    private fun favorites() {
        if (list.held >= 0) return
        fillGroups()
        RadioGroups.stations(this, group).let { show(it, if (it.isNotEmpty()) null else if (group == null) R.string.radio_no_favorites else R.string.radio_group_empty) }
    }

    private fun fill(l: StationList, n: Int) {
        // Cambiando paese la categoria puo' non esserci piu'.
        if (tab.genre != null && tab.genre !in l.byGenre || tab == MUTE && l.all.none(RadioHealth::muted) || tab == RECENT && RadioHistory.stations(this).isEmpty()) { tab = POPULAR; home = POPULAR }
        fillTabs()
        paintTabs()
        field.hint = getString(R.string.radio_search_hint, l.all.size)
        val text = field.text.toString().trim()
        when {
            tab == FAVORITES -> favorites()
            tab == POPULAR -> show(l.popular, null)
            tab == RECENT -> show(RadioHistory.stations(this), null)
            tab == ALL -> show(l.byName, null)
            tab == MUTE -> show(l.all.filter(RadioHealth::muted), null)
            tab.genre != null -> show(l.byGenre[tab.genre].orEmpty(), null)
            text.isEmpty() -> show(l.all, null)
            else -> RadioDirectory.search(this, RadioPrefs.countries(this), text) { found ->
                if (n == asked && !isDestroyed) show(found.orEmpty(),
                    if (found == null) R.string.radio_no_list else if (found.isEmpty()) R.string.radio_none else null)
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
        val asCards = tab == POPULAR || tab.genre != null
        list.sortable = tab == FAVORITES && l.size > 1
        if (asCards != cards) {
            cards = asCards
            list.numColumns = if (asCards) columns else 1
            list.adapter = adapter // le viste di prima hanno l'altra forma
        } else adapter.notifyDataSetChanged()
        if (top) list.setSelection(0)
    }

    private fun findFamily() {
        val s = Radio.station ?: RadioPrefs.last(this)
        familyOf = s?.id
        family = emptyList()
        if (s != null) RadioDirectory.family(this, s) { if (familyOf == s.id && !isDestroyed && it != family) { family = it; hero?.paint(); full?.paint() } }
    }

    /** La radio, i preferiti o il paese sono cambiati. */
    private fun refresh() {
        if (wide == null) return
        if (Skin.wantsLight(this) != bright) { wide = null; return recreate() }
        if (RadioStyle.tuner(this).id != style.id || Skin.accent(this) != accent || RadioShift.enabled(this) != shifts) { wide = null; return build() }
        val added = RadioPrefs.favorites(this).filter(RadioAdd::mine)
        if ((Radio.station ?: RadioPrefs.last(this))?.id != familyOf || added != mine) { mine = added; findFamily() }
        bar.paint()
        hero?.paint()
        full?.paint()
        val s = Radio.station ?: RadioPrefs.last(this)
        val text = if (s == null) "" else RadioUi.status(this)
        fx?.set(s, Radio.state == Radio.State.PLAYING, text)
        // Coperti dal lettore grande si fermano.
        for (v in listOfNotNull(heroFx, smallFx)) v.set(s, Radio.state == Radio.State.PLAYING && full == null, text)
        paintCountry()
        if (tab == FAVORITES || countryShown != RadioPrefs.country(this) || flags.keys.toList() != RadioPrefs.countries(this)) load() else { fillTabs(); paintTabs(); adapter.notifyDataSetChanged() }
    }

    private inner class Row {
        val art = StationArt(this@CarRadioActivity)
        val name = TextView(this@CarRadioActivity).apply { RadioUi.line(this, 17f, Skin.text) }
        val sub = TextView(this@CarRadioActivity).apply { RadioUi.line(this, 13f, Skin.muted) }
        val star = ImageView(this@CarRadioActivity).apply { scaleType = ImageView.ScaleType.CENTER; contentDescription = getString(R.string.radio_star) }
        val grip = ImageView(this@CarRadioActivity).apply { scaleType = ImageView.ScaleType.CENTER; contentDescription = getString(R.string.radio_move); setImageResource(R.drawable.ic_drag); setColorFilter(Skin.muted) }
        private fun words() = LinearLayout(this@CarRadioActivity).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(sub) }
        val view: ViewGroup = if (cards == true) LinearLayout(this@CarRadioActivity).apply {
            orientation = LinearLayout.VERTICAL
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            setPadding(dp(5), dp(5), dp(5), dp(8))
            name.textSize = if (large) 17f else 14f
            sub.textSize = if (large) 14f else 12f
            addView(FrameLayout(context).apply {
                addView(art, FrameLayout.LayoutParams(MATCH, MATCH))
                star.background = InsetDrawable(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Skin.star) }, dp(6))
                star.scaleType = ImageView.ScaleType.CENTER_INSIDE
                star.setPadding(dp(11), dp(11), dp(11), dp(11))
                addView(star, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.END))
            }, LinearLayout.LayoutParams(MATCH, column - dp(10)))
            addView(words(), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        } else LinearLayout(this@CarRadioActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(62)
            // Senza, la stella si prenderebbe il tocco su tutta la riga.
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            addView(art, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginStart = dp(4) })
            addView(words(), LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(12) })
            addView(star, LinearLayout.LayoutParams(dp(60), dp(60)))
            addView(grip, LinearLayout.LayoutParams(dp(if (large) 64 else 52), dp(60)))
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
            row.grip.visibility = if (list.sortable) View.VISIBLE else View.GONE
            row.name.text = s.name
            row.name.setTextColor(if (now) accent else Skin.text)
            row.name.typeface = if (now) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            // Fuori dal paese scelto si dice da dove viene.
            val from = s.country.takeIf { it.isNotEmpty() && it != countryShown }?.let { RadioPrefs.countryName(it) }
            // L'ultima volta non ha suonato: resta, spenta; toccandola si riprova.
            val mute = if (now) null else RadioHealth.mutedAt(s)
            for (v in listOf(row.art, row.name, row.sub)) v.alpha = if (mute == null) 1f else 0.45f
            row.sub.text = if (now) RadioUi.status(this@CarRadioActivity) else if (mute != null) getString(R.string.radio_mute_since, RadioHealth.day(this@CarRadioActivity, mute)) else listOfNotNull(from, s.place.ifEmpty { null }, s.quality.ifEmpty { null }).joinToString(" · ")
            val fav = RadioPrefs.isFavorite(this@CarRadioActivity, s)
            row.star.setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_border)
            row.star.setColorFilter(if (fav) accent else Skin.muted)
            row.star.setOnClickListener { SettingsUi.star(this@CarRadioActivity, s) }
            return row.view
        }
    }

    // ---- uscita, come le altre schermate a tutto riquadro ----

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Sulla fila delle schede lo scorrimento e' il suo, non quello che chiude.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onTabs = ::tabs.isInitialized && android.graphics.Rect().let { r ->
            listOf(tabs, nations).any { (it.parent as View).getGlobalVisibleRect(r) && r.contains(ev.x.toInt(), ev.y.toInt()) } }
        if (!phone && !onTabs && !(::list.isInitialized && list.held >= 0)) swipe.onTouch(ev)
        return super.dispatchTouchEvent(ev)
    }

    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() { if (full != null) closePlayer() else close("Indietro") }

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
        /** Da questa larghezza i tre posti stanno a sinistra e la barra ha tutti i comandi. */
        private const val WIDE_DP = 520
        /** Da questa larghezza c'e' anche lo stile in grande, a destra. */
        private const val HERO_DP = 760
        /** Da questa altezza, in auto, i comandi sono grandi. */
        private const val LARGE_DP = 480
        private const val RAIL_DP = 84
        private val FAVORITES = Tab(R.string.radio_favorites)
        private val POPULAR = Tab(R.string.radio_popular)
        private val RECENT = Tab(R.string.radio_recent)
        /** Non e' una pagina: ne fa partire una a caso fra quelle in vista. */
        private val RANDOM = Tab(R.string.radio_random)
        private val ALL = Tab(R.string.radio_all)
        /** Solo per il tasto in basso: vale l'ultima scheda guardata. */
        private val HOME = Tab(R.string.radio_name)
        private val MUTE = Tab(R.string.radio_mute)
        private val SEARCH = Tab(R.string.radio_search)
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
