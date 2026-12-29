package dev.openboxauto.obd

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.tr

/** Testi e finestre della scheda OBD, uguali su auto e telefono. */
object ObdUi {

    /** Colore della scheda OBD (arancio), titolo sull'auto e icona nel centro widget. */
    const val ACCENT = 0xFFFF9F43.toInt()
    const val OK = 0xFF5EE0A0.toInt()
    const val WAIT = 0xFFFFC857.toInt()
    const val BAD = 0xFFFF7A6B.toInt()
    const val OFF = 0xFF8C96A3.toInt()

    /** Testo e colore dello stato del collegamento. */
    fun status(s: Obd.State): Pair<String, Int> = when (s.status) {
        Obd.Status.IDLE -> tr(R.string.obd_status_idle) to OFF
        Obd.Status.NOT_SET -> tr(R.string.obd_status_not_set) to OFF
        Obd.Status.NO_PERMISSION -> tr(R.string.obd_status_no_permission) to WAIT
        Obd.Status.BT_OFF -> tr(R.string.obd_status_bt_off) to WAIT
        Obd.Status.WIFI_OFF -> tr(R.string.obd_wifi_off) to WAIT
        Obd.Status.CONNECTING -> tr(R.string.obd_status_connecting, s.device.ifEmpty { "OBD" }) to WAIT
        Obd.Status.SEARCHING -> tr(R.string.obd_status_searching) to WAIT
        Obd.Status.CONNECTED -> tr(R.string.obd_status_connected, s.device.ifEmpty { "OBD" }) to OK
        Obd.Status.NO_CAR -> tr(R.string.obd_status_no_car) to WAIT
        Obd.Status.ERROR -> tr(R.string.obd_status_error) to BAD
    }

    /** Valori grandi della scheda: quelli scelti che l'auto ha; se non ne ha nessuno, altri che ha. */
    fun cardValues(activity: Activity, s: Obd.State): List<ObdPid> {
        val chosen = ObdPrefs.values(activity)
        val sup = s.supported ?: return chosen
        val have = chosen.filter { it.pid in sup }
        if (have.isNotEmpty()) return have
        return ObdPid.entries.filter { it.pid in sup }.take(ObdPrefs.MIN_VALUES)
    }

    fun valueText(s: Obd.State, pid: ObdPid): String =
        s.values[pid.pid]?.let { pid.format(it) } ?: "--"

    // ---- dettagli ----

