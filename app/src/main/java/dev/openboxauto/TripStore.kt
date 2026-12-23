package dev.openboxauto

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/**
 * I viaggi del diario, una riga ciascuno, in un database dell'app ("trips.db"). Un database e non
 * le preferenze: la riga del viaggio in corso si riscrive ogni minuto da sola, e SQLite la lascia
 * intera anche se il telefono si spegne a meta'. Sta fuori dalle preferenze "openbox*", quindi nel
 * backup entra solo per la strada esplicita ([toJson], casella di [BackupUi]).
 *
 * Le colonne nuove ([ADDED]) si aggiungono all'apertura se mancano, senza alzare la versione: cosi' i
 * viaggi di prima restano come sono e una versione dell'app di prima apre ancora lo stesso file (le
 * colonne che non conosce le ignora), invece di fermarsi perche' il database e' «piu' nuovo».
 */
class TripStore(context: Context, name: String = "trips.db") : SQLiteOpenHelper(context, name, null, 1), TripJournal.Store {

    init { setWriteAheadLoggingEnabled(false) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE trips (id INTEGER PRIMARY KEY AUTOINCREMENT, start INTEGER NOT NULL, finish INTEGER NOT NULL, " +
            "driving INTEGER NOT NULL, meters REAL NOT NULL, max_kmh REAL NOT NULL, car_id TEXT, car_name TEXT, " +
            "liters REAL, fuel_meters REAL NOT NULL, price REAL, currency TEXT, tag TEXT NOT NULL, place_from TEXT, place_to TEXT)")
        db.execSQL("CREATE INDEX trips_start ON trips(start)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun onOpen(db: SQLiteDatabase) {
        if (db.isReadOnly) return
        val have = db.rawQuery("PRAGMA table_info(trips)", null).use { c ->
            val name = c.getColumnIndexOrThrow("name")
            buildSet { while (c.moveToNext()) add(c.getString(name)) }
        }
        missingColumns(have).forEach(db::execSQL)
    }

    // ---- lettura ----

    private fun query(where: String?, args: Array<String>?, order: String, limit: String? = null): List<TripRecord> =
        readableDatabase.query("trips", null, where, args, null, null, order, limit).use { c ->
            ArrayList<TripRecord>(c.count).apply { while (c.moveToNext()) add(read(c)) }
        }

    private fun read(c: Cursor): TripRecord {
        fun i(name: String) = c.getColumnIndexOrThrow(name)
        fun text(name: String) = i(name).let { if (c.isNull(it)) null else c.getString(it) }
        fun real(name: String) = i(name).let { if (c.isNull(it)) null else c.getDouble(it) }
        return TripRecord(c.getLong(i("id")), c.getLong(i("start")), c.getLong(i("finish")), c.getLong(i("driving")),
            c.getDouble(i("meters")), c.getFloat(i("max_kmh")), text("car_id"), text("car_name"), real("liters"),
            c.getDouble(i("fuel_meters")), real("price"), text("currency"), TripTag.of(text("tag")), text("place_from"), text("place_to"),
            c.getColumnIndex("note").let { if (it < 0 || c.isNull(it)) null else c.getString(it) })
    }

    override fun last(): TripRecord? = query(null, null, "start DESC", "1").firstOrNull()

    fun get(id: Long): TripRecord? = query("id = ?", arrayOf(id.toString()), "id").firstOrNull()

    /** Viaggi veri (non le manovre) cominciati in [from, until), dal piu' recente. */
    fun trips(from: Long = Long.MIN_VALUE, until: Long = Long.MAX_VALUE): List<TripRecord> =
        query("start >= ? AND start < ?", arrayOf(from.toString(), until.toString()), "start DESC").filter(TripRules::significant)

    // ---- scrittura ----

    private fun values(r: TripRecord, mine: Boolean) = ContentValues().apply {
        put("start", r.start); put("finish", r.end); put("driving", r.drivingMs); put("meters", r.meters)
        put("max_kmh", r.maxKmh); put("car_id", r.carId); put("car_name", r.carName)
        put("liters", r.liters); put("fuel_meters", r.fuelMeters); put("price", r.pricePerLiter); put("currency", r.currency)
        put("place_from", r.from); put("place_to", r.to)
        if (mine) { put("tag", r.tag.key); put("note", r.note) }
    }

    override fun insert(r: TripRecord): Long = writableDatabase.insertOrThrow("trips", null, values(r, mine = true))

    override fun save(r: TripRecord): Boolean =
        writableDatabase.update("trips", values(r, mine = false), "id = ?", arrayOf(r.id.toString())) > 0

    override fun delete(id: Long) { writableDatabase.delete("trips", "id = ?", arrayOf(id.toString())) }

    override fun setTag(id: Long, tag: TripTag) = setTags(listOf(id), tag)

    /** Tutti o nessuno. */
    fun setTags(ids: Collection<Long>, tag: TripTag) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEach { db.update("trips", ContentValues().apply { put("tag", tag.key) }, "id = ?", arrayOf(it.toString())) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun setNote(id: Long, note: String?) {
        writableDatabase.update("trips", ContentValues().apply { put("note", TripRecord.cleanNote(note)) }, "id = ?", arrayOf(id.toString()))
    }

    fun hasPlaces(): Boolean =
        query("place_from IS NOT NULL OR place_to IS NOT NULL", null, "id", "1").isNotEmpty()

    fun clearPlaces() {
        writableDatabase.update("trips", ContentValues().apply { putNull("place_from"); putNull("place_to") }, null, null)
    }

    // ---- backup ----

    /** Aggiunge i viaggi che qui non ci sono (stessa partenza = stesso viaggio, resta quello di qui). */
    fun addAll(trips: List<TripRecord>): Int {
        val db = writableDatabase
        val have = db.rawQuery("SELECT start FROM trips", null).use { c -> HashSet<Long>().apply { while (c.moveToNext()) add(c.getLong(0)) } }
        var n = 0
        db.beginTransaction()
        try {
            trips.forEach { if (have.add(it.start)) { insert(it); n++ } }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return n
    }

    companion object {
        /** Colonne arrivate dopo la 0.26.0, col loro tipo. */
        private val ADDED = listOf("note" to "TEXT")

        /** I comandi che portano una tabella con le colonne [have] a quella di adesso. */
        internal fun missingColumns(have: Set<String>): List<String> =
            ADDED.filter { it.first !in have }.map { (name, type) -> "ALTER TABLE trips ADD COLUMN $name $type" }

        /** I viaggi per il backup, i luoghi solo con [places]. */
        fun toJson(trips: List<TripRecord>, places: Boolean): JSONArray = JSONArray().apply {
            trips.forEach { r ->
                put(JSONObject().put("start", r.start).put("end", r.end).put("driving", r.drivingMs).put("meters", r.meters)
                    .put("max", r.maxKmh.toDouble()).putOpt("car", r.carId).putOpt("carName", r.carName)
                    .putOpt("liters", r.liters).put("fuelMeters", r.fuelMeters).putOpt("price", r.pricePerLiter)
                    .putOpt("currency", r.currency).put("tag", r.tag.key).putOpt("note", r.note)
                    .apply { if (places) { putOpt("from", r.from); putOpt("to", r.to) } })
            }
        }

        /** Viaggi di un file di backup; le righe senza senso si saltano. */
        fun fromJson(a: JSONArray): List<TripRecord> = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            fun text(k: String) = o.optString(k).takeIf { it.isNotEmpty() }
            fun real(k: String) = o.optDouble(k).takeIf { it.isFinite() && it >= 0 }
            TripRecord(start = o.optLong("start"), end = o.optLong("end"), drivingMs = o.optLong("driving"),
                meters = real("meters") ?: 0.0, maxKmh = (real("max") ?: 0.0).toFloat(), carId = text("car"), carName = text("carName"),
                liters = real("liters"), fuelMeters = real("fuelMeters") ?: 0.0, pricePerLiter = real("price"),
                currency = text("currency"), tag = TripTag.of(o.optString("tag")), from = text("from"), to = text("to"),
                note = TripRecord.cleanNote(text("note")))
                .takeIf { it.start > 0 && it.end >= it.start && TripRules.significant(it) }
        }
    }
}
