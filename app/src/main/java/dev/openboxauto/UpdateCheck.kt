package dev.openboxauto

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Controllo degli aggiornamenti sulle Release di GitHub (`releases/latest` del repository).
 * Spento di base: si accende in Diagnosi con «Cerca aggiornamenti». Acceso, controlla al
 * massimo una volta al giorno all'apertura dell'app; non scarica nulla da solo, apre solo la
 * pagina della release nel browser.
 *
 * Se la risposta non arriva (rete, limiti di GitHub) o non c'e' nessuna release il risultato e'
 * [Result.Unavailable]; l'app distingue i due casi con [Result.Unavailable.noRelease].
 */
object UpdateCheck {

    const val REPO = "jeko1975/OpenBoxAuto"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val KEY_ON = "update_check_on"
    private const val KEY_LAST = "update_check_last"
    private const val DAY_MS = 24 * 3600 * 1000L

    sealed class Result {
        class Newer(val version: String, val url: String) : Result()
        object UpToDate : Result()
        /** Controllo senza esito: [code] e' la risposta HTTP di GitHub, 0 se non e' arrivata. */
        class Unavailable(val code: Int) : Result() {
            /** Vero solo se GitHub ha risposto che non c'e' nessuna release (404). */
            val noRelease get() = code == 404
        }
    }

    fun enabled(context: Context) = LauncherPrefs.prefs(context).getBoolean(KEY_ON, false) && !InstallSource.reallyFromPlay(context)

    fun setEnabled(context: Context, on: Boolean) {
        LauncherPrefs.prefs(context).edit().putBoolean(KEY_ON, on).apply()
    }

    /** Vero se e' acceso e l'ultimo controllo ha piu' di un giorno. */
    fun due(context: Context): Boolean = enabled(context) &&
        System.currentTimeMillis() - LauncherPrefs.prefs(context).getLong(KEY_LAST, 0) > DAY_MS

    /** Chiede l'ultima release a GitHub. Bloccante: chiamarla da un thread. */
    fun check(context: Context): Result {
        LauncherPrefs.prefs(context).edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
        return try {
            val conn = (URL(API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "OpenBoxAuto/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code != 200) {
                conn.disconnect()
                Diag.log("Aggiornamenti: GitHub risponde $code${if (code == 404) " (nessuna release)" else ""}")
                return Result.Unavailable(code)
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            conn.disconnect()
            val tag = json.getString("tag_name").removePrefix("v")
            val url = json.optString("html_url", "https://github.com/$REPO/releases/latest")
            if (newer(tag, BuildConfig.VERSION_NAME)) {
                Diag.log("Aggiornamenti: nuova versione $tag (installata ${BuildConfig.VERSION_NAME})")
                Result.Newer(tag, url)
            } else {
                Diag.log("Aggiornamenti: ${BuildConfig.VERSION_NAME} e' l'ultima ($tag)")
                Result.UpToDate
            }
        } catch (t: Throwable) {
            Diag.error("aggiornamenti", t)
            Result.Unavailable(0)
        }
    }

    /** "0.19.0" > "0.18.2"? Confronto numerico parte per parte; il resto dopo "-" si ignora. */
    fun newer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
