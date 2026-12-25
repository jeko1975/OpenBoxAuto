package dev.openboxauto.crash

import dev.openboxauto.obd.ObdLog

/**
 * Cosa puo' entrare nel registro delle chiusure ([CrashLog]) e in che forma. Solo testo, senza Android:
 * gira anche nel gestore degli errori e nel processo del servizio.
 *
 * - Messaggi dell'app ([line]): passano solo quelli in [RULES]. Uno nuovo, o che puo' portare vie, nomi,
 *   notifiche o quello che si e' detto ai comandi vocali, resta fuori finche' non lo si aggiunge.
 * - Errori ([error]): tipi, metodi e righe del codice per intero; il messaggio solo per i tipi che scrive il
 *   sistema ([SAFE_MESSAGE]) e comunque ripulito ([clean]). Un JSONException riporta il testo che leggeva.
 */
internal object CrashText {

    const val HIDDEN = "(testo non riportato)"
    private const val MAX_LINE = 180
    private const val MAX_MESSAGE = 500
    private const val FRAMES_TOP = 50
    private const val FRAMES_END = 6
    private const val MAX_CAUSES = 5

    // ---- ripulitura ----

    private val INTENT = Regex("Intent \\{[^}]*\\}?")
    private val INTENT_PART = Regex("\\b(?:act|cmp)=[\\w.$/]+")
    private val QUOTED = Regex("«[^»]*»?|“[^”]*”?|\"[^\"]*\"?")
    /** Apici singoli intorno a qualcosa, non gli apostrofi: ART ci mette i nomi dei metodi. */
    private val SINGLE = Regex("(?<![\\p{L}\\d])'([^']*)'")
    private val CODE_NAME = Regex("[a-zA-Z_][\\w$]*(?:\\[\\])?(?: [a-zA-Z_][\\w$.]*)?(?:\\.[\\w$<>]+){2,}(?:\\([\\w$., \\[\\]]*\\))?")
    private val URI = Regex("(?i)\\b(?:https?|wss?|ftp|file|content|geo|google\\.navigation|waze|tel|sms|smsto|mailto|data):[^\\s]+")
    private val FILE = Regex("/(?:storage|sdcard|mnt|data/user|data/data|data/media)/\\S+")
    private val EMAIL = Regex("\\b[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")
    private val IPV6 = Regex("(?i)\\b(?:fe80:[0-9a-f:]+|[0-9a-f]{1,4}(?::[0-9a-f]{0,4}){3,7})")
    private val PLATE = Regex("\\b[A-Z]{2}[ -]?\\d{3}[ -]?[A-Z]{2}\\b")
    private val PLACE = Regex("-?\\d{1,3}\\.\\d+\\s*[,;/ ]\\s*-?\\d{1,3}\\.\\d+|-?\\b\\d{1,3}[.,]\\d{4,}\\b")
    private val PHONE = Regex("\\+\\d[\\d .-]{7,}\\d|\\b3\\d{2}[ .-]?\\d{3}[ .-]?\\d{4}\\b")

    /** Toglie quello che identifica persona, luogo, auto, rete e telefono. */
    fun clean(text: String): String = text
        .replace(INTENT) { m -> "Intent { " + INTENT_PART.findAll(m.value).joinToString("") { it.value + " " } + "}" }
        .replace(URI, "<indirizzo web>")
        .replace(QUOTED, "«…»")
        .replace(FILE, "<file>")
        .replace(EMAIL, "<email>")
        .replace(ObdLog.MAC, "<indirizzo>")
        .replace(IPV6, "<rete>")
        .replace(ObdLog.IP, "<rete>")
        .replace(ObdLog.VIN, "<telaio>")
        .replace(PLATE, "<targa>")
        .replace(PLACE, "<posizione>")
        .replace(PHONE, "<numero>")

    /** Come [clean], anche per gli apici singoli: resta solo un nome del codice ('java.lang.String.length()'). */
    fun cleanMessage(text: String): String =
        clean(text.replace(SINGLE) { m -> if (CODE_NAME.matches(m.groupValues[1])) m.value else "«…»" })
            .replace(Regex("\\s*\\n\\s*"), " ").take(MAX_MESSAGE)

    // ---- messaggi dell'app ----

    private const val ALL = ""
    /** Solo l'inizio, che e' scritto nel codice: il resto puo' dire troppo. */
    private const val HEAD = "\u0000"

