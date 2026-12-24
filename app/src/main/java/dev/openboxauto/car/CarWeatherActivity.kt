package dev.openboxauto.car

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.TempUnit
import dev.openboxauto.Temperature
import dev.openboxauto.Weather
import dev.openboxauto.WeatherKeeper
import dev.openboxauto.drive.RouteWeather
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Meteo a tutto schermo per lo schermo dell'auto, in orizzontale. Esiste perche' l'app Meteo
 * di ColorOS e' bloccata in verticale: sull'auto si vedeva in una striscia al centro, e su
 * Android 11 non si puo' forzarla in orizzontale.
 *
 * Da leggere a colpo d'occhio: temperatura e condizione grandi in alto a sinistra, i prossimi
 * giorni a destra, una fila di valori (pioggia, vento, umidita', sole, aria) e in basso le
 * prossime ore con il grafico della temperatura e le barre della pioggia. Tutto sta nello
 * schermo senza scorrere: i testi si scalano sull'altezza del riquadro e quanti giorni, valori
 * e ore mostrare si decide dalla larghezza (anche nello schermo diviso).
 *
 * Sfondo secondo il tempo e giorno/notte ([SkyView]), animato per circa 15 secondi all'ingresso;
 * vicino ad alba e tramonto con sereno si usa una scena di [CarScenes]. Niente pulsanti: un tocco ovunque aggiorna, uno scorrimento orizzontale o
 * Indietro torna ai widget. La fascia alta (~88 px) puo' essere coperta per qualche secondo dal
 * pulsante di Android Auto in alto a destra, per questo li' ci sono solo informazioni.
 *
 * Una variante per riquadro ([CarWeatherActivity2]), nello stesso task del cruscotto di quel
 * riquadro: si apre sopra i widget e Indietro ci torna.
 */
open class CarWeatherActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    /** Cielo animato dietro il contenuto: resta lo stesso fra una ricostruzione e l'altra. */
    private lateinit var sky: SkyView

    private val density get() = resources.displayMetrics.density
    /** Scala dei testi e degli spazi, dall'altezza del riquadro (1 = 400 dp). */
    private var scale = 1f
    private fun px(dpValue: Float) = (dpValue * density * scale).roundToInt()

    private var lastLocation: Location? = null
    private var locationManager: LocationManager? = null
    private val loading get() = WeatherKeeper.loading
    private val failed get() = WeatherKeeper.failed
    private var backdropKey: String? = null

    private val pane: Int get() = if (this is CarWeatherActivity2) 1 else 0

    // Scorrimento orizzontale: si torna ai widget, come dalla griglia delle app.
    private val swipe by lazy {
        PaneSwipe((CarDashboardActivity.SWIPE_DP * density), onLeft = { close("scorrimento") }, onRight = { close("scorrimento") })
    }
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    /** Unita' delle temperature con cui e' disegnata la schermata. */
    private var unit = TempUnit.CELSIUS

    private val tick = object : Runnable {
        override fun run() {
            // Ogni minuto: sfondo (giorno/notte dell'auto, velo notturno) e, se e' ora, i dati.
            updateBackdrop()
            refresh(false)
            // Dato diventato vecchio, o unita' cambiata dal telefono.
            if (oldShown != Weather.stale() || routeShown != RouteWeather.summary(this@CarWeatherActivity) || Temperature.unit(this@CarWeatherActivity) != unit) render()
            handler.postDelayed(this, 60_000L)
        }
    }
    private var oldShown = false
    private var routeShown: String? = null
    /** Dato arrivato, chiesto da qui o no; se mancava l'aria, la si chiede adesso. */
    private val weatherListener: () -> Unit = { render(); refresh(false) }

    private val locationListener = LocationListener { loc ->
        val first = lastLocation == null
        lastLocation = loc
        if (first) refresh(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        root.setBackgroundColor(CarTheme.DEFAULT_COLOR)
        sky = SkyView(this)
        setContentView(root)
        CarTheme.applyNight(root) // tema notte del cruscotto, anche qui
        // Misura cambiata (schermo diviso, zoom): si ricostruisce alla nuova misura.
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) root.post { render() }
        }
        Diag.log("Meteo auto sul display ${CarPaneState.displayIdOf(this)} (riquadro $pane)")
    }

    override fun onResume() {
        super.onResume()
        WeatherKeeper.addListener(weatherListener)
        startLocation()
        render()
        // Appena entrati il cielo si muove per circa 15 secondi, poi si ferma.
        sky.animateIn()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        WeatherKeeper.removeListener(weatherListener)
        locationManager?.removeUpdates(locationListener)
        sky.stop()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        root.post { render() }
    }

    // ---- tocchi ----

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        swipe.onTouch(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; downAt = SystemClock.uptimeMillis() }
            MotionEvent.ACTION_UP -> {
                // Tocco breve e fermo, ovunque: aggiorna. Lo scorrimento lo gestisce PaneSwipe.
                val slop = ViewConfiguration.get(this).scaledTouchSlop * 2
                if (hypot(ev.x - downX, ev.y - downY) <= slop && SystemClock.uptimeMillis() - downAt < 800) {
                    Diag.log("Meteo auto: tocco, aggiorno")
                    sky.animateIn()
                    refresh(true)
                }
            }
        }
        return true
    }

    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() = close("Indietro")

    /**
     * Torna ai widget del riquadro. Di solito la schermata sta sopra il cruscotto nello stesso
     * task e basta chiuderla; se e' sola nel task (aperta da adb) si apre prima il cruscotto,
     * altrimenti il display resterebbe vuoto e l'auto mostrerebbe l'ultima immagine, ferma.
     */
    private fun close(why: String) {
        Diag.log("Meteo auto: chiudo ($why)")
        if (isTaskRoot) {
            val service = ServiceBridge.service
            val displayId = CarPaneState.displayIdOf(this)
            if (service != null && displayId >= 0) {
                val comp = CarDashboardActivity.component(pane)
                Thread { runCatching { service.launch(displayId, comp) }.onFailure { Diag.error("ritorno ai widget", it) } }.start()
            }
        }
        finish()
    }

    // ---- dati ----

    private fun refresh(force: Boolean) {
        val loc = lastLocation ?: bestLastKnown() ?: return
        WeatherKeeper.request(this, loc, force, air = true)
    }

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun bestLastKnown(): Location? {
        if (!hasLocation()) return null
        val lm = getSystemService(LocationManager::class.java) ?: return null
        return lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        if (!hasLocation()) return
        val lm = getSystemService(LocationManager::class.java) ?: return
        locationManager = lm
        lastLocation = lastLocation ?: bestLastKnown()
        // Il meteo non chiede precisione: un aggiornamento al minuto o ogni mezzo chilometro.
        for (provider in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)) {
            if (runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) {
                runCatching { lm.requestLocationUpdates(provider, 60_000L, 500f, locationListener, Looper.getMainLooper()) }
            }
        }
        refresh(false)
    }

    // ---- costruzione della schermata ----

    private fun render() {
        val w = root.width
        val h = root.height
        if (w == 0 || h == 0) return
        unit = Temperature.unit(this)
        val wDp = w / density
        val hDp = h / density
        scale = (hDp / 400f).coerceIn(0.8f, 1.3f) * (if (wDp < 600) 0.9f else 1f)
        root.removeAllViews()
        root.addView(sky, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val f = Weather.cachedForecast()
        updateBackdrop()
        oldShown = Weather.stale()
        if (f == null) {
            root.addView(message(when {
                !hasLocation() -> getString(R.string.info_weather_no_location_permission)
                loading -> getString(R.string.info_weather_searching)
                lastLocation == null && bestLastKnown() == null -> getString(R.string.info_weather_waiting_location)
                failed -> getString(R.string.info_weather_unavailable)
                else -> getString(R.string.info_weather_searching)
            }), FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            return
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16f), px(10f), px(16f), px(12f))
        }
        val innerW = w - px(16f) * 2

        // Riga alta: adesso (sinistra) e prossimi giorni (destra), quanti ne stanno.
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val now = nowBlock(f)
        now.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        top.addView(now, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val gap = px(14f)
        val daysFit = ((innerW - now.measuredWidth - gap) / px(DAY_MIN_DP)).coerceIn(0, f.days.size)
        if (daysFit >= 2) {
            top.addView(daysPanel(f.days.take(daysFit)), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                .apply { leftMargin = gap })
        }
        content.addView(top, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Fila dei valori: i piu' utili alla guida per primi, quanti ne stanno.
        val chips = chips(f)
        val chipsFit = (innerW / px(CHIP_MIN_DP)).coerceIn(2, chips.size)
        content.addView(chipsRow(chips.take(chipsFit)), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8f) })

        // Viaggio in corso: quello che si trovera' lungo il percorso, se l'avviso e' acceso.
        routeShown = RouteWeather.summary(this)
        routeShown?.let { s ->
            content.addView(text(s, 17f, Color.WHITE, MEDIUM).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                background = panel()
                setPadding(px(12f), px(6f), px(12f), px(6f))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8f) })
        }

        // Prossime ore: grafico nello spazio che resta.
        val hoursFit = (innerW / px(HOUR_MIN_DP)).coerceIn(4, MAX_HOURS).coerceAtMost(f.hours.size)
        if (hoursFit > 0) {
            val chart = HoursChart(this, f.hours.take(hoursFit), density * scale, unit).apply { background = panel() }
            content.addView(chart, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                .apply { topMargin = px(8f) })
        }
        root.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** Adesso: luogo e ora dei dati, icona animata e temperatura grandi, condizione, percepita e min/max. */
    private fun nowBlock(f: Weather.Forecast): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val c = f.current
        val today = f.days.firstOrNull()
        val updated = getString(R.string.info_weather_updated, Weather.timeLabel(f.time))
        addView(text(listOfNotNull(f.place, updated, f.source).joinToString(" · "), 15f, if (oldShown) OLD else MUTED).apply {
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            maxWidth = (root.width * 0.55f).toInt()
        })
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            // Icona animata grande, come quelle dei giorni e delle ore.
            addView(WeatherIconView(context).apply { setWeather(c.code, c.isDay) },
                LinearLayout.LayoutParams(px(64f), px(64f)))
            addView(text(unit.degrees(c.temperature), 80f, Color.WHITE, LIGHT).apply {
                setPadding(px(8f), 0, 0, 0)
            })
        })
        addView(text(Weather.describe(c.code), 23f, Color.WHITE, MEDIUM).apply { maxLines = 1 })
        val range = today?.let { getString(R.string.info_weather_min_max, unit.whole(it.min), unit.whole(it.max)) }
        addView(text(listOfNotNull(getString(R.string.info_weather_feels_like, unit.whole(c.feelsLike)), range).joinToString(" · "), 16f, SOFT)
            .apply { maxLines = 1 })
    }

    /** Colonne dei giorni: nome, icona animata, massima, minima e pioggia. */
    private fun daysPanel(days: List<Weather.Day>): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = panel()
        setPadding(px(4f), px(6f), px(4f), px(6f))
        days.forEachIndexed { i, d ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                if (i == 0) background = GradientDrawable().apply { setColor(0x22FFFFFF); cornerRadius = px(12f).toFloat() }
                addView(text(d.label, 16f, if (i == 0) Color.WHITE else SOFT, MEDIUM))
                // Icona animata come nella scheda del cruscotto (sempre in movimento mentre si vede).
                addView(WeatherIconView(context).apply { phase = i * 0.45f; setWeather(d.code, true) },
                    LinearLayout.LayoutParams(px(36f), px(36f)).apply { topMargin = px(2f); bottomMargin = px(2f) })
                addView(text(unit.degrees(d.max), 21f, Color.WHITE, MEDIUM))
                addView(text(unit.degrees(d.min), 17f, MUTED))
                addView(text(if (d.rain >= 0) "${d.rain}%" else " ", 14f, if (d.rain >= 40) RAIN_TEXT else MUTED))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                leftMargin = px(2f); rightMargin = px(2f)
            })
        }
    }

    /** Valori secondari, in ordine di utilita' alla guida: etichetta e valore. */
    private fun chips(f: Weather.Forecast): List<Pair<String, String>> {
        val c = f.current
        val today = f.days.firstOrNull()
        val out = mutableListOf<Pair<String, String>>()
        today?.let { d ->
            if (d.rain >= 0) out += getString(R.string.info_chip_rain_today) to (if (d.precipitation >= 0.1)
                "${d.rain}% · ${String.format(Locale.getDefault(), "%.1f", d.precipitation)} mm" else "${d.rain}%")
        }
        out += getString(R.string.info_chip_wind) to "${c.windKmh.roundToInt()} km/h ${Weather.windName(c.windDirection)}".trim()
        if (c.gustKmh > c.windKmh + 5) out += getString(R.string.info_chip_gusts) to "${c.gustKmh.roundToInt()} km/h"
        if (c.humidity >= 0) out += getString(R.string.info_chip_humidity) to "${c.humidity}%"
        // Alba e tramonto restano "7:42" nei dati (servono a twilightScene): si formattano qui.
        today?.sunrise?.let { out += getString(R.string.info_chip_sunrise) to Weather.clockLabel(it) }
        today?.sunset?.let { out += getString(R.string.info_chip_sunset) to Weather.clockLabel(it) }
        f.air?.let { out += getString(R.string.info_chip_air, it.europeanAqi) to it.label }
        today?.uv?.takeIf { it >= 1 }?.let { out += getString(R.string.info_chip_uv_max) to it.roundToInt().toString() }
        return out
    }

    private fun chipsRow(items: List<Pair<String, String>>): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = panel()
        setPadding(px(6f), px(6f), px(6f), px(6f))
        items.forEach { (label, value) ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(text(label, 13f, MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                addView(text(value, 19f, Color.WHITE, MEDIUM).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun message(s: String) = text(s, 24f, Color.WHITE, MEDIUM).apply {
        gravity = Gravity.CENTER
        setPadding(px(32f), px(32f), px(32f), px(32f))
    }

    private fun text(s: String, sp: Float, color: Int, face: Typeface = Typeface.DEFAULT) = TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp * scale)
        typeface = face
        includeFontPadding = false
        gravity = Gravity.CENTER_HORIZONTAL
        // Ombra: i testi restano leggibili anche sopra uno sfondo chiaro (sereno, neve).
        setShadowLayer(6f * density, 0f, 1.5f * density, 0x99000000.toInt())
    }

    /** Fondo semitrasparente dei gruppi: separa e da' contrasto senza coprire lo sfondo. */
    private fun panel() = GradientDrawable().apply {
        setColor(0x47000000)
        cornerRadius = px(16f).toFloat()
    }

    // ---- sfondo ----

    /** Sfondo secondo il tempo, giorno/notte, alba/tramonto e velo notturno dell'auto. */
    private fun updateBackdrop() {
        val f = Weather.cachedForecast()
        val kind = f?.let { Sky.of(it.current.code) } ?: Sky.CLOUDY
        val night = f?.let { !it.current.isDay } ?: CarTheme.carNight(this)
        val scene = f?.let { twilightScene(it, kind) }
        val dim = CarTheme.dimmed(this)
        val key = "$kind/$night/$scene/$dim"
        if (key == backdropKey) return
        backdropKey = key
        // La scena di alba/tramonto sta sotto, come sfondo; cielo, veli e movimento li disegna SkyView.
        root.background = scene?.let { CarScenes.drawable(it) } ?: ColorDrawable(CarTheme.DEFAULT_COLOR)
        // Tempo cambiato (primi dati, notte): si anima di nuovo, come all'ingresso.
        if (sky.configure(kind, night, scene != null, dim) && f != null) sky.animateIn()
    }

    /** Scena di CarScenes vicino ad alba o tramonto (45 minuti) con cielo sereno o poco nuvoloso. */
    private fun twilightScene(f: Weather.Forecast, kind: Sky): String? {
        if (kind != Sky.CLEAR && kind != Sky.PARTLY) return null
        val today = f.days.firstOrNull() ?: return null
        val now = minutes(f.current.localTime.drop(11)) ?: return null
        fun near(t: String?) = minutes(t)?.let { abs(it - now) <= 45 } == true
        return when {
            near(today.sunset) -> "sunset_sea"
            near(today.sunrise) -> "mountains"
            else -> null
        }
    }

    private fun minutes(hhmm: String?): Int? {
        val p = hhmm?.take(5)?.split(":") ?: return null
        return runCatching { p[0].toInt() * 60 + p[1].toInt() }.getOrNull()
    }

    companion object {
        /** Larghezze minime, in dp alla scala 1: decidono quanti giorni, valori e ore stanno. */
        private const val DAY_MIN_DP = 68f
        private const val CHIP_MIN_DP = 118f
        private const val HOUR_MIN_DP = 60f
        private const val MAX_HOURS = 16
        /** Meteo vecchio: ora dei dati in ambra, qui e nella scheda del cruscotto. */
        const val OLD = 0xFFFFC857.toInt()

        private const val MUTED = 0xFFB4BECB.toInt()
        private const val SOFT = 0xFFE3E9F0.toInt()
        private const val RAIN_TEXT = 0xFF9ED0FF.toInt()
        private val LIGHT: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        private val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

        /** Una schermata meteo per riquadro, nello stesso task del cruscotto di quel riquadro. */
        fun component(pane: Int): String =
            if (pane == 0) "dev.openboxauto/.car.CarWeatherActivity"
            else "dev.openboxauto/.car.CarWeatherActivity2"
    }
}

/** Meteo del secondo riquadro: task e affinita' del secondo cruscotto. */
class CarWeatherActivity2 : CarWeatherActivity()

/**
 * Prossime ore in colonne: ora, icona animata, temperatura su una linea morbida e, in basso, le barre
 * della probabilita' di pioggia. Disegnato a mano per stare in qualsiasi altezza: le misure
 * seguono l'altezza della vista, senza superare la scala dei testi della schermata.
 */
@SuppressLint("ViewConstructor")
private class HoursChart(context: Context, private val hours: List<Weather.HourItem>, private val unitMax: Float, private val unit: TempUnit) : View(context) {

    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE3E9F0.toInt(); textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    /** Icone animate delle ore, disegnate qui (una vista per ora sarebbe troppo per il grafico). */
    private val painter = WeatherIconPainter()
    private val clock = IconClock(this)
    private val temp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val rainText = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9ED0FF.toInt(); textAlign = Paint.Align.CENTER }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = LINE; style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val area = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LINE }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val base = Paint().apply { color = 0x33FFFFFF }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clock.update(hours.isNotEmpty())
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        clock.update(hours.isNotEmpty())
    }

    override fun onDetachedFromWindow() {
        clock.stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (hours.isEmpty()) return
        val w = width.toFloat()
        val h = height.toFloat()
        // Unita' (px per "dp"): dall'altezza, con 170 dp come misura piena del grafico.
        val u = min(h / 170f, unitMax)
        val colW = w / hours.size
        val shadow = 0x99000000.toInt()

        // Colonna "Ora" evidenziata, ore di notte un poco piu' scure.
        hours.forEachIndexed { i, hr ->
            val l = i * colW + u * 2
            val r = (i + 1) * colW - u * 2
            when {
                i == 0 -> { shade.color = 0x26FFFFFF; canvas.drawRoundRect(RectF(l, u * 4, r, h - u * 4), u * 10, u * 10, shade) }
                !hr.isDay -> { shade.color = 0x1A000000; canvas.drawRoundRect(RectF(l, u * 4, r, h - u * 4), u * 10, u * 10, shade) }
            }
        }

        label.textSize = 16f * u
        label.setShadowLayer(4f * u, 0f, u, shadow)
        val labelY = u * 8 + label.textSize
        val iconSize = 26f * u
        val iconY = labelY + u * 4 + iconSize
        temp.textSize = 18f * u
        temp.setShadowLayer(4f * u, 0f, u, shadow)
        rainText.textSize = 13f * u

        // Fascia della pioggia in basso, sotto quella della temperatura.
        val rainBottom = h - u * 8
        val rainTop = rainBottom - u * 44
        val tempTop = iconY + u * 8 + temp.textSize + u * 6
        val tempBottom = rainTop - u * 12
        val tMin = hours.minOf { it.temperature }
        val tMax = hours.maxOf { it.temperature }
        val range = max(tMax - tMin, 4.0)
        val mid = (tMax + tMin) / 2
        fun yOf(t: Double) = (tempBottom - ((t - (mid - range / 2)) / range) * (tempBottom - tempTop)).toFloat()
        fun xOf(i: Int) = (i + 0.5f) * colW

        hours.forEachIndexed { i, hr ->
            canvas.drawText(hr.label, xOf(i), labelY, label)
            // Sfasate fra loro, cosi' le ore vicine non si muovono tutte insieme.
            canvas.save()
            canvas.translate(xOf(i) - iconSize / 2, iconY - iconSize)
            painter.draw(canvas, hr.code, hr.isDay, iconSize, clock.t + i * 0.37f)
            canvas.restore()
        }

        // Linea morbida della temperatura (tangenti orizzontali nei punti) e area sotto.
        val path = Path()
        hours.forEachIndexed { i, hr ->
            val x = xOf(i)
            val y = yOf(hr.temperature)
            if (i == 0) path.moveTo(x, y)
            else {
                val px = xOf(i - 1)
                val py = yOf(hours[i - 1].temperature)
                path.cubicTo((px + x) / 2, py, (px + x) / 2, y, x, y)
            }
        }
        if (hours.size > 1) {
            val fillPath = Path(path).apply {
                lineTo(xOf(hours.size - 1), tempBottom + u * 6)
                lineTo(xOf(0), tempBottom + u * 6)
                close()
            }
            area.shader = LinearGradient(0f, tempTop, 0f, tempBottom + u * 6, 0x55FFC857, 0x00FFC857, Shader.TileMode.CLAMP)
            canvas.drawPath(fillPath, area)
            line.strokeWidth = 3.5f * u
            canvas.drawPath(path, line)
        }
        hours.forEachIndexed { i, hr ->
            val x = xOf(i)
            val y = yOf(hr.temperature)
            canvas.drawCircle(x, y, 4.5f * u, dot)
            canvas.drawText(unit.degrees(hr.temperature), x, y - u * 9, temp)
        }

        // Barre della pioggia: altezza = probabilita'; percentuale sopra dalla soglia del 10%.
        canvas.drawRect(0f, rainBottom, w, rainBottom + max(1f, u), base)
        val barMax = rainBottom - rainTop - rainText.textSize - u * 3
        hours.forEachIndexed { i, hr ->
            if (hr.rain < 0) return@forEachIndexed
            val x = xOf(i)
            val bh = barMax * hr.rain / 100f
            val half = min(colW * 0.22f, u * 12)
            bar.color = if (hr.rain >= 50) 0xE04FA3FF.toInt() else 0x994FA3FF.toInt()
            if (bh > 0) canvas.drawRoundRect(RectF(x - half, rainBottom - bh, x + half, rainBottom), u * 3, u * 3, bar)
            if (hr.rain >= 10) canvas.drawText("${hr.rain}%", x, rainBottom - bh - u * 3, rainText)
        }
    }

    companion object {
        private const val LINE = 0xFFFFC857.toInt()
    }
}
