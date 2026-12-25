package dev.openboxauto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.calls.CallContact
import dev.openboxauto.calls.CallRules
import dev.openboxauto.calls.Calls
import dev.openboxauto.calls.CallsUi
import dev.openboxauto.car.CallsStyle
import java.util.UUID

/**
 * I contatti della scheda «Chiamate», sul telefono: aggiungerli dalla rubrica, cambiare nome e ordine, toglierli.
 *
 * Si scelgono uno alla volta col selettore di Android, che da' all'app solo quel numero: il permesso di leggere la rubrica non serve
 * e non si chiede. Per questo manca la foto: sta in un altro posto della rubrica, che senza permesso non si legge.
 */
class CallsActivity : Activity() {

    private lateinit var page: LinearLayout
    private val changed: () -> Unit = { build() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = GarageUi.page(this)
    }

    override fun onStart() {
        super.onStart()
        Calls.addListener(changed)
        build() // anche il permesso puo' essere cambiato, nelle impostazioni di Android
    }

    override fun onStop() {
        Calls.removeListener(changed)
        super.onStop()
    }

    private fun build() {
        page.removeAllViews()
        GarageUi.header(page, getString(R.string.calls_card), getString(R.string.calls_hint))
        val contacts = Calls.contacts(this)

        val list = PhoneUi.section(this, getString(R.string.calls_section_contacts))
        if (Calls.unreadable) PhoneUi.row(list, R.drawable.ic_list, PhoneUi.CORAL, getString(R.string.calls_unreadable))
        contacts.forEach { c ->
            PhoneUi.row(list, R.drawable.ic_call, PhoneUi.GREEN, c.name, listOfNotNull(
                if (c.trial) getString(R.string.calls_trial) else CallRules.tail(c.number),
                getString(R.string.calls_keypad_only).takeIf { !c.trial && Calls.allowed(this) && !Calls.direct(this, c) }).joinToString(" · ")) { menu(c) }
        }
        if (contacts.size < CallRules.MAX_CONTACTS) PhoneUi.row(list, R.drawable.ic_edit, PhoneUi.BLUE, getString(R.string.calls_add),
            getString(R.string.calls_add_sub, CallRules.MAX_CONTACTS)) { pick() }
        PhoneUi.addSection(page, list)

        val how = PhoneUi.section(this, getString(R.string.calls_section_call))
        val allowed = Calls.allowed(this)
        PhoneUi.row(how, R.drawable.ic_call, if (allowed) PhoneUi.GREEN else PhoneUi.GREY, getString(R.string.calls_direct),
            getString(if (allowed) R.string.calls_direct_on else R.string.calls_direct_off)) { if (allowed) settings() else explain() }
        if (Calls.asksSim(this)) PhoneUi.row(how, R.drawable.ic_signal, PhoneUi.GREY, getString(R.string.calls_two_sims), getString(R.string.calls_two_sims_sub))
        PhoneUi.addSection(page, how)

        val where = PhoneUi.section(this, getString(R.string.smart_section_card))
        for (phone in listOf(false, true)) PhoneUi.switchRow(where, R.drawable.ic_dashboard, PhoneUi.LAVENDER,
            getString(if (phone) R.string.smart_show_phone else R.string.smart_show_car), null,
            WidgetPrefs.CALLS in WidgetPrefs.enabledIds(this, phone)) { on -> show(phone, on) }
        PhoneUi.row(where, R.drawable.ic_palette, PhoneUi.LAVENDER, getString(R.string.calls_set_style), CallsStyle.label(this)) {
            CardSettings.chooseCalls(this) { build() }
        }
        PhoneUi.addSection(page, where)

        GarageUi.hint(page, getString(R.string.calls_privacy))
        GarageUi.hint(page, getString(R.string.calls_emergency_note))
    }

    /** Mostra o toglie la scheda; quella appena accesa va in fondo, come «＋ Aggiungi» sull'auto. */
    private fun show(phone: Boolean, on: Boolean) {
        val key = WidgetPrefs.CALLS
        val items = WidgetPrefs.layout(this, phone)
        WidgetPrefs.setLayout(this, if (on) items.filter { it.first != key } + (key to true)
            else items.map { if (it.first == key) key to false else it }, phone)
    }

    // ---- aggiungere ----

