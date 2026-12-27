package dev.openboxauto.car

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.Garage
import dev.openboxauto.GarageActivity
import dev.openboxauto.GarageCarActivity
import dev.openboxauto.R
import dev.openboxauto.obd.FuelCountry
import dev.openboxauto.obd.FuelOffer
import dev.openboxauto.obd.FuelPrefs
import dev.openboxauto.obd.FuelPrices
import dev.openboxauto.obd.FuelStop
import dev.openboxauto.obd.FuelStops
import dev.openboxauto.obd.FuelStops.Status
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.obd.PumpFuel
import dev.openboxauto.tr
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Scheda «Distributori» del cruscotto: i piu' convenienti nei dintorni per il carburante dell'auto
 * in uso ([FuelStops], dati aperti dei ministeri di Italia, Francia e Spagna). Un tocco su un distributore fa partire la
 * navigazione ([onPick]). Se manca qualcosa (carburante, posizione, rete) dice cosa.
 *
 * Come [FuelCard] lavora solo mentre e' visibile; il cruscotto chiama [update] ogni secondo.
 */
class FuelStopsCard(
    private val activity: Activity, val view: LinearLayout, private val phone: Boolean,
    onPick: (FuelStop) -> Unit,
) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val status = TextView(activity).apply {
        textSize = 12f
        setTextColor(ObdUi.OFF)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    /** Fuori dall'Italia la fonte dei dati ha una riga sua: in fondo alla prima si taglierebbe. */
    private val source = TextView(activity).apply {
        textSize = 10f
        setTextColor(ObdUi.OFF)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        visibility = View.GONE
    }
    private val hint = TextView(activity).apply {
        textSize = 13f
        setTextColor(ObdUi.OFF)
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER
    }
    private val list = FuelStopsView(activity, onPick)
    private var active = false

    init {
        view.addView(status, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })
        view.addView(source, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        view.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(2) })
        view.addView(hint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        // Sonda invisibile: sa se la scheda e' davvero sullo schermo (anche la finestra).
        view.addView(object : View(activity) {
            override fun onVisibilityAggregated(isVisible: Boolean) {
                super.onVisibilityAggregated(isVisible)
                active = isVisible
                if (isVisible) update()
            }
            override fun onDetachedFromWindow() {
                super.onDetachedFromWindow()
                active = false
            }
        }, LinearLayout.LayoutParams(0, 0))
    }

    fun update() {
        if (!active) return
        FuelPrices.refreshIfDue(activity)
        val r = FuelStops.get(activity) { update() }
        val ok = r.status == Status.OK
        list.visibility = if (ok) View.VISIBLE else View.GONE
        hint.visibility = if (ok) View.GONE else View.VISIBLE
        val radius = distance(activity, FuelStops.radius(activity).toDouble(), 0)
        // Sempre scritto che le distanze non sono su strada; il giorno dei dati solo se non sono di oggi o ieri.
        val stale = r.day?.takeIf { ChronoUnit.DAYS.between(it, LocalDate.now()) > STALE_DAYS }
        status.visibility = if (r.type != null) View.VISIBLE else View.GONE
        status.text = listOfNotNull(r.type?.label, activity.getString(R.string.stations_within, radius),
            stale?.let { activity.getString(R.string.stations_data_of, FuelPrefs.shortDay(it)) }).joinToString(" · ")
        source.text = (listOfNotNull(r.country) + r.stops.map { it.station.country }).distinct().filter { it != FuelCountry.IT }.joinToString { it.source }
        source.visibility = if (source.text.isEmpty()) View.GONE else View.VISIBLE
        status.setTextColor(if (stale != null) FuelView.AMBER else ObdUi.OFF)
        if (ok) { list.set(r.stops); return }
        hint.text = problem(activity, r, phone)
        // Sul telefono il carburante si sceglie da qui; sull'auto le pagine del garage non si aprono.
        if (phone && r.status == Status.NO_FUEL) hint.setOnClickListener { openGarage(activity) }
        else { hint.setOnClickListener(null); hint.isClickable = false }
    }

    companion object {
        /** Colore della scheda: albicocca, distinto da Consumi (petrolio) e Parcheggio (arancio). */
        const val ACCENT = 0xFFFFCBA4.toInt()
        /** I dati escono ogni mattina con i prezzi del giorno prima. */
        private const val STALE_DAYS = 2L

        fun openGarage(a: Activity) = a.startActivity(Garage.current(a)
            ?.let { Intent(a, GarageCarActivity::class.java).putExtra(GarageCarActivity.EXTRA_CAR, it.id) }
            ?: Intent(a, GarageActivity::class.java))

        /** Perche' non c'e' nessun distributore da mostrare; anche per i comandi vocali. */
        fun problem(context: Context, r: FuelStops.Result, phone: Boolean): String = when (r.status) {
            Status.NO_FUEL -> context.getString(if (phone) R.string.stations_no_fuel_here else R.string.stations_no_fuel)
            Status.NOT_COVERED -> context.getString(R.string.stations_not_covered, r.type?.label.orEmpty())
            Status.NO_PERMISSION -> context.getString(R.string.stations_no_permission)
            Status.NO_POSITION -> context.getString(R.string.stations_no_position)
            Status.OUTSIDE -> context.getString(R.string.stations_outside)
            Status.NO_NETWORK -> context.getString(R.string.stations_no_network)
            Status.DOWNLOADING -> context.getString(R.string.stations_downloading)
            Status.NO_DATA -> context.getString(R.string.stations_no_data)
            Status.EMPTY -> context.getString(R.string.stations_empty, distance(context, FuelStops.radius(context).toDouble(), 0))
            Status.READING, Status.OK -> "…"
        }

        /** Self o servito; dove i dati non lo dicono, il nome del carburante alla pompa ([short]: il piu' corto). */
        fun how(o: FuelOffer, short: Boolean = false): String = when (o.self) {
            true -> tr(R.string.stations_self)
            false -> tr(R.string.stations_served)
            null -> PumpFuel.ofLabel(o.grade)?.short?.takeIf { short } ?: o.grade.orEmpty()
        }

        /** "1,2 km" (o miglia), sempre in linea d'aria. */
        fun distance(context: Context, km: Double, decimals: Int = 1): String {
            val unit = FuelPrefs.unit(context)
            return "${String.format(Locale.getDefault(), "%.${decimals}f", unit.distance(km))} ${unit.distanceLabel}"
        }
    }
}

