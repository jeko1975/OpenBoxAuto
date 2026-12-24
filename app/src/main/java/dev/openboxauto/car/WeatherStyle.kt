package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import androidx.annotation.StringRes
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.R
import dev.openboxauto.Weather
import dev.openboxauto.tr
import kotlin.math.max
import kotlin.math.min

/**
 * Stili della scheda "Meteo", scelti nelle impostazioni sul telefono (valgono per l'auto e per
 * la dashboard del telefono), come quelli dell'orologio, della batteria e del tachimetro.
 */
object WeatherStyle {
    const val KEY = "weather_style"

    /** [id] e' il valore salvato nelle preferenze; nome e descrizione sono tradotti. */
    class Style(val id: String, @StringRes private val labelRes: Int, @StringRes private val hintRes: Int) {
        val label: String get() = tr(labelRes)
        val hint: String get() = tr(hintRes)
    }

    val all = listOf(
        Style("sky", R.string.info_wstyle_sky, R.string.info_wstyle_sky_hint),
        Style("big", R.string.info_wstyle_big, R.string.info_wstyle_big_hint),
        Style("chart", R.string.info_wstyle_chart, R.string.info_wstyle_chart_hint),
        Style("hours", R.string.info_wstyle_hours, R.string.info_wstyle_hours_hint),
        Style("minimal", R.string.info_wstyle_minimal, R.string.info_wstyle_minimal_hint),
    )

    /** Stile salvato; un valore sconosciuto torna al cielo (lo stile di sempre). */
    fun get(context: Context): String {
        val id = LauncherPrefs.prefs(context).getString(KEY, null)
        return if (all.any { it.id == id }) id!! else "sky"
    }

    fun set(context: Context, id: String) {
        LauncherPrefs.prefs(context).edit().putString(KEY, id).apply()
    }

    fun label(context: Context): String = all.first { it.id == get(context) }.label
}

/**
 * Grafico delle prossime ore per lo stile "chart": curva delle temperature (adesso + le ore
 * della scheda) con l'area sfumata sotto, icone animate sopra i punti, temperatura su ogni
 * punto, ora in basso e una barretta azzurra per la probabilita' di pioggia.
 */
class WeatherChartView(context: Context) : View(context) {

    private class Point(val label: String, val temp: Double, val code: Int, val isDay: Boolean, val rain: Int)

    private val d = resources.displayMetrics.density
    private val clock = IconClock(this).apply { fps = IconClock.CALM_FPS }
    private val painter = WeatherIconPainter()
    private var points: List<Point> = emptyList()

    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * resources.displayMetrics.density
        color = Color.WHITE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val area = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val rainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC8CC8FF.toInt() }
    private val temp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(3f * resources.displayMetrics.density, 0f, resources.displayMetrics.density, 0xB3000000.toInt())
    }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD5DDE7.toInt(); textAlign = Paint.Align.CENTER
        setShadowLayer(3f * resources.displayMetrics.density, 0f, resources.displayMetrics.density, 0xB3000000.toInt())
    }
    private val path = Path()

    /** Adesso ([w] attuale) piu' le prossime ore; null = niente dati. */
    fun set(w: Weather.Now?) {
        points = if (w == null) emptyList() else
            listOf(Point(tr(R.string.info_weather_now), w.temperature, w.code, w.isDay, 0)) +
                w.hours.map { Point(it.label, it.temperature, it.code, it.isDay, it.rain) }
        clock.update(points.isNotEmpty())
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        clock.update(points.isNotEmpty())
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        clock.update(points.isNotEmpty())
    }

    override fun onDetachedFromWindow() {
        clock.stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val n = points.size
        if (n < 2 || width < 40 || height < 40) return
        val h = height.toFloat()
        val colW = width.toFloat() / n
        // Fasce dall'alto: icona, temperatura, curva, ora in basso.
        val icon = min(colW * 0.5f, h * 0.24f)
        label.textSize = max(9f * d, min(h * 0.11f, 12f * d))
        temp.textSize = max(10f * d, min(h * 0.13f, 14f * d))
        val curveTop = icon + temp.textSize * 1.5f
        val curveBottom = h - label.textSize * 1.8f
        if (curveBottom - curveTop < 6 * d) return
        val lo = points.minOf { it.temp }
        val hi = points.maxOf { it.temp }
        val span = max(hi - lo, 3.0)
        val mid = (hi + lo) / 2
        fun x(i: Int) = colW * (i + 0.5f)
        fun y(t: Double) = (curveBottom - (curveBottom - curveTop) * ((t - (mid - span / 2)) / span)).toFloat()

        // Pioggia: barretta in fondo alla colonna, alta quanto la probabilita'.
        points.forEachIndexed { i, p ->
            if (p.rain >= 10) {
                val bh = (curveBottom - curveTop) * 0.5f * p.rain / 100f
                val bw = min(colW * 0.18f, 8 * d)
                c.drawRoundRect(x(i) - bw / 2, curveBottom - bh, x(i) + bw / 2, curveBottom, bw / 2, bw / 2, rainPaint)
            }
        }
        // Curva morbida (Catmull-Rom in Bezier) e area sfumata sotto.
        path.reset()
        path.moveTo(x(0), y(points[0].temp))
        for (i in 0 until n - 1) {
            val p0 = points[max(i - 1, 0)]; val p1 = points[i]; val p2 = points[i + 1]; val p3 = points[min(i + 2, n - 1)]
            val x0 = x(max(i - 1, 0)); val x1 = x(i); val x2 = x(i + 1); val x3 = x(min(i + 2, n - 1))
            path.cubicTo(
                x1 + (x2 - x0) / 6f, y(p1.temp) + (y(p2.temp) - y(p0.temp)) / 6f,
                x2 - (x3 - x1) / 6f, y(p2.temp) - (y(p3.temp) - y(p1.temp)) / 6f,
                x2, y(p2.temp))
        }
        val fillPath = Path(path).apply {
            lineTo(x(n - 1), curveBottom); lineTo(x(0), curveBottom); close()
        }
        area.shader = LinearGradient(0f, curveTop, 0f, curveBottom, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawPath(fillPath, area)
        c.drawPath(path, curve)
        val unit = dev.openboxauto.Temperature.unit(context)
        points.forEachIndexed { i, p ->
            val py = y(p.temp)
            c.drawCircle(x(i), py, 3.2f * d, dot)
            c.drawText(unit.degrees(p.temp), x(i), min(py - 6 * d, curveTop - 2 * d).coerceAtLeast(icon + temp.textSize), temp)
            c.save()
            c.translate(x(i) - icon / 2, 0f)
            painter.draw(c, p.code, p.isDay, icon, clock.t + i * 0.7f)
            c.restore()
            c.drawText(p.label, x(i), h - label.textSize * 0.5f, label)
        }
    }
}
