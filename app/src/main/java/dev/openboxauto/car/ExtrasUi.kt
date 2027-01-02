package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.text.format.DateUtils
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import dev.openboxauto.R
import dev.openboxauto.OpenBoxApp
import dev.openboxauto.radio.Group
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioGroups
import dev.openboxauto.radio.RadioHistory
import dev.openboxauto.radio.RadioPrefs
import dev.openboxauto.radio.RadioShortcuts
import dev.openboxauto.radio.Station

/** Le finestre di cronologia, gruppi e condivisione. Timer, sveglia, widget e copia delle preferite sono solo in OpenRadioTuner. */
internal object ExtrasUi {
    private fun toast(text: String) = Toast.makeText(OpenBoxApp.instance, text, Toast.LENGTH_LONG).show()
    private fun menu(a: Activity, title: String, rows: List<Pair<String, () -> Unit>>) {
        Skin.dialog(a).setTitle(title).setItems(rows.map { it.first }.toTypedArray()) { _, i -> rows[i].second() }
            .setNegativeButton(R.string.radio_close, null).open(a)
    }

    // ---- cronologia ----

    fun songs(a: Activity) {
        val l = RadioHistory.songs(a)
        val today = { t: Long -> if (DateUtils.isToday(t)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE or DateUtils.FORMAT_NO_YEAR }
        val b = Skin.dialog(a).setTitle(R.string.radio_songs).setPositiveButton(R.string.radio_close, null)
        if (l.isEmpty()) b.setMessage(R.string.radio_songs_none)
        else b.setItems(l.map { "${it.song}\n${DateUtils.formatDateTime(a, it.at, today(it.at))} · ${it.station}" }.toTypedArray()) { _, i -> song(a, l[i].song) }
        if (l.isNotEmpty() || RadioHistory.stations(a).isNotEmpty()) b.setNeutralButton(R.string.radio_history_clear) { _, _ ->
            Skin.dialog(a).setTitle(R.string.radio_history_clear).setMessage(R.string.radio_history_clear_text)
                .setPositiveButton(R.string.radio_remove) { _, _ -> RadioHistory.clear(a) }.setNegativeButton(android.R.string.cancel, null).open(a)
        }
        b.open(a)
    }

    private fun song(a: Activity, s: String) = if (Skin.car(a)) Unit else menu(a, s, listOf(
        a.getString(R.string.radio_song_search) to { look(a, s) },
        a.getString(R.string.radio_song_copy) to { a.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("song", s)); if (Build.VERSION.SDK_INT < 33) toast(a.getString(R.string.radio_copied)) }))

    /** Col motore di ricerca di chi usa il telefono: parte solo toccandolo. */
    private fun look(a: Activity, s: String) {
        try { a.startActivity(Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, s)) }
        catch (e: ActivityNotFoundException) {
            runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(s)))) }
        }
    }

    // ---- una stazione ----

    /** Tenendola premuta, o «Altro» nel lettore. */
    fun station(a: Activity, s: Station) {
        val phone = !Skin.car(a) // altre app, condivisione e Home si aprono sul telefono
        val song = Radio.song.takeIf { it.isNotEmpty() && Radio.station?.id == s.id && Radio.on }
        MenuUi.show(a, s.name, listOfNotNull(
            song?.let { MenuUi.Part(MenuUi.MINE, null, listOf(
                MenuUi.Row(R.drawable.ic_search, a.getString(R.string.radio_song_search), it) { look(a, it) }).filter { phone } +
                MenuUi.Row(R.drawable.ic_song, a.getString(R.string.radio_songs)) { songs(a) }) },
            MenuUi.Part(MenuUi.STATIONS, null, listOf(MenuUi.Row(R.drawable.ic_folder, a.getString(R.string.radio_groups)) { groupsOf(a, s) }) + listOf(
                MenuUi.Row(R.drawable.ic_share, a.getString(R.string.radio_share)) { share(a, s) },
                MenuUi.Row(R.drawable.ic_home, a.getString(R.string.radio_pin)) { if (!RadioShortcuts.pin(a, s)) toast(a.getString(R.string.radio_pin_no)) }).filter { phone }),
        ))
    }

    private fun share(a: Activity, s: Station) = a.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, s.name).putExtra(Intent.EXTRA_TEXT, "${s.name}\n${s.url}"), a.getString(R.string.radio_share)))

    /** In quali gruppi sta; mettendola in un gruppo diventa preferita. */
    private fun groupsOf(a: Activity, s: Station) {
        val all = RadioGroups.all(a)
        if (all.isEmpty()) return name(a, "") { n -> put(a, s, listOf(Group(n, setOf(s.id)))) }
        val on = BooleanArray(all.size) { s.id in all[it].ids }
        fun now() = all.mapIndexed { i, g -> g.copy(ids = if (on[i]) g.ids + s.id else g.ids - s.id) }
        Skin.dialog(a).setTitle(s.name)
            .setMultiChoiceItems(all.map { it.name }.toTypedArray(), on) { _, i, yes -> on[i] = yes }
            .setPositiveButton(R.string.radio_save) { _, _ -> put(a, s, now()) }
            .setNeutralButton(R.string.radio_group_new) { _, _ -> name(a, "") { n -> put(a, s, Group.merge(now(), listOf(Group(n, setOf(s.id))))) } }
            .setNegativeButton(android.R.string.cancel, null).open(a)
    }

    private fun put(a: Activity, s: Station, groups: List<Group>) {
        if (groups.any { s.id in it.ids } && !RadioPrefs.isFavorite(a, s)) RadioPrefs.toggleFavorite(a, s)
        RadioGroups.save(a, groups)
    }

    private fun name(a: Activity, now: String, done: (String) -> Unit) {
        val d = a.resources.displayMetrics.density
        val builder = Skin.dialog(a)
        val field = EditText(builder.context).apply { setText(now); setHint(R.string.radio_group_name); setSingleLine(); inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        builder.setTitle(if (now.isEmpty()) R.string.radio_group_new else R.string.radio_group_rename)
            .setView(FrameLayout(a).apply { setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0); addView(field) })
            .setPositiveButton(R.string.radio_save) { _, _ -> Group.clean(field.text.toString()).let { if (it.isNotEmpty()) done(it) } }
            .setNegativeButton(android.R.string.cancel, null).open(a)
        field.requestFocus()
    }

    /** Un gruppo tenuto premuto. */
    fun group(a: Activity, name: String) = menu(a, name, listOf(
        a.getString(R.string.radio_group_rename) to { name(a, name) { n ->
            val all = RadioGroups.all(a)
            if (all.none { it.name == n }) RadioGroups.save(a, all.map { if (it.name == name) it.copy(name = n) else it })
        } },
        a.getString(R.string.radio_remove) to {
            Skin.dialog(a).setTitle(R.string.radio_remove).setMessage(a.getString(R.string.radio_group_remove_text, name))
                .setPositiveButton(R.string.radio_remove) { _, _ -> RadioGroups.save(a, RadioGroups.all(a).filter { it.name != name }) }
                .setNegativeButton(android.R.string.cancel, null).open(a)
        }))
}
