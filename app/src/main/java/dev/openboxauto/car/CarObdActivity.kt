package dev.openboxauto.car

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.Units
import dev.openboxauto.obd.Obd
import dev.openboxauto.obd.ObdDashStyle
import dev.openboxauto.obd.ObdDiagView
import dev.openboxauto.obd.ObdPid
import dev.openboxauto.obd.ObdRecFile
import dev.openboxauto.obd.ObdUi
import dev.openboxauto.obd.ObdVehicle
import dev.openboxauto.obd.Replay
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Cruscotto OBD a tutto schermo sull'auto, aperto dal tocco sulla scheda OBD.
 *
 * Due pagine, scorrendo in orizzontale:
 * 1. il cruscotto ([ObdClusterView]) con lancette, spie e valori, nello stile scelto (nello
 *    stile K.I.T.T. i tasti finti si premono);
 * 2. tutti i valori, le anomalie del motore ([ObdDiagView]: codici, dati del guasto, controlli sulle
 *    emissioni, test interni; in marcia solo spia e codici) e le funzioni:
 *    rileggere i codici, cancellarli (solo ad auto ferma e motore spento o al minimo, con doppia
 *    conferma; li ricontrolla anche [Obd] prima di mandare il mode 04), scegliere lo stile.
 *
 * Dalla prima pagina, scorrendo verso destra o con Indietro si torna ai widget. Come il meteo a
 * tutto schermo c'e' una variante per riquadro ([CarObdActivity2]), nel task del suo cruscotto, e
 * una per la dashboard del telefono ([PhoneObdActivity]), che funziona anche senza Android Auto.
 */
open class CarObdActivity : Activity() {

    protected lateinit var root: FrameLayout
    protected lateinit var cluster: ObdClusterView
    protected lateinit var details: FrameLayout
    private lateinit var dots: LinearLayout
    private var page = 0
    private val tag = "cruscotto@${System.identityHashCode(this)}"
    private val update: () -> Unit = { refresh() }

    private val pane: Int get() = if (this is CarObdActivity2) 1 else 0
    /** Aperto dalla dashboard del telefono: niente auto dietro, si chiude e basta. */
    private val phone: Boolean get() = this is PhoneObdActivity
    /** Cosa fanno i tasti dello stile K.I.T.T. */
    private val kitt by lazy { KittPanel(this, pane, phone) }
    private val density get() = resources.displayMetrics.density
    /** Scala dei testi della seconda pagina, dall'altezza (1 = 400 dp). */
    private var scale = 1f
    private fun px(v: Float) = (v * density * scale).roundToInt()

