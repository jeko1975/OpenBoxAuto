package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.CardSettings
import dev.openboxauto.R
import dev.openboxauto.WidgetPrefs
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioAdd
import dev.openboxauto.radio.RadioBluetooth
import dev.openboxauto.radio.RadioCast
import dev.openboxauto.radio.RadioCheck
import dev.openboxauto.radio.RadioData
import dev.openboxauto.radio.RadioDirectory
import dev.openboxauto.radio.RadioEq
import dev.openboxauto.radio.RadioHealth
import dev.openboxauto.radio.RadioLight
import dev.openboxauto.radio.RadioPrefs
import dev.openboxauto.radio.RadioResume
import dev.openboxauto.radio.RadioRules
import dev.openboxauto.radio.RadioShift
import dev.openboxauto.radio.Station

/** Le impostazioni della radio, in finestre, le stesse di OpenRadioTuner: ascolto, nazioni, elenchi, prova delle stazioni, dati consumati. */
internal object SettingsUi {
    /** [page]: aperte dalla pagina; da fuori ci sono anche stile e misura della scheda. */
    fun open(a: Activity, page: Boolean, onChanged: () -> Unit) {
        val testing = RadioCheck.running
        fun row(icon: Int, title: Int, sub: String? = null, go: () -> Unit) = MenuUi.Row(icon, a.getString(title), sub, go)
        val gains = RadioEq.gains(a)
        val card = if (page) emptyList() else listOf(
            row(R.drawable.ic_radio, R.string.radio_set_card, RadioStyle.card(a).label) { CardSettings.chooseRadioStyle(a, false, onChanged) },
            row(R.drawable.ic_category, R.string.radio_set_size, WidgetPrefs.sizeLabel(RadioSize.get(a))) { CardSettings.chooseRadioSize(a, onChanged) })
        // Le casse si cercano nella rete di casa: in auto non servono.
        val cast = if (Skin.car(a)) emptyList() else listOf(
            row(R.drawable.ic_cast, R.string.radio_cast, RadioCast.device?.let { a.getString(R.string.radio_cast_on, it.name) } ?: a.getString(R.string.radio_cast_hint)) { CastUi.choose(a) })
        MenuUi.show(a, a.getString(if (page) R.string.radio_settings else R.string.radio_name), listOf(
            MenuUi.Part(MenuUi.LOOK, a.getString(R.string.radio_set_look), card + listOf(
                row(R.drawable.ic_palette, R.string.radio_set_tuner, RadioStyle.tuner(a).label) { CardSettings.chooseRadioStyle(a, true, onChanged) },
                row(R.drawable.ic_contrast, R.string.radio_look, Skin.label(a)) { SkinUi.choose(a, onChanged) },
                row(R.drawable.ic_equalizer, R.string.radio_eq, RadioEq.PRESETS.firstOrNull { it.gains.contentEquals(gains) }?.let { a.getString(it.label) } ?: RadioEq.mine(a).firstOrNull { it.second.contentEquals(gains) }?.first) { equalizer(a) },
                row(R.drawable.ic_headset, R.string.radio_listen, a.getString(R.string.radio_listen_hint)) { chooseListening(a) }) + cast),
            MenuUi.Part(MenuUi.STATIONS, a.getString(R.string.radio_set_stations), listOf(
                row(R.drawable.ic_public, R.string.radio_country, RadioPrefs.countries(a).joinToString { RadioPrefs.countryName(it) }) { chooseCountries(a, onChanged) },
                row(R.drawable.ic_add, R.string.radio_add, a.getString(R.string.radio_add_short)) { add(a) },
                row(R.drawable.ic_refresh, R.string.radio_update, RadioPrefs.listDate(a)?.let { a.getString(R.string.radio_list_of, it) }) { toast(a.getString(R.string.radio_loading)); fetch(a, true, onChanged) },
                // Avvia o ferma: quello che dice la riga, anche se intanto la prova e' finita.
                row(R.drawable.ic_check, if (testing) R.string.radio_check_stop else R.string.radio_check,
                    if (testing) a.getString(R.string.radio_check_running, RadioCheck.done, RadioCheck.total, RadioCheck.mute) else a.getString(R.string.radio_check_hint)) { if (testing) RadioCheck.stop() else check(a) })),
            MenuUi.Part(MenuUi.MINE, a.getString(R.string.radio_set_mine), listOf(
                row(R.drawable.ic_song, R.string.radio_songs) { ExtrasUi.songs(a) },
                row(R.drawable.ic_data, R.string.radio_data_title, RadioData.label(a)) { Skin.dialog(a).setTitle(R.string.radio_data_title).setMessage(RadioData.detail(a)).setPositiveButton(android.R.string.ok, null).open(a) })),
        ))
    }

