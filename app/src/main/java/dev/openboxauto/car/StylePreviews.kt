package dev.openboxauto.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.location.Location
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.Agenda
import dev.openboxauto.Destinations
import dev.openboxauto.Parking
import dev.openboxauto.R
import dev.openboxauto.Trip
import dev.openboxauto.Weather
import dev.openboxauto.WidgetCenterActivity
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdUi
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Anteprime degli stili delle schede per [StylePicker]: ogni anteprima e' la scheda del
 * cruscotto costruita con le stesse viste (quadranti, cielo, vinile, batteria, frecce...) e
 * gli stessi testi, alla misura di una scheda vera, con DATI FINTI: mai il Wi-Fi, la posizione,
 * l'agenda, la musica o le app dell'utente (il repository e' pubblico e le schermate finiscono
 * nel README). Solo l'ora e' quella vera, che non dice niente di nessuno.
 *
 * L'impaginazione ricalca quella di [CarDashboardActivity] (clockCard, weatherCard, mediaCard...):
 * se cambia la, va ritoccata qui.
 */
object StylePreviews {

    /** Misura di una scheda dell'auto in una colonna su tre (dp): l'anteprima la rimpicciolisce. */
    const val CARD_W = 250
    const val CARD_H = 150

    private const val CARD = 0xFF1A1F27.toInt()
    private const val CARD_2 = 0xFF141820.toInt()
    private const val MUTED = 0xFF8C96A3.toInt()
    private const val SKY_TEXT = 0xFFD5DDE7.toInt()

    private const val CLOCK = 0xFF7FB2FF.toInt()
    private const val WEATHER = 0xFFFFC857.toInt()
    private const val MUSIC = 0xFF5EE0A0.toInt()
    private const val SPEED = 0xFFFF7A6B.toInt()
    private const val PHONE = 0xFFB59CFF.toInt()
    private const val FAVORITES = 0xFFFF9BD2.toInt()

    /** La scheda [id] nello stile scelto adesso; null se non ha un'anteprima (widget Android, Domotica, Distributori). */
    fun card(c: Context, id: String): Preview? = when (id) {
        "clock" -> clock(c, ClockStyle.get(c))
        "weather" -> weather(c, WeatherStyle.get(c))
        "media" -> media(c, MediaStyle.get(c))
        "speed" -> speed(c, SpeedStyle.get(c))
        "trip" -> trip(c, TripStyle.get(c))
        "favorites" -> favorites(c, FavoritesStyle.get(c))
        "phone" -> battery(c, BatteryStyle.get(c))
        "status" -> status(c, StatusStyle.get(c))
        "calendar" -> agenda(c, AgendaStyle.get(c))
        "nav" -> destinations(c, DestinationsStyle.get(c))
        "navinfo" -> nav(c, NavStyle.get(c))
        "parking" -> parking(c, ParkingStyle.get(c))
        "obd" -> obdCard(c, ObdCardStyle.get(c))
        "fuel" -> fuel(c, FuelStyle.get(c))
        "radio" -> radio(c, RadioStyle.card(c))
        dev.openboxauto.WidgetPrefs.CALLS -> calls(c, CallsStyle.get(c))
        else -> null
    }

    private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // ---- scheda e testi come sul cruscotto ----

