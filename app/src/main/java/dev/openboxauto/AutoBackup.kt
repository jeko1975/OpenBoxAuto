package dev.openboxauto

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection
import androidx.lifecycle.Observer
import dev.openboxauto.AutoBackupRules.Copy
import dev.openboxauto.AutoBackupRules.Every
import dev.openboxauto.AutoBackupRules.FolderException
import dev.openboxauto.AutoBackupRules.Problem
import dev.openboxauto.AutoBackupRules.Seen
import dev.openboxauto.obd.FaultHistory
import java.io.File
import java.security.MessageDigest
import java.time.ZoneId
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Backup automatico: ogni giorno, settimana o mese, se qualcosa e' cambiato, una copia di [Backup] nella cartella
 * scelta dall'utente. Spento di base. Stesso file e stesse caselle del backup a mano: targa, telaio, chiave adb e
 * domotica non ci entrano mai. L'app scrive solo nella cartella: se e' di un'app cloud, il resto lo fa quell'app.
 *
 * - **Una copia interrotta non sembra buona**: si scrive con un nome provvisorio ([AutoBackupRules.PART]), si rilegge
 *   confrontandola byte per byte (impronta) e solo allora prende il nome vero. Dove rinominare non si puo' si scrive
 *   subito col nome vero, e il ripristino rifiuta comunque un file tagliato.
 * - **Le copie vecchie** si tolgono solo dopo, e solo quelle scritte da questa installazione ([Copy] salvata: riferimento,
 *   nome e misura uguali). I file di altri, i backup a mano e le copie di un'installazione precedente non si toccano.
 * - **Quando**: un lavoro di JobScheduler ogni 12 ore, che non sveglia il telefono apposta, e all'apertura dell'app
 *   perche' ColorOS congela le app. Mai con l'auto collegata.
 *
 * Tutto lo stato sta nelle preferenze [PREFS], che non cominciano per «openbox»: il riferimento della cartella vale
 * solo su questo telefono e nel file non serve.
 */
object AutoBackup {
    const val PREFS = "auto_backup"
    private const val JOB_ID = 7311

    private const val KEY_ON = "on"
    private const val KEY_TREE = "tree"
    private const val KEY_FOLDER = "folder_name"
    private const val KEY_EVERY = "every"
    private const val KEY_KEEP = "keep"
    private const val KEY_COPIES = "copies"
    /** File cominciati e non ancora finiti: se l'app viene chiusa a meta', la volta dopo si tolgono. */
    private const val KEY_PENDING = "pending"
    private const val KEY_LAST = "last_copy"
    private const val KEY_PRINT = "last_print"
    private const val KEY_CHECK = "last_check"
    private const val KEY_PROBLEM = "problem"
    private const val KEY_FAILED = "failed_at"

    /** Che cosa entra nel file: le caselle del backup a mano, con gli stessi valori di base. */
    data class Contents(
        val addresses: Boolean = true, val trips: Boolean = true, val places: Boolean = false,
        val faults: Boolean = true, val refuels: Boolean = true,
    )

    sealed class Outcome {
        class Done(val name: String, val removed: Int) : Outcome()
        /** Uguale all'ultima copia, che nella cartella c'e' ancora. */
        object Unchanged : Outcome()
        class Failed(val problem: Problem) : Outcome()
        /** Spento, non ancora ora, auto collegata o lavoro fermato da Android: non e' un errore. */
        object Skipped : Outcome()
    }

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ---- impostazioni e stato ----