    /** Inizio del messaggio e fin dove si tiene: [ALL], [HEAD] o fino al primo segno indicato. Vale la prima che torna. */
    private val RULES: List<Pair<String, String>> = listOf(
        // Auto, riquadri, comandi
        "Sessione auto" to ALL, "Collegamento auto: " to ALL, "Superficie dell'auto" to ALL, "Compositore" to ALL,
        "Display rifatti" to ALL, "Schermo diviso" to ALL, "Schermo intero" to ALL, "Riquadro " to ALL, "Riquadri grandi" to ALL,
        "Rapporto dello schermo" to ALL, "Risoluzione dei riquadri" to ALL, "Zoom de" to ALL, "Sfondo delle bande" to ALL,
        "Auto in movimento" to ALL, "Auto ferma" to ALL, "Auto: notte" to ALL, "Auto: giorno" to ALL, "Movimento: " to ALL,
        "Barra presa" to ALL, "Barra lasciata" to ALL, "Area visibile" to ALL, "Area stabile" to ALL, "Modalita' pan" to ALL,
        "Pulsante " to ALL, "Dock acceso" to ALL, "Dock spento" to ALL, "Dock: " to HEAD, "Linguetta aperta" to ALL,
        "Linguetta chiusa" to ALL, "Linguetta: " to HEAD, "Video nascosti" to ALL, "Video in movimento" to ALL, "Tocco " to HEAD, "Pinch " to HEAD,
        "Auto scollegata" to HEAD, "Avvio automatico: " to HEAD,
        // Schermate
        "Widget auto sul display" to ALL, "Launcher auto sul display" to ALL, "Meteo auto" to ALL, "Cruscotto OBD: voce" to HEAD,
        "Cruscotto OBD" to ALL, "Cruscotto: " to ALL, "Scorrimento su" to ALL, "Indietro su" to ALL, "Scheda Meteo" to ALL,
        "Scheda OBD" to ALL, "Scheda Musica: apro" to ALL, "Scheda Navigazione" to ALL, "Scheda Parcheggio" to HEAD,
        "Apro " to ": ", "Widget: servizio" to ALL, "Assistente su" to HEAD, "Comando vocale" to HEAD, "Comandi vocali" to ALL,
        "Configurazione guidata" to ALL, "K.I.T.T.: tasto" to ALL,
        // Servizio
        "Servizio " to ALL, "Il processo del servizio" to ALL, "Controllo del servizio" to ALL, "Avvio del servizio" to ALL,
        "Avvio del processo del servizio" to HEAD, "Telefono acceso" to ALL, "Spegnimento automatico" to ALL,
        // Volante e musica
        "Volante" to ALL, "Tasti del volante" to ALL, "Musica: " to ALL,
        // Navigazione, messaggi, viaggi: solo che e' successo
        "Quadro strumenti: navigazione" to ALL, "Quadro strumenti: manovra" to HEAD, "Navigazione finita" to ALL,
        "Navigazione" to HEAD, "Messaggio da " to HEAD, "Avviso del messaggio" to HEAD, "Avviso autovelox" to HEAD,
        "Avviso OBD: " to HEAD, "Viaggio finito" to HEAD, "Parcheggio salvato" to HEAD,
        // OBD: mai il nome dell'adattatore ne' le risposte dell'auto (quelle stanno nel registro OBD)
        "OBD: stato " to " (", "OBD: collegato a" to HEAD, "OBD: Bluetooth" to HEAD, "OBD: Wi-Fi collegato" to ALL,
        "OBD: nessuno guarda" to ALL, "OBD: diagnosi in" to HEAD, "OBD: test interni" to HEAD, "Registrazione OBD: " to ALL,
        "Registrazione OBD illeggibile" to HEAD,
        // Dati
        "Backup salvato" to ALL, "Backup ripristinato" to ALL, "Backup automatico: " to ALL, "Autovelox " to HEAD, "Prezzi MIMIT" to HEAD,
        "Rapporto per il meccanico" to ALL, "Chiusura precedente: " to ALL,
    )

    private val ERROR = Regex("^ERRORE (.{1,120}?): ([\\w$]*(?:Exception|Error|Throwable)): ", RegexOption.DOT_MATCHES_ALL)

    /** Il messaggio come entra nel registro, o null se non ci deve entrare. */
    fun line(msg: String): String? {
        ERROR.find(msg)?.let { return "ERRORE ${clean(it.groupValues[1])}: ${it.groupValues[2]}".oneLine() }
        if (msg.startsWith("ERRORE ")) return "ERRORE …"
        val (start, keep) = RULES.firstOrNull { msg.startsWith(it.first) } ?: return null
        return when (keep) {
            ALL -> clean(msg)
            HEAD -> start.trimEnd() + " …"
            else -> clean(msg.substringBefore(keep))
        }.oneLine()
    }

    private fun String.oneLine() = replace('\n', ' ').take(MAX_LINE)

    // ---- errori ----