/**
 * L'elenco: prezzo in grande, insegna, self o servito e giorno del prezzo, distanza. Da 3 a 5
 * righe secondo l'altezza. Il giorno di un prezzo vecchio e' in ambra, con quanti giorni ha, e il
 * prezzo e' spento: puo' non valere piu'.
 */
@SuppressLint("ViewConstructor")
class FuelStopsView(context: Context, private val onPick: (FuelStop) -> Unit) : View(context) {

    private val d = resources.displayMetrics.density
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val rect = RectF()
    private var stops: List<FuelStop> = emptyList()
    private var pressed: FuelStop? = null

    init { isClickable = true }

    fun set(list: List<FuelStop>) {
        if (list == stops) return
        stops = list
        contentDescription = list.joinToString { "${it.station.brand} ${FuelPrefs.money(it.offer.price, true, 3)}" }
        invalidate()
    }

    private fun rows(): Int = min(stops.size, (height / (MIN_ROW * d)).toInt().coerceIn(MIN_ROWS, FuelStops.MAX))
    private fun rowH(): Float = min(height.toFloat() / max(rows(), MIN_ROWS), 46 * d)

    private fun at(y: Float): FuelStop? = if (rows() == 0) null else stops.take(rows()).getOrNull((y / rowH()).toInt())

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = at(event.y); invalidate() }
            MotionEvent.ACTION_UP -> {
                // L'elenco si riordina mentre si va: vale il distributore toccato, non quello che ora sta li'.
                val p = pressed
                pressed = null
                invalidate()
                if (p != null && event.x in 0f..width.toFloat() && at(event.y)?.station == p.station) {
                    playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    onPick(p)
                }
            }
            MotionEvent.ACTION_CANCEL -> { pressed = null; invalidate() }
        }
        return true
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, size: Float, maxW: Float, color: Int,
                     face: Typeface = Typeface.DEFAULT, align: Paint.Align = Paint.Align.LEFT, minSize: Float = MIN_TEXT * d) {
        if (maxW <= 0 || s.isEmpty()) return
        text.typeface = face; text.textAlign = align; text.color = color; text.textSize = size
        val w = text.measureText(s)
        if (w > maxW) {
            val least = min(minSize, size)
            text.textSize = max(least, size * maxW / w * 0.97f)
            // Le lettere sono larghe un numero intero di pixel: la riga puo' non starci ancora, e al minimo si'.
            if (text.measureText(s) > maxW) text.textSize = least
        }
        c.drawText(TextUtils.ellipsize(s, text, maxW, TextUtils.TruncateAt.END).toString(), x, y, text)
    }

    override fun onDraw(c: Canvas) {
        if (width < 20 || height < 20) return
        val w = width.toFloat()
        val rowH = rowH()
        val big = min(17 * d, rowH * 0.5f)
        val name = min(14 * d, rowH * 0.42f)
        val sub = min(11.5f * d, rowH * 0.34f)
        // Colonna dei prezzi larga quanto il prezzo piu' lungo: le insegne partono tutte insieme.
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = big
        val shown = stops.take(rows())
        val priceW = min(shown.maxOfOrNull { text.measureText(FuelPrefs.money(it.offer.price, true, 3)) } ?: 0f, w * 0.34f)
        // Dove finisce la distanza, prima della freccia, e dove comincia l'insegna.
        val ah = min(10 * d, rowH * 0.28f)
        val right = w - 10 * d - ah * 0.5f
        val x = priceW + 10 * d
        // Anche col carattere piu' piccolo si taglierebbe.
        fun cut(s: FuelStop, told: String): Boolean {
            text.typeface = Typeface.DEFAULT
            text.textSize = name
            val room = right - min(text.measureText(FuelStopsCard.distance(context, s.km)), w * 0.26f) - 8 * d - x
            text.textSize = min(MIN_TEXT * d, sub)
            return text.measureText(told) > room
        }
        val dayFirst = mixed() || shown.any { s ->
            !s.old && s.offer.self != null && cut(s, "${how(s, false)} · ${FuelPrefs.shortDay(s.offer.day)}")
        }
        // Le sigle si accorciano in tutte le righe insieme, per non leggere «95 E5» in una ed «E5» nell'altra.
        val short = shown.any { s -> s.offer.self == null && cut(s, "${since(s)} · ${how(s, false)}") }
        shown.forEachIndexed { i, s ->
            val y = i * rowH
            val mid = y + rowH / 2
            if (s == pressed) {
                fill.color = 0x26FFFFFF
                rect.set(0f, y, w, y + rowH)
                c.drawRoundRect(rect, 8 * d, 8 * d, fill)
            }
            if (i > 0) { fill.color = 0x14FFFFFF; c.drawRect(0f, y, w, y + 1 * d, fill) }
            line(c, FuelPrefs.money(s.offer.price, true, 3), 0f, mid + big * 0.35f, big, priceW + 1, if (s.old) ObdUi.OFF else Color.WHITE, Typeface.DEFAULT_BOLD)
            // Freccia: si tocca per andarci.
            stroke.color = 0x88FFFFFF.toInt()
            stroke.strokeWidth = max(1.8f * d, ah * 0.16f)
            path.reset()
            path.moveTo(w - 2 * d - ah * 0.5f, mid - ah / 2); path.lineTo(w - 2 * d, mid); path.lineTo(w - 2 * d - ah * 0.5f, mid + ah / 2)
            c.drawPath(path, stroke)
            val km = FuelStopsCard.distance(context, s.km)
            line(c, km, right, mid + name * 0.35f, name, w * 0.26f, FuelStopsCard.ACCENT, align = Paint.Align.RIGHT)
            val room = right - text.measureText(km) - 8 * d - x
            line(c, s.station.brand, x, mid - sub * 0.12f, name, room, Color.WHITE, Typeface.DEFAULT_BOLD)
            line(c, subtitle(s, dayFirst, short), x, mid + sub * 1.08f, sub, room, if (s.old) FuelView.AMBER else ObdUi.OFF)
        }
    }

    /** Al confine: distributori di due paesi nello stesso elenco. */
    private fun mixed(): Boolean = stops.distinctBy { it.station.country }.size > 1

    /** Come si paga o che carburante e'; al confine l'elenco mescola due paesi, e si dice di quale e' ognuno. */
    private fun how(s: FuelStop, short: Boolean): String {
        val country = s.station.country.name.takeIf { mixed() }
        return listOfNotNull(country, FuelStopsCard.how(s.offer, short)).joinToString(" ")
    }

    /** Di quando e' il prezzo: il giorno, o da quanti giorni se e' vecchio. */
    private fun since(s: FuelStop): String =
        if (s.old) tr(R.string.stations_days_ago, s.ageDays) else FuelPrefs.shortDay(s.offer.day)

    /**
     * Un prezzo vecchio lo dice per primo, e fuori dall'Italia il giorno; in Italia il giorno passa davanti
     * ([dayFirst]) solo se in fondo si taglierebbe, come con «Selbstbedienung» in una scheda stretta, o in un
     * elenco misto, per avere tutte le righe uguali. [short]: la sigla corta del carburante ([PumpFuel.short]).
     */
    private fun subtitle(s: FuelStop, dayFirst: Boolean, short: Boolean): String {
        val how = how(s, short)
        val told = if (s.old || dayFirst || s.offer.self == null) listOf(since(s), how) else listOf(how, since(s))
        return (told + listOfNotNull(tr(R.string.stations_highway).takeIf { s.station.highway })).joinToString(" · ")
    }

    private companion object {
        const val MIN_ROWS = 3
        /** Il carattere piu' piccolo (dp) prima di tagliare. */
        const val MIN_TEXT = 9
        /** Sotto questa altezza (dp) una riga non si legge e non si tocca bene. */
        const val MIN_ROW = 32
    }
}
