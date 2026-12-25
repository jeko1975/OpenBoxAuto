package dev.openboxauto.car

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.R
import dev.openboxauto.calls.CallContact
import dev.openboxauto.calls.CallRules
import dev.openboxauto.calls.CallTracker
import dev.openboxauto.calls.Calls
import dev.openboxauto.calls.CallsUi
import kotlin.math.max
import kotlin.math.min

/**
 * Scheda «Chiamate»: i contatti scelti sul telefono ([dev.openboxauto.CallsActivity]), da chiamare con un tocco e una conferma.
 * Con la linea occupata li toglie e lo dice. [update] ogni secondo, dal battito del cruscotto.
 */
class CallsCard(private val activity: Activity, val view: LinearLayout, private val phone: Boolean, private val onSetup: () -> Unit) {

    private val face = CallsFace(activity, CallsStyle.get(activity)) { CallsUi.press(activity, it) }
    private val empty = TextView(activity).apply {
        setTextColor(RadioUi.MUTED)
        textSize = 15f
        maxLines = 4
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.CENTER_VERTICAL
    }
    private val changed: () -> Unit = { paint() }

    init {
        val fill = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = (4 * activity.resources.displayMetrics.density).toInt() } }
        view.addView(face, fill())
        view.addView(empty, fill())
        // Sonda invisibile: ascolta solo finche' la scheda e' davvero sullo schermo (come SmartHomeCard).
        view.addView(object : View(activity) {
            private var on = false
            private fun watch(now: Boolean) {
                if (now == on) return
                on = now
                if (now) { Calls.addListener(changed); paint() } else Calls.removeListener(changed)
            }
            override fun onVisibilityAggregated(isVisible: Boolean) { super.onVisibilityAggregated(isVisible); watch(isVisible) }
            override fun onDetachedFromWindow() { super.onDetachedFromWindow(); watch(false) }
        }, LinearLayout.LayoutParams(0, 0))
        paint()
    }

    fun update() = Calls.refresh(activity)

    private fun paint() {
        val contacts = Calls.contacts(activity)
        val phase = Calls.tracker.phase
        val none = contacts.isEmpty() && phase == CallTracker.Phase.IDLE
        empty.visibility = if (none) View.VISIBLE else View.GONE
        face.visibility = if (none) View.GONE else View.VISIBLE
        if (none) empty.text = activity.getString(when {
            Calls.unreadable -> R.string.calls_unreadable
            phone -> R.string.calls_add
            else -> R.string.calls_empty_car
        })
        if (none && phone) view.setOnClickListener { onSetup() } else { view.setOnClickListener(null); view.isClickable = false }
        face.show(contacts, status(activity, phase, contacts.firstOrNull { it.id == Calls.tracker.id }?.name))
    }

    companion object {
        /** Cosa scrivere al posto dei contatti; null = la linea e' libera. */
        internal fun status(c: Context, phase: CallTracker.Phase, name: String?): CallsFace.Status? = when (phase) {
            CallTracker.Phase.IDLE -> null
            CallTracker.Phase.STARTING -> CallsFace.Status(name?.let { c.getString(R.string.calls_starting, it) } ?: c.getString(R.string.calls_in_call),
                c.getString(if (Calls.asksSim(c)) R.string.calls_starting_sim else R.string.calls_starting_sub), CallsUi.GREEN)
            CallTracker.Phase.RINGING -> CallsFace.Status(c.getString(R.string.calls_ringing), c.getString(R.string.calls_ringing_sub), 0xFF2F7BD9.toInt())
            CallTracker.Phase.IN_CALL -> CallsFace.Status(c.getString(R.string.calls_in_call), c.getString(R.string.calls_in_call_sub), CallsUi.GREEN)
            CallTracker.Phase.NOT_STARTED -> CallsFace.Status(c.getString(R.string.calls_not_started), c.getString(R.string.calls_not_started_sub), 0xFFB5791F.toInt())
        }
    }
}

