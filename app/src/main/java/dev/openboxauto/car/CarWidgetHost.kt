package dev.openboxauto.car

import android.app.Activity
import android.app.ActivityOptions
import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.SizeF
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.FrameLayout
import dev.openboxauto.Diag
import dev.openboxauto.ShizukuBridge
import dev.openboxauto.WidgetPrefs
import rikka.shizuku.ShizukuBinderWrapper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Widget veri di Android sullo schermo dell'auto (come il "Desktop Widget Center" di Ottocast).
 *
 * Un solo AppWidgetHost per tutta l'app, con id fisso: gli id dei widget li alloca il centro
 * widget sul telefono (WidgetCenterActivity), li mostrano i cruscotti dei due riquadri.
 * L'host ascolta gli aggiornamenti finche' almeno un cruscotto e' avviato (conteggio).
 * Limite di AppWidgetHost: un id ha una sola vista "viva"; se lo stesso widget e' in tutti e due
 * i riquadri si aggiorna solo l'ultimo costruito.
 *
 * Tocchi. I widget aprono le app con una PendingIntent. Sui display virtuali creati dalla shell
 * Android 11 non mette le attivita' di altre app se chi le avvia non ha INTERNAL_SYSTEM_WINDOW
 * (ActivityStackSupervisor.isCallerAllowedToLaunchOnDisplay): inviata da noi, la PendingIntent
 * aprirebbe l'app sul telefono. Quindi il clic si intercetta (il contesto dei widget e'
 * [ClickContext], che riceve lo startIntentSender di RemoteViews) e, se apre un'attivita',
 * la PendingIntent si invia tramite Shizuku come shell, con setLaunchDisplayId sul display del
 * riquadro. Android puo' pero' bloccarla come "avvio dallo sfondo" (l'app del widget non e' in
 * primo piano e la shell non ha finestre): se entro poco il cruscotto non va in pausa, si apre
 * l'app del widget dalla sua schermata principale sullo stesso display, con il servizio.
 * Trasmissioni e servizi (play/pausa, aggiorna...) partono normalmente da noi.
 */
object CarWidgetHost {

    const val HOST_ID = 0x0B0A

    private const val FALLBACK_DELAY_MS = 800L

    private var host: AppWidgetHost? = null
    private var listening = 0
    private val handler = Handler(Looper.getMainLooper())

    fun host(context: Context): AppWidgetHost =
        host ?: AppWidgetHost(context.applicationContext, HOST_ID).also { host = it }

    fun manager(context: Context): AppWidgetManager =
        AppWidgetManager.getInstance(context.applicationContext)

    /** Da onStart del cruscotto. */
    fun startListening(context: Context) {
        if (listening++ == 0) {
            runCatching { host(context).startListening() }
                .onFailure { Diag.error("avvio dei widget Android", it) }
        }
    }

    /** Da onStop del cruscotto. */
    fun stopListening(context: Context) {
        if (listening > 0 && --listening == 0) {
            runCatching { host(context).stopListening() }
        }
    }

    fun info(context: Context, appWidgetId: Int): AppWidgetProviderInfo? =
        runCatching { manager(context).getAppWidgetInfo(appWidgetId) }.getOrNull()

