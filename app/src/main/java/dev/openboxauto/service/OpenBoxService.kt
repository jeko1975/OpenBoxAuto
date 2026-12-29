package dev.openboxauto.service

import android.content.Context
import android.content.ContextWrapper
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.input.InputManager
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import dev.openboxauto.BuildConfig
import dev.openboxauto.IOpenBoxService
import dev.openboxauto.car.TextField
import dev.openboxauto.car.TubeScreen
import java.lang.reflect.Method
import kotlin.system.exitProcess

/**
 * Gira in un processo separato ([ShellMain]) con l'utente shell (uid 2000): gli stessi
 * permessi di adb. Non ha l'Application di OpenBoxAuto e usa API nascoste via riflessione
 * (nei processi avviati con app_process non sono bloccate), come fa scrcpy.
 *
 * - Display: DisplayManager con un Context che si presenta come "com.android.shell", perche'
 *   il sistema verifica che il pacchetto dichiarato appartenga all'uid chiamante.
 * - App: `am start --display N`. Lanciate dalla shell, che ha INTERNAL_SYSTEM_WINDOW, possono
 *   andare su qualsiasi display.
 * - Tocchi e tasti: InputManager.injectInputEvent con il displayId impostato sull'evento.
 */
class OpenBoxService() : IOpenBoxService.Stub() {

    private var baseContext: Context? = null
    private val displays = mutableMapOf<Int, VirtualDisplay>()
    private val wakeLocks = mutableMapOf<Int, PowerManager.WakeLock>()
    /** Display su cui Android ha rifiutato la tastiera ([showImeHere]). */
    private val noIme = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    /** Riquadri senza una veglia propria: dormono col telefono. */
    private val sleepsWithPhone = java.util.Collections.synchronizedSet(mutableSetOf<Int>())

    /** [ShellMain] passa il contesto di sistema. */
    constructor(context: Context) : this() {
        baseContext = context
    }

    override fun setPhonePanel(on: Boolean): Boolean = try {
        val sc = Class.forName("android.view.SurfaceControl")
        val token = runCatching { sc.getMethod("getInternalDisplayToken").invoke(null) }.getOrNull()
            ?: sc.getMethod("getBuiltInDisplay", Int::class.javaPrimitiveType).invoke(null, 0)
        sc.getMethod("setDisplayPowerMode", android.os.IBinder::class.java, Int::class.javaPrimitiveType)
            .invoke(null, token, if (on) POWER_MODE_NORMAL else POWER_MODE_OFF)
        panelOff = !on
        Log.i(TAG, "pannello del telefono ${if (on) "acceso" else "spento"}")
        true
    } catch (t: Throwable) {
        Log.w(TAG, "pannello del telefono: ${t.message}", t)
        false
    }

    @Volatile private var panelOff = false

    override fun destroy() {
        Log.i(TAG, "destroy")
        releaseAll("servizio chiuso")
        ShellCrash.end()
        exitProcess(0)
    }

    override fun takeCrash(): String? = ShellCrash.take()

    /** In un thread suo: un errore in una chiamata binder torna all'app e non chiude il processo. */
    override fun debugCrash() {
        if (BuildConfig.DEBUG) Thread({ throw IllegalStateException("Prova: errore finto del servizio") }, "prova").start()
    }

    /**
     * Chiude tutti i display e riaccende il pannello del telefono. [ShellMain] la chiama appena
     * muore l'app: i display restavano vivi senza piu' nessuno che ricevesse le loro immagini (e
     * con le app sopra ancora in esecuzione); l'app, quando rinasce, ne crea di nuovi.
     */
    fun releaseAll(reason: String) {
        // Mai lasciare il telefono con il pannello spento quando l'app o il servizio si chiudono.
        if (panelOff) setPhonePanel(true)
        synchronized(wakeLocks) { wakeLocks.values.toList().also { wakeLocks.clear() } }
            .forEach { runCatching { it.release() } }
        val all = synchronized(displays) { displays.values.toList().also { displays.clear() } }
        all.forEach { runCatching { it.release() } }
        if (all.isNotEmpty()) Log.i(TAG, "${all.size} display rilasciati ($reason)")
    }

