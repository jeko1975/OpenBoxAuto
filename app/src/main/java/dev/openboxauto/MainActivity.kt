package dev.openboxauto

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.car.app.connection.CarConnection
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.car.PhoneDashboardActivity

/**
 * Schermata principale sul telefono: stato del collegamento, scorciatoie (dashboard del
 * telefono, sfondo e tema) e la configurazione raggruppata per argomento. Il registro degli
 * eventi, che serve per capire cosa succede in auto, sta in fondo e si apre a richiesta.
 */
class MainActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var page: LinearLayout
    private lateinit var carPill: TextView
    private lateinit var servicePill: TextView
    private lateinit var serviceButton: TextView
    private lateinit var logView: TextView
    private var dockRow: PhoneUi.Row? = null
    private var serviceRow: PhoneUi.Row? = null
    private var autoStartRow: PhoneUi.Row? = null
    private var msgVoiceRow: PhoneUi.Row? = null
    private var garageRow: PhoneUi.Row? = null
    private var profileRow: PhoneUi.Row? = null
    private var tripLogRow: PhoneUi.Row? = null
    private var refuelRow: PhoneUi.Row? = null
    private var crashRow: PhoneUi.Row? = null
    /** Avviso discreto dopo una chiusura improvvisa (crash/CrashUi.kt). */
    private val crashNotice by lazy { dev.openboxauto.crash.CrashNotice(this) }
    private var carConnected = false
    /** Sezione Backup: salva e ripristina le impostazioni; dopo un ripristino la pagina si ricostruisce. */
    private val backup = BackupUi(this) { build() }
    private var restoresSeen = BackupUi.restores

    /** Scheda "Da sistemare": solo cio' che manca; sparisce quando e' tutto pronto. */
    private val todo by lazy { LinearLayout(this).apply { orientation = LinearLayout.VERTICAL } }
    private var todoKey = ""

    private class Todo(val key: String, val icon: Int, val title: String, val why: String, val fix: () -> Unit)

    private fun missing(): List<Todo> {
        val out = mutableListOf<Todo>()
        fun granted(p: String) = checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        // Stesse verifiche della configurazione guidata (SetupChecks).
        // Servizio da accoppiare (una volta) o fermo (dopo un riavvio senza Wi-Fi): la guida.
        if (!SetupChecks.serviceReady()) {
            if (SetupChecks.servicePaired(this)) out += Todo("service_down", R.drawable.ic_link,
                getString(R.string.service_todo_down_title), ServiceBridge.status()) { fixService() }
            else out += Todo("service", R.drawable.ic_link, getString(R.string.setup_todo_service_title),
                getString(R.string.setup_todo_service_why)) { fixService() }
        }
        // Senza notifiche non si scrive il codice di accoppiamento e l'avviso "servizio fermo" non si vede (ColorOS le spegne spesso).
        if (!ServiceWatch.notificationsAllowed(this)) out += Todo("notif", R.drawable.ic_event,
            getString(R.string.service_todo_notif_title), getString(R.string.service_todo_notif_why)) {
            if (android.os.Build.VERSION.SDK_INT >= 33 && !granted(android.Manifest.permission.POST_NOTIFICATIONS))
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 5)
            else startActivity(ServiceWatch.notificationSettingsIntent(this))
        }
        if (!SetupChecks.location(this)) out += Todo("pos", R.drawable.ic_car,
            getString(R.string.setup_todo_location_title), getString(R.string.setup_todo_location_why)) {
            requestPermissions(arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION), 2)
        }
        if (!SetupChecks.microphone(this)) out += Todo("mic", R.drawable.ic_mic,
            getString(R.string.setup_todo_mic_title), getString(R.string.setup_todo_mic_why)) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 3)
        }
        if (SetupChecks.calendarCardOn(this) && !SetupChecks.calendar(this)) out += Todo("cal", R.drawable.ic_event,
            getString(R.string.setup_todo_calendar_title), getString(R.string.setup_todo_calendar_why)) {
            requestPermissions(arrayOf(android.Manifest.permission.READ_CALENDAR), 4)
        }
        // Scheda OBD con adattatore Bluetooth: da Android 12 serve il permesso dei dispositivi vicini.
        val obdOn = listOf(false, true).any { p -> WidgetPrefs.enabledIds(this, p).let { "obd" in it || "fuel" in it } }
        if (obdOn && dev.openboxauto.obd.ObdPrefs.source(this).isBluetooth &&
            !dev.openboxauto.obd.ObdBluetooth.hasPermission(this)) out += Todo("obd", R.drawable.ic_bluetooth,
            getString(R.string.obd_todo_title), getString(R.string.obd_todo_why)) {
            dev.openboxauto.obd.ObdBluetooth.runtimePermission?.let { requestPermissions(arrayOf(it), 5) }
        }
        if (!SetupChecks.notifications(this)) out += Todo("music", R.drawable.ic_music,
            getString(R.string.setup_todo_music_title), getString(R.string.setup_todo_music_why)) {
            startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        // Backup automatico che non riesce: niente notifiche, si dice qui.
        backup.auto.todo()?.let { (title, why) ->
            out += Todo("auto_backup_${AutoBackup.problem(this)?.key}", R.drawable.ic_backup, title, why) { backup.auto.fix() }
        }
        // La provenienza dal Play Store c'era e un aggiornamento l'ha tolta: Android Auto puo' nascondere l'app.
        if (InstallSource.lost(this)) out += Todo("install_play", R.drawable.ic_car,
            getString(R.string.install_play_title), getString(R.string.install_play_lost)) { InstallSourceUi.ask(this) }
        // Solo build di debug: `am start ... --ez debug_todo true` mostra la scheda anche se e' tutto a posto.
        if (BuildConfig.DEBUG && out.isEmpty() && intent.getBooleanExtra("debug_todo", false)) {
            out += Todo("d1", R.drawable.ic_link, getString(R.string.setup_todo_service_title), getString(R.string.setup_todo_service_why)) {}
            out += Todo("d2", R.drawable.ic_music, getString(R.string.setup_todo_music_title), getString(R.string.setup_todo_music_why)) {}
        }
        return out
    }

    private fun refreshTodo() {
        val items = missing()
        val key = items.joinToString(",") { it.key }
        if (key == todoKey && todo.childCount > 0 == items.isNotEmpty()) return
        todoKey = key
        todo.removeAllViews()
        if (items.isEmpty()) return
        val card = PhoneUi.section(this, getString(R.string.setup_todo_section, items.size))
        items.forEach { t ->
            PhoneUi.row(card, t.icon, PhoneUi.AMBER, t.title, t.why,
                PhoneUi.button(this, getString(R.string.setup_todo_fix), primary = true) { t.fix() }.apply {
                    textSize = 13f
                    setPadding(dp(this@MainActivity, 14), dp(this@MainActivity, 8), dp(this@MainActivity, 14), dp(this@MainActivity, 8))
                }) { t.fix() }.subtitle.maxLines = 10
        }
        PhoneUi.addSection(todo, card)
    }

    private val refresh = object : Runnable {
        override fun run() {
            val ready = ServiceBridge.service != null
            PhoneUi.setPill(servicePill, getString(if (ready) R.string.setup_pill_service_ready else R.string.setup_pill_service_off), ready)
            serviceButton.visibility = View.GONE // ci pensa la scheda "Da sistemare"
            serviceRow?.subtitle?.text = ServiceBridge.status()
            dockRow?.subtitle?.text = dockLabel()
            if (logView.visibility == View.VISIBLE) logView.text = Diag.text()
            refreshTodo()
            crashNotice.refresh()
            backup.auto.refresh()
            handler.postDelayed(this, 1000)
        }
    }

    /** Il Bluetooth con cui riparte la radio, scelto dalle sue impostazioni. */
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        dev.openboxauto.car.SettingsUi.allowed(this, requestCode, grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Prima apertura: configurazione guidata, che chiede anche i permessi.
        val firstRun = SetupGuideActivity.shouldShow(this)
        debugExtras(intent)
        askFavoritesIfRequested(intent)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(this@MainActivity, 16), dp(this@MainActivity, 12), dp(this@MainActivity, 16), dp(this@MainActivity, 32))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(PhoneUi.BG)
            addView(page)
        })
        build()

        // Microfono: comandi vocali. Posizione: meteo, velocita' e movimento. Notifiche
        // (Android 13+): l'avviso "servizio fermo" (ServiceWatch).
        val missing = listOf(
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.ACCESS_FINE_LOCATION,
            android.Manifest.permission.ACCESS_COARSE_LOCATION,
        ).plus(if (android.os.Build.VERSION.SDK_INT >= 33) listOf(android.Manifest.permission.POST_NOTIFICATIONS) else emptyList())
            .filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (firstRun) startActivity(Intent(this, SetupGuideActivity::class.java))
        else if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)

        CarConnection(this).type.observe(this) { type ->
            val label = when (type) {
                CarConnection.CONNECTION_TYPE_PROJECTION -> getString(R.string.setup_car_projection)
                CarConnection.CONNECTION_TYPE_NATIVE -> getString(R.string.setup_car_native)
                else -> getString(R.string.setup_car_none)
            }
            carConnected = type == CarConnection.CONNECTION_TYPE_PROJECTION || type == CarConnection.CONNECTION_TYPE_NATIVE
            PhoneUi.setPill(carPill, label, carConnected)
            Diag.log("Collegamento auto: $label")
        }
    }

    private fun build() {
        page.removeAllViews()
        page.addView(hero())
        page.addView(todo)
        page.addView(crashNotice.view)
        page.addView(tiles(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(this, 116)).apply {
            topMargin = dp(this@MainActivity, 14)
        })

        // ---- auto ----
        val car = PhoneUi.section(this, getString(R.string.setup_section_car))
        PhoneUi.row(car, R.drawable.ic_widgets, PhoneUi.BLUE, getString(R.string.setup_car_widgets_title),
            getString(R.string.setup_car_widgets_sub)) {
            startActivity(Intent(this, WidgetCenterActivity::class.java))
        }
        // Profili del primo avvio (SetupProfile): qui chiedono sempre conferma.
        profileRow = PhoneUi.row(car, R.drawable.ic_widgets, PhoneUi.GREEN, getString(R.string.profile_title), profileLabel()) {
            startActivity(Intent(this, SetupProfileActivity::class.java))
        }
        PhoneUi.row(car, R.drawable.ic_obd, dev.openboxauto.obd.ObdUi.ACCENT, getString(R.string.obd_settings_title),
            getString(R.string.obd_settings_row)) {
            startActivity(Intent(this, ObdSettingsActivity::class.java))
        }
        garageRow = PhoneUi.row(car, R.drawable.ic_car, PhoneUi.GREEN, getString(R.string.garage_title),
            GarageUi.mainSubtitle(this)) {
            startActivity(Intent(this, GarageActivity::class.java))
        }
        refuelRow = PhoneUi.row(car, R.drawable.ic_fuel, PhoneUi.BLUE, getString(R.string.refuel_title), RefuelUi.mainSubtitle(this)) {
            Garage.current(this).let { c ->
                startActivity(if (c != null && Refuels.fits(c)) RefuelActivity.intent(this, c.id) else Intent(this, GarageActivity::class.java))
            }
        }
        tripLogRow = PhoneUi.row(car, R.drawable.ic_trip, WidgetCenterActivity.TRIP_COLOR, getString(R.string.triplog_title),
            TripLogUi.mainSubtitle(this)) {
            startActivity(Intent(this, TripLogActivity::class.java))
        }
        lateinit var clockRow: PhoneUi.Row
        clockRow = PhoneUi.row(car, R.drawable.ic_clock, PhoneUi.BLUE, getString(R.string.setup_clock_title),
            dev.openboxauto.car.ClockStyle.label(this)) { chooseClock(clockRow) }
        lateinit var batteryRow: PhoneUi.Row
        batteryRow = PhoneUi.row(car, R.drawable.ic_battery, PhoneUi.LAVENDER, getString(R.string.setup_battery_title),
            dev.openboxauto.car.BatteryStyle.label(this)) {
            CardSettings.chooseBattery(this) { batteryRow.subtitle.text = it.label }
        }
        lateinit var speedRow: PhoneUi.Row
        speedRow = PhoneUi.row(car, R.drawable.ic_speed, PhoneUi.CORAL, getString(R.string.setup_speed_title),
            dev.openboxauto.car.SpeedStyle.label(this)) {
            CardSettings.chooseSpeed(this) { speedRow.subtitle.text = it.label }
        }
        lateinit var weatherRow: PhoneUi.Row
        weatherRow = PhoneUi.row(car, R.drawable.ic_cloud, PhoneUi.AMBER, getString(R.string.setup_weather_style_title),
            dev.openboxauto.car.WeatherStyle.label(this)) {
            CardSettings.chooseWeather(this) { weatherRow.subtitle.text = it.label }
        }
        tempRow = PhoneUi.row(car, R.drawable.ic_thermo, PhoneUi.CORAL, getString(R.string.temp_unit_title), Temperature.label(this)) {
            Temperature.choose(this) { showTemperatureUnit() }
        }
        lateinit var unitsRow: PhoneUi.Row
        unitsRow = PhoneUi.row(car, R.drawable.ic_speed, PhoneUi.GREEN, getString(R.string.units_title), Units.label(this)) {
            Units.choose(this) { unitsRow.subtitle.text = Units.label(this) }
        }
        lateinit var musicRow: PhoneUi.Row
        musicRow = PhoneUi.row(car, R.drawable.ic_music, PhoneUi.GREEN, getString(R.string.setup_music_style_title),
            dev.openboxauto.car.MediaStyle.label(this)) {
            CardSettings.chooseMedia(this) { musicRow.subtitle.text = it.label }
        }
        lateinit var musicAppRow: PhoneUi.Row
        musicAppRow = PhoneUi.row(car, R.drawable.ic_music, PhoneUi.GREEN, getString(R.string.dash_music_app),
            MusicApp.label(this)) {
            CardSettings.chooseMusicApp(this) { musicAppRow.subtitle.text = MusicApp.label(this) }
        }
        // Radio via internet: stili, misura della scheda e nazioni (radio/RadioPrefs.kt).
        lateinit var radioRow: PhoneUi.Row
        radioRow = PhoneUi.row(car, R.drawable.ic_radio, dev.openboxauto.car.RadioCard.ACCENT, getString(R.string.radio_widget),
            dev.openboxauto.radio.RadioPrefs.countryLabel(this)) {
            dev.openboxauto.car.SettingsUi.open(this, false) { radioRow.subtitle.text = dev.openboxauto.radio.RadioPrefs.countryLabel(this) }
        }
        // Mentre prova le stazioni, a che punto e'.
        radioRow.subtitle.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            private val paint = { radioRow.subtitle.text = dev.openboxauto.radio.RadioPrefs.countryLabel(this@MainActivity) }
            override fun onViewAttachedToWindow(v: View) = dev.openboxauto.radio.Radio.addListener(paint)
            override fun onViewDetachedFromWindow(v: View) = dev.openboxauto.radio.Radio.removeListener(paint)
        })
        PhoneUi.row(car, R.drawable.ic_smart_home, PhoneUi.GREEN, getString(R.string.smart_card), getString(R.string.smart_row_sub)) {
            startActivity(Intent(this, SmartHomeActivity::class.java))
        }
        PhoneUi.row(car, R.drawable.ic_call, PhoneUi.GREEN, getString(R.string.calls_card), getString(R.string.calls_row_sub)) {
            startActivity(Intent(this, CallsActivity::class.java))
        }
        lateinit var tripRow: PhoneUi.Row
        tripRow = PhoneUi.row(car, R.drawable.ic_trip, dev.openboxauto.WidgetCenterActivity.TRIP_COLOR, getString(R.string.setup_trip_style_title),
            dev.openboxauto.car.TripStyle.label(this)) {
            CardSettings.chooseTrip(this) { tripRow.subtitle.text = it.label }
        }
        lateinit var agendaRow: PhoneUi.Row
        agendaRow = PhoneUi.row(car, R.drawable.ic_event, dev.openboxauto.WidgetCenterActivity.CAL_COLOR, getString(R.string.setup_agenda_style_title),
            dev.openboxauto.car.AgendaStyle.label(this)) {
            CardSettings.chooseAgenda(this) { agendaRow.subtitle.text = it.label }
        }
        lateinit var parkingRow: PhoneUi.Row
        parkingRow = PhoneUi.row(car, R.drawable.ic_parking, dev.openboxauto.WidgetCenterActivity.PARK_COLOR, getString(R.string.setup_parking_style_title),
            dev.openboxauto.car.ParkingStyle.label(this)) {
            CardSettings.chooseParking(this) { parkingRow.subtitle.text = it.label }
        }
        PhoneUi.row(car, R.drawable.ic_clock, dev.openboxauto.WidgetCenterActivity.PARK_COLOR, getString(R.string.parkt_row_title),
            getString(R.string.parkt_row_sub)) { ParkTimerDialog(this).show() }
        lateinit var statusRow: PhoneUi.Row
        statusRow = PhoneUi.row(car, R.drawable.ic_signal, dev.openboxauto.car.StatusCard.ACCENT, getString(R.string.setup_status_style_title),
            dev.openboxauto.car.StatusStyle.label(this)) {
            CardSettings.chooseStatus(this) { statusRow.subtitle.text = it.label }
        }
        PhoneUi.switchRow(car, R.drawable.ic_dashboard, PhoneUi.GREEN, getString(R.string.setup_start_widgets_title),
            getString(R.string.setup_start_widgets_off), WidgetPrefs.startWithWidgets(this),
            subtitleOn = getString(R.string.setup_start_widgets_on)) {
            WidgetPrefs.setStartWithWidgets(this, it)
        }
        PhoneUi.row(car, R.drawable.ic_star, PhoneUi.AMBER, getString(R.string.setup_favorites_title),
            getString(R.string.setup_favorites_sub)) { chooseFavorites() }
        lateinit var favSizeRow: PhoneUi.Row
        favSizeRow = PhoneUi.row(car, R.drawable.ic_star, PhoneUi.AMBER, getString(R.string.fav_size_title),
            dev.openboxauto.car.FavoritesSize.label(this)) {
            CardSettings.chooseFavoritesSize(this) { favSizeRow.subtitle.text = it.label }
        }
        lateinit var favStyleRow: PhoneUi.Row
        favStyleRow = PhoneUi.row(car, R.drawable.ic_star, 0xFFFF9BD2.toInt(), getString(R.string.dash_set_favorites_style),
            dev.openboxauto.car.FavoritesStyle.label(this)) {
            CardSettings.chooseFavoritesStyle(this) { favStyleRow.subtitle.text = it.label }
        }
        autoStartRow = PhoneUi.row(car, R.drawable.ic_play, PhoneUi.CORAL, getString(R.string.setup_autostart_title),
            AutoStartPrefs.describe(this)) {
            AutoStartDialog.show(this) { autoStartRow?.subtitle?.text = AutoStartPrefs.describe(this) }
        }
        val zoomRow = PhoneUi.row(car, R.drawable.ic_zoom, PhoneUi.LAVENDER, getString(R.string.setup_zoom_title),
            ZoomPrefs.label(ZoomPrefs.percent(this)))
        zoomRow.view.isClickable = true
        zoomRow.view.setOnClickListener { chooseZoom(zoomRow) }
        // Risoluzione dei riquadri: tripla di base, piu' bassa per alleggerire il telefono.
        lateinit var renderRow: PhoneUi.Row
        renderRow = PhoneUi.row(car, R.drawable.ic_fullscreen, PhoneUi.LAVENDER, getString(R.string.render_title),
            dev.openboxauto.car.RenderScale.label(this, dev.openboxauto.car.RenderScale.factor(this))) {
            chooseRenderScale(renderRow)
        }
        // Riquadri grandi: da Android 16 le app solo verticali vanno in orizzontale (RenderScale).
        if (dev.openboxauto.car.RenderScale.largeAvailable) {
            PhoneUi.switchRow(car, R.drawable.ic_fullscreen, PhoneUi.LAVENDER, getString(R.string.render_large_title),
                getString(R.string.render_large_off), dev.openboxauto.car.RenderScale.large(this),
                subtitleOn = getString(R.string.render_large_on)) {
                dev.openboxauto.car.RenderScale.setLarge(this, it)
            }
        }
        // App che dall'auto tornano sul telefono con le misure sbagliate: riavvio (PhoneReturn).
        lateinit var returnRow: PhoneUi.Row
        returnRow = PhoneUi.row(car, R.drawable.ic_phone, PhoneUi.LAVENDER, getString(R.string.phone_return_title),
            phoneReturnLabel()) { choosePhoneReturn(returnRow) }
        dockRow = PhoneUi.row(car, R.drawable.ic_pin, PhoneUi.PINK, getString(R.string.setup_dock_title), dockLabel()) { chooseDock() }
        lateinit var keyboardRow: PhoneUi.Row
        keyboardRow = PhoneUi.row(car, R.drawable.ic_keyboard, PhoneUi.LAVENDER, getString(R.string.setup_keyboard_title), keyboardLabel()) { chooseKeyboard(keyboardRow) }
        // Questo telefono sull'auto di un altro (mirror/).
        PhoneUi.row(car, R.drawable.ic_send, PhoneUi.BLUE, getString(R.string.mirror_send_title), getString(R.string.mirror_send_row)) {
            startActivity(Intent(this, dev.openboxauto.mirror.MirrorSendActivity::class.java))
        }
        if (DrivingPrefs.SWITCH_AVAILABLE) {
            PhoneUi.switchRow(car, R.drawable.ic_movie, PhoneUi.CORAL, getString(R.string.setup_video_motion_title),
                getString(R.string.setup_video_motion_off),
                DrivingPrefs.videoInMotion(this),
                subtitleOn = getString(R.string.setup_video_motion_on)) { DrivingPrefs.setVideoInMotion(this, it) }
        }
        PhoneUi.switchRow(car, R.drawable.ic_fullscreen, PhoneUi.CORAL, getString(R.string.setup_youtube_full_title),
            getString(R.string.setup_youtube_full_off), dev.openboxauto.car.YouTubeFull.enabled(this),
            subtitleOn = getString(R.string.setup_youtube_full_on)) { dev.openboxauto.car.YouTubeFull.setEnabled(this, it) }
        // Avvisi dei messaggi sull'auto: leggono le notifiche, come la scheda Musica.
        PhoneUi.switchRow(car, R.drawable.ic_message, PhoneUi.BLUE, getString(R.string.msg_setup_title),
            getString(R.string.msg_setup_off), MessageAlerts.enabled(this),
            subtitleOn = getString(if (MediaListener.isEnabled(this)) R.string.msg_setup_on else R.string.msg_setup_no_access)) {
            MessageAlerts.setEnabled(this, it)
        }
        lateinit var msgAppsRow: PhoneUi.Row
        msgAppsRow = PhoneUi.row(car, R.drawable.ic_apps, PhoneUi.BLUE, getString(R.string.msg_apps_title),
            messageAppsLabel()) { chooseMessageApps(msgAppsRow) }
        // Leggi e Rispondi sulla striscia (MessageVoiceActivity).
        msgVoiceRow = PhoneUi.row(car, R.drawable.ic_mic, PhoneUi.BLUE, getString(R.string.msgv_title),
            MessageVoicePrefs.describe(this)) { startActivity(Intent(this, MessageVoiceActivity::class.java)) }
        // Tasti del volante per YouTube, browser e altre app che non sono media di Android Auto.
        PhoneUi.switchRow(car, R.drawable.ic_music, PhoneUi.GREEN, getString(R.string.media_relay_title),
            getString(R.string.media_relay_off), MediaRelay.enabled(this),
            subtitleOn = getString(R.string.media_relay_on)) { MediaRelay.setEnabled(this, it) }
        // Avanti/indietro del volante per riquadri e schede (WheelKeys). Senza l'accesso alle
        // notifiche play e pausa non si potrebbero girare alla musica: i tasti restano com'erano.
        PhoneUi.switchRow(car, R.drawable.ic_fullscreen, PhoneUi.GREEN, getString(R.string.wheel_panes_title),
            getString(R.string.wheel_panes_off), WheelKeys.enabled(this),
            subtitleOn = getString(if (MediaListener.isEnabled(this)) R.string.wheel_panes_on else R.string.wheel_panes_no_access)) {
            WheelKeys.setEnabled(this, it)
        }
        PhoneUi.addSection(page, car)

        // ---- avvisi autovelox ----
        dev.openboxauto.cams.SpeedCamUi(this).addSection(page)
        driveAlerts.addSection(page)

        // ---- telefono ----
        val phone = PhoneUi.section(this, getString(R.string.setup_section_phone))
        PhoneUi.row(phone, R.drawable.ic_dashboard, PhoneUi.GREEN, getString(R.string.setup_open_dashboard_title),
            getString(R.string.setup_open_dashboard_sub)) { openDashboard() }
        PhoneUi.row(phone, R.drawable.ic_widgets, PhoneUi.BLUE, getString(R.string.setup_phone_widgets_title),
            getString(R.string.setup_phone_widgets_sub)) {
            startActivity(Intent(this, WidgetCenterActivity::class.java).putExtra(WidgetCenterActivity.EXTRA_PHONE, true))
        }
        PhoneUi.addSection(page, phone)

        // ---- destinazioni rapide ----
        val dest = PhoneUi.section(this, getString(R.string.setup_section_destinations))
        Destinations.all(this).forEach { p ->
            val icon = when (p.id) { "home" -> R.drawable.ic_home; "work" -> R.drawable.ic_car; else -> R.drawable.ic_star }
            lateinit var r: PhoneUi.Row
            r = PhoneUi.row(dest, icon, PhoneUi.GREEN, p.label, p.address.ifBlank { getString(R.string.setup_destination_empty) }) {
                editDestination(p.id, r)
            }
        }
        // Stile della scheda Destinazioni (car/DestinationsStyle.kt).
        lateinit var destStyleRow: PhoneUi.Row
        destStyleRow = PhoneUi.row(dest, R.drawable.ic_star, PhoneUi.GREEN, getString(R.string.dash_set_destinations_style),
            dev.openboxauto.car.DestinationsStyle.label(this)) {
            CardSettings.chooseDestinationsStyle(this) { destStyleRow.subtitle.text = it.label }
        }
        // Stile della scheda Navigazione (car/NavStyle.kt).
        lateinit var navStyleRow: PhoneUi.Row
        navStyleRow = PhoneUi.row(dest, R.drawable.ic_navigation, PhoneUi.GREEN, getString(R.string.dash_set_nav_style),
            dev.openboxauto.car.NavStyle.label(this)) {
            CardSettings.chooseNavStyle(this) { navStyleRow.subtitle.text = it.label }
        }
        // Navigatore in cui partono le Destinazioni (Maps o Waze).
        lateinit var navRow: PhoneUi.Row
        navRow = PhoneUi.row(dest, R.drawable.ic_navigation, PhoneUi.GREEN, getString(R.string.nav_app_title),
            getString(Navigators.preferred(this).labelRes)) { chooseNavigator(navRow) }
        // Manovra di Maps sul quadro strumenti dell'auto (car/ClusterNav.kt).
        PhoneUi.switchRow(dest, R.drawable.ic_speed, PhoneUi.GREEN, getString(R.string.cluster_title),
            getString(R.string.cluster_off), dev.openboxauto.car.ClusterNav.enabled(this),
            subtitleOn = getString(R.string.cluster_on)) { dev.openboxauto.car.ClusterNav.setEnabled(this, it) }
        PhoneUi.addSection(page, dest)

        // ---- assistente ----
        val ai = PhoneUi.section(this, getString(R.string.setup_section_voice))
        val aiRow = PhoneUi.row(ai, R.drawable.ic_mic, PhoneUi.BLUE, getString(R.string.setup_assistant_title),
            AiAssistants.describe(this, AiAssistants.selected(this)))
        aiRow.view.isClickable = true
        aiRow.view.setOnClickListener { chooseAssistant(aiRow) }
        PhoneUi.row(ai, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.voice_help_title), getString(R.string.voice_help_sub)) {
            AlertDialog.Builder(this).setTitle(getString(R.string.voice_help_title)).setMessage(getString(R.string.voice_help_text))
                .setPositiveButton(android.R.string.ok, null).show()
        }
        PhoneUi.addSection(page, ai)

        // ---- telefono in auto ----
        val panel = PhoneUi.section(this, getString(R.string.setup_section_phone_in_car))
        PhoneUi.row(panel, R.drawable.ic_power, PhoneUi.GREY, getString(R.string.setup_panel_off_title),
            getString(R.string.setup_panel_off_sub)) { PhonePanel.set(false) }
        PhoneUi.switchRow(panel, R.drawable.ic_phone, PhoneUi.GREY, getString(R.string.setup_panel_auto_title),
            null, PhonePanel.autoOff(this)) { PhonePanel.setAutoOff(this, it) }
        PhoneUi.row(panel, R.drawable.ic_moon, PhoneUi.GREY, getString(R.string.setup_standby_title), getString(R.string.setup_standby_sub)) {
            startActivity(Intent(this, StandbyActivity::class.java))
        }
        PhoneUi.addSection(page, panel)

        // ---- backup ----
        backup.addSection(page)

        // ---- diagnosi ----
        val diag = PhoneUi.section(this, getString(R.string.setup_section_diagnostics))
        PhoneUi.row(diag, R.drawable.ic_list, PhoneUi.BLUE, getString(R.string.guide_reopen_title),
            getString(R.string.guide_reopen_sub)) { startActivity(Intent(this, SetupGuideActivity::class.java)) }
        serviceRow = PhoneUi.row(diag, R.drawable.ic_link, PhoneUi.GREEN, getString(R.string.service_row_title), ServiceBridge.status()) {
            fixService()
        }
        PhoneUi.row(diag, R.drawable.ic_settings, PhoneUi.GREY, getString(R.string.setup_install_title), InstallSource.describe(this))
        PhoneUi.row(diag, R.drawable.ic_car, PhoneUi.AMBER, getString(R.string.install_play_title), InstallSourceUi.subtitle(this)) { InstallSourceUi.ask(this) }
        if (!InstallSource.reallyFromPlay(this)) updateRows(diag) // dal Play Store si aggiorna da li'
        logView = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFB8C0CA.toInt())
            setTextIsSelectable(true)
            setPadding(dp(this@MainActivity, 14), 0, dp(this@MainActivity, 14), dp(this@MainActivity, 14))
            visibility = View.GONE
        }
        val logRow = PhoneUi.row(diag, R.drawable.ic_list, PhoneUi.GREY, getString(R.string.setup_log_title), getString(R.string.setup_log_open))
        logRow.view.isClickable = true
        logRow.view.setOnClickListener {
            val open = logView.visibility != View.VISIBLE
            logView.visibility = if (open) View.VISIBLE else View.GONE
            logRow.subtitle.text = getString(if (open) R.string.setup_log_close else R.string.setup_log_open)
            if (open) logView.text = Diag.text()
        }
        diag.addView(logView)
        crashRow = dev.openboxauto.crash.CrashUi.row(this, diag)
        PhoneUi.addSection(page, diag)
    }

    /** Intestazione: nome, versione, stato dell'auto e del servizio. */
    private fun hero(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 20), dp(context, 20), dp(context, 20), dp(context, 18))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF1C3D7A.toInt(), 0xFF3A1F6E.toInt(), 0xFF6A2C70.toInt())).apply {
            cornerRadius = dp(context, 24).toFloat()
        }
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            // Logo: il simbolo dell'icona e il nome, "OpenBox" bianco e "Auto" azzurro.
            addView(android.widget.ImageView(context).apply {
                setImageResource(R.drawable.logo_mark)
                elevation = dp(context, 4).toFloat()
            }, LinearLayout.LayoutParams(dp(context, 56), dp(context, 56)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 14), 0, 0, 0)
                addView(TextView(context).apply {
                    text = android.text.SpannableString("OpenBoxAuto").apply {
                        setSpan(android.text.style.ForegroundColorSpan(0xFF4FA3FF.toInt()), 7, 11,
                            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    setTextColor(PhoneUi.TEXT)
                    textSize = 26f
                    letterSpacing = -0.01f
                    typeface = Typeface.DEFAULT_BOLD
                })
                addView(TextView(context).apply {
                    text = context.getString(R.string.setup_version, BuildConfig.VERSION_NAME)
                    setTextColor(0xCCFFFFFF.toInt())
                    textSize = 13f
                })
            })
        })
        carPill = PhoneUi.pill(context, context.getString(R.string.setup_car_none), false)
        servicePill = PhoneUi.pill(context, context.getString(R.string.setup_pill_service_wait), false)
        addView(LinearLayout(context).apply {
            setPadding(0, dp(context, 16), 0, 0)
            addView(carPill)
            addView(servicePill, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(context, 8)
            })
        })
        serviceButton = TextView(context).apply {
            text = context.getString(R.string.setup_todo_service_title)
            setTextColor(0xFF1A1F27.toInt())
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = PhoneUi.rounded(PhoneUi.TEXT, dp(context, 22).toFloat())
            setOnClickListener { fixService() }
            visibility = View.GONE
        }
        addView(serviceButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 44)).apply {
            topMargin = dp(context, 14)
        })
    }

    /** Due riquadri grandi: dashboard del telefono e sfondo dell'auto. */
    private fun tiles(): View = LinearLayout(this).apply {
        fun tile(title: String, sub: String, icon: Int, colors: IntArray, onClick: () -> Unit) = FrameLayout(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
                cornerRadius = dp(context, 22).toFloat()
            }
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), null, PhoneUi.rounded(0xFFFFFFFF.toInt(), dp(context, 22).toFloat()))
            setPadding(dp(context, 16), dp(context, 14), dp(context, 16), dp(context, 14))
            addView(ImageView(context).apply { setImageResource(icon); alpha = 0.95f },
                FrameLayout.LayoutParams(dp(context, 30), dp(context, 30), Gravity.TOP or Gravity.START))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = title; setTextColor(PhoneUi.TEXT); textSize = 16f; typeface = Typeface.DEFAULT_BOLD
                })
                addView(TextView(context).apply { text = sub; setTextColor(0xDDFFFFFF.toInt()); textSize = 12f })
            }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START))
            setOnClickListener { onClick() }
        }
        addView(tile(context.getString(R.string.setup_tile_dashboard), context.getString(R.string.setup_tile_dashboard_sub), R.drawable.ic_dashboard,
            intArrayOf(0xFF0F9B8E.toInt(), 0xFF2CB1FF.toInt())) { openDashboard() }
                .apply { setOnLongClickListener { pinDashboard(); true } },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(context, 7) })
        addView(tile(context.getString(R.string.setup_tile_theme), context.getString(R.string.setup_tile_theme_sub), R.drawable.ic_palette,
            intArrayOf(0xFFE84393.toInt(), 0xFFFF8A3D.toInt())) {
            startActivity(Intent(context, CarThemeActivity::class.java))
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(context, 7) })
    }

    /** Servizio fermo: la guida (accoppiamento, avvio, comando dal PC). */
    private fun fixService() {
        startActivity(Intent(this, ServiceGuideActivity::class.java))
    }

    private fun openDashboard() = startActivity(Intent(this, PhoneDashboardActivity::class.java))

    /**
     * Tocco lungo sulla casella «Dashboard»: chiede al launcher di mettere sulla Home il
     * collegamento «Dashboard» (res/xml/shortcuts.xml; il launcher mostra la sua conferma).
     * Sostituisce la seconda icona "OpenBox Dashboard", che sembrava un doppione dell'app.
     */
    private fun pinDashboard() {
        val sm = getSystemService(android.content.pm.ShortcutManager::class.java)
        val ok = sm != null && sm.isRequestPinShortcutSupported && runCatching {
            sm.requestPinShortcut(android.content.pm.ShortcutInfo.Builder(this, "dashboard").build(), null)
        }.onFailure { Diag.error("collegamento della dashboard sulla Home", it) }.getOrDefault(false)
        if (!ok) android.widget.Toast.makeText(this, R.string.setup_dashboard_pin_unsupported, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun profileLabel() = getString(SetupProfiles.current(this)?.title ?: R.string.profile_custom)

    private fun dockLabel() = getString(if (DockPrefs.enabled(this)) R.string.setup_dock_on else R.string.setup_dock_off)

    // ---- scelte ----

    private fun chooseDock() {
        val labels = arrayOf(getString(R.string.setup_dock_choice_hidden), getString(R.string.setup_dock_choice_dock))
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.setup_dock_dialog_title))
            .setSingleChoiceItems(labels, if (DockPrefs.enabled(this)) 1 else 0) { d, which ->
                DockPrefs.set(this, which == 1)
                dockRow?.subtitle?.text = dockLabel()
                d.dismiss()
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    private fun keyboardLabel() = getString(if (KeyboardPrefs.own(this)) R.string.setup_keyboard_choice_own else R.string.setup_keyboard_choice_aa)

    private fun chooseKeyboard(row: PhoneUi.Row) {
        val labels = arrayOf(getString(R.string.setup_keyboard_choice_aa), getString(R.string.setup_keyboard_choice_own))
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.setup_keyboard_dialog_title))
            .setSingleChoiceItems(labels, if (KeyboardPrefs.own(this)) 1 else 0) { d, which ->
                KeyboardPrefs.set(this, which == 1)
                row.subtitle?.text = keyboardLabel()
                d.dismiss()
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        debugExtras(intent)
        askFavoritesIfRequested(intent)
    }

    /** Dal "+" della scheda Preferiti sulla dashboard del telefono: apre subito la scelta. */
    private fun askFavoritesIfRequested(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_CHOOSE_FAVORITES, false) == true) {
            i.removeExtra(EXTRA_CHOOSE_FAVORITES)
            window.decorView.post { chooseFavorites() }
        }
    }

    companion object {
        const val EXTRA_CHOOSE_FAVORITES = "choose_favorites"
    }

    /**
     * Solo build di debug, per le prove da adb:
     *   --es debug_dest "home=Piazza del Duomo, Milano"   (vuoto dopo "=" la toglie)
     *   --es debug_widgets "calendar,nav"                 (le aggiunge ad auto e telefono)
     *   --es debug_music_app com.spotify.music            (app musicale predefinita; "" = nessuna)
     *   --ez debug_guide true                             (configurazione guidata come la prima volta)
     *   --es debug_profile TRAVEL                         (profilo delle schede senza conferma; "" = annulla l'ultimo)
     */
    private fun debugExtras(i: Intent?) {
        if (!BuildConfig.DEBUG || i == null) return
        if (i.getBooleanExtra("debug_guide", false)) {
            i.removeExtra("debug_guide")
            SetupGuideActivity.setDone(this, false)
            Diag.log("Debug: configurazione guidata come alla prima apertura")
            startActivity(Intent(this, SetupGuideActivity::class.java))
        }
        i.getStringExtra("debug_dest")?.split("=", limit = 2)?.takeIf { it.size == 2 }
            ?.let { (id, addr) -> Destinations.save(this, id, null, addr) }
        i.getStringExtra("debug_profile")?.let { name ->
            val p = SetupProfile.entries.firstOrNull { it.name == name }
            if (p != null) SetupProfiles.apply(this, p, SetupProfiles.change(this, p))
            else SetupProfiles.undo(this)?.let { SetupProfiles.undo(this, SetupProfiles.undoChange(this, it)) }
        }
        i.getStringExtra("debug_clock")?.let { dev.openboxauto.car.ClockStyle.set(this, it) }
        i.getStringExtra("debug_battery")?.let { dev.openboxauto.car.BatteryStyle.set(this, it) }
        i.getStringExtra("debug_speed")?.let { dev.openboxauto.car.SpeedStyle.set(this, it) }
        i.getStringExtra("debug_weather")?.let { dev.openboxauto.car.WeatherStyle.set(this, it) }
        i.getStringExtra("debug_music")?.let { dev.openboxauto.car.MediaStyle.set(this, it) }
        i.getStringExtra("debug_music_app")?.let { MusicApp.set(this, it.ifBlank { null }) }
        i.getStringExtra("debug_trip")?.let { dev.openboxauto.car.TripStyle.set(this, it) }
        i.getStringExtra("debug_agenda")?.let { dev.openboxauto.car.AgendaStyle.set(this, it) }
        i.getStringExtra("debug_parking")?.let { dev.openboxauto.car.ParkingStyle.set(this, it) }
        i.getStringExtra("debug_status")?.let { dev.openboxauto.car.StatusStyle.set(this, it) }
        i.getStringExtra("debug_favorites")?.let { dev.openboxauto.car.FavoritesSize.set(this, it) }
        i.getStringExtra("debug_nav_style")?.let { dev.openboxauto.car.NavStyle.set(this, it) }
        i.getStringExtra("debug_destinations_style")?.let { dev.openboxauto.car.DestinationsStyle.set(this, it) }
        i.getStringExtra("debug_favorites_style")?.let { dev.openboxauto.car.FavoritesStyle.set(this, it) }
        // Ripristino da un file senza il selettore (che non accetta i tocchi di adb), es.
        // --es debug_restore file:///sdcard/Android/data/dev.openboxauto/files/b.zip
        i.getStringExtra("debug_restore")?.let { backup.load(android.net.Uri.parse(it)) }
        // Salvataggio senza selettore, stesso riepilogo finale; --ez debug_no_addresses true
        // come la casella tolta: --es debug_backup file:///sdcard/Android/data/dev.openboxauto/files/b.zip
        i.getStringExtra("debug_backup")?.let {
            backup.saveTo(android.net.Uri.parse(it), !i.getBooleanExtra("debug_no_addresses", false),
                i.getBooleanExtra("debug_places", false))
        }
        i.getStringExtra("debug_widgets")?.split(",")?.let { add ->
            for (ph in listOf(false, true)) {
                WidgetPrefs.setEnabled(this, (WidgetPrefs.enabledIds(this, ph) + add).distinct(), ph)
            }
        }
    }

    /** Nome (solo per "Preferito") e indirizzo di una destinazione rapida; vuoto = tolta. */
    private fun editDestination(id: String, row: PhoneUi.Row) {
        CardSettings.editDestination(this, id) { saved ->
            row.title.text = saved.label
            row.subtitle.text = saved.address.ifBlank { getString(R.string.setup_destination_empty) }
        }
    }

    /** Stile della scheda Ora, per l'auto e per la dashboard del telefono. */
    private fun chooseClock(row: PhoneUi.Row) {
        CardSettings.chooseClock(this) { row.subtitle.text = it.label }
    }

    private fun messageAppsLabel(): String {
        val n = MessageAlerts.muted(this).size
        return if (n == 0) getString(R.string.msg_apps_all) else resources.getQuantityString(R.plurals.msg_apps_muted, n, n)
    }

    /** App di messaggi da cui arrivano gli avvisi sull'auto: tutte accese di base. */
    private fun chooseMessageApps(row: PhoneUi.Row) {
        val apps = MessageAlerts.candidates(this)
        val dialog = AlertDialog.Builder(this).setTitle(getString(R.string.msg_apps_dialog_title))
        if (apps.isEmpty()) {
            dialog.setMessage(getString(R.string.msg_apps_none)).setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val muted = MessageAlerts.muted(this)
        val checked = BooleanArray(apps.size) { apps[it].first !in muted }
        dialog.setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(getString(R.string.setup_save)) { _, _ ->
                // Le esclusioni di app non piu' in elenco (disinstallate) restano.
                val shown = apps.map { it.first }.toSet()
                MessageAlerts.setMuted(this, muted.filter { it !in shown }.toSet() +
                    apps.indices.filter { !checked[it] }.map { apps[it].first })
                row.subtitle.text = messageAppsLabel()
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    private fun chooseRenderScale(row: PhoneUi.Row) {
        val rs = dev.openboxauto.car.RenderScale
        val choices = rs.choices
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.render_title))
            .setSingleChoiceItems(choices.map { rs.label(this, it) }.toTypedArray(),
                choices.indexOf(rs.factor(this)).coerceAtLeast(0)) { d, which ->
                rs.set(this, choices[which])
                Diag.log("Risoluzione dei riquadri scelta: x${choices[which]}")
                row.subtitle.text = rs.label(this, choices[which])
                d.dismiss()
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    private fun chooseZoom(row: PhoneUi.Row) {
        val choices = ZoomPrefs.choices
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.setup_zoom_dialog_title))
            .setSingleChoiceItems(choices.map { ZoomPrefs.label(it) }.toTypedArray(),
                choices.indexOf(ZoomPrefs.percent(this)).coerceAtLeast(0)) { d, which ->
                ZoomPrefs.set(this, choices[which])
                Diag.log("Zoom delle app sull'auto: ${choices[which]}%")
                row.subtitle.text = ZoomPrefs.label(choices[which])
                d.dismiss()
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    /** Sceglie fra i navigatori installati quello delle Destinazioni. */
    private fun chooseNavigator(row: PhoneUi.Row) {
        val choices = Navigators.installed(this).ifEmpty { listOf(Navigators.preferred(this)) }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.nav_app_title))
            .setSingleChoiceItems(choices.map { getString(it.labelRes) }.toTypedArray(),
                choices.indexOf(Navigators.preferred(this))) { d, which ->
                Navigators.setPreferred(this, choices[which])
                row.subtitle.text = getString(choices[which].labelRes)
                d.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseAssistant(row: PhoneUi.Row) {
        val choices = AiAssistants.all
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.setup_assistant_title))
            .setSingleChoiceItems(choices.map { AiAssistants.describe(this, it) }.toTypedArray(),
                choices.indexOf(AiAssistants.selected(this))) { d, which ->
                AiAssistants.select(this, choices[which].id)
                row.subtitle.text = AiAssistants.describe(this, choices[which])
                d.dismiss()
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    /** Scelta dei preferiti dal telefono: elenco delle app con le caselle. */
    private fun phoneReturnLabel(): String {
        val chosen = dev.openboxauto.car.PhoneReturn.chosen(this)
        if (chosen.isEmpty()) return getString(R.string.phone_return_none)
        val names = dev.openboxauto.car.PhoneReturn.launcherApps(this).filter { it.first in chosen }.map { it.second }
        return getString(R.string.phone_return_some, names.ifEmpty { chosen.toList() }.joinToString(", "))
    }

    /** Scelta delle app da riavviare quando tornano dall'auto al telefono. */
    private fun choosePhoneReturn(row: PhoneUi.Row) {
        val apps = dev.openboxauto.car.PhoneReturn.launcherApps(this)
        val current = dev.openboxauto.car.PhoneReturn.chosen(this)
        val checked = BooleanArray(apps.size) { apps[it].first in current }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.phone_return_title))
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(getString(R.string.setup_save)) { _, _ ->
                // Si tengono anche le app scelte che ora non hanno un'icona (disinstallate o nascoste).
                val shown = apps.map { it.first }.toSet()
                val chosen = apps.indices.filter { checked[it] }.map { apps[it].first } + current.filter { it !in shown }
                dev.openboxauto.car.PhoneReturn.setChosen(this, chosen)
                row.subtitle.text = phoneReturnLabel()
                Diag.log("App da riavviare al ritorno sul telefono: ${chosen.size}")
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    private fun chooseFavorites() {
        val pm = packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
        )
            .filter { it.activityInfo.packageName != packageName }
            .map { "${it.activityInfo.packageName}/${it.activityInfo.name}" to it.loadLabel(pm).toString() }
            .plus(dev.openboxauto.car.CarMirrorActivity.COMPONENT to getString(R.string.mirror_app))
            .plus(dev.openboxauto.car.CarRadioActivity.COMPONENT to getString(R.string.radio_name))
            .sortedBy { it.second.lowercase() }
        val current = LauncherPrefs.favorites(this)
        val checked = BooleanArray(apps.size) { apps[it].first in current }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.setup_favorites_title))
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(getString(R.string.setup_save)) { _, _ ->
                // Si tiene l'ordine dei preferiti gia' scelti, i nuovi vanno in fondo.
                val chosen = apps.indices.filter { checked[it] }.map { apps[it].first }
                val ordered = current.filter { it in chosen } + chosen.filter { it !in current }
                LauncherPrefs.setFavorites(this, ordered)
                Diag.log("Preferiti dell'auto: ${ordered.size}")
            }
            .setNeutralButton(getString(R.string.setup_clear_recents)) { _, _ ->
                LauncherPrefs.clearRecents(this)
                Diag.log("Recenti dell'auto svuotati")
            }
            .setNegativeButton(getString(R.string.setup_cancel), null)
            .show()
    }

    // ---- aggiornamenti (Release di GitHub, spento di base) ----
    private var updateRow: PhoneUi.Row? = null
    private var updateUrl: String? = null

    /** Riga «Cerca aggiornamenti»: l'interruttore lo accende; con una versione nuova il tocco la apre. */
    private fun updateRows(card: LinearLayout) {
        val sw = Switch(this).apply { isChecked = UpdateCheck.enabled(this@MainActivity) }
        val row = PhoneUi.row(card, R.drawable.ic_cloud, PhoneUi.BLUE, getString(R.string.update_title),
            getString(if (sw.isChecked) R.string.update_sub_on else R.string.update_sub_off), sw) {
            val url = updateUrl
            if (url != null && sw.isChecked) openUrl(url) else sw.toggle()
        }
        updateRow = row
        sw.setOnCheckedChangeListener { _, on ->
            UpdateCheck.setEnabled(this, on)
            updateUrl = null
            row.subtitle.text = getString(if (on) R.string.update_sub_on else R.string.update_sub_off)
            if (on) checkUpdates(manual = true)
        }
    }

    private fun checkUpdates(manual: Boolean) {
        updateRow?.subtitle?.text = getString(R.string.update_checking)
        Thread {
            val r = UpdateCheck.check(this)
            runOnUiThread {
                if (isFinishing || !UpdateCheck.enabled(this)) return@runOnUiThread
                val sub = updateRow?.subtitle ?: return@runOnUiThread
                when (r) {
                    is UpdateCheck.Result.Newer -> {
                        updateUrl = r.url
                        sub.text = getString(R.string.update_new_sub, r.version)
                        AlertDialog.Builder(this)
                            .setTitle(getString(R.string.update_new_title, r.version))
                            .setMessage(getString(R.string.update_new_message, BuildConfig.VERSION_NAME))
                            .setPositiveButton(getString(R.string.update_download)) { _, _ -> openUrl(r.url) }
                            .setNegativeButton(getString(R.string.update_later), null)
                            .show()
                    }
                    is UpdateCheck.Result.UpToDate -> sub.text = getString(R.string.update_uptodate, BuildConfig.VERSION_NAME)
                    is UpdateCheck.Result.Unavailable -> sub.text = getString(when {
                        !manual -> R.string.update_sub_on
                        r.noRelease -> R.string.update_unavailable
                        else -> R.string.update_failed
                    })
                }
            }
        }.start()
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            .onFailure { Diag.error("apertura $url", it) }
    }

    private var tempRow: PhoneUi.Row? = null
    private val driveAlerts = dev.openboxauto.drive.DriveAlertsUi(this)

    /** Unita' delle temperature e soglia del ghiaccio scritta con quella. */
    private fun showTemperatureUnit() {
        tempRow?.subtitle?.text = Temperature.label(this)
        driveAlerts.refresh()
    }

    override fun onResume() {
        super.onResume()
        // Ripristino fatto dalla configurazione guidata, sopra questa pagina.
        if (restoresSeen != BackupUi.restores) { restoresSeen = BackupUi.restores; build() }
        // ColorOS congela l'app e il lavoro periodico puo' saltare: la copia arretrata si fa all'apertura.
        AutoBackup.start(this, manual = false)
        InstallSourceUi.showOutcome(this)
        showTemperatureUnit()
        if (UpdateCheck.due(this)) checkUpdates(manual = false)
        autoStartRow?.subtitle?.text = AutoStartPrefs.describe(this)
        msgVoiceRow?.subtitle?.text = MessageVoicePrefs.describe(this)
        garageRow?.subtitle?.text = GarageUi.mainSubtitle(this)
        profileRow?.subtitle?.text = profileLabel()
        tripLogRow?.subtitle?.text = TripLogUi.mainSubtitle(this)
        refuelRow?.subtitle?.text = RefuelUi.mainSubtitle(this)
        crashRow?.let { dev.openboxauto.crash.CrashUi.updateRow(this, it) }
        handler.post(refresh)
    }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        super.onPause()
    }
}
