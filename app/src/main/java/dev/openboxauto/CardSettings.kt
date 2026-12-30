package dev.openboxauto

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.text.InputType
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import dev.openboxauto.car.CarDashboardActivity
import dev.openboxauto.car.CarWidgetHost
import dev.openboxauto.car.PhoneDashboardActivity
import dev.openboxauto.car.BatteryStyle
import dev.openboxauto.car.AgendaStyle
import dev.openboxauto.car.ClockStyle
import dev.openboxauto.car.FavoritesSize
import dev.openboxauto.car.MediaStyle
import dev.openboxauto.car.ParkingStyle
import dev.openboxauto.car.StatusStyle
import dev.openboxauto.car.TripStyle
import dev.openboxauto.car.SpeedStyle
import dev.openboxauto.car.RadioSize
import dev.openboxauto.car.RadioStyle
import dev.openboxauto.car.StylePicker
import dev.openboxauto.car.StylePreviews
import dev.openboxauto.car.WeatherStyle

/**
 * Impostazioni di una scheda, aperte tenendola premuta sulla dashboard del telefono o con ⚙
 * nell'elenco dei widget (per quelle dell'auto: Android Auto non passa la pressione prolungata).
 *
 * Widget Android: la loro schermata di configurazione, se il widget ne ha una.
 * Schede nostre: Ora → stile; Destinazioni → indirizzi; Musica → accesso alle notifiche se
 * manca, altrimenti stile;
 * Agenda → permesso del calendario se manca, altrimenti stile; Meteo, Velocita' e Viaggio →
 * permesso di posizione se manca, altrimenti stile della scheda;
 * Parcheggio → permesso di posizione se manca, altrimenti stile (e, col posto salvato, cancellarlo);
 * Preferiti → scelta delle app o della misura; Telefono → stile della batteria; Stato → stile.
 */
object CardSettings {

    /** Richiesta per la riconfigurazione di un widget gia' presente (il risultato non conta). */
    const val REQ_RECONFIGURE = 0x0C0F

    private fun granted(a: Activity, p: String) = a.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun label(a: Activity, key: String): String {
        val awId = WidgetPrefs.androidId(key)
        if (awId != null) return CarWidgetHost.info(a, awId)?.let { CarWidgetHost.describe(a, it) } ?: a.getString(R.string.dash_widget_android)
        return WidgetPrefs.all.firstOrNull { it.id == key }?.label ?: key
    }