    /** L'equalizzatore: si sente mentre si sposta. Sopra le impostazioni pronte e quelle salvate, sotto il resto del suono. */
    fun equalizer(a: Activity, onChanged: () -> Unit = {}) {
        val builder = Skin.dialog(a)
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val accent = Skin.accent(a)
        val chips = ArrayList<Pair<IntArray, TextView>>()
        fun lit() {
            val now = RadioEq.gains(a)
            for ((g, v) in chips) g.contentEquals(now).let {
                v.background = GradientDrawable().apply { setColor(if (it) accent else Skin.chip); cornerRadius = 19 * d }
                v.setTextColor(if (it) Skin.ink else Skin.text)
            }
            onChanged()
        }
        val view = EqView(a, accent, RadioEq.gains(a)) { RadioEq.set(a, it); lit() }
        val row = LinearLayout(a).apply { setPadding(dp(20), 0, dp(20), 0) }
        fun fill() {
            row.removeAllViews()
            chips.clear()
            fun chip(text: String, tap: () -> Unit) = TextView(a).apply {
                RadioUi.line(this, 14f, Skin.text)
                this.text = text
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener { tap() }
                row.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply { marginEnd = dp(6) })
            }
            fun choice(text: String, g: IntArray) = chip(text) { RadioEq.set(a, g); view.show(g); lit() }.also { chips += g to it }
            chip(a.getString(R.string.radio_eq_save)) { keepEq(a) { fill() } }.background = GradientDrawable().apply { setStroke(dp(1), Skin.muted); cornerRadius = 19 * d }
            for ((name, g) in RadioEq.mine(a)) choice("\u2605 $name", g).setOnLongClickListener {
                Skin.dialog(a).setMessage(a.getString(R.string.radio_eq_remove, name)).setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ -> RadioEq.forget(a, name); fill() }.open(a)
                true
            }
            for (p in RadioEq.PRESETS) choice(a.getString(p.label), p.gains)
            lit()
        }
        fill()
        fun change(how: RadioEq.Sound.() -> RadioEq.Sound) { RadioEq.set(a, RadioEq.sound(a).how()); onChanged() }
        fun toggle(label: Int, on: Boolean, set: (Boolean) -> Unit) = Switch(builder.context).apply {
            setText(label)
            textSize = 15f
            setTextColor(Skin.text)
            isChecked = on
            setPadding(dp(22), 0, dp(22), 0)
            minimumHeight = dp(46)
            setOnCheckedChangeListener { _, v -> set(v) }
        }
        val balance = TextView(a).apply { RadioUi.line(this, 15f, Skin.text) }
        fun told(v: Int) { balance.text = a.getString(R.string.radio_eq_balance) + if (v == 0) "" else ": ${a.getString(if (v < 0) R.string.radio_eq_left else R.string.radio_eq_right)} ${kotlin.math.abs(v) * 10}%" }
        val bar = SeekBar(builder.context).apply {
            max = 20
            progress = RadioEq.sound(a).balance + 10
            contentDescription = a.getString(R.string.radio_eq_balance)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, v: Int, mine: Boolean) { told(v - 10); if (mine) change { copy(balance = v - 10) } }
                override fun onStartTrackingTouch(b: SeekBar?) = Unit
                override fun onStopTrackingTouch(b: SeekBar?) = Unit
            })
        }
        told(RadioEq.sound(a).balance)
        val force = SeekBar(builder.context).apply {
            max = 9
            progress = RadioEq.sound(a).strength - 1
            contentDescription = a.getString(R.string.radio_eq_strength)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar?, v: Int, mine: Boolean) { if (mine) change { copy(strength = v + 1) } }
                override fun onStartTrackingTouch(b: SeekBar?) = Unit
                override fun onStopTrackingTouch(b: SeekBar?) = Unit
            })
        }
        val much = LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), 0, dp(10), 0)
            addView(TextView(a).apply { RadioUi.line(this, 15f, Skin.text); setText(R.string.radio_eq_strength) })
            addView(force, LinearLayout.LayoutParams(0, dp(40), 1f))
        }
        val places = LinearLayout(a).apply { setPadding(dp(20), 0, dp(20), dp(8)) }
        val around = RadioEq.SPACES.map { (id, label) ->
            id to TextView(a).apply {
                RadioUi.line(this, 14f, Skin.text)
                setText(label)
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                places.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply { marginEnd = dp(6) })
            }
        }
        fun placed() {
            val now = RadioEq.sound(a).space
            for ((id, v) in around) (id == now).let {
                v.background = GradientDrawable().apply { setColor(if (it) accent else Skin.chip); cornerRadius = 19 * d }
                v.setTextColor(if (it) Skin.ink else Skin.text)
            }
            much.visibility = if (now.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        }
        for ((id, v) in around) v.setOnClickListener { change { copy(space = id) }; placed() }
        placed()
        val high = minOf(220, (a.resources.displayMetrics.heightPixels / d).toInt() - 260).coerceAtLeast(130)
        val whole = ViewGroup.LayoutParams.MATCH_PARENT
        val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
        builder.setTitle(R.string.radio_eq).setView(ScrollView(a).apply { addView(LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
            if (RadioCast.on) addView(TextView(a).apply { textSize = 13f; setTextColor(Skin.warn); setText(R.string.radio_eq_cast); setPadding(dp(22), 0, dp(22), dp(10)) })
            addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) })
            addView(view, LinearLayout.LayoutParams(whole, dp(high)).apply { setMargins(dp(12), dp(14), dp(12), dp(8)) })
            addView(TextView(a).apply { RadioUi.line(this, 15f, Skin.text); setText(R.string.radio_eq_space) }, LinearLayout.LayoutParams(whole, wrap).apply { setMargins(dp(22), dp(4), dp(22), dp(8)) })
            addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(places) })
            addView(much, LinearLayout.LayoutParams(whole, wrap).apply { topMargin = dp(6) })
            addView(toggle(R.string.radio_eq_level, RadioEq.sound(a).level) { change { copy(level = it) } }, LinearLayout.LayoutParams(whole, wrap))
            addView(toggle(R.string.radio_eq_mono, RadioEq.sound(a).mono) { change { copy(mono = it) } }, LinearLayout.LayoutParams(whole, wrap))
            addView(balance, LinearLayout.LayoutParams(whole, wrap).apply { setMargins(dp(22), dp(8), dp(22), 0) })
            addView(bar, LinearLayout.LayoutParams(whole, dp(40)).apply { setMargins(dp(10), 0, dp(10), 0) })
        }) }).setPositiveButton(R.string.radio_close, null).open(a)
    }

    private fun keepEq(a: Activity, done: () -> Unit) {
        val builder = Skin.dialog(a)
        val field = EditText(builder.context).apply { setSingleLine(); setHint(R.string.radio_eq_name); filters = arrayOf(android.text.InputFilter.LengthFilter(24)) }
        val side = (22 * a.resources.displayMetrics.density).toInt()
        builder.setTitle(R.string.radio_eq_save).setView(FrameLayout(a).apply { setPadding(side, side / 2, side, 0); addView(field) }).setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ -> field.text.toString().trim().let { if (it.isNotEmpty()) { RadioEq.keep(a, it, RadioEq.gains(a)); done() } } }.open(a)
        field.requestFocus()
    }

    /** I canali della stessa emittente. Resta aperta: si passa dall'uno all'altro ascoltando. */
    fun channels(a: Activity, all: List<Station>) {
        if (all.isEmpty()) return
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        Skin.look(a)
        val accent = Skin.accent(a)
        val large = Skin.car(a)
        class Row(val art: StationArt, val name: TextView, val sub: TextView)
        val list = ListView(a).apply { divider = null; setPadding(0, dp(8), 0, 0); clipToPadding = false }
        val rows = object : BaseAdapter() {
            override fun getCount() = all.size
            override fun getItem(i: Int) = all[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup?): View {
                val view = old ?: LinearLayout(a).apply {
                    val r = Row(StationArt(a), TextView(a).apply { RadioUi.line(this, if (large) 20f else 17f, Skin.text) }, TextView(a).apply { RadioUi.line(this, if (large) 16f else 13f, Skin.muted) })
                    tag = r
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(8))
                    addView(r.art, dp(if (large) 60 else 46).let { LinearLayout.LayoutParams(it, it) })
                    addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(r.name); addView(r.sub) },
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
                }
                val s = all[i]
                val now = Radio.station?.id == s.id && Radio.state != Radio.State.OFF
                val mute = if (now) null else RadioHealth.mutedAt(s)
                (view.tag as Row).run {
                    art.set(s)
                    name.text = s.name
                    name.setTextColor(if (now) accent else Skin.text)
                    sub.text = if (now) RadioUi.status(a) else if (mute != null) a.getString(R.string.radio_mute_since, RadioHealth.day(a, mute)) else s.quality
                    for (v in listOf(art, name, sub)) v.alpha = if (mute == null) 1f else 0.45f
                }
                return view
            }
        }
        list.adapter = rows
        list.setOnItemClickListener { _, _, i, _ -> Radio.play(all[i], all) }
        val changed: () -> Unit = { rows.notifyDataSetChanged() }
        Radio.addListener(changed)
        Skin.dialog(a).setTitle(a.getString(R.string.radio_channels, all.size)).setView(list).setPositiveButton(R.string.radio_close, null)
            .setOnDismissListener { Radio.removeListener(changed) }.open(a)
        list.setSelection(all.indexOfFirst { it.id == Radio.station?.id }.coerceAtLeast(0))
    }

    /** Come si comporta la radio in viaggio: interruttori, di base spenti. */
    private fun chooseListening(a: Activity) {
        val rows = listOf<Triple<Int, Boolean, (Boolean) -> Unit>>(
            Triple(R.string.radio_auto_resume, RadioResume.enabled(a)) { RadioResume.enable(a, it) },
            Triple(R.string.radio_bluetooth, RadioBluetooth.enabled(a)) { if (it) bluetooth(a) else RadioBluetooth.choose(a, emptySet()) },
            Triple(R.string.radio_light, RadioLight.enabled(a)) { RadioLight.enable(a, it) },
            Triple(R.string.radio_shift, RadioShift.enabled(a)) { RadioShift.enable(a, it) },
        )
        listening = Skin.dialog(a)
            .setTitle(R.string.radio_listen)
            .setMultiChoiceItems(rows.map { a.getString(it.first) }.toTypedArray(), BooleanArray(rows.size) { rows[it].second }) { _, i, on -> rows[i].third(on) }
            .setPositiveButton(android.R.string.ok, null)
            .setOnDismissListener { listening = null }
            .open(a)
    }
    private var listening: AlertDialog? = null

    private const val BLUETOOTH = 81

    /** Con quale Bluetooth riparte. Da Android 12 prima serve il permesso; senza, non si accende niente. */
    private fun bluetooth(a: Activity) {
        listening?.dismiss()
        if (!RadioBluetooth.allowed(a)) return a.requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), BLUETOOTH)
        val all = RadioBluetooth.paired(a)
        if (all.isEmpty()) { Skin.dialog(a).setTitle(R.string.radio_bluetooth_which).setMessage(R.string.radio_bluetooth_none).setPositiveButton(android.R.string.ok, null).open(a); return }
        val chosen = RadioBluetooth.chosen(a)
        val on = BooleanArray(all.size) { all[it].first in chosen }
        Skin.dialog(a).setTitle(R.string.radio_bluetooth_which)
            .setMultiChoiceItems(all.map { it.second }.toTypedArray(), on) { _, i, yes -> on[i] = yes }
            .setPositiveButton(R.string.radio_save) { _, _ -> RadioBluetooth.choose(a, all.filterIndexed { i, _ -> on[i] }.map { it.first }.toSet()) }
            .setNegativeButton(android.R.string.cancel, null).open(a)
    }

    fun allowed(a: Activity, code: Int, yes: Boolean) {
        if (code != BLUETOOTH) return
        if (yes) bluetooth(a) else toast(a.getString(R.string.radio_bluetooth_allow))
    }

    /** Una o piu' nazioni (di base quella di Android): quelle nuove si scaricano subito. Nessuna = come Android. */
    fun chooseCountries(a: Activity, onChanged: () -> Unit) {
        val (choices, on) = RadioPrefs.choices(a)
        Skin.dialog(a)
            .setTitle(R.string.radio_country)
            .setMultiChoiceItems(choices.map { it.second }.toTypedArray(), on) { _, i, yes -> on[i] = yes }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                RadioPrefs.setCountries(a, choices.filterIndexed { i, _ -> on[i] }.map { it.first }.ifEmpty { listOf(RadioRules.AUTO) })
                onChanged()
                fetch(a, false, onChanged)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .open(a)
    }

    /** Una radio che manca dall'elenco, col suo indirizzo: se risponde va fra le preferite e suona. */
    fun add(a: Activity, address: String = "", called: String = "") {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val builder = Skin.dialog(a)
        fun field(hint: Int, type: Int) = EditText(builder.context).apply { setHint(hint); inputType = type; setSingleLine(); imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI }
        val url = field(R.string.radio_add_url, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val name = field(R.string.radio_add_name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        url.setText(address)
        name.setText(called)
        val note = TextView(a).apply { textSize = 14f; setTextColor(Skin.muted); setText(R.string.radio_add_hint); setPadding(dp(4), dp(8), dp(4), 0) }
        val dialog = builder.setTitle(R.string.radio_add).setView(ScrollView(a).apply {
            addView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0); addView(url); addView(name); addView(note) })
        }).setPositiveButton(R.string.radio_add_ok, null).setNegativeButton(android.R.string.cancel, null).open(a)
        // Messo dopo: la finestra resta aperta finche' non si sa se risponde.
        val go = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        go.setOnClickListener {
            if (url.text.isBlank()) { url.requestFocus(); return@setOnClickListener }
            go.isEnabled = false
            note.setText(R.string.radio_connecting)
            RadioAdd.add(a.applicationContext, url.text.toString(), name.text.toString(), RadioPrefs.country(a)) { s ->
                go.isEnabled = true
                if (s == null) note.setText(R.string.radio_add_none)
                else if (dialog.isShowing && !a.isDestroyed) { dialog.dismiss(); Radio.play(s, RadioPrefs.favorites(a)) }
            }
        }
    }

    /** La stella. Una radio aggiunta a mano, fuori dalle preferite, non sta da nessuna parte: prima si chiede. */
    fun star(a: Activity, s: Station) {
        if (!RadioAdd.mine(s) || !RadioPrefs.isFavorite(a, s)) return RadioPrefs.toggleFavorite(a, s)
        Skin.dialog(a).setTitle(R.string.radio_remove).setMessage(a.getString(R.string.radio_remove_text, s.name))
            .setPositiveButton(R.string.radio_remove) { _, _ -> if (RadioPrefs.isFavorite(a, s)) RadioPrefs.toggleFavorite(a, s) }
            .setNegativeButton(android.R.string.cancel, null).open(a)
    }

    private fun toast(text: String) = Toast.makeText(OpenBoxApp.instance, text, Toast.LENGTH_LONG).show()

    private fun fetch(a: Activity, update: Boolean, onChanged: () -> Unit) {
        val app = a.applicationContext
        val codes = RadioPrefs.countries(a)
        RadioDirectory.many(app, codes, update) { got ->
            toast(codes.joinToString("\n") { c -> got[c]?.let { app.getString(R.string.radio_updated, RadioPrefs.countryName(c), it.all.size) }
                ?: "${RadioPrefs.countryName(c)}: ${app.getString(R.string.radio_no_update)}" })
            if (!a.isDestroyed) onChanged()
        }
    }

    /** Prova tutte le stazioni delle nazioni scelte, o solo quelle che l'ultima volta non hanno suonato. */
    private fun check(a: Activity) {
        val app = a.applicationContext
        RadioDirectory.many(app, RadioPrefs.countries(a), false) { got ->
            if (a.isDestroyed || a.isFinishing) return@many
            val all = got.values.flatMap { it.all }.distinctBy { it.id }
            if (all.isEmpty()) { toast(app.getString(R.string.radio_no_update)); return@many }
            val mute = all.filter(RadioHealth::muted)
            fun go(list: List<Station>) = RadioCheck.start(app, list) { n -> if (n != null) toast(app.getString(R.string.radio_check_done, list.size, n)) }
            Skin.dialog(a)
                .setTitle(R.string.radio_check)
                .setMessage(a.getString(R.string.radio_check_text, all.size, got.keys.joinToString { RadioPrefs.countryName(it) }, maxOf(1, all.size * RadioCheck.KB_EACH / 1000)))
                .setPositiveButton(R.string.radio_check_start) { _, _ -> go(all) }
                .apply { if (mute.isNotEmpty()) setNeutralButton(a.getString(R.string.radio_check_mute, mute.size)) { _, _ -> go(mute) } }
                .setNegativeButton(android.R.string.cancel, null)
                .open(a)
        }
    }
}
