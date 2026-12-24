package dev.openboxauto.car

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.ServiceBridge
import dev.openboxauto.mirror.MirrorNet
import dev.openboxauto.mirror.MirrorPeers
import dev.openboxauto.mirror.MirrorReceiver
import dev.openboxauto.mirror.MirrorSize

/**
 * Lo schermo di un altro telefono Android in un riquadro dell'auto: si guarda soltanto. Di la' serve OpenBoxAuto
 * ([dev.openboxauto.mirror.MirrorSendActivity]) e la stessa rete. Riceve solo mentre e' aperta: uscendo si chiude, e
 * tornando il telefono si ricollega da solo.
 *
 * Con «Mostra video in movimento» spento e l'auto in moto la copre [SurfaceRenderer], come le app video ([showsOn]).
 */
open class CarMirrorActivity : Activity(), MirrorReceiver.Ui {

    private lateinit var root: FrameLayout
    private lateinit var video: SurfaceView
    private lateinit var info: LinearLayout
    private var receiver: MirrorReceiver? = null
    private var width = 0
    private var height = 0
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
                override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, hh: Int) { receiver?.setSurface(h.surface) }
                override fun surfaceDestroyed(h: SurfaceHolder) { receiver?.setSurface(null) }
            })
        }
        info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
        }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(video, FrameLayout.LayoutParams(1, 1, Gravity.CENTER))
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
        receiver = MirrorReceiver(applicationContext, this).also { it.start() }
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
    }

    private fun showing(on: Boolean) {
        val id = CarPaneState.displayIdOf(this)
        synchronized(shown) { if (on) shown[this] = id else shown.remove(this) }
    }

    // ---- MirrorReceiver.Ui ----

    override fun waiting(port: Int) {
        video.visibility = View.INVISIBLE
        info.visibility = View.VISIBLE
        val where = MirrorNet.addresses().joinToString("  ·  ") { if (port == MirrorNet.PORT) it else "$it:$port" }
        write(getString(R.string.mirror_car_title),
            getString(R.string.mirror_car_steps, MirrorPeers.get(this).me.name),
            if (where.isEmpty()) getString(R.string.mirror_car_no_net) else getString(R.string.mirror_car_address, where))
    }

    override fun code(code: String, name: String) {
        video.visibility = View.INVISIBLE
        info.visibility = View.VISIBLE
        info.removeAllViews()
        line(getString(R.string.mirror_car_code, name), 18f, Color.WHITE)
        info.addView(TextView(this).apply {
            text = code.chunked(3).joinToString(" ")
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

    override fun wrongCode() = write(getString(R.string.mirror_err_code), getString(R.string.mirror_car_code_again))

    override fun showing(name: String) = write(getString(R.string.mirror_car_loading, name), null)

    override fun size(width: Int, height: Int) {
        this.width = width
        this.height = height
        info.visibility = View.GONE
        video.visibility = View.VISIBLE
        fit()
    }

    /** L'altro schermo intero, al centro, senza deformarlo. */
    private fun fit() {
        if (width == 0 || root.width == 0) return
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
        swipe.onTouch(ev)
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

        /** [component] per il riquadro [pane]: questa schermata ne ha una per riquadro, le altre app no. */
        fun forPane(component: String, pane: Int): String = if (component == COMPONENT && pane == 1) COMPONENT + "2" else component
    }
}

/** Nel secondo riquadro: task e affinita' del secondo cruscotto. */
class CarMirrorActivity2 : CarMirrorActivity()
