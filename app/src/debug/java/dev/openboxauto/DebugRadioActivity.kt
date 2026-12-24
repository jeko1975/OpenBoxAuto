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
 * `--es rotta http://…` prova un indirizzo qualunque, `--es fai pausa|play|avanti|indietro|indietro30|diretta|stato|auto_via|auto_torna|spegni` un comando.
 * `--es stile vinyl` lo stile di scheda e pagina, `--es misura 2x2` la misura della scheda, `--ei tiene 40` la memoria in secondi (0 = quella vera),
 * `--es altra http://…` fa suonare altro insieme ("" lo ferma).
 */
class DebugRadioActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra("nome")?.let { Radio.playNamed(it) }
        intent.getIntExtra("tiene", -1).let { if (it >= 0) Radio.testSpan = it * 1000L }
        intent.getStringExtra("rotta")?.let { Radio.play(Station("prova", "Radio di prova", it, hls = it.endsWith(".m3u8"),
            country = "ZZ", codec = "MP3", bitrate = 128, site = "prova.it")) }
        // Una versione leggera finta della radio di prova.
        intent.getStringExtra("leggera")?.let { u -> dev.openboxauto.radio.RadioLight.fake(this, u) }
        intent.getStringExtra("altra")?.let { other(it) }
        when (intent.getStringExtra("fai")) {
            "pausa" -> Radio.pause()
            "play" -> Radio.resume()
            "avanti" -> Radio.step(1)
            "indietro30" -> Radio.rewind()
            "diretta" -> Radio.goLive()
            "stato" -> Radio.debug()
            // Come se Android Auto si scollegasse e tornasse: il DHU non lo fa a comando.
            "auto_via" -> dev.openboxauto.radio.RadioResume.onConnection(false)
            "auto_torna" -> dev.openboxauto.radio.RadioResume.onConnection(true)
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

    /** Un lettore che non c'entra con la radio, come se suonasse un'altra app; "" lo ferma. */
    private fun other(url: String) {
        val audio = getSystemService(android.media.AudioManager::class.java)
        val asks = music?.second ?: android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN).setOnAudioFocusChangeListener { }.build()
        music?.first?.release()
        music = null
        if (url.isEmpty()) { audio.abandonAudioFocusRequest(asks); return }
        audio.requestAudioFocus(asks)
        music = android.media.MediaPlayer().apply { setDataSource(url); setOnPreparedListener { it.start(); Diag.log("Radio, prova: suona altro") }; prepareAsync() } to asks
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

    private companion object { var music: Pair<android.media.MediaPlayer, android.media.AudioFocusRequest>? = null }
}