/** I contatti nello stile [style], o lo stato della linea. Lo stesso disegno per la scheda e per le anteprime. */
@SuppressLint("ViewConstructor")
class CallsFace(context: Context, private val style: String, private val onTap: (String) -> Unit) : LinearLayout(context) {

    class Status(val title: String, val text: String, val color: Int)

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()
    private var contacts = emptyList<CallContact>()
    private var status: Status? = null
    private var page = 0
    private var shown: List<Any?>? = null
    /** Le celle dei contatti che si vedono, per il movimento delle anteprime. */
    val cells = mutableListOf<CallCell>()

    fun show(contacts: List<CallContact>, status: Status?) {
        if (contacts !== this.contacts) page = 0
        this.contacts = contacts
        this.status = status
        build()
    }

    // La misura cambia con colonne, righe e schermo diviso: i posti si ricontano (dopo il layout, non durante).
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { build() }
    }

    private fun build() {
        if (width <= 0 || height <= 0) return
        val now = listOf(width, height, page, contacts, status?.title, status?.text)
        if (now == shown) return
        shown = now
        removeAllViews()
        cells.clear()
        status?.let { return line(it) }
        val first = contacts.firstOrNull() ?: return
        orientation = HORIZONTAL
        val side = style == "first" && width >= dp(FIRST_W) && height >= dp(72)
        if (side) addView(cell(first, "big"), LayoutParams(0, LayoutParams.MATCH_PARENT, if (contacts.size > 3) 0.8f else 1f))
        val rest = if (side) contacts.drop(1) else contacts
        if (rest.isEmpty()) return
        val room = if (!side) width else (width / (if (contacts.size > 3) 1.8f else 2f)).toInt() - dp(GAP)
        grid(rest, room, when {
            // Righe basse: cerchio e nome non ci stanno insieme, resta il nome sul suo colore.
            height < dp(46) -> "tiles"
            style == "first" -> "circles"
            else -> style
        })
    }

    private fun grid(items: List<CallContact>, w: Int, kind: String) {
        val (minW, minH, aspect) = when (kind) {
            "circles" -> Triple(56, 48, 1f)
            "tiles" -> Triple(72, 48, 1.5f)
            else -> Triple(104, 42, 3f)
        }
        val fit = CallsFit.of(items.size, w / d, height / d, minW, minH, aspect, page)
        page = fit.page
        val views = items.subList(fit.from, fit.to).map { cell(it, kind) } + listOfNotNull(if (fit.more) more(kind) else null)
        val column = LinearLayout(context).apply { orientation = VERTICAL }
        views.chunked(fit.cols).forEachIndexed { r, row ->
            column.addView(LinearLayout(context).apply {
                for (c in 0 until fit.cols) addView(row.getOrNull(c) ?: View(context),
                    LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { if (c > 0) marginStart = dp(GAP) })
            }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { if (r > 0) topMargin = dp(GAP) })
        }
        addView(column, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { if (childCount > 0) marginStart = dp(GAP) })
    }

    private fun cell(c: CallContact, kind: String) = CallCell(context, kind, c.name, CallRules.initials(c.name), COLORS[c.color % COLORS.size]).apply {
        contentDescription = context.getString(R.string.calls_call_name, c.name)
        setOnClickListener { onTap(c.id) }
    }.also { cells += it }

    private fun more(kind: String) = CallCell(context, kind, context.getString(R.string.smart_more), "›", GREY).apply {
        contentDescription = context.getString(R.string.smart_more)
        setOnClickListener { page++; build() }
    }

    private fun line(s: Status) {
        val low = height < dp(84)
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val side = dp(if (low) 40 else 56)
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_call)
            setColorFilter(Color.WHITE)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(s.color) }
            val p = side / 4
            setPadding(p, p, p, p)
        }, LayoutParams(side, side))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(TextView(context).apply {
                text = s.title; textSize = if (low) 16f else 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            })
            if (!low) addView(TextView(context).apply {
                text = s.text; textSize = 13f; setTextColor(RadioUi.MUTED); maxLines = 3; ellipsize = TextUtils.TruncateAt.END
            })
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
    }

    private companion object {
        const val GAP = 6
        /** Sotto questa larghezza (schermo diviso) il primo contatto non sta grande accanto agli altri. */
        const val FIRST_W = 190
        val GREY = 0xFF55606E.toInt()
        /** Tavolozza dei contatti ([CallRules.COLORS] colori), abbastanza scura per le lettere bianche. */
        val COLORS = intArrayOf(0xFF3E7BD6.toInt(), 0xFFC2553F.toInt(), 0xFF2E9673.toInt(), 0xFF9258C8.toInt(),
            0xFFB9771E.toInt(), 0xFFC04A80.toInt(), 0xFF2B8FA3.toInt(), 0xFF6D7F2C.toInt())
    }
}

