package dev.openboxauto

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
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

    /** Galleria (l'app Foto del telefono). L'immagine si copia subito: il permesso sull'URI non serve dopo. */
    private val pickGallery = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.data?.let { addImages(listOf(it)) }
    }

    /** Selettore dei file: qualsiasi cartella (Download, WhatsApp, schede SD...), anche piu' immagini. */
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) addImages(uris)
    }

    /** Lo sfondo del telefono si legge solo col permesso sulla memoria (fino ad Android 12). */
    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) copyPhoneWallpaper()
        else Toast.makeText(this, getString(R.string.car_theme_no_storage_permission), Toast.LENGTH_LONG).show()
    }

    /** Copia le immagini nella raccolta; la prima diventa lo sfondo. */
    private fun addImages(uris: List<Uri>) {
        Toast.makeText(this, resources.getQuantityString(R.plurals.car_theme_preparing, uris.size, uris.size), Toast.LENGTH_SHORT).show()
        Thread {
            var bad = 0
            uris.forEachIndexed { i, uri -> if (!CarTheme.saveImage(applicationContext, uri, select = i == 0)) bad++ }
            runOnUiThread {
                if (bad > 0) Toast.makeText(this, resources.getQuantityString(R.plurals.car_theme_unreadable, bad, bad), Toast.LENGTH_LONG).show()
                build()
            }
        }.start()
    }

    private fun copyPhoneWallpaper() {
        Thread {
            val ok = CarTheme.savePhoneWallpaper(applicationContext)
            runOnUiThread {
                if (!ok) Toast.makeText(this, getString(R.string.car_theme_wallpaper_unreadable), Toast.LENGTH_LONG).show()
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
            text = getString(R.string.car_theme_title)
            textSize = 24f
            setTextColor(PhoneUi.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        })
        root.addView(hint(getString(R.string.car_theme_intro)))

        root.addView(preview(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150)).apply {
            topMargin = dp(12)
        })

        // ---- sfondo ----
        root.addView(heading(getString(R.string.car_theme_background)))
        val current = CarTheme.background(this)
        val tiles = mutableListOf<View>()
        tiles += tile(getString(R.string.car_theme_default), solid(CarTheme.DEFAULT_COLOR), current == CarTheme.BG_DEFAULT) {
            CarTheme.setBackground(this, CarTheme.BG_DEFAULT); build()
        }
        CarTheme.gradients.forEach { g ->
            val value = "g:${g.id}"
            tiles += tile(g.label, CarTheme.gradient(g), current == value) {
                CarTheme.setBackground(this, value); build()
            }
        }
        grid(tiles, 3, dp(64))

        // ---- immagini del telefono ----
        root.addView(heading(getString(R.string.car_theme_your_images)))
        val images = CarTheme.images(this)
        if (images.isEmpty()) {
            root.addView(hint(getString(R.string.car_theme_no_images)))
        } else {
            grid(images.mapIndexed { i, name ->
                val value = "img:$name"
                tile(getString(R.string.car_theme_photo_n, i + 1), CarTheme.thumbnailDrawable(this, name, dp(160)) ?: solid(0xFF2A2F36.toInt()),
                    current == value, onLong = { confirmRemove(name) }) {
                    CarTheme.setBackground(this, value); build()
                }
            }, 3, dp(64))
            root.addView(hint(getString(R.string.car_theme_long_press_remove)))
        }
        val buttons = LinearLayout(this)
        fun button(label: String, action: () -> Unit) = buttons.addView(
            PhoneUi.button(this, label, primary = buttons.childCount == 0, onClick = action).apply {
                textSize = 13f
                setPadding(dp(6), dp(12), dp(6), dp(12))
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(4), dp(8), dp(4), 0) })
        button(getString(R.string.car_theme_gallery)) { chooseFromGallery() }
        button(getString(R.string.car_theme_folders)) { pickFiles.launch(arrayOf("image/*")) }
        button(getString(R.string.car_theme_phone_wallpaper)) { choosePhoneWallpaper() }
        root.addView(buttons)
        root.addView(hint(getString(R.string.car_theme_images_note)))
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
        scenes(getString(R.string.car_theme_landscapes), dev.openboxauto.car.CarScenes.landscapes)
        scenes(getString(R.string.car_theme_abstracts), dev.openboxauto.car.CarScenes.abstracts)

        // ---- accento ----
        root.addView(heading(getString(R.string.car_theme_accent_title)))
        val accent = CarTheme.accent(this)
        val swatches = CarTheme.accents.map { a ->
            swatch(a, accent == a.color) { CarTheme.setAccent(this, a.color); build() }
        }
        grid(swatches, 4, LinearLayout.LayoutParams.WRAP_CONTENT)
        root.addView(hint(getString(R.string.car_theme_accent_note)))

        // ---- giorno e notte ----
        root.addView(heading(getString(R.string.car_theme_night_heading)))
        val night = PhoneUi.section(this, "")
        PhoneUi.row(night, R.drawable.ic_moon, PhoneUi.LAVENDER, getString(R.string.car_daynight_title), dayNightLabel()) {
            chooseDayNight()
        }
        root.addView(night, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = PhoneUi.dp(this@CarThemeActivity, 4)
        })
        root.addView(hint(getString(R.string.car_daynight_note)))
    }

    /** "Automatico (auto) · ora notte". */
    private fun dayNightLabel(): String {
        CarTheme.refreshNight(this)
        val now = getString(if (CarTheme.dimmed(this)) R.string.car_daynight_now_night else R.string.car_daynight_now_day)
        return "${CarTheme.modeLabel(CarTheme.dayNightMode(this))} · $now"
    }

    private fun chooseDayNight() {
        val modes = CarTheme.modes
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.car_daynight_title))
            .setSingleChoiceItems(modes.map { CarTheme.modeLabel(it) }.toTypedArray(),
                modes.indexOf(CarTheme.dayNightMode(this)).coerceAtLeast(0)) { d, which ->
                CarTheme.setDayNightMode(this, modes[which])
                d.dismiss()
                build()
            }
            .setNegativeButton(getString(R.string.car_theme_cancel), null)
            .show()
    }

    /** L'app Foto del telefono; se non c'e', il selettore dei file. */
    private fun chooseFromGallery() {
        val intent = Intent(Intent.ACTION_PICK).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
        if (intent.resolveActivity(packageManager) != null) pickGallery.launch(intent)
        else pickFiles.launch(arrayOf("image/*"))
    }

    private fun choosePhoneWallpaper() {
        val needs = Build.VERSION.SDK_INT <= 32 &&
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needs) askStorage.launch(Manifest.permission.READ_EXTERNAL_STORAGE) else copyPhoneWallpaper()
    }

    private fun confirmRemove(name: String) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.car_theme_remove_title))
            .setMessage(getString(R.string.car_theme_remove_message))
            .setPositiveButton(getString(R.string.car_theme_remove)) { _, _ -> CarTheme.removeImage(this, name); build() }
            .setNegativeButton(getString(R.string.car_theme_cancel), null)
            .show()
    }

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
        box.addView(mini(getString(R.string.car_theme_preview_time), 0xFF7FB2FF.toInt(), "12:34"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(8) })
        box.addView(mini(getString(R.string.car_theme_preview_weather), 0xFFFFC857.toInt(), "☀ 18°"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        return box
    }

    private fun tile(label: String, bg: Drawable, selected: Boolean, onLong: (() -> Unit)? = null, onClick: () -> Unit): View =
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
            if (onLong != null) setOnLongClickListener { onLong(); true }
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
