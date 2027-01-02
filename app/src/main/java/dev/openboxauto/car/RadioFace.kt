package dev.openboxauto.car

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.radio.Beat
import dev.openboxauto.radio.RadioBeat
import dev.openboxauto.radio.Station

/**
 * Cio' che si vede nella scheda «Radio» (e nella sua anteprima): il disegno dello stile, nome e brano, i comandi e tante
 * preferite quante ne stanno. In una scheda bassa le preferite stanno accanto ai comandi, in una alta hanno le loro file.
 */
internal class RadioFace(private val context: Context, private val style: RadioStyle.Style, beat: Beat = RadioBeat,
                         private val step: (Int) -> Unit = {}, private val toggle: () -> Unit = {}, private val pick: (Station) -> Unit = {},
                         private val back: () -> Unit = {}, private val live: () -> Unit = {}) {

    /** Che cosa mostrare. [back]: si puo' tornare indietro; [late]: non si e' in diretta. */
    class Now(val station: Station?, val name: String, val text: String, val on: Boolean, val playing: Boolean, val favorites: List<Station>,
              val back: Boolean = false, val late: Boolean = false)

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val fx = RadioFxView(context, style, beat)
    private val fake = beat !== RadioBeat
    private val art = StationArt(context, fake)
    private val name = TextView(context).apply { RadioUi.line(this, 16f, Color.WHITE, true) }
    private val sub = TextView(context).apply { RadioUi.line(this, 13f, 0xFFB4BDC9.toInt()) }
    private val play = RadioUi.button(context, R.drawable.ic_radio_play, R.string.radio_play, true, style.accent, card = true) { toggle() }
    private val previous = RadioUi.button(context, R.drawable.ic_radio_previous, R.string.radio_previous, card = true) { step(-1) }
    private val next = RadioUi.button(context, R.drawable.ic_radio_next, R.string.radio_next, card = true) { step(1) }
    private val rewind = RadioUi.button(context, R.drawable.ic_radio_back30, R.string.radio_back30, card = true) { back() }
    private val toLive = RadioUi.live(context, "LIVE", 13f) { live() }.also { RadioUi.live(it, true, style.accent, true) }
    private val controls = LinearLayout(context).apply { gravity = Gravity.CENTER }
    private val texts = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        addView(name)
        addView(sub)
    }
    private val stars = LinkedHashMap<Station, StationArt>()
    /** La disposizione di adesso; quando cambia si rifa' tutto. */
    private var shape: List<Any>? = null

    val view = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; clipChildren = !style.spreads }

    /** [w] e [h]: lo spazio in dp. */
    fun show(w: Int, h: Int, now: Now) {
        val tall = h >= TALL_DP
        val fit = when {
            !tall -> (w - (3 + (if (now.back) 1 else 0) + if (now.late) 1 else 0) * if (w < 300) 46 else 62) / 46
            w >= 300 -> w / 68
            else -> w / 52 * if (h >= 240) 2 else 1
        }
        val favorites = if (now.station == null) emptyList() else now.favorites.take(fit.coerceIn(0, 12))
        val wanted = listOf(w, h, now.station == null, favorites.map { it.id }, now.back, now.late)
        if (wanted != shape) { shape = wanted; build(w, tall, now, favorites) }
        name.text = now.name
        sub.text = now.text
        sub.maxLines = if (now.station == null) 3 else 1
        art.set(now.station)
        fx.set(now.station, now.playing, now.text)
        RadioUi.playing(play, now.on)
        for ((s, v) in stars) v.ring = if (s.id == now.station?.id) style.accent else 0
    }

    private fun build(w: Int, tall: Boolean, now: Now, favorites: List<Station>) {
        val commands = now.station != null
        for (v in listOf<View>(fx, art, texts, play, previous, next, rewind, toLive, controls)) (v.parent as? android.view.ViewGroup)?.removeView(v)
        view.removeAllViews()
        controls.removeAllViews()
        stars.clear()
        val classic = style.id == "classic"
        if (tall) {
            view.addView(fx, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(4) })
            view.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                if (!style.logo) addView(art, LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(10) })
                addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
            val names = w >= 300
            for (row in favorites.chunked((w / if (names) 68 else 52).coerceAtLeast(1))) view.addView(LinearLayout(context).apply {
                for (s in row) addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(star(s), LinearLayout.LayoutParams(dp(46), dp(46)))
                    if (names) addView(TextView(context).apply { RadioUi.line(this, 11f, 0xFFB4BDC9.toInt()); text = s.name; gravity = Gravity.CENTER })
                    setOnClickListener { pick(s) }
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
        } else {
            view.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = !style.spreads
                // Il display ha gia' il nome che scorre: si prende tutta la riga.
                val whole = style.id == "eighties" && commands
                if (classic) addView(fx, LinearLayout.LayoutParams(dp(46), dp(46)))
                else addView(fx, LinearLayout.LayoutParams(0, MATCH, 1f))
                if (!whole) addView(texts, LinearLayout.LayoutParams(0, WRAP, if (classic) 1f else 1.25f).apply { marginStart = dp(10) })
            }, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(4) })
        }
        if (!commands) return
        for (b in listOfNotNull(previous, play, next, rewind.takeIf { now.back }, toLive.takeIf { now.late })) controls.addView(b, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        if (!tall) for (s in favorites) controls.addView(star(s), LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginStart = dp(4) })
        view.addView(controls, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6) })
    }

    private fun star(s: Station) = StationArt(context, fake).apply {
        round = true
        set(s)
        contentDescription = s.name
        setOnClickListener { pick(s) }
        stars[s] = this
    }

    companion object {
        private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
        private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        /** Da questa altezza le preferite hanno le loro file. */
        private const val TALL_DP = 200

        /** Un po' di [b] dentro [a]. */
        private fun tint(a: Int, b: Int): Int {
            fun mix(s: Int) = ((a shr s and 0xFF) * 23 + (b shr s and 0xFF) * 2) / 25 shl s
            return 0xFF000000.toInt() or mix(16) or mix(8) or mix(0)
        }

        /** Il fondo del riquadro nello stile; [light] nella pagina col tema chiaro. */
        fun back(context: Context, style: RadioStyle.Style, light: Boolean = false) = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            if (light) intArrayOf(tint(Color.WHITE, Skin.accent(context)), Color.WHITE) else intArrayOf(tint(style.back, style.accent), style.back))
            .apply { cornerRadius = 18 * context.resources.displayMetrics.density }
    }
}