    override fun exit() = destroy()

    override fun whoami(): String =
        "uid=${Process.myUid()} sdk=${Build.VERSION.SDK_INT} context=${baseContext != null}"

    override fun createDisplay(surface: Surface, width: Int, height: Int, dpi: Int): Int {
        val dm = displayManager()
        val base = FLAG_PUBLIC or FLAG_OWN_CONTENT_ONLY or FLAG_SUPPORTS_TOUCH or
            FLAG_DESTROY_CONTENT_ON_REMOVAL
        // Da Android 13 il riquadro e' "sempre sbloccato", come il display di Android Auto: senza,
        // col telefono bloccato (PIN, timeout dello schermo) Android mostra la schermata di blocco
        // anche sui riquadri e sull'auto resta solo l'orologio. Permesso della shell
        // ADD_ALWAYS_UNLOCKED_DISPLAY; se negato si riprova senza, poi anche senza trusted.
        val attempts = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(base or FLAG_TRUSTED or FLAG_OWN_DISPLAY_GROUP or FLAG_ALWAYS_UNLOCKED)
            add(base or FLAG_TRUSTED)
            add(base)
        }
        var made: VirtualDisplay? = null
        var ownGroup = false
        for ((i, flags) in attempts.withIndex()) {
            try {
                made = dm.createVirtualDisplay(NAME, width, height, dpi, surface, flags)
                ownGroup = flags and FLAG_OWN_DISPLAY_GROUP != 0
                break
            } catch (e: SecurityException) {
                if (i == attempts.lastIndex) throw e
                Log.w(TAG, "display con flags=$flags negato, provo con meno: ${e.message}")
            }
        }
        val vd = made ?: throw IllegalStateException("createVirtualDisplay ha restituito null")
        val id = vd.display.displayId
        synchronized(displays) { displays[id] = vd }
        Log.i(TAG, "display $id ${width}x$height $dpi dpi, flags=${vd.display.flags}")
        if (ownGroup) keepAwake(id) else sleepsWithPhone += id
        showImeHere(id)
        return id
    }

    /**
     * Tastiera sul display dell'auto: un display virtuale senza decorazioni di sistema la manda
     * al display del telefono (spento o bloccato in auto), e toccando un campo di testo sull'auto
     * non compariva nulla (22/12/2026, indirizzi delle Destinazioni). Con la politica LOCAL
     * Gboard si apre sul display del riquadro, col suo tasto microfono per dettare.
     * IWindowManager.setDisplayImePolicy (Android 12+, 0 = LOCAL) o setShouldShowIme (10-11);
     * la shell ha INTERNAL_SYSTEM_WINDOW.
     * Android 11 la rifiuta («untrusted virtual display»): la vuole solo su un display fidato e la shell
     * li' non ha ADD_TRUSTED_DISPLAY. Allora la tastiera la mostra Android Auto (car/CarKeyboard).
     */
    private fun showImeHere(displayId: Int) {
        runCatching {
            // Dal ServiceManager: WindowManagerGlobal.getWindowManagerService su Android 17 fuori
            // da un'app vera da' «ApplicationSharedMemory not initialized».
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
                .invoke(null, "window") as android.os.IBinder
            val wm = Class.forName("android.view.IWindowManager\$Stub").getMethod("asInterface", android.os.IBinder::class.java)
                .invoke(null, binder)!!
            val cls = wm.javaClass
            val policy = cls.methods.firstOrNull { it.name == "setDisplayImePolicy" && it.parameterTypes.size == 2 }
            if (policy != null) policy.invoke(wm, displayId, IME_POLICY_LOCAL)
            else cls.getMethod("setShouldShowIme", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .invoke(wm, displayId, true)
            Log.i(TAG, "display $displayId: tastiera sul display")
        }.onFailure {
            noIme += displayId
            val why = it.cause ?: it // la riflessione incarta l'errore vero
            Log.w(TAG, "display $displayId: tastiera non spostata, usa quella dell'auto (${why.javaClass.simpleName}: ${why.message})")
        }
    }

    override fun needsCarKeyboard(displayId: Int, locked: Boolean): Boolean =
        displayId in noIme || locked && dumpsys("window", "InputMethod") { TextField.hiddenByLock(it, displayId) }

    override fun textField(displayId: Int): String? =
        dumpsys("input_method") { TextField.parse(it, displayId)?.pack() }

    override fun youTube(displayId: Int): String? {
        if ("$displayId ${TubeScreen.PACKAGE}" !in topPackages().lines()) return null
        val views = dumpsys("activity", TubeScreen.PACKAGE) { it.toList() }
        return dumpsys("media_session") { TubeScreen.parse(views.asSequence(), it).pack() }
    }

    /** [read] puo' fermarsi prima della fine: il resto non si aspetta. */
    private fun <T> dumpsys(vararg args: String, read: (Sequence<String>) -> T): T {
        val p = ProcessBuilder("dumpsys", *args).redirectErrorStream(true).start()
        return try {
            p.inputStream.bufferedReader().useLines(read)
        } finally {
            p.destroy()
        }
    }

    override fun typeText(displayId: Int, text: String): Boolean {
        val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
        val events = text.map { c ->
            keys.getEvents(charArrayOf(c)) ?: keys.getEvents(TextField.deadKeysFirst(c).toCharArray()) ?: return false
        }
        for (e in events.flatMap { it.asIterable() }) {
            val now = SystemClock.uptimeMillis()
            inject(KeyEvent(now, now, e.action, e.keyCode, 0, e.metaState, e.deviceId, e.scanCode, e.flags, e.source), displayId)
        }
        return true
    }

    /**
     * Un display col gruppo proprio (OWN_DISPLAY_GROUP) ha anche una veglia propria: senza
     * nessuno che lo tenga sveglio si addormenta col timeout dello schermo del telefono e
     * sull'auto il riquadro diventa nero dopo 15 s (Pixel 7 con «Resta attivo» spento,
     * 22/12/2026: dumpsys power, gruppo in mWakefulness=0). Un wake lock dello schermo legato
     * al solo display (PowerManager.newWakeLock con displayId, nascosto, Android 13+) lo tiene
     * acceso finche' esiste, e lo sveglia se nasce col telefono gia' spento; il pannello del
     * telefono resta libero di spegnersi.
     */
    private fun keepAwake(displayId: Int) {
        runCatching {
            val pm = shellContext().getSystemService(Context.POWER_SERVICE) as PowerManager
            val m = PowerManager::class.java.getMethod("newWakeLock",
                Int::class.javaPrimitiveType, String::class.java, Int::class.javaPrimitiveType)
            @Suppress("DEPRECATION")
            val level = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
            val wl = m.invoke(pm, level, "OpenBoxAuto:display$displayId", displayId) as PowerManager.WakeLock
            wl.setReferenceCounted(false)
            wl.acquire()
            synchronized(wakeLocks) { wakeLocks.put(displayId, wl) }?.release()
            Log.i(TAG, "display $displayId: tenuto sveglio")
        }.onFailure { Log.w(TAG, "display $displayId: wake lock non preso (${it.javaClass.simpleName}: ${it.message})", it) }
    }

    private fun letSleep(displayId: Int) {
        synchronized(wakeLocks) { wakeLocks.remove(displayId) }?.let { runCatching { it.release() } }
    }

    override fun releaseDisplay(displayId: Int) {
        letSleep(displayId)
        noIme -= displayId
        sleepsWithPhone -= displayId
        synchronized(displays) { displays.remove(displayId) }?.release()
        Log.i(TAG, "display $displayId rilasciato")
    }

    override fun resizeDisplay(displayId: Int, width: Int, height: Int, dpi: Int) {
        val vd = synchronized(displays) { displays[displayId] } ?: return
        synchronized(vd) { resize(vd, displayId, width, height, dpi) }
    }

    private fun resize(vd: VirtualDisplay, displayId: Int, width: Int, height: Int, dpi: Int) {
        // Quella chiesta per ultima: la vera puo' essere ancora quella di prima.
        val old = asked[displayId]?.size ?: vd.display?.let { d -> android.graphics.Point().also { d.getRealSize(it) } }
        vd.resize(width, height, dpi)
        // Cambia solo la densita' (zoom, riquadri grandi): l'area non cambia, niente stacco.
        // Lo stacco spegne il display per un attimo e su Android 17 il blocco «Display-off»
        // che il sistema mette allo spegnimento a volte resta dopo la riaccensione: le app
        // del riquadro restano ferme e il riquadro nero (provato sul Pixel 7, 2 volte su 6).
        if (old != null && old.x == width && old.y == height) {
            Log.i(TAG, "display $displayId: densita' $dpi")
            return
        }
        // Senza riagganciare la superficie SurfaceFlinger continua a disegnare nella vecchia
        // area: il contenuto resta schiacciato (stesso trucco di scrcpy).
        // Lo stacco e il riaggancio vanno in due passaggi distinti del DisplayManager,
        // altrimenti vengono fusi e SurfaceFlinger tiene la vecchia area.
        reattach(vd, width, height, 80)
        Log.i(TAG, "display $displayId ridimensionato a ${width}x$height")
        val mine = Asked(android.graphics.Point(width, height))
        asked[displayId] = mine
        checks.execute { check(vd, displayId, width, height, mine) }
    }

    private fun reattach(vd: VirtualDisplay, width: Int, height: Int, gapMs: Int) {
        val surface = vd.surface
        if (Build.VERSION.SDK_INT >= 34) resurface(vd, surface, width, height, gapMs)
        else {
            vd.surface = null
            Thread.sleep(gapMs.toLong())
            vd.surface = surface
        }
    }

    private val checks = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "misure").apply { isDaemon = true } }

    /**
     * A sistema occupato lo stacco e il riaggancio si fondono lo stesso e il contenuto resta schiacciato nell'area di
     * prima (Realme, 28/12/2026): si guarda dove disegna SurfaceFlinger e, se serve, si rifa' con piu' calma.
     * La misura nuova puo' arrivare dopo 260 ms: finche' non c'e', o il display non si trova, si aspetta (29/12/2026).
     */
    private fun check(vd: VirtualDisplay, displayId: Int, width: Int, height: Int, mine: Asked) {
        val gaps = ArrayDeque(listOf(200, 400, 800))
        repeat(CHECKS) {
            Thread.sleep(150)
            synchronized(vd) {
                // Tolto, o ridimensionato di nuovo: se ne occupa il controllo dopo.
                if (synchronized(displays) { displays[displayId] } !== vd || asked[displayId] !== mine) return
                val now = android.graphics.Point().also { vd.display?.getRealSize(it) }
                // Con l'app ruotata i lati sono scambiati.
                if (setOf(now.x, now.y) != setOf(width, height)) return@repeat
                when (runCatching { dumpsys("SurfaceFlinger") { Projection.stale(it, displayId, width, height) } }.getOrNull()) {
                    null -> return@repeat
                    false -> return
                    true -> {
                        val gap = gaps.removeFirstOrNull() ?: return
                        Log.w(TAG, "display $displayId: disegnato nell'area di prima, riaggancio la superficie ($gap ms)")
                        reattach(vd, width, height, gap)
                    }
                }
            }
        }
        Log.w(TAG, "display $displayId: area non verificata")
    }

    /** L'ultima misura chiesta per ogni display. */
    private class Asked(val size: android.graphics.Point)
    private val asked = java.util.concurrent.ConcurrentHashMap<Int, Asked>()

    /**
     * Lo stacco e il riaggancio senza spegnere il display: nel mezzo c'e' una superficie d'appoggio. Senza superficie il
     * display risulta spento, e Android 17 manda in fondo le sue app con un'animazione che a volte finisce dopo la
     * riaccensione: l'app gira ma non si disegna piu' («0 Layers» in dumpsys SurfaceFlinger) e il riquadro resta fermo
     * sull'immagine vecchia, tagliata o stirata (Pixel 7, 28/12/2026, 2 volte su 3 passando a «Intero» con YouTube).
     */
    private fun resurface(vd: VirtualDisplay, surface: android.view.Surface?, width: Int, height: Int, gapMs: Int) {
        val reader = android.media.ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 3)
        // I fotogrammi si buttano subito: con la coda piena SurfaceFlinger aspetterebbe.
        fun drain(ms: Int) = repeat(ms / 10) {
            Thread.sleep(10)
            runCatching { reader.acquireLatestImage()?.close() }
        }
        try {
            vd.surface = reader.surface
            drain(gapMs)
        } finally {
            vd.surface = surface
            drain(40)
            reader.close()
        }
    }

    override fun launch(displayId: Int, component: String): String = start(
        displayId,
        listOf(
            "-a", "android.intent.action.MAIN",
            "-c", "android.intent.category.LAUNCHER",
            "-f", "0x10200000", // NEW_TASK | RESET_TASK_IF_NEEDED
            "-n", component,
        ),
    )

    override fun start(displayId: Int, args: List<String>): String {
        val cmd = listOf("am", "start", "--display", displayId.toString()) + args
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        // Dopo «-d» c'e' un posto (destinazione, posizione attuale): nel registro non va.
        val shown = args.filterIndexed { i, _ -> args.getOrNull(i - 1) != "-d" }.joinToString(" ")
        Log.i(TAG, "am start su $displayId $shown: ${dev.openboxauto.Navigators.withoutPlace(out)}")
        return out
    }

    /** `am force-stop`: l'app riparte da zero all'apertura successiva ([dev.openboxauto.car.PhoneReturn]). */
    override fun forceStop(packageName: String): Boolean {
        if (!packageName.matches(Regex("""[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+"""))) return false
        val p = ProcessBuilder("am", "force-stop", packageName).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        val ok = p.waitFor() == 0
        Log.i(TAG, "am force-stop $packageName: ${if (ok) "fatto" else out}")
        return ok
    }

    /** Solo questa app e solo dal suo APK: chi chiama non sceglie niente. */
    override fun reinstallFromPlay(): String {
        Log.i(TAG, "reinstallo l'app con la provenienza dal Play Store")
        return Reinstall.run(dev.openboxauto.BuildConfig.APPLICATION_ID).also { Log.w(TAG, "reinstallazione non riuscita: $it") }
    }

    /**
     * `settings put global` per le sole opzioni sviluppatore consigliate dalla configurazione
     * guidata: la shell le puo' scrivere, l'app no.
     */
    override fun putGlobalSetting(key: String, value: String): Boolean {
        if (key !in ALLOWED_GLOBAL || !value.matches(Regex("""\d{1,2}"""))) return false
        val p = ProcessBuilder("settings", "put", "global", key, value).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        val ok = p.waitFor() == 0
        Log.i(TAG, "settings put global $key $value: ${if (ok) "fatto" else out}")
        return ok
    }

    /**
     * Per ogni display il primo task visibile di `am stack list` (le pile sono in ordine dalla
     * piu' alta): righe "displayId pacchetto".
     */
    override fun topPackages(): String {
        val p = ProcessBuilder("am", "stack", "list").redirectErrorStream(true).start()
        val lines = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        val top = linkedMapOf<Int, String>()
        var display = -1
        // Android 11: «Stack id=»; da Android 12 «RootTask id=» (sul Pixel l'elenco restava vuoto).
        val stackRe = Regex("""^(?:Stack|RootTask) id=\d+ .*displayId=(\d+)""")
        val taskRe = Regex("""^\s+taskId=\d+: ([^/\s]+)/\S+ .*visible=true""")
        for (line in lines) {
            stackRe.find(line)?.let { display = it.groupValues[1].toInt(); return@let }
            if (display < 0 || top.containsKey(display)) continue
            taskRe.find(line)?.let { top[display] = it.groupValues[1] }
        }
        return top.entries.joinToString("\n") { "${it.key} ${it.value}" }
    }

    /**
     * IIntentSender.send (oneway, unico metodo dell'interfaccia) chiamato da qui, quindi con
     * l'uid della shell: le opzioni del mittente, compreso il display, si verificano su di lei.
     */
    override fun sendIntentSender(target: android.os.IBinder, fillIn: android.content.Intent?,
                                  resolvedType: String?, options: android.os.Bundle?) {
        val data = android.os.Parcel.obtain()
        try {
            data.writeInterfaceToken("android.content.IIntentSender")
            data.writeInt(0) // code
            if (fillIn != null) { data.writeInt(1); fillIn.writeToParcel(data, 0) } else data.writeInt(0)
            data.writeString(resolvedType)
            data.writeStrongBinder(null) // whitelistToken
            data.writeStrongBinder(null) // finishedReceiver
            data.writeString(null) // requiredPermission
            if (options != null) { data.writeInt(1); options.writeToParcel(data, 0) } else data.writeInt(0)
            target.transact(android.os.IBinder.FIRST_CALL_TRANSACTION, data, null, android.os.IBinder.FLAG_ONEWAY)
        } finally {
            data.recycle()
        }
    }

    override fun injectMotion(
        displayId: Int, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long,
    ) {
        if (action == MotionEvent.ACTION_DOWN) wakePhoneFor(displayId)
        // Come un dito vero (come fa scrcpy): con MotionEvent.obtain(x, y) il tipo di strumento
        // resta TOOL_TYPE_UNKNOWN e alcune schermate di ColorOS (le condizioni "Accetta e
        // continua") ignorano il tocco.
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_FINGER
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            pressure = if (action == MotionEvent.ACTION_UP) 0f else 1f
            size = 0.05f
            touchMajor = 8f
            touchMinor = 8f
        })
        val ev = MotionEvent.obtain(
            downTime, eventTime, action, 1, props, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        inject(ev, displayId)
        ev.recycle()
    }

    override fun injectKey(displayId: Int, keyCode: Int) {
        wakePhoneFor(displayId)
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val ev = KeyEvent(now, now, action, keyCode, 0, 0,
                KeyEvent.KEYCODE_UNKNOWN, 0, 0, InputDevice.SOURCE_KEYBOARD)
            inject(ev, displayId)
        }
    }

    /**
     * Senza un gruppo di display proprio (Android 11 e 12) il riquadro dorme col telefono: si vede
     * ancora, ma Android scarta i tocchi e sull'auto non risponde niente (24/12/2026, play della
     * Radio sul Realme). Allora il primo tocco sveglia il telefono e aspetta che sia sveglio; lo
     * schermo del telefono si accende e si rispegne da solo col suo timeout.
     */
    private fun wakePhoneFor(displayId: Int) {
        if (displayId !in sleepsWithPhone) return
        runCatching {
            val pm = shellContext().getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isInteractive) return
            val start = SystemClock.uptimeMillis()
            injectKey(0, KeyEvent.KEYCODE_WAKEUP)
            while (!pm.isInteractive && SystemClock.uptimeMillis() - start < WAKE_WAIT_MS) SystemClock.sleep(20)
            // isInteractive cambia un attimo prima che i tocchi tornino a passare.
            SystemClock.sleep(WAKE_SETTLE_MS)
            Log.i(TAG, "telefono svegliato per un tocco dall'auto: ${pm.isInteractive}, ${SystemClock.uptimeMillis() - start} ms")
        }.onFailure { Log.w(TAG, "telefono non svegliato: ${it.message}") }
    }

    // ---- riflessione su API nascoste ----

    private fun inject(ev: InputEvent, displayId: Int) {
        setDisplayId.invoke(ev, displayId)
        val (target, method) = injector
        method.invoke(target, ev, INJECT_ASYNC)
    }

    /**
     * Chi inietta gli eventi: InputManager.getInstance() fino ad Android 16; su Android 17 non
     * c'e' piu' (NoSuchMethodException, tocchi persi sul Pixel 7 il 22/12/2026) e si usa
     * InputManagerGlobal, che esiste da Android 14 (come fa scrcpy).
     */
    private val injector: Pair<Any, Method> by lazy {
        runCatching {
            val im = InputManager::class.java.getDeclaredMethod("getInstance").invoke(null)!!
            im to InputManager::class.java.getMethod(
                "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        }.getOrElse {
            val global = Class.forName("android.hardware.input.InputManagerGlobal")
            Log.i(TAG, "InputManager.getInstance non c'e' (${it.javaClass.simpleName}): uso InputManagerGlobal")
            global.getMethod("getInstance").invoke(null)!! to global.getMethod(
                "injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        }
    }
    private val setDisplayId by lazy {
        InputEvent::class.java.getMethod("setDisplayId", Int::class.javaPrimitiveType)
    }

    /** Contesto che si presenta come "com.android.shell" (il pacchetto dell'uid 2000). */
    private fun shellContext(): Context = object : ContextWrapper(baseContext ?: systemContext()) {
        override fun getPackageName() = SHELL_PACKAGE
        override fun getOpPackageName() = SHELL_PACKAGE
    }

    private fun displayManager(): DisplayManager {
        val ctx = shellContext()
        val ctor = DisplayManager::class.java.getDeclaredConstructor(Context::class.java)
        ctor.isAccessible = true
        return ctor.newInstance(ctx)
    }

    private fun systemContext(): Context {
        val at = Class.forName("android.app.ActivityThread")
        var thread = at.getMethod("currentActivityThread").invoke(null)
        if (thread == null) {
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper()
            thread = at.getMethod("systemMain").invoke(null)
        }
        return at.getMethod("getSystemContext").invoke(thread) as Context
    }

    companion object {
        private const val TAG = "OpenBoxService"
        /** Quante volte guardare l'area dopo un cambio, ogni 150 ms. */
        private const val CHECKS = 14
        private val ALLOWED_GLOBAL = setOf("stay_on_while_plugged_in", "force_resizable_activities", "adb_allowed_connection_time")
        private const val NAME = "OpenBoxAuto-car"
        private const val SHELL_PACKAGE = "com.android.shell"
        private const val INJECT_ASYNC = 0
        private const val WAKE_WAIT_MS = 600L
        private const val WAKE_SETTLE_MS = 150L
        private const val POWER_MODE_OFF = 0
        private const val POWER_MODE_NORMAL = 2
        /** WindowManager.DISPLAY_IME_POLICY_LOCAL (nascosto): la tastiera sul display stesso. */
        private const val IME_POLICY_LOCAL = 0

        // DisplayManager.VIRTUAL_DISPLAY_FLAG_* (alcuni sono nascosti)
        private const val FLAG_PUBLIC = 1 shl 0
        private const val FLAG_OWN_CONTENT_ONLY = 1 shl 3
        private const val FLAG_SUPPORTS_TOUCH = 1 shl 6
        private const val FLAG_DESTROY_CONTENT_ON_REMOVAL = 1 shl 8
        private const val FLAG_TRUSTED = 1 shl 10
        /** DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_DISPLAY_GROUP (nascosto): senza, Android ignora ALWAYS_UNLOCKED. */
        private const val FLAG_OWN_DISPLAY_GROUP = 1 shl 11
        /** DisplayManager.VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED (nascosto, Android 13+). */
        private const val FLAG_ALWAYS_UNLOCKED = 1 shl 12
    }
}
