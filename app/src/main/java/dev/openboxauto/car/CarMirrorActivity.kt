package dev.openboxauto.car

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.mirror.AirPlayLink
import dev.openboxauto.mirror.MirrorNet
import dev.openboxauto.mirror.MirrorPeers
import dev.openboxauto.mirror.MirrorReceiver
import dev.openboxauto.mirror.MirrorSize
import dev.openboxauto.mirror.MirrorStage
import dev.openboxauto.mirror.MirrorStage.Source
import dev.openboxauto.mirror.TubeReceiver

/**
 * Lo schermo di un altro telefono in un riquadro dell'auto: si guarda soltanto. Un Android lo manda con OpenBoxAuto
 * ([dev.openboxauto.mirror.MirrorSendActivity]), un iPhone con AirPlay ([AirPlayLink]) e senza installare niente. Riceve
 * anche «Trasmetti» dell'app YouTube ([TubeReceiver]), l'unico che si tocca: ha i tasti del lettore. Riceve
 * solo mentre e' aperta: uscendo si chiude, e tornando il telefono Android si ricollega da solo.
 *
 * Con «Mostra video in movimento» spento e l'auto in moto la copre [SurfaceRenderer], come le app video ([showsOn]).
 */
open class CarMirrorActivity : Activity(), MirrorReceiver.Ui, AirPlayLink.Ui, TubeReceiver.Ui {