    private val swipe by lazy {
        PaneSwipe(CarDashboardActivity.SWIPE_DP * density,
            onLeft = { if (page == 0) showPage(1) },
            onRight = { if (page == 1) showPage(0) else close("scorrimento") })
    }
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        cluster = ObdClusterView(this).also { it.kitt = kitt }
        details = FrameLayout(this).apply { setBackgroundColor(0xFF0B0E12.toInt()) }
        dots = LinearLayout(this).apply { gravity = Gravity.CENTER }
        root.addView(cluster, FrameLayout.LayoutParams(-1, -1))
        root.addView(details, FrameLayout.LayoutParams(-1, -1))
        root.addView(dots, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(if (phone) dev.openboxauto.PhoneUi.betweenBars(root) else root)
        if (!phone) CarTheme.applyNight(root) // tema notte del cruscotto, anche qui
        // Sul telefono, come la dashboard: schermo sempre acceso mentre e' aperto.
        if (phone) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob ->
            if (r - l != or_ - ol || b - t != ob - ot) root.post { layoutPages() }
        }
        Diag.log(if (phone) "Cruscotto OBD sul telefono" else "Cruscotto OBD sul display ${CarPaneState.displayIdOf(this)} (riquadro $pane)")
    }

    override fun onResume() {
        super.onResume()
        cluster.style = ObdDashStyle.get(this)
        syncKitt()
        Obd.addListener(update)
        Obd.acquire(tag, all = true, fast = true)
        if (Obd.state.status == Obd.Status.CONNECTED) Obd.requestDtcs()
        cluster.selfTest()
        root.post { layoutPages() }
    }

    /** Le luci dei tasti si aggiornano solo con lo stile K.I.T.T. in vista. */
    private fun syncKitt() = if (cluster.style == "eighties") kitt.start() else kitt.stop()

    override fun onPause() {
        kitt.stop()
        Obd.removeListener(update)
        Obd.release(tag)
        super.onPause()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        swipe.onTouch(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.x; downY = ev.y; downAt = SystemClock.uptimeMillis() }
            MotionEvent.ACTION_UP -> if (page == 0) {
                // Tocco breve e fermo sul cruscotto: i tasti finti dello stile K.I.T.T. Lo stile non
                // cambia piu' al tocco (si cambiava per sbaglio): si sceglie dalla seconda pagina.
                val slop = ViewConfiguration.get(this).scaledTouchSlop * 2
                if (hypot(ev.x - downX, ev.y - downY) <= slop && SystemClock.uptimeMillis() - downAt < 800) {
                    cluster.tap(ev.x - cluster.left, ev.y - cluster.top)
                }
            }
        }
        return if (page == 0) true else super.dispatchTouchEvent(ev)
    }

    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() {
        if (page == 1) showPage(0) else close("Indietro")
    }

    /** Torna ai widget del riquadro (vedi CarWeatherActivity.close). */
    private fun close(why: String) {
        Diag.log("Cruscotto OBD: chiudo ($why)")
        if (isTaskRoot && !phone) {
            val service = ServiceBridge.service
            val displayId = CarPaneState.displayIdOf(this)
            if (service != null && displayId >= 0) {
                val comp = CarDashboardActivity.component(pane)
                Thread { runCatching { service.launch(displayId, comp) }.onFailure { Diag.error("ritorno ai widget", it) } }.start()
            }
        }
        finish()
    }

    // ---- pagine ----

    private fun layoutPages() {
        val h = root.height / density
        if (h <= 0) return
        scale = (h / 400f).coerceIn(0.8f, 1.6f)
        detailsKey = ""
        details.translationX = if (page == 1) 0f else root.width.toFloat()
        cluster.translationX = if (page == 1) -root.width.toFloat() else 0f
        refresh()
    }

    protected fun showPage(p: Int) {
        if (p == page) return
        page = p
        Diag.log("Cruscotto OBD: pagina ${p + 1}")
        val w = root.width.toFloat()
        cluster.animate().translationX(if (p == 1) -w else 0f).setDuration(220).start()
        details.animate().translationX(if (p == 1) 0f else w).setDuration(220).start()
        drawDots()
        // Ogni volta che si apre: la diagnosi si legge solo qui, non col cruscotto.
        if (p == 1 && replayed() == null && !diag.moving && !Obd.state.diagReading) Obd.requestDiagnosis()
    }

    private fun drawDots() {
        dots.removeAllViews()
        if (mirrored) return
        dots.setPadding(0, 0, 0, px(8f))
        for (k in 0..1) {
            dots.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (k == page) Color.WHITE else 0x66FFFFFF)
                }
            }, LinearLayout.LayoutParams(px(7f), px(7f)).apply { marginStart = px(4f); marginEnd = px(4f) })
        }
    }

    /** Una registrazione che si rivede al posto dei dati dal vivo (solo sul telefono, [PhoneObdActivity]). */
    protected open fun replayed(): Obd.State? = null
    /** Il cruscotto allo specchio: niente seconda pagina. */
    protected open val mirrored: Boolean get() = false
    /** Funzioni in piu' in fondo alla seconda pagina. */
    protected open fun moreFunctions(): List<Pair<String, () -> Unit>> = emptyList()

    protected fun refresh() {
        val replay = replayed()
        val s = replay ?: Obd.state
        val msg = when (s.status) {
            Obd.Status.CONNECTED -> null
            Obd.Status.NOT_SET -> getString(R.string.obd_hint_choose_phone)
            Obd.Status.NO_PERMISSION -> getString(R.string.obd_hint_permission)
            else -> ObdUi.status(s).first
        }
        cluster.update(s, msg)
        if (replay == null) diag.track(s, visible = page == 1)
        fillDetails(s)
        drawDots()
    }

    // ---- seconda pagina ----

    /** Cosa c'e' nella seconda pagina: si ricostruisce solo se cambia, se no si aggiornano i valori. */
    private var detailsKey = ""
    private val valueViews = mutableMapOf<ObdPid, TextView>()
    private val diag by lazy { ObdDiagView(this, onHistory) }
    /** Lo storico dei guasti e' una pagina del telefono: sull'auto sotto i codici c'e' il riassunto. */
    protected open val onHistory: (() -> Unit)? = null
    /** Colonne che scorrono: rifatta la pagina, restano dov'erano. */
    private val scrolls = mutableListOf<ScrollView>()

    private fun fillDetails(s: Obd.State) {
        val key = listOf(diag.key(s), s.supported, s.clear,
            ObdDashStyle.get(this), root.width, root.height).joinToString("|")
        if (key == detailsKey) {
            for ((p, tv) in valueViews) tv.text = "${ObdUi.valueText(s, p)} ${p.unit}"
            return
        }
        detailsKey = key
        valueViews.clear()
        val kept = scrolls.map { it.scrollY }
        scrolls.clear()
        details.removeAllViews()
        val wide = root.width > root.height * 1.25f
        val left = column()
        val right = column()
        fillValues(left, s)
        fillFaults(right, s)
        if (wide) {
            val row = LinearLayout(this).apply { setPadding(px(10f), px(6f), px(10f), px(22f)) }
            row.addView(ScrollView(this).apply { addView(left); scrolls += this }, LinearLayout.LayoutParams(0, -1, 1f))
            row.addView(ScrollView(this).apply { addView(right); scrolls += this }, LinearLayout.LayoutParams(0, -1, 1.3f))
            details.addView(row, FrameLayout.LayoutParams(-1, -1))
        } else {
            val both = column().apply { addView(left); addView(right) }
            details.addView(ScrollView(this).apply {
                setPadding(px(6f), px(6f), px(6f), px(22f))
                addView(both)
                scrolls += this
            }, FrameLayout.LayoutParams(-1, -1))
        }
        if (kept.size == scrolls.size) scrolls.forEachIndexed { i, v -> if (kept[i] > 0) v.post { v.scrollTo(0, kept[i]) } }
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(px(12f), px(6f), px(12f), px(6f))
    }

    private fun label(t: String, color: Int = Color.WHITE, size: Float = 16f, bold: Boolean = false) = TextView(this).apply {
        text = t
        setTextColor(color)
        textSize = size * scale
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun heading(box: LinearLayout, t: String) = box.addView(label(t.uppercase(), ObdUi.ACCENT, 12f, true).apply {
        letterSpacing = 0.1f
        setPadding(0, px(12f), 0, px(4f))
    })

    private fun fillValues(box: LinearLayout, s: Obd.State) {
        val (statusText, statusColor) = ObdUi.status(s)
        box.addView(label("●  $statusText", statusColor, 16f).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        ObdVehicle.describe(this).takeIf { it.isNotEmpty() }?.let { box.addView(label(getString(R.string.obd_vehicle, it), ObdUi.OFF, 13f)) }
        heading(box, getString(R.string.obd_details_values))
        val sup = s.supported
        if (sup == null) {
            box.addView(label(getString(R.string.obd_values_wait), ObdUi.OFF, 15f))
            return
        }
        for (p in ObdPid.entries.filter { it.pid in sup }) {
            val v = label("${ObdUi.valueText(s, p)} ${p.unit}", Color.WHITE, 18f).apply { gravity = Gravity.END }
            valueViews[p] = v
            box.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(3f), 0, px(3f))
                addView(label(p.label, ObdUi.OFF, 15f), LinearLayout.LayoutParams(0, -2, 1f))
                addView(v)
            })
        }
        if (dev.openboxauto.obd.Psa.PIDS.any { it.pid in sup }) box.addView(label(getString(R.string.psa_note), ObdUi.OFF, 12f))
        if (dev.openboxauto.obd.Ev.PIDS.any { it.pid in sup }) box.addView(label(getString(R.string.ev_note), ObdUi.OFF, 12f))
    }

    private fun fillFaults(box: LinearLayout, s: Obd.State) {
        if (replayed() != null) return // e' un viaggio finito: niente da rileggere ne' da cancellare
        val connected = s.status == Obd.Status.CONNECTED
        diag.scale = scale
        diag.fill(box, getString(R.string.obd_dash_faults), s) { detailsKey = ""; refresh() }

        heading(box, getString(R.string.obd_dash_functions))
        if (connected) box.addView(button(getString(R.string.obd_dtc_reread), 0xFF2A3340.toInt()) {
            Diag.log("Cruscotto OBD: rilettura dei codici")
            diag.reread()
        })
        if (connected && !diag.moving && (!s.dtcs.isNullOrEmpty() || s.mil == true)) {
            box.addView(button(getString(R.string.obd_dtc_clear), 0xFF5A2621.toInt()) { askClear() })
            box.addView(label(getString(R.string.obd_dtc_clear_hint), ObdUi.OFF, 12f).apply { setPadding(0, px(2f), 0, px(4f)) })
        }
        clearText(s)?.let { (t, color) -> box.addView(label(t, color, 15f).apply { setPadding(0, px(4f), 0, px(4f)) }) }
        box.addView(button(getString(R.string.obd_dash_style_row, ObdDashStyle.style(this).label), 0xFF2A3340.toInt()) {
            ObdUi.chooseDashStyle(this) { st ->
                cluster.style = st.id
                syncKitt()
                detailsKey = ""
                refresh()
            }
        })
        for ((t, go) in moreFunctions()) box.addView(button(t, 0xFF2A3340.toInt()) { go() })
        box.addView(button(getString(R.string.obd_dash_back), 0xFF2A3340.toInt()) { close("pulsante") })
    }

    private fun clearText(s: Obd.State): Pair<String, Int>? = when (s.clear) {
        Obd.Clear.NONE -> null
        Obd.Clear.RUNNING -> getString(R.string.obd_dtc_clearing) to ObdUi.WAIT
        Obd.Clear.DONE -> getString(R.string.obd_dtc_cleared) to ObdUi.OK
        Obd.Clear.REFUSED -> getString(R.string.obd_dtc_clear_refused) to ObdUi.BAD
        Obd.Clear.FAILED -> getString(R.string.obd_dtc_clear_failed) to ObdUi.BAD
    }

    private fun button(t: String, bg: Int, onClick: () -> Unit) = TextView(this).apply {
        text = t
        setTextColor(Color.WHITE)
        textSize = 16f * scale
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(14f), px(10f), px(14f), px(10f))
        background = GradientDrawable().apply { setColor(bg); cornerRadius = px(10f).toFloat() }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6f) }
    }

    /**
     * Cancellazione dei codici: prima il controllo su velocita' e giri, poi la spiegazione delle
     * conseguenze, poi la conferma con i codici. [Obd] rifa' il controllo sui valori del momento.
     */
    private fun askClear() {
        val s = Obd.state
        val speed = s.values[ObdPid.SPEED.pid]
        val rpm = s.values[ObdPid.RPM.pid]
        if (speed == null || speed > 0.0 || (rpm != null && rpm > 1100.0)) {
            Diag.log("Cruscotto OBD: cancellazione non permessa (velocita' ${speed?.toInt() ?: "?"}, giri ${rpm?.toInt() ?: "?"})")
            android.widget.Toast.makeText(this, R.string.obd_dtc_clear_need_stop, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.obd_dtc_clear_title)
            .setMessage(R.string.obd_dtc_clear_msg)
            .setNegativeButton(R.string.obd_cancel, null)
            .setPositiveButton(R.string.obd_continue) { _, _ ->
                val list = s.dtcs?.joinToString(", ")?.ifEmpty { null } ?: "—"
                AlertDialog.Builder(this)
                    .setTitle(R.string.obd_dtc_clear_confirm_title)
                    .setMessage(getString(R.string.obd_dtc_clear_confirm_msg, list))
                    .setNegativeButton(R.string.obd_cancel, null)
                    .setPositiveButton(R.string.obd_dtc_clear_go) { _, _ ->
                        Diag.log("Cruscotto OBD: cancellazione dei codici confermata")
                        Obd.requestClear()
                    }
                    .show()
            }
            .show()
    }

    companion object {
        /** Un cruscotto OBD per riquadro, nello stesso task del cruscotto dei widget di quel riquadro. */
        fun component(pane: Int): String =
            if (pane == 0) "dev.openboxauto/.car.CarObdActivity"
            else "dev.openboxauto/.car.CarObdActivity2"
    }
}