    fun on(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false) && tree(context) != null
    fun tree(context: Context): String? = prefs(context).getString(KEY_TREE, null)
    fun folderName(context: Context): String = prefs(context).getString(KEY_FOLDER, null).orEmpty()
    fun every(context: Context): Every = Every.of(prefs(context).getString(KEY_EVERY, null))
    fun keep(context: Context): Int = prefs(context).getInt(KEY_KEEP, AutoBackupRules.KEEP).coerceAtLeast(1)
    fun lastCopy(context: Context): Long = prefs(context).getLong(KEY_LAST, 0L)
    /** Ultimo controllo che non ha trovato niente di nuovo; 0 = nessuno dopo l'ultima copia. */
    fun lastCheck(context: Context): Long = prefs(context).getLong(KEY_CHECK, 0L)
    fun problem(context: Context): Problem? = if (on(context)) Problem.of(prefs(context).getString(KEY_PROBLEM, null)) else null

    fun contents(context: Context): Contents = prefs(context).let { p ->
        val d = Contents()
        Contents(p.getBoolean("addresses", d.addresses), p.getBoolean("trips", d.trips), p.getBoolean("places", d.places),
            p.getBoolean("faults", d.faults), p.getBoolean("refuels", d.refuels))
    }

    fun setContents(context: Context, c: Contents) = prefs(context).edit()
        .putBoolean("addresses", c.addresses).putBoolean("trips", c.trips).putBoolean("places", c.places)
        .putBoolean("faults", c.faults).putBoolean("refuels", c.refuels).remove(KEY_CHECK).apply()

    fun setEvery(context: Context, e: Every) = prefs(context).edit().putString(KEY_EVERY, e.key).remove(KEY_CHECK).apply()
    fun setKeep(context: Context, n: Int) = prefs(context).edit().putInt(KEY_KEEP, n).apply()

    /** Le copie di questa installazione, in tutte le cartelle usate. */
    internal fun copies(context: Context): List<Copy> = Copy.listFrom(prefs(context).getString(KEY_COPIES, null))
    internal fun pending(context: Context): List<Copy> = Copy.listFrom(prefs(context).getString(KEY_PENDING, null))

    /** Accende le copie in [tree]. Cartella nuova = si riparte da capo; le copie nella vecchia restano dove sono. */
    fun turnOn(context: Context, tree: String, folderName: String) {
        val old = tree(context)
        prefs(context).edit().putBoolean(KEY_ON, true).putString(KEY_TREE, tree).putString(KEY_FOLDER, folderName)
            .remove(KEY_PROBLEM).remove(KEY_FAILED).remove(KEY_CHECK)
            .apply { if (old != tree) { remove(KEY_LAST); remove(KEY_PRINT) } }.commit()
        if (old != null && old != tree) release(context, old)
        Diag.log("Backup automatico: acceso, ${every(context).key}, ${keep(context)} copie")
        schedule(context)
    }

    /** Spegne: le copie gia' fatte e la cartella scelta restano. */
    fun turnOff(context: Context) {
        prefs(context).edit().putBoolean(KEY_ON, false).remove(KEY_PROBLEM).remove(KEY_FAILED).apply()
        context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
        Diag.log("Backup automatico: spento")
    }