    /** Tipi il cui messaggio lo scrive il sistema (indici, metodi, stato): gli altri possono citare i dati letti. */
    private val SAFE_MESSAGE = setOf(
        "NullPointerException", "ClassCastException", "IndexOutOfBoundsException", "ArrayIndexOutOfBoundsException",
        "StringIndexOutOfBoundsException", "NegativeArraySizeException", "ArithmeticException", "NoSuchElementException",
        "ConcurrentModificationException", "UninitializedPropertyAccessException", "OutOfMemoryError", "StackOverflowError",
        "NoSuchMethodError", "NoSuchFieldError", "NoSuchMethodException", "NoSuchFieldException", "NoClassDefFoundError",
        "ClassNotFoundException", "UnsatisfiedLinkError", "AbstractMethodError", "IncompatibleClassChangeError", "VerifyError",
        "IllegalStateException", "IllegalArgumentException", "IllegalMonitorStateException", "SecurityException",
        "UnsupportedOperationException", "RuntimeException", "Error", "AssertionError", "BadTokenException",
        "InvalidDisplayException", "CalledFromWrongThreadException", "BadParcelableException", "TransactionTooLargeException",
        "DeadObjectException", "DeadSystemException", "RemoteServiceException", "CannotDeliverBroadcastException",
        "ForegroundServiceDidNotStartInTimeException", "ForegroundServiceStartNotAllowedException", "CrashedByAdbException",
        "HostException", "NotFoundException", "InflateException", "OutOfResourcesException", "RejectedExecutionException", "TimeoutException",
    )

    private fun shortName(t: Throwable) = t.javaClass.name.substringAfterLast('.').substringAfterLast('$')

    /** Il messaggio di [t] ripulito; quello di una causa citata dentro segue la regola della causa. */
    internal fun message(t: Throwable, depth: Int = 0): String {
        val raw = t.message ?: return ""
        if (shortName(t) !in SAFE_MESSAGE) return HIDDEN
        val cause = t.cause?.takeIf { it !== t && depth < MAX_CAUSES }
        val inner = cause?.message
        if (inner.isNullOrBlank() || inner !in raw) return cleanMessage(raw)
        return raw.split(inner).joinToString(message(cause, depth + 1)) { cleanMessage(it) }.take(MAX_MESSAGE)
    }

    /** Errore, cause e righe del codice, con un tetto: una ricorsione infinita ne ha migliaia. */
    fun error(t: Throwable): String = buildString {
        var e: Throwable? = t
        var n = 0
        while (e != null && n < MAX_CAUSES) {
            if (n > 0) append("Causato da: ")
            append(e.javaClass.name)
            message(e).takeIf { it.isNotEmpty() }?.let { append(": ").append(it) }
            append('\n')
            val st = e.stackTrace
            val cut = st.size > FRAMES_TOP + FRAMES_END
            for (i in st.indices) {
                if (cut && i == FRAMES_TOP) append("    … altre ${st.size - FRAMES_TOP - FRAMES_END} righe\n")
                if (cut && i in FRAMES_TOP until st.size - FRAMES_END) continue
                append("    at ").append(st[i]).append('\n')
            }
            e = e.cause.takeIf { it !== e }
            n++
        }
    }

    /** Uguale per lo stesso errore nello stesso punto: serve a non tenerne venti copie. */
    fun signature(t: Throwable): String {
        var root = t
        var n = 0
        while (n++ < MAX_CAUSES) root = root.cause?.takeIf { it !== root } ?: break
        val at = root.stackTrace.firstOrNull { it.className.startsWith("dev.openboxauto") } ?: root.stackTrace.firstOrNull()
        return signature("${root.javaClass.name} $at")
    }

    fun signature(text: String): String = "%08x".format(text.hashCode())

    // ---- blocchi (ANR) ----

    private const val MAX_TRACE = 60

    /**
     * Dalla traccia che Android salva per un blocco, il thread principale e quello che tiene il blocco che sta
     * aspettando. Il resto (centinaia di thread) non serve.
     */
    fun anrThreads(trace: Sequence<String>): String {
        val threads = LinkedHashMap<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (l in trace) {
            when {
                l.startsWith("\"") -> current = mutableListOf(l).also { threads[TID.find(l)?.groupValues?.get(1) ?: "x${threads.size}"] = it }
                l.isBlank() -> current = null
                current != null && current.size < MAX_TRACE && FRAME.containsMatchIn(l) -> current.add(l)
            }
        }
        val main = threads.values.firstOrNull { it[0].startsWith("\"main\"") } ?: return ""
        val holder = main.firstNotNullOfOrNull { HELD.find(it) }?.let { threads[it.groupValues[1]] }?.takeIf { it !== main }
        return listOfNotNull(main, holder).joinToString("\n") { t ->
            val head = t[0].substringAfter('"').substringBefore('"')
            "Thread $head:\n" + t.drop(1).joinToString("") { "    ${it.trim()}\n" }
        }
    }

    private val TID = Regex("\\btid=(\\d+)")
    private val HELD = Regex("held by thread (\\d+)")
    private val FRAME = Regex("^\\s+(?:at |- |native: )")
}