/** Cruscotto OBD del secondo riquadro: task e affinita' del secondo cruscotto. */
class CarObdActivity2 : CarObdActivity()

/**
 * Cruscotto OBD aperto dalla dashboard del telefono, nel suo task: si vede anche con il telefono
 * non collegato ad Android Auto; Indietro torna alla dashboard.
 */
class PhoneObdActivity : CarObdActivity() {
    override val onHistory = { dev.openboxauto.FaultHistoryActivity.open(this) }

    // ---- riflesso sul parabrezza: il cruscotto allo specchio, il telefono sdraiato sotto il vetro ----

    private var hud = false
    override val mirrored: Boolean get() = hud
    override fun moreFunctions() = listOf<Pair<String, () -> Unit>>(getString(R.string.hud_title) to { setHud(true) })

    @Suppress("DEPRECATION")
    private fun setHud(on: Boolean) {
        if (hud == on) return
        hud = on
        if (on) android.widget.Toast.makeText(this, R.string.hud_hint, android.widget.Toast.LENGTH_LONG).show()
        showPage(0)
        window.attributes = window.attributes.apply { screenBrightness = if (on) 1f else -1f }
        root.systemUiVisibility = if (on) View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
        cluster.scaleX = if (on) -1f else 1f
        refresh()
    }

