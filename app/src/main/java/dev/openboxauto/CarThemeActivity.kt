package dev.openboxauto

import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.openboxauto.car.CarTheme

/**
 * "Sfondo e tema dell'auto", sul telefono: anteprime cliccabili dello sfondo (colore
 * predefinito, sfumature scure, immagine del telefono) e del colore dei titoli delle schede.
 * Le scelte si vedono subito sullo schermo dell'auto (`CarTheme.applyBackground`).
 */
class CarThemeActivity : ComponentActivity() {

    private lateinit var root: LinearLayout
    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    /** Selettore di sistema: l'immagine si copia subito, il permesso sull'URI non serve dopo. */
    private val pickImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, "Preparo l'immagine…", Toast.LENGTH_SHORT).show()
        Thread {
            val ok = CarTheme.saveImage(applicationContext, uri)
            runOnUiThread {
                if (!ok) Toast.makeText(this, "Immagine non leggibile", Toast.LENGTH_LONG).show()
                build()
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(root)
        })
        build()
    }

    private fun build() {
        root.removeAllViews()
        root.addView(TextView(this).apply {
            text = "Sfondo e tema dell'auto"
            textSize = 22f
        })
        root.addView(hint("Le scelte si vedono subito sullo schermo dell'auto, nei widget e nella griglia delle app."))

        root.addView(preview(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150)).apply {
            topMargin = dp(12)
        })

        // ---- sfondo ----
        root.addView(heading("Sfondo"))
        val current = CarTheme.background(this)
        val tiles = mutableListOf<View>()
        tiles += tile("Predefinito", solid(CarTheme.DEFAULT_COLOR), current == CarTheme.BG_DEFAULT) {
            CarTheme.setBackground(this, CarTheme.BG_DEFAULT); build()
        }
        CarTheme.gradients.forEach { g ->
            val value = "g:${g.id}"
            tiles += tile(g.label, CarTheme.gradient(g), current == value) {
                CarTheme.setBackground(this, value); build()
            }
        }
        val hasImage = CarTheme.hasImage(this)
        tiles += tile(
            if (hasImage) "Immagine" else "＋ Immagine",
            CarTheme.drawable(this, CarTheme.BG_IMAGE) ?: solid(0xFF2A2F36.toInt()),
            current == CarTheme.BG_IMAGE,
        ) {
            if (hasImage) { CarTheme.setBackground(this, CarTheme.BG_IMAGE); build() } else chooseImage()
        }
        grid(tiles, 3, dp(64))
        // Sfondi disegnati: cinque paesaggi e cinque astratti.
        fun scenes(title: String, list: List<dev.openboxauto.car.CarScenes.Scene>) {
            root.addView(heading(title))
            grid(list.map { s ->
                val value = "s:${s.id}"
                tile(s.label, dev.openboxauto.car.CarScenes.drawable(s.id)!!, current == value) {
                    CarTheme.setBackground(this, value); build()
                }
            }, 3, dp(64))
        }
        scenes("Paesaggi", dev.openboxauto.car.CarScenes.landscapes)
        scenes("Astratti", dev.openboxauto.car.CarScenes.abstracts)
        root.addView(Button(this).apply {
            text = if (hasImage) "Scegli un'altra immagine dal telefono" else "Scegli un'immagine dal telefono"
            setOnClickListener { chooseImage() }
        })
        root.addView(hint("L'immagine viene copiata nell'app, ridotta e scurita da un velo perche' le schede restino leggibili."))

        // ---- accento ----
        root.addView(heading("Colore dei titoli delle schede"))
        val accent = CarTheme.accent(this)
        val swatches = CarTheme.accents.map { a ->
            swatch(a, accent == a.color) { CarTheme.setAccent(this, a.color); build() }
        }
        grid(swatches, 4, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(hint("\"Per scheda\" lascia a ogni scheda il suo colore; gli altri danno a tutti i titoli lo stesso accento."))
    }

    private fun chooseImage() = pickImage.launch(arrayOf("image/*"))

    // ---- pezzi ----

    /** Anteprima: lo sfondo scelto con due schede finte, colori come sull'auto. */
    private fun preview(): View {
        val box = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = CarTheme.drawable(this@CarThemeActivity) ?: solid(CarTheme.DEFAULT_COLOR)
            rounded(this, 14)
        }
        fun mini(title: String, color: Int, value: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF1A1F27.toInt(), 0xFF141820.toInt())).apply { cornerRadius = dp(14).toFloat() }
            addView(TextView(context).apply {
                text = title.uppercase()
                setTextColor(CarTheme.titleColor(context, color))
                textSize = 10f
                letterSpacing = 0.12f
                typeface = Typeface.DEFAULT_BOLD
            })
            addView(TextView(context).apply {
                text = value
                setTextColor(Color.WHITE)
                textSize = 30f
                typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
                maxLines = 1
            })
        }
        // Stessi colori per tipo di CarDashboardActivity (Ora, Meteo).
        box.addView(mini("Ora", 0xFF7FB2FF.toInt(), "12:34"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(8) })
        box.addView(mini("Meteo", 0xFFFFC857.toInt(), "☀ 18°"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        return box
    }

    private fun tile(label: String, bg: Drawable, selected: Boolean, onClick: () -> Unit): View =
        FrameLayout(this).apply {
            background = bg
            rounded(this, 12)
            if (selected) foreground = GradientDrawable().apply {
                setStroke(dp(3), Color.WHITE)
                cornerRadius = dp(12).toFloat()
            }
            addView(TextView(context).apply {
                text = if (selected) "✓ $label" else label
                setTextColor(Color.WHITE)
                textSize = 12f
                setShadowLayer(4f, 0f, 1f, Color.BLACK)
                setPadding(dp(8), 0, dp(8), dp(6))
            }, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START))
            setOnClickListener { onClick() }
        }

    private fun swatch(a: CarTheme.Accent, selected: Boolean, onClick: () -> Unit): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(6))
            val dot = View(context).apply {
                background = if (a.color == 0) {
                    // "Per scheda": i colori dei tipi di scheda in un cerchio a spicchi.
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        gradientType = GradientDrawable.SWEEP_GRADIENT
                        colors = intArrayOf(0xFF7FB2FF.toInt(), 0xFFFFC857.toInt(), 0xFF5EE0A0.toInt(),
                            0xFFFF7A6B.toInt(), 0xFFB59CFF.toInt(), 0xFFFF9BD2.toInt(), 0xFF7FB2FF.toInt())
                        if (selected) setStroke(dp(3), Color.WHITE)
                    }
                } else GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(a.color)
                    if (selected) setStroke(dp(3), Color.WHITE) else setStroke(dp(1), 0x40FFFFFF)
                }
            }
            addView(dot, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(TextView(context).apply {
                text = if (selected) "✓ ${a.label}" else a.label
                textSize = 12f
                gravity = Gravity.CENTER
                maxLines = 1
            })
            setOnClickListener { onClick() }
        }

    private fun grid(items: List<View>, cols: Int, height: Int) {
        items.chunked(cols).forEach { row ->
            val line = LinearLayout(this)
            row.forEach {
                line.addView(it, LinearLayout.LayoutParams(0, height, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            repeat(cols - row.size) {
                line.addView(View(this), LinearLayout.LayoutParams(0, height, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            root.addView(line)
        }
    }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(16), 0, dp(4))
    }

    private fun hint(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        alpha = 0.75f
        setPadding(0, dp(4), 0, 0)
    }

    private fun solid(color: Int) = GradientDrawable().apply { setColor(color) }

    /** Angoli arrotondati per qualsiasi sfondo, anche l'immagine. */
    private fun rounded(v: View, radiusDp: Int) {
        val r = dp(radiusDp).toFloat()
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
        v.clipToOutline = true
    }
}