    /** "Nome del widget · App" per gli elenchi del telefono. */
    fun describe(context: Context, info: AppWidgetProviderInfo): String {
        val pm = context.packageManager
        val pkg = info.provider.packageName
        val widget = runCatching { info.loadLabel(pm) }.getOrNull() ?: info.provider.shortClassName
        val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }
            .getOrNull() ?: pkg
        return if (widget == app) widget else "$widget · $app"
    }

    /** Dimensione minima dichiarata dal provider, in dp (AppWidgetProviderInfo e' in pixel del telefono). */
    fun minSizeDp(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val d = Resources.getSystem().displayMetrics.density
        return (info.minWidth / d).toInt() to (info.minHeight / d).toInt()
    }

    /**
     * Celle occupate nella griglia (colonne x righe). Automatica: due colonne se il widget e'
     * piu' largo di una colonna, due righe se e' piu' alto di una scheda normale (cioe' se ha
     * piu' di due righe sulla home del telefono). Si puo' forzare dal centro widget.
     */
    fun span(context: Context, appWidgetId: Int, cols: Int, colWidthDp: Int, cardHeightDp: Int): Pair<Int, Int> {
        val (w, h) = when (WidgetPrefs.androidSize(context, appWidgetId)) {
            "1x1" -> 1 to 1
            "2x1" -> 2 to 1
            "1x2" -> 1 to 2
            "2x2" -> 2 to 2
            else -> {
                val info = info(context, appWidgetId)
                if (info == null) 1 to 1 else {
                    val (wDp, hDp) = minSizeDp(info)
                    (if (wDp > colWidthDp) 2 else 1) to (if (hDp > cardHeightDp - 20) 2 else 1)
                }
            }
        }
        return w.coerceIn(1, cols.coerceAtLeast(1)) to h
    }

    /**
     * Scheda con il widget [appWidgetId] per il cruscotto [activity] (sfondo e misura li mette
     * il cruscotto). Null se il widget non esiste piu' (app disinstallata, id rimosso).
     */
    fun card(activity: Activity, appWidgetId: Int): FrameLayout? {
        val info = info(activity, appWidgetId) ?: return null
        val view = runCatching {
            host(activity).createView(ClickContext(activity), appWidgetId, info)
        }.onFailure { Diag.error("widget Android $appWidgetId", it) }.getOrNull() ?: return null
        // La misura vera della scheda (cambia con colonne, schermo diviso e zoom) va al provider,
        // che puo' scegliere un'impaginazione adatta.
        view.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) v.post { reportSize(v as AppWidgetHostView) }
        }
        return WidgetFrame(activity).apply {
            addView(view, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun reportSize(v: AppWidgetHostView) {
        val d = v.resources.displayMetrics.density
        val w = (v.width / d).toInt()
        val h = (v.height / d).toInt()
        if (w <= 0 || h <= 0) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                v.updateAppWidgetSize(Bundle(), listOf(SizeF(w.toFloat(), h.toFloat())))
            } else {
                @Suppress("DEPRECATION")
                v.updateAppWidgetSize(Bundle(), w, h, w, h)
            }
        }.onFailure { Diag.error("misura del widget", it) }
    }

    /**
     * Contenitore della scheda: se il dito tocca una lista del widget (Gmail, Calendario...)
     * che puo' scorrere, la pagina dei widget non si prende lo scorrimento.
     */
    private class WidgetFrame(context: Context) : FrameLayout(context) {
        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN && scrollableAt(this, ev.rawX, ev.rawY)) {
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            return super.dispatchTouchEvent(ev)
        }

        private fun scrollableAt(v: View, x: Float, y: Float): Boolean {
            if (v.visibility != View.VISIBLE) return false
            val pos = IntArray(2)
            v.getLocationOnScreen(pos)
            if (x < pos[0] || y < pos[1] || x >= pos[0] + v.width || y >= pos[1] + v.height) return false
            if (v is AbsListView) return v.canScrollVertically(1) || v.canScrollVertically(-1)
            if (v is ViewGroup) return (0 until v.childCount).any { scrollableAt(v.getChildAt(it), x, y) }
            return false
        }
    }

    // ---- tocchi ----

    /** Contesto dei widget: RemoteViews avvia le PendingIntent con context.startIntentSender. */
    private class ClickContext(val activity: Activity) : ContextWrapper(activity) {
        override fun startIntentSender(
            intent: IntentSender, fillInIntent: Intent?, flagsMask: Int, flagsValues: Int,
            extraFlags: Int, options: Bundle?,
        ) {
            if (launchOnCar(activity, intent, fillInIntent, options)) return
            super.startIntentSender(intent, fillInIntent, flagsMask, flagsValues, extraFlags, options)
        }
    }

    private fun displayIdOf(activity: Activity): Int? =
        if (Build.VERSION.SDK_INT >= 30) activity.display?.displayId
        else @Suppress("DEPRECATION") activity.windowManager.defaultDisplay?.displayId

    /** True se il clic e' stato preso in carico; false = invio normale. */
    private fun launchOnCar(activity: Activity, sender: IntentSender, fillIn: Intent?, options: Bundle?): Boolean {
        val displayId = displayIdOf(activity) ?: return false
        if (displayId == Display.DEFAULT_DISPLAY) return false
        val pi = fromParcel(sender) { PendingIntent.readPendingIntentOrNullFromParcel(it) } ?: return false
        // Trasmissioni e servizi: nessun display da scegliere, invio normale.
        if (isActivity(pi) != true) return false
        if (!ShizukuBridge.hasPermission()) {
            Diag.log("Widget: Shizuku non pronto, Android apre l'app dove vuole (forse sul telefono)")
            return false
        }
        val target = fromParcel(sender) { it.readStrongBinder() } ?: return false
        val creator = sender.creatorPackage
        val opts = Bundle(options ?: Bundle()).apply {
            putAll(ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
        }
        val type = fillIn?.resolveTypeIfNeeded(activity.contentResolver)

        // Se l'avvio riesce il cruscotto va in pausa (l'app gli si apre sopra).
        val started = AtomicBoolean(false)
        val watch = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPaused(a: Activity) { started.set(true) }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        }
        activity.registerActivityLifecycleCallbacks(watch)
        Thread {
            val sent = runCatching { sendAsShell(target, fillIn, type, opts) }
                .onFailure { Diag.error("widget: invio con Shizuku", it) }
                .isSuccess
            handler.postDelayed({
                activity.unregisterActivityLifecycleCallbacks(watch)
                if (started.get() || activity.isDestroyed) {
                    if (started.get()) Diag.log("Widget: aperto $creator sull'auto")
                    return@postDelayed
                }
                openAppInstead(activity, displayId, creator, sender, fillIn, options)
            }, if (sent) FALLBACK_DELAY_MS else 0L)
        }.start()
        return true
    }

    /** Avvio bloccato da Android: si apre l'app del widget dalla schermata principale, sull'auto. */
    private fun openAppInstead(
        activity: Activity, displayId: Int, creator: String?,
        sender: IntentSender, fillIn: Intent?, options: Bundle?,
    ) {
        val comp = creator?.let { activity.packageManager.getLaunchIntentForPackage(it)?.component }
        val service = ShizukuBridge.service
        if (comp != null && service != null) {
            Diag.log("Widget: Android ha bloccato l'apertura diretta, apro $creator dalla schermata principale")
            Thread { runCatching { service.launch(displayId, comp.flattenToString()) } }.start()
            return
        }
        Diag.log("Widget: apertura normale di $creator (puo' finire sul telefono)")
        runCatching { activity.startIntentSender(sender, fillIn, 0, 0, 0, options) }
            .onFailure { Diag.error("widget: apertura", it) }
    }

    private fun isActivity(pi: PendingIntent): Boolean? =
        if (Build.VERSION.SDK_INT >= 31) pi.isActivity
        else runCatching { PendingIntent::class.java.getMethod("isActivity").invoke(pi) as Boolean }
            .onFailure { Diag.error("widget: tipo di PendingIntent", it) }
            .getOrNull()

    /** IntentSender e PendingIntent si scrivono nel Parcel come il solo binder IIntentSender. */
    private fun <T> fromParcel(sender: IntentSender, read: (Parcel) -> T?): T? {
        val p = Parcel.obtain()
        return try {
            sender.writeToParcel(p, 0)
            p.setDataPosition(0)
            read(p)
        } catch (t: Throwable) {
            Diag.error("widget: lettura della PendingIntent", t)
            null
        } finally {
            p.recycle()
        }
    }

    /**
     * IIntentSender.send (oneway, unico metodo dell'interfaccia) chiamato tramite Shizuku, quindi
     * con l'uid della shell: le opzioni del mittente, compreso il display, si verificano su di lei.
     */
    private fun sendAsShell(target: IBinder, fillIn: Intent?, type: String?, options: Bundle) {
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken("android.content.IIntentSender")
            data.writeInt(0) // code
            if (fillIn != null) { data.writeInt(1); fillIn.writeToParcel(data, 0) } else data.writeInt(0)
            data.writeString(type)
            data.writeStrongBinder(null) // whitelistToken
            data.writeStrongBinder(null) // finishedReceiver
            data.writeString(null) // requiredPermission
            data.writeInt(1); options.writeToParcel(data, 0)
            ShizukuBinderWrapper(target).transact(IBinder.FIRST_CALL_TRANSACTION, data, null, IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }
}
