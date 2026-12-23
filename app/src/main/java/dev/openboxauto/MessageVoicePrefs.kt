package dev.openboxauto

import android.content.Context

/** Impostazioni di «Leggere e rispondere a voce». Nel backup come le altre: ci sono solo scelte e risposte pronte. */
object MessageVoicePrefs {
    private const val KEY_ON = "msg_voice"
    private const val KEY_AUTO = "msg_voice_auto"
    private const val KEY_NAME = "msg_voice_only_name"
    private const val KEY_QUICK = "msg_voice_quick_"
    private val QUICK = listOf(R.string.msgv_quick_1, R.string.msgv_quick_2, R.string.msgv_quick_3)

    private fun prefs(c: Context) = LauncherPrefs.prefs(c)

    /** Pulsanti Leggi e Rispondi sulla striscia. */
    fun on(c: Context) = prefs(c).getBoolean(KEY_ON, true)
    /** I messaggi si leggono appena arrivano. */
    fun auto(c: Context) = on(c) && prefs(c).getBoolean(KEY_AUTO, false)
    fun autoChosen(c: Context) = prefs(c).getBoolean(KEY_AUTO, false)
    /** Ad alta voce solo chi scrive. */
    fun onlyName(c: Context) = prefs(c).getBoolean(KEY_NAME, false)

    fun setOn(c: Context, v: Boolean) = set(c, KEY_ON, v)
    fun setAuto(c: Context, v: Boolean) = set(c, KEY_AUTO, v)
    fun setOnlyName(c: Context, v: Boolean) = set(c, KEY_NAME, v)

    private fun set(c: Context, key: String, v: Boolean) {
        prefs(c).edit().putBoolean(key, v).apply()
        Diag.log("Messaggi a voce: $key ${if (v) "acceso" else "spento"}")
    }

    /** Le tre risposte pronte come si modificano: quelle di base finche' non si cambiano, vuota = tolta. */
    fun quickFields(c: Context): List<String> = QUICK.mapIndexed { i, r -> prefs(c).getString(KEY_QUICK + i, null) ?: c.getString(r) }

    /** Quelle da mostrare in auto. */
    fun quick(c: Context): List<String> = quickFields(c).map { it.trim() }.filter { it.isNotEmpty() }

    /** Null = tornano quelle di base (che seguono la lingua). Una uguale a quella di base non si salva. */
    fun setQuick(c: Context, list: List<String>?) {
        val e = prefs(c).edit()
        QUICK.forEachIndexed { i, r ->
            val t = list?.getOrNull(i)?.trim()
            if (t == null || t == c.getString(r)) e.remove(KEY_QUICK + i) else e.putString(KEY_QUICK + i, t.take(MAX_QUICK))
        }
        e.apply()
    }

    fun describe(c: Context): String = c.getString(when {
        !on(c) -> R.string.msgv_row_off
        auto(c) -> R.string.msgv_row_auto
        else -> R.string.msgv_row_on
    })

    const val MAX_QUICK = 120
}
