package dev.openboxauto.car

import android.content.Context
import android.os.Handler
import android.os.Looper
import dev.openboxauto.Destinations
import dev.openboxauto.Navigators
import dev.openboxauto.Parking
import dev.openboxauto.R
import dev.openboxauto.drive.RouteWeather
import dev.openboxauto.obd.FuelPrefs
import dev.openboxauto.obd.FuelPrices
import dev.openboxauto.obd.FuelStop
import dev.openboxauto.obd.FuelStops
import dev.openboxauto.radio.Radio
import dev.openboxauto.radio.RadioDirectory
import dev.openboxauto.radio.RadioPrefs
import dev.openboxauto.radio.RadioRules
import dev.openboxauto.radio.RadioVoice
import dev.openboxauto.radio.Station
import dev.openboxauto.tr

/**
 * I comandi vocali che usano le altre funzioni dell'app: radio, destinazioni, distributori e parcheggio. Fanno quello che
 * fa il tocco sulla scheda, anche se la scheda e' spenta. La risposta si vede e si sente ([tell]); quando parte una radio
 * si vede soltanto, che a rispondere e' lei. Solo thread principale.
 */
internal class VoiceTasks(private val context: Context, private val actions: VoiceCommands.Actions) {

    /** Comando numero: una ricerca finita dopo un altro comando non vale piu'. */
    private var turn = 0
    fun forget() { turn++; main.removeCallbacks(loading) }

    private val main = Handler(Looper.getMainLooper())
    private val loading = Runnable { actions.notify(tr(R.string.radio_loading)) }

    private fun tell(text: String) {
        actions.notify(text)
        CarVoice.say(context, text)
    }

    /** Verso un posto, nel riquadro attivo; lo dice solo se parte davvero. */
    private fun go(args: List<String>, text: String) = tell(if (actions.start(args)) text else tr(R.string.voice_not_ready))

    // ---- radio ----

    /** Preferite e ultima ascoltata: fra queste si cerca per prime. */
    fun stations(): List<Station> = (RadioPrefs.favorites(context) + listOfNotNull(RadioPrefs.last(context))).distinctBy { it.id }

    private fun openTuner() = actions.openApp(null, CarRadioActivity.COMPONENT, tr(R.string.radio_name), quiet = true)

    fun play(s: Station) {
        val fav = RadioPrefs.favorites(context)
        actions.notify(tr(R.string.voice_radio_play, s.name))
        Radio.play(s, if (fav.any { it.id == s.id }) fav else emptyList())
    }

    fun radioOn() {
        if (Radio.resume()) { Radio.station?.let { actions.notify(tr(R.string.voice_radio_play, it.name)) }; return }
        openTuner()
        tell(tr(R.string.voice_radio_which))
    }

    fun radioOff(close: Boolean) {
        val idle = Radio.state == Radio.State.OFF || (!close && !Radio.on)
        if (close) Radio.stop("a voce") else Radio.pause()
        actions.notify(tr(if (idle) R.string.voice_radio_idle else R.string.voice_radio_stopped))
    }

    fun radioStep(by: Int) {
        val before = Radio.station?.id ?: RadioPrefs.last(context)?.id
        Radio.step(by)
        val now = Radio.station
        if (now == null || now.id == before) tell(tr(R.string.voice_radio_alone)) else actions.notify(tr(R.string.voice_radio_play, now.name))
    }

    /** Cerca fra le proprie e nell'elenco dei paesi scelti; [free] se nessuna ha quel nome e poteva essere altro. */
    fun find(c: VoiceCommand.FindStation, free: () -> Unit) {
        val mine = stations()
        if (!c.everywhere) return found(RadioVoice.choose(c.names, mine, null, c.sure), mine, true, c.sure, free)
        val mineNow = turn
        // Senza aver sentito «radio» non si scarica un elenco per una frase che forse e' per l'assistente.
        // «Carico…» solo se c'e' da aspettare: di solito l'elenco e' gia' sul telefono e il messaggio che conta e' la risposta.
        if (c.sure) main.postDelayed(loading, SLOW_MS)
        RadioDirectory.among(context, RadioPrefs.countries(context).sortedByDescending { it == RadioPrefs.country(context) }, download = c.sure, { all ->
            // Le mute per ultime: si riprovano solo se il nome e' il loro.
            val good = all?.filterNot(dev.openboxauto.radio.RadioHealth::muted)
            val pick = RadioVoice.choose(c.names, mine, good, c.sure).takeIf { it != RadioVoice.None } ?: RadioVoice.choose(c.names, mine, all, c.sure)
            Triple(pick, (pick as? RadioVoice.One)?.let { queue(it.station, good.orEmpty()) }.orEmpty(), all != null)
        }) { r ->
            if (mineNow != turn) return@among
            main.removeCallbacks(loading)
            found(r?.first ?: RadioVoice.None, r?.second.orEmpty(), r?.third == true, c.sure, free)
        }
    }

