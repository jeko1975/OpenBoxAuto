package dev.openboxauto

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.DialogInterface
import android.text.Editable
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.openboxauto.PhoneUi.dp
import dev.openboxauto.obd.FuelPrefs
import dev.openboxauto.obd.FuelCountry
import dev.openboxauto.obd.FuelPrices
import dev.openboxauto.obd.FuelStops
import dev.openboxauto.obd.DualFuel
import dev.openboxauto.obd.FuelType
import dev.openboxauto.obd.Obd
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.Locale

/**
 * Finestra di un rifornimento, nuovo o da correggere. Due valori fra volume, prezzo e totale bastano ([PumpValues]); il
 * prezzo dei distributori si prende solo toccandolo. Numeri che non tornano si dicono prima di salvare, e decide l'utente.
 */
class RefuelForm(private val a: Activity, private val carId: String, private val old: Refuel?, private val ask: RefuelReminder.Pending?,
                 private val changed: () -> Unit) {

    private val zone = ZoneId.systemDefault()
    private val unit = FuelPrefs.unit(a)
    private val perVolume = PumpValues.litersPerVolume(unit)
    private val miles = Trip.miles(a)
    private val car = Garage.get(a, carId)
    private val before = Refuels.load(a, carId)
    private val latest = RefuelMath.sorted(before, zone).lastOrNull()

    private val firstDay: LocalDate = old?.day(zone) ?: ask?.let { CarKm.date(it.at) } ?: LocalDate.now()
    private var day = firstDay
    private val twoTanks = DualFuel.of(car?.fuel)?.twoTanks == true
    // Con due serbatoi il pieno visto dal livello e' di benzina; se no si ripropone l'ultimo messo.
    private var fuel = old?.fuel ?: (if (!twoTanks) null else if (ask != null) FuelType.PETROL.key else latest?.fuel?.ifEmpty { null }) ?: FuelType.of(car?.fuel)?.key ?: latest?.fuel?.ifEmpty { null }
        ?: Obd.state.fuelType?.takeIf { Garage.current(a)?.id == carId }?.let { FuelType.ofSae(it)?.key }.orEmpty()
    private var currency = old?.currency ?: latest?.currency ?: runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrDefault("EUR")

    private val values = PumpValues(old?.let { it.liters / perVolume }, old?.pricePerLiter?.let { it * perVolume }, old?.total)
    private val edits = LinkedHashMap<PumpValues.Field, EditText>()
    private var writing = false

    /** Chilometri proposti: dell'auto adesso, o quelli del rifornimento visto dal livello. */
    private val proposed: Double?
    private val proposedGuess: Boolean

    init {
        val now = if (old == null && ask == null) CarKm.of(a, carId) else null
        proposed = old?.km ?: ask?.km ?: now?.km
        proposedGuess = old?.kmGuess ?: ask?.kmGuess ?: (now?.origin == CarKm.Origin.ESTIMATE)
    }

    private val box = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(a, 20), dp(a, 8), dp(a, 20), dp(a, 8))
    }

    private fun label(text: String, to: LinearLayout = box) = TextView(a).apply {
        this.text = text
        textSize = 13f
        maxLines = 1
        setPadding(dp(a, 4), dp(a, 10), 0, 0)
    }.also { to.addView(it) }

    private fun small(text: String?) = TextView(a).apply {
        this.text = text
        textSize = 12f
        setTextColor(PhoneUi.MUTED)
        setPadding(dp(a, 4), 0, dp(a, 4), dp(a, 4))
        visibility = if (text == null) View.GONE else View.VISIBLE
    }.also { box.addView(it) }

    /** Valore da toccare per cambiarlo. */
    private fun choice(name: String, value: () -> String, onClick: (() -> Unit) -> Unit): () -> Unit {
        lateinit var v: TextView
        val line = LinearLayout(a).apply {
            setPadding(dp(a, 4), dp(a, 12), dp(a, 4), dp(a, 12))
            addView(TextView(a).apply { text = name; textSize = 14f }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            v = TextView(a).apply { textSize = 16f; setTextColor(PhoneUi.ACCENT) }
            addView(v)
        }
        val show = { v.text = value() }
        show()
        line.setOnClickListener { onClick(show) }
        box.addView(line)
        return show
    }

    private fun text(f: PumpValues.Field) = values[f]?.let { RefuelUi.num(it, f.decimals) }.orEmpty()

    private fun write(f: PumpValues.Field, s: String = text(f)) {
        writing = true
        edits.getValue(f).apply { setText(s); setSelection(length()); error = null }
        writing = false
        tint()
    }

    /** Il valore calcolato e' spento: si vede quale dei tre non l'ha scritto l'utente. */
    private fun tint() = edits.forEach { (f, e) -> e.alpha = if (f == values.computed) 0.6f else 1f }

    private fun pumpField(row: LinearLayout, f: PumpValues.Field, name: String) {
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        label(name, col)
        val e = EditText(a).apply {
            setSingleLine()
            keyListener = DigitsKeyListener.getInstance("0123456789.,")
            contentDescription = name
            setText(this@RefuelForm.text(f))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) {
                    if (writing) return
                    val other = values.type(f, PumpValues.parse(s.toString()))
                    if (other != null) write(other) else tint()
                }
            })
        }
        edits[f] = e
        col.addView(e)
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    fun show() {
        if (ask != null) small(a.getString(R.string.refuel_ask_text, ask.before, ask.after))
        choice(a.getString(R.string.triplog_csv_date), { RefuelUi.day(day) }) { show ->
            DatePickerDialog(a, { _, y, m, d -> day = LocalDate.of(y, m + 1, d); show() }, day.year, day.monthValue - 1, day.dayOfMonth).apply {
                datePicker.maxDate = LocalDate.now().atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            }.show()
        }

        val pump = LinearLayout(a)
        pumpField(pump, PumpValues.Field.VOLUME, a.getString(if (perVolume == 1.0) R.string.refuel_field_liters else R.string.refuel_field_gallons))
        pumpField(pump, PumpValues.Field.PRICE, a.getString(R.string.refuel_field_price, RefuelUi.volumeLabel(unit)))
        pumpField(pump, PumpValues.Field.TOTAL, a.getString(R.string.refuel_field_total))
        box.addView(pump)
        tint()
        small(a.getString(R.string.refuel_pump_hint))

        val stations = TextView(a).apply {
            text = a.getString(R.string.refuel_price_near)
            textSize = 14f
            setTextColor(PhoneUi.ACCENT)
            setPadding(dp(a, 4), dp(a, 8), dp(a, 4), dp(a, 10))
        }
        box.addView(stations)
        fun canPropose() { stations.visibility = if (day == LocalDate.now() && FuelType.of(fuel)?.let { hasPrices(it) } == true) View.VISIBLE else View.GONE }

        val unitKm = if (miles) "mi" else "km"
        label(a.getString(R.string.refuel_field_km, unitKm))
        val km = CarKmUi.numberField(a, proposed?.let { CarKm.shown(it, miles) }, unitKm).also { box.addView(it) }
        small(when {
            proposed == null -> a.getString(R.string.refuel_km_none)
            proposedGuess -> a.getString(R.string.refuel_km_guess_hint)
            old == null -> a.getString(R.string.refuel_km_check)
            else -> null
        })

        val full = Switch(a).apply {
            text = a.getString(R.string.refuel_field_full)
            textSize = 16f
            isChecked = old?.full ?: true
            minHeight = dp(a, 48)
        }
        box.addView(full)
        val missed = CheckBox(a).apply {
            text = a.getString(R.string.refuel_field_missed)
            isChecked = old?.missedBefore ?: false
            minHeight = dp(a, 48)
        }
        box.addView(missed)

        choice(a.getString(R.string.fuel_garage_type), { RefuelUi.fuel(fuel) ?: a.getString(R.string.garage_not_set) }) { show ->
            val types = (FuelType.choosable + listOfNotNull(FuelType.of(fuel))).distinct()
            pick(R.string.fuel_garage_type, types.map { it.label }, types.indexOfFirst { it.key == fuel }) { fuel = types[it].key; show(); canPropose() }
        }
        val showCurrency = choice(a.getString(R.string.triplog_csv_currency), { currency }) { show ->
            val codes = (listOf(currency) + CURRENCIES).distinct()
            pick(R.string.triplog_csv_currency, codes, 0) { currency = codes[it]; show() }
        }
        canPropose()
        stations.setOnClickListener { prices { p -> currency = "EUR"; showCurrency(); values.type(PumpValues.Field.PRICE, p * perVolume).also { other ->
            write(PumpValues.Field.PRICE); if (other != null) write(other) } } }

        val b = AlertDialog.Builder(a).setTitle(if (old == null) R.string.refuel_add else R.string.refuel_edit)
            .setView(ScrollView(a).apply { addView(box) })
            .setPositiveButton(R.string.garage_save, null)
            .setNegativeButton(R.string.obd_cancel, null)
        if (old != null) b.setNeutralButton(R.string.triplog_delete) { _, _ -> confirmDelete(a, carId, old, changed) }
        val dialog = b.create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val r = read(km, full.isChecked, missed.isChecked) ?: return@setOnClickListener
                val doubts = doubts(r)
                if (doubts.isEmpty()) { dialog.dismiss(); save(r) }
                else AlertDialog.Builder(a).setTitle(R.string.refuel_doubt_title).setMessage(doubts.joinToString("\n\n"))
                    .setPositiveButton(R.string.refuel_doubt_save) { _, _ -> dialog.dismiss(); save(r) }
                    .setNegativeButton(R.string.refuel_doubt_back, null).show()
            }
        }
        dialog.show()
    }

    private fun pick(title: Int, names: List<String>, current: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(a).setTitle(title).setSingleChoiceItems(names.toTypedArray(), current) { d, n -> d.dismiss(); onPick(n) }
            .setNegativeButton(R.string.obd_cancel, null).show()
    }

    // ---- prezzo dai distributori ----

    private fun hasPrices(type: FuelType) = FuelPrices.get(a, type) != null || FuelCountry.entries.any { type in it.fuels && FuelPrices.has(a, it, type) }

    /** I distributori vicini e la mediana della zona, dai dati che ci sono gia'. [onPrice] riceve il prezzo al litro. */
    private fun prices(onPrice: (Double) -> Unit) {
        val type = FuelType.of(fuel) ?: return
        FuelStops.nearest(a, type) { stops, _ ->
            if (a.isFinishing || a.isDestroyed) return@nearest
            val items = stops.map { s ->
                "${s.station.brand} · ${dev.openboxauto.car.FuelStopsCard.distance(a, s.km)}\n${FuelPrefs.money(s.offer.price, true, 3)}/l · " +
                    "${dev.openboxauto.car.FuelStopsCard.how(s.offer)} · ${FuelPrefs.shortDay(s.offer.day)}" to s.offer.price
            } + listOfNotNull(FuelPrices.get(a, type)?.let {
                a.getString(R.string.refuel_price_median, FuelPrefs.money(it.perLiter, true, 3), FuelPrefs.shortDay(it.day)) to it.perLiter
            })
            if (items.isEmpty()) return@nearest Toast.makeText(a, R.string.refuel_price_nothing, Toast.LENGTH_LONG).show()
            AlertDialog.Builder(a).setTitle(R.string.refuel_price_title).setItems(items.map { it.first }.toTypedArray()) { _, n -> onPrice(items[n].second) }
                .setNegativeButton(R.string.obd_cancel, null).show()
        }
    }

    // ---- salvataggio ----

    /** Null se manca qualcosa, e la casella lo dice. */
    private fun read(km: EditText, full: Boolean, missed: Boolean): Refuel? {
        for ((f, e) in edits) if (e.text.isNotBlank() && (PumpValues.parse(e.text.toString()) ?: 0.0) <= 0) {
            e.error = a.getString(R.string.refuel_bad_number); e.requestFocus(); return null
        }
        val shown = values[PumpValues.Field.VOLUME]
        val volume = edits.getValue(PumpValues.Field.VOLUME)
        if (shown == null || shown * perVolume > MAX_LITERS) {
            volume.error = a.getString(if (shown == null) R.string.refuel_need_volume else R.string.refuel_bad_number)
            volume.requestFocus()
            return null
        }
        val n = CarKmUi.number(km, 1L..CarKm.shown(CarKm.RANGE.endInclusive, miles))
        if (n == null && km.text.isNotBlank()) { km.requestFocus(); return null }
        // Un numero non toccato resta quello di prima, senza passare dall'arrotondamento a video.
        val same = n != null && proposed != null && CarKm.shown(proposed, miles) == n
        val at = when {
            old != null && day == firstDay -> old.at
            ask != null && day == firstDay -> ask.at
            day == LocalDate.now() -> System.currentTimeMillis()
            else -> day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }
        val price = values[PumpValues.Field.PRICE]
        val total = values[PumpValues.Field.TOTAL]
        fun keep(v: Double?, was: Double?, f: PumpValues.Field) = if (v != null && was != null && RefuelUi.num(v, f.decimals) == RefuelUi.num(was, f.decimals)) was else v
        return Refuel(id = old?.id ?: java.util.UUID.randomUUID().toString(), at = at,
            liters = keep(shown, old?.let { it.liters / perVolume }, PumpValues.Field.VOLUME)!! * perVolume,
            pricePerLiter = price?.takeIf { total != null }?.let { it / perVolume }, total = total?.takeIf { price != null },
            currency = currency.takeIf { total != null && price != null },
            km = if (same) proposed else n?.let { CarKm.fromShown(it, miles) }, kmGuess = same && proposedGuess,
            full = full, missedBefore = missed, fuel = fuel)
    }

    /** Cosa non torna: si dice, non si corregge. */
    private fun doubts(r: Refuel): List<String> {
        val was = RefuelSummary.of(before, zone)
        val now = RefuelSummary.of(before.filter { it.id != r.id } + r, zone)
        val bad = now.stretches.firstOrNull { s -> s.problem == Stretch.Problem.ABSURD && was.stretches.none { it.problem == s.problem && it.to.id == s.to.id && it.l100 == s.l100 } }
        val tank = if (twoTanks) 0 else car?.tankL ?: 0
        return listOfNotNull(
            (now.backward - was.backward).takeIf { it.isNotEmpty() }?.let { a.getString(R.string.refuel_doubt_km) },
            bad?.let { a.getString(R.string.refuel_doubt_absurd, RefuelUi.economy(a, it.l100!!), CarKm.label(a, it.km)) },
            if (tank > 0 && r.liters > tank * 1.1) a.getString(R.string.refuel_doubt_tank, RefuelUi.volume(a, r.liters), RefuelUi.volume(a, tank.toDouble())) else null,
        )
    }

    private fun save(r: Refuel) {
        Refuels.put(a, carId, r)
        if (ask != null || RefuelReminder.pending(a, carId)?.let { r.at >= it.at - 86_400_000L } == true) RefuelReminder.dismiss(a)
        // Scritti adesso guardando il quadro: valgono anche come lettura dell'auto.
        if (old == null && ask == null && r.km != null && !r.kmGuess) {
            Upkeep.learnKm(a, carId, r.km, day)
            GarageReminder.check(a)
        }
        changed()
    }

    companion object {
        private const val MAX_LITERS = 500.0
        private val CURRENCIES = listOf("EUR", "USD", "GBP", "CHF", "PLN", "CZK", "HUF", "RON", "SEK", "NOK", "DKK", "RSD", "BAM", "ALL",
            "TRY", "MAD", "CAD", "AUD", "MXN", "BRL", "ARS", "CLP", "COP", "INR", "JPY")

        fun confirmDelete(a: Activity, carId: String, r: Refuel, changed: () -> Unit) {
            AlertDialog.Builder(a).setTitle(R.string.refuel_delete_title)
                .setMessage(a.getString(R.string.refuel_delete_msg, RefuelUi.day(r.day(ZoneId.systemDefault())), RefuelUi.volume(a, r.liters)))
                .setPositiveButton(R.string.triplog_delete) { _, _ -> Refuels.delete(a, carId, r.id); changed() }
                .setNegativeButton(R.string.obd_cancel, null)
                .show()
        }
    }
}