    private fun card(c: Context, title: Int, accent: Int): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(c.dp(14), c.dp(10), c.dp(14), c.dp(10))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(CARD, CARD_2))
            .apply { cornerRadius = c.dp(18).toFloat() }
        addView(TextView(c).apply {
            text = c.getString(title).uppercase()
            setTextColor(CarTheme.titleColor(c, accent))
            textSize = 11f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
        })
    }

    private fun big(c: Context, size: Float, color: Int = Color.WHITE) = TextView(c).apply {
        textSize = size
        setTextColor(color)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun small(c: Context, color: Int = MUTED) = small(TextView(c), color)

    private fun <T : TextView> small(v: T, color: Int): T = v.apply {
        textSize = 13f
        setTextColor(color)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun shade(c: Context, tv: TextView) =
        tv.setShadowLayer(c.dp(4).toFloat(), 0f, c.dp(1).toFloat(), 0xB3000000.toInt())

    private fun fill() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    /** Al primo attacco alla finestra (le animazioni che partono solo da attaccate). */
    private fun View.onAttach(block: () -> Unit) = addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { post(block) }
        override fun onViewDetachedFromWindow(v: View) {}
    })

    // ---- Ora ----

    fun clock(c: Context, style: String): Preview {
        val accent = CarTheme.titleColor(c, CLOCK)
        var face: View? = null
        var time: TextView? = null
        var date: TextView? = null
        var seconds = false
        val card = card(c, R.string.dash_card_clock, CLOCK).apply {
            gravity = Gravity.CENTER_VERTICAL
            when (style) {
                "analog", "minimal", "rings", "stacked" -> {
                    gravity = Gravity.NO_GRAVITY
                    val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
                    face = when (style) {
                        "analog", "minimal" -> AnalogClockView(c, style == "analog", accent)
                        "rings" -> RingsClockView(c, accent)
                        else -> StackedClockView(c, accent)
                    }.also { row.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)) }
                    val side = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(8), 0, 0, 0) }
                    if (style != "stacked") time = big(c, 22f).also { side.addView(it) }
                    date = small(c).apply { if (style == "rings" || style == "stacked") maxLines = 3 }.also { side.addView(it) }
                    row.addView(side, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    addView(row, fill())
                }
                "segment", "neon", "flip" -> {
                    face = when (style) {
                        "segment" -> SegmentClockView(c)
                        "neon" -> NeonClockView(c, accent)
                        else -> FlipClockView(c)
                    }.also { addView(it, fill().apply { topMargin = c.dp(4) }) }
                    date = small(c).apply { gravity = Gravity.CENTER; maxLines = 1 }
                        .also { addView(it, wrap().apply { topMargin = c.dp(4) }) }
                }
                else -> {
                    seconds = style == "seconds"
                    time = big(c, 46f).apply {
                        ellipsize = null
                        setAutoSizeTextTypeUniformWithConfiguration(20, 46, 1, TypedValue.COMPLEX_UNIT_SP)
                    }.also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(58))) }
                    date = small(c).also { addView(it) }
                }
            }
        }
        val tick = {
            val now = Date()
            val locale = Locale.getDefault()
            time?.text = SimpleDateFormat(if (seconds) "HH:mm:ss" else "HH:mm", locale).format(now)
            face?.invalidate()
            date?.text = SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
                .format(now).replaceFirstChar { it.uppercase() }
        }
        tick()
        return Preview(card, tick = tick)
    }

    // ---- Meteo ----

    /** Poco nuvoloso, 18 gradi, poi nuvole e un acquazzone: tempo che si muove. Nessun luogo. */
    private fun fakeWeather(c: Context): Weather.Now {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        fun label(plus: Int) = "%d".format((h + plus) % 24)
        return Weather.Now(null, 18.0, 2, 12.0, 21.0, System.currentTimeMillis(), listOf(
            Weather.Hour(label(1), 19.0, 3, 20),
            Weather.Hour(label(2), 17.0, 61, 70),
            Weather.Hour(label(3), 16.0, 80, 55),
            Weather.Hour(label(4), 15.0, 1, 10),
        ), isDay = true)
    }

    fun weather(c: Context, style: String): Preview {
        val w = fakeWeather(c)
        var hourIcon = 22; var hourText = 12f; var hourNow = false
        var main: TextView? = null; var sub: PartsLine? = null; var hours: LinearLayout? = null
        var icon: WeatherIconView? = null
        val card = card(c, R.string.dash_card_weather, WEATHER)
        if (style != "minimal") {
            val sky = SkyDrawable(c.dp(18).toFloat(), intArrayOf(CARD, CARD_2))
            sky.configure(Sky.of(w.code), w.isDay.not(), false)
            card.background = sky
            card.clipToOutline = true
            (card.getChildAt(0) as? TextView)?.let { shade(c, it) }
            // Il cielo si muove appena la scheda compare, come sul cruscotto all'apertura.
            card.onAttach { sky.animateFrom(SystemClock.elapsedRealtime()) }
        }
        fun iconView(side: Int, margin: Int) = WeatherIconView(c).also { icon = it } to
            LinearLayout.LayoutParams(c.dp(side), c.dp(side)).apply { rightMargin = c.dp(margin) }
        when (style) {
            "big" -> card.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                iconView(76, 10).let { (v, lp) -> addView(v, lp) }
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    main = big(c, 46f).also { shade(c, it); addView(it) }
                    sub = small(PartsLine(c), SKY_TEXT).also { shade(c, it); addView(it) }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, fill())
            "chart" -> {
                card.addView(LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    iconView(30, 6).let { (v, lp) -> addView(v, lp) }
                    main = big(c, 24f).also { shade(c, it); addView(it) }
                    sub = small(PartsLine(c), SKY_TEXT).apply { maxLines = 1; setPadding(c.dp(8), 0, 0, 0); shade(c, this) }
                        .also { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
                })
                card.addView(WeatherChartView(c).apply { set(w) }, fill().apply { topMargin = c.dp(2) })
            }
            "hours" -> {
                hourIcon = 34; hourText = 16f; hourNow = true
                hours = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }.also { card.addView(it, fill()) }
                sub = small(PartsLine(c), SKY_TEXT).also { it.maxLines = 1; it.gravity = Gravity.CENTER; shade(c, it); card.addView(it) }
            }
            "minimal" -> card.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                iconView(42, 10).let { (v, lp) -> addView(v, lp) }
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    main = big(c, 36f).also { addView(it) }
                    sub = small(PartsLine(c), MUTED).also { addView(it) }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, fill())
            else -> {
                card.addView(LinearLayout(c).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    iconView(50, 8).let { (v, lp) -> addView(v, lp) }
                    main = big(c, 34f).also { shade(c, it); addView(it) }
                })
                sub = small(PartsLine(c), SKY_TEXT).also { it.maxLines = 1; shade(c, it); card.addView(it) }
                hours = LinearLayout(c).also { card.addView(it, wrap().apply { topMargin = c.dp(4) }) }
            }
        }
        icon?.setWeather(w.code, w.isDay)
        val unit = dev.openboxauto.Temperature.unit(c)
        main?.text = unit.degrees(w.temperature)
        sub?.parts = listOf(w.description, unit.range(w.min, w.max))
        hours?.let { row ->
            val now = if (hourNow) listOf(Weather.Hour(c.getString(R.string.info_weather_now), w.temperature, w.code, -1, w.isDay)) else emptyList()
            (now + w.hours).forEach { h ->
                row.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    addView(small(c, SKY_TEXT).apply {
                        text = h.label; textSize = hourText * 0.8f; maxLines = 1; shade(c, this)
                        if (hourNow) gravity = Gravity.CENTER
                    })
                    addView(LinearLayout(c).apply {
                        gravity = Gravity.CENTER
                        if (hourNow) orientation = LinearLayout.VERTICAL
                        addView(WeatherIconView(c).apply { setWeather(h.code, h.isDay) },
                            LinearLayout.LayoutParams(c.dp(hourIcon), c.dp(hourIcon)).apply { rightMargin = c.dp(3) })
                        addView(TextView(c).apply {
                            text = unit.degrees(h.temperature)
                            setTextColor(if (h.rain >= 40) 0xFF8CC8FF.toInt() else Color.WHITE)
                            textSize = hourText
                            if (hourNow) gravity = Gravity.CENTER
                            maxLines = 1
                            shade(c, this)
                        })
                    })
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
        }
        return Preview(card)
    }

    // ---- Musica ----

    /** Copertina inventata: sfumatura e cerchi, nessun disco vero. */
    private fun fakeCover(c: Context): Bitmap {
        val side = c.dp(96).coerceAtLeast(96)
        return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { bmp ->
            val cv = Canvas(bmp)
            val s = side.toFloat()
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = LinearGradient(0f, 0f, s, s, 0xFF7B2FF7.toInt(), 0xFFFF6B6B.toInt(), Shader.TileMode.CLAMP)
            cv.drawRect(0f, 0f, s, s, p)
            p.shader = RadialGradient(s * 0.7f, s * 0.3f, s * 0.45f, 0xCCFFD166.toInt(), 0x00FFD166, Shader.TileMode.CLAMP)
            cv.drawCircle(s * 0.7f, s * 0.3f, s * 0.45f, p)
            p.shader = null
            p.style = Paint.Style.STROKE
            p.strokeWidth = s * 0.03f
            p.color = 0x88FFFFFF.toInt()
            for (i in 1..3) cv.drawCircle(s * 0.3f, s * 0.75f, s * 0.08f * i, p)
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, s: Int) = (x shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) * (1 - t) + ch(b, s) * t).toInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private fun mmss(s: Int) = "%d:%02d".format(s / 60, s % 60)

    fun media(c: Context, style: String): Preview {
        val art = fakeCover(c)
        val cover = style == "cover"
        val card = card(c, R.string.dash_card_music, MUSIC)
        if (cover) (card.getChildAt(0) as? TextView)?.let { shade(c, it) }
        fun texts(titleSp: Float, padStart: Int) = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(padStart), 0, 0, 0)
            addView(TextView(c).apply {
                text = "Coastline Lights"
                setTextColor(Color.WHITE); textSize = titleSp; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                if (style == "minimal" || style == "bars") typeface = Typeface.DEFAULT_BOLD
                if (cover) shade(c, this)
            })
            addView(small(c, if (cover) SKY_TEXT else MUTED).apply { text = "Aurora Drive"; maxLines = 1; if (cover) shade(c, this) })
            if (style != "minimal" && !cover) addView(small(c).apply { text = "OpenBoxAuto"; maxLines = 1; textSize = 11f })
        }
        var vinyl: VinylView? = null
        var eq: EqualizerView? = null
        when (style) {
            "cover" -> {
                card.addView(View(c), fill())
                card.addView(texts(15f, 0))
            }
            "vinyl" -> card.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                vinyl = VinylView(c).also { addView(it, LinearLayout.LayoutParams(c.dp(64), c.dp(64))) }
                addView(texts(15f, 12), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, fill())
            "bars" -> card.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(texts(17f, 0), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                eq = EqualizerView(c).also { addView(it, LinearLayout.LayoutParams(c.dp(64), c.dp(44)).apply { marginStart = c.dp(10) }) }
            }, fill())
            "minimal" -> card.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(texts(20f, 0), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }, fill())
            else -> card.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(c).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply { setColor(0xFF2A2F36.toInt()); cornerRadius = c.dp(10).toFloat() }
                    clipToOutline = true
                    setImageBitmap(art)
                }, LinearLayout.LayoutParams(c.dp(56), c.dp(56)))
                addView(texts(15f, 10), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, fill())
        }
        // Fondo: copertina a tutta scheda, o tinto col colore della copertina (come il cruscotto).
        if (cover) {
            card.background = CoverDrawable(art, c.dp(18).toFloat(), intArrayOf(CARD, CARD_2))
            card.clipToOutline = true
        } else {
            val one = Bitmap.createScaledBitmap(art, 1, 1, true)
            val color = one.getPixel(0, 0)
            one.recycle()
            eq?.color = blend(color, Color.WHITE, 0.35f)
            card.background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(blend(color, Color.BLACK, 0.55f), blend(color, Color.BLACK, 0.78f)))
                .apply { cornerRadius = c.dp(18).toFloat() }
        }
        vinyl?.set(art, true)
        eq?.setPlaying(true)
        // Avanzamento che corre davvero, un secondo alla volta.
        val duration = 214
        var pos = 71
        var bar: android.widget.ProgressBar? = null
        var posText: TextView? = null
        if (style != "minimal") {
            val textColor = if (cover) SKY_TEXT else MUTED
            val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
            posText = small(c, textColor).apply { textSize = 11f; maxLines = 1; if (cover) shade(c, this) }.also { row.addView(it) }
            bar = android.widget.ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progressTintList = android.content.res.ColorStateList.valueOf(if (cover) Color.WHITE else MUSIC)
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x33FFFFFF)
            }.also { row.addView(it, LinearLayout.LayoutParams(0, c.dp(4), 1f).apply { marginStart = c.dp(8); marginEnd = c.dp(8) }) }
            row.addView(small(c, textColor).apply { text = mmss(duration); textSize = 11f; maxLines = 1; if (cover) shade(c, this) })
            card.addView(row, wrap().apply { topMargin = c.dp(4) })
        }
        val bigCtl = style == "minimal"
        val controls = LinearLayout(c).apply { gravity = Gravity.CENTER }
        fun ctl(label: String) = TextView(c).apply {
            text = label; textSize = if (bigCtl) 26f else 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            if (cover) shade(c, this)
        }
        val h = c.dp(if (bigCtl) 48 else 40)
        controls.addView(ctl("⏮"), LinearLayout.LayoutParams(0, h, 1f))
        controls.addView(ctl("⏸").apply {
            if (bigCtl) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x335EE0A0) }
        }, if (bigCtl) LinearLayout.LayoutParams(h, h).apply { marginStart = c.dp(16); marginEnd = c.dp(16) }
            else LinearLayout.LayoutParams(0, h, 1f))
        controls.addView(ctl("⏭"), LinearLayout.LayoutParams(0, h, 1f))
        card.addView(controls)
        val tick = {
            pos = (pos + 1) % duration
            bar?.progress = pos * 1000 / duration
            posText?.text = mmss(pos)
        }
        tick()
        return Preview(card, tick = tick)
    }

    // ---- Velocita' e batteria ----

    fun speed(c: Context, style: String): Preview {
        val miles = Trip.miles(c)
        val view = SpeedView(c, style, miles)
        val card = card(c, R.string.dash_card_speed, SPEED).apply { addView(view, fill()) }
        // Un giro in citta' e fuori: la lancetta (o le cifre) si muove ogni due secondi.
        val route = intArrayOf(0, 32, 48, 64, 87, 112, 96, 71, 50)
        var i = 2
        var beats = 0
        fun show() {
            val kmh = route[i].toFloat()
            view.set(Math.round(if (miles) kmh / Trip.KM_PER_MILE else kmh), kmh)
        }
        show()
        return Preview(card, tick = {
            if (++beats % 2 == 0) { i = (i + 1) % route.size; show() }
        })
    }

    fun battery(c: Context, style: String): Preview {
        val view = BatteryView(c, style, c.getString(R.string.dash_battery))
        val card = card(c, R.string.dash_card_phone, PHONE).apply {
            addView(view, fill())
            addView(small(c).apply { gravity = Gravity.CENTER; maxLines = 1; text = c.getString(R.string.dash_charging) })
        }
        // In carica: l'animazione di carica, e ogni tanto un punto in piu'.
        var pct = 64
        view.set(pct, true, true)
        var beats = 0
        return Preview(card, tick = {
            if (++beats % 4 == 0) { pct = if (pct >= 80) 64 else pct + 1; view.set(pct, true, true) }
        })
    }

    // ---- Viaggio ----

    fun trip(c: Context, style: String): Preview {
        val now = System.currentTimeMillis()
        val snap = Trip.Snapshot(true, now - 42 * 60_000L, now, 42 * 60_000L, 36 * 60_000L, 31_400.0, 112f)
        val card = card(c, R.string.dash_card_trip, WidgetCenterActivity.TRIP_COLOR)
        TripCard(card, { small(c) }, { size -> big(c, size) }, style) { snap }
        return Preview(card)
    }

    // ---- Agenda ----

    fun agenda(c: Context, style: String): Preview {
        val cal = Calendar.getInstance()
        fun at(daysAhead: Int, hour: Int, minute: Int) = (cal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, daysAhead); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val now = System.currentTimeMillis()
        // Il primo fra poco (per Prossimo e la linea del tempo), poi domani e dopodomani.
        val soon = now + 40 * 60_000L - now % 60_000L
        val events = listOf(
            Agenda.Event(c.getString(R.string.preview_event_1), soon, soon + 60 * 60_000L, false, null),
            Agenda.Event(c.getString(R.string.preview_event_2), at(1, 9, 30), at(1, 10, 30), false, null),
            Agenda.Event(c.getString(R.string.preview_event_3), at(2, 20, 0), at(2, 22, 0), false, null),
        )
        val card = card(c, R.string.dash_card_calendar, WidgetCenterActivity.CAL_COLOR)
        if (style != "list") {
            card.addView(AgendaView(c, style, WidgetCenterActivity.CAL_COLOR).apply { set(events) }, fill().apply { topMargin = c.dp(6) })
            return Preview(card)
        }
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(0, c.dp(6), 0, 0) }
        events.forEach { e ->
            list.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, c.dp(3), 0, c.dp(3))
                addView(TextView(c).apply {
                    text = Agenda.whenLabel(e)
                    setTextColor(WidgetCenterActivity.CAL_COLOR); textSize = 13f; typeface = Typeface.DEFAULT_BOLD; maxLines = 1
                }, LinearLayout.LayoutParams(c.dp(92), LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(TextView(c).apply {
                    text = e.title; setTextColor(Color.WHITE); textSize = 15f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        card.addView(list)
        return Preview(card)
    }

    // ---- Parcheggio ----

    fun parking(c: Context, style: String): Preview {
        val accent = WidgetCenterActivity.PARK_COLOR
        // Posto e posizione inventati (in mezzo al mare, del resto non si vedono): conta solo la distanza.
        val spot = Parking.Spot(10.0, 10.0, 8f, System.currentTimeMillis() - (2 * 60 + 15) * 60_000L, "Via Roma 12")
        val here = listOf(
            Location("anteprima").apply { latitude = 9.9988; longitude = 9.9992 },
            Location("anteprima").apply { latitude = 9.9990; longitude = 10.0014 },
        )
        val address = "Via Roma 12"
        val card = card(c, R.string.park_card, accent)
        if (style != "classic") {
            val drawn = ParkingView(c, style, accent)
            card.addView(drawn, fill().apply { topMargin = c.dp(6) })
            var k = 0
            drawn.set(spot, here[0], address, Parking.whenText(c, spot))
            drawn.onAttach { drawn.set(spot, here[0], address, Parking.whenText(c, spot)) }
            var beats = 0
            // Ogni tanto ci si sposta un po': la bussola gira verso l'auto.
            return Preview(card, tick = {
                if (++beats % 3 == 0) { k = 1 - k; drawn.set(spot, here[k], address, Parking.whenText(c, spot)) }
            })
        }
        card.addView(LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_parking)
                imageTintList = android.content.res.ColorStateList.valueOf(accent)
                background = GradientDrawable().apply { setColor(0x33FFA94D); cornerRadius = c.dp(12).toFloat() }
                setPadding(c.dp(6), c.dp(6), c.dp(6), c.dp(6))
            }, LinearLayout.LayoutParams(c.dp(40), c.dp(40)))
            addView(big(c, 30f).apply {
                ellipsize = null
                setAutoSizeTextTypeUniformWithConfiguration(14, 30, 1, TypedValue.COMPLEX_UNIT_SP)
                text = Parking.distanceText(Parking.distanceFrom(spot, here[0]))
            }, LinearLayout.LayoutParams(0, c.dp(42), 1f).apply { marginStart = c.dp(10) })
        }, wrap().apply { topMargin = c.dp(6) })
        card.addView(TextView(c).apply {
            text = address; setTextColor(Color.WHITE); textSize = 15f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }, wrap().apply { topMargin = c.dp(4) })
        card.addView(small(c).apply { maxLines = 1; text = Parking.whenText(c, spot) })
        return Preview(card)
    }

    // ---- Stato ----

    fun status(c: Context, style: String): Preview {
        val on = 0xFF5EE0A0.toInt()
        val partial = 0xFFFFC857.toInt()
        fun gb(v: Double) = c.getString(R.string.info_status_gb,
            if (v % 1.0 == 0.0) "%d".format(v.toLong()) else String.format(Locale.getDefault(), "%.1f", v))
        val items = listOf(
            StatusView.Item(R.drawable.ic_wifi, on, "Wi-Fi", "OpenBox"),
            StatusView.Item(R.drawable.ic_bluetooth, on, "Bluetooth", c.getString(R.string.info_status_connected)),
            StatusView.Item(R.drawable.ic_signal, on, c.getString(R.string.info_status_network),
                listOf(c.getString(R.string.info_status_mobile_data), c.getString(R.string.info_status_signal, 3)).joinToString(" · ")),
            StatusView.Item(R.drawable.ic_gps, on, "GPS", c.getString(R.string.info_status_location_on)),
            StatusView.Item(R.drawable.ic_memory, partial, c.getString(R.string.info_status_memory),
                c.getString(R.string.info_status_memory_free, gb(3.1), gb(54.0))),
        )
        val card = card(c, R.string.dash_card_status, StatusCard.ACCENT)
        if (style != "list") {
            val drawn = StatusView(c, style)
            card.addView(drawn, fill().apply { topMargin = c.dp(6) })
            val extra = StatusView.Extra(0.62f, 0.48f, gb(3.1), gb(54.0), 3)
            // Dopo l'attacco: anelli e tacche arrivano ai valori animati, come sul cruscotto.
            drawn.set(items, StatusView.Extra(0f, 0f, "", "", 0))
            drawn.onAttach { drawn.set(items, extra) }
            return Preview(card)
        }
        items.forEach { item ->
            card.addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, c.dp(2), 0, 0)
                addView(ImageView(c).apply {
                    setImageResource(item.icon)
                    imageTintList = android.content.res.ColorStateList.valueOf(item.state)
                }, LinearLayout.LayoutParams(c.dp(14), c.dp(14)).apply { marginEnd = c.dp(6) })
                addView(small(c).apply {
                    maxLines = 1
                    text = android.text.SpannableStringBuilder().apply {
                        append(item.label)
                        setSpan(ForegroundColorSpan(Color.WHITE), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(android.text.style.StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        append("  ").append(item.value)
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
        return Preview(card)
    }

    // ---- Preferiti ----

    /** Icona d'app inventata: tondo colorato col simbolo bianco (nessuna app dell'utente). */
    private fun appIcon(c: Context, color: Int, glyph: Int): Drawable {
        val bg = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        val fg = c.getDrawable(glyph)!!.mutate().apply { setTint(Color.WHITE) }
        return LayerDrawable(arrayOf(bg, fg)).apply {
            val inset = c.dp(11)
            setLayerInset(1, inset, inset, inset, inset)
            setLayerSize(0, c.dp(48), c.dp(48))
            setLayerSize(1, c.dp(26), c.dp(26))
            setLayerGravity(1, Gravity.CENTER)
        }
    }

    fun favorites(c: Context, style: String): Preview {
        val apps = listOf(
            Triple(0xFF4285F4.toInt(), R.drawable.ic_navigation, R.string.dash_card_navigation),
            Triple(0xFF1DB954.toInt(), R.drawable.ic_music, R.string.dash_card_music),
            Triple(0xFFFF7A45.toInt(), R.drawable.ic_phone, R.string.dash_card_phone),
            Triple(0xFFFFB300.toInt(), R.drawable.ic_cloud, R.string.dash_card_weather),
        )
        val card = card(c, R.string.dash_card_favorites, FAVORITES)
        val strip = FavoritesStrip(c, false, 4, c.dp(72))
        apps.forEach { (color, glyph, label) ->
            val icon = appIcon(c, color, glyph)
            val name = c.getString(label)
            strip.add(if (style != "classic") FavoriteCellView(c, style, icon, name, color, false)
            else LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                addView(ImageView(c).apply {
                    setImageDrawable(icon); scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(c.dp(1), 0, c.dp(1), 0)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(44)))
                addView(TextView(c).apply {
                    text = name; setTextColor(Color.WHITE); textSize = 11f
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                })
            }, FavoritesStrip.Kind.FAVORITE)
        }
        card.addView(strip, fill().apply { topMargin = c.dp(8) })
        return Preview(card)
    }

    // ---- Destinazioni ----

    fun destinations(c: Context, style: String): Preview {
        val color = WidgetCenterActivity.NAV_COLOR
        // Nomi di serie (Casa, Lavoro, Preferito), mai quelli scelti dall'utente; indirizzi inventati.
        val places = listOf(
            Destinations.Place("home", c.getString(R.string.setup_dest_home), "Via Roma 12"),
            Destinations.Place("work", c.getString(R.string.setup_dest_work), "Corso Italia 40"),
            Destinations.Place("fav", c.getString(R.string.setup_dest_fav), "Piazza Garibaldi 3"),
        )
        val card = card(c, R.string.dash_card_destinations, color)
        if (style != "buttons") {
            card.addView(DestinationsView(c, style, color, places) {}, fill().apply { topMargin = c.dp(6) })
            return Preview(card)
        }
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        places.forEach { p ->
            row.addView(LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(0x2E7DF07D); cornerRadius = c.dp(14).toFloat() }
                setPadding(c.dp(6), c.dp(8), c.dp(6), c.dp(8))
                addView(ImageView(c).apply {
                    setImageResource(when (p.id) { "home" -> R.drawable.ic_home; "work" -> R.drawable.ic_car; else -> R.drawable.ic_star })
                    imageTintList = android.content.res.ColorStateList.valueOf(color)
                }, LinearLayout.LayoutParams(c.dp(28), c.dp(28)))
                addView(TextView(c).apply {
                    text = p.label; setTextColor(Color.WHITE); textSize = 14f
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = c.dp(4); marginEnd = c.dp(4) })
        }
        card.addView(row, fill().apply { topMargin = c.dp(8) })
        return Preview(card)
    }

    // ---- Navigazione ----

    fun nav(c: Context, style: String): Preview {
        val color = WidgetCenterActivity.NAVINFO_COLOR
        val street = "Via Garibaldi"
        val eta = Calendar.getInstance().apply { add(Calendar.MINUTE, 14) }
        val arrival = "${android.text.format.DateFormat.getTimeFormat(c).format(eta.time)} · 9,6 km"
        // Una manovra che si avvicina: 400 m, 300, 200, 100... e si riparte.
        val steps = listOf("400 m", "350 m", "300 m", "250 m", "200 m", "150 m", "100 m", "50 m")
        var i = 3
        val card = card(c, R.string.dash_card_navigation, color)
        fun turn() = c.getDrawable(R.drawable.ic_turn)?.mutate()?.apply { setTint(Color.WHITE) }
        if (style != "classic") {
            val drawn = NavStyleView(c, style, color)
            card.addView(drawn, fill().apply { topMargin = c.dp(6) })
            drawn.set(true, steps[i], street, arrival, turn())
            var beats = 0
            return Preview(card, tick = {
                if (++beats % 2 == 0) { i = (i + 1) % steps.size; drawn.set(true, steps[i], street, arrival, turn()) }
            })
        }
        val arrow = NavArrowView(c).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            ringColor = color
            setImageResource(R.drawable.ic_turn)
            imageTintList = android.content.res.ColorStateList.valueOf(color)
            active = true
        }
        val distance = big(c, 34f).apply {
            ellipsize = null
            setAutoSizeTextTypeUniformWithConfiguration(15, 34, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        val row = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(arrow, LinearLayout.LayoutParams(c.dp(64), c.dp(64)))
        row.addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(12), 0, 0, 0)
            addView(distance, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(44)))
            addView(TextView(c).apply {
                text = street; setTextColor(Color.WHITE); textSize = 15f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(row, fill())
        card.addView(small(c).apply { maxLines = 1; text = arrival })
        fun show() { distance.text = steps[i]; arrow.setDistanceText(steps[i]) }
        show()
        var beats = 0
        return Preview(card, tick = { if (++beats % 2 == 0) { i = (i + 1) % steps.size; show() } })
    }

    // ---- OBD ----

    private val OBD_PIDS = listOf(ObdPid.SPEED, ObdPid.RPM, ObdPid.COOLANT, ObdPid.FUEL)

    /** Valori finti di un'auto che va: velocita' e giri cambiano a ogni [beat]. */
    private fun obdValues(beat: Int): Map<Int, Double> {
        val speeds = doubleArrayOf(52.0, 61.0, 74.0, 88.0, 96.0, 83.0, 67.0, 55.0)
        val rpms = doubleArrayOf(1850.0, 2100.0, 2450.0, 2800.0, 3050.0, 2600.0, 2250.0, 1950.0)
        val k = beat % speeds.size
        return mapOf(
            ObdPid.SPEED.pid to speeds[k], ObdPid.RPM.pid to rpms[k], ObdPid.COOLANT.pid to 89.0,
            ObdPid.FUEL.pid to 63.0, ObdPid.LOAD.pid to 35.0 + k * 3, ObdPid.VOLTAGE.pid to 14.1,
        )
    }

    fun obdCard(c: Context, style: String): Preview {
        val card = card(c, R.string.obd_card, ObdUi.ACCENT)
        val (statusText, statusColor) = ObdUi.status(Obd.State(status = Obd.Status.CONNECTED, device = "OBD"))
        card.addView(TextView(c).apply {
            textSize = 12f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            text = "●  $statusText"
            setTextColor(statusColor)
        }, wrap().apply { topMargin = c.dp(2) })
        var beat = 0
        if (style != "classic") {
            val drawn = ObdValuesView(c, style)
            card.addView(drawn, fill().apply { topMargin = c.dp(4) })
            drawn.set(OBD_PIDS, obdValues(0))
            return Preview(card, tick = { if (++beat % 2 == 0) drawn.set(OBD_PIDS, obdValues(beat / 2)) })
        }
        val grid = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val cells = mutableListOf<Pair<ObdPid, TextView>>()
        for (row in OBD_PIDS.chunked(2)) {
            val line = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
            for (pid in row) {
                val value = TextView(c).apply {
                    setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                    maxLines = 1; gravity = Gravity.CENTER; textSize = 24f
                }
                line.addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addView(value, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                    addView(TextView(c).apply {
                        text = pid.label; setTextColor(ObdUi.OFF); textSize = 11f; maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                    })
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
                cells += pid to value
            }
            grid.addView(line, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        card.addView(grid, fill().apply { topMargin = c.dp(4) })
        fun show(values: Map<Int, Double>) {
            for ((pid, tv) in cells) {
                val v = pid.format(values[pid.pid] ?: 0.0)
                tv.text = SpannableString("$v ${pid.unit}").apply {
                    setSpan(RelativeSizeSpan(0.45f), v.length + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(ObdUi.OFF), v.length + 1, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        show(obdValues(0))
        return Preview(card, tick = { if (++beat % 2 == 0) show(obdValues(beat / 2)) })
    }

    // ---- Consumi ----

    /**
     * Viaggio finto di 42 km in 38 minuti: intervalli fra 4 e 11 l/100 km, una sosta al minimo,
     * 2,6 litri, 31 l nel serbatoio; il consumo istantaneo cambia a ogni battito.
     */
    private fun fuelData(c: Context, beat: Int): dev.openboxauto.obd.FuelData {
        val l100 = doubleArrayOf(5.8, 6.4, 7.9, 9.6, 6.1, 4.9, 5.4, 8.2)
        val kmh = doubleArrayOf(88.0, 92.0, 74.0, 51.0, 97.0, 104.0, 99.0, 63.0)
        val k = beat % l100.size
        val curve = doubleArrayOf(8.7, 10.9, 7.2, 6.1, -1.0, 5.6, 5.1, 4.8, 5.3, 6.6, 7.4, 5.9, 5.2, 4.6, 5.0, 6.2, 7.8, 6.4, 5.5, 5.8)
        val buckets = curve.map { v -> if (v < 0) 0.012 to 0.0 else (v * 2.1 / 100) to 2100.0 }
        val liters = buckets.sumOf { it.first }
        val meters = buckets.sumOf { it.second }
        val trip = dev.openboxauto.obd.FuelTrip.Snapshot(true, System.currentTimeMillis() - 38 * 60_000L, liters, meters, buckets, 120_000L)
        val unit = dev.openboxauto.obd.FuelPrefs.unit(c)
        val left = 31.0
        return dev.openboxauto.obd.FuelData(l100[k], l100[k] * kmh[k] / 100, trip, left, left / (liters / (meters / 1000) * 100) * 100,
            62.0, 1.85 * liters, unit)
    }

    fun fuel(c: Context, style: String): Preview {
        val card = card(c, R.string.fuel_card, FuelStyle.ACCENT)
        val view = FuelView(c, style)
        card.addView(view, fill().apply { topMargin = c.dp(4) })
        view.set(fuelData(c, 0))
        var beat = 0
        return Preview(card, tick = { if (++beat % 2 == 0) view.set(fuelData(c, beat / 2)) })
    }

    /** Cruscotto OBD a tutto schermo: un riquadro intero (800x400 dp) rimpicciolito. */
    fun obdDash(c: Context, style: String): Preview {
        val view = ObdClusterView(c).apply { this.style = style }
        fun state(beat: Int) = Obd.State(status = Obd.Status.CONNECTED, device = "OBD", values = obdValues(beat), mil = false, dtcs = emptyList())
        view.update(state(0), null)
        view.setBackgroundColor(0xFF0B0E12.toInt())
        var beat = 0
        return Preview(view, 640, 320, tick = { if (++beat % 2 == 0) view.update(state(beat / 2), null) })
    }

    // ---- Chiamate ----

    /** Nomi inventati e nessun numero; a turno un contatto si muove come se lo si toccasse. */
    fun calls(c: Context, style: String): Preview {
        val card = card(c, R.string.calls_card, dev.openboxauto.calls.CallsUi.ACCENT)
        val face = CallsFace(c, style) {}
        face.show(listOf("Anna", "Leo", "Sofia", "Marco").mapIndexed { i, n -> dev.openboxauto.calls.CallContact("$i", n, "", i) }, null)
        card.addView(face, fill().apply { topMargin = c.dp(4) })
        var beat = 0
        return Preview(card, tick = { if (++beat % 2 == 0 && face.cells.isNotEmpty()) face.cells[beat / 2 % face.cells.size].nudge() })
    }

    // ---- Radio ----

    /** Radio inventate: niente nomi veri nelle schermate. */
    private val STATIONS = listOf("Radio Luna", "Onda Blu", "Città Viva", "Nota Rock", "Jazz Club", "Mare FM").mapIndexed { i, n ->
        dev.openboxauto.radio.Station("finta$i", n, "") }

    private fun onAir(c: Context) = RadioFace.Now(STATIONS[0], STATIONS[0].name, c.getString(R.string.radio_on_air), on = true, playing = true, favorites = STATIONS.drop(1))

    internal fun radio(c: Context, style: RadioStyle.Style): Preview {
        val card = card(c, R.string.radio_name, style.accent)
        if (style.id != "classic") card.background = RadioFace.back(c, style)
        val face = RadioFace(c, style, dev.openboxauto.radio.FakeBeat)
        face.show(CARD_W - 28, CARD_H - 34, onAir(c))
        card.addView(face.view, fill())
        return Preview(card)
    }

    /** La pagina intera: il riquadro di sinistra nello stile, accanto un elenco finto. */
    internal fun radioTuner(c: Context, style: RadioStyle.Style): Preview {
        fun chip(text: String, on: Boolean) = TextView(c).apply {
            RadioUi.line(this, 15f, if (on) 0xFF1A1016.toInt() else Color.WHITE)
            this.text = text
            gravity = Gravity.CENTER
            setPadding(c.dp(14), 0, c.dp(14), 0)
            background = GradientDrawable().apply { setColor(if (on) style.accent else 0xFF262E39.toInt()); cornerRadius = c.dp(21).toFloat() }
        }
        val face = RadioFace(c, style, dev.openboxauto.radio.FakeBeat)
        face.show(196, 280, onAir(c).let { RadioFace.Now(it.station, it.name, it.text, it.on, it.playing, emptyList()) })
        val left = LinearLayout(c).apply {
            background = RadioFace.back(c, style)
            setPadding(c.dp(12), c.dp(10), c.dp(12), c.dp(10))
            addView(face.view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        val right = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(c).apply {
                for ((i, t) in listOf(R.string.radio_favorites, R.string.radio_popular, R.string.radio_all).withIndex())
                    addView(chip(c.getString(t), i == 0), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, c.dp(42)).apply { marginEnd = c.dp(6) })
            })
            for ((i, s) in STATIONS.take(4).withIndex()) addView(LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(StationArt(c, true).apply { set(s) }, LinearLayout.LayoutParams(c.dp(46), c.dp(46)))
                addView(TextView(c).apply {
                    RadioUi.line(this, 17f, if (i == 0) style.accent else Color.WHITE, i == 0)
                    text = s.name
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = c.dp(12) })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, c.dp(60)))
        }
        return Preview(LinearLayout(c).apply {
            setPadding(c.dp(10), c.dp(10), c.dp(10), c.dp(10))
            setBackgroundColor(0xFF0B0E12.toInt())
            addView(left, LinearLayout.LayoutParams(c.dp(220), LinearLayout.LayoutParams.MATCH_PARENT).apply { marginEnd = c.dp(14) })
            addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }, 640, 320)
    }
}