    /** Per «avanti» e «indietro»: le radio con quel nome, come dalla ricerca; se e' sola, tutto l'elenco. */
    private fun queue(s: Station, all: List<Station>): List<Station> =
        RadioRules.filter(all, s.name).takeIf { l -> l.size > 1 && l.any { it.id == s.id } } ?: all.takeIf { l -> l.any { it.id == s.id } }.orEmpty()

    private fun found(p: RadioVoice.Pick, from: List<Station>, listed: Boolean, sure: Boolean, free: () -> Unit) {
        when (p) {
            is RadioVoice.One -> if (RadioPrefs.isFavorite(context, p.station)) play(p.station) else {
                actions.notify(tr(R.string.voice_radio_play, p.station.name))
                Radio.play(p.station, from)
            }
            is RadioVoice.Several -> {
                openTuner()
                tell(tr(R.string.voice_radio_several, p.stations.take(3).joinToString { it.name }))
            }
            RadioVoice.None -> if (!sure) free() else {
                openTuner()
                tell(tr(if (listed) R.string.radio_none else R.string.radio_no_update))
            }
        }
    }

    // ---- strada ----

    fun places(): List<VoicePlace> = Destinations.all(context).map { VoicePlace(it.id, listOfNotNull(Destinations.ownLabel(context, it.id))) }

    fun goTo(id: String) {
        val p = Destinations.all(context).firstOrNull { it.id == id } ?: return
        if (p.address.isBlank()) return tell(tr(R.string.voice_no_address, p.label))
        RouteWeather.destination(p.address)
        go(Navigators.amArgs(context, p.address), tr(R.string.voice_to, p.label))
    }

    fun fuel(cheapest: Boolean) {
        FuelPrices.refreshIfDue(context)
        val mine = turn
        FuelStops.find(context, cheapest) { r ->
            if (mine != turn) return@find
            val s = r.stops.firstOrNull()
            when {
                s != null -> {
                    RouteWeather.destination(s.station.lat, s.station.lon)
                    go(Navigators.amArgs(context, s.station.lat, s.station.lon), describe(s))
                }
                // I prezzi si scaricano solo per la scheda.
                r.status in NO_PRICES && !FuelStops.cardEnabled(context) -> tell(tr(R.string.voice_fuel_card))
                else -> tell(FuelStopsCard.problem(context, r, phone = false))
            }
        }
    }

    private fun describe(s: FuelStop): String = listOfNotNull(
        tr(R.string.voice_fuel, s.station.brand, FuelPrefs.money(s.offer.price, true, 3), FuelStopsCard.distance(context, s.km)),
        tr(R.string.stations_highway).takeIf { s.station.highway },
        if (s.old) tr(R.string.voice_fuel_old, s.ageDays.toInt()) else null,
    ).joinToString()

    // ---- parcheggio ----

    fun findCar() {
        val spot = Parking.get(context) ?: return tell(tr(R.string.park_none) + ". " + tr(R.string.park_none_hint))
        go(Parking.walkAmArgs(context, spot), spot.address?.let { tr(R.string.voice_car_at, it) } ?: tr(R.string.voice_car))
    }

    /** A mano non si puo': si salva scollegando l'auto, e lo si dice. */
    fun saveParking() = tell(tr(R.string.park_none_hint))

    private companion object {
        const val SLOW_MS = 1_500L
        val NO_PRICES = setOf(FuelStops.Status.NO_DATA, FuelStops.Status.NO_NETWORK)
    }
}
