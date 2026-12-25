package dev.openboxauto.car

import android.content.Context
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.tr

/** Stili della scheda «Chiamate», per l'auto e per la dashboard del telefono. Li disegna [CallsFace]. */
object CallsStyle {
    const val KEY = "calls_style"

    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("circles", R.string.calls_style_circles, R.string.calls_style_circles_hint),
        Style("tiles", R.string.calls_style_tiles, R.string.calls_style_tiles_hint),
        Style("list", R.string.calls_style_list, R.string.calls_style_list_hint),
        Style("first", R.string.calls_style_first, R.string.calls_style_first_hint),
    )

    /** Un valore sconosciuto torna al primo. */
    fun get(context: Context): String = LauncherPrefs.prefs(context).getString(KEY, null).let { id -> if (all.any { it.id == id }) id!! else all[0].id }

    fun set(context: Context, id: String) = LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()

    fun label(context: Context): String = all.first { it.id == get(context) }.label
}