    /** Testo della voce "Configura" (null = nessuna impostazione). */
    fun settingsLabel(a: Activity, key: String): String? {
        val awId = WidgetPrefs.androidId(key)
        if (awId != null) return if (CarWidgetHost.info(a, awId)?.configure != null) a.getString(R.string.dash_set_configure_widget) else null
        return when (key) {
            "clock" -> a.getString(R.string.dash_set_clock_style)
            "phone" -> a.getString(R.string.dash_set_battery_style)
            "nav" -> a.getString(R.string.dash_set_destinations_card)
            "favorites" -> a.getString(R.string.dash_set_favorites_card)
            "media" -> a.getString(if (MediaListener.isEnabled(a)) R.string.dash_set_music_card else R.string.dash_set_music_access)
            "navinfo" -> a.getString(if (MediaListener.isEnabled(a)) R.string.dash_set_nav_style else R.string.dash_set_notif_access)
            "calendar" -> a.getString(if (granted(a, Manifest.permission.READ_CALENDAR)) R.string.dash_set_agenda_style else R.string.dash_set_calendar)
            "trip" -> a.getString(if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) R.string.dash_set_trip_style else R.string.dash_set_location)
            "weather" -> a.getString(if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) R.string.dash_set_weather_style else R.string.dash_set_location)
            "speed" -> a.getString(if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) R.string.dash_set_speed_style else R.string.dash_set_location)
            "parking" -> a.getString(if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) R.string.dash_set_parking_style
                else R.string.dash_set_location)
            "obd" -> a.getString(R.string.obd_set_card)
            "fuel" -> a.getString(R.string.fuel_set_card)
            "stations" -> a.getString(if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) R.string.stations_set_card else R.string.dash_set_location)
            "radio" -> a.getString(R.string.radio_set)
            WidgetPrefs.SMART_HOME -> a.getString(R.string.smart_set_card)
            WidgetPrefs.CALLS -> a.getString(if (onCar(a)) R.string.calls_set_style else R.string.calls_set_card)
            "status" -> a.getString(R.string.dash_set_status_style)
            else -> null
        }
    }

    /** Apre le impostazioni della scheda; false se non ne ha. */
    fun open(a: Activity, key: String, onChanged: () -> Unit = {}): Boolean {
        if (settingsLabel(a, key) == null) return false
        val awId = WidgetPrefs.androidId(key)
        if (awId != null) {
            runCatching {
                CarWidgetHost.host(a).startAppWidgetConfigureActivityForResult(a, awId, 0, REQ_RECONFIGURE, null)
            }.onFailure {
                Diag.error("configurazione del widget", it)
                Toast.makeText(a, a.getString(R.string.dash_set_widget_no_config), Toast.LENGTH_SHORT).show()
            }
            return true
        }
        when (key) {
            "clock" -> chooseClock(a) { onChanged() }
            "phone" -> chooseBattery(a) { onChanged() }
            "nav" -> chooseDestination(a, onChanged)
            "favorites" -> favoritesMenu(a, onApps = {
                a.startActivity(Intent(a, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_CHOOSE_FAVORITES, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }, onChanged = onChanged)
            "media" -> if (MediaListener.isEnabled(a)) mediaMenu(a, onChanged)
            else a.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            "navinfo" -> if (MediaListener.isEnabled(a)) chooseNavStyle(a) { onChanged() }
            else a.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            "calendar" -> if (granted(a, Manifest.permission.READ_CALENDAR)) chooseAgenda(a) { onChanged() }
            else a.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 4)
            "speed" -> if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) chooseSpeed(a) { onChanged() }
            else a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            "weather" -> if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) chooseWeather(a) { onChanged() }
            else a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            "trip" -> if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) chooseTrip(a) { onChanged() }
            else a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            "parking" -> if (!granted(a, Manifest.permission.ACCESS_FINE_LOCATION))
                a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            // Col posto salvato si sceglie fra lo stile e la cancellazione; senza, subito lo stile.
            else if (Parking.get(a) == null) chooseParking(a) { onChanged() }
            else AlertDialog.Builder(a)
                .setItems(arrayOf(a.getString(R.string.dash_set_parking_style), a.getString(R.string.park_clear))) { _, which ->
                    if (which == 0) chooseParking(a) { onChanged() } else confirmParkingClear(a, onChanged)
                }
                .show()
            "obd" -> a.startActivity(Intent(a, ObdSettingsActivity::class.java))
            "fuel" -> fuelMenu(a, onChanged)
            "stations" -> if (granted(a, Manifest.permission.ACCESS_FINE_LOCATION)) stationsMenu(a, onChanged)
            else a.requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION), 2)
            "radio" -> chooseRadioCountry(a) { onChanged() }
            // Gli indirizzi si scrivono sul telefono: la finestra non si vede sullo schermo dell'auto (FLAG_SECURE).
            WidgetPrefs.SMART_HOME -> if (a is CarDashboardActivity && a !is PhoneDashboardActivity)
                Toast.makeText(a, a.getString(R.string.smart_empty_car), Toast.LENGTH_LONG).show()
            else a.startActivity(Intent(a, SmartHomeActivity::class.java))
            // I contatti si scelgono sul telefono; sull'auto solo lo stile.
            WidgetPrefs.CALLS -> if (onCar(a)) chooseCalls(a) { onChanged() } else a.startActivity(Intent(a, CallsActivity::class.java))
            "status" -> chooseStatus(a) { onChanged() }
        }
        return true
    }

    /**
     * Menu della pressione prolungata (o della modalita' Modifica sull'auto): Configura (se
     * c'e'), Togli dalla dashboard e, sul telefono, Scegli e ordina le schede.
     * [custom] puo' prendersi la configurazione di una scheda (true = fatto).
     */
    fun menu(a: Activity, key: String, phone: Boolean, onChanged: () -> Unit, custom: (String) -> Boolean = { false }) {
        val settings = settingsLabel(a, key)
        // Sull'auto non si trascina: le schede si spostano di un posto alla volta.
        val before = a.getString(R.string.dash_menu_move_before).takeIf { canMove(a, key, phone, -1) }
        val after = a.getString(R.string.dash_menu_move_after).takeIf { canMove(a, key, phone, 1) }
        val remove = a.getString(R.string.dash_menu_remove)
        val items = listOfNotNull(settings, before, after, remove,
            a.getString(R.string.dash_menu_choose_order).takeIf { phone })
        AlertDialog.Builder(a)
            .setTitle(label(a, key))
            .setItems(items.toTypedArray()) { _, which ->
                when (items[which]) {
                    settings -> if (!custom(key)) open(a, key, onChanged)
                    before -> { move(a, key, phone, -1); onChanged() }
                    after -> { move(a, key, phone, 1); onChanged() }
                    remove -> {
                        WidgetPrefs.setLayout(a, WidgetPrefs.layout(a, phone)
                            .map { if (it.first == key) it.first to false else it }, phone)
                        Diag.log("Scheda tolta: ${label(a, key)}")
                        onChanged()
                    }
                    else -> a.startActivity(Intent(a, WidgetCenterActivity::class.java)
                        .putExtra(WidgetCenterActivity.EXTRA_PHONE, phone))
                }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /**
     * «＋ Aggiungi» della modalita' Modifica sull'auto: elenco delle schede nascoste, scelta una
     * torna visibile in fondo. Sull'auto si poteva solo togliere: per rimettere serviva il telefono.
     */
    fun addHidden(a: Activity, phone: Boolean, onChanged: () -> Unit) {
        val hidden = WidgetPrefs.layout(a, phone).filter { !it.second }.map { it.first }
        if (hidden.isEmpty()) {
            AlertDialog.Builder(a)
                .setTitle(R.string.dash_add_card)
                .setMessage(R.string.dash_add_all_shown)
                .setPositiveButton(R.string.dash_ok, null)
                .show()
            return
        }
        AlertDialog.Builder(a)
            .setTitle(R.string.dash_add_card)
            .setItems(hidden.map { label(a, it) }.toTypedArray()) { _, which ->
                val key = hidden[which]
                // In fondo: e' dove la si va a cercare subito dopo averla scelta.
                WidgetPrefs.setLayout(a, WidgetPrefs.layout(a, phone).filter { it.first != key } + (key to true), phone)
                Diag.log("Scheda aggiunta: ${label(a, key)}")
                onChanged()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    // ---- ordine ----

    /**
     * Trascinamento sul telefono: [key] prende il posto di [target] e le schede in mezzo
     * scorrono di uno verso il posto lasciato libero.
     */
    fun moveTo(a: Activity, key: String, target: String, phone: Boolean) {
        val items = WidgetPrefs.layout(a, phone).toMutableList()
        val i = items.indexOfFirst { it.first == key }
        val j = items.indexOfFirst { it.first == target }
        if (i < 0 || j < 0 || i == j) return
        // Come in move(): tolto i, inserire in j lascia la scheda esattamente al posto di target.
        items.add(j, items.removeAt(i))
        WidgetPrefs.setLayout(a, items, phone)
        Diag.log("Scheda trascinata: ${label(a, key)} al posto di ${label(a, target)}")
    }

    /** Indice della scheda visibile piu' vicina nella direzione [dir], o -1. */
    private fun neighbour(items: List<Pair<String, Boolean>>, i: Int, dir: Int): Int {
        var j = i + dir
        while (j in items.indices && !items[j].second) j += dir
        return if (j in items.indices) j else -1
    }

    private fun canMove(a: Activity, key: String, phone: Boolean, dir: Int): Boolean {
        val items = WidgetPrefs.layout(a, phone)
        val i = items.indexOfFirst { it.first == key }
        return i >= 0 && neighbour(items, i, dir) >= 0
    }

    /** Scambia il posto con la scheda visibile accanto (le schede nascoste non contano). */
    fun move(a: Activity, key: String, phone: Boolean, dir: Int) {
        val items = WidgetPrefs.layout(a, phone).toMutableList()
        val i = items.indexOfFirst { it.first == key }
        val j = if (i >= 0) neighbour(items, i, dir) else -1
        if (j < 0) return
        // Tolto i, l'indice j resta giusto in tutte e due le direzioni (prima o dopo il vicino).
        items.add(j, items.removeAt(i))
        WidgetPrefs.setLayout(a, items, phone)
        Diag.log("Scheda spostata ${if (dir < 0) "prima" else "dopo"}: ${label(a, key)}")
    }

    // ---- stili: orologio, batteria, tachimetro, meteo, musica ----

    fun chooseClock(a: Activity, onChosen: (ClockStyle.Style) -> Unit) {
        val styles = ClockStyle.all
        chooseStyle(a, R.string.dash_set_clock_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == ClockStyle.get(a) }, { c, i -> StylePreviews.clock(c, styles[i].id) }) { which ->
            ClockStyle.set(a, styles[which].id)
            Diag.log("Orologio: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile della batteria nella scheda Telefono (auto e dashboard del telefono). */
    fun chooseBattery(a: Activity, onChosen: (BatteryStyle.Style) -> Unit) {
        val styles = BatteryStyle.all
        chooseStyle(a, R.string.dash_set_battery_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == BatteryStyle.get(a) }, { c, i -> StylePreviews.battery(c, styles[i].id) }) { which ->
            BatteryStyle.set(a, styles[which].id)
            Diag.log("Batteria: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile del tachimetro nella scheda Velocita' (auto e dashboard del telefono). */
    fun chooseSpeed(a: Activity, onChosen: (SpeedStyle.Style) -> Unit) {
        val styles = SpeedStyle.all
        chooseStyle(a, R.string.dash_set_speed_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == SpeedStyle.get(a) }, { c, i -> StylePreviews.speed(c, styles[i].id) }) { which ->
            SpeedStyle.set(a, styles[which].id)
            Diag.log("Tachimetro: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile della scheda Meteo (auto e dashboard del telefono). */
    fun chooseWeather(a: Activity, onChosen: (WeatherStyle.Style) -> Unit) {
        val styles = WeatherStyle.all
        chooseStyle(a, R.string.dash_set_weather_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == WeatherStyle.get(a) }, { c, i -> StylePreviews.weather(c, styles[i].id) }) { which ->
            WeatherStyle.set(a, styles[which].id)
            Diag.log("Meteo: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile della scheda Viaggio (auto e dashboard del telefono). */
    fun chooseTrip(a: Activity, onChosen: (TripStyle.Style) -> Unit) {
        val styles = TripStyle.all
        chooseStyle(a, R.string.dash_set_trip_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == TripStyle.get(a) }, { c, i -> StylePreviews.trip(c, styles[i].id) }) { which ->
            TripStyle.set(a, styles[which].id)
            Diag.log("Viaggio: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile della scheda Agenda (auto e dashboard del telefono). */
    fun chooseAgenda(a: Activity, onChosen: (AgendaStyle.Style) -> Unit) {
        val styles = AgendaStyle.all
        chooseStyle(a, R.string.dash_set_agenda_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == AgendaStyle.get(a) }, { c, i -> StylePreviews.agenda(c, styles[i].id) }) { which ->
            AgendaStyle.set(a, styles[which].id)
            Diag.log("Agenda: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Conferma prima di dimenticare il posto dell'auto. */
    private fun confirmParkingClear(a: Activity, onChanged: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.park_clear)
            .setMessage(R.string.park_clear_confirm)
            .setPositiveButton(R.string.park_clear) { _, _ -> Parking.clear(a); onChanged() }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Stile della scheda Parcheggio (auto e dashboard del telefono). */
    fun chooseParking(a: Activity, onChosen: (ParkingStyle.Style) -> Unit) {
        val styles = ParkingStyle.all
        chooseStyle(a, R.string.dash_set_parking_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == ParkingStyle.get(a) }, { c, i -> StylePreviews.parking(c, styles[i].id) }) { which ->
            ParkingStyle.set(a, styles[which].id)
            Diag.log("Parcheggio: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile della scheda Stato (auto e dashboard del telefono). */
    fun chooseStatus(a: Activity, onChosen: (StatusStyle.Style) -> Unit) {
        val styles = StatusStyle.all
        chooseStyle(a, R.string.dash_set_status_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == StatusStyle.get(a) }, { c, i -> StylePreviews.status(c, styles[i].id) }) { which ->
            StatusStyle.set(a, styles[which].id)
            Diag.log("Stato: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile della scheda Chiamate (auto e dashboard del telefono). */
    fun chooseCalls(a: Activity, onChosen: () -> Unit) {
        val styles = dev.openboxauto.car.CallsStyle.all
        chooseStyle(a, R.string.calls_set_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == dev.openboxauto.car.CallsStyle.get(a) }, { c, i -> StylePreviews.calls(c, styles[i].id) }) { which ->
            dev.openboxauto.car.CallsStyle.set(a, styles[which].id)
            Diag.log("Chiamate: stile ${styles[which].label}")
            onChosen()
        }
    }

    /** Stile della scheda Musica (auto e dashboard del telefono). */
    fun chooseMedia(a: Activity, onChosen: (MediaStyle.Style) -> Unit) {
        val styles = MediaStyle.all
        chooseStyle(a, R.string.dash_set_music_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == MediaStyle.get(a) }, { c, i -> StylePreviews.media(c, styles[i].id) }) { which ->
            MediaStyle.set(a, styles[which].id)
            Diag.log("Musica: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Configura della scheda Musica: lo stile o l'app musicale predefinita. */
    private fun mediaMenu(a: Activity, onChanged: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.dash_card_music)
            .setItems(arrayOf("${a.getString(R.string.dash_set_music_style)}: ${MediaStyle.label(a)}",
                "${a.getString(R.string.dash_music_app)}: ${MusicApp.label(a)}")) { _, which ->
                if (which == 0) chooseMedia(a) { onChanged() } else chooseMusicApp(a) { onChanged() }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /**
     * App musicale predefinita della scheda Musica (auto e dashboard del telefono): fra le app
     * musicali installate ([MusicApp.candidates]), oppure nessuna (la scheda di sempre).
     */
    fun chooseMusicApp(a: Activity, onChosen: () -> Unit) {
        val apps = MusicApp.candidates(a)
        val current = MusicApp.get(a)
        val items = listOf(a.getString(R.string.dash_music_app_none) to a.getString(R.string.dash_music_app_none_hint)) +
            apps.map { (pkg, label) -> label to pkg }
        chooseStyle(a, R.string.dash_music_app, items, apps.indexOfFirst { it.first == current } + 1) { which ->
            MusicApp.set(a, if (which == 0) null else apps[which - 1].first)
            onChosen()
        }
    }

    /**
     * Configura della scheda Preferiti: le app (con [onApps]: sull'auto la griglia in modifica,
     * sul telefono l'elenco) o la misura della scheda.
     */
    fun favoritesMenu(a: Activity, onApps: () -> Unit, onChanged: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.dash_card_favorites)
            .setItems(arrayOf(a.getString(R.string.dash_set_favorites),
                "${a.getString(R.string.fav_size_title)}: ${FavoritesSize.label(a)}",
                "${a.getString(R.string.dash_set_favorites_style)}: ${dev.openboxauto.car.FavoritesStyle.label(a)}")) { _, which ->
                when (which) {
                    0 -> onApps()
                    1 -> chooseFavoritesSize(a) { onChanged() }
                    else -> chooseFavoritesStyle(a) { onChanged() }
                }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Misura della scheda Preferiti: 1-3 celle o barra su un bordo (auto e dashboard del telefono). */
    fun chooseFavoritesSize(a: Activity, onChosen: (FavoritesSize.Size) -> Unit) {
        val sizes = FavoritesSize.all
        chooseStyle(a, R.string.fav_size_title, sizes.map { it.label to it.hint },
            sizes.indexOfFirst { it.id == FavoritesSize.get(a) }) { which ->
            FavoritesSize.set(a, sizes[which].id)
            Diag.log("Preferiti: ${sizes[which].label}")
            onChosen(sizes[which])
        }
    }

    /** Stile delle app nella scheda Preferiti (auto e dashboard del telefono). */
    fun chooseFavoritesStyle(a: Activity, onChosen: (dev.openboxauto.car.FavoritesStyle.Style) -> Unit) {
        val styles = dev.openboxauto.car.FavoritesStyle.all
        chooseStyle(a, R.string.dash_set_favorites_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == dev.openboxauto.car.FavoritesStyle.get(a) }, { c, i -> StylePreviews.favorites(c, styles[i].id) }) { which ->
            dev.openboxauto.car.FavoritesStyle.set(a, styles[which].id)
            Diag.log("Stile Preferiti: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /**
     * Scelta singola. Con [preview] una griglia di anteprime animate degli stili ([StylePicker]);
     * senza, l'elenco col nome in chiaro e la spiegazione sotto, piu' piccola e grigia.
     */
    private fun chooseStyle(a: Activity, title: Int, items: List<Pair<String, String>>, current: Int,
                            preview: ((android.content.Context, Int) -> dev.openboxauto.car.Preview)? = null,
                            onChosen: (Int) -> Unit) {
        if (preview != null) {
            runCatching { StylePicker.show(a, title, items, current, preview, onChosen); return }
                .onFailure { Diag.error("anteprime degli stili", it) }
        }
        AlertDialog.Builder(a)
            .setTitle(title)
            .setSingleChoiceItems(items.map { (label, hint) ->
                SpannableString("$label\n$hint").apply {
                    val from = label.length + 1
                    setSpan(ForegroundColorSpan(PhoneUi.MUTED), from, length, 0)
                    setSpan(RelativeSizeSpan(0.8f), from, length, 0)
                }
            }.toTypedArray<CharSequence>(), current.coerceAtLeast(0)) { d, which ->
                onChosen(which)
                d.dismiss()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    // ---- destinazioni ----

    private fun chooseDestination(a: Activity, onChanged: () -> Unit) {
        val places = Destinations.all(a)
        AlertDialog.Builder(a)
            .setTitle(R.string.dash_widget_nav)
            .setItems((places.map { "${it.label} · ${it.address.ifBlank { a.getString(R.string.dash_dest_unset) }}" } +
                "${a.getString(R.string.dash_set_destinations_style)}: ${dev.openboxauto.car.DestinationsStyle.label(a)}").toTypedArray()) { _, which ->
                if (which < places.size) editDestination(a, places[which].id) { onChanged() }
                else chooseDestinationsStyle(a) { onChanged() }
            }
            .setNegativeButton(R.string.dash_close, null)
            .show()
    }

    /** Configura della scheda OBD sull'auto: i valori o lo stile (l'adattatore si sceglie sul telefono). */
    fun obdMenu(a: Activity, onChanged: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.obd_card)
            .setItems(arrayOf(a.getString(R.string.obd_values_title),
                "${a.getString(R.string.dash_set_obd_style)}: ${dev.openboxauto.car.ObdCardStyle.label(a)}")) { _, which ->
                if (which == 0) dev.openboxauto.obd.ObdUi.chooseValues(a) { onChanged() }
                else chooseObdCardStyle(a) { onChanged() }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Stile della scheda OBD (auto e dashboard del telefono). */
    fun chooseObdCardStyle(a: Activity, onChosen: (dev.openboxauto.car.ObdCardStyle.Style) -> Unit) {
        val styles = dev.openboxauto.car.ObdCardStyle.all
        chooseStyle(a, R.string.dash_set_obd_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == dev.openboxauto.car.ObdCardStyle.get(a) }, { c, i -> StylePreviews.obdCard(c, styles[i].id) }) { which ->
            dev.openboxauto.car.ObdCardStyle.set(a, styles[which].id)
            Diag.log("Stile scheda OBD: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    // ---- consumi ----

    /** Siamo sul cruscotto dell'auto (non sul telefono): niente pagine del telefono da aprire. */
    private fun onCar(a: Activity) = a is dev.openboxauto.car.CarDashboardActivity && a !is dev.openboxauto.car.PhoneDashboardActivity

    /**
     * Configura della scheda Consumi: stile, prezzo, unita' (anche delle temperature), azzeramento del viaggio; sul
     * telefono anche adattatore e garage (serbatoio, carburante, cilindrata).
     */
    fun fuelMenu(a: Activity, onChanged: () -> Unit) {
        val unit = dev.openboxauto.obd.FuelPrefs.unit(a)
        val price = dev.openboxauto.obd.FuelPrefs.price(a, dev.openboxauto.obd.FuelCalc.car(a, dev.openboxauto.obd.Obd.state).type)
        val phone = !onCar(a)
        val items = listOfNotNull(
            "${a.getString(R.string.fuel_set_style)}: ${dev.openboxauto.car.FuelStyle.label(a)}",
            "${a.getString(R.string.fuel_set_price)}: " + (price?.let {
                "${dev.openboxauto.obd.FuelPrefs.money(it.perLiter * unit.litersPerVolume, it.day != null, 3)}/${unit.volumeLabel}" +
                    (it.day?.let { d -> " · ${it.source} ${dev.openboxauto.obd.FuelPrefs.shortDay(d)}" } ?: "")
            } ?: a.getString(if (dev.openboxauto.obd.FuelPrices.enabled(a)) R.string.fuel_price_waiting else R.string.fuel_price_unset)),
            "${a.getString(R.string.fuel_set_unit)}: ${dev.openboxauto.obd.FuelPrefs.unitLabel(a, dev.openboxauto.obd.FuelPrefs.unitChoice(a))}",
            "${a.getString(R.string.temp_unit_title)}: ${Temperature.label(a)}",
            "${a.getString(R.string.fuel_set_reset)}: ${a.getString(if (dev.openboxauto.obd.FuelPrefs.autoReset(a)) R.string.fuel_reset_auto else R.string.fuel_reset_manual)}",
            a.getString(R.string.fuel_reset_now),
            a.getString(R.string.fuel_set_garage).takeIf { phone },
            a.getString(R.string.fuel_set_adapter).takeIf { phone },
            a.getString(R.string.refuel_title).takeIf { phone && Garage.current(a)?.let(Refuels::fits) == true },
        )
        AlertDialog.Builder(a)
            .setTitle(R.string.fuel_card)
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> chooseFuelStyle(a) { onChanged() }
                    1 -> chooseFuelPrice(a, onChanged)
                    2 -> chooseFuelUnit(a, onChanged)
                    3 -> Temperature.choose(a, onChanged)
                    4 -> chooseFuelReset(a, onChanged)
                    5 -> confirmFuelReset(a, onChanged)
                    6 -> a.startActivity(Garage.current(a)?.let { Intent(a, GarageCarActivity::class.java).putExtra(GarageCarActivity.EXTRA_CAR, it.id) }
                        ?: Intent(a, GarageActivity::class.java))
                    7 -> a.startActivity(Intent(a, ObdSettingsActivity::class.java))
                    8 -> Garage.current(a)?.let { a.startActivity(RefuelActivity.intent(a, it.id)) }
                }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Stile della scheda Consumi (auto e dashboard del telefono). */
    fun chooseFuelStyle(a: Activity, onChosen: (dev.openboxauto.car.FuelStyle.Style) -> Unit) {
        val styles = dev.openboxauto.car.FuelStyle.all
        chooseStyle(a, R.string.fuel_set_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == dev.openboxauto.car.FuelStyle.get(a) }, { c, i -> StylePreviews.fuel(c, styles[i].id) }) { which ->
            dev.openboxauto.car.FuelStyle.set(a, styles[which].id)
            Diag.log("Stile scheda Consumi: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Da dove viene il prezzo: dati aperti (Italia, Francia, Spagna), a mano, o nessuno. */
    private fun chooseFuelPrice(a: Activity, onChanged: () -> Unit) {
        val prices = dev.openboxauto.obd.FuelPrices
        val prefs = dev.openboxauto.obd.FuelPrefs
        fun item(label: Int, hint: Int) = SpannableString("${a.getString(label)}\n${a.getString(hint)}").apply {
            val from = a.getString(label).length + 1
            setSpan(ForegroundColorSpan(PhoneUi.MUTED), from, length, 0)
            setSpan(RelativeSizeSpan(0.8f), from, length, 0)
        }
        AlertDialog.Builder(a)
            .setTitle(R.string.fuel_set_price)
            .setSingleChoiceItems(arrayOf<CharSequence>(
                item(R.string.fuel_price_mimit, R.string.fuel_price_mimit_hint),
                item(R.string.fuel_price_manual, R.string.fuel_price_manual_hint),
                a.getString(R.string.fuel_price_none)),
                when { prefs.manualPerLiter(a) != null -> 1; prices.enabled(a) -> 0; else -> 2 }) { d, which ->
                d.dismiss()
                if (which == 1) return@setSingleChoiceItems askFuelPrice(a, onChanged)
                prefs.setPricePerLiter(a, null)
                prices.setEnabled(a, which == 0)
                Diag.log("Consumi: prezzo ${if (which == 0) "dai dati aperti" else "nessuno"}")
                onChanged()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Prezzo del carburante nell'unita' di volume mostrata (litro o gallone); vuoto = nessuno. */
    private fun askFuelPrice(a: Activity, onChanged: () -> Unit) {
        val unit = dev.openboxauto.obd.FuelPrefs.unit(a)
        val current = dev.openboxauto.obd.FuelPrefs.manualPerLiter(a)?.let { it * unit.litersPerVolume }
        val edit = EditText(a).apply {
            setText(current?.let { String.format(java.util.Locale.getDefault(), "%.3f", it).trimEnd('0').trimEnd(',', '.') }.orEmpty())
            setSelection(text.length)
            hint = String.format(java.util.Locale.getDefault(), "%.2f", 1.85 * unit.litersPerVolume)
            setSingleLine()
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789.,")
        }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(PhoneUi.dp(a, 20), PhoneUi.dp(a, 8), PhoneUi.dp(a, 20), 0)
            addView(edit)
        }
        AlertDialog.Builder(a)
            .setTitle(if (unit.miles) R.string.fuel_price_title_gal else R.string.fuel_price_title)
            .setView(box)
            .setPositiveButton(R.string.dash_save) { _, _ ->
                val v = edit.text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it < 1000 }
                dev.openboxauto.obd.FuelPrefs.setPricePerLiter(a, v?.let { it / unit.litersPerVolume })
                Diag.log("Consumi: prezzo ${if (v == null) "tolto" else "impostato"}")
                onChanged()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    private fun chooseFuelUnit(a: Activity, onChanged: () -> Unit) {
        val choices = dev.openboxauto.obd.FuelPrefs.units
        AlertDialog.Builder(a)
            .setTitle(R.string.fuel_set_unit)
            .setSingleChoiceItems(choices.map { dev.openboxauto.obd.FuelPrefs.unitLabel(a, it) }.toTypedArray(),
                choices.indexOf(dev.openboxauto.obd.FuelPrefs.unitChoice(a))) { d, which ->
                dev.openboxauto.obd.FuelPrefs.setUnitChoice(a, choices[which])
                d.dismiss()
                onChanged()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    private fun chooseFuelReset(a: Activity, onChanged: () -> Unit) {
        AlertDialog.Builder(a)
            .setTitle(R.string.fuel_set_reset)
            .setSingleChoiceItems(arrayOf(a.getString(R.string.fuel_reset_auto), a.getString(R.string.fuel_reset_manual)),
                if (dev.openboxauto.obd.FuelPrefs.autoReset(a)) 0 else 1) { d, which ->
                dev.openboxauto.obd.FuelPrefs.setAutoReset(a, which == 0)
                d.dismiss()
                onChanged()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    private fun confirmFuelReset(a: Activity, onChanged: () -> Unit) {
        AlertDialog.Builder(a)
            .setMessage(R.string.fuel_reset_confirm)
            .setPositiveButton(R.string.fuel_reset_now) { _, _ ->
                dev.openboxauto.obd.FuelTrip.reset(a)
                onChanged()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    // ---- distributori ----

    /** Configura della scheda Distributori: ordine, raggio, benzina all'estero, fonti e, sul telefono, il carburante nel garage. */
    private fun stationsMenu(a: Activity, onChanged: () -> Unit) {
        val stops = dev.openboxauto.obd.FuelStops
        fun km(v: Int) = dev.openboxauto.car.FuelStopsCard.distance(a, v.toDouble(), 0)
        val orders = arrayOf(a.getString(R.string.stations_by_price), a.getString(R.string.stations_by_distance))
        fun choose(title: Int, items: Array<String>, current: Int, onChosen: (Int) -> Unit) = AlertDialog.Builder(a)
            .setTitle(title)
            .setSingleChoiceItems(items, current) { d, which -> onChosen(which); d.dismiss(); onChanged() }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
        val petrols = dev.openboxauto.obd.PetrolChoice.entries
        val petrolNames = arrayOf(a.getString(R.string.stations_petrol_95), a.getString(R.string.stations_petrol_95e5), a.getString(R.string.stations_petrol_98))
        val petrol = petrols.indexOf(dev.openboxauto.obd.FuelCountries.petrol(a))
        val power = dev.openboxauto.obd.Chargers
        val shows = arrayOf(a.getString(R.string.chargers_auto), a.getString(R.string.chargers_always), a.getString(R.string.chargers_never))
        val show = power.show(a).ordinal
        val items = listOfNotNull(
            "${a.getString(R.string.stations_set_order)}: ${orders[if (stops.byPrice(a)) 0 else 1]}",
            "${a.getString(R.string.stations_set_radius)}: ${km(stops.radius(a))}",
            "${a.getString(R.string.stations_set_petrol)}: ${petrolNames[petrol]}",
            "${a.getString(R.string.chargers_label)}: ${shows[show]}",
            a.getString(R.string.stations_sources),
            "${a.getString(R.string.stations_set_fuel)}: ${stops.fuel(a)?.label ?: a.getString(R.string.stations_fuel_unset)}".takeIf { !onCar(a) },
        )
        AlertDialog.Builder(a)
            .setTitle(R.string.stations_card)
            .setItems(items.toTypedArray()) { _, which ->
                when (which) {
                    0 -> choose(R.string.stations_set_order, orders, if (stops.byPrice(a)) 0 else 1) { stops.setByPrice(a, it == 0) }
                    1 -> choose(R.string.stations_set_radius, stops.radii.map { km(it) }.toTypedArray(), stops.radii.indexOf(stops.radius(a))) {
                        stops.setRadius(a, stops.radii[it])
                    }
                    2 -> choose(R.string.stations_set_petrol, petrolNames, petrol) {
                        dev.openboxauto.obd.FuelCountries.setPetrol(a, petrols[it])
                        dev.openboxauto.obd.FuelPrices.recheck()
                    }
                    3 -> choose(R.string.chargers_label, shows, show) { power.setShow(a, dev.openboxauto.obd.Chargers.Show.entries[it]) }
                    4 -> AlertDialog.Builder(a).setTitle(R.string.stations_sources)
                        .setMessage(a.getString(R.string.stations_sources_text) + "\n\n" + a.getString(R.string.chargers_source) + "\n\n" + a.getString(R.string.chargers_list_text))
                        .setPositiveButton(android.R.string.ok, null).show()
                    5 -> dev.openboxauto.car.FuelStopsCard.openGarage(a)
                }
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Uno degli stili della radio, per la pagina ([tuner]) o per la scheda. */
    fun chooseRadioStyle(a: Activity, tuner: Boolean, onChosen: () -> Unit) {
        val styles = RadioStyle.all
        val now = if (tuner) RadioStyle.tuner(a) else RadioStyle.card(a)
        chooseStyle(a, if (tuner) R.string.radio_set_tuner else R.string.radio_set_card, styles.map { it.label to it.hint }, styles.indexOf(now),
            { c, i -> if (tuner) StylePreviews.radioTuner(c, styles[i]) else StylePreviews.radio(c, styles[i]) }) { which ->
            RadioStyle.set(a, tuner, styles[which].id)
            Diag.log("Stile Radio (${if (tuner) "pagina" else "scheda"}): ${styles[which].label}")
            onChosen()
        }
    }

    /** Quante celle prende la scheda: piu' e' grande, piu' preferite mostra. */
    private fun chooseRadioSize(a: Activity, onChosen: () -> Unit) {
        val sizes = RadioSize.all
        AlertDialog.Builder(a)
            .setTitle(R.string.radio_set_size)
            .setSingleChoiceItems(sizes.map { WidgetPrefs.sizeLabel(it) }.toTypedArray(), sizes.indexOf(RadioSize.get(a))) { d, which ->
                RadioSize.set(a, sizes[which])
                d.dismiss()
                onChosen()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** La radio: stili, misura della scheda, di quali nazioni, aggiornare gli elenchi, provare le stazioni. Dalla pagina ([tuner]) solo cio' che la riguarda. */
    fun chooseRadioCountry(a: Activity, tuner: Boolean = false, onChosen: () -> Unit) {
        val prefs = dev.openboxauto.radio.RadioPrefs
        val testing = dev.openboxauto.radio.RadioCheck.running
        val rows = mutableListOf<Pair<String, () -> Unit>>()
        if (!tuner) {
            rows += "${a.getString(R.string.radio_set_card)}: ${RadioStyle.card(a).label}" to { chooseRadioStyle(a, false, onChosen) }
            rows += "${a.getString(R.string.radio_set_size)}: ${WidgetPrefs.sizeLabel(RadioSize.get(a))}" to { chooseRadioSize(a, onChosen) }
        }
        rows += "${a.getString(R.string.radio_set_tuner)}: ${RadioStyle.tuner(a).label}" to { chooseRadioStyle(a, true, onChosen) }
        rows += a.getString(R.string.radio_eq) to { dev.openboxauto.car.EqDialog.show(a) }
        rows += a.getString(R.string.radio_listen) to { chooseRadioListening(a) }
        rows += a.getString(R.string.radio_country) to { chooseCountries(a, onChosen) }
        rows += (a.getString(R.string.radio_update) + (prefs.listDate(a)?.let { " ($it)" } ?: "")) to {
            radioToast(a.getString(R.string.radio_loading)); fetchRadios(a, true, onChosen)
        }
        rows += a.getString(R.string.radio_add) to { addRadio(a, onChosen) }
        // Avvia o ferma: quello che dice la riga, anche se intanto la prova e' finita.
        rows += a.getString(if (testing) R.string.radio_check_stop else R.string.radio_check) to { if (testing) dev.openboxauto.radio.RadioCheck.stop() else checkRadios(a) }
        rows += dev.openboxauto.radio.RadioData.label(a) to {
            AlertDialog.Builder(a).setTitle(R.string.radio_data_title).setMessage(dev.openboxauto.radio.RadioData.detail(a)).setPositiveButton(android.R.string.ok, null).show()
        }
        AlertDialog.Builder(a)
            .setTitle(prefs.countries(a).joinToString { prefs.countryName(it) })
            .setItems(rows.map { it.first }.toTypedArray()) { _, which -> rows[which].second() }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Come si comporta la radio in viaggio: interruttori, di base spenti. */
    private fun chooseRadioListening(a: Activity) {
        val resume = dev.openboxauto.radio.RadioResume
        val light = dev.openboxauto.radio.RadioLight
        val shift = dev.openboxauto.radio.RadioShift
        val rows = listOf<Triple<Int, Boolean, (Boolean) -> Unit>>(
            Triple(R.string.radio_auto_resume, resume.enabled(a)) { resume.enable(a, it) },
            Triple(R.string.radio_light, light.enabled(a)) { light.enable(a, it) },
            Triple(R.string.radio_shift, shift.enabled(a)) { shift.enable(a, it) },
        )
        AlertDialog.Builder(a)
            .setTitle(R.string.radio_listen)
            .setMultiChoiceItems(rows.map { a.getString(it.first) }.toTypedArray(), BooleanArray(rows.size) { rows[it].second }) { _, i, on -> rows[i].third(on) }
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun radioToast(text: String) = android.widget.Toast.makeText(dev.openboxauto.OpenBoxApp.instance, text, android.widget.Toast.LENGTH_LONG).show()

    /** Una o piu' nazioni (di base quella di Android): quelle nuove si scaricano subito. Nessuna = come Android. */
    private fun chooseCountries(a: Activity, onChosen: () -> Unit) {
        val prefs = dev.openboxauto.radio.RadioPrefs
        val (choices, on) = prefs.choices(a)
        AlertDialog.Builder(a)
            .setTitle(R.string.radio_country)
            .setMultiChoiceItems(choices.map { it.second }.toTypedArray(), on) { _, i, yes -> on[i] = yes }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                prefs.setCountries(a, choices.filterIndexed { i, _ -> on[i] }.map { it.first }.ifEmpty { listOf(dev.openboxauto.radio.RadioRules.AUTO) })
                onChosen()
                fetchRadios(a, false, onChosen)
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    /** Una radio che manca dall'elenco, col suo indirizzo: se risponde va fra le preferite e suona. */
    private fun addRadio(a: Activity, onChosen: () -> Unit) {
        val prefs = dev.openboxauto.radio.RadioPrefs
        fun field(hint: Int, type: Int) = EditText(a).apply {
            setHint(hint)
            inputType = type
            setSingleLine()
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        val url = field(R.string.radio_add_url, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val name = field(R.string.radio_add_name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val note = android.widget.TextView(a).apply { textSize = 14f; setText(R.string.radio_add_hint); setPadding(PhoneUi.dp(a, 4), PhoneUi.dp(a, 8), PhoneUi.dp(a, 4), 0) }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(PhoneUi.dp(a, 20), PhoneUi.dp(a, 8), PhoneUi.dp(a, 20), 0)
            for (v in listOf(url, name, note)) addView(v)
        }
        val dialog = AlertDialog.Builder(a)
            .setTitle(R.string.radio_add)
            .setView(android.widget.ScrollView(a).apply { addView(box) })
            .setPositiveButton(R.string.radio_add_ok, null)
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
        // Messo dopo: la finestra resta aperta finche' non si sa se risponde.
        val go = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        go.setOnClickListener {
            if (url.text.isBlank()) { url.requestFocus(); return@setOnClickListener }
            go.isEnabled = false
            note.setText(R.string.radio_connecting)
            dev.openboxauto.radio.RadioAdd.add(a.applicationContext, url.text.toString(), name.text.toString(), prefs.country(a)) { s ->
                go.isEnabled = true
                if (s == null) note.setText(R.string.radio_add_none)
                else if (dialog.isShowing && !a.isDestroyed) {
                    dialog.dismiss()
                    dev.openboxauto.radio.Radio.play(s, prefs.favorites(a))
                    onChosen()
                }
            }
        }
    }

    /** La stella. Una radio aggiunta a mano, fuori dalle preferite, non sta da nessuna parte: prima si chiede. */
    fun starRadio(a: Activity, s: dev.openboxauto.radio.Station) {
        val prefs = dev.openboxauto.radio.RadioPrefs
        if (!dev.openboxauto.radio.RadioAdd.mine(s) || !prefs.isFavorite(a, s)) return prefs.toggleFavorite(a, s)
        AlertDialog.Builder(a)
            .setTitle(R.string.radio_remove)
            .setMessage(a.getString(R.string.radio_remove_text, s.name))
            .setPositiveButton(R.string.radio_remove) { _, _ -> if (prefs.isFavorite(a, s)) prefs.toggleFavorite(a, s) }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }

    private fun fetchRadios(a: Activity, update: Boolean, onChosen: () -> Unit) {
        val app = a.applicationContext
        val prefs = dev.openboxauto.radio.RadioPrefs
        val codes = prefs.countries(a)
        dev.openboxauto.radio.RadioDirectory.many(app, codes, update) { got ->
            radioToast(codes.joinToString("\n") { c -> got[c]?.let { app.getString(R.string.radio_updated, prefs.countryName(c), it.all.size) }
                ?: "${prefs.countryName(c)}: ${app.getString(R.string.radio_no_update)}" })
            if (!a.isDestroyed) onChosen()
        }
    }

    /** Prova tutte le stazioni delle nazioni scelte, o solo quelle che l'ultima volta non hanno suonato. */
    private fun checkRadios(a: Activity) {
        val app = a.applicationContext
        val prefs = dev.openboxauto.radio.RadioPrefs
        val codes = prefs.countries(a)
        dev.openboxauto.radio.RadioDirectory.many(app, codes, false) { got ->
            if (a.isDestroyed || a.isFinishing) return@many
            val all = got.values.flatMap { it.all }.distinctBy { it.id }
            if (all.isEmpty()) { radioToast(app.getString(R.string.radio_no_update)); return@many }
            val mute = all.filter(dev.openboxauto.radio.RadioHealth::muted)
            fun go(list: List<dev.openboxauto.radio.Station>) = dev.openboxauto.radio.RadioCheck.start(app, list) { n ->
                if (n != null) radioToast(app.getString(R.string.radio_check_done, list.size, n))
            }
            AlertDialog.Builder(a)
                .setTitle(R.string.radio_check)
                .setMessage(a.getString(R.string.radio_check_text, all.size, got.keys.joinToString { prefs.countryName(it) }, maxOf(1, all.size * dev.openboxauto.radio.RadioCheck.KB_EACH / 1000)))
                .setPositiveButton(R.string.radio_check_start) { _, _ -> go(all) }
                .apply { if (mute.isNotEmpty()) setNeutralButton(a.getString(R.string.radio_check_mute, mute.size)) { _, _ -> go(mute) } }
                .setNegativeButton(R.string.dash_cancel, null)
                .show()
        }
    }

    /** Stile della scheda Navigazione (auto e dashboard del telefono). */
    fun chooseNavStyle(a: Activity, onChosen: (dev.openboxauto.car.NavStyle.Style) -> Unit) {
        val styles = dev.openboxauto.car.NavStyle.all
        chooseStyle(a, R.string.dash_set_nav_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == dev.openboxauto.car.NavStyle.get(a) }, { c, i -> StylePreviews.nav(c, styles[i].id) }) { which ->
            dev.openboxauto.car.NavStyle.set(a, styles[which].id)
            Diag.log("Stile Navigazione: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Stile della scheda Destinazioni (auto e dashboard del telefono). */
    fun chooseDestinationsStyle(a: Activity, onChosen: (dev.openboxauto.car.DestinationsStyle.Style) -> Unit) {
        val styles = dev.openboxauto.car.DestinationsStyle.all
        chooseStyle(a, R.string.dash_set_destinations_style, styles.map { it.label to it.hint },
            styles.indexOfFirst { it.id == dev.openboxauto.car.DestinationsStyle.get(a) }, { c, i -> StylePreviews.destinations(c, styles[i].id) }) { which ->
            dev.openboxauto.car.DestinationsStyle.set(a, styles[which].id)
            Diag.log("Stile Destinazioni: ${styles[which].label}")
            onChosen(styles[which])
        }
    }

    /** Nome (solo per "Preferito") e indirizzo di una destinazione; vuoto = tolta. */
    fun editDestination(a: Activity, id: String, onSaved: (Destinations.Place) -> Unit) {
        val current = Destinations.all(a).first { it.id == id }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(PhoneUi.dp(a, 20), PhoneUi.dp(a, 8), PhoneUi.dp(a, 20), 0)
        }
        val name = EditText(a).apply {
            hint = a.getString(R.string.dash_dest_name_hint)
            setText(current.label)
            setSingleLine()
        }
        if (id == "fav") box.addView(name)
        val address = EditText(a).apply {
            hint = a.getString(R.string.dash_dest_address_hint)
            setText(current.address)
            setSingleLine()
        }
        box.addView(address)
        fun done() = onSaved(Destinations.all(a).first { it.id == id })
        AlertDialog.Builder(a)
            .setTitle(current.label)
            .setView(box)
            .setPositiveButton(R.string.dash_save) { _, _ ->
                Destinations.save(a, id, if (id == "fav") name.text.toString() else null, address.text.toString())
                Diag.log("Destinazione ${current.label}: ${if (address.text.isBlank()) "tolta" else "salvata"}")
                done()
            }
            .setNeutralButton(R.string.dash_dest_remove) { _, _ ->
                Destinations.save(a, id, null, "")
                done()
            }
            .setNegativeButton(R.string.dash_cancel, null)
            .show()
    }
}
