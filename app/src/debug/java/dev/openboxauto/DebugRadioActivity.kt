package dev.openboxauto

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioDirectory
import dev.openboxauto.radio.RadioPrefs
import dev.openboxauto.radio.Station

/**
 * Prove della radio, solo debug:
 * `am start --display 0 -n dev.openboxauto/.DebugRadioActivity --ei giro 60 [--ei da 0] [--ez hls true]` suona una dopo
 * l'altra le stazioni del paese scelto e scrive nel log quali partono e in quanto tempo. `--es nome "deejay"` ne suona una,
 * `--es rotta http://…` prova un indirizzo qualunque, `--es fai pausa|play|avanti|indietro|spegni` un comando.
 * `--es stile vinyl` lo stile di scheda e pagina, `--es misura 2x2` la misura della scheda.
 */
class DebugRadioActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra("nome")?.let { Radio.playNamed(it) }
        intent.getStringExtra("rotta")?.let { Radio.play(Station("prova", "Radio di prova", it)) }
        when (intent.getStringExtra("fai")) {
            "pausa" -> Radio.pause()
            "play" -> Radio.resume()
            "avanti" -> Radio.step(1)
            "indietro" -> Radio.step(-1)
            "prova" -> RadioDirectory.lists(this, RadioPrefs.country(this)) { l -> dev.openboxauto.radio.RadioCheck.start(this, l?.all.orEmpty().let { a -> intent.getIntExtra("n", 0).let { n -> if (n > 0) a.take(n) else a } }) {} }
            "loghi" -> RadioDirectory.lists(this, RadioPrefs.country(this)) { l ->
                val from = intent.getIntExtra("da", 0)
                l?.all.orEmpty().drop(from).take(intent.getIntExtra("n", 200)).forEach { dev.openboxauto.radio.Radio.art(it) {} }
            }
            "pagina" -> startActivity(Radio.openPage(this))
            "ferma" -> dev.openboxauto.radio.RadioCheck.stop()
            "spegni" -> Radio.stop("prova")
        }
        intent.getStringExtra("stile")?.let { dev.openboxauto.car.RadioStyle.set(this, false, it); dev.openboxauto.car.RadioStyle.set(this, true, it) }
        intent.getStringExtra("misura")?.let { dev.openboxauto.car.RadioSize.set(this, it) }
        val n = intent.getIntExtra("giro", 0)
        val hls = intent.getBooleanExtra("hls", false)
        if (n > 0) RadioDirectory.lists(this, RadioPrefs.country(this)) { l ->
            tour(l?.all.orEmpty().filter { !hls || it.hls }.drop(intent.getIntExtra("da", 0)).take(n))
        }
        finish()
    }

    private fun tour(list: List<Station>) {
        val h = Handler(Looper.getMainLooper())
        var ok = 0
        fun next(i: Int) {
            val s = list.getOrNull(i)
            if (s == null) { Radio.stop("fine giro"); Diag.log("Giro radio: $ok su ${list.size}"); return }
            val t0 = SystemClock.elapsedRealtime()
            Radio.play(s, list)
            fun look() {
                val ms = SystemClock.elapsedRealtime() - t0
                when {
                    Radio.state == Radio.State.PLAYING -> { ok++; Diag.log("Giro radio $i ok ${ms} ms ${s.name}"); h.postDelayed({ next(i + 1) }, 300) }
                    ms > 9_000 || Radio.state != Radio.State.CONNECTING -> { Diag.log("Giro radio $i NO ${s.name} ${s.codec} hls=${s.hls} ${s.url}"); next(i + 1) }
                    else -> h.postDelayed({ look() }, 100)
                }
            }
            h.postDelayed({ look() }, 100)
        }
        next(0)
    }
}
