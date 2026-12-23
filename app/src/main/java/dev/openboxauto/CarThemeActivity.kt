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
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import dev.openboxauto.car.CarScenes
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

        // ---- sfondo, per categoria ----
        root.addView(heading(getString(R.string.car_theme_background)))
        val shown = category ?: categoryOf(CarTheme.background(this)).also { category = it }
        root.addView(categoryBar(shown))
        when (shown) {
            CAT_PHOTOS -> photos()
            CAT_PLAIN -> plainColors()
            else -> CarScenes.categories.firstOrNull { it.id == shown }?.let { c ->
                scenes(c)
                if (c.scenes.any { it.animated }) root.addView(hint(getString(R.string.car_cat_animated_note)))
            }
        }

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

    /** Categoria degli sfondi aperta; null = quella dello sfondo in uso. */
    private var category: String? = null

    private fun categoryOf(background: String): String = when {
        background.startsWith("img") -> CAT_PHOTOS
        background.startsWith("s:") -> CarScenes.categories.firstOrNull { c -> c.scenes.any { "s:${it.id}" == background } }?.id ?: CAT_PLAIN
        else -> CAT_PLAIN
    }

    /** Le categorie in una riga che scorre di lato: quella aperta e' piena. */
    private fun categoryBar(shown: String): View {
        val line = LinearLayout(this).apply { setPadding(dp(2), dp(4), dp(2), dp(4)) }
        var open: View? = null
        fun chip(id: String, label: String) {
            val on = id == shown
            val v = TextView(this).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                minHeight = dp(44)
                setTextColor(if (on) 0xFF0B0E12.toInt() else PhoneUi.TEXT)
                typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = PhoneUi.rounded(if (on) PhoneUi.BLUE else 0x1FFFFFFF, dp(22).toFloat())
                setPadding(dp(16), 0, dp(16), 0)
                isSelected = on
                setOnClickListener { if (category != id) { category = id; build() } }
            }
            if (on) open = v
            line.addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
        chip(CAT_PHOTOS, getString(R.string.car_cat_photos))
        CarScenes.categories.forEach { chip(it.id, it.label) }
        chip(CAT_PLAIN, getString(R.string.car_cat_plain))
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(line)
            // la categoria aperta resta in vista
            post { open?.let { scrollTo((it.left - (width - it.width) / 2).coerceAtLeast(0), 0) } }
        }
    }

    private fun choose(value: String) { CarTheme.setBackground(this, value); build() }

    private fun scenes(c: CarScenes.Category) {
        val current = CarTheme.background(this)
        grid(c.scenes.map { s ->
            val value = "s:${s.id}"
            tile(s.label, CarScenes.drawable(s.id)!!, current == value) { choose(value) }
        }, 2, dp(96))
    }

    /** Colore predefinito e sfumature semplici. */
    private fun plainColors() {
        val current = CarTheme.background(this)
        val tiles = mutableListOf(tile(getString(R.string.car_theme_default), solid(CarTheme.DEFAULT_COLOR), current == CarTheme.BG_DEFAULT) { choose(CarTheme.BG_DEFAULT) })
        CarTheme.gradients.forEach { g -> tiles += tile(g.label, CarTheme.gradient(g), current == "g:${g.id}") { choose("g:${g.id}") } }
        grid(tiles, 2, dp(96))
    }

    /** Immagini del telefono: dalla galleria, da una cartella o dallo sfondo del telefono. */
    private fun photos() {
        val current = CarTheme.background(this)
        val images = CarTheme.images(this)
        if (images.isEmpty()) {
            root.addView(hint(getString(R.string.car_theme_no_images)))
        } else {
            grid(images.mapIndexed { i, name ->
                val value = "img:$name"
                tile(getString(R.string.car_theme_photo_n, i + 1), CarTheme.thumbnailDrawable(this, name, dp(200)) ?: solid(0xFF2A2F36.toInt()),
                    current == value, onLong = { confirmRemove(name) }) { choose(value) }
            }, 2, dp(96))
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
        box.addView(mini(getString(R.string.car_theme_preview_weather), 0xFFFFC857.toInt(), "☀ " + Temperature.unit(this).degrees(18.0)),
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

    private companion object {
        /** Categorie che non sono in [CarScenes]. */
        const val CAT_PHOTOS = "photos"
        const val CAT_PLAIN = "plain"
    }
}
