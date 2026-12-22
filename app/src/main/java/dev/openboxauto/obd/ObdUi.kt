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
     * Dettagli (tocco sulla scheda): tutti i valori supportati, spia del motore e codici di
     * errore memorizzati. Solo lettura: i codici si cancellano solo dal cruscotto sull'auto.
     */
    fun showDetails(a: Activity) {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(4), dp(24), dp(8))
        }
        val tag = "dettagli@${System.identityHashCode(box)}"
        val update = { fillDetails(a, box) }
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
                Obd.requestDtcs()
            }
        }
        dialog.setOnDismissListener {
            Obd.removeListener(update)
            Obd.release(tag)
        }
        Obd.addListener(update)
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
            val missing = ObdPid.entries.filter { it.pid !in sup }
            if (missing.isNotEmpty()) box.addView(text(tr(R.string.obd_unsupported,
                missing.joinToString(", ") { it.label }), OFF, 12f).apply { setPadding(0, dp(4), 0, 0) })
        }

        heading(tr(R.string.obd_details_dtcs))
        s.mil?.let {
            row(tr(R.string.obd_mil), tr(if (it) R.string.obd_mil_on else R.string.obd_mil_off), if (it) WAIT else OK)
        }
        val codes = s.dtcs
        when {
            s.dtcReading && s.status == Obd.Status.CONNECTED -> box.addView(text(tr(R.string.obd_dtc_reading), OFF, 14f))
            s.status != Obd.Status.CONNECTED && codes == null -> box.addView(text(tr(R.string.obd_dtc_wait), OFF, 14f))
            s.dtcFailed -> box.addView(text(tr(R.string.obd_dtc_failed), BAD, 14f))
            codes == null -> box.addView(text(tr(R.string.obd_dtc_wait), OFF, 14f))
            codes.isEmpty() -> box.addView(text(tr(R.string.obd_dtc_none), OK, 15f))
            else -> {
                codes.forEach { c ->
                    box.addView(LinearLayout(a).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, dp(4), 0, dp(4))
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { searchCode(a, c) }
                        addView(text(c, WAIT, 18f, true).apply { typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) })
                        ObdDtcInfo.describe(c)?.let { addView(text(it, Color.WHITE, 13f)) }
                    })
                }
                box.addView(text(tr(R.string.obd_dtc_tap), OFF, 12f).apply { setPadding(0, dp(4), 0, 0) })
            }
        }
        box.addView(text(tr(R.string.obd_read_only), OFF, 12f).apply { setPadding(0, dp(12), 0, 0) })
    }

    /**
     * Cerca il codice in rete con marca e modello (i codici del costruttore cambiano da marca a
     * marca). Il telaio non va nella ricerca.
     */
    private fun searchCode(a: Activity, code: String) {
        val query = listOf(code, ObdVehicle.effectiveMake(a), ObdVehicle.model(a)).filter { it.isNotEmpty() }.joinToString(" ")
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
        val all = ObdPid.entries
        val current = ObdPrefs.values(a)
        val checked = BooleanArray(all.size) { all[it] in current }
        val sup = Obd.state.supported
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

    /** Stile del cruscotto OBD a tutto schermo, con la spiegazione sotto ogni nome. */
    fun chooseDashStyle(a: Activity, onChosen: (ObdDashStyle.Style) -> Unit) {
        val styles = ObdDashStyle.all
        val items = styles.map { st ->
            android.text.SpannableString("${st.label}\n${st.hint}").apply {
                val from = st.label.length + 1
                setSpan(android.text.style.RelativeSizeSpan(0.8f), from, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(android.text.style.ForegroundColorSpan(OFF), from, length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        AlertDialog.Builder(a)
            .setTitle(R.string.obd_dash_style_title)
            .setSingleChoiceItems(items.toTypedArray<CharSequence>(), styles.indexOfFirst { it.id == ObdDashStyle.get(a) }) { d, which ->
                ObdDashStyle.set(a, styles[which].id)
                Diag.log("Cruscotto OBD: stile ${styles[which].id}")
                onChosen(styles[which])
                d.dismiss()
            }
            .setNegativeButton(R.string.obd_cancel, null)
            .show()
    }

    fun valuesLabel(a: Activity): String = ObdPrefs.values(a).joinToString(", ") { it.label }
}
