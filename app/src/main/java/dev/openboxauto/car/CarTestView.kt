package dev.openboxauto.car

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Schermata di prova sullo schermo dell'auto:
 * - orologio e pallina animata con gli fps: l'immagine deve restare fluida anche in marcia;
 * - sei tasti che contano i tocchi: verifica onClick;
 * - una lista lunga: verifica scorrimento e fling (modalita' pan).
 */
class CarTestView(context: Context, info: String) : LinearLayout(context) {

    private val clock = TextView(context)
    private val counters = IntArray(6)
    private val tiles = mutableListOf<TextView>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.ITALY)
    private val ticker = object : Runnable {
        override fun run() {
            clock.text = fmt.format(Date())
            postDelayed(this, 1000)
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF101418.toInt())
        val m = dp(8)

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(m * 2, m, m * 2, m)
        }
        clock.apply {
            textSize = 28f
            setTextColor(Color.WHITE)
        }
        val title = TextView(context).apply {
            text = "OpenBoxAuto · prova  ·  $info"
            textSize = 14f
            setTextColor(0xFFB0BEC5.toInt())
            setPadding(m * 2, 0, 0, 0)
        }
        header.addView(clock)
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(BallView(context), LayoutParams(dp(180), dp(40)))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        val body = LinearLayout(context).apply { orientation = HORIZONTAL }

        val grid = GridLayout(context).apply {
            rowCount = 2
            columnCount = 3
        }
        val colors = intArrayOf(0xFF1565C0.toInt(), 0xFF2E7D32.toInt(), 0xFFEF6C00.toInt(),
            0xFF6A1B9A.toInt(), 0xFFC62828.toInt(), 0xFF00838F.toInt())
        for (i in 0 until 6) {
            val tile = TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 22f
                setTextColor(Color.WHITE)
                setBackgroundColor(colors[i])
                setOnClickListener {
                    counters[i]++
                    updateTile(i)
                    alpha = 0.6f
                    postDelayed({ alpha = 1f }, 150)
                }
            }
            tiles.add(tile)
            updateTile(i)
            val lp = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED, 1f),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                height = 0
                setMargins(m, m, m, m)
            }
            grid.addView(tile, lp)
        }
        body.addView(grid, LayoutParams(0, LayoutParams.MATCH_PARENT, 3f))

        val list = LinearLayout(context).apply { orientation = VERTICAL }
        for (n in 1..60) {
            list.addView(TextView(context).apply {
                text = "Riga $n"
                textSize = 20f
                setTextColor(if (n % 2 == 0) Color.WHITE else 0xFFB0BEC5.toInt())
                setPadding(m * 2, m * 2, m * 2, m * 2)
            })
        }
        val scroll = ScrollView(context).apply { addView(list) }
        body.addView(scroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 2f))

        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Tiene il contenuto fuori dalle barre di pulsanti di Android Auto. */
    fun setVisibleArea(area: Rect, width: Int, height: Int) {
        setPadding(area.left, area.top, (width - area.right).coerceAtLeast(0),
            (height - area.bottom).coerceAtLeast(0))
    }

    fun reset() {
        counters.fill(0)
        for (i in tiles.indices) updateTile(i)
    }

    private fun updateTile(i: Int) {
        tiles[i].text = "Tasto ${i + 1}\n${counters[i]}"
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post(ticker)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

/** Pallina che rimbalza e contatore fps: se si ferma o scatta, la superficie non viene aggiornata. */
private class BallView(context: Context) : View(context) {
    private val ball = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4FC3F7.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
    }
    private var x = 0f
    private var dir = 1f
    private var frames = 0
    private var fps = 0
    private var windowStart = SystemClock.uptimeMillis()

    override fun onDraw(canvas: Canvas) {
        val r = height / 3f
        val track = width * 0.55f
        x += dir * 4f
        if (x > track - r) { x = track - r; dir = -1f }
        if (x < r) { x = r; dir = 1f }
        canvas.drawCircle(x, height / 2f, r, ball)
        canvas.drawText("$fps fps", track + 8f, height / 2f + 10f, text)

        frames++
        val now = SystemClock.uptimeMillis()
        if (now - windowStart >= 1000) {
            fps = frames
            frames = 0
            windowStart = now
        }
        postInvalidateOnAnimation()
    }
}
