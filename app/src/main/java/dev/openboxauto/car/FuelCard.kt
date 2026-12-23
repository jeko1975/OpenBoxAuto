package dev.openboxauto.car

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.obd.FuelCalc
import dev.openboxauto.obd.FuelData
import dev.openboxauto.obd.FuelUnit
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.tr
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Stili della scheda "Consumi", scelti da Configura sulla scheda (valgono per l'auto e per la
 * dashboard del telefono). Tutti disegnati da [FuelView].
 */
object FuelStyle {
    const val KEY = "fuel_style"

    /** Colore della scheda: azzurro petrolio, distinto da OBD (arancio) e Viaggio (lime). */
    const val ACCENT = 0xFF26D0CE.toInt()

    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("numbers", R.string.fuel_style_numbers, R.string.fuel_style_numbers_hint),
        Style("bar", R.string.fuel_style_bar, R.string.fuel_style_bar_hint),
        Style("chart", R.string.fuel_style_chart, R.string.fuel_style_chart_hint),
    )

    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "numbers"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label
}

/**
 * Scheda «Consumi» del cruscotto: consumo istantaneo e medio del viaggio, litri usati,
 * autonomia e costo, dall'adattatore OBD ([FuelData]). Senza adattatore dice come collegarlo,
 * come la scheda OBD.
 *
 * Come [ObdCard] chiede i dati a [Obd] solo mentre e' visibile; il viaggio dei consumi invece
 * lo conta la sessione dell'auto ([dev.openboxauto.obd.FuelTrip]) anche a scheda nascosta.
 * Il cruscotto chiama [update] ogni secondo.
 */
class FuelCard(private val activity: Activity, val view: LinearLayout, private val phone: Boolean) {

    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val status = TextView(activity).apply {
        textSize = 12f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val hint = TextView(activity).apply {
        textSize = 13f
        setTextColor(ObdUi.OFF)
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
    }
    private val drawn = FuelView(activity, FuelStyle.get(activity))
    private val tag = "consumi@${System.identityHashCode(this)}"
    private val listener: () -> Unit = { update() }
    private var active = false
    private var pidsFor: Set<Int>? = null

    init {
        view.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })
        view.addView(drawn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        view.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // Sonda invisibile: sa se la scheda e' davvero sullo schermo (anche la finestra).
        view.addView(object : View(activity) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                setActive(isVisible)
            }
            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow()
                setActive(false)
            }
        }, LinearLayout.LayoutParams(0, 0))
        update()
    }

    private fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        if (on) { Obd.addListener(listener); acquire(); update() }
        else { Obd.removeListener(listener); Obd.release(tag) }
    }

    private fun acquire() {
        pidsFor = Obd.state.supported
        Obd.acquire(tag, pids = FuelCalc.wantedPids(activity, pidsFor))
    }

    fun update() {
        val s = Obd.state
        if (active && s.supported != pidsFor) acquire()
        val car = FuelCalc.car(activity, s)
        val advice = when {
            s.status == Obd.Status.NOT_SET -> activity.getString(if (phone) R.string.obd_hint_choose_here else R.string.obd_hint_choose_phone)
            s.status == Obd.Status.NO_PERMISSION -> activity.getString(R.string.obd_hint_permission)
            s.status == Obd.Status.CONNECTED && FuelCalc.method(s.supported, car.cc) == FuelCalc.Method.NONE ->
                activity.getString(if (FuelCalc.needsDisplacement(s.supported, car.cc)) R.string.fuel_hint_cc else R.string.fuel_hint_no_data)
            else -> null
        }
        if (advice != null) {
            status.visibility = View.GONE
            drawn.visibility = View.GONE
            hint.visibility = View.VISIBLE
            hint.text = advice
            return
        }
        hint.visibility = View.GONE
        drawn.visibility = View.VISIBLE
        // Stato del collegamento solo finche' non e' collegato: dopo parlano i numeri.
        if (s.status == Obd.Status.CONNECTED) status.visibility = View.GONE
        else {
            val (text, color) = ObdUi.status(s)
            status.visibility = View.VISIBLE
            status.text = "●  $text"
            status.setTextColor(color)
        }
        if (active) dev.openboxauto.obd.FuelPrices.refreshIfDue(activity)
        drawn.set(FuelData.of(activity, s))
    }
}

/**
 * Scheda Consumi disegnata:
 * - Numeri: il consumo istantaneo grande, accanto (o sotto) media, litri, autonomia e costo;
 * - Barra istantanea: il consumo su una barra dal verde al rosso, con la tacca della media;
 * - Grafico del viaggio: il consumo intervallo per intervallo ([dev.openboxauto.obd.FuelTrip]),
 *   con la linea della media.
 * Il numero istantaneo e la barra scorrono verso la lettura nuova invece di saltare.
 */
