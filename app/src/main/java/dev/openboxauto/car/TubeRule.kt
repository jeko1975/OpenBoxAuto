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
 */
class TubeRule {

    private var before: TubeScreen? = null
    private var last: ViewDump.Box? = null
    private var done = true

    /** Un tocco nel riquadro. Se quello di prima aspettava ancora il video, vale com'era prima di quello. */
    fun tap() {
        if (done) before = null
        done = false
        last = null
    }

    /** Uscito dal video, o finito di guardare. */
    fun stop() {
        done = true
        before = null
        last = null
    }

    /** Com'e' YouTube adesso; true = va ingrandito. Il primo dopo un tocco e' il punto di partenza. */
    fun seen(now: TubeScreen): Boolean {
        val b = before ?: run { before = now; return false }
        if (done) return false
        val chosen = when (b.state) {
            TubeScreen.Player.NONE, TubeScreen.Player.MINI -> true
            else -> b.title != null && now.title != null && now.title != b.title
        }
        // Mentre la pagina si apre il video si sposta ancora: si aspetta che stia fermo.
        val still = now.player != null && now.player == last
        last = now.player
        if (!still || !chosen) return false
        // Partito gia' grande: se poi si esce dallo schermo intero, quel tocco non deve rimettercelo.
        if (now.state == TubeScreen.Player.FULL || now.state == TubeScreen.Player.WIDE) stop()
        return now.state == TubeScreen.Player.SMALL
    }
}
