package dev.openboxauto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Testo cifrato (AES-GCM) in un file di noBackupFilesDir, con la chiave [alias] del Keystore di Android che non esce dal telefono.
 * Per cio' che non deve finire nelle SharedPreferences «openbox*», che entrano tutte da sole nel file di [Backup]: indirizzi
 * segreti della Domotica, contatti delle Chiamate.
 */
class SecretFile(private val alias: String, private val name: String) {

    fun write(context: Context, text: String) {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.doFinal(text.toByteArray())
        check(c.iv.size == IV)
        val f = file(context)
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

    /** Il testo in chiaro, null se il file non c'e'. Se la chiave si e' persa lancia un'eccezione. */
    fun read(context: Context): String? {
        val f = file(context)
        if (!f.baseFile.exists()) return null
        val b = f.readFully()
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, IV)) }
        return String(c.doFinal(b, IV, b.size - IV))
    }

    private fun file(context: Context) = AtomicFile(File(context.applicationContext.noBackupFilesDir, name))

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private companion object {
        const val CIPHER = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