class FuelView(context: Context, private val kind: String) : View(context) {

    private val d = resources.displayMetrics.density
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val rect = RectF()
    private val path = Path()
    private val light = Typeface.create("sans-serif-light", Typeface.NORMAL)
    private val condensed = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    private val bold = Typeface.DEFAULT_BOLD

    private var data: FuelData? = null
    /** Valore istantaneo mostrato (l/100 km o l/h), che corre verso quello vero. */
    private var shown: Double? = null
    private var anim: ValueAnimator? = null

    fun set(f: FuelData) {
        val old = data
        data = f
        val target = target(f)
        val from = shown
        val sameKind = old != null && (old.nowL100 != null) == (f.nowL100 != null)
        if (target == null || from == null || !sameKind || !isAttachedToWindow || CarScreen.hides(this)) {
            anim?.cancel(); shown = target; invalidate(); return
        }
        if (target == from) { invalidate(); return }
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            interpolator = DecelerateInterpolator()
            addUpdateListener { a -> shown = from + (target - from) * (a.animatedValue as Float); invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    private fun target(f: FuelData): Double? = f.nowL100 ?: f.nowLph

    // ---- testi ----

    private fun num(v: Double, decimals: Int = 1): String = String.format(Locale.getDefault(), "%.${decimals}f", v)

    /** Valore istantaneo nell'unita' scelta, e la sua unita' (l/h da fermi). */
    private fun nowText(f: FuelData): Pair<String, String> {
        val v = shown
        return when {
            v == null -> "--" to f.unit.economyLabel
            f.nowL100 != null -> economy(f.unit, v) to f.unit.economyLabel
            // Al minimo sono circa 0,2 gal/h: con un decimale solo il numero non si muoverebbe mai.
            else -> num(f.unit.volume(v), if (f.unit.miles) 2 else 1) to f.unit.perHourLabel
        }
    }

    private fun economy(u: FuelUnit, l100: Double): String {
        val e = u.economy(l100)
        return num(e, if (e >= 100) 0 else 1)
    }

    private fun avgText(f: FuelData): String = f.trip.avgL100?.let { "${economy(f.unit, it)} ${f.unit.economyLabel}" } ?: "—"
    /** Con la stima corretta sui pieni lo si dice: "Media corretta". */
    private fun avgLabel(f: FuelData): String = tr(if (f.corrected) R.string.refuel_avg_corrected else R.string.fuel_avg)
    private fun usedText(f: FuelData): String = "${num(f.unit.volume(f.trip.liters), 2)} ${f.unit.volumeLabel}"
    private fun rangeText(f: FuelData): String = f.rangeKm?.let { "${num(f.unit.distance(it), 0)} ${f.unit.distanceLabel}" }
        ?: f.levelPct?.let { "${num(it, 0)} %" } ?: "—"
    /** Senza capacita' del serbatoio (o senza media) non c'e' autonomia: si mostra il livello, e lo si dice. */
    private fun rangeLabel(f: FuelData): String =
        tr(if (f.rangeKm == null && f.levelPct != null) R.string.obd_pid_fuel else R.string.fuel_range)
    private fun costText(f: FuelData): String = f.cost?.let { dev.openboxauto.obd.FuelPrefs.money(it, f.priceDay != null) } ?: tr(R.string.fuel_cost_unset)
    /** Col prezzo del MIMIT il nome dice di che giorno e': "Costo · 21/12". */
    private fun costLabel(f: FuelData): String =
        tr(R.string.fuel_cost) + (f.priceDay?.let { " · ${dev.openboxauto.obd.FuelPrefs.shortDay(it)}" } ?: "")
    private fun distText(f: FuelData): String = "${num(f.unit.distance(f.trip.meters / 1000), 1)} ${f.unit.distanceLabel}"

    /** Colore del consumo rispetto alla media (o a valori tipici senza media): verde, ambra, rosso. */
    private fun tint(l100: Double?, avg: Double?): Int {
        l100 ?: return ObdUi.OFF
        val ref = avg ?: 7.0
        return when { l100 <= ref * 1.05 -> GOOD; l100 <= ref * 1.35 -> AMBER; else -> BAD }
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = 7 * d) {
        if (maxW <= 0 || s.isEmpty()) return
        text.typeface = face; text.textAlign = align; text.color = color; text.textSize = size
        val w = text.measureText(s)
        // Un filo meno del giusto: la larghezza non scala esatta e i puntini mangiavano l'ultima cifra.
        if (w > maxW && w > 0) text.textSize = max(minSize, size * maxW / w * 0.97f)
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    /** Numero grande con l'unita' piccola accanto, adattati a [maxW]; restituisce la larghezza usata. */
    private fun bigValue(c: Canvas, value: String, unit: String, x: Float, baseY: Float, size: Float, maxW: Float, color: Int,
                         align: Paint.Align = Paint.Align.LEFT): Float {
        text.typeface = light; text.textSize = size
        val vw = text.measureText(value)
        text.typeface = Typeface.DEFAULT; text.textSize = size * 0.36f
        val uw = text.measureText(" $unit")
        val k = if (vw + uw > maxW) maxW / (vw + uw) else 1f
        val total = (vw + uw) * k
        val x0 = when (align) { Paint.Align.CENTER -> x - total / 2; Paint.Align.RIGHT -> x - total; else -> x }
        text.textAlign = Paint.Align.LEFT
        text.typeface = light; text.textSize = size * k; text.color = color
        c.drawText(value, x0, baseY, text)
        text.typeface = Typeface.DEFAULT; text.textSize = size * 0.36f * k; text.color = ObdUi.OFF
        c.drawText(" $unit", x0 + vw * k, baseY, text)
        return total
    }

    /** Valore e nome uno sotto l'altro, in [r]. */
    private fun stat(c: Canvas, r: RectF, label: String, value: String, valueColor: Int = Color.WHITE, align: Paint.Align = Paint.Align.LEFT) {
        val vs = min(15 * d, r.height() * 0.5f)
        val ls = min(10 * d, r.height() * 0.32f)
        val x = when (align) { Paint.Align.CENTER -> r.centerX(); Paint.Align.RIGHT -> r.right; else -> r.left }
        val top = r.centerY() - (vs + ls * 1.2f) / 2
        line(c, value, x, top + vs * 0.92f, vs, r.width(), valueColor, bold, align)
        line(c, label, x, top + vs + ls * 1.15f, ls, r.width(), ObdUi.OFF, Typeface.DEFAULT, align)
    }

    override fun onDraw(c: Canvas) {
        val f = data ?: return
        if (width < 20 || height < 20) return
        when (kind) {
            "bar" -> drawBar(c, f)
            "chart" -> drawChart(c, f)
            else -> drawNumbers(c, f)
        }
    }

    // ---- Numeri ----

    private fun drawNumbers(c: Canvas, f: FuelData) {
        val w = width.toFloat()
        val h = height.toFloat()
        val (v, u) = nowText(f)
        val color = if (f.nowL100 != null) tint(shown, f.trip.avgL100).let { if (it == ObdUi.OFF) Color.WHITE else it } else Color.WHITE
        val stats = listOf(
            avgLabel(f) to avgText(f), tr(R.string.fuel_used) to usedText(f),
            rangeLabel(f) to rangeText(f), costLabel(f) to costText(f),
        )
        if (w >= h * 1.5f) {
            // Largo: il consumo a sinistra, le quattro righe a destra.
            val leftW = w * 0.48f
            val big = min(h * 0.46f, 44 * d)
            val labelS = min(10.5f * d, h * 0.13f)
            val blockH = big + labelS * 1.6f
            val baseY = (h - blockH) / 2 + big * 0.85f
            bigValue(c, v, u, 0f, baseY, big, leftW - 6 * d, color)
            line(c, tr(R.string.fuel_now), 0f, baseY + labelS * 1.7f, labelS, leftW, ObdUi.OFF)
            val rowH = min(h / 4, 30 * d)
            val top = (h - rowH * 4) / 2
            val size = min(12.5f * d, rowH * 0.5f)
            stats.forEachIndexed { i, (label, value) ->
                val y = top + rowH * (i + 0.5f) + size * 0.35f
                line(c, value, w, y, size, (w - leftW) * 0.62f, Color.WHITE, bold, Paint.Align.RIGHT)
                // Il nome prende tutto il posto che il valore lascia.
                line(c, label, leftW, y, size, w - leftW - text.measureText(value) - 6 * d, ObdUi.OFF)
            }
        } else {
            // Stretto: il consumo in alto, sotto una griglia due per due.
            val big = min(h * 0.3f, 40 * d)
            val baseY = big * 0.9f
            bigValue(c, v, u, w / 2, baseY, big, w, color, Paint.Align.CENTER)
            val gridTop = baseY + big * 0.25f
            val cellH = (h - gridTop) / 2
            val cellW = w / 2
            stats.forEachIndexed { i, (label, value) ->
                rect.set((i % 2) * cellW + 2 * d, gridTop + (i / 2) * cellH, (i % 2) * cellW + cellW - 2 * d, gridTop + (i / 2 + 1) * cellH)
                stat(c, rect, label, value, align = Paint.Align.CENTER)
            }
        }
    }

    // ---- Barra istantanea ----

    private fun drawBar(c: Canvas, f: FuelData) {
        val w = width.toFloat()
        val h = height.toFloat()
        val (v, u) = nowText(f)
        val big = min(h * 0.34f, 38 * d)
        val baseY = big * 0.88f
        bigValue(c, v, u, 0f, baseY, big, w * 0.7f, Color.WHITE)
        line(c, tr(if (f.nowL100 == null && (f.nowLph ?: 0.0) > 0) R.string.fuel_idle else R.string.fuel_now), w, baseY, min(10.5f * d, big * 0.3f),
            w * 0.3f, ObdUi.OFF, align = Paint.Align.RIGHT)
        // Barra 0-20 l/100 km dal verde al rosso; da fermi la barra resta spenta.
        val barH = min(12 * d, h * 0.11f)
        val mark = barH * 0.6f // tacca della media: fra il numero e la barra
        val barY = baseY + 4 * d + mark * 1.3f
        rect.set(0f, barY, w, barY + barH)
        fill.shader = null
        fill.color = 0x1FFFFFFF
        c.drawRoundRect(rect, barH / 2, barH / 2, fill)
        val now = if (f.nowL100 != null) shown else null
        if (now != null) {
            val frac = (now / BAR_MAX).toFloat().coerceIn(0.02f, 1f)
            rect.right = max(barH, w * frac)
            fill.color = Color.WHITE // la trasparenza del fondo spegnerebbe anche il colore sfumato
            fill.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(GOOD, AMBER, BAD), floatArrayOf(0.25f, 0.5f, 0.85f), Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, barH / 2, barH / 2, fill)
            fill.shader = null
        }
        // Tacca della media del viaggio, sopra la barra.
        f.trip.avgL100?.let { avg ->
            val x = (w * (avg / BAR_MAX).toFloat().coerceIn(0f, 1f)).coerceIn(barH / 2, w - barH / 2)
            val t = mark
            path.reset()
            path.moveTo(x - t, barY - t * 1.3f); path.lineTo(x + t, barY - t * 1.3f); path.lineTo(x, barY - 1 * d); path.close()
            fill.color = Color.WHITE
            c.drawPath(path, fill)
        }
        // Scala sotto la barra: 0, 10, 20 nell'unita' (km/l e mpg alla rovescia, come la barra).
        val scaleS = min(8.5f * d, barH * 0.8f)
        val scaleY = barY + barH + scaleS * 1.25f
        if (f.unit == FuelUnit.L100) {
            line(c, "0", 0f, scaleY, scaleS, w / 4, ObdUi.OFF)
            line(c, "10", w / 2, scaleY, scaleS, w / 4, ObdUi.OFF, align = Paint.Align.CENTER)
            line(c, "20", w, scaleY, scaleS, w / 4, ObdUi.OFF, align = Paint.Align.RIGHT)
        } else {
            line(c, economy(f.unit, 5.0), w / 4, scaleY, scaleS, w / 4, ObdUi.OFF, align = Paint.Align.CENTER)
            line(c, economy(f.unit, 10.0), w / 2, scaleY, scaleS, w / 4, ObdUi.OFF, align = Paint.Align.CENTER)
            line(c, economy(f.unit, 20.0), w, scaleY, scaleS, w / 4, ObdUi.OFF, align = Paint.Align.RIGHT)
        }
        // Sotto: media, autonomia e costo.
        val top = scaleY + 3 * d
        if (h - top < 18 * d) return
        val colW = w / 3
        // La media senza unita': e' quella scritta sopra e della scala, cosi' il numero resta grande.
        listOf(avgLabel(f) to (f.trip.avgL100?.let { economy(f.unit, it) } ?: "—"), rangeLabel(f) to rangeText(f), costLabel(f) to costText(f))
            .forEachIndexed { i, (label, value) ->
                rect.set(i * colW + 2 * d, top, (i + 1) * colW - 2 * d, h)
                stat(c, rect, label, value, align = when (i) { 0 -> Paint.Align.LEFT; 1 -> Paint.Align.CENTER; else -> Paint.Align.RIGHT })
            }
    }

    // ---- Grafico del viaggio ----

    private fun drawChart(c: Canvas, f: FuelData) {
        val w = width.toFloat()
        val h = height.toFloat()
        val headS = min(12.5f * d, h * 0.13f)
        val headY = headS
        val avg = f.trip.avgL100
        line(c, "${avgLabel(f)}  ${avgText(f)}", 0f, headY, headS, w * 0.6f, Color.WHITE, bold)
        // Il costo ha tutto il posto che la media lascia; se non basta, col giorno dei prezzi MIMIT
        // salta la parola "Costo" (la cifra e il giorno devono restare interi).
        val costW = w - min(text.measureText("${avgLabel(f)}  ${avgText(f)}"), w * 0.6f) - 10 * d
        val cost = if (f.cost != null) "${costLabel(f)}  ${costText(f)}" else usedText(f)
        text.typeface = bold; text.textSize = min(headS, 9 * d)
        val short = f.priceDay?.takeIf { f.cost != null && text.measureText(cost) > costW }
            ?.let { "${dev.openboxauto.obd.FuelPrefs.shortDay(it)}  ${costText(f)}" }
        line(c, short ?: cost, w, headY, headS, costW, ACCENT_TEXT, bold, Paint.Align.RIGHT)
        val footS = min(10 * d, h * 0.11f)
        val footY = h - footS * 0.3f
        line(c, "${distText(f)} · ${usedText(f)}", 0f, footY, footS, w * 0.55f, ObdUi.OFF)
        line(c, "${rangeLabel(f)} ${rangeText(f)}", w, footY, footS, w * 0.45f, ObdUi.OFF, align = Paint.Align.RIGHT)
        val top = headY + headS * 0.7f
        val bottom = footY - footS * 1.4f
        if (bottom - top < 12 * d) return
        // Intervalli: consumo in l/100 km dove si e' andati, da fermi una tacca grigia.
        val values = f.trip.buckets.map { (l, m) -> if (m >= 100) l / (m / 1000) * 100 else null }
        val idle = f.trip.buckets.map { (l, m) -> m < 100 && l > 0 }
        if (values.isEmpty()) {
            line(c, tr(R.string.fuel_chart_empty), w / 2, (top + bottom) / 2 + 4 * d, min(11 * d, h * 0.12f), w, ObdUi.OFF,
                align = Paint.Align.CENTER)
            return
        }
        val top99 = values.filterNotNull().maxOrNull() ?: 0.0
        val scale = max(12.0, min(30.0, top99 * 1.15))
        val slots = max(values.size, 12)
        val slotW = w / slots
        val barW = max(2 * d, slotW * 0.7f)
        fill.shader = null
        // Riga di fondo.
        fill.color = 0x14FFFFFF
        c.drawRect(0f, bottom - 1 * d, w, bottom, fill)
        values.forEachIndexed { i, v ->
            val x = i * slotW + (slotW - barW) / 2
            if (v == null) {
                if (!idle[i]) return@forEachIndexed
                fill.color = 0x40FFFFFF
                rect.set(x, bottom - 3 * d, x + barW, bottom)
                c.drawRoundRect(rect, 1.5f * d, 1.5f * d, fill)
                return@forEachIndexed
            }
            val bh = max(2 * d, ((bottom - top) * (v / scale).toFloat().coerceIn(0f, 1f)))
            rect.set(x, bottom - bh, x + barW, bottom)
            val col = tint(v, avg)
            fill.color = if (i == values.lastIndex) col else (col and 0xFFFFFF) or 0xC0000000.toInt()
            c.drawRoundRect(rect, min(3 * d, barW / 2), min(3 * d, barW / 2), fill)
        }
        // Linea tratteggiata della media.
        if (avg != null) {
            val y = bottom - (bottom - top) * (avg / scale).toFloat().coerceIn(0f, 1f)
            stroke.strokeWidth = 1.2f * d
            stroke.color = 0xCCFFFFFF.toInt()
            stroke.pathEffect = DashPathEffect(floatArrayOf(4 * d, 3 * d), 0f)
            c.drawLine(0f, y, w, y, stroke)
            stroke.pathEffect = null
        }
    }

    companion object {
        const val GOOD = 0xFF5EE0A0.toInt()
        const val AMBER = 0xFFFFB74D.toInt()
        const val BAD = 0xFFFF5A4E.toInt()
        private const val ACCENT_TEXT = 0xFF7FE6E4.toInt()
        /** Fondo scala della barra istantanea, l/100 km. */
        const val BAR_MAX = 20.0
    }
}