    /**
     * Dettagli (tocco sulla scheda): tutti i valori supportati e la diagnosi ([ObdDiagView]:
     * spia, codici, dati del guasto, controlli, test interni). Solo lettura: i codici si
     * cancellano solo dal cruscotto OBD.
     */
    fun showDetails(a: Activity) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(8))
        }
        val tag = "dettagli@${System.identityHashCode(box)}"
        val values = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val faults = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        box.addView(values)
        box.addView(faults)
        box.addView(TextView(a).apply {
            setText(R.string.obd_read_only)
            setTextColor(OFF)
            textSize = 12f
            setPadding(0, dp(12), 0, 0)
        })
        val diag = ObdDiagView(a, onHistory = { dev.openboxauto.FaultHistoryActivity.open(a) }) { searchCode(a, it) }
        var shown = ""
        fun update() {
            val s = Obd.state
            fillDetails(a, values)
            diag.track(s, visible = true)
            // Le anomalie solo se cambiano: ci sono pulsanti e codici da toccare.
            val key = diag.key(s)
            if (key == shown) return
            shown = key
            faults.removeAllViews()
            diag.fill(faults, tr(R.string.obd_details_dtcs), s) { update() }
        }
        val listener: () -> Unit = { update() }
        val dialog = AlertDialog.Builder(a)
            .setTitle(R.string.obd_details_title)
            .setView(ScrollView(a).apply { addView(box) })
            .setPositiveButton(R.string.obd_close, null)
            .setNeutralButton(R.string.obd_dtc_reread, null)
            .create()
        dialog.setOnShowListener {
            // Il pulsante "Rileggi" non chiude la finestra.
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                Diag.log("OBD: rilettura dei codici richiesta")
                diag.reread()
            }
        }
        dialog.setOnDismissListener {
            Obd.removeListener(listener)
            Obd.release(tag)
        }
        Obd.addListener(listener)
        Obd.acquire(tag, all = true)
        if (Obd.state.status == Obd.Status.CONNECTED) Obd.requestDtcs()
        update()
        dialog.show()
    }

    private fun fillDetails(a: Activity, box: LinearLayout) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val s = Obd.state
        box.removeAllViews()
        fun text(t: String, color: Int = Color.WHITE, size: Float = 15f, bold: Boolean = false) = TextView(a).apply {
            text = t
            setTextColor(color)
            textSize = size
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
        fun heading(t: String) = box.addView(text(t.uppercase(), ACCENT, 12f, true).apply {
            letterSpacing = 0.1f
            setPadding(0, dp(14), 0, dp(4))
        })
        fun row(label: String, value: String, color: Int = Color.WHITE) = box.addView(LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
            addView(text(label, OFF), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(text(value, color, 17f).apply { gravity = Gravity.END })
        })

        val (statusText, statusColor) = status(s)
        box.addView(text("●  $statusText", statusColor, 15f).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        listOfNotNull(
            s.adapter.takeIf { it.isNotEmpty() }?.let { tr(R.string.obd_adapter, it) },
            s.protocol.takeIf { it.isNotEmpty() }?.let { tr(R.string.obd_protocol, it) },
        ).takeIf { it.isNotEmpty() }?.let { box.addView(text(it.joinToString(" · "), OFF, 12f)) }
        ObdVehicle.describe(a).takeIf { it.isNotEmpty() }?.let { box.addView(text(tr(R.string.obd_vehicle, it), OFF, 12f)) }

        heading(tr(R.string.obd_details_values))
        val sup = s.supported
        if (sup == null) {
            box.addView(text(tr(R.string.obd_values_wait), OFF, 14f))
        } else {
            ObdPid.entries.filter { it.pid in sup }.forEach { p ->
                row(p.label, "${valueText(s, p)} ${p.unit}")
            }
            if (Psa.PIDS.any { it.pid in sup }) box.addView(text(tr(R.string.psa_note), OFF, 12f).apply { setPadding(0, dp(4), 0, 0) })
            if (Ev.PIDS.any { it.pid in sup }) box.addView(text(tr(R.string.ev_note), OFF, 12f).apply { setPadding(0, dp(4), 0, 0) })
            val missing = ObdPid.COMMON.filter { it.pid !in sup } // gli altri si dicono solo se ci sono
            if (missing.isNotEmpty()) box.addView(text(tr(R.string.obd_unsupported,
                missing.joinToString(", ") { it.label }), OFF, 12f).apply { setPadding(0, dp(4), 0, 0) })
        }

    }

    /**
     * Cerca il codice in rete con marca e modello (i codici del costruttore cambiano da marca a
     * marca). Il telaio non va nella ricerca.
     */
    fun searchCode(a: Activity, code: String, car: dev.openboxauto.Garage.Car? = dev.openboxauto.Garage.current(a)) {
        val query = listOf(code, car?.effectiveMake.orEmpty(), car?.model.orEmpty()).filter { it.isNotEmpty() }.joinToString(" ")
        Diag.log("OBD: ricerca in rete del codice $code")
        val web = android.content.Intent(android.content.Intent.ACTION_WEB_SEARCH)
            .putExtra(android.app.SearchManager.QUERY, query)
        val ok = runCatching { a.startActivity(web) }.isSuccess || runCatching {
            a.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://www.google.com/search?q=" + android.net.Uri.encode(query))))
        }.isSuccess
        if (!ok) Toast.makeText(a, query, Toast.LENGTH_LONG).show()
    }

    // ---- scelta dei valori della scheda ----

    /** Da 2 a 4 valori per la scheda, nell'ordine dell'elenco. */
    fun chooseValues(a: Activity, onSaved: () -> Unit) {
        val current = ObdPrefs.values(a)
        val sup = Obd.state.supported
        // I valori rari e i dati PSA solo se quest'auto li da' (o se sono gia' scelti).
        val all = ObdPid.entries.filter { it in ObdPid.COMMON || it in current || sup?.contains(it.pid) == true }
        val checked = BooleanArray(all.size) { all[it] in current }
        val labels = all.map { p ->
            if (sup != null && p.pid !in sup) "${p.label} (${tr(R.string.obd_not_supported_short)})" else p.label
        }
        val dialog = AlertDialog.Builder(a)
            .setTitle(R.string.obd_values_dialog)
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(R.string.obd_save, null)
            .setNegativeButton(R.string.obd_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val chosen = all.filterIndexed { i, _ -> checked[i] }
                if (chosen.size !in ObdPrefs.MIN_VALUES..ObdPrefs.MAX_VALUES) {
                    Toast.makeText(a, tr(R.string.obd_values_count), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                // Si tiene l'ordine di prima, i nuovi in fondo.
                val ordered = current.filter { it in chosen } + chosen.filter { it !in current }
                ObdPrefs.setValues(a, ordered)
                Diag.log("OBD: valori della scheda ${ordered.joinToString(" ") { it.hex }}")
                onSaved()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    /** Stile del cruscotto OBD a tutto schermo: griglia di anteprime animate ([dev.openboxauto.car.StylePicker]). */
    fun chooseDashStyle(a: Activity, onChosen: (ObdDashStyle.Style) -> Unit) {
        val styles = ObdDashStyle.all
        dev.openboxauto.car.StylePicker.show(a, R.string.obd_dash_style_title, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == ObdDashStyle.get(a) },
            { c, i -> dev.openboxauto.car.StylePreviews.obdDash(c, styles[i].id) }) { which ->
            ObdDashStyle.set(a, styles[which].id)
            Diag.log("Cruscotto OBD: stile ${styles[which].id}")
            onChosen(styles[which])
        }
    }

    fun valuesLabel(a: Activity): String = ObdPrefs.values(a).joinToString(", ") { it.label }
}