    private fun pick() {
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI), REQ_PICK) }
            .onFailure { toast(R.string.calls_no_picker) }
    }

    @Deprecated("Activity.onActivityResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_PICK || resultCode != RESULT_OK || uri == null) return
        // Del guasto solo il tipo: il messaggio puo' contenere il contatto.
        val row = runCatching {
            contentResolver.query(uri, arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) to it.getString(1) else null }
        }.onFailure { Diag.log("Chiamate: contatto scelto non letto (${it.javaClass.simpleName})") }.getOrNull()
        val number = CallRules.clean(row?.first) ?: return toast(R.string.calls_bad_number)
        val contacts = Calls.contacts(this)
        if (contacts.any { it.number == number }) return toast(R.string.calls_double)
        if (contacts.size >= CallRules.MAX_CONTACTS) return
        val name = CallRules.cleanName(row?.second).ifEmpty { CallRules.tail(number) }
        if (!save(contacts + CallContact(UUID.randomUUID().toString(), name, number, CallRules.freeColor(contacts)))) return
        // Solo col primo contatto: a chi ha detto di no non si richiede ogni volta, c'e' la riga «Chiamata con un tocco».
        if (contacts.none { !it.trial } && !Calls.allowed(this)) explain()
    }

    // ---- permesso ----

    private fun explain() {
        AlertDialog.Builder(this).setTitle(R.string.calls_direct).setMessage(R.string.calls_why)
            .setPositiveButton(R.string.calls_allow) { _, _ -> requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_CALL) }
            .setNegativeButton(R.string.calls_later, null).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CALL) return
        build()
        // Negato e Android non lo chiedera' piu': resta la pagina dell'app nelle impostazioni.
        if (grantResults.isNotEmpty() && !Calls.allowed(this) && !shouldShowRequestPermissionRationale(Manifest.permission.CALL_PHONE))
            AlertDialog.Builder(this).setTitle(R.string.calls_direct).setMessage(R.string.calls_denied)
                .setPositiveButton(R.string.calls_open_settings) { _, _ -> settings() }
                .setNegativeButton(R.string.calls_later, null).show()
    }

    private fun settings() {
        runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
    }

    // ---- cambiare ----

    private fun menu(c: CallContact) {
        val contacts = Calls.contacts(this)
        val i = contacts.indexOfFirst { it.id == c.id }
        if (i < 0) return
        val items = listOfNotNull(
            getString(R.string.calls_rename) to { rename(c) },
            (getString(R.string.dash_menu_move_before) to { save(CallRules.move(contacts, c.id, -1)); Unit }).takeIf { i > 0 },
            (getString(R.string.dash_menu_move_after) to { save(CallRules.move(contacts, c.id, 1)); Unit }).takeIf { i < contacts.size - 1 },
            getString(R.string.calls_call) to { CallsUi.press(this, c.id) },
            getString(R.string.calls_remove) to { remove(c) },
        )
        AlertDialog.Builder(this).setTitle(c.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun remove(c: CallContact) {
        AlertDialog.Builder(this).setTitle(c.name).setMessage(R.string.calls_remove_confirm)
            .setPositiveButton(R.string.calls_remove) { _, _ -> save(Calls.contacts(this).filter { it.id != c.id }) }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun rename(c: CallContact) {
        val field = EditText(this).apply {
            setText(c.name)
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            filters = arrayOf(InputFilter.LengthFilter(CallRules.MAX_NAME))
            maxLines = 1
            isSaveEnabled = false
        }
        val box = FrameLayout(this).apply { setPadding(dp(context, 22), dp(context, 8), dp(context, 22), 0); addView(field) }
        AlertDialog.Builder(this).setTitle(R.string.calls_rename).setMessage(R.string.calls_rename_note).setView(box)
            .setPositiveButton(R.string.dash_save) { _, _ ->
                val name = CallRules.cleanName(field.text.toString())
                if (name.isNotEmpty()) save(Calls.contacts(this).map { if (it.id == c.id) CallContact(it.id, name, it.number, it.color) else it })
            }
            .setNegativeButton(R.string.dash_cancel, null).show()
    }

    private fun save(contacts: List<CallContact>): Boolean = Calls.save(this, contacts).also { if (!it) toast(R.string.calls_save_failed) }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val REQ_PICK = 1
        const val REQ_CALL = 2
    }
}
