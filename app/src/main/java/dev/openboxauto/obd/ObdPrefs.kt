package dev.openboxauto.obd

import android.content.Context
import dev.openboxauto.LauncherPrefs

/**
 * Scelte della scheda OBD: adattatore ([ObdSource], con il nome per mostrarlo) e i valori
 * grandi della scheda (da 2 a 4 PID, nell'ordine).
 */
object ObdPrefs {
    const val KEY_SOURCE = "obd_source"
    const val KEY_NAME = "obd_source_name"
    const val KEY_VALUES = "obd_values"
    const val MIN_VALUES = 2
    const val MAX_VALUES = 4

    private val DEFAULT_VALUES = listOf(ObdPid.SPEED, ObdPid.RPM, ObdPid.COOLANT, ObdPid.FUEL)

    private fun prefs(context: Context) = LauncherPrefs.prefs(context)

    fun source(context: Context): ObdSource = ObdSource.parse(prefs(context).getString(KEY_SOURCE, null))

    fun sourceName(context: Context): String = prefs(context).getString(KEY_NAME, null).orEmpty()

    fun setSource(context: Context, source: ObdSource, name: String) {
        prefs(context).edit().putString(KEY_SOURCE, source.key).putString(KEY_NAME, name).apply()
        Obd.sourceChanged()
    }

    fun values(context: Context): List<ObdPid> {
        val saved = prefs(context).getString(KEY_VALUES, null) ?: return DEFAULT_VALUES
        return saved.split(",").mapNotNull { ObdPid.ofHex(it) }.distinct().take(MAX_VALUES)
            .takeIf { it.size >= MIN_VALUES } ?: DEFAULT_VALUES
    }

    fun setValues(context: Context, values: List<ObdPid>) {
        prefs(context).edit().putString(KEY_VALUES, values.joinToString(",") { it.hex }).apply()
    }

    fun isObdKey(key: String?) = key == KEY_SOURCE || key == KEY_NAME || key == KEY_VALUES
}