    // ---- riproduzione di una registrazione ([Replay]) ----

    private var player: LinearLayout? = null
    private var mine: ObdRecFile.Recording? = null
    private var seek: SeekBar? = null
    private var time: TextView? = null
    private var play: TextView? = null
    /** Il dito e' partito dalla barra della riproduzione: non e' uno scorrimento fra le pagine. */
    private var onPlayer = false
    private val frame = object : Runnable {
        override fun run() {
            refresh()
            if (Replay.rec != null) root.postDelayed(this, if (Replay.playing) 40 else 250)
        }
    }

    override fun replayed(): Obd.State? = Replay.state()?.also {
        val r = Replay.rec ?: return@also
        seek?.progress = (Replay.t / 100).toInt()
        time?.text = "${Units.clock(Replay.t)} / ${Units.clock(r.durationMs)}"
        play?.showPlaying(Replay.playing)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.navigationBarColor = Color.BLACK // se no, col telefono sdraiato, una striscia bianca accanto al quadro
        Replay.rec?.let(::addPlayer)
        if (savedInstanceState?.getBoolean(EXTRA_HUD) ?: intent.getBooleanExtra(EXTRA_HUD, false)) root.post { setHud(true) }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putBoolean(EXTRA_HUD, hud) }

    private fun addPlayer(r: ObdRecFile.Recording) {
        val d = resources.displayMetrics.density
        val h = (48 * d).toInt()
        val pad = (10 * d).toInt()
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(0xFF161B22.toInt()); setPadding(pad, 0, pad, 0) }
        fun text(t: String, onClick: (() -> Unit)? = null) = TextView(this).apply {
            text = t
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minimumHeight = h
            setPadding(pad, 0, pad, 0)
            onClick?.let { f -> minimumWidth = h; setOnClickListener { f() } }
            bar.addView(this)
        }
        play = text("") {
            if (!Replay.playing && Replay.t >= r.durationMs) Replay.t = 0
            Replay.playing = !Replay.playing
            root.removeCallbacks(frame)
            frame.run()
        }
        seek = SeekBar(this).apply {
            max = (r.durationMs / 100).toInt()
            contentDescription = getString(R.string.rec_play)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, v: Int, hand: Boolean) { if (hand) Replay.t = v * 100L }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
            bar.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
        }
        time = text("")
        lateinit var speed: TextView
        speed = text("${Replay.speed}×") {
            Replay.speed = when (Replay.speed) { 1 -> 2; 2 -> 5; 5 -> 20; else -> 1 }
            speed.text = "${Replay.speed}×"
        }
        text("✕") { finish() }.contentDescription = getString(R.string.rec_close)
        for (v in listOf(cluster, details)) v.layoutParams = FrameLayout.LayoutParams(-1, -1).apply { topMargin = h }
        root.addView(bar, FrameLayout.LayoutParams(-1, h, Gravity.TOP))
        player = bar
        mine = r
    }

    override fun onResume() {
        super.onResume()
        if (Replay.rec != null) root.post(frame)
    }

    override fun onPause() {
        root.removeCallbacks(frame)
        if (Replay.rec != null) Replay.playing = false
        if (isFinishing) Replay.stop()
        super.onPause()
    }

    /** Chiusa mentre era gia' in pausa (tolta dalle app recenti): se no il cruscotto dopo riparte da quel viaggio. */
    override fun onDestroy() {
        if (isFinishing && player != null && Replay.rec === mine) Replay.stop()
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (hud) {
            if (ev.actionMasked == MotionEvent.ACTION_UP) setHud(false)
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) onPlayer = player?.let { ev.y < it.bottom } == true
        return if (onPlayer) window.superDispatchTouchEvent(ev) else super.dispatchTouchEvent(ev)
    }

    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (hud) setHud(false) else super.onBackPressed()
    }

    companion object { const val EXTRA_HUD = "hud" }
}

/** Triangolo o due barre, disegnati: dei caratteri qualche telefono fa faccine colorate. */
private fun TextView.showPlaying(on: Boolean) {
    if (tag == on) return
    tag = on
    setCompoundDrawablesWithIntrinsicBounds(if (on) R.drawable.ic_radio_pause else R.drawable.ic_radio_play, 0, 0, 0)
    contentDescription = context.getString(if (on) R.string.rec_pause else R.string.rec_play)
}
