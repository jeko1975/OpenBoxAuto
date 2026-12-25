package dev.openboxauto.smarthome

import android.content.Context
import dev.openboxauto.Diag
import dev.openboxauto.SecretFile

/**
 * I pulsanti della domotica e il punto di casa ([SmartNear]), cifrati (AES-GCM) con una chiave del Keystore di Android che non esce dal telefono.
 *
 * Stanno in un file di noBackupFilesDir e NON nelle SharedPreferences «openbox*»: quelle finiscono tutte da sole nel file di
 * [dev.openboxauto.Backup], e qui dentro ci sono indirizzi segreti. Cambiando telefono i pulsanti si riscrivono.
 */
object SmartStore {
    private const val ALIAS = "openbox_smart_home"
    private val file = SecretFile(ALIAS, "smart_home.bin")
    private val nearFile = SecretFile(ALIAS, "smart_home_near.bin")

    private var cache: List<SmartAction>? = null
    private var nearCache: SmartNear? = null

    /** Il file c'e' ma non si apre (chiave persa): i pulsanti vanno riscritti. */
    @Volatile
    var unreadable = false
        private set

    @Synchronized
    fun list(context: Context): List<SmartAction> = cache ?: read(context).also { cache = it }

    @Synchronized
    fun save(context: Context, actions: List<SmartAction>): Boolean = runCatching {
        file.write(context, SmartRules.toJson(actions))
        cache = actions
        unreadable = false
    }.onFailure { Diag.log("Domotica: pulsanti non salvati (${it.javaClass.simpleName})") }.isSuccess

    /** Se il file non si apre piu' vale come mai impostato: il punto di casa si sceglie di nuovo. */
    @Synchronized
    fun near(context: Context): SmartNear = nearCache ?: runCatching { nearFile.read(context)?.let(SmartNear::fromJson) }
        .onFailure { Diag.log("Domotica: punto di casa illeggibile (${it.javaClass.simpleName})") }
        .getOrNull().let { it ?: SmartNear() }.also { nearCache = it }

    @Synchronized
    fun saveNear(context: Context, near: SmartNear): Boolean = runCatching {
        nearFile.write(context, near.toJson())
        nearCache = near
    }.onFailure { Diag.log("Domotica: punto di casa non salvato (${it.javaClass.simpleName})") }.isSuccess

    private fun read(context: Context): List<SmartAction> = runCatching { file.read(context)?.let(SmartRules::fromJson) }
        .onFailure {
            unreadable = true
            Diag.log("Domotica: pulsanti illeggibili (${it.javaClass.simpleName})")
        }.getOrNull().orEmpty()
}