    private lateinit var root: FrameLayout
    private lateinit var video: SurfaceView
    private lateinit var info: LinearLayout
    private lateinit var tubeBox: FrameLayout
    private var receiver: MirrorReceiver? = null
    private var airPlay: AirPlayLink? = null
    private var tube: TubeReceiver? = null
    private var tubeCode: String? = null
    private val stage = MirrorStage()
    private val sizes = HashMap<Source, Pair<Int, Int>>()
    private val names = HashMap<Source, String>()
    private var port = 0
    private var surface: Surface? = null
    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val swipe by lazy {
        PaneSwipe((CarDashboardActivity.SWIPE_DP * density), onLeft = { close("scorrimento") }, onRight = { close("scorrimento") })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        video = SurfaceView(this).apply {
            visibility = View.INVISIBLE
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) = Unit
                override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) { surface = h.surface; route() }
                override fun surfaceDestroyed(h: SurfaceHolder) { surface = null; route() }
            })
        }
        info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }
        tubeBox = FrameLayout(this).apply { visibility = View.GONE }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(video, FrameLayout.LayoutParams(1, 1, Gravity.CENTER))
            addView(tubeBox, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(info, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or_, ob -> if (r - l != or_ - ol || b - t != ob - ot) post { fit() } }
        }
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        write(getString(R.string.mirror_car_title), null)
        // Una sola alla volta: aperta nell'altro riquadro, si sposta di qui.
        synchronized(shown) { shown.keys.filter { it !== this } }.forEach { it.stopReceiving(); it.close("aperta nell'altro riquadro") }
        stage.clear()
        sizes.clear()
        receiver = MirrorReceiver(applicationContext, this).also { it.start() }
        airPlay = AirPlayLink(applicationContext, MirrorPeers.get(this).me.name, this).also { it.start() }
        tubeCode = null
        tube = TubeReceiver(this, MirrorPeers.get(this).me.name, tubeBox, this).also { it.start() }
        showing(true)
    }

    override fun onStop() {
        stopReceiving()
        video.visibility = View.INVISIBLE
        super.onStop()
    }

    private fun stopReceiving() {
        showing(false)
        receiver?.close()
        receiver = null
        airPlay?.close()
        airPlay = null
        tube?.close()
        tube = null
        tubeBox.visibility = View.GONE
    }

    private fun showing(on: Boolean) {
        val id = CarPaneState.displayIdOf(this)
        synchronized(shown) { if (on) shown[this] = id else shown.remove(this) }
    }

    /** La superficie va a chi si vede; prima la lascia l'altro, perche' in due non la possono usare. */
    private fun route() {
        val s = surface
        if (stage.active == Source.AIRPLAY) {
            receiver?.setSurface(null)
            airPlay?.setSurface(s)
        } else {
            airPlay?.setSurface(null)
            receiver?.setSurface(if (stage.active == Source.TUBE) null else s)
        }
        tube?.hide(stage.active != Source.TUBE)
    }

    // ---- MirrorReceiver.Ui: un Android ----

    override fun waiting(port: Int) {
        this.port = port
        ended(Source.PHONE)
    }

    override fun code(code: String, name: String) = askCode(code.chunked(3).joinToString(" "), name)

    override fun wrongCode() {
        if (stage.active == null) write(getString(R.string.mirror_err_code), getString(R.string.mirror_car_code_again))
    }

    override fun showing(name: String) = started(Source.PHONE, name)

    override fun size(width: Int, height: Int) = sized(Source.PHONE, width, height)

    // ---- AirPlayLink.Ui: un iPhone ----

    override fun airReady() { if (stage.active == null && port > 0) steps() }

    override fun airCode(code: String) {
        if (code.isNotEmpty()) askCode(code, "iPhone")
        else if (stage.active == null) write(getString(R.string.mirror_err_code), getString(R.string.mirror_car_code_blocked))
    }

    override fun airShowing(name: String) = started(Source.AIRPLAY, name)

    override fun airSize(width: Int, height: Int) = sized(Source.AIRPLAY, width, height)

    override fun airFinished() = ended(Source.AIRPLAY)

    // ---- TubeReceiver.Ui: l'app YouTube ----

    override fun tubeShowing() { if (stage.active != Source.TUBE) started(Source.TUBE, "YouTube") }

    override fun tubeFinished() = ended(Source.TUBE)

    /** Il codice da scrivere in YouTube, per chi non trova l'auto con «Trasmetti». */
    private fun askTubeCode(button: TextView) {
        button.isEnabled = false
        button.text = "…"
        tube?.code { c ->
            tubeCode = c
            if (stage.active == null) { if (c == null) button.text = getString(R.string.tube_code_failed) else steps() }
            // Vale pochi minuti: poi se ne chiede un altro.
            if (c != null) root.postDelayed({ if (tubeCode == c) { tubeCode = null; if (stage.active == null && tube != null) steps() } }, 300_000)
        }
    }

    // ---- cosa si vede ----

    private fun started(who: Source, name: String) {
        stage.started(who)
        sizes.remove(who)
        names[who] = name
        show()
    }

    private fun sized(who: Source, width: Int, height: Int) {
        sizes[who] = width to height
        if (stage.active == who) show()
    }

    private fun ended(who: Source) {
        stage.ended(who)
        sizes.remove(who)
        show()
    }

    private fun show() {
        route()
        val who = stage.active
        tubeBox.visibility = if (who == Source.TUBE) View.VISIBLE else View.GONE
        when {
            who == null -> { video.visibility = View.INVISIBLE; steps() }
            who == Source.TUBE -> { video.visibility = View.INVISIBLE; info.visibility = View.GONE }
            sizes[who] == null -> { video.visibility = View.INVISIBLE; write(getString(R.string.mirror_car_loading, names[who]), null) }
            else -> { info.visibility = View.GONE; video.visibility = View.VISIBLE; fit() }
        }
    }

    private fun steps() {
        val where = MirrorNet.addresses().joinToString("  ·  ") { if (port == MirrorNet.PORT) it else "$it:$port" }
        write(getString(R.string.mirror_car_title),
            getString(R.string.mirror_car_steps, MirrorPeers.get(this).me.name),
            if (where.isEmpty()) getString(R.string.mirror_car_no_net) else getString(R.string.mirror_car_address, where))
        val code = tubeCode
        if (code != null) line(getString(R.string.tube_code, code), 16f, 0xFF7DF0C8.toInt())
        else info.addView(TextView(this).apply {
            text = getString(R.string.tube_code_button)
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(20), dp(6), dp(20), dp(6))
            background = GradientDrawable().apply { setColor(0xFF262E39.toInt()); cornerRadius = dp(22).toFloat() }
            setOnClickListener { askTubeCode(this) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    /** Chi guarda gia' uno schermo non lo perde perche' un altro telefono chiede il codice. */
    private fun askCode(code: String, name: String) {
        if (stage.active != null) return
        info.visibility = View.VISIBLE
        info.removeAllViews()
        line(getString(R.string.mirror_car_code, name), 18f, Color.WHITE)
        info.addView(TextView(this).apply {
            text = code
            textSize = 52f
            letterSpacing = 0.08f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFF7DF0C8.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(6), dp(24), dp(6))
            background = GradientDrawable().apply { setColor(0xFF161B22.toInt()); cornerRadius = dp(20).toFloat() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12); bottomMargin = dp(12) })
        line(getString(R.string.mirror_car_code_warning), 14f, MUTED)
    }

    /** L'altro schermo intero, al centro, senza deformarlo. */
    private fun fit() {
        val (width, height) = sizes[stage.active ?: return] ?: return
        if (root.width == 0) return
        val (w, h) = MirrorSize.inside(width, height, root.width, root.height)
        if (video.layoutParams.width == w && video.layoutParams.height == h) return
        video.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
    }

    private fun write(title: String, text: String?, note: String? = null) {
        info.visibility = View.VISIBLE
        info.removeAllViews()
        line(title, 22f, Color.WHITE, bold = true)
        text?.let { line(it, 16f, 0xFFC8D0DA.toInt()) }
        note?.let { line(it, 14f, MUTED) }
    }

    private fun line(s: String, size: Float, color: Int, bold: Boolean = false) = info.addView(TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(0f, 1.2f)
        setPadding(0, dp(5), 0, dp(5))
    })

    // ---- uscita, come le altre schermate a tutto riquadro ----

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // Sul video di YouTube si toccano i tasti e si trascina la barra: si esce col tasto Indietro.
        if (stage.active != Source.TUBE) swipe.onTouch(ev)
        super.dispatchTouchEvent(ev)
        return true
    }

    @Deprecated("Activity.onBackPressed")
    override fun onBackPressed() = close("Indietro")

    private fun close(why: String) {
        Diag.log("Altro schermo: chiudo ($why)")
        if (isTaskRoot) {
            val service = ServiceBridge.service
            val displayId = CarPaneState.displayIdOf(this)
            if (service != null && displayId > 0) {
                val comp = CarDashboardActivity.component(if (this is CarMirrorActivity2) 1 else 0)
                Thread { runCatching { service.launch(displayId, comp) }.onFailure { Diag.error("ritorno ai widget", it) } }.start()
            }
        }
        finish()
    }

    companion object {
        private const val MUTED = 0xFF8C96A3.toInt()
        private val shown = HashMap<CarMirrorActivity, Int>()

        /** L'altro schermo e' visibile su questo display? */
        fun showsOn(displayId: Int): Boolean = synchronized(shown) { displayId in shown.values }

        /** Come sta nei preferiti e fra le app recenti, qualunque sia il riquadro. */
        const val COMPONENT = "dev.openboxauto/dev.openboxauto.car.CarMirrorActivity"

        /** [component] per il riquadro [pane]: le schermate nostre fra le app (questa e la radio) ne hanno una per riquadro. */
        fun forPane(component: String, pane: Int): String = if (pane == 1 && (component == COMPONENT || component == CarRadioActivity.COMPONENT)) component + "2" else component
    }
}

/** Nel secondo riquadro: task e affinita' del secondo cruscotto. */
class CarMirrorActivity2 : CarMirrorActivity()
