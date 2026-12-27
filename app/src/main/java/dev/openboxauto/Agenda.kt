package dev.openboxauto

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale

/**
 * Prossimi impegni del calendario del telefono per la scheda "Agenda" (sola lettura,
 * permesso READ_CALENDAR). Si guardano i prossimi [DAYS] giorni.
 */
object Agenda {

    class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String?)

    private const val DAYS = 7

    /** Solo prove (build di debug): impegni finti al posto del calendario, per vedere gli stili. */
    const val DEMO_KEY = "agenda_demo"

    fun granted(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /**
     * Da rileggere? Una volta al minuto, quando l'orologio passa al minuto dopo: gli impegni cominciano e
     * finiscono li', e uno finito sparisce subito. [shown] = ultima lettura, 0 per rileggere comunque.
     */
    fun due(shown: Long, now: Long) = shown / 60_000L != now / 60_000L

    /** Impegni non ancora finiti, dal piu' vicino; [max] al massimo. */
    fun upcoming(context: Context, max: Int = 3): List<Event> {
        if (!granted(context)) return emptyList()
        val now = System.currentTimeMillis()
        if (BuildConfig.DEBUG && LauncherPrefs.prefs(context).getBoolean(DEMO_KEY, false)) return demo(now).take(max)
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, now - 24 * 3600_000L) // gli eventi "tutto il giorno" partono a mezzanotte UTC
            ContentUris.appendId(it, now + DAYS * 24 * 3600_000L)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION,
        )
        val out = mutableListOf<Event>()
        runCatching {
            context.contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext() && out.size < max) {
                    val allDay = c.getInt(3) == 1
                    var begin = c.getLong(1)
                    var end = c.getLong(2)
                    if (allDay) { begin = utcDayToLocal(begin); end = utcDayToLocal(end) }
                    if (end <= now) continue
                    out += Event(c.getString(0)?.takeIf { it.isNotBlank() } ?: tr(R.string.info_agenda_untitled), begin, end, allDay,
                        c.getString(4)?.takeIf { it.isNotBlank() })
                }
            }
        }.onFailure { Diag.error("lettura del calendario", it) }
        return out
    }

    /** Un impegno in corso, uno fra poco con il luogo, uno domani tutto il giorno. */
    private fun demo(now: Long): List<Event> {
        val m = 60_000L
        val start = now - now % (5 * m)
        val tomorrow = Calendar.getInstance().apply {
            timeInMillis = now; add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val it = java.util.Locale.getDefault().language == "it"
        return listOf(
            Event(if (it) "Riunione di reparto" else "Team meeting", start - 20 * m, start + 40 * m, false, null),
            Event(if (it) "Dentista" else "Dentist", start + 135 * m, start + 165 * m, false, if (it) "Via Roma 12" else "12 High Street"),
            Event(if (it) "Compleanno di Anna" else "Anna's birthday", tomorrow, tomorrow + 24 * 60 * m, true, null),
        )
    }

    /** Gli eventi di tutto il giorno sono a mezzanotte UTC: stessa data a mezzanotte locale. */
    private fun utcDayToLocal(utc: Long): Long {
        val u = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }
        return Calendar.getInstance().apply {
            clear()
            set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
    }

    /** "In corso", "15:30", "Domani 9:00", "Gio 10:00"; tutto il giorno: "Oggi", "Domani", "Gio". */
    fun whenLabel(e: Event): String {
        val now = Calendar.getInstance()
        val at = Calendar.getInstance().apply { timeInMillis = e.begin }
        val days = dayIndex(at) - dayIndex(now)
        val day = when (days) {
            0 -> null
            1 -> tr(R.string.info_tomorrow)
            else -> Instant.ofEpochMilli(e.begin).atZone(ZoneId.systemDefault()).dayOfWeek
                .getDisplayName(TextStyle.SHORT, Locale.getDefault()).trimEnd('.')
                .replaceFirstChar { it.uppercase() }
        }
        // Tutto il giorno: solo il giorno (la colonna e' stretta).
        if (e.allDay) return day ?: tr(R.string.info_today)
        if (e.begin <= System.currentTimeMillis()) return tr(R.string.info_agenda_in_progress)
        val time = Weather.timeLabel(e.begin)
        return if (day == null) time else tr(R.string.info_agenda_day_time, day, time)
    }

    private fun dayIndex(c: Calendar) = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
}
