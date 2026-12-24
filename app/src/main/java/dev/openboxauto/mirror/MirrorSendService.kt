package dev.openboxauto.mirror

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import dev.openboxauto.Diag
import dev.openboxauto.PhoneUi
import dev.openboxauto.R
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A che punto e' la trasmissione da questo telefono; si legge e si ascolta dal thread principale. */
object MirrorSender {
    enum class Phase { OFF, CONNECTING, CODE, LIVE, WAITING }

    var phase = Phase.OFF
        private set
    var car: String? = null
        private set
    /** Perche' si e' fermata, o perche' si richiede il codice (id di un testo). */
    var problem: Int? = null
        private set
    var listener: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    internal val code = ArrayBlockingQueue<String>(1)

    internal fun set(p: Phase, name: String? = car, why: Int? = null) {
        main.post {
            phase = p
            car = name
            problem = why
            listener?.invoke()
        }
    }

    /** Codice scritto dall'utente; vuoto: rinuncia. */
    fun answer(text: String) {
        code.clear()
        code.offer(text)
    }

    fun start(context: Context, result: Int, data: Intent, to: MirrorCar, audio: Boolean) {
        phase = Phase.CONNECTING
        car = to.name
        problem = null
        context.startForegroundService(Intent(context, MirrorSendService::class.java)
            .putExtra("result", result).putExtra("data", data).putExtra("host", to.host).putExtra("port", to.port).putExtra("audio", audio))
    }

    fun stop(context: Context) {
        context.stopService(Intent(context, MirrorSendService::class.java))
    }
}

/**
 * Trasmette lo schermo di questo telefono a quello in auto ([MirrorCapture] su [MirrorLink]) finche' non si preme Ferma.
 * Se il collegamento cade, o in auto si apre un'altra app, riprova per [RETRY_MS]: tornando sulla schermata riparte da solo.
 */
class MirrorSendService : Service() {

    private var capture: MirrorCapture? = null
    private var worker: Thread? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var stopped = false
    @Volatile private var live: MirrorLink? = null
    private var problem: Int? = null
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { stopSelf(); return START_NOT_STICKY }
        startForeground(ID, notification(getString(R.string.mirror_send_connecting)), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val data = @Suppress("DEPRECATION") intent?.getParcelableExtra<Intent>("data")
        val host = intent?.getStringExtra("host")
        if (capture != null) return START_NOT_STICKY // gia' in corso
        if (data == null || host == null) { stopSelf(); return START_NOT_STICKY }
        val projection = runCatching {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(intent.getIntExtra("result", Activity.RESULT_CANCELED), data)
        }.onFailure { Diag.error("cattura dello schermo", it) }.getOrNull()
        if (projection == null) { fail(R.string.mirror_err_capture); return START_NOT_STICKY }
        val c = MirrorCapture(this, projection) { fail(null) }
        capture = c
        c.start(intent.getBooleanExtra("audio", false))
        val port = intent.getIntExtra("port", MirrorNet.PORT)
        worker = thread(name = "mirror-sender") { run(host, port, c) }
        return START_NOT_STICKY
    }

