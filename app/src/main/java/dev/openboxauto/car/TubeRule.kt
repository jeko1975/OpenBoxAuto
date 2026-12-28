package dev.openboxauto.car

/** YouTube in un riquadro, com'e' in un certo momento. */
data class TubeScreen(val player: ViewDump.Box?, val window: ViewDump.Box?, val title: String?) {

    enum class Player {
        /** Nessun video aperto (elenchi, ricerca, Short). */
        NONE,
        /** La miniatura in basso, mentre si guarda altro. */
        MINI,
        /** La pagina del video con altro di lato: ingrandendolo si vede piu' grande. */
        SMALL,
        /** Gia' largo quanto il riquadro (schermo diviso): a schermo intero avrebbe solo le bande nere. */
        WIDE,
        FULL,
    }

    val state: Player get() {
        val w = window?.takeIf { it.width > 0 && it.height > 0 } ?: return Player.NONE
        val p = player?.takeIf { it.width > 0 && it.height > 0 } ?: return Player.NONE
        return when {
            p.width >= w.width * 0.95 -> if (p.height >= w.height * 0.95) Player.FULL else Player.WIDE
            p.width >= w.width * 0.4 && p.top - w.top <= w.height * 0.2 -> Player.SMALL
            else -> Player.MINI
        }
    }

    /** Per passare dal servizio all'app: una riga. */
    fun pack(): String = listOf(player.text(), window.text(), title.orEmpty()).joinToString("|")

    private fun ViewDump.Box?.text() = this?.let { "$left,$top,$right,$bottom" }.orEmpty()

    companion object {
        const val PACKAGE = "com.google.android.youtube"
        private const val PLAYER = "watch_player"

        fun parse(views: Sequence<String>, sessions: Sequence<String>): TubeScreen {
            val v = ViewDump.find(views, setOf(PLAYER))
            return TubeScreen(v[PLAYER], v[ViewDump.ROOT], title(sessions))
        }

        /** Il titolo di cio' che YouTube suona, da `dumpsys media_session`: cambia quando si sceglie un altro video. */
        fun title(lines: Sequence<String>): String? {
            var mine = false
            for (line in lines) {
                val l = line.trim()
                if (l.startsWith("package=")) mine = l.substringAfter('=') == PACKAGE
                if (mine && l.startsWith("metadata:")) return l.substringAfter("description=", "").takeIf { it.isNotBlank() && it != "null" }
            }
            return null
        }

        fun unpack(text: String?): TubeScreen? {
            val p = text?.split('|', limit = 3)?.takeIf { it.size == 3 } ?: return null
            fun box(s: String) = s.split(',').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 }?.let { (l, t, r, b) -> ViewDump.Box(l, t, r, b) }
            return TubeScreen(box(p[0]), box(p[1]), p[2].ifEmpty { null })
        }
    }
}

/**
 * Quando un video va portato a schermo intero: dopo un tocco che ne apre uno (prima non c'era, o era la miniatura) o che ne
 * sceglie un altro dai consigli. Chi esce dallo schermo intero resta nella pagina: li' un tocco che non cambia video non conta.
 *
 * Nello schermo diviso il video e' gia' largo quanto il riquadro e resta com'e': torna a schermo intero quando il riquadro si
 * allarga ([widened]), ogni volta, finche' chi guida non ne esce ([big]).
 */
class TubeRule {

    private var before: TubeScreen? = null
    private var last: ViewDump.Box? = null
    private var done = true
    /** Il video aperto va visto grande: e' stato scelto, o messo a schermo intero, e nessuno ne e' uscito. */
    private var big = false
    private var wider = false

    /** Un tocco nel riquadro. Se quello di prima aspettava ancora il video, vale com'era prima di quello. */
    fun tap() {
        if (done) before = null
        done = false
        last = null
        wider = false
    }

    /** Finito di guardare. */
    fun stop() {
        done = true
        before = null
        last = null
        wider = false
    }

    /** Indietro, o un'altra app: chi esce dal video non ci torna da solo, nemmeno allargando il riquadro. */
    fun leave() {
        stop()
        big = false
    }

    /** Com'e' rimasto dopo uno scorrimento: col dito si esce dallo schermo intero (in giu') e ci si torna (in su). */
    fun rest(now: TubeScreen) {
        if (now.state != TubeScreen.Player.WIDE) big = now.state == TubeScreen.Player.FULL
    }

    /** Il riquadro ha cambiato larghezza. False = nessun video da vedere grande: niente da guardare. */
    fun widened(): Boolean {
        stop()
        if (!big) return false
        done = false
        wider = true
        return true
    }

    /** Com'e' YouTube adesso; true = va ingrandito. Il primo dopo un tocco e' il punto di partenza. */
    fun seen(now: TubeScreen): Boolean {
        val b = before ?: run { before = now; return false }
        if (done) return false
        val chosen = wider || when (b.state) {
            TubeScreen.Player.NONE, TubeScreen.Player.MINI -> true
            else -> b.title != null && now.title != null && now.title != b.title
        }
        // Mentre la pagina si apre il video si sposta ancora: si aspetta che stia fermo.
        val still = now.player != null && now.player == last
        last = now.player
        if (!still) return false
        // Col pulsante del video: chi esce lo tiene piccolo anche se poi il riquadro si allarga.
        if (!chosen) {
            if (b.state == TubeScreen.Player.FULL || now.state == TubeScreen.Player.FULL) big = now.state == TubeScreen.Player.FULL
            return false
        }
        // Appena allargato YouTube puo' essere ancora disposto come prima: si continua a guardare.
        if (wider && now.state == TubeScreen.Player.WIDE) return false
        big = now.state != TubeScreen.Player.MINI
        // Partito gia' grande: se poi si esce dallo schermo intero, quel tocco non deve rimettercelo.
        if (now.state == TubeScreen.Player.FULL || now.state == TubeScreen.Player.WIDE) stop()
        return now.state == TubeScreen.Player.SMALL
    }
}
