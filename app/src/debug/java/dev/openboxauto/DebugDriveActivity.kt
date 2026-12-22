package dev.openboxauto

import android.app.Activity
import android.os.Bundle

/**
 * Solo build di debug: velocita' finta per provare "Mostra video in movimento" da fermi.
 *
 * adb shell am start -n dev.openboxauto/.DebugDriveActivity --ei kmh 50   (in movimento)
 * adb shell am start -n dev.openboxauto/.DebugDriveActivity --ei kmh 0    (fermi)
 * adb shell am start -n dev.openboxauto/.DebugDriveActivity --ei kmh -1   (torna al GPS)
 * --ez video true|false   imposta anche l'interruttore
 * --ez park true          come se l'auto si fosse appena scollegata (salva il parcheggio)
 * --ez route true|false   con la velocita' finta anche un percorso finto per la scheda Viaggio
 *                         (una posizione al secondo; ogni 20 una imprecisa, ogni 30 un salto)
 * --ez miles true|false   miglia e mph nelle schede Viaggio e Velocita' anche fuori da US/GB
 *                         (vale alla prossima apertura del cruscotto)
 * --es speed_style arc|needle|car|digital|led|tape|sign|sport|neon|retro   stile del tachimetro
 * --es battery_style ring|liquid|cell|bar|segments|number   stile della batteria
 * --es weather_style sky|big|chart|hours|minimal   stile della scheda Meteo
 * --es media_style classic|cover|vinyl|bars|minimal   stile della scheda Musica
 * --es trip_style classic|tiles|odometer|ring|bars   stile della scheda Viaggio
 * --es agenda_style list|next|timeline|days|tiles   stile della scheda Agenda
 * --ez agenda_demo true|false   impegni finti al posto del calendario (insieme a agenda_style
 *                               perche' la scheda si ricostruisca subito)
 * --es parking_style classic|compass|radar|sign|walk   stile della scheda Parcheggio
 * --es park_lat 41.90 --es park_lng 12.49   sposta il posto salvato dell'auto (per vedere frecce
 *                         e distanze; annotare prima i valori veri per rimetterli)
 * --es status_style list|tiles|quick|gauges|lights   stile della scheda Stato
 * --es favorites_size 1x|2x|3x|2xv|3xv|left|right|top|bottom   misura della scheda Preferiti
 * --es favorites_style classic|icons|bubbles|tiles|dock   stile delle app nella scheda Preferiti
 * --es destinations_style buttons|list|round|signs|hero   stile della scheda Destinazioni
 * --es nav_style classic|banner|ring|road|hud   stile della scheda Navigazione
 * --es obd_card_style classic|gauges|bars|digital|lights   stile della scheda OBD
 * --es layout_mode scroll|pages   cruscotto dell'auto a scorrimento o a pagine
 * --ez large_panes true|false   «Riquadri grandi» (vale subito, come dalle impostazioni)
 * --es car_widgets "clock,media,favorites"   schede accese sull'auto, nell'ordine (per le
 *                         schermate senza dati personali; annotare prima l'elenco vero per rimetterlo)
 * --es clock_style digital|seconds|analog|minimal|flip|rings|stacked|segment|neon   stile della scheda Ora
 *                         (senza portare in primo piano le impostazioni sul telefono)
 */
class DebugDriveActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val e = LauncherPrefs.prefs(this).edit()
        if (intent.hasExtra("kmh")) e.putInt(DrivingPrefs.KEY_SIM_KMH, intent.getIntExtra("kmh", -1))
        if (intent.hasExtra("route")) e.putBoolean(DrivingPrefs.KEY_SIM_ROUTE, intent.getBooleanExtra("route", false))
        if (intent.hasExtra("miles")) e.putBoolean(DrivingPrefs.KEY_SIM_MILES, intent.getBooleanExtra("miles", false))
        e.apply()
        if (intent.hasExtra("video")) DrivingPrefs.setVideoInMotion(this, intent.getBooleanExtra("video", true))
        // --ez night true/false: come se l'auto passasse a notte/giorno (lo riscrive l'auto al prossimo cambio).
        if (intent.hasExtra("night")) dev.openboxauto.car.CarTheme.setCarNight(this, intent.getBooleanExtra("night", false))
        if (intent.getBooleanExtra("park", false)) Parking.captureNow(this)
        intent.getStringExtra("speed_style")?.let { dev.openboxauto.car.SpeedStyle.set(this, it) }
        intent.getStringExtra("battery_style")?.let { dev.openboxauto.car.BatteryStyle.set(this, it) }
        intent.getStringExtra("weather_style")?.let { dev.openboxauto.car.WeatherStyle.set(this, it) }
        intent.getStringExtra("clock_style")?.let { dev.openboxauto.car.ClockStyle.set(this, it) }
        intent.getStringExtra("media_style")?.let { dev.openboxauto.car.MediaStyle.set(this, it) }
        intent.getStringExtra("trip_style")?.let { dev.openboxauto.car.TripStyle.set(this, it) }
        if (intent.hasExtra("agenda_demo"))
            LauncherPrefs.prefs(this).edit().putBoolean(dev.openboxauto.Agenda.DEMO_KEY, intent.getBooleanExtra("agenda_demo", false)).apply()
        if (intent.hasExtra("park_lat") && intent.hasExtra("park_lng")) LauncherPrefs.prefs(this).edit()
            .putString("park_lat", intent.getStringExtra("park_lat")).putString("park_lng", intent.getStringExtra("park_lng")).apply()
        intent.getStringExtra("status_style")?.let { dev.openboxauto.car.StatusStyle.set(this, it) }
        intent.getStringExtra("parking_style")?.let { dev.openboxauto.car.ParkingStyle.set(this, it) }
        intent.getStringExtra("agenda_style")?.let { dev.openboxauto.car.AgendaStyle.set(this, it) }
        intent.getStringExtra("favorites_size")?.let { dev.openboxauto.car.FavoritesSize.set(this, it) }
        intent.getStringExtra("favorites_style")?.let { dev.openboxauto.car.FavoritesStyle.set(this, it) }
        intent.getStringExtra("destinations_style")?.let { dev.openboxauto.car.DestinationsStyle.set(this, it) }
        intent.getStringExtra("nav_style")?.let { dev.openboxauto.car.NavStyle.set(this, it) }
        intent.getStringExtra("obd_card_style")?.let { dev.openboxauto.car.ObdCardStyle.set(this, it) }
        intent.getStringExtra("layout_mode")?.let { WidgetPrefs.setCarMode(this, it) }
        intent.getStringExtra("car_widgets")?.let { WidgetPrefs.setEnabled(this, it.split(",").map { id -> id.trim() }.filter { id -> id.isNotEmpty() }) }
        if (intent.hasExtra("large_panes")) dev.openboxauto.car.RenderScale.setLarge(this, intent.getBooleanExtra("large_panes", false))
        finish()
    }
}
