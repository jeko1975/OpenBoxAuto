package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.car.voiceWords
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.smarthome.SmartHome
import dev.openboxauto.smarthome.SmartHomeUi
import dev.openboxauto.smarthome.SmartIcon
import dev.openboxauto.smarthome.SmartRules
import dev.openboxauto.smarthome.SmartStore
import java.util.UUID

/**
 * I pulsanti della domotica, sul telefono: aggiungere, provare, ordinare, togliere, e come si ottengono gli indirizzi da
 * eWeLink, Alexa e Home Assistant. Dell'indirizzo salvato si vede solo il sito: il resto e' un segreto ([SmartStore]).
 */
class SmartHomeActivity : Activity() {

    private lateinit var page: LinearLayout
    private val changed: () -> Unit = { build() }
    private val near = SmartNearUi(this) { build() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
    }

    override fun onStart() {
        super.onStart()
        SmartHome.addListener(changed)
        build()
    }

    override fun onStop() {
        SmartHome.removeListener(changed)
        near.release()
        super.onStop()
    }

    private fun build() {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.smart_card), getString(R.string.smart_hint))
        val actions = SmartHome.actions(this)

        val list = PhoneUi.section(this, getString(R.string.smart_section_buttons))
        if (SmartStore.unreadable) PhoneUi.row(list, R.drawable.ic_list, PhoneUi.CORAL, getString(R.string.smart_unreadable))
        actions.forEach { a ->
            val shown = SmartHome.shown(a.id)
            PhoneUi.row(list, a.icon.res, PhoneUi.GREEN, a.name, listOfNotNull(
                shown?.let { getString(it.label) } ?: SmartRules.host(a.url),
                getString(R.string.smart_asks).takeIf { a.sensitive }).joinToString(" · ")) { menu(a) }
        }
        if (actions.size < SmartRules.MAX_ACTIONS)
            PhoneUi.row(list, R.drawable.ic_edit, PhoneUi.BLUE, getString(R.string.smart_add)) { edit(null) }
        PhoneUi.addSection(page, list)

        val where = PhoneUi.section(this, getString(R.string.smart_section_card))
        for (phone in listOf(false, true)) PhoneUi.switchRow(where, R.drawable.ic_dashboard, PhoneUi.LAVENDER,
            getString(if (phone) R.string.smart_show_phone else R.string.smart_show_car), null,
            WidgetPrefs.SMART_HOME in WidgetPrefs.enabledIds(this, phone)) { on -> show(phone, on) }
        PhoneUi.addSection(page, where)

        near.section(page)

        val how = PhoneUi.section(this, getString(R.string.smart_section_how))
        fun guide(icon: SmartIcon, title: Int, text: Int) = PhoneUi.row(how, icon.res, PhoneUi.GREY, getString(title)) {
            AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton(R.string.dash_ok, null).show()
        }
        guide(SmartIcon.POWER, R.string.smart_how_ewelink, R.string.smart_how_ewelink_text)
        guide(SmartIcon.ROUTINE, R.string.smart_how_alexa, R.string.smart_how_alexa_text)
        guide(SmartIcon.HOME, R.string.smart_how_ha, R.string.smart_how_ha_text)
        guide(SmartIcon.GATE, R.string.smart_how_safe, R.string.smart_how_safe_text)
        PhoneUi.addSection(page, how)
    }

    /** Mostra o toglie la scheda; quella appena accesa va in fondo, come «＋ Aggiungi» sull'auto. */
    private fun show(phone: Boolean, on: Boolean) {
        val key = WidgetPrefs.SMART_HOME
        val items = WidgetPrefs.layout(this, phone)
        WidgetPrefs.setLayout(this, if (on) items.filter { it.first != key } + (key to true)
            else items.map { if (it.first == key) key to false else it }, phone)
    }

    private fun menu(a: SmartAction) {
        val actions = SmartHome.actions(this)
        val i = actions.indexOf(a)
        if (i < 0) return
        val items = listOfNotNull(
            getString(R.string.smart_try) to { SmartHomeUi.press(this, a, askAlways = true) },
            getString(R.string.smart_edit) to { edit(a) },
            (getString(R.string.dash_menu_move_before) to { move(a, -1) }).takeIf { i > 0 },
            (getString(R.string.dash_menu_move_after) to { move(a, 1) }).takeIf { i < actions.size - 1 },
            getString(R.string.smart_delete) to { delete(a) },
        )
        AlertDialog.Builder(this).setTitle(a.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun move(a: SmartAction, dir: Int) {
        val l = SmartHome.actions(this).toMutableList()
        val i = l.indexOf(a)
        if (i < 0 || i + dir !in l.indices) return
        l.add(i + dir, l.removeAt(i))
        save(l)
    }

    private fun delete(a: SmartAction) {
        AlertDialog.Builder(this).setTitle(a.name).setMessage(R.string.smart_delete_confirm)
            .setPositiveButton(R.string.smart_delete) { _, _ -> save(SmartHome.actions(this).filter { it.id != a.id }) }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun save(actions: List<SmartAction>): Boolean = SmartHome.save(this, actions).also {
        if (!it) toast(R.string.smart_save_failed)
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** Pulsante nuovo ([old] null) o da cambiare: l'indirizzo gia' salvato non si mostra, lasciato vuoto resta quello. */
    private fun edit(old: SmartAction?) {
        var icon = old?.icon ?: SmartIcon.LIGHT
        val name = field(getString(R.string.smart_name_hint), InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply {
            filters = arrayOf(InputFilter.LengthFilter(SmartRules.MAX_NAME))
            setText(old?.name)
        }
        val address = field(if (old == null) "https://…" else SmartRules.host(old.url),
            InputType.TYPE_TEXT_VARIATION_URI)
        val sensitive = switch(R.string.smart_sensitive, old?.sensitive ?: false)
        val post = switch(R.string.smart_post, old?.post ?: false)

        val icons = LinearLayout(this)
        fun paint() {
            for (n in 0 until icons.childCount) icons.getChildAt(n).let {
                it.isSelected = it.tag == icon
                it.background = PhoneUi.rounded(if (it.tag == icon) PhoneUi.ACCENT else PhoneUi.SURFACE_2, dp(this, 12).toFloat())
            }
        }
        SmartIcon.entries.forEach { e ->
            icons.addView(ImageView(this).apply {
                tag = e
                setImageResource(e.res)
                contentDescription = getString(e.label)
                val m = dp(context, 11)
                setPadding(m, m, m, m)
                setOnClickListener {
                    icon = e
                    if (e == SmartIcon.GATE) sensitive.isChecked = true // un cancello parte gia' con la conferma
                    paint()
                }
            }, LinearLayout.LayoutParams(0, dp(this, 46), 1f).apply { if (e != SmartIcon.entries.last()) marginEnd = dp(this@SmartHomeActivity, 6) })
        }
        paint()

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 22), dp(context, 8), dp(context, 22), 0)
            addView(caption(R.string.smart_name))
            addView(name)
            addView(note(R.string.smart_name_note))
            addView(caption(R.string.smart_url))
            addView(address)
            if (old != null) addView(note(R.string.smart_url_keep))
            addView(note(R.string.smart_url_note))
            addView(icons,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(this@SmartHomeActivity, 14) })
            addView(sensitive)
            addView(note(R.string.smart_sensitive_note))
            addView(post)
            addView(note(R.string.smart_post_note))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (old == null) R.string.smart_add else R.string.smart_edit)
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton(R.string.smart_save, null)
            .setNegativeButton(R.string.dash_cancel, null)
            .create()
        // L'indirizzo si scrive qui: niente schermate e niente copia sullo schermo dell'auto.
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        // Con un errore la finestra resta aperta: non si riscrive tutto.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            val typed = address.text.toString()
            val url = if (typed.isBlank() && old != null) old.url else SmartRules.cleanUrl(typed)
            val actions = SmartHome.actions(this)
            when {
                n.isEmpty() -> wrong(name, R.string.smart_err_name)
                actions.any { it.id != old?.id && same(it.name, n) } -> wrong(name, R.string.smart_err_double)
                url == null -> wrong(address, R.string.smart_err_url)
                else -> {
                    val new = SmartAction(old?.id ?: UUID.randomUUID().toString(), n, icon, url, post.isChecked, sensitive.isChecked)
                    if (save(if (old == null) actions + new else actions.map { if (it.id == old.id) new else it })) dialog.dismiss()
                }
            }
        }
    }

    /** Android scrive l'errore solo sul campo attivo: sugli altri si vedrebbe il segno rosso senza spiegazione. */
    private fun wrong(field: EditText, text: Int) {
        field.requestFocus()
        field.error = getString(text)
    }

    /** Due nomi che a voce suonano uguali: non si saprebbe quale comando mandare. */
    private fun same(a: String, b: String) = a.equals(b, true) || voiceWords(a).let { it.isNotEmpty() && it == voiceWords(b) }

    private fun field(hint: String, type: Int) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or type
        imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        maxLines = 1
        isSaveEnabled = false
    }

    private fun switch(text: Int, on: Boolean) = Switch(this).apply {
        setText(text)
        isChecked = on
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(context, 14), 0, 0)
    }

    private fun caption(text: Int) = TextView(this).apply {
        setText(text)
        setTextColor(PhoneUi.TEXT)
        textSize = 14f
        setPadding(0, dp(context, 10), 0, 0)
    }

    private fun note(text: Int) = TextView(this).apply {
        setText(text)
        setTextColor(PhoneUi.MUTED)
        textSize = 12f
    }
}
