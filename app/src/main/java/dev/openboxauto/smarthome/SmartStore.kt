package dev.openboxauto.smarthome

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dev.openboxauto.Diag
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * I pulsanti della domotica e il punto di casa ([SmartNear]), cifrati (AES-GCM) con una chiave del Keystore di Android che non esce dal telefono.
 *
 * Stanno in un file di noBackupFilesDir e NON nelle SharedPreferences «openbox*»: quelle finiscono tutte da sole nel file di
 * [dev.openboxauto.Backup], e qui dentro ci sono indirizzi segreti. Cambiando telefono i pulsanti si riscrivono.
 */
object SmartStore {
    private const val ALIAS = "openbox_smart_home"
    private const val FILE = "smart_home.bin"
    private const val NEAR_FILE = "smart_home_near.bin"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val IV = 12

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
        write(context, FILE, SmartRules.toJson(actions))
        cache = actions
        unreadable = false
    }.onFailure { Diag.log("Domotica: pulsanti non salvati (${it.javaClass.simpleName})") }.isSuccess

    /** Se il file non si apre piu' vale come mai impostato: il punto di casa si sceglie di nuovo. */
    @Synchronized
    fun near(context: Context): SmartNear = nearCache ?: runCatching { open(context, NEAR_FILE)?.let(SmartNear::fromJson) }
        .onFailure { Diag.log("Domotica: punto di casa illeggibile (${it.javaClass.simpleName})") }
        .getOrNull().let { it ?: SmartNear() }.also { nearCache = it }

    @Synchronized
    fun saveNear(context: Context, near: SmartNear): Boolean = runCatching {
        write(context, NEAR_FILE, near.toJson())
        nearCache = near
    }.onFailure { Diag.log("Domotica: punto di casa non salvato (${it.javaClass.simpleName})") }.isSuccess

    private fun write(context: Context, name: String, text: String) {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.doFinal(text.toByteArray())
        check(c.iv.size == IV)
        val f = file(context, name)
        val out = f.startWrite()
        try {
            out.write(c.iv)
            out.write(data)
            f.finishWrite(out)
        } catch (t: Throwable) {
            f.failWrite(out)
            throw t
        }
    }

    /** Il testo in chiaro, null se il file non c'e'. */
    private fun open(context: Context, name: String): String? {
        val f = file(context, name)
        if (!f.baseFile.exists()) return null
        val b = f.readFully()
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, IV)) }
        return String(c.doFinal(b, IV, b.size - IV))
    }

    private fun read(context: Context): List<SmartAction> = runCatching { open(context, FILE)?.let(SmartRules::fromJson) }
        .onFailure {
            unreadable = true
            Diag.log("Domotica: pulsanti illeggibili (${it.javaClass.simpleName})")
        }.getOrNull().orEmpty()

    private fun file(context: Context, name: String) = AtomicFile(File(context.applicationContext.noBackupFilesDir, name))

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }
}