    private fun run(host: String, port: Int, c: MirrorCapture) {
        val peers = MirrorPeers.get(this)
        var giveUpAt = System.nanoTime() + FIRST_MS * 1_000_000
        var wrong = false
        var everLive = false
        while (!stopped) {
            val link = try {
                val s = MirrorNet.open(this, host, port, 3_000)
                socket = s
                s.soTimeout = 5_000
                s.tcpNoDelay = true
                MirrorLink.connect(s.getInputStream(), s.getOutputStream(), peers.me, peers) { name ->
                    MirrorSender.code.clear()
                    MirrorSender.set(MirrorSender.Phase.CODE, name, if (wrong) R.string.mirror_err_code else null)
                    notify(getString(R.string.mirror_send_code_hint))
                    val typed = MirrorSender.code.poll(MirrorReceiver.CODE_MS.toLong(), TimeUnit.MILLISECONDS)
                    if (!typed.isNullOrEmpty()) MirrorSender.set(MirrorSender.Phase.CONNECTING, name)
                    typed?.ifEmpty { null }
                }.also { s.soTimeout = MirrorReceiver.SILENCE_MS }
            } catch (e: Exception) {
                closeSocket()
                if (stopped) return
                when (e) {
                    is MirrorLink.WrongCode -> { wrong = true; giveUpAt = System.nanoTime() + FIRST_MS * 1_000_000; pause(500) }
                    is MirrorLink.KeyLost -> pause(500)
                    is MirrorLink.NoCode -> { fail(null); return }
                    is InterruptedException -> return
                    else -> if (System.nanoTime() > giveUpAt) {
                        Diag.log("Trasmissione: auto non raggiunta (${e.javaClass.simpleName})")
                        fail(if (everLive) R.string.mirror_err_lost else R.string.mirror_err_connect)
                        return
                    } else pause(2_000)
                }
                continue
            }
            wrong = false
            everLive = true
            serve(link, c)
            if (stopped) return
            giveUpAt = System.nanoTime() + RETRY_MS * 1_000_000
            MirrorSender.set(MirrorSender.Phase.WAITING, link.peer.name)
            notify(getString(R.string.mirror_send_waiting, link.peer.name))
            pause(1_500)
        }
    }

    private fun serve(l: MirrorLink, c: MirrorCapture) {
        Diag.log("Trasmissione dello schermo: collegata")
        live = l
        MirrorSender.set(MirrorSender.Phase.LIVE, l.peer.name)
        notify(getString(R.string.mirror_send_live, l.peer.name))
        screenOn(true)
        c.attach(l)
        val ping = thread(name = "mirror-ping") {
            runCatching { while (true) { Thread.sleep(MirrorReceiver.PING_MS); l.send(MirrorLink.PING) } }
        }
        try {
            while (!stopped) if (l.read().type == MirrorLink.WANT_KEY) c.requestKey()
        } catch (e: Exception) {
            if (!stopped) Diag.log("Trasmissione dello schermo: collegamento chiuso (${e.javaClass.simpleName})")
        }
        ping.interrupt()
        c.attach(null)
        live = null
        screenOn(false)
        closeSocket()
    }

    /** Telefono spento = niente da mostrare: mentre qualcuno guarda lo schermo resta acceso, al minimo. */
    @Suppress("DEPRECATION")
    @Synchronized
    private fun screenOn(on: Boolean) {
        if (on && !stopped) awake = awake ?: getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "openboxauto:mirror").apply { setReferenceCounted(false); acquire(MAX_MS) }
        else { runCatching { awake?.release() }; awake = null }
    }

    private fun pause(ms: Long) { runCatching { Thread.sleep(ms) } }

    private fun closeSocket() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun fail(why: Int?) {
        if (stopped) return
        problem = why
        stopSelf()
    }

    override fun onDestroy() {
        stopped = true
        MirrorSender.answer("")
        val l = live
        // Fuori dal thread principale: la rete qui non si tocca.
        thread { runCatching { l?.send(MirrorLink.BYE) }; closeSocket(); worker?.interrupt() }
        capture?.close()
        screenOn(false)
        MirrorSender.set(MirrorSender.Phase.OFF, null, problem)
        Diag.log("Trasmissione dello schermo: finita")
        super.onDestroy()
    }

    private fun notify(text: String) {
        if (!stopped) getSystemService(NotificationManager::class.java).notify(ID, notification(text))
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.mirror_send_title), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MirrorSendActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, MirrorSendService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_send).setColor(PhoneUi.ACCENT)
            .setContentTitle(getString(R.string.mirror_send_title)).setContentText(text)
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.mirror_send_stop), stop).build())
            .build()
    }

    private companion object {
        const val CHANNEL = "mirror_send"
        const val ID = 7320
        const val STOP = "dev.openboxauto.mirror.STOP"
        /** Prima volta: quanto si insiste se l'auto non risponde. */
        const val FIRST_MS = 8_000L
        const val RETRY_MS = 10 * 60_000L
        const val MAX_MS = 6 * 3_600_000L
    }
}
