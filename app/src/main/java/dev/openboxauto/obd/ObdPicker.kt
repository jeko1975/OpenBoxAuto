package dev.openboxauto.obd

import android.app.Activity
import android.app.AlertDialog
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import dev.openboxauto.R
import dev.openboxauto.tr

/**
 * Scelta da un elenco lungo con una casella di ricerca sopra (marche, modelli): si filtra per
 * parte del nome, prima quelli che iniziano con il testo. Con [allowFree] il testo scritto si
 * puo' usare anche se non e' nell'elenco («Usa "Starray"»): gli elenchi non sono mai completi.
 */
object ObdPicker {

    /** Per aggiornare l'elenco o il titolo dopo l'apertura (modelli arrivati dalla rete). */
    class Handle(val setItems: (List<String>) -> Unit, val setTitle: (String) -> Unit, val isShowing: () -> Boolean)

    /**
     * [none] = voce fissa in cima che toglie la scelta (onPick riceve null).
     */
    fun show(
        a: Activity,
        title: String,
        items: List<String>,
        allowFree: Boolean,
        none: String?,
        onPick: (String?) -> Unit,
    ): Handle {
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        var all = items
        val shown = mutableListOf<Pair<String?, String>>() // valore (null = nessuno), riga
        val adapter = ArrayAdapter<String>(a, android.R.layout.simple_list_item_1, mutableListOf())
        val search = EditText(a).apply {
            hint = tr(R.string.obd_search_hint)
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        }
        fun refresh() {
            val q = search.text.toString().trim()
            shown.clear()
            if (q.isEmpty() && none != null) shown += null to none
            val matches = all.filter { q.isEmpty() || it.contains(q, ignoreCase = true) }
                .sortedBy { !it.startsWith(q, ignoreCase = true) } // stabile: resta l'ordine alfabetico
            matches.forEach { shown += it to it }
            // In fondo: chi scrive per cercare tocca di solito una voce dell'elenco.
            if (allowFree && q.isNotEmpty() && matches.none { it.equals(q, ignoreCase = true) }) {
                shown += q to tr(R.string.obd_use_typed, q)
            }
            adapter.clear()
            adapter.addAll(shown.map { it.second })
        }
        val list = ListView(a).apply { this.adapter = adapter }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), 0)
            addView(search, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(320)))
        }
        val dialog = AlertDialog.Builder(a)
            .setTitle(title)
            .setView(box)
            .setNegativeButton(R.string.obd_cancel, null)
            .create()
        list.setOnItemClickListener { _, _, pos, _ ->
            val value = shown.getOrNull(pos) ?: return@setOnItemClickListener
            dialog.dismiss()
            onPick(value.first)
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        })
        refresh()
        dialog.show()
        return Handle(
            setItems = { all = it; refresh() },
            setTitle = { dialog.setTitle(it) },
            isShowing = { dialog.isShowing },
        )
    }
}