    fun release(context: Context, tree: String) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(tree),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
    }

    // ---- una copia ----

    /** Il file di [Backup] con dentro cio' che dicono le caselle. */
    private fun export(context: Context, to: File) {
        val c = contents(context)
        to.outputStream().use { out ->
            Backup.export(context, out, c.addresses, if (c.trips) TripLog.store(context).trips() else emptyList(), c.trips && c.places,
                if (c.faults) FaultHistory.all(context) else emptyMap(), if (c.refuels) Refuels.all(context) else emptyMap(), log = false)
        }
    }

    /**
     * Fa la copia, se serve. L'esito resta nello stato; [make] scrive il contenuto (nei test un altro).
     * Un errore non esce mai da qui, e non tocca ne' le copie che ci sono ne' la data dell'ultima riuscita.
     */
    @Synchronized
    internal fun run(context: Context, folder: BackupFolder, now: Long, zone: ZoneId = ZoneId.systemDefault(),
                     stop: () -> Boolean = { false }, make: (Context, File) -> Unit = ::export): Outcome {
        val p = prefs(context)
        val tmp = File(context.cacheDir, "auto_backup.tmp")
        try {
            folder.check()
            cleanPending(context, folder, parts = true)
            make(context, tmp)
            tmp.inputStream().use { Backup.read(it) } // valida, o eccezione
            val print = tmp.inputStream().use { AutoBackupRules.fingerprint(it) }
            val last = copies(context).lastOrNull { it.tree == folder.tree }
            if (print == p.getString(KEY_PRINT, null) && last != null && AutoBackupRules.stillThere(last, seen(folder, last.id))) {
                p.edit().putLong(KEY_CHECK, now).remove(KEY_PROBLEM).remove(KEY_FAILED).apply()
                Diag.log("Backup automatico: niente di nuovo dall'ultima copia")
                return Outcome.Unchanged
            }
            if (stop()) return Outcome.Skipped
            val copy = place(context, folder, tmp, AutoBackupRules.fileName(now, zone), now, stop)
            val saved = p.edit().putString(KEY_COPIES, Copy.listToString((copies(context) + copy).takeLast(MAX_KNOWN)))
                .putString(KEY_PENDING, Copy.listToString(pending(context).filter { it.id != copy.id || it.tree != copy.tree }))
                .putLong(KEY_LAST, now).putString(KEY_PRINT, print).remove(KEY_CHECK).remove(KEY_PROBLEM).remove(KEY_FAILED).commit()
            // Da qui la copia c'e': se la pulizia non riesce si rifa' la volta dopo.
            val removed = if (!saved || stop()) 0 else runCatching {
                cleanPending(context, folder, parts = false)
                prune(context, folder, copy)
            }.onFailure { Diag.log("Backup automatico: copie vecchie non tolte (${it.javaClass.simpleName})") }.getOrDefault(0)
            Diag.log("Backup automatico: copia fatta e riletta, $removed vecchie tolte")
            return Outcome.Done(copy.name, removed)
        } catch (_: CancellationException) {
            Diag.log("Backup automatico: interrotto, si riprova dopo")
            return Outcome.Skipped
        } catch (t: Throwable) {
            // Se la cartella non va piu', il motivo vero e' quello.
            val problem = runCatching { folder.check() }.exceptionOrNull()?.let(AutoBackupRules::problemOf) ?: AutoBackupRules.problemOf(t)
            p.edit().putString(KEY_PROBLEM, problem.key).putLong(KEY_FAILED, now).apply()
            // Solo il tipo: il messaggio di Android puo' contenere il percorso della cartella.
            Diag.log("Backup automatico: non riuscito, ${problem.key} (${t.javaClass.simpleName})")
            return Outcome.Failed(problem)
        } finally {
            tmp.delete()
        }
    }

    /** Copie ricordate: in una cartella se ne tengono al massimo 10, il resto e' di cartelle usate prima. */
    private const val MAX_KNOWN = 60

    private fun seen(folder: BackupFolder, id: String): Seen? = folder.stat(id)?.let { Seen(it.name, it.size) }

    /** Scrive [file] in un file nuovo e lo rilegge; se non torna uguale lo toglie. */
    private fun writeNew(context: Context, folder: BackupFolder, file: File, name: String, now: Long, stop: () -> Boolean): Copy {
        val made = folder.create(name)
        val copy = Copy(folder.tree, made.id, made.name, file.length(), now)
        setPending(context, pending(context) + copy)
        try {
            folder.write(copy.id, file, stop)
            if (sha(folder.read(copy.id)) != sha(file.inputStream())) throw FolderException(Problem.CHECK)
        } catch (t: Throwable) {
            discard(context, folder, copy)
            throw t
        }
        return copy
    }

    /** La copia nuova al suo posto, gia' riletta. */
    private fun place(context: Context, folder: BackupFolder, file: File, name: String, now: Long, stop: () -> Boolean): Copy {
        val part = writeNew(context, folder, file, name + AutoBackupRules.PART, now, stop)
        val id = runCatching { folder.rename(part.id, name) }.getOrNull()
        if (id == null) {
            // Qui non si rinomina (alcune app cloud): si riscrive col nome vero.
            discard(context, folder, part)
            return writeNew(context, folder, file, name, now, stop)
        }
        val end = folder.stat(id)
        if (end == null || (end.size != null && end.size != file.length())) throw FolderException(Problem.CHECK)
        setPending(context, pending(context) - part)
        return part.copy(id = id, name = end.name)
    }

    private fun sha(input: java.io.InputStream): String = input.use {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        while (true) { val n = it.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        AutoBackupRules.hex(md.digest())
    }

    private fun setPending(context: Context, list: List<Copy>) {
        prefs(context).edit().apply {
            if (list.isEmpty()) remove(KEY_PENDING) else putString(KEY_PENDING, Copy.listToString(list.takeLast(MAX_KNOWN)))
        }.commit()
    }

    /** Toglie un file appena creato da noi e non riuscito; se non si puo' resta fra quelli da togliere dopo. */
    private fun discard(context: Context, folder: BackupFolder, c: Copy) {
        val gone = runCatching { folder.delete(c.id) }.getOrDefault(false)
        if (gone) setPending(context, pending(context) - c)
    }

    /**
     * File lasciati a meta' da una chiusura dell'app: [parts] = quelli col nome provvisorio, che copie non sono mai state;
     * gli altri (dove non si rinomina) solo dopo una copia buona. Ognuno solo se ha ancora il nome che gli abbiamo dato.
     */
    private fun cleanPending(context: Context, folder: BackupFolder, parts: Boolean) {
        for (c in pending(context)) {
            if (c.tree != folder.tree || (AutoBackupRules.PART in c.name) != parts) continue
            val here = folder.stat(c.id)
            if (here == null || here.name != c.name) setPending(context, pending(context) - c) else discard(context, folder, c)
        }
    }

    private fun prune(context: Context, folder: BackupFolder, fresh: Copy): Int {
        val mine = copies(context).filter { it.tree == folder.tree }
        val seen = mine.associate { it.id to seen(folder, it.id) }
        val gone = AutoBackupRules.toRemove(mine, seen, keep(context), fresh.id).filter { runCatching { folder.delete(it.id) }.getOrDefault(false) }
        // Tolte da noi o dall'utente, rinominate o cambiate: non sono piu' roba nostra.
        val left = copies(context).filter { it.tree != folder.tree || (it !in gone && AutoBackupRules.stillThere(it, seen[it.id])) }
        prefs(context).edit().putString(KEY_COPIES, Copy.listToString(left)).apply()
        return gone.size
    }

    // ---- quando gira ----

    private val io = Executors.newSingleThreadExecutor { Thread(it, "backup-automatico") }
    private val main = Handler(Looper.getMainLooper())
    @Volatile var running = false
        private set

    /**
     * Dall'Application e quando si accende: il lavoro periodico, se non c'e' gia'. Un rifiuto di Android non chiude
     * l'app: restano il recupero all'apertura e «Fai adesso».
     */
    fun schedule(context: Context) {
        runCatching { scheduleJob(context) }.onFailure { Diag.log("Backup automatico: controllo non programmato (${it.javaClass.simpleName})") }
    }

    private fun scheduleJob(context: Context) {
        if (!on(context)) return
        val js = context.getSystemService(JobScheduler::class.java) ?: return
        if (js.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, AutoBackupJob::class.java))
            .setPeriodic(TimeUnit.HOURS.toMillis(12), TimeUnit.HOURS.toMillis(4))
            .setRequiresBatteryNotLow(true)
            .setPersisted(true)
            .build()
        val ok = js.schedule(job) == JobScheduler.RESULT_SUCCESS
        Diag.log("Backup automatico: controllo ogni 12 ore ${if (ok) "programmato" else "rifiutato"}")
    }

    /**
     * Fuori dal thread principale: se tocca ([manual] = adesso, col pulsante) fa la copia. [done] arriva sul thread
     * principale.
     */
    fun start(context: Context, manual: Boolean, stop: () -> Boolean = { false }, done: (Outcome) -> Unit = {}) {
        val app = context.applicationContext
        if (!on(app)) { done(Outcome.Skipped); return }
        if (manual) running = true
        io.execute {
            val out = runCatching { attempt(app, manual, stop) }
                .onFailure { Diag.log("Backup automatico: errore ${it.javaClass.simpleName}") }.getOrDefault(Outcome.Skipped)
            running = false
            main.post { done(out) }
        }
    }

    private fun attempt(app: Context, manual: Boolean, stop: () -> Boolean): Outcome {
        val tree = tree(app) ?: return Outcome.Skipped
        if (!on(app)) return Outcome.Skipped
        val now = System.currentTimeMillis()
        if (!manual) {
            val p = prefs(app)
            // Permesso revocato: si dice subito, senza aspettare la prossima copia.
            if (problem(app) == null && !SafFolder.held(app, tree)) {
                p.edit().putString(KEY_PROBLEM, Problem.PERMISSION.key).putLong(KEY_FAILED, now).apply()
                Diag.log("Backup automatico: permesso sulla cartella revocato")
                return Outcome.Failed(Problem.PERMISSION)
            }
            if (!AutoBackupRules.due(now, ZoneId.systemDefault(), every(app), lastCopy(app), lastCheck(app), p.getLong(KEY_FAILED, 0L))) return Outcome.Skipped
            if (carConnected(app)) { Diag.log("Backup automatico: auto collegata, si fa dopo"); return Outcome.Skipped }
            running = true
        }
        return run(app, SafFolder(app, tree), now, stop = stop)
    }

    /** L'auto e' collegata? In un processo appena nato lo si chiede ad Android Auto; senza risposta si rimanda. */
    private fun carConnected(app: Context): Boolean {
        if (Trip.running || dev.openboxauto.crash.CrashLog.carConnected) return true
        val t = askOn({ main.post(it) }) { reply ->
            val observer = Observer<Int> { reply(it) }
            val type = CarConnection(app).type
            type.observeForever(observer)
            return@askOn { type.removeObserver(observer) }
        }
        return t != CarConnection.CONNECTION_TYPE_NOT_CONNECTED
    }

    /**
     * Fa una domanda sul thread di [post] e aspetta la prima risposta; null se non arriva o se la domanda non riesce.
     * Anche la creazione di cio' che risponde deve stare in [ask]: CarConnection, fuori dal thread principale, lancia
     * un'eccezione. [ask] restituisce come smettere di ascoltare.
     */
    internal fun askOn(post: (Runnable) -> Unit, waitMs: Long = 5_000, ask: ((Int) -> Unit) -> (() -> Unit)): Int? {
        val answer = LinkedBlockingQueue<Int>()
        var stop: (() -> Unit)? = null // solo sul thread di [post]
        post(Runnable {
            stop = runCatching { ask { answer.offer(it) } }
                .onFailure { Diag.log("Backup automatico: stato dell'auto non letto (${it.javaClass.simpleName})") }.getOrNull()
        })
        return answer.poll(waitMs, TimeUnit.MILLISECONDS).also { post(Runnable { runCatching { stop?.invoke() } }) }
    }
}

/** Il controllo periodico di [AutoBackup]. */
class AutoBackupJob : JobService() {
    @Volatile private var stopped = false

    override fun onStartJob(params: JobParameters): Boolean {
        if (!AutoBackup.on(this)) return false
        AutoBackup.start(this, manual = false, stop = { stopped }) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        stopped = true
        return false // e' periodico: torna da solo
    }
}
