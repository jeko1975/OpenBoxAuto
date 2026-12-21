package dev.openboxauto

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences

/**
 * Avvio automatico delle app quando si collega l'auto (come Ottocast P3, che all'accensione
 * entra subito nell'interfaccia). Tre modalita':
 * - spento (predefinito): ogni riquadro parte dalla sua schermata iniziale;
 * - app scelte: un'app per il riquadro sinistro (o lo schermo intero) e, facoltativa, una per
 *   il riquadro destro; se c'e' quella di destra lo schermo si divide;
 * - ultime app usate: riapre le ultime app avviate in ciascun riquadro nella sessione
 *   precedente, con lo schermo diviso o intero com'era.
 *
 * Le app sono componenti "pacchetto/classe", come in [LauncherPrefs]. File di preferenze a
 * parte: il launcher dell'auto si ridisegna a ogni modifica delle preferenze "openbox", e qui
 * si scrive a ogni app aperta.
 */
object AutoStartPrefs {

    const val OFF = 0
    const val CHOSEN = 1
    const val LAST = 2

    private const val PREFS = "openbox_autostart"
    private const val KEY_MODE = "mode"
    private const val KEY_LEFT = "left"
    private const val KEY_RIGHT = "right"
    private const val KEY_LAST_LEFT = "last_left"
    private const val KEY_LAST_RIGHT = "last_right"
    private const val KEY_LAST_SPLIT = "last_split"

    /** Cosa aprire all'avvio: [right] e' null se nel riquadro destro basta il launcher. */
    class Plan(val left: String?, val right: String?, val split: Boolean)

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun mode(context: Context): Int =
        prefs(context).getInt(KEY_MODE, OFF).takeIf { it in OFF..LAST } ?: OFF

    fun chosenLeft(context: Context): String? = prefs(context).getString(KEY_LEFT, null)
    fun chosenRight(context: Context): String? = prefs(context).getString(KEY_RIGHT, null)

    fun save(context: Context, mode: Int, left: String?, right: String?) {
        prefs(context).edit()
            .putInt(KEY_MODE, mode)
            .putString(KEY_LEFT, left)
            .putString(KEY_RIGHT, right)
            .apply()
    }

    // ---- ultime app usate ----

    /** Un'app e' stata aperta nel riquadro [pane] (0 = sinistro o intero, 1 = destro). */
    fun recordLaunch(context: Context, pane: Int, component: String) {
        prefs(context).edit().putString(if (pane == 1) KEY_LAST_RIGHT else KEY_LAST_LEFT, component).apply()
    }

    /**
     * Schermo diviso o intero. Il riquadro destro nuovo parte dal launcher, quindi la sua ultima
     * app si dimentica: altrimenti alla sessione dopo riaprirebbe un'app di prima.
     */
    fun recordSplit(context: Context, split: Boolean) {
        val e = prefs(context).edit().putBoolean(KEY_LAST_SPLIT, split)
        if (split) e.remove(KEY_LAST_RIGHT)
        e.apply()
    }

    fun lastLeft(context: Context): String? = prefs(context).getString(KEY_LAST_LEFT, null)
    fun lastRight(context: Context): String? = prefs(context).getString(KEY_LAST_RIGHT, null)
    fun lastSplit(context: Context): Boolean = prefs(context).getBoolean(KEY_LAST_SPLIT, false)

    // ---- piano dell'avvio ----

    /** Cosa fare alla sessione dell'auto, o null se l'avvio automatico e' spento o vuoto. */
    fun plan(context: Context): Plan? {
        val plan = when (mode(context)) {
            CHOSEN -> {
                val right = chosenRight(context)?.takeIf { isInstalled(context, it) }
                Plan(chosenLeft(context)?.takeIf { isInstalled(context, it) }, right, right != null)
            }
            LAST -> {
                val split = lastSplit(context)
                Plan(
                    lastLeft(context)?.takeIf { isInstalled(context, it) },
                    if (split) lastRight(context)?.takeIf { isInstalled(context, it) } else null,
                    split,
                )
            }
            else -> null
        }
        return plan?.takeIf { it.left != null || it.right != null || it.split }
    }

    /** L'app esiste ancora (potrebbe essere stata disinstallata dopo la scelta). */
    fun isInstalled(context: Context, component: String): Boolean {
        val cn = ComponentName.unflattenFromString(component) ?: return false
        return runCatching { context.packageManager.getActivityInfo(cn, 0) }.isSuccess
    }

    /** Nome dell'app, o il componente se non c'e' piu'. */
    fun label(context: Context, component: String?): String {
        if (component == null) return context.getString(R.string.setup_autostart_none)
        val cn = ComponentName.unflattenFromString(component) ?: return component
        val pm = context.packageManager
        return runCatching { pm.getActivityInfo(cn, 0).loadLabel(pm).toString() }
            .getOrDefault(cn.packageName)
    }

    /** Riepilogo della scelta, per il pulsante sul telefono. */
    fun describe(context: Context): String = when (mode(context)) {
        CHOSEN -> {
            val right = chosenRight(context)
            if (right == null) context.getString(R.string.setup_autostart_desc_one, label(context, chosenLeft(context)))
            else context.getString(R.string.setup_autostart_desc_two, label(context, chosenLeft(context)), label(context, right))
        }
        LAST -> context.getString(R.string.setup_autostart_desc_last)
        else -> context.getString(R.string.setup_autostart_desc_off)
    }

    /** Cosa riaprira' "ultime app usate", per la finestra di scelta. */
    fun describeLast(context: Context): String {
        val home = context.getString(R.string.setup_autostart_home)
        val left = lastLeft(context)?.let { label(context, it) } ?: home
        if (!lastSplit(context)) return context.getString(R.string.setup_autostart_next_full, left)
        val right = lastRight(context)?.let { label(context, it) } ?: home
        return context.getString(R.string.setup_autostart_next_split, left, right)
    }
}
