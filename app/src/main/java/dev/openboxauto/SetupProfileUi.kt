package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.car.Preview
import dev.openboxauto.car.StylePicker
import dev.openboxauto.car.StylePreviews
import dev.openboxauto.obd.ObdPrefs
import dev.openboxauto.obd.ObdSource
import java.text.DateFormat
import java.util.Date

/**
 * Scelta del profilo ([SetupProfile]), uguale nella configurazione guidata e in [SetupProfileActivity]. Al primo
 * avvio il tocco applica subito; altrimenti prima si vede cosa cambia e si conferma. [onChanged]: ridisegnare.
 */
class SetupProfileUi(private val a: Activity, private val onChanged: () -> Unit) {

    private fun s(id: Int, vararg args: Any) = a.getString(id, *args)

    /** Cambia quando la pagina va ridisegnata. */
    fun key(): String = SetupProfiles.state(a).let { "${it.visible}${it.alerts}" } + SetupProfiles.undo(a)?.at +
        ProfilePermission.entries.map(::granted) + obdMissing() + (Garage.current(a) == null) + SetupProfiles.screenOf(a)

    fun view(): View = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        val current = SetupProfiles.current(a)
        val undo = SetupProfiles.undo(a)
        SetupProfile.entries.forEach { p -> addView(profileCard(p, p == current), gap(14)) }
        addView(customCard(current == null, undo), gap(14))
        undo?.takeIf { !SetupProfiles.fresh(a) }?.let { addView(undoCard(it), gap(14)) }
        if (current == SetupProfile.CAR_OBD) followUp()?.let { PhoneUi.addSection(this, it) }
        addView(text(s(R.string.profile_never), 13f, PhoneUi.MUTED).apply { setPadding(dp(a, 8), dp(a, 18), dp(a, 8), 0) })
    }

    private fun gap(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(a, top) }

    private fun text(value: CharSequence, size: Float, color: Int, bold: Boolean = false) = TextView(a).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun box(chosen: Boolean) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(a, 16), dp(a, 14), dp(a, 16), dp(a, 16))
        background = PhoneUi.rounded(PhoneUi.SURFACE, dp(a, 20).toFloat()).apply { if (chosen) setStroke(dp(a, 2), PhoneUi.ACCENT) }
    }

    private fun title(value: String, chosen: Boolean) = text(if (chosen) "✓ $value" else value, 18f, if (chosen) PhoneUi.ACCENT else PhoneUi.TEXT, bold = true)

    private fun profileCard(p: SetupProfile, chosen: Boolean): View = box(chosen).apply {
        addView(title(s(p.title), chosen))
        addView(text(s(p.sub), 14f, 0xFFD5DDE7.toInt()), gap(4))
        addView(icons(p), gap(12))
        addView(text(s(R.string.profile_cards, names(p.cards)), 13f, PhoneUi.MUTED), gap(10))
        if (p.alerts.isNotEmpty()) addView(text(s(R.string.profile_alerts, alertNames(p.alerts)), 13f, PhoneUi.MUTED), gap(4))
        val perms = ProfilePermission.of(p, Build.VERSION.SDK_INT >= 31).joinToString { s(it.label) + if (granted(it)) " ✓" else "" }
        addView(text(s(R.string.profile_permissions, perms), 13f, PhoneUi.MUTED), gap(4))
        notes(p).forEach { addView(text(s(it), 13f, PhoneUi.AMBER), gap(4)) }
        addView(LinearLayout(a).apply {
            if (!chosen) addView(PhoneUi.button(a, s(R.string.profile_use)) { choose(p) }, weight(1.4f))
            addView(PhoneUi.button(a, s(R.string.profile_preview), primary = false) { preview(p) }, weight(1f).apply { if (!chosen) marginStart = dp(a, 8) })
        }, gap(14))
    }

    private fun weight(w: Float) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w)

    /** Rete e voce: si dicono prima, anche se di base sono gia' cosi'. */
    private fun notes(p: SetupProfile): List<Int> = listOfNotNull(
        R.string.profile_note_voice.takeIf { p.alerts.isNotEmpty() },
        R.string.profile_note_radio.takeIf { "radio" in p.cards },
        R.string.profile_note_fuel.takeIf { "fuel" in p.cards },
    )

    /** Le icone delle schede, nell'ordine; due righe se non ci stanno. */
    private fun icons(p: SetupProfile) = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        p.cards.chunked(8).forEachIndexed { r, row ->
            addView(LinearLayout(a).apply {
                row.forEach { id ->
                    addView(PhoneUi.icon(a, WidgetCenterActivity.icon(id), WidgetCenterActivity.color(id), 30),
                        LinearLayout.LayoutParams(dp(a, 30), dp(a, 30)).apply { marginEnd = dp(a, 6) })
                }
            }, gap(if (r == 0) 0 else 6))
        }
    }

    /** I nomi delle schede senza la spiegazione fra parentesi. */
    private fun names(ids: List<String>) = ids.joinToString { CardSettings.label(a, it).substringBefore(" (") }

    private fun alertNames(alerts: Collection<ProfileAlert>) = alerts.joinToString { s(it.label) }

    private fun granted(p: ProfilePermission) = when (p) {
        ProfilePermission.LOCATION -> SetupChecks.location(a)
        ProfilePermission.NOTIFICATIONS -> SetupChecks.notifications(a)
        ProfilePermission.NEARBY -> dev.openboxauto.obd.ObdBluetooth.hasPermission(a)
    }

    /** «Scelgo io»: le schede com'erano. Dopo un profilo provato al primo avvio ci si torna da qui. */
    private fun customCard(chosen: Boolean, undo: ProfileUndo?): View = box(chosen).apply {
        addView(title(s(R.string.profile_custom), chosen))
        addView(text(s(R.string.profile_custom_sub), 14f, 0xFFD5DDE7.toInt()), gap(4))
        val back = undo != null && SetupProfiles.fresh(a)
        addView(LinearLayout(a).apply {
            if (back) addView(PhoneUi.button(a, s(R.string.profile_custom_back)) { revert(undo!!) }, weight(1f))
            addView(PhoneUi.button(a, s(R.string.setup_car_widgets_title), primary = false) {
                a.startActivity(Intent(a, WidgetCenterActivity::class.java))
            }, weight(1f).apply { if (back) marginStart = dp(a, 8) })
        }, gap(14))
    }

    private fun undoCard(undo: ProfileUndo): View = box(false).apply {
        val at = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(undo.at))
        addView(title(s(R.string.profile_undo_title), false))
        addView(text(s(R.string.profile_undo_sub, s(undo.profile.title), at), 14f, 0xFFD5DDE7.toInt()), gap(4))
        addView(PhoneUi.button(a, s(R.string.profile_undo), primary = false) { revert(undo) }, gap(14))
    }

    private fun obdMissing() = ObdPrefs.source(a).kind == ObdSource.Kind.NONE

    /** Quello che al profilo OBD manca ancora, con la strada per metterlo. */
    private fun followUp(): LinearLayout? {
        val car = Garage.current(a) == null
        if (!car && !obdMissing()) return null
        val card = PhoneUi.section(a, s(R.string.profile_next))
        if (car) PhoneUi.row(card, R.drawable.ic_car, PhoneUi.GREEN, s(R.string.garage_title), s(R.string.profile_next_garage)) {
            a.startActivity(Intent(a, GarageActivity::class.java))
        }
        if (obdMissing()) PhoneUi.row(card, R.drawable.ic_obd, dev.openboxauto.obd.ObdUi.ACCENT, s(R.string.obd_settings_title), s(R.string.profile_next_obd)) {
            a.startActivity(Intent(a, ObdSettingsActivity::class.java))
        }
        return card
    }

    // ---- azioni ----

    private fun choose(p: SetupProfile) {
        val change = SetupProfiles.change(a, p)
        if (!SetupProfiles.mustAsk(a, change)) apply(p, change)
        else ask(s(R.string.profile_confirm_title, s(p.title)), change, s(R.string.profile_use), { choose(p) }) { apply(p, change) }
    }

    private fun apply(p: SetupProfile, change: ProfileChange) {
        SetupProfiles.apply(a, p, change)
        done(s(R.string.profile_applied, s(p.title)))
    }

    private fun revert(undo: ProfileUndo) {
        val change = SetupProfiles.undoChange(a, undo)
        val go = { SetupProfiles.undo(a, change); done(s(R.string.profile_undone)) }
        if (SetupProfiles.fresh(a)) go() else ask(s(R.string.profile_undo_title), change, s(R.string.profile_custom_back), { SetupProfiles.undo(a)?.let(::revert) }, go)
    }

    private fun done(message: String) {
        Toast.makeText(a, message, Toast.LENGTH_SHORT).show()
        onChanged()
    }

    /**
     * [again]: se intanto le schede sono altre si ridisegna e si chiede di nuovo. Succede con una schermata per ogni
     * auto: l'OBD riconosce l'auto e cambia quella in uso da solo, e la conferma era per l'altra.
     */
    private fun ask(title: String, c: ProfileChange, ok: String, again: () -> Unit, go: () -> Unit) {
        val car = SetupProfiles.screenOf(a)
        val lines = listOfNotNull(
            CarScreensUi.whose(a),
            s(R.string.profile_diff_none).takeIf { c.none },
            s(R.string.profile_diff_shown, names(c.shown)).takeIf { c.shown.isNotEmpty() },
            s(R.string.profile_diff_hidden, names(c.hidden)).takeIf { c.hidden.isNotEmpty() },
            s(R.string.profile_diff_order).takeIf { c.moved },
            s(R.string.profile_diff_on, alertNames(c.alertsOn)).takeIf { c.alertsOn.isNotEmpty() },
            s(R.string.profile_diff_off, alertNames(c.alertsOff)).takeIf { c.alertsOff.isNotEmpty() },
            s(R.string.profile_diff_same),
        )
        AlertDialog.Builder(a)
            .setTitle(title)
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(ok) { _, _ ->
                if (SetupProfiles.screenOf(a) == car && SetupProfiles.state(a) == c.before) go()
                else { onChanged(); again() }
            }
            .setNegativeButton(R.string.setup_cancel, null)
            .show()
    }

    // ---- anteprima ----

    /** Le schede del profilo a tre per riga, come sull'auto, nello stile scelto e con dati finti. */
    private fun preview(p: SetupProfile) {
        val previews = p.cards.mapNotNull { StylePreviews.card(a, it) }
        val grid = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 12), dp(a, 4), dp(a, 12), dp(a, 8))
            addView(text(s(R.string.profile_preview_note), 13f, PhoneUi.MUTED).apply { setPadding(dp(a, 6), 0, dp(a, 6), dp(a, 8)) })
        }
        previews.chunked(3).forEach { row ->
            grid.addView(LinearLayout(a).apply {
                for (i in 0 until 3) addView(row.getOrNull(i)?.let { StylePicker.scaled(a, it) } ?: View(a),
                    weight(1f).apply { setMargins(dp(a, 3), dp(a, 3), dp(a, 3), dp(a, 3)) })
            })
        }
        val scroll = ScrollView(a).apply { addView(grid) }
        StylePicker.tickWhileShown(scroll, previews)
        AlertDialog.Builder(a).setTitle(s(p.title)).setView(scroll).setPositiveButton(R.string.dash_ok, null).show()
    }
}