/** Quanti contatti nella pagina e su quante colonne: [from] compreso, [to] escluso, con «Altri» in fondo se [more]. Misure in dp. */
internal class CallsFit(val cols: Int, val from: Int, val to: Int, val more: Boolean, val page: Int) {
    companion object {
        /** Fra le griglie che li fanno stare tutti, quella con le celle piu' grandi; [aspect] = larghezza su altezza ideale di una cella. */
        fun of(count: Int, w: Float, h: Float, minW: Int, minH: Int, aspect: Float, wanted: Int): CallsFit {
            val maxCols = max(1, (w / minW).toInt())
            // Con un posto solo «Altri» non avrebbe dove stare.
            val maxRows = max(if (maxCols == 1) 2 else 1, (h / minH).toInt())
            val places = maxCols * maxRows
            if (count <= places) {
                val cols = (1..min(maxCols, max(1, count))).filter { (count + it - 1) / it <= maxRows }
                    .maxByOrNull { min(w / it / aspect, h / ((count + it - 1) / it)) } ?: maxCols
                return CallsFit(cols, 0, count, false, 0)
            }
            val each = places - 1
            val page = Math.floorMod(wanted, (count + each - 1) / each)
            return CallsFit(maxCols, page * each, min(count, (page + 1) * each), true, page)
        }
    }
}

/** Un contatto disegnato alla misura che gli da' la scheda. Al tocco si schiaccia e rimbalza, come le app dei Preferiti. */
@SuppressLint("ViewConstructor")
class CallCell(context: Context, private val kind: String, private val name: String, private val initials: String, private val color: Int) : View(context) {

