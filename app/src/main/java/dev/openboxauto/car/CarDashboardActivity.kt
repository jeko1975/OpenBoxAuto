package dev.openboxauto.car

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.openboxauto.CardSettings
import dev.openboxauto.Diag
import dev.openboxauto.LauncherPrefs
import dev.openboxauto.MediaListener
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.Weather
import dev.openboxauto.WidgetPrefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Schermata a widget per lo schermo dell'auto: schede con ora, meteo, musica, velocita',
 * app preferite e stato del telefono. Quali schede mostrare si sceglie nell'app del telefono.
 * Le colonne si adattano alla larghezza del riquadro (1-3), quindi sta bene anche accanto
 * a un'app nello schermo diviso.
 */
open class CarDashboardActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var content: LinearLayout
    private var carBar: LinearLayout? = null
    /** Auto: finestra intera (riquadro + barra di modifica) e la parte sopra la barra di modifica. */
    private var carRoot: View? = null
    private var carBody: LinearLayout? = null
    /** Scheda Preferiti come barra sul bordo del cruscotto ([FavoritesSize]), fuori dalla griglia. */
    private var favBar: View? = null
    private var scrollView: ScrollView? = null
    /** Griglia delle schede sull'auto in scorrimento (null a pagine e sul telefono): passo delle righe. */
    private var carGrid: CardGrid? = null
    /** Pagine delle schede nella modalita' «A pagine» (solo auto), null nello scorrimento. */
    private var pager: CardPager? = null
    /** Pagina mostrata: resta la stessa quando build() ricostruisce le schede. */
    private var pagerPage = 0
    /** Ultima disposizione scritta nel diario (build() gira a ogni ritorno sul cruscotto). */
    private var loggedLayout = ""

    // Viste aggiornate periodicamente
    private var clockTime: TextView? = null
    private var clockDate: TextView? = null
    private var clockFace: View? = null
    private var clockSeconds = false
    private var weatherMain: TextView? = null
    private var weatherIcon: WeatherIconView? = null
    private var weatherSub: PartsLine? = null
    private var mediaTitle: TextView? = null
    private var mediaArtist: TextView? = null
    private var mediaArt: ImageView? = null
    private var mediaApp: TextView? = null
    private var weatherHours: LinearLayout? = null
    /** Cielo dietro la scheda Meteo (SkyDrawable) e quando ha cominciato a muoversi. */
    private var weatherSky: SkyDrawable? = null
    /** Grafico delle ore (stile "chart") e misure delle colonnine delle ore (stile "hours"). */
    private var weatherChart: WeatherChartView? = null
    private var weatherHourIcon = 22
    private var weatherHourText = 12f
    private var weatherHourNow = false
    private var skyAnimFrom = 0L
    /** Tempo e giorno/notte disegnati: se cambiano il cielo si muove di nuovo. */
    private var skyKey: String? = null
    private var mediaPos: TextView? = null
    private var mediaDur: TextView? = null
    private var mediaBar: android.widget.ProgressBar? = null
    private var mediaCardView: LinearLayout? = null
    private var mediaTint = 0
    private var mediaPlay: TextView? = null
    /** Stile della scheda Musica ([MediaStyle]) e le sue viste animate. */
    private var mediaStyle = "classic"
    private var mediaVinyl: VinylView? = null
    private var mediaEq: EqualizerView? = null
    private var mediaCoverArt: android.graphics.Bitmap? = null
    private var mediaIcon: Pair<String, android.graphics.Bitmap?>? = null
    /** App musicale predefinita mostrata a riposo (niente in riproduzione); null = nessuna. */
    private var mediaIdleApp: String? = null
    private var mediaTitleIconPkg: String? = null
    private var speedValue: SpeedView? = null
    private var speedMiles = false
    private var phoneBattery: BatteryView? = null
    private var phoneBatterySub: TextView? = null
    private var agendaList: LinearLayout? = null
    private var agendaShown = 0L
    private var agendaGranted = false
    /** Agenda disegnata negli stili non elenco ([AgendaStyle]). */
    private var agendaView: AgendaView? = null
    private var status: StatusCard? = null
    /** Aggiorna la scheda «Parcheggio» (distanza e «da quanto»), se e' sullo schermo. */
    private var parkingUpdate: (() -> Unit)? = null
    private var trip: TripCard? = null
    private var fuel: FuelCard? = null
    private var stations: FuelStopsCard? = null
    private var radio: RadioCard? = null
    private var calls: CallsCard? = null

    private var lastLocation: Location? = null
    private var locationManager: LocationManager? = null

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    // Scorrendo verso sinistra si apre la griglia delle app, come il cassetto di Ottocast.
    // A pagine lo scorrimento sfoglia le pagine (CardPager): la griglia si apre scorrendo
    // ancora a sinistra dall'ultima. PaneSwipe vede l'UP prima del pager, quindi `page` e'
    // ancora quella su cui il gesto e' cominciato.
    private val swipe by lazy {
        PaneSwipe(dp(SWIPE_DP).toFloat(), onLeft = {
            val p = pager
            if (p == null || p.page >= p.pageCount - 1) {
                Diag.log("Scorrimento sui widget: griglia delle app")
                openLauncher()
            }
        })
    }

    /**
     * In modifica il cruscotto si tiene i tocchi sulle schede (aprono il menu): le pagine si
     * devono poter sfogliare lo stesso, quindi il gesto va anche al pager. True = consumato.
     */
    private fun swallow(ev: android.view.MotionEvent): Boolean {
        if (editMode) {
            val p = pager
            if (p != null) p.handle(ev) else scrollInEdit(ev)
        }
        return true
    }

    /**
     * Modifica a scorrimento verticale: le schede coprono tutta la pagina e non ricevono tocchi,
     * quindi senza questo la pagina non scorreva e le schede in fondo (anche quella appena
     * rimessa con «＋ Aggiungi») restavano irraggiungibili. Il gesto va solo allo ScrollView,
     * non alle schede: niente clic sui loro pulsanti.
     */
    private fun scrollInEdit(ev: android.view.MotionEvent) {
        val sv = scrollView ?: return
        val pos = IntArray(2).also { sv.getLocationOnScreen(it) }
        val e = android.view.MotionEvent.obtain(ev)
        e.setLocation(ev.rawX - pos[0], ev.rawY - pos[1])
        sv.onTouchEvent(e)
        e.recycle()
    }

    /** true nella dashboard del telefono ([PhoneDashboardActivity]): elenco proprio, app normali. */
    protected open val phone: Boolean get() = false

    // ---- configurazione delle schede ----
    // Telefono: pressione prolungata su una scheda. Auto: Android Auto passa solo tocchi gia'
    // finiti (onClick, senza durata), quindi c'e' la modalita' "Modifica": un tocco su una
    // scheda apre il menu. Il menu e' lo stesso (CardSettings.menu).

    /** Scheda -> chiave in WidgetPrefs ("clock", "aw:12"...), riempita da build(). */
    private val cardKeys = mutableMapOf<View, String>()
    private var editMode = false

    /** Per la linguetta (CarPaneState): il cruscotto e' in modifica. */
    val isEditing: Boolean get() = editMode

    /**
     * Tasti avanti/indietro del volante (WheelKeys): pagina successiva o precedente, in giro
     * (dopo l'ultima la prima). Nello scorrimento una schermata di righe, dal fondo si torna in
     * cima. False = una sola pagina e niente da scorrere.
     */
    fun wheelPage(next: Boolean): Boolean {
        val p = pager
        if (p != null) {
            val n = p.pageCount
            if (n <= 1) return false
            val to = ((p.page + if (next) 1 else -1) + n) % n
            p.setPage(to)
            pagerPage = to
            Diag.log("Volante: pagina ${to + 1} di $n")
            return true
        }
        val sv = scrollView ?: return false
        val max = ((sv.getChildAt(0)?.height ?: 0) - (sv.height - sv.paddingTop - sv.paddingBottom)).coerceAtLeast(0)
        if (max == 0) return false
        // A righe intere, come il lancio di RowSnapScrollView.
        val grid = carGrid?.takeIf { it.visibleRows > 0 }
        val rs = grid?.rowStep ?: (sv.height * 3 / 4).coerceAtLeast(1)
        val rows = grid?.visibleRows ?: 1
        val to = when {
            next && sv.scrollY >= max -> 0
            next -> ((sv.scrollY / rs + rows) * rs).coerceAtMost(max)
            sv.scrollY <= 0 -> max
            else -> (((sv.scrollY + rs - 1) / rs - rows) * rs).coerceAtLeast(0)
        }
        sv.smoothScrollTo(0, to)
        Diag.log("Volante: cruscotto a ${to * 100 / max}%")
        return true
    }

    /** Modifica accesa/spenta, dalla linguetta o da «Fine». */
    fun toggleEdit() {
        editMode = !editMode
        Diag.log("Cruscotto: modifica ${if (editMode) "accesa" else "spenta"}")
        build()
        CarPaneState.changed()
    }
    private var pressKey: String? = null
    private var pressView: View? = null
    private var pressX = 0f
    private var pressY = 0f
    private var pressFired = false
    private val longPress = Runnable {
        val key = pressKey ?: return@Runnable
        pressFired = true
        window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        cancelChildTouches()
        // Telefono: la scheda e' "presa". Se il dito si muove la si trascina, se resta fermo
        // al rilascio si apre il menu. Sull'auto (pressione prolungata solo fuori da Android
        // Auto) il menu si apre subito, come sempre.
        val v = pressView
        if (phone && v != null) grab(v) else openCardMenu(key)
    }

    // ---- trascinamento (solo telefono) ----

    /** Scheda presa con la pressione prolungata; [dragging] diventa true quando il dito si muove. */
    private var dragView: View? = null
    private var dragging = false
    /** Scheda sotto il dito, evidenziata: al rilascio la presa prende il suo posto. */
    private var dropTarget: View? = null
    private var dropTargetFg: android.graphics.drawable.Drawable? = null
    /** Scorrimento della pagina all'inizio: la scheda segue il dito anche se la pagina scorre. */
    private var dragStartScroll = 0
    private var dragRawX = 0f
    private var dragRawY = 0f

    /** Vicino al bordo alto o basso la pagina scorre da sola, per portare la scheda fuori vista. */
    private val dragScroll = object : Runnable {
        override fun run() {
            val sv = scrollView ?: return
            if (!dragging) return
            val pos = IntArray(2).also { sv.getLocationOnScreen(it) }
            val edge = dp(72)
            val step = when {
                dragRawY < pos[1] + edge -> -dp(14)
                dragRawY > pos[1] + sv.height - edge -> dp(14)
                else -> 0
            }
            if (step != 0) {
                sv.scrollBy(0, step)
                followFinger(dragRawX, dragRawY)
            }
            handler.postDelayed(this, 16)
        }
    }

    private fun grab(v: View) {
        dragView = v
        dragging = false
        // Un accenno di sollevamento: si capisce che la scheda e' presa e si puo' spostare.
        val z = baseZoom(v)
        v.animate().scaleX(z * 1.03f).scaleY(z * 1.03f).setDuration(120).start()
    }

    private fun startDrag(v: View) {
        dragging = true
        dragStartScroll = scrollView?.scrollY ?: 0
        v.animate().cancel()
        v.scaleX = baseZoom(v) * 1.06f; v.scaleY = baseZoom(v) * 1.06f
        v.alpha = 0.92f
        // translationZ: ombra e disegno sopra le altre schede della griglia.
        v.translationZ = dp(14).toFloat()
        handler.post(dragScroll)
        Diag.log("Trascinamento della scheda ${cardKeys[v]}")
    }

    private fun followFinger(rawX: Float, rawY: Float) {
        val v = dragView ?: return
        dragRawX = rawX; dragRawY = rawY
        v.translationX = rawX - pressX
        v.translationY = rawY - pressY + ((scrollView?.scrollY ?: 0) - dragStartScroll)
        setDropTarget(cardViewAt(rawX, rawY, exclude = v))
    }

    private fun setDropTarget(t: View?) {
        if (t === dropTarget) return
        dropTarget?.foreground = dropTargetFg
        dropTarget = t
        dropTargetFg = t?.foreground
        if (t == null) return
        t.foreground = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(0x264FA3FF)
            setStroke(dp(2), 0xFF4FA3FF.toInt())
        }
        t.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Fine della presa: con [drop] la scheda va al posto di quella sotto il dito, se c'e'. */
    private fun endDrag(drop: Boolean) {
        handler.removeCallbacks(dragScroll)
        val v = dragView
        val target = dropTarget
        val wasDragging = dragging
        setDropTarget(null)
        dragView = null
        dragging = false
        if (v == null) return
        val from = cardKeys[v]
        val to = target?.let { cardKeys[it] }
        if (drop && wasDragging && from != null && to != null && from != to) {
            CardSettings.moveTo(this, from, to, phone)
            build()
            return
        }
        // Rilasciata nel vuoto (o mai mossa): torna al suo posto.
        v.animate().translationX(0f).translationY(0f).translationZ(0f)
            .scaleX(baseZoom(v)).scaleY(baseZoom(v)).alpha(1f).setDuration(160).start()
    }

    /** Dimentica la presa senza animazioni (le schede stanno per essere ricostruite). */
    private fun dropDrag() {
        handler.removeCallbacks(dragScroll)
        dropTarget?.foreground = dropTargetFg
        dropTarget = null; dropTargetFg = null
        dragView = null
        dragging = false
    }

    private fun cardViewAt(x: Float, y: Float, exclude: View? = null): View? {
        val pos = IntArray(2)
        // Solo dentro la parte visibile della pagina: una scheda scorsa fuori vista resta "sotto"
        // la barra di modifica dell'auto e si prendeva i tocchi su «Fine» e «＋ Aggiungi».
        // La barra dei Preferiti sta fuori dallo scorrimento: vale sempre.
        val sv = scrollView
        var inScroll = true
        if (sv != null && sv.isAttachedToWindow) {
            sv.getLocationOnScreen(pos)
            inScroll = !(x < pos[0] || y < pos[1] || x >= pos[0] + sv.width || y >= pos[1] + sv.height)
        }
        return cardKeys.keys.firstOrNull { v ->
            v !== exclude && v.isAttachedToWindow && (inScroll || v === favBar) && run {
                v.getLocationOnScreen(pos)
                x >= pos[0] && y >= pos[1] && x < pos[0] + v.width * v.scaleX && y < pos[1] + v.height * v.scaleY
            }
        }
    }

    /** Le viste sotto il dito dimenticano il tocco (niente clic dopo il menu). */
    private fun cancelChildTouches() {
        val now = android.os.SystemClock.uptimeMillis()
        val cancel = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_CANCEL, pressX, pressY, 0)
        window.superDispatchTouchEvent(cancel)
        cancel.recycle()
    }

    private fun openCardMenu(key: String) {
        // Sull'auto i preferiti si scelgono nella griglia gia' in modifica, non sul telefono
        // (la misura della scheda invece qui, come sul telefono).
        CardSettings.menu(this, key, phone, onChanged = { handler.post { build() } }) { k ->
            when {
                !phone && k == "favorites" -> {
                    CardSettings.favoritesMenu(this, onApps = { editFavorites() }, onChanged = { handler.post { build() } }); true
                }
                // Sull'auto si scelgono solo i valori; l'adattatore si sceglie sul telefono.
                !phone && k == "obd" -> { CardSettings.obdMenu(this) { handler.post { build() } }; true }
                else -> false
            }
        }
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (!phone && !editMode) swipe.onTouch(ev)
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        // Scheda presa sul telefono: il tocco e' tutto suo, fino al rilascio.
        val grabbed = dragView
        if (pressFired && grabbed != null) {
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_MOVE -> {
                    // Soglia un po' piu' larga del solito: dopo la pressione il dito trema.
                    if (!dragging && kotlin.math.hypot(ev.rawX - pressX, ev.rawY - pressY) > maxOf(slop, dp(10)))
                        startDrag(grabbed)
                    if (dragging) followFinger(ev.rawX, ev.rawY)
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val key = pressKey
                    val moved = dragging
                    pressFired = false; pressKey = null; pressView = null
                    endDrag(drop = true)
                    // Dito rimasto fermo: il menu di sempre (Configura, Sposta, Togli).
                    if (!moved && key != null) openCardMenu(key)
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    pressFired = false; pressKey = null; pressView = null
                    endDrag(drop = false)
                }
            }
            return true
        }
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                pressFired = false
                pressX = ev.rawX; pressY = ev.rawY
                pressView = cardViewAt(ev.rawX, ev.rawY)
                pressKey = pressView?.let { cardKeys[it] }
                if (pressKey != null && editMode) return swallow(ev) // in modifica le schede non ricevono il tocco
                if (pressKey != null) handler.postDelayed(longPress,
                    android.view.ViewConfiguration.getLongPressTimeout().toLong())
            }
            android.view.MotionEvent.ACTION_MOVE ->
                if (kotlin.math.hypot(ev.rawX - pressX, ev.rawY - pressY) > slop) handler.removeCallbacks(longPress)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                if (editMode && pressKey != null) {
                    val key = pressKey
                    pressKey = null
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_UP &&
                        kotlin.math.hypot(ev.rawX - pressX, ev.rawY - pressY) <= slop * 2 && key != null) openCardMenu(key)
                    return swallow(ev)
                }
            }
        }
        if (editMode && pressKey != null) return swallow(ev)
        if (pressFired) {
            if (ev.actionMasked == android.view.MotionEvent.ACTION_UP || ev.actionMasked == android.view.MotionEvent.ACTION_CANCEL) {
                pressFired = false; pressKey = null; pressView = null
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CardSettings.REQ_RECONFIGURE) handler.post { build() }
    }

    private val tick = object : Runnable {
        override fun run() {
            updateClock()
            updateMedia()
            updatePhone()
            updateAgenda()
            status?.update()
            parkingUpdate?.invoke()
            trip?.update()
            fuel?.update()
            stations?.update()
            radio?.update()
            calls?.update()
            // Tachimetro: la velocita' finta delle prove (DebugDriveActivity), se no quella
            // dell'OBD quando l'adattatore e' collegato; il GPS solo senza nessuna delle due.
            val sim = dev.openboxauto.DrivingPrefs.simulatedKmh(this@CarDashboardActivity)
            if (sim >= 0) showSpeed(sim.toFloat())
            else dev.openboxauto.obd.Obd.speedKmh()?.let { showSpeed(it.toFloat()) }
            handler.postDelayed(this, 1000)
        }
    }

    private val weatherTick = object : Runnable {
        override fun run() {
            refreshWeather()
            if (weatherShown != weatherKey()) showWeather() // diventato vecchio
            handler.postDelayed(this, 60_000L)
        }
    }

    /** Una volta sola anche se le chiavi cambiate sono tante (altra auto in uso, [dev.openboxauto.CarScreens]). */
    private val rebuild = Runnable { build() }

    // Scelte cambiate dal centro widget sul telefono: si ridisegna subito, anche se il
    // cruscotto e' gia' aperto sull'auto. Riferimento forte: SharedPreferences lo tiene debole.
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        val k = key?.removePrefix(WidgetPrefs.PHONE_PREFIX)
        if (k == WidgetPrefs.KEY_ENABLED || k == WidgetPrefs.KEY_ORDER ||
            k?.startsWith(WidgetPrefs.KEY_SIZE) == true || k?.startsWith("dest_") == true ||
            k == ClockStyle.KEY || k == BatteryStyle.KEY || k == SpeedStyle.KEY || k == WeatherStyle.KEY || k == dev.openboxauto.Temperature.KEY || k == MediaStyle.KEY || k == RadioStyle.KEY_CARD || k == dev.openboxauto.MusicApp.KEY || k == TripStyle.KEY || k == AgendaStyle.KEY || k == ParkingStyle.KEY || k == StatusStyle.KEY || k == FavoritesSize.KEY || k == FavoritesStyle.KEY || k == DestinationsStyle.KEY || k == NavStyle.KEY || k == dev.openboxauto.Navigators.KEY || k == ObdCardStyle.KEY || k == FuelStyle.KEY || k == CallsStyle.KEY || dev.openboxauto.obd.FuelPrefs.isKey(k) || dev.openboxauto.obd.ObdPrefs.isObdKey(k) || (!phone && WidgetPrefs.isCarLayoutKey(k)) ||
            (k?.startsWith(dev.openboxauto.Parking.KEY_PREFIX) == true && !dev.openboxauto.ParkTimer.isQuiet(k))) { handler.removeCallbacks(rebuild); handler.post(rebuild) }
        // Velo notturno dell'auto acceso o spento: anche sul cielo della scheda Meteo.
        else if (CarTheme.isBackgroundKey(key)) handler.post { updateSky() }
    }

    private val locationListener = LocationListener { loc ->
        val first = lastLocation == null
        lastLocation = loc
        parkingUpdate?.invoke()
        if (dev.openboxauto.DrivingPrefs.simulatedKmh(this) < 0 && dev.openboxauto.obd.Obd.speedKmh() == null)
            showSpeed(if (loc.hasSpeed()) loc.speed * 3.6f else null)
        if (first) refreshWeather()
    }

    /** Il Bluetooth con cui riparte la radio, scelto dalle sue impostazioni. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        dev.openboxauto.car.SettingsUi.allowed(this, requestCode, grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Sull'auto il cruscotto si dichiara visibile sopra il blocco del telefono (il suo display
        // e' gia' «sempre sbloccato»): senza, col telefono bloccato Android nascondeva la tastiera
        // aperta da un campo di testo del cruscotto (indirizzi delle Destinazioni, 22/12/2026).
        if (!phone) setShowWhenLocked(true)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(10))
        }
        // Sull'auto lo scorrimento si ferma a righe intere (niente schede tagliate).
        val scroll = (if (phone) ScrollView(this) else RowSnapScrollView(this).apply {
            step = { carGrid?.takeIf { it.visibleRows > 0 }?.rowStep ?: 0 }
            page = { carGrid?.visibleRows ?: 1 }
            // Margini sopra e sotto sulla ScrollView, che li ritaglia: nel contenuto erano piu'
            // larghi dello spazio fra le righe e, scorrendo, spuntava il bordo della riga vicina.
            content.setPadding(dp(10), 0, dp(10), 0)
            setPadding(0, dp(8), 0, dp(10))
            clipToPadding = true
        }).apply {
            isVerticalScrollBarEnabled = false
            fitsSystemWindows = phone
            addView(content)
            // Sull'auto le righe di schede riempiono l'altezza: cambiata (barra di modifica,
            // schermo diviso, zoom), la griglia si rimisura. Lo si chiede alla griglia (o alle
            // pagine), non a content: a lei Android ridava dalla cache delle misure l'altezza di
            // prima, e la seconda riga usciva tagliata a pochi pixel (DHU, 23/12/2026).
            addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
                if (b - t != ob - ot) post { (pager ?: carGrid ?: content).requestLayout() }
            }
        }
        scrollView = scroll
        // Sull'auto le schede prendono tutto lo schermo: App/Widget stanno nella barra di
        // Android Auto e nella linguetta, Modifica nella linguetta. Solo in modifica compare una
        // barra in basso (spiegazione e «Fine»): in basso perche' la fascia alta non riceve
        // tocchi per qualche secondo dopo ogni tocco, mentre Android Auto mostra la sua barra.
        // Sopra la barra di modifica il corpo: le schede che scorrono e, se la scheda Preferiti e'
        // una barra, la barra accanto (fuori dallo scorrimento: resta ferma, alta o larga quanto
        // il cruscotto).
        val root: View = if (phone) scroll else LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                addView(scroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            }.also { carBody = it }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(2), dp(10), dp(8))
            }.also { carBar = it }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)))
        }
        if (!phone) carRoot = root
        root.setBackgroundColor(BG)
        setContentView(root)
        CarTheme.applyBackground(root, phone)
        build()
        Diag.log("Widget auto sul display ${display?.displayId}")
    }

    /**
     * Con lo schermo diviso di Android Auto le schede stanno nella parte che si vede ([CarPaneState.hiddenSides]); lo
     * sfondo resta su tutto il display. True se la larghezza utile e' cambiata.
     */
    private fun fit(): Boolean {
        val root = carRoot ?: return false
        val (l, r) = CarPaneState.hidden(CarPaneState.displayIdOf(this))
        if (root.paddingLeft == l && root.paddingRight == r) return false
        root.setPadding(l, 0, r, 0)
        return true
    }

    private val fitVisible: () -> Unit = { if (fit()) build() }

    override fun onStart() {
        super.onStart()
        CarWidgetHost.startListening(this)
        CarPaneState.addListener(fitVisible)
        fit() // le schede le rifa' onResume
        LauncherPrefs.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener)
    }

    override fun onStop() {
        LauncherPrefs.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        CarWidgetHost.stopListening(this)
        CarPaneState.removeListener(fitVisible)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (!phone) {
            val id = CarPaneState.displayIdOf(this)
            CarPaneState.setDashboard(id, this)
            CarPaneState.set(id, CarPaneState.Shown.WIDGETS)
        }
        // Cruscotto apparso: il cielo della scheda Meteo si muove per qualche secondo.
        skyAnimFrom = android.os.SystemClock.elapsedRealtime()
        build()
        handler.post(tick)
        dev.openboxauto.WeatherKeeper.addListener(weatherListener)
        handler.post(weatherTick)
        startLocation()
    }

    override fun onPause() {
        if (!phone) {
            val id = CarPaneState.displayIdOf(this)
            CarPaneState.setDashboard(id, null)
            CarPaneState.set(id, CarPaneState.Shown.OTHER)
            // Uscendo (app aperta, griglia...) la modifica si chiude.
            if (editMode) { editMode = false; CarPaneState.changed() }
        }
        if (dragView != null) { endDrag(drop = false); pressFired = false }
        handler.removeCallbacks(tick)
        handler.removeCallbacks(weatherTick)
        dev.openboxauto.WeatherKeeper.removeListener(weatherListener)
        locationManager?.removeUpdates(locationListener)
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        fit()
        build()
    }

    // ---- costruzione ----

    private fun build() {
        if (!::content.isInitialized) return
        clockTime = null; clockDate = null; clockFace = null; weatherMain = null; weatherIcon = null; weatherSub = null; weatherHours = null
        weatherSky?.stop(); weatherSky = null; weatherChart = null; weatherSubColor = null
        mediaTitle = null; mediaArtist = null; mediaArt = null; mediaPlay = null
        mediaApp = null; mediaPos = null; mediaDur = null; mediaBar = null; mediaCardView = null
        mediaVinyl = null; mediaEq = null; mediaTitleIconPkg = null
        speedValue = null; phoneBattery = null; phoneBatterySub = null; agendaList = null; agendaView = null; parkingUpdate = null; trip = null; fuel = null; stations = null; radio = null; calls = null
        dropDrag() // la scheda presa sta per sparire con le altre
        content.removeAllViews()

        if (phone) phoneHeader() else fillCarBar()

        // Preferiti come barra sul bordo (solo auto, se c'e' posto): la griglia si stringe accanto.
        val favSize = FavoritesSize.get(this)
        val enabled = WidgetPrefs.enabled(this, phone)
        val screenWidthDp = resources.configuration.screenWidthDp -
            (carRoot?.let { ((it.paddingLeft + it.paddingRight) / density).toInt() } ?: 0)
        val barSide = favSize.takeIf { !phone && FavoritesSize.isBar(it) && enabled.any { w -> w.id == "favorites" } }
            ?.takeIf { if (FavoritesSize.isVertical(it)) screenWidthDp - FAV_BAR_W_DP - 10 >= MIN_COL_DP + 30
                else usableHeightDp(it) >= MIN_ROW_DP }
        // Con la barra a sinistra o a destra la griglia ha la larghezza che resta (la barra, il suo
        // margine sul bordo e lo spazio fino alle schede, contati come i margini della pagina).
        val widthDp = if (barSide != null && FavoritesSize.isVertical(barSide)) screenWidthDp - FAV_BAR_W_DP - 10 else screenWidthDp
        val autoCols = when {
            widthDp >= 700 -> 3
            widthDp >= 340 -> 2
            else -> 1
        }
        // Sull'auto modalita', righe e colonne si scelgono nel centro widget (0 = automatiche,
        // cioe' come sempre). Le colonne scelte calano nei riquadri stretti (schermo diviso):
        // sotto MIN_COL_DP le schede non si leggono piu'. Il telefono resta com'era.
        val wantCols = if (phone) 0 else WidgetPrefs.carCols(this)
        val cols = if (wantCols == 0) autoCols else minOf(wantCols, maxCols(widthDp))
        val paged = !phone && WidgetPrefs.carMode(this) == WidgetPrefs.MODE_PAGES
        val wantRows = if (phone) 0 else WidgetPrefs.carRows(this)
        // A pagine servono sempre le righe per pagina: automatiche = quante schede alte CARD_H
        // stanno nell'altezza del riquadro (come si vedrebbero senza scorrere).
        val rows = if (paged && wantRows == 0) autoRows() else wantRows
        val cellHDp = if (rows > 0) ((usableHeightDp(barSide) - 10 * (rows - 1)) / rows).coerceAtLeast(MIN_ROW_DP) else CARD_H
        cardKeys.clear()
        // Celle affiancate della scheda Preferiti: sull'auto 1-3 (non piu' delle colonne); sul
        // telefono le barre diventano la scheda larga quanto la pagina, in cima o in fondo.
        val favCells = when {
            phone && FavoritesSize.isBar(favSize) -> cols
            phone && cols == 2 -> 2
            else -> minOf(FavoritesSize.span(favSize), cols)
        }
        // Celle una sopra l'altra (2x e 3x verticali): non piu' delle righe scelte; sul telefono
        // una sola riga (la pagina scorre: la scheda larga basta).
        val favRows = if (phone) 1 else minOf(FavoritesSize.rowSpan(favSize), if (rows > 0) rows else CardGrid.MAX_ROW_SPAN)
        val ordered = if (!phone || !FavoritesSize.isBar(favSize)) enabled else {
            val (fav, rest) = enabled.partition { it.id == "favorites" }
            if (favSize == "top") fav + rest else if (favSize == "bottom") rest + fav else enabled
        }
        val bar = barSide?.let { favoritesCard(it, 1, 1).also { v -> markCard(v, "favorites") } }
        val cards = ordered.filter { barSide == null || it.id != "favorites" }.map { w ->
            if (WidgetPrefs.androidId(w.id) != null) return@map androidCard(w.id, cols, widthDp, cellHDp).also { markCard(it, w.id) }
            when (w.id) {
                "clock" -> clockCard()
                "weather" -> weatherCard()
                "media" -> mediaCard()
                "speed" -> speedCard()
                "trip" -> TripCard(card(getString(R.string.dash_card_trip), dev.openboxauto.WidgetCenterActivity.TRIP_COLOR),
                    { small() }, { big(it) }, TripStyle.get(this)).also { c ->
                        trip = c
                        // Diario dei viaggi: sull'auto i totali del mese, sul telefono la sua pagina.
                        c.view.setOnClickListener {
                            if (phone) startActivity(Intent(this, dev.openboxauto.TripLogActivity::class.java)) else c.flip()
                        }
                    }.view
                "favorites" -> favoritesCard(favSize, favCells, favRows)
                "status" -> StatusCard(card(getString(R.string.dash_card_status), StatusCard.ACCENT), { small() }, StatusStyle.get(this)).also { status = it }.view
                "calendar" -> calendarCard()
                "nav" -> navCard()
                "navinfo" -> navInfoCard()
                "parking" -> parkingCard()
                "obd" -> ObdCard(this, card(getString(R.string.obd_card), dev.openboxauto.obd.ObdUi.ACCENT), phone).view
                "fuel" -> FuelCard(this, card(getString(R.string.fuel_card), FuelStyle.ACCENT), phone).also { fuel = it }.view
                "stations" -> FuelStopsCard(this, card(getString(R.string.stations_card), FuelStopsCard.ACCENT), phone) { lat, lon -> navigate(lat, lon) }.also { stations = it }.view
                "radio" -> RadioCard(this, card(getString(R.string.radio_name), RadioStyle.card(this).accent)) { openRadio() }.also { radio = it }.view
                WidgetPrefs.SMART_HOME -> SmartHomeCard(this, card(getString(R.string.smart_card), dev.openboxauto.smarthome.SmartHomeUi.ACCENT), phone) {
                    startActivity(Intent(this, dev.openboxauto.SmartHomeActivity::class.java))
                }.view
                WidgetPrefs.CALLS -> CallsCard(this, card(getString(R.string.calls_card), dev.openboxauto.calls.CallsUi.ACCENT), phone) {
                    startActivity(Intent(this, dev.openboxauto.CallsActivity::class.java))
                }.also { calls = it }.view
                else -> phoneCard()
            }.also { v ->
                // Sul telefono, stretto: le schede con piu' testo prendono tutta la larghezza.
                if (phone && cols == 2 && w.id in WIDE_ON_PHONE) v.layoutParams = CardGrid.Span(2, 1)
                // Benzina e colonnine insieme: due posti in altezza.
                if (phone && cols == 2 && w.id == "stations" && dev.openboxauto.obd.Chargers.wanted(this)) v.layoutParams = CardGrid.Span(2, 2)
                if (w.id == "favorites" && (favCells > 1 || favRows > 1)) v.layoutParams = CardGrid.Span(favCells, favRows)
                if (w.id == "radio" && RadioSize.get(this) != "1x1") v.layoutParams =
                    CardGrid.Span(if (phone) cols else minOf(RadioSize.cols(this), cols), minOf(RadioSize.rows(this), if (rows > 0) rows else 2))
                markCard(v, w.id)
            }
        }
        if (!phone) placeFavoritesBar(bar, barSide)
        if (cards.isEmpty() && bar == null) {
            content.addView(TextView(this).apply {
                text = getString(if (phone) R.string.dash_empty_phone else R.string.dash_empty_car)
                setTextColor(MUTED)
                textSize = 15f
                setPadding(dp(8), dp(16), dp(8), 0)
            })
        }
        val layout = "${if (paged) "pagine" else "scorrimento"}, colonne $cols, righe ${if (rows == 0) "auto" else rows}, " +
            "preferiti ${if (barSide == null && FavoritesSize.isBar(favSize)) "$favSize (nella griglia: non c'e' posto)" else favSize}"
        if (!phone && layout != loggedLayout) {
            loggedLayout = layout
            Diag.log("Cruscotto: $layout (riquadro largo $widthDp dp)")
        }
        carGrid = null
        if (paged) {
            buildPages(cards, cols, rows)
            updateClock(); updateMedia(); updatePhone(); showWeather()
            return
        }
        pager = null
        // Griglia: le schede normali occupano una cella, i widget Android grandi anche due
        // colonne e/o due righe. Righe scelte (rows > 0): dividono l'altezza visibile, le altre
        // si vedono scorrendo.
        val grid = CardGrid(this, cols, dp(CARD_H), dp(10), rows, dp(MIN_ROW_DP), zoomH(), dp(ZOOM_MIN_W_DP)).apply { setPadding(dp(5), dp(5), dp(5), dp(5)) }
        // Telefono: la scheda trascinata (e la sua ombra) puo' uscire dai bordi della griglia.
        if (phone) { grid.clipChildren = false; content.clipChildren = false }
        // Auto: righe allungate fino al fondo dello schermo (sul telefono si scorre).
        if (!phone) grid.availableHeight = { visibleHeight() }
        cards.forEach { grid.addView(it) }
        if (!phone) carGrid = grid
        content.addView(grid, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        updateClock(); updateMedia(); updatePhone(); showWeather()
    }

    /** Altezza visibile delle schede (finestra del cruscotto). */
    private fun visibleHeight(): Int {
        val sv = scrollView
        return if (sv == null) 0 else
            sv.height - sv.paddingTop - sv.paddingBottom - content.paddingTop - content.paddingBottom
    }

    /**
     * Altezza per le righe, in dp, prima che le viste siano misurate (il numero di pagine si
     * decide in build()): finestra del riquadro meno i margini, la barra di modifica e i puntini.
     */
    private fun usableHeightDp(favBarSide: String? = null): Int {
        // La finestra intera (riquadro + barra di modifica): la barra compare o sparisce dopo.
        val root = (carRoot ?: scrollView?.parent as? View)?.height?.takeIf { it > 0 }?.let { (it / density).toInt() }
            ?: resources.configuration.screenHeightDp
        // Barra dei Preferiti in alto o in basso: la sua altezza e lo spazio fino alle schede.
        val favBar = if (favBarSide == "top" || favBarSide == "bottom") FAV_BAR_H_DP + 10 else 0
        return root - (if (editMode) 46 else 0) - 18 - 10 - PAGE_STRIP_DP - favBar
    }

    /**
     * Mette la barra dei Preferiti ([bar], null = nessuna) sul lato [side] del corpo del
     * cruscotto, e i margini in modo che fra la barra e le schede ci sia lo spazio che c'e' fra
     * una scheda e l'altra, e fra la barra e il bordo quello delle schede.
     */
    private fun placeFavoritesBar(bar: View?, side: String?) {
        val body = carBody ?: return
        val sv = scrollView ?: return
        favBar?.let { body.removeView(it) }
        favBar = bar
        val vertical = side == "left" || side == "right"
        body.orientation = if (bar != null && !vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        sv.layoutParams = if (body.orientation == LinearLayout.VERTICAL)
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        else LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        // Di base: pagina 10 ai lati (+5 della griglia), 8 sopra e 10 sotto.
        content.setPadding(dp(if (side == "left") 5 else 10), 0, dp(if (side == "right") 5 else 10), 0)
        sv.setPadding(0, dp(if (side == "top") 5 else 8), 0, dp(if (side == "bottom") 5 else 10))
        if (bar == null) return
        val lp = if (vertical) LinearLayout.LayoutParams(dp(FAV_BAR_W_DP), LinearLayout.LayoutParams.MATCH_PARENT).apply {
            topMargin = dp(13); bottomMargin = dp(15)
            if (side == "left") marginStart = dp(15) else marginEnd = dp(15)
        } else LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(FAV_BAR_H_DP)).apply {
            marginStart = dp(15); marginEnd = dp(15)
            if (side == "top") topMargin = dp(13) else bottomMargin = dp(15)
        }
        if (side == "left" || side == "top") body.addView(bar, 0, lp) else body.addView(bar, lp)
    }

    /**
     * Altezza naturale delle schede per l'ingrandimento nelle celle grandi (2x2, 1 riga...):
     * solo sull'auto, sul telefono le schede restano come sono.
     */
    private fun zoomH(): Int = if (phone) 0 else dp(CARD_H)

    /** Scala di base della scheda (ingrandita dalla griglia), da cui partono le animazioni. */
    private fun baseZoom(v: View): Float = (v.layoutParams as? CardGrid.Span)?.zoom ?: 1f

    /** Righe automatiche a pagine: quante schede alte CARD_H stanno nell'altezza. */
    private fun autoRows(): Int = ((usableHeightDp() + 10) / (CARD_H + 10)).coerceIn(1, WidgetPrefs.MAX_CELLS)

    /** Colonne che stanno nella larghezza [widthDp] senza scendere sotto MIN_COL_DP. */
    private fun maxCols(widthDp: Int): Int = ((widthDp - 30 + 10) / (MIN_COL_DP + 10)).coerceAtLeast(1)

    /**
     * Modalita' «A pagine»: le schede in pagine di [rows] righe x [cols] colonne, nell'ordine
     * scelto, sfogliate a sinistra/destra (CardPager) con i puntini della pagina sotto.
     */
    private fun buildPages(cards: List<View>, cols: Int, rows: Int) {
        val spans = cards.map { v -> (v.layoutParams as? CardGrid.Span)?.let { it.colSpan to it.rowSpan } ?: (1 to 1) }
        val cells = CardGrid.arrange(spans, cols, rows)
        val count = (cells.maxOfOrNull { it.page } ?: 0) + 1
        val p = CardPager(this, dp(PAGE_STRIP_DP)).apply { availableHeight = { visibleHeight() } }
        for (page in 0 until count) {
            val grid = CardGrid(this, cols, dp(CARD_H), dp(10), rows, dp(MIN_ROW_DP), zoomH(), dp(ZOOM_MIN_W_DP)).apply {
                setPadding(dp(5), dp(5), dp(5), dp(5))
                availableHeight = { p.pageHeight }
            }
            cards.forEachIndexed { i, v -> if (cells[i].page == page) grid.addView(v) }
            p.addView(grid)
        }
        pagerPage = pagerPage.coerceIn(0, count - 1)
        p.setPage(pagerPage, animate = false)
        p.onPageChanged = { n ->
            pagerPage = n
            Diag.log("Cruscotto: pagina ${n + 1} di ${p.pageCount}")
        }
        pager = p
        content.addView(p, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /** Barra in basso del cruscotto dell'auto, solo in modifica: «Fine», «＋ Aggiungi» e spiegazione. */
    private fun fillCarBar() {
        val bar = carBar ?: return
        bar.removeAllViews()
        bar.visibility = if (editMode) View.VISIBLE else View.GONE
        if (!editMode) return
        bar.addView(chip(getString(R.string.dash_edit_done)) { toggleEdit() }.apply {
            (background as? GradientDrawable)?.setColor(0xFF3D8BFF.toInt())
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)))
        // Nella barra e non come scheda in fondo alla griglia: sull'auto le righe riempiono lo
        // schermo, una scheda in piu' le schiaccerebbe (o finirebbe fuori vista); qui si trova sempre.
        bar.addView(chip(getString(R.string.dash_edit_add)) {
            CardSettings.addHidden(this, phone) {
                handler.post {
                    // La scheda rimessa va in fondo: la si porta in vista (ultima pagina o fondo
                    // della pagina), altrimenti con molte schede non si vede che e' tornata.
                    pagerPage = Int.MAX_VALUE
                    build()
                    scrollView?.let { sv -> sv.post { sv.smoothScrollTo(0, content.height) } }
                }
            }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(36)).apply { marginStart = dp(8) })
        bar.addView(TextView(this).apply {
            text = getString(R.string.dash_edit_hint)
            setTextColor(0xFFDDE3EA.toInt())
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END // nello schermo diviso la barra e' stretta
            setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0xE6000000.toInt())
            setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    /** Registra la scheda per il menu; in modifica la contorna con l'accento (con ⚙ se configurabile). */
    private fun markCard(v: View, key: String) {
        cardKeys[v] = key
        if (!editMode) return
        val configurable = CardSettings.settingsLabel(this, key) != null
        val border = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setStroke(dp(2), if (configurable) 0xFF4FA3FF.toInt() else 0x66FFFFFF, dp(8).toFloat(), dp(5).toFloat())
        }
        if (!configurable) { v.foreground = border; return }
        // Configurabile: anche un bollino azzurro con l'ingranaggio nell'angolo in alto a destra.
        val dot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF4FA3FF.toInt())
        }
        val gear = getDrawable(dev.openboxauto.R.drawable.ic_settings)!!.mutate().apply { setTint(Color.WHITE) }
        v.foreground = android.graphics.drawable.LayerDrawable(arrayOf(border, dot, gear)).apply {
            val top = Gravity.TOP or Gravity.END
            setLayerGravity(1, top); setLayerSize(1, dp(26), dp(26)); setLayerInset(1, 0, dp(8), dp(8), 0)
            setLayerGravity(2, top); setLayerSize(2, dp(16), dp(16)); setLayerInset(2, 0, dp(13), dp(13), 0)
        }
    }

    /** Intestazione della dashboard del telefono: saluto, data e scorciatoie. */
    private fun phoneHeader() {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..12 -> getString(R.string.dash_greeting_morning)
            in 13..17 -> getString(R.string.dash_greeting_afternoon)
            else -> getString(R.string.dash_greeting_evening)
        }
        content.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(12), dp(4), dp(10))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = greeting
                    setTextColor(Color.WHITE)
                    maxLines = 1
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
                    // Si rimpicciolisce (fino a 16sp) invece di troncarsi accanto ai pulsanti.
                    setAutoSizeTextTypeUniformWithConfiguration(16, 24, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34)))
                addView(TextView(context).apply {
                    text = getString(R.string.dash_phone_hint)
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END // a capo accanto ai pulsanti
                    setTextColor(0xFFDDE3EA.toInt())
                    textSize = 13f
                    setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), 0x99000000.toInt())
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(chip(getString(R.string.dash_chip_widgets)) {
                startActivity(Intent(context, dev.openboxauto.WidgetCenterActivity::class.java)
                    .putExtra(dev.openboxauto.WidgetCenterActivity.EXTRA_PHONE, true))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38)).apply { marginEnd = dp(8) })
            addView(chip("⚙") {
                startActivity(Intent(context, dev.openboxauto.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }, LinearLayout.LayoutParams(dp(44), dp(38)))
        })
    }

    /** Widget vero di Android ("aw:<id>"), ospitato da CarWidgetHost. */
    private fun androidCard(key: String, cols: Int, widthDp: Int, cellHDp: Int = CARD_H): View {
        val id = WidgetPrefs.androidId(key) ?: -1
        val frame = CarWidgetHost.card(this, id)
            ?: return card(getString(R.string.dash_card_widget), MUTED).apply {
                addView(small().apply { text = getString(R.string.dash_widget_unavailable) })
            }
        frame.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR, intArrayOf(CARD, CARD_2)
        ).apply { cornerRadius = dp(18).toFloat() }
        frame.clipToOutline = true
        // Larghezza di una colonna in dp: margini della pagina (10+10) e della griglia (5+5),
        // 10 fra una colonna e l'altra.
        val colWidthDp = (widthDp - 30 - 10 * (cols - 1)) / cols
        val (w, h) = CarWidgetHost.span(this, id, cols, colWidthDp, cellHDp)
        frame.layoutParams = CardGrid.Span(w, h, scalable = false)
        return frame
    }

    /**
     * Scheda: titolo in alto e contenuto sotto. Sull'auto, in una scheda piu' alta del suo
     * contenuto (righe allungate, celle grandi) il contenuto si centra nello spazio sotto il
     * titolo invece di restare attaccato in alto con il vuoto sotto. Le schede che riempiono
     * gia' l'altezza (righe con peso: Ora, Musica...) non hanno spazio avanzato e non cambiano.
     */
    private inner class CardBox : LinearLayout(this@CarDashboardActivity) {
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            if (phone || childCount < 2) return
            val last = (childCount - 1 downTo 1).map { getChildAt(it) }
                .firstOrNull { it.visibility != View.GONE } ?: return
            val bottom = last.bottom + ((last.layoutParams as? MarginLayoutParams)?.bottomMargin ?: 0)
            val spare = height - paddingBottom - bottom
            if (spare < 2) return
            // super.onLayout rimette ogni volta le viste al loro posto: lo spostamento non si somma.
            for (i in 1 until childCount) getChildAt(i).offsetTopAndBottom(spare / 2)
        }
    }

    private fun card(title: String, accent: Int): LinearLayout = CardBox().apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR, intArrayOf(CARD, CARD_2)
        ).apply { cornerRadius = dp(18).toFloat() }
        addView(TextView(context).apply {
            text = title.uppercase()
            setTextColor(CarTheme.titleColor(context, accent))
            textSize = 11f
            letterSpacing = 0.12f
            typeface = Typeface.DEFAULT_BOLD
        })
    }

    private fun big(size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun small(color: Int = MUTED) = TextView(this).also { small(it, color) }

    private fun <T : TextView> small(v: T, color: Int): T = v.apply {
        textSize = 13f
        setTextColor(color)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = 15f
        gravity = Gravity.CENTER
        setPadding(dp(14), 0, dp(14), 0)
        background = GradientDrawable().apply {
            setColor(0xFF2A2F36.toInt())
            cornerRadius = dp(18).toFloat()
        }
        setOnClickListener { onClick() }
    }

    private fun clockCard() = card(getString(R.string.dash_card_clock), 0xFF7FB2FF.toInt()).apply {
        gravity = Gravity.CENTER_VERTICAL
        clockSeconds = false
        when (val style = ClockStyle.get(context)) {
            "analog", "minimal" -> {
                // Quadrante a sinistra, data a destra.
                gravity = Gravity.NO_GRAVITY
                val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                clockFace = AnalogClockView(context, style == "analog", CarTheme.titleColor(context, 0xFF7FB2FF.toInt()))
                    .also { row.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)) }
                val side = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), 0, 0, 0)
                }
                clockTime = big(22f).also { side.addView(it) }
                clockDate = small().also { side.addView(it) }
                row.addView(side, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            }
            "rings", "stacked" -> {
                // Anelli (ora e data a destra) o ore sopra i minuti (solo la data a destra).
                gravity = Gravity.NO_GRAVITY
                val accent = CarTheme.titleColor(context, 0xFF7FB2FF.toInt())
                val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
                clockFace = (if (style == "rings") RingsClockView(context, accent) else StackedClockView(context, accent))
                    .also { row.addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)) }
                val side = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), 0, 0, 0)
                }
                if (style == "rings") clockTime = big(22f).also { side.addView(it) }
                clockDate = small().apply { maxLines = 3 }.also { side.addView(it) }
                row.addView(side, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            }
            "segment", "neon" -> {
                clockFace = (if (style == "segment") SegmentClockView(context)
                    else NeonClockView(context, CarTheme.titleColor(context, 0xFF7FB2FF.toInt())))
                    .also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) }) }
                clockDate = small().apply { gravity = Gravity.CENTER; maxLines = 1 }
                    .also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }) }
            }
            "flip" -> {
                clockFace = FlipClockView(context)
                    .also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) }) }
                clockDate = small().apply { gravity = Gravity.CENTER; maxLines = 1 }
                    .also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) }) }
            }
            else -> {
                clockSeconds = style == "seconds"
                // Si rimpicciolisce nelle schede strette (telefono) invece di troncarsi.
                clockTime = big(46f).apply {
                    ellipsize = null
                    setAutoSizeTextTypeUniformWithConfiguration(20, 46, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                }.also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(58))) }
                clockDate = small().also { addView(it) }
            }
        }
        setOnClickListener { openClockApp() }
    }

    /**
     * Scheda Meteo nello stile scelto ([WeatherStyle]): Cielo (icona, temperatura, riga e
     * prossime ore sul cielo animato), Grande, Grafico delle ore, Ore grandi, Essenziale (sul
     * fondo delle altre schede). [showWeather] riempie le viste che lo stile ha creato.
     */
    private fun weatherCard() = card(getString(R.string.dash_card_weather), 0xFFFFC857.toInt()).apply {
        val style = WeatherStyle.get(context)
        weatherHourIcon = 22; weatherHourText = 12f; weatherHourNow = false
        if (style != "minimal") {
            // Sfondo: il cielo del tempo che fa (come la schermata Meteo), angoli tagliati dal contorno.
            weatherSky = SkyDrawable(dp(18).toFloat(), intArrayOf(CARD, CARD_2)).also { background = it }
            clipToOutline = true
            (getChildAt(0) as? TextView)?.let { shade(it) }
        }
        fun iconView(side: Int, margin: Int) = WeatherIconView(context).calm().also { weatherIcon = it }
            .let { it to LinearLayout.LayoutParams(dp(side), dp(side)).apply { rightMargin = dp(margin) } }
        when (style) {
            "big" -> addView(LinearLayout(context).apply {
                // Icona grande a sinistra, temperatura grande e riga sotto a destra.
                gravity = Gravity.CENTER_VERTICAL
                iconView(76, 10).let { (v, lp) -> addView(v, lp) }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    weatherMain = big(46f).also { shade(it); addView(it) }
                    weatherSub = small(PartsLine(context), SKY_TEXT).also { shade(it); addView(it) }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            "chart" -> {
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    iconView(30, 6).let { (v, lp) -> addView(v, lp) }
                    weatherMain = big(24f).also { shade(it); addView(it) }
                    weatherSub = small(PartsLine(context), SKY_TEXT).apply { maxLines = 1; setPadding(dp(8), 0, 0, 0); shade(this) }
                        .also { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
                })
                weatherChart = WeatherChartView(context).also {
                    addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(2) })
                }
            }
            "hours" -> {
                // Adesso e le prossime ore in colonne grandi, la riga sotto.
                weatherHourIcon = 34; weatherHourText = 16f; weatherHourNow = true
                weatherHours = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }.also {
                    addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                }
                weatherSub = small(PartsLine(context), SKY_TEXT).also { it.maxLines = 1; it.gravity = Gravity.CENTER; shade(it); addView(it) }
            }
            "minimal" -> addView(LinearLayout(context).apply {
                // Sobria: niente cielo ne' ore, temperatura e due righe.
                gravity = Gravity.CENTER_VERTICAL
                iconView(42, 10).let { (v, lp) -> addView(v, lp) }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    weatherMain = big(36f).also { addView(it) }
                    weatherSub = small(PartsLine(context), MUTED).also { addView(it) }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            else -> {
                // Icona animata (sempre in movimento mentre il cruscotto si vede) accanto alla temperatura.
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    iconView(50, 8).let { (v, lp) -> addView(v, lp) }
                    weatherMain = big(34f).also { shade(it); addView(it) }
                })
                weatherSub = small(PartsLine(context), SKY_TEXT).also { it.maxLines = 1; shade(it); addView(it) }
                // Prossime ore: colonnine "16" sopra "☁ 8°".
                weatherHours = LinearLayout(context).also {
                    addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
                }
            }
        }
        // Sull'auto la nostra schermata a tutto schermo (il Meteo di ColorOS e' solo
        // verticale); sul telefono l'app meteo di sistema.
        setOnClickListener { if (phone) openWeatherApp() else openCarWeather() }
    }

    /** Ombra dei testi sul cielo della scheda Meteo: leggibili anche sul sereno e sulla neve. */
    private fun shade(tv: TextView) = tv.setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), 0xB3000000.toInt())

    /**
     * Cielo della scheda Meteo secondo il tempo, il giorno/notte dei dati e il velo notturno
     * dell'auto. Si muove all'apparire del cruscotto (onResume) e quando cambia il tempo o
     * arriva il giorno/la notte, poi resta fermo.
     */
    private fun updateSky() {
        val sky = weatherSky ?: return
        val w = Weather.cached()
        val kind = w?.let { Sky.of(it.code) }
        val night = w?.let { !it.isDay } ?: false
        val key = kind?.let { "$it/$night" }
        if (key != null && skyKey != null && key != skyKey) skyAnimFrom = android.os.SystemClock.elapsedRealtime()
        if (key != null) skyKey = key
        sky.configure(kind, night, !phone && CarTheme.dimmed(this))
        sky.animateFrom(skyAnimFrom)
    }

    /** Meteo a tutto schermo nel riquadro di questo cruscotto (non va tra le recenti). */
    private fun openCarWeather() {
        val service = ServiceBridge.service ?: return openWeatherApp()
        val displayId = display?.displayId ?: return
        val component = CarWeatherActivity.component(if (this is CarDashboardActivity2) 1 else 0)
        Diag.log("Scheda Meteo: schermata a tutto schermo")
        Thread { runCatching { service.launch(displayId, component) }.onFailure { Diag.error("meteo a tutto schermo", it) } }.start()
    }

    /** La pagina della radio: nel riquadro o, dalla dashboard del telefono, sul telefono. */
    private fun openRadio() {
        if (phone) startActivity(Intent(this, PhoneRadioActivity::class.java)) else openApp(CarRadioActivity.COMPONENT)
    }

    /** Apre un'app meteo, se ce n'e' una (quella di sistema o Google). */
    private fun openWeatherApp() {
        val pkg = listOf("com.coloros.weather2", "com.oplus.weather", "com.coloros.weather", "com.heytap.weather",
            "com.google.android.apps.weather", "com.sec.android.daemonapp", "com.miui.weather2")
            .firstOrNull { packageManager.getLaunchIntentForPackage(it) != null }
        val cn = pkg?.let { packageManager.getLaunchIntentForPackage(it)?.component }
        if (cn != null) openApp(cn.flattenToString()) else Diag.log("Nessuna app meteo")
    }

    /** Apre l'orologio (sveglie, timer). */
    private fun openClockApp() {
        val cn = packageManager.resolveActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS), 0)
            ?.activityInfo?.let { packageManager.getLaunchIntentForPackage(it.packageName)?.component }
        if (cn != null) openApp(cn.flattenToString()) else Diag.log("Nessuna app orologio")
    }

    /**
     * Scheda Musica nello stile scelto ([MediaStyle]): Classico (copertina, titolo, barra,
     * comandi; fondo tinto dalla copertina), Copertina (a tutta scheda, testi sopra), Vinile
     * (disco che gira mentre suona), Equalizzatore (barre che saltano), Essenziale (titolo e
     * comandi grandi). [updateMedia] riempie le viste che lo stile ha creato.
     */
    private fun mediaCard() = card(getString(R.string.dash_card_music), 0xFF5EE0A0.toInt()).apply {
        mediaCardView = this
        mediaTint = 0
        mediaCoverArt = null
        val style = MediaStyle.get(context)
        mediaStyle = style
        val cover = style == "cover"
        if (cover) (getChildAt(0) as? TextView)?.let { shade(it) }
        // Titolo, artista e app (tocco: apre l'app che sta suonando).
        fun texts(titleSp: Float, padStart: Int) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(padStart), 0, 0, 0)
            mediaTitle = TextView(context).apply {
                setTextColor(Color.WHITE); textSize = titleSp; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                if (style == "minimal" || style == "bars") typeface = Typeface.DEFAULT_BOLD
                if (cover) shade(this)
            }.also { addView(it) }
            mediaArtist = small(if (cover) SKY_TEXT else MUTED).also { it.maxLines = 1; if (cover) shade(it); addView(it) }
            // Nell'essenziale e sulla copertina (gia' piena) niente riga dell'app.
            if (style != "minimal" && !cover) mediaApp = small(if (cover) SKY_TEXT else MUTED)
                .also { it.maxLines = 1; it.textSize = 11f; if (cover) shade(it); addView(it) }
            setOnClickListener { openMediaApp() }
        }
        when (style) {
            "cover" -> {
                addView(View(context), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(texts(15f, 0))
            }
            "vinyl" -> addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                mediaVinyl = VinylView(context).also { addView(it, LinearLayout.LayoutParams(dp(64), dp(64))) }
                addView(texts(15f, 12), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                setOnClickListener { openMediaApp() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            "bars" -> addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(texts(17f, 0), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                mediaEq = EqualizerView(context).also {
                    addView(it, LinearLayout.LayoutParams(dp(64), dp(44)).apply { marginStart = dp(10) })
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            "minimal" -> addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(texts(20f, 0), LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            else -> {
                val row = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    // Copertina o titolo: apre l'app che sta suonando.
                    setOnClickListener { openMediaApp() }
                }
                mediaArt = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply { setColor(0xFF2A2F36.toInt()); cornerRadius = dp(10).toFloat() }
                    clipToOutline = true
                }
                row.addView(mediaArt, LinearLayout.LayoutParams(dp(56), dp(56)))
                row.addView(texts(15f, 10), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            }
        }
        // Avanzamento: barra sottile e tempi ai lati (nell'essenziale niente barra).
        if (style != "minimal") {
            val progressRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            mediaPos = small(if (cover) SKY_TEXT else MUTED).apply { textSize = 11f; maxLines = 1; if (cover) shade(this) }.also { progressRow.addView(it) }
            mediaBar = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progressTintList = android.content.res.ColorStateList.valueOf(if (cover) Color.WHITE else 0xFF5EE0A0.toInt())
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x33FFFFFF)
            }
            progressRow.addView(mediaBar, LinearLayout.LayoutParams(0, dp(4), 1f).apply { marginStart = dp(8); marginEnd = dp(8) })
            mediaDur = small(if (cover) SKY_TEXT else MUTED).apply { textSize = 11f; maxLines = 1; if (cover) shade(this) }.also { progressRow.addView(it) }
            addView(progressRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        }
        // Comandi: nell'essenziale piu' grandi, con il tasto centrale in un tondo.
        val big = style == "minimal"
        val controls = LinearLayout(context).apply { gravity = Gravity.CENTER }
        fun ctl(label: String, action: () -> Unit) = TextView(context).apply {
            text = label; textSize = if (big) 26f else 22f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            if (cover) shade(this)
            setOnClickListener { action() }
        }
        val h = dp(if (big) 48 else 40)
        controls.addView(ctl("⏮") { media { it.transportControls.skipToPrevious() } },
            LinearLayout.LayoutParams(0, h, 1f))
        mediaPlay = ctl("⏯") {
            // Niente da comandare e un'app predefinita: play in quella.
            if (mediaIdleApp != null) playDefaultApp()
            else media {
                if (it.playbackState?.state == PlaybackState.STATE_PLAYING) it.transportControls.pause()
                else it.transportControls.play()
            }
        }.apply {
            if (big) background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x335EE0A0) }
        }
        controls.addView(mediaPlay, if (big) LinearLayout.LayoutParams(h, h).apply { marginStart = dp(16); marginEnd = dp(16) }
            else LinearLayout.LayoutParams(0, h, 1f))
        controls.addView(ctl("⏭") { media { it.transportControls.skipToNext() } },
            LinearLayout.LayoutParams(0, h, 1f))
        addView(controls)
    }

    /**
     * Contachilometri ad arco (0-160 km/h, 0-100 mph dove si usano le miglia, come la scheda
     * Viaggio); il colore passa da verde ad ambra a corallo alle stesse soglie in km/h.
     * Con l'adattatore OBD collegato (lo tiene la sessione dell'auto, MotionMonitor) mostra la
     * velocita' dell'auto invece di quella del GPS.
     */
    private fun speedCard() = card(getString(R.string.dash_card_speed), 0xFFFF7A6B.toInt()).apply {
        speedMiles = dev.openboxauto.Trip.miles(context)
        speedValue = SpeedView(context, SpeedStyle.get(context), speedMiles)
            .also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)) }
        if (!hasLocation()) addView(small().apply {
            text = getString(R.string.dash_allow_location_phone); gravity = Gravity.CENTER
        })
    }

    private fun showSpeed(kmh: Float?) {
        val g = speedValue ?: return
        val shown = kmh?.let { if (speedMiles) it / dev.openboxauto.Trip.KM_PER_MILE else it }?.roundToInt()
        g.set(shown, kmh)
    }

    /**
     * L'app del calendario da aprire. Con piu' app che si dichiarano calendario (sul Pixel anche
     * Tasker) e nessuna predefinita, resolveActivity da' il selettore di sistema
     * (`android/...ResolverActivity`), che sul display dell'auto si chiudeva subito: il tocco
     * non apriva nulla. Ordine: la predefinita scelta dall'utente, Google Calendar, la prima
     * delle altre; si apre la sua attivita' principale.
     */
    private fun calendarComponent(): android.content.ComponentName? {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)
        val pm = packageManager
        val default = pm.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName?.takeIf { it != "android" }
        val all = pm.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }
            .filter { it != "android" }.distinct()
        val google = "com.google.android.calendar"
        val order = listOfNotNull(default, google.takeIf { it in all }) + all + google
        for (pkg in order) {
            pm.getLaunchIntentForPackage(pkg)?.component?.let { return it }
        }
        return null
    }

    /** Prossimi impegni del calendario (fino a 3), aggiornati ogni minuto, nello stile scelto ([AgendaStyle]). */
    private fun calendarCard() = card(getString(R.string.dash_card_calendar), dev.openboxauto.WidgetCenterActivity.CAL_COLOR).apply {
        // Tocco: apre l'app del calendario.
        setOnClickListener {
            val cn = calendarComponent()
            if (cn != null) openApp(cn.flattenToString()) else Diag.log("Nessuna app calendario")
        }
        agendaList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, 0)
        }.also { addView(it) }
        val style = AgendaStyle.get(context)
        agendaView = if (style == "list") null else AgendaView(context, style, dev.openboxauto.WidgetCenterActivity.CAL_COLOR)
            .also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) }) }
        agendaShown = 0L
        updateAgenda()
    }

    private fun updateAgenda() {
        val list = agendaList ?: return
        val now = System.currentTimeMillis()
        // Il tick chiama ogni secondo; il calendario si rilegge al cambio di minuto. Non si guarda se la
        // lista ha righe: con gli stili disegnati e' sempre vuota.
        val granted = dev.openboxauto.Agenda.granted(this)
        if (granted == agendaGranted && !dev.openboxauto.Agenda.due(agendaShown, now)) return
        agendaShown = now
        agendaGranted = granted
        list.removeAllViews()
        val drawn = agendaView
        if (!granted) {
            drawn?.visibility = View.GONE
            list.addView(small().apply { text = getString(R.string.dash_allow_calendar_phone) })
            return
        }
        val events = dev.openboxauto.Agenda.upcoming(this, 3)
        if (drawn != null) { drawn.visibility = View.VISIBLE; drawn.set(events); return }
        if (events.isEmpty()) {
            list.addView(big(22f).apply { text = getString(R.string.dash_no_events) })
            list.addView(small().apply { text = getString(R.string.dash_next_7_days) })
            return
        }
        events.forEach { e ->
            list.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
                addView(TextView(context).apply {
                    text = dev.openboxauto.Agenda.whenLabel(e)
                    setTextColor(dev.openboxauto.WidgetCenterActivity.CAL_COLOR)
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    maxLines = 1
                }, LinearLayout.LayoutParams(dp(92), LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(TextView(context).apply {
                    text = e.title
                    setTextColor(Color.WHITE)
                    textSize = 15f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
        }
    }

    /** Destinazioni rapide: un pulsante per indirizzo, la navigazione parte nel riquadro. */
    private fun navCard() = card(getString(R.string.dash_card_destinations), dev.openboxauto.WidgetCenterActivity.NAV_COLOR).apply {
        val places = dev.openboxauto.Destinations.set(context)
        if (places.isEmpty()) {
            addView(small().apply {
                text = getString(R.string.dash_set_home_work)
                setPadding(0, dp(8), 0, 0)
            })
            return@apply
        }
        // Stile ([DestinationsStyle]): i pulsanti di sempre, o gli altri disegnati da DestinationsView.
        val style = DestinationsStyle.get(context)
        if (style != "buttons") {
            addView(DestinationsView(context, style, dev.openboxauto.WidgetCenterActivity.NAV_COLOR, places) { navigate(it) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) })
            return@apply
        }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        places.forEach { p ->
            row.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = GradientDrawable().apply { setColor(0x2E7DF07D); cornerRadius = dp(14).toFloat() }
                setPadding(dp(6), dp(8), dp(6), dp(8))
                addView(ImageView(context).apply {
                    setImageResource(when (p.id) {
                        "home" -> dev.openboxauto.R.drawable.ic_home
                        "work" -> dev.openboxauto.R.drawable.ic_car
                        else -> dev.openboxauto.R.drawable.ic_star
                    })
                    imageTintList = android.content.res.ColorStateList.valueOf(dev.openboxauto.WidgetCenterActivity.NAV_COLOR)
                }, LinearLayout.LayoutParams(dp(28), dp(28)))
                addView(TextView(context).apply {
                    text = p.label
                    setTextColor(Color.WHITE)
                    textSize = 14f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                })
                setOnClickListener { navigate(p) }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = dp(4); marginEnd = dp(4)
            })
        }
        addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(8) })
    }

    private fun navigate(p: dev.openboxauto.Destinations.Place) {
        Diag.log("Navigazione verso ${p.label}")
        dev.openboxauto.drive.RouteWeather.destination(p.address)
        navigate({ dev.openboxauto.Navigators.intent(this, p.address) }) { dev.openboxauto.Navigators.amArgs(this, p.address) }
    }

    /** Distributore o colonnina della scheda «Distributori»: verso le sue coordinate, che nel registro non vanno. */
    private fun navigate(lat: Double, lon: Double) {
        Diag.log("Navigazione verso un distributore o una colonnina")
        dev.openboxauto.drive.RouteWeather.destination(lat, lon)
        navigate({ dev.openboxauto.Navigators.intent(this, lat, lon) }) { dev.openboxauto.Navigators.amArgs(this, lat, lon) }
    }

    /** Nel navigatore preferito (Maps o Waze, scelto sul telefono): [intent] sul telefono, [amArgs] sull'auto. */
    private fun navigate(intent: () -> Intent, amArgs: () -> List<String>) {
        if (phone) {
            runCatching { startActivity(intent()) }.onFailure { Diag.error("navigazione", it) }
            return
        }
        val service = ServiceBridge.service ?: return
        val displayId = display?.displayId ?: return
        Thread {
            val out = runCatching { service.start(displayId, amArgs()) }
                .getOrElse { "errore: ${it.message}" }
            Diag.log("Navigazione su $displayId: ${dev.openboxauto.Navigators.withoutPlace(out)}")
        }.start()
    }

    // ---- scheda «Navigazione»: prossima manovra di Google Maps o Waze, dalla loro notifica (NavInfo) ----

    /**
     * Freccia, distanza, via e arrivo previsto. Si iscrive a NavInfo finche' e' sullo schermo:
     * cosi' build() la ricrea senza lasciare ascoltatori appesi e non servono altri agganci.
     */
    private fun navInfoCard() = card(getString(R.string.dash_card_navigation), dev.openboxauto.WidgetCenterActivity.NAVINFO_COLOR).apply {
        // Stili disegnati ([NavStyle]): la stessa manovra, la disegna NavStyleView.
        val style = NavStyle.get(context)
        if (style != "classic") {
            val drawn = NavStyleView(context, style, dev.openboxauto.WidgetCenterActivity.NAVINFO_COLOR)
            addView(drawn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) })
            val update: () -> Unit = { showNavStyled(drawn) }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) { dev.openboxauto.NavInfo.addListener(update); update() }
                override fun onViewDetachedFromWindow(v: View) { dev.openboxauto.NavInfo.removeListener(update) }
            })
            update()
            setOnClickListener { openNavigator() }
            return@apply
        }
        // Freccia animata durante la navigazione (onda e respiro, piu' rapidi a manovra vicina).
        val arrow = NavArrowView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            ringColor = dev.openboxauto.WidgetCenterActivity.NAVINFO_COLOR
        }
        // La distanza ("300 m") in grande; testi piu' lunghi si rimpiccioliscono invece di troncarsi.
        val distance = big(34f).apply {
            ellipsize = null
            setAutoSizeTextTypeUniformWithConfiguration(15, 34, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val street = TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 15f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        val arrival = small().apply { maxLines = 1 }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(arrow, LinearLayout.LayoutParams(dp(64), dp(64)))
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
            addView(distance, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))
            addView(street)
        }
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        // Scheda stretta (schermo diviso, piu' colonne): freccia piu' piccola, piu' spazio al testo.
        row.addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
            val size = if (r - l < dp(230)) dp(40) else dp(64)
            val lp = arrow.layoutParams
            if (lp.width != size) v.post { lp.width = size; lp.height = size; arrow.layoutParams = lp }
        }
        addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        addView(arrival)
        val update: () -> Unit = { showNavInfo(arrow, distance, street, arrival) }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { dev.openboxauto.NavInfo.addListener(update); update() }
            override fun onViewDetachedFromWindow(v: View) { dev.openboxauto.NavInfo.removeListener(update) }
        })
        update()
        setOnClickListener { openNavigator() }
    }

    /** Come [showNavInfo], per gli stili disegnati: testi e freccia (gia' colorata) alla vista. */
    private fun showNavStyled(v: NavStyleView) {
        val s = dev.openboxauto.NavInfo.current
        fun turn(color: Int) = getDrawable(dev.openboxauto.R.drawable.ic_turn)?.mutate()?.apply { setTint(color) }
        if (s == null) {
            val off = !MediaListener.isEnabled(this)
            val waze = !off && wazeOnTap()
            v.set(false, getString(when {
                off -> R.string.dash_nav_notif_off
                waze -> R.string.nav_waze_open
                else -> R.string.dash_nav_none
            }), getString(when {
                off -> R.string.dash_nav_enable_notif
                waze -> R.string.nav_waze_no_turns
                phone -> R.string.dash_nav_start_phone
                else -> R.string.dash_nav_start_car
            }), "", null, still = off)
            return
        }
        val d = s.arrow?.let { runCatching { it.loadDrawable(this) }.getOrNull() }?.mutate()
        // Sagoma su fondo trasparente (quella di Maps): bianca; con un fondo pieno com'e'.
        val shape = d != null && runCatching {
            (d as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { Color.alpha(it.getPixel(0, 0)) == 0 } ?: true
        }.getOrDefault(true)
        if (shape) d?.setTint(Color.WHITE)
        v.set(true, s.distance.ifEmpty { "—" }, s.street, s.arrival, d ?: turn(Color.WHITE))
    }

    private fun showNavInfo(arrow: NavArrowView, distance: TextView, street: TextView, arrival: TextView) {
        val s = dev.openboxauto.NavInfo.current
        if (s == null) {
            val off = !MediaListener.isEnabled(this)
            // Waze aperto: la manovra non la da' (vedi NavInfo.wazeOpen), si dice solo che c'e'.
            val waze = !off && wazeOnTap()
            distance.text = getString(when {
                off -> R.string.dash_nav_notif_off
                waze -> R.string.nav_waze_open
                else -> R.string.dash_nav_none
            })
            street.text = getString(when {
                off -> R.string.dash_nav_enable_notif
                waze -> R.string.nav_waze_no_turns
                phone -> R.string.dash_nav_start_phone
                else -> R.string.dash_nav_start_car
            })
            arrival.visibility = View.GONE
            distance.maxLines = 2 // «Nessuna navigazione» nelle schede strette va a capo
            arrow.active = false
            arrow.idle = !off
            arrow.setImageResource(dev.openboxauto.R.drawable.ic_navigation)
            arrow.imageTintList = android.content.res.ColorStateList.valueOf(if (off) 0x66FFFFFF else dev.openboxauto.WidgetCenterActivity.NAVINFO_COLOR)
            return
        }
        distance.maxLines = 1
        distance.text = s.distance.ifEmpty { "—" }
        arrow.setDistanceText(s.distance)
        arrow.idle = false
        arrow.active = true
        street.text = s.street
        arrival.text = s.arrival
        arrival.visibility = if (s.arrival.isEmpty()) View.GONE else View.VISIBLE
        val d = s.arrow?.let { runCatching { it.loadDrawable(this) }.getOrNull() }
        if (d == null) {
            arrow.setImageResource(dev.openboxauto.R.drawable.ic_turn)
            arrow.imageTintList = android.content.res.ColorStateList.valueOf(dev.openboxauto.WidgetCenterActivity.NAVINFO_COLOR)
            return
        }
        arrow.setImageDrawable(d)
        // La freccia di Maps e' una sagoma su fondo trasparente, nera o bianca secondo il tema:
        // la si colora di bianco. Se ha un fondo pieno (angolo opaco) la si lascia com'e',
        // altrimenti diventerebbe un quadrato bianco.
        val shape = runCatching {
            (d as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { Color.alpha(it.getPixel(0, 0)) == 0 } ?: true
        }.getOrDefault(true)
        arrow.imageTintList = if (shape) android.content.res.ColorStateList.valueOf(Color.WHITE) else null
    }

    /** «Waze aperto, tocca per aprirlo» si dice solo se il tocco apre Waze, cioe' se e' il preferito. */
    private fun wazeOnTap() = dev.openboxauto.NavInfo.wazeOpen &&
        dev.openboxauto.Navigators.preferred(this) == dev.openboxauto.Navigators.App.WAZE

    /**
     * Apre il navigatore preferito, anche se ne sta navigando un altro (che continua): sull'auto
     * nel riquadro della scheda, sul telefono sul telefono. Maps centrato su dove si e', se si sa.
     */
    private fun openNavigator() {
        val nav = dev.openboxauto.Navigators.launch(this)
            ?: run { Diag.log("Scheda Navigazione: navigatore non installato"); return }
        Diag.log("Scheda Navigazione: apro ${nav.component.packageName} (${nav.how})")
        val component = nav.component.flattenToString()
        if (phone) {
            runCatching { startActivity(nav.intent) }.onFailure { Diag.error("scheda navigazione", it); openApp(component) }
            return
        }
        val service = ServiceBridge.service ?: return
        val displayId = display?.displayId ?: return
        LauncherPrefs.addRecent(this, component)
        dev.openboxauto.AutoStartPrefs.recordLaunch(this, if (this is CarDashboardActivity2) 1 else 0, component)
        Thread { nav.start(service, displayId) }.start()
    }

    // ---- scheda «Parcheggio»: dove e' rimasta l'auto (dev.openboxauto.Parking) ----

    /**
     * Distanza da qui in grande, indirizzo, da quanto tempo. Il tocco apre Google Maps a piedi
     * verso l'auto: sul telefono sul telefono, sull'auto nel riquadro della scheda.
     * Negli stili non classici ([ParkingStyle]) col posto salvato disegna tutto [ParkingView].
     */
    private fun parkingCard() = card(getString(R.string.park_card), dev.openboxauto.WidgetCenterActivity.PARK_COLOR).apply {
        val accent = dev.openboxauto.WidgetCenterActivity.PARK_COLOR
        val spot = dev.openboxauto.Parking.get(context)
        val style = ParkingStyle.get(context)
        // Scadenza della sosta: nel titolo il pulsante per impostarla, sotto il conto alla rovescia.
        val timer = ParkTimerStrip(this@CarDashboardActivity, phone)
        if (spot != null && style != "classic") {
            dev.openboxauto.Parking.ensureAddress(context)
            contentDescription = getString(R.string.park_walk)
            val drawn = ParkingView(context, style, accent)
            addView(drawn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(6) })
            parkingUpdate = {
                drawn.set(spot, lastLocation, dev.openboxauto.Parking.label(spot), dev.openboxauto.Parking.whenText(context, spot))
                timer.update(lastLocation)
            }
            timer.addTo(this)
            parkingUpdate?.invoke()
            setOnClickListener { walkToCar(spot) }
            return@apply
        }
        val icon = ImageView(context).apply {
            setImageResource(dev.openboxauto.R.drawable.ic_parking)
            imageTintList = android.content.res.ColorStateList.valueOf(accent)
            background = GradientDrawable().apply { setColor(0x33FFA94D); cornerRadius = dp(12).toFloat() }
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val distance = big(30f).apply {
            ellipsize = null
            setAutoSizeTextTypeUniformWithConfiguration(14, 30, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(icon, LinearLayout.LayoutParams(dp(40), dp(40)))
        row.addView(distance, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(10) })
        addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        val address = TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 15f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        }
        addView(address, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        val since = small().apply { maxLines = 1 }
        addView(since)
        if (spot == null) {
            distance.text = getString(R.string.park_none)
            distance.setTextColor(0xB3FFFFFF.toInt())
            address.visibility = View.GONE
            since.maxLines = 2
            since.text = getString(if (hasLocation()) R.string.park_none_hint else R.string.dash_allow_location_phone)
            timer.addTo(this)
            parkingUpdate = { timer.update(null) }
            parkingUpdate?.invoke()
            return@apply
        }
        dev.openboxauto.Parking.ensureAddress(context)
        address.text = dev.openboxauto.Parking.label(spot)
        contentDescription = getString(R.string.park_walk)
        timer.addTo(this)
        if (timer.running) {
            // Il conto alla rovescia conta piu' del resto: nelle righe basse dell'auto l'indirizzo gli lascia il posto.
            address.maxLines = 1
            since.visibility = View.GONE
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val show = if (v.height >= dp(148)) View.VISIBLE else View.GONE
                if (address.visibility != show) address.post { address.visibility = show }
            }
        }
        parkingUpdate = {
            timer.update(lastLocation)
            val here = lastLocation
            val meters = here?.let { dev.openboxauto.Parking.distanceFrom(spot, it) }
            val d = when {
                meters == null -> "—"
                meters < 30f -> getString(R.string.park_here)
                else -> dev.openboxauto.Parking.distanceText(meters)
            }
            val w = dev.openboxauto.Parking.whenText(context, spot)
            // Ogni secondo dal tick: si riscrive solo se cambia (il testo ridimensionato costa un layout).
            if (distance.text.toString() != d) distance.text = d
            if (since.text.toString() != w) since.text = w
        }
        parkingUpdate?.invoke()
        setOnClickListener { walkToCar(spot) }
    }

    private fun walkToCar(spot: dev.openboxauto.Parking.Spot) {
        Diag.log("Scheda Parcheggio: a piedi verso l'auto")
        if (phone) {
            runCatching { startActivity(dev.openboxauto.Parking.walkIntent(this, spot)) }
                .onFailure { Diag.error("navigazione verso il parcheggio", it) }
            return
        }
        val service = ServiceBridge.service ?: return
        val displayId = display?.displayId ?: return
        Thread {
            val out = runCatching { service.start(displayId, dev.openboxauto.Parking.walkAmArgs(this, spot)) }
                .getOrElse { "errore: ${it.message}" }
            Diag.log("Parcheggio su $displayId: ${dev.openboxauto.Navigators.withoutPlace(out)}")
        }.start()
    }

    /**
     * Batteria del telefono nello stile scelto ([BatteryStyle]): verde, ambra sotto il 50%,
     * corallo sotto il 20%, azzurra attaccata alla corrente; animata in carica e in scarica.
     */
    private fun phoneCard() = card(getString(R.string.dash_card_phone), 0xFFB59CFF.toInt()).apply {
        phoneBattery = BatteryView(context, BatteryStyle.get(context), getString(R.string.dash_battery))
            .also { addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)) }
        phoneBatterySub = small().apply { gravity = Gravity.CENTER; maxLines = 1 }.also { addView(it) }
    }

    /**
     * Scheda Preferiti della misura [size] ([FavoritesSize]) su [cells] celle affiancate e [rows]
     * una sopra l'altra (una riga di app per cella). Posti
     * fissi nella scheda di sempre (4 per cella sull'auto, 5 sul telefono); nelle barre e nelle
     * schede larghe del telefono quanti ne stanno ([FavoritesStrip]). Solo i preferiti, e un "+"
     * per sceglierne se avanzano posti.
     */
    private fun favoritesCard(size: String, cells: Int, rows: Int) = card(getString(R.string.dash_card_favorites), 0xFFFF9BD2.toInt()).apply {
        val pm = packageManager
        val bar = !phone && FavoritesSize.isBar(size)
        val vertical = bar && FavoritesSize.isVertical(size)
        val fixed = when {
            bar -> 0
            phone -> if (size == "1x") 5 else 0
            else -> 4 * cells * rows
        }
        val slots = if (fixed > 0) fixed else FAV_MAX_SLOTS
        if (bar) {
            // Barra: margini piu' stretti; nella verticale il titolo sta nella larghezza della barra.
            if (vertical) setPadding(dp(8), dp(10), dp(8), dp(10)) else setPadding(dp(14), dp(8), dp(14), dp(6))
            (getChildAt(0) as? TextView)?.apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                if (vertical) gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        fun valid(c: String) = android.content.ComponentName.unflattenFromString(c)
            ?.let { runCatching { pm.getActivityInfo(it, 0) }.getOrNull() } != null
        val favs = LauncherPrefs.favorites(context).filter(::valid).take(slots)
        // Solo i preferiti scelti: prima i posti avanzati si riempivano con le app recenti in
        // grigio, e nelle barre (molti posti) comparivano app mai scelte, come il Calendario.
        val recents = emptyList<String>()
        // Posto minimo di un'app: sul telefono un po' meno, cosi' la scheda larga ne tiene 5 come prima.
        val strip = FavoritesStrip(context, vertical, fixed, dp(if (vertical) 70 else if (phone) 64 else 72), lines = if (bar) 1 else rows)
        // Stile delle app ([FavoritesStyle]): il classico e' la cella di sempre, gli altri li disegna FavoriteCellView.
        val style = FavoritesStyle.get(context)
        fun cell(key: String, icon: android.graphics.drawable.Drawable?, label: CharSequence, muted: Boolean, onClick: () -> Unit): View =
            if (style != "classic") FavoriteCellView(context, style, icon, label, FavoritesStyle.colorOf(key, icon), muted)
                .apply { setOnClickListener { onClick() } }
            else LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                // Larga quanto la cella (al massimo 44 dp): nelle schede strette (4 colonne,
                // schermo diviso) l'icona si rimpicciolisce invece di coprire le vicine.
                addView(ImageView(context).apply {
                    setImageDrawable(icon)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dp(1), 0, dp(1), 0)
                    if (muted) alpha = 0.8f
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))
                addView(TextView(context).apply {
                    text = label; setTextColor(if (muted) MUTED else Color.WHITE); textSize = 11f
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                })
                setOnClickListener { onClick() }
            }
        (favs.map { it to false } + recents.map { it to true }).forEach { (comp, recent) ->
            val info = pm.getActivityInfo(android.content.ComponentName.unflattenFromString(comp)!!, 0)
            strip.add(cell(comp, info.loadIcon(pm), info.loadLabel(pm), recent) { openApp(comp) },
                if (recent) FavoritesStrip.Kind.RECENT else FavoritesStrip.Kind.FAVORITE)
        }
        if (favs.size < slots && style != "classic") {
            strip.add(FavoriteCellView(context, style, null, getString(R.string.dash_choose), FavoritesStyle.GREY, false, plus = true)
                .apply { setOnClickListener { editFavorites() } }, FavoritesStrip.Kind.PLUS)
        } else if (favs.size < slots) {
            val plus = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0x1FFFFFFF); setStroke(dp(1), 0x40FFFFFF)
            }
            strip.add(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                // Tondo di 44 dp, o piu' piccolo se la cella e' piu' stretta (come le icone).
                val plusView = TextView(context).apply {
                    text = "＋"; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = plus
                }
                addView(android.widget.FrameLayout(context).apply {
                    addView(plusView, android.widget.FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
                    addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
                        val side = minOf(r - l - v.paddingLeft - v.paddingRight, dp(44)).coerceAtLeast(1)
                        val lp = plusView.layoutParams
                        if (lp.width != side) v.post { lp.width = side; lp.height = side; plusView.layoutParams = lp }
                    }
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))
                addView(TextView(context).apply {
                    text = getString(R.string.dash_choose); setTextColor(MUTED); textSize = 11f; gravity = Gravity.CENTER; maxLines = 1
                })
                setOnClickListener { editFavorites() }
            }, FavoritesStrip.Kind.PLUS)
        }
        addView(strip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
            topMargin = dp(if (bar) 4 else 8)
        })
    }

    // ---- aggiornamenti ----

    private fun updateClock() {
        val now = Date()
        val locale = Locale.getDefault()
        clockTime?.text = SimpleDateFormat(if (clockSeconds) "HH:mm:ss" else "HH:mm", locale).format(now)
        clockFace?.invalidate()
        clockDate?.text = SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(now)
            .replaceFirstChar { it.uppercase() }
    }

    private fun updatePhone() {
        val tv = phoneBattery ?: return
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        // Animazione di carica solo se carica davvero: attaccata ma piena, o ferma (carica
        // adattiva, porta USB debole: stato "non in carica"), la scheda resta ferma.
        val charging = b.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING
        tv.set(pct, plugged, plugged && charging && pct < 100)
        phoneBatterySub?.text = if (plugged) getString(R.string.dash_charging) else ""
        phoneBatterySub?.visibility = if (plugged) View.VISIBLE else View.GONE
    }

    private fun updateMedia() {
        val title = mediaTitle ?: return
        fun idle(t: String, sub: String) {
            mediaTitleIcon(null, null)
            title.put(t)
            mediaArtist?.put(sub)
            mediaApp?.put("")
            mediaArt?.setImageResource(dev.openboxauto.R.drawable.ic_music)
            mediaArt?.imageTintList = android.content.res.ColorStateList.valueOf(0x66FFFFFF)
            mediaArt?.scaleType = ImageView.ScaleType.CENTER_INSIDE
            mediaArt?.setPadding(dp(14), dp(14), dp(14), dp(14))
            mediaBar?.progress = 0
            mediaPos?.put(""); mediaDur?.put("")
            mediaVinyl?.set(null, false)
            mediaEq?.setPlaying(false)
            tintMediaCard(null)
        }
        mediaIdleApp = null
        if (!MediaListener.isEnabled(this)) { idle(getString(R.string.dash_music_off), getString(R.string.dash_music_enable)); return }
        val c = player()
        val md = c?.metadata
        // Sessioni senza brano (es. l'app Google) non contano: niente "—" come titolo.
        if (c == null || md == null || md.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()) {
            val pref = dev.openboxauto.MusicApp.get(this)
            if (pref == null) { idle(getString(R.string.dash_nothing_playing), getString(R.string.dash_start_music)); return }
            // App musicale predefinita: icona e nome, il tocco la apre, il play la fa suonare.
            idle(dev.openboxauto.MusicApp.appLabel(this, pref), getString(R.string.dash_music_tap_open))
            mediaIdleApp = pref
            val icon = runCatching { packageManager.getApplicationIcon(pref) }.getOrNull()
            if (icon != null) {
                mediaArt?.imageTintList = null
                mediaArt?.setPadding(dp(6), dp(6), dp(6), dp(6))
                mediaArt?.setImageDrawable(icon)
            }
            mediaVinyl?.set(appIconBitmap(pref), false)
            // Stili senza copertina ne' disco (Copertina, Equalizzatore, Essenziale): icona accanto al nome.
            if (mediaArt == null && mediaVinyl == null) mediaTitleIcon(pref, icon)
            mediaPlay?.put("▶")
            return
        }
        dev.openboxauto.MusicApp.noteSeen(this, c.packageName)
        mediaTitleIcon(null, null)
        title.put(md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: "—")
        mediaArtist?.put(md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "")
        mediaApp?.put(runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(c.packageName, 0))
        }.getOrNull() ?: "")
        val art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
        mediaArt?.imageTintList = null
        mediaArt?.setPadding(0, 0, 0, 0)
        mediaArt?.scaleType = ImageView.ScaleType.CENTER_CROP
        if (art != null) mediaArt?.setImageBitmap(art)
        else mediaArt?.setImageDrawable(runCatching { packageManager.getApplicationIcon(c.packageName) }.getOrNull())
        tintMediaCard(art)
        val state = c.playbackState
        val playing = state?.state == PlaybackState.STATE_PLAYING
        mediaPlay?.put(if (playing) "⏸" else "▶")
        // Vinile: senza copertina l'etichetta e' l'icona dell'app.
        mediaVinyl?.set(art ?: appIconBitmap(c.packageName), playing)
        mediaEq?.setPlaying(playing)
        // Posizione stimata: quella dell'ultimo aggiornamento + il tempo passato, se suona.
        val duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        if (state != null && duration > 0) {
            var pos = state.position
            if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
                pos += ((android.os.SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
            }
            pos = pos.coerceIn(0, duration)
            mediaBar?.progress = (pos * 1000 / duration).toInt()
            mediaPos?.put(mmss(pos))
            mediaDur?.put(mmss(duration))
        } else {
            mediaBar?.progress = 0
            mediaPos?.put(""); mediaDur?.put("")
        }
    }

    /** Icona dell'app [pkg] a sinistra del titolo della scheda Musica (null = nessuna); cambia solo se cambia l'app. */
    private fun mediaTitleIcon(pkg: String?, icon: android.graphics.drawable.Drawable?) {
        val t = mediaTitle ?: return
        if (pkg == mediaTitleIconPkg && (pkg == null || t.compoundDrawablesRelative[0] != null)) return
        mediaTitleIconPkg = pkg
        if (pkg == null || icon == null) { t.setCompoundDrawablesRelative(null, null, null, null); return }
        val side = (t.textSize * 1.5f).toInt()
        icon.mutate().setBounds(0, 0, side, side)
        t.compoundDrawablePadding = dp(8)
        t.setCompoundDrawablesRelative(icon, null, null, null)
    }

    /** Icona dell'app in bitmap (etichetta del vinile senza copertina), tenuta finche' l'app e' la stessa. */
    private fun appIconBitmap(pkg: String): android.graphics.Bitmap? {
        mediaIcon?.let { if (it.first == pkg) return it.second }
        val bmp = runCatching {
            val icon = packageManager.getApplicationIcon(pkg)
            val side = dp(96)
            android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888).also {
                val cv = android.graphics.Canvas(it)
                cv.drawColor(0xFF2A2F36.toInt())
                icon.setBounds(side / 6, side / 6, side * 5 / 6, side * 5 / 6)
                icon.draw(cv)
            }
        }.getOrNull()
        mediaIcon = pkg to bmp
        return bmp
    }

    private fun mmss(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** Sfondo della scheda tinto col colore medio della copertina (scurito); senza copertina, quello di serie. */
    private fun tintMediaCard(art: android.graphics.Bitmap?) {
        val view = mediaCardView ?: return
        if (mediaStyle == "cover") {
            // Copertina a tutta scheda: si ridisegna solo quando cambia la copertina.
            if (art === mediaCoverArt && view.background is CoverDrawable) return
            mediaCoverArt = art
            view.background = CoverDrawable(art, dp(18).toFloat(), intArrayOf(CARD, CARD_2))
            view.clipToOutline = true
            return
        }
        val color = art?.let {
            runCatching {
                val one = android.graphics.Bitmap.createScaledBitmap(it, 1, 1, true)
                val c = one.getPixel(0, 0)
                if (one != it) one.recycle()
                c
            }.getOrNull()
        } ?: 0
        if (color == mediaTint) return
        mediaTint = color
        // Equalizzatore nel colore della copertina, schiarito perche' si veda sul fondo.
        mediaEq?.color = if (color == 0) 0xFF5EE0A0.toInt() else blend(color, Color.WHITE, 0.35f)
        val top = if (color == 0) CARD else blend(color, 0xFF000000.toInt(), 0.55f)
        val bottom = if (color == 0) CARD_2 else blend(color, 0xFF000000.toInt(), 0.78f)
        view.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom))
            .apply { cornerRadius = dp(18).toFloat() }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(x: Int, s: Int) = (x shr s) and 0xFF
        fun mix(s: Int) = (ch(a, s) * (1 - t) + ch(b, s) * t).toInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** Apre l'app che sta suonando (sull'auto nel riquadro, sul telefono sul telefono). */
    private fun openMediaApp() {
        // A riposo con un'app predefinita: quella; se no l'app che suona (o l'ultima sessione).
        val pkg = mediaIdleApp ?: player()?.packageName
            ?: dev.openboxauto.MusicApp.get(this) ?: return
        if (pkg == packageName) return openRadio()
        val cn = packageManager.getLaunchIntentForPackage(pkg)?.component ?: return
        Diag.log("Scheda Musica: apro $pkg")
        openApp(cn.flattenToString())
    }

    /** Play nell'app musicale predefinita, a scheda ferma; la scheda si aggiorna quando parte. */
    private fun playDefaultApp() {
        dev.openboxauto.MusicApp.play(this)
        for (ms in longArrayOf(800, 2_000, 4_000)) handler.postDelayed({ updateMedia() }, ms)
    }

    /** Il lettore della scheda Musica. Con la scheda Radio accesa la radio sta li', qui resta l'app di musica. */
    private fun player() = MediaListener.activeController(this, radio = "radio" !in WidgetPrefs.enabledIds(this, phone))

    private fun media(action: (android.media.session.MediaController) -> Unit) {
        val c = player() ?: return
        runCatching { action(c) }.onFailure { Diag.error("comando musica", it) }
        handler.postDelayed({ updateMedia() }, 300)
    }

    private fun showWeather() {
        // Nessuna vista del meteo: la scheda non c'e'.
        if (weatherMain == null && weatherSub == null && weatherHours == null && weatherChart == null) return
        val w = Weather.cached()
        weatherShown = weatherKey()
        weatherChart?.set(w)
        if (w == null) {
            weatherIcon?.visibility = View.GONE
            weatherMain?.text = "--°"
            weatherSub?.parts = listOf(getString(if (hasLocation()) R.string.dash_waiting_location else R.string.dash_allow_location_phone))
            weatherHours?.removeAllViews()
            updateSky()
            return
        }
        weatherIcon?.let { it.visibility = View.VISIBLE; it.setWeather(w.code, w.isDay) }
        val unit = dev.openboxauto.Temperature.unit(this)
        weatherMain?.text = unit.degrees(w.temperature)
        val parts = listOfNotNull(w.description, unit.range(w.min, w.max), w.place)
        weatherSub?.parts = parts
        // Vecchio (senza rete): prima di tutto di quando e', in ambra come nella schermata Meteo.
        weatherSubColor = weatherSubColor ?: weatherSub?.textColors
        if (Weather.stale()) weatherSub?.let {
            it.parts = listOf(getString(R.string.info_weather_updated, Weather.timeLabel(w.time))) + parts
            it.setTextColor(CarWeatherActivity.OLD)
        } else weatherSubColor?.let { weatherSub?.setTextColor(it) }
        updateSky()
        val row = weatherHours ?: return
        row.removeAllViews()
        // Stile "Ore grandi": prima colonna l'adesso.
        val now = if (weatherHourNow) listOf(Weather.Hour(getString(R.string.info_weather_now), w.temperature, w.code, -1, w.isDay)) else emptyList()
        (now + w.hours).forEach { h ->
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(small(SKY_TEXT).apply { text = h.label; textSize = weatherHourText * 0.8f; maxLines = 1; shade(this)
                    if (weatherHourNow) gravity = Gravity.CENTER })
                // Icona animata come quella grande, poi la temperatura (nello stile "Ore" sotto).
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    if (weatherHourNow) orientation = LinearLayout.VERTICAL
                    addView(WeatherIconView(context).calm().apply { setWeather(h.code, h.isDay) },
                        LinearLayout.LayoutParams(dp(weatherHourIcon), dp(weatherHourIcon)).apply { rightMargin = dp(3) })
                    addView(TextView(context).apply {
                        text = unit.degrees(h.temperature)
                        // Pioggia probabile: temperatura in azzurro.
                        setTextColor(if (h.rain >= 40) 0xFF8CC8FF.toInt() else Color.WHITE)
                        textSize = weatherHourText
                        if (weatherHourNow) gravity = Gravity.CENTER
                        maxLines = 1
                        shade(this)
                    })
                })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun refreshWeather() {
        // Scheda spenta: qui il meteo non lo guarda nessuno.
        if (weatherSub == null) return
        val loc = lastLocation ?: bestLastKnown() ?: run { showWeather(); return }
        dev.openboxauto.WeatherKeeper.request(this, loc)
    }

    /** Il dato disegnato: cambia quando ne arriva un altro e quando diventa vecchio. */
    private fun weatherKey() = Weather.cached()?.let { "${it.at}/${Weather.stale()}" }
    private var weatherShown: String? = null
    private var weatherSubColor: android.content.res.ColorStateList? = null
    private val weatherListener: () -> Unit = { showWeather() }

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
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) {
                runCatching { lm.requestLocationUpdates(provider, 1000L, 0f, locationListener, Looper.getMainLooper()) }
            }
        }
    }

    // ---- navigazione ----

    private fun openApp(component: String) {
        if (phone) {
            // Sul telefono: un'app normale, sullo schermo del telefono.
            val cn = android.content.ComponentName.unflattenFromString(component) ?: return
            runCatching {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { Diag.error("avvio di $component dal telefono", it) }
            return
        }
        val service = ServiceBridge.service ?: return
        val displayId = display?.displayId ?: return
        LauncherPrefs.addRecent(this, component)
        dev.openboxauto.AutoStartPrefs.recordLaunch(this, if (this is CarDashboardActivity2) 1 else 0, component)
        val target = CarMirrorActivity.forPane(component, if (this is CarDashboardActivity2) 1 else 0)
        Thread { runCatching { service.launch(displayId, target) } }.start()
    }

    /**
     * E' la schermata iniziale del riquadro: "Indietro" non deve chiuderla, altrimenti il
     * display resta vuoto e l'auto continua a mostrare l'ultima immagine, ferma (come la home
     * del telefono, Indietro qui non fa nulla). Se si vuole la griglia: "App".
     */
    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (phone) super.onBackPressed()
        else Diag.log("Indietro sui widget: resta sulla schermata iniziale")
    }

    /** "+" della scheda Preferiti: sull'auto la griglia gia' in modifica, sul telefono la scelta. */
    private fun editFavorites() {
        if (phone) {
            startActivity(Intent(this, dev.openboxauto.MainActivity::class.java)
                .putExtra(dev.openboxauto.MainActivity.EXTRA_CHOOSE_FAVORITES, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            return
        }
        val service = ServiceBridge.service ?: return
        val displayId = display?.displayId ?: return
        val comp = CarLauncherActivity.component(if (this is CarDashboardActivity2) 1 else 0)
        Thread {
            runCatching { service.start(displayId, listOf("-n", comp, "--ez", CarLauncherActivity.EXTRA_EDIT, "true")) }
                .onFailure { Diag.error("modifica preferiti", it) }
        }.start()
    }

    private fun openLauncher() {
        val service = ServiceBridge.service ?: return
        val displayId = display?.displayId ?: return
        val comp = if (this is CarDashboardActivity2) CarLauncherActivity.component(1)
        else CarLauncherActivity.component(0)
        Thread { runCatching { service.launch(displayId, comp) } }.start()
    }

    companion object {
        private const val CARD_H = 150
        /** Larghezza minima di una colonna scelta: piu' stretta, nello schermo diviso, cala. */
        private const val MIN_COL_DP = 120
        /** Altezza minima di una riga scelta (4 righe in un riquadro basso). */
        private const val MIN_ROW_DP = 64
        /** Larghezza naturale minima di una scheda ingrandita: non la si stringe di piu'. */
        private const val ZOOM_MIN_W_DP = 220
        /** Striscia dei puntini sotto le pagine. */
        private const val PAGE_STRIP_DP = 14
        /** Barra dei Preferiti: larghezza di quella verticale, altezza di quella orizzontale. */
        private const val FAV_BAR_W_DP = 96
        private const val FAV_BAR_H_DP = 96
        /** Posti al massimo nelle barre e nelle schede che si adattano (quanti ne stanno). */
        private const val FAV_MAX_SLOTS = 16
        private val WIDE_ON_PHONE = setOf("media", "status", "favorites", "calendar", "nav", "navinfo", "parking", "obd", "fuel", "stations", "radio", WidgetPrefs.SMART_HOME, WidgetPrefs.CALLS)
        /** Scorrimento orizzontale minimo per cambiare schermata (widget -> app). */
        const val SWIPE_DP = 90
        private const val BG = 0xFF0B0E12.toInt()
        private const val CARD = 0xFF1A1F27.toInt()
        private const val CARD_2 = 0xFF141820.toInt()
        private const val MUTED = 0xFF8C96A3.toInt()
        /** Testi secondari sul cielo della scheda Meteo: piu' chiari del grigio delle altre schede. */
        private const val SKY_TEXT = 0xFFD5DDE7.toInt()

        /** Un cruscotto per riquadro, nello stesso task del launcher di quel riquadro. */
        fun component(pane: Int): String =
            if (pane == 0) "dev.openboxauto/.car.CarDashboardActivity"
            else "dev.openboxauto/.car.CarDashboardActivity2"
    }
}

/** Widget del secondo riquadro: task e affinita' del secondo launcher. */
class CarDashboardActivity2 : CarDashboardActivity()

/**
 * Dashboard del telefono: le stesse schede dell'auto (e i widget Android), con un elenco
 * proprio scelto dal centro widget ("Widget del telefono"). Ha la sua icona sulla home.
 */
class PhoneDashboardActivity : CarDashboardActivity() {
    override val phone: Boolean get() = true

    /** Finche' la dashboard e' in primo piano lo schermo resta acceso e il telefono non si blocca. */
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
