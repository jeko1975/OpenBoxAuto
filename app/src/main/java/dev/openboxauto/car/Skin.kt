package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.view.WindowInsetsController
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.radio.Radio
import kotlin.math.pow

/**
 * I colori della pagina: scuri come sempre o, se lo si sceglie, chiari; e il colore dei comandi, quello dello stile o uno a scelta.
 * Gli stessi di OpenRadioTuner. I disegni degli stili restano com'erano, sul loro fondo scuro.
 */
internal object Skin {
    const val DARK = "dark"
    const val LIGHT = "light"
    const val AUTO = "auto"
    class Tint(val id: String, val label: Int, val color: Int)
    val TINTS = listOf(Tint("pink", R.string.radio_color_pink, 0xFFFF7FA8.toInt()), Tint("red", R.string.radio_color_red, 0xFFFF7B72.toInt()), Tint("orange", R.string.radio_color_orange, 0xFFFFA057.toInt()),
        Tint("yellow", R.string.radio_color_yellow, 0xFFFFCB52.toInt()), Tint("green", R.string.radio_color_green, 0xFF3DDC97.toInt()), Tint("teal", R.string.radio_color_teal, 0xFF45D3D6.toInt()),
        Tint("blue", R.string.radio_color_blue, 0xFF6FB1FF.toInt()), Tint("violet", R.string.radio_color_violet, 0xFFB79CFF.toInt()))

    fun theme(c: Context): String = LauncherPrefs.prefs(c).getString("radio_theme", DARK) ?: DARK
    fun tint(c: Context): Tint? = LauncherPrefs.prefs(c).getString("radio_color", null).let { id -> TINTS.firstOrNull { it.id == id } }
    fun set(c: Context, theme: String, tint: Tint?) { LauncherPrefs.prefs(c).edit().putString("radio_theme", theme).putString("radio_color", tint?.id).apply(); look(c); Radio.changed() }
    fun label(c: Context): String = c.getString(when (theme(c)) { LIGHT -> R.string.radio_theme_light; AUTO -> R.string.radio_theme_auto; else -> R.string.radio_theme_dark }) + " · " + c.getString(tint(c)?.label ?: R.string.radio_color_style)

    fun wantsLight(c: Context) = when (theme(c)) {
        LIGHT -> true
        AUTO -> c.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_NO
        else -> false
    }

    /** Uno per tutta l'app: lo usano la pagina e le finestre della radio, non la scheda del cruscotto, sempre scura. */
    var light = false
        private set
    private fun of(dark: Long, bright: Long) = (if (light) bright else dark).toInt()
    val text get() = of(0xFFFFFFFF, 0xFF151A21)
    val song get() = of(0xFFC8D0DA, 0xFF3C4653)
    val muted get() = of(0xFF9AA4B1, 0xFF5A6573)
    val page get() = of(0xFF0B0E12, 0xFFF1F3F6)
    val panel get() = of(0xFF1C222B, 0xFFFFFFFF)
    val chip get() = of(0xFF262E39, 0xFFE0E5EB)
    val held get() = of(0xFF2A333F, 0xFFD5DDE6)
    val soft get() = of(0x1CFFFFFF, 0x10000000)
    val ripple get() = of(0x40FFFFFF, 0x24000000)
    val warn get() = of(0xFFFFC45C, 0xFF9A5B00)
    /** Il fondo della stella sul logo. */
    val star get() = of(0x99000000, 0xE6FFFFFF)
    val strong get() = of(0xFFE6EBF2, 0xFF2A333F)
    /** Le scritte sul colore dei comandi. */
    val ink get() = of(0xFF1A1016, 0xFFFFFFFF)

    /** Il colore dei comandi. */
    fun accent(c: Context) = tone(tint(c)?.color ?: RadioStyle.tuner(c).accent)

    /** Nel tema chiaro un colore si scurisce finche' sul bianco si legge. */
    fun tone(color: Int) = if (light) readable(color) else color

    /** Contrasto col bianco di almeno 4,5. */
    fun readable(color: Int): Int {
        var k = 1.0
        while (true) {
            fun part(s: Int) = ((color shr s and 0xFF) * k).toInt()
            fun line(v: Int) = (v / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            if (1.05 / (0.2126 * line(part(16)) + 0.7152 * line(part(8)) + 0.0722 * line(part(0)) + 0.05) >= 4.5) return 0xFF000000.toInt() or (part(16) shl 16) or (part(8) shl 8) or part(0)
            k -= 0.04
        }
    }

    /** Rilegge il tema scelto: all'apertura della pagina e di ogni finestra. */
    fun look(c: Context) { light = wantsLight(c) }

    /** In auto: righe piu' alte e scritte piu' grandi. */
    fun car(a: Activity) = CarPaneState.displayIdOf(a) > 0

    /** Una finestra della radio, chiara o scura. Le viste che prendono i colori dal tema vanno fatte col suo contesto. */
    fun dialog(a: Activity): AlertDialog.Builder {
        look(a)
        return if (!light) AlertDialog.Builder(a) else AlertDialog.Builder(a, if (car(a)) R.style.Theme_OpenBox_Dialog_Light_Car else R.style.Theme_OpenBox_Dialog_Light)
    }

    /** Con lo schermo diviso di Android Auto la finestra sta al centro della parte che si vede. */
    fun place(a: Activity, dialog: AlertDialog): AlertDialog {
        val shift = CarPaneState.hidden(CarPaneState.displayIdOf(a)).let { (l, r) -> (l - r) / 2 }
        if (shift != 0) dialog.window?.let { w -> w.attributes = w.attributes.apply { x = shift } }
        return dialog
    }

    /** Sul telefono le barre prendono il colore della pagina. Dopo setContentView. */
    @Suppress("DEPRECATION")
    fun bars(a: Activity) {
        a.window.statusBarColor = page
        a.window.navigationBarColor = page
        if (!light) return
        if (android.os.Build.VERSION.SDK_INT >= 30) (WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS).let { a.window.insetsController?.setSystemBarsAppearance(it, it) }
        else a.window.decorView.run { systemUiVisibility = systemUiVisibility or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR }
    }
}

/** Mostra la finestra nella parte che si vede. */
internal fun AlertDialog.Builder.open(a: Activity): AlertDialog = Skin.place(a, show())