    private val d = resources.displayMetrics.density
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val handset = context.getDrawable(R.drawable.ic_call)!!.mutate().apply { setTint(Color.WHITE) }
    private var press = 1f
    private var anim: ValueAnimator? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> squeeze(0.9f, 90)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> squeeze(1f, 320)
        }
        return super.onTouchEvent(event)
    }

    /** Un tocco finto, per le anteprime. */
    fun nudge() { press = 0.86f; squeeze(1f, 420) }

    private fun squeeze(to: Float, ms: Long) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(press, to).apply {
            duration = ms
            if (to == 1f) interpolator = OvershootInterpolator(3f)
            addUpdateListener { press = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    private fun dark(f: Float) = Color.rgb((Color.red(color) * f).toInt(), (Color.green(color) * f).toInt(), (Color.blue(color) * f).toInt())

    override fun onDraw(c: Canvas) {
        if (width < 8 || height < 8) return
        c.save()
        c.scale(press, press, width / 2f, height / 2f)
        when (kind) {
            "circles" -> circles(c)
            "tiles" -> tiles(c)
            "list" -> list(c)
            else -> big(c)
        }
        c.restore()
    }

    /** Il nome piu' piccolo quanto basta per starci (non sotto 11 dp), poi tagliato. */
    private fun name(c: Canvas, x: Float, cy: Float, size: Float, maxW: Float, align: Paint.Align) {
        text.typeface = Typeface.DEFAULT_BOLD
        text.color = Color.WHITE
        text.textAlign = align
        text.textSize = size
        val wide = text.measureText(name)
        if (wide > maxW) text.textSize = max(min(size, 11 * d), size * maxW / wide * 0.98f)
        c.drawText(TextUtils.ellipsize(name, text, maxW, TextUtils.TruncateAt.END).toString(), x, cy - (text.ascent() + text.descent()) / 2, text)
    }

    private fun badge(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.shader = LinearGradient(0f, cy - r, 0f, cy + r, color, dark(0.68f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, fill)
        fill.shader = null
        // Un nome di soli simboli non ha iniziali: la cornetta.
        if (initials.isEmpty()) return phone(c, cx, cy, r)
        text.typeface = Typeface.DEFAULT_BOLD
        text.color = Color.WHITE
        text.textAlign = Paint.Align.CENTER
        text.textSize = r * if (initials.codePointCount(0, initials.length) > 1) 0.82f else 1f
        c.drawText(initials, cx, cy - (text.ascent() + text.descent()) / 2, text)
    }

    private fun phone(c: Canvas, cx: Float, cy: Float, side: Float) {
        val h = side / 2
        handset.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx + h).toInt(), (cy + h).toInt())
        handset.draw(c)
    }

    private fun panel(c: Canvas, top: Int, bottom: Int) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        fill.shader = LinearGradient(0f, 0f, 0f, rect.bottom, top, bottom, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, 14 * d, 14 * d, fill)
        fill.shader = null
    }

    private fun circles(c: Canvas) {
        val size = (height * 0.17f).coerceIn(11 * d, 16 * d)
        val area = height - size * 1.5f
        badge(c, width / 2f, area / 2, min(width * 0.46f, area * 0.49f).coerceAtMost(46 * d))
        name(c, width / 2f, height - size * 0.72f, size, width - 2 * d, Paint.Align.CENTER)
    }

    private fun tiles(c: Canvas) {
        panel(c, color, dark(0.6f))
        val more = initials == "›"
        if (height < 58 * d) return name(c, width / 2f, height / 2f, 16 * d, width - 12 * d, Paint.Align.CENTER)
        val size = (height * 0.2f).coerceIn(13 * d, 20 * d)
        val icon = (height * 0.3f).coerceAtMost(34 * d)
        if (!more) phone(c, width / 2f, height * 0.33f, icon)
        name(c, width / 2f, if (more) height / 2f else height * 0.74f, size, width - 12 * d, Paint.Align.CENTER)
    }

    private fun list(c: Canvas) {
        panel(c, 0xFF2A313C.toInt(), 0xFF232933.toInt())
        val r = min(height * 0.36f, 22 * d)
        val pad = 7 * d
        badge(c, pad + r, height / 2f, r)
        val from = pad + r * 2 + 8 * d
        val button = width >= 150 * d && initials != "›"
        if (button) {
            fill.color = CallsUi.GREEN
            c.drawCircle(width - pad - r, height / 2f, r, fill)
            phone(c, width - pad - r, height / 2f, r)
        }
        name(c, from, height / 2f, 16 * d, width - from - if (button) r * 2 + pad * 2 else pad, Paint.Align.LEFT)
    }

    /** Il primo contatto in grande: iniziali, nome e, se c'e' posto, il pulsante verde. */
    private fun big(c: Canvas) {
        panel(c, dark(0.55f), dark(0.32f))
        val pill = height >= 104 * d
        val size = (height * 0.15f).coerceIn(14 * d, 22 * d)
        val bottom = if (pill) 34 * d else 0f
        val area = height - bottom - size * 1.6f
        badge(c, width / 2f, area / 2 + 3 * d, min(width * 0.3f, area * 0.42f).coerceAtMost(46 * d))
        name(c, width / 2f, area + size * 0.7f, size, width - 12 * d, Paint.Align.CENTER)
        if (!pill) return
        rect.set(10 * d, height - 32 * d, width - 10 * d, height - 8 * d)
        fill.color = CallsUi.GREEN
        c.drawRoundRect(rect, 12 * d, 12 * d, fill)
        phone(c, width / 2f, rect.centerY(), 17 * d)
    }
}
