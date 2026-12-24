package dev.openboxauto.mirror

import android.content.Context
import android.os.Build
import android.provider.Settings
import dev.openboxauto.Diag
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/**
 * Identificativo di questo telefono e chiavi di quelli abbinati ([MirrorLink]). In un file che non entra nei backup, ne'
 * di Android ne' nostri: sono chiavi, e su un altro telefono non varrebbero.
 */
class MirrorPeers private constructor(private val file: File, name: String) : MirrorKeys {

    /** Gli iPhone, che si abbinano con AirPlay. */
    private val iphones = AirPlayClients.of(file.parentFile!!)
    private val dir = file.parentFile!!

    private val json = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    val me: MirrorId = MirrorId(
        json.optString("id").takeIf { it.isNotEmpty() }?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
            ?.takeIf { it.size == 16 }
            ?: ByteArray(16).also { SecureRandom().nextBytes(it); json.put("id", Base64.getEncoder().encodeToString(it)); save() },
        name,
    )

    private fun peers() = json.optJSONObject("peers") ?: JSONObject().also { json.put("peers", it) }

    @Synchronized
    override fun get(id: String): ByteArray? = peers().optJSONObject(id)?.optString("key")
        ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }?.takeIf { it.size == 32 }

    @Synchronized
    override fun put(id: String, name: String, key: ByteArray) {
        peers().put(id, JSONObject().put("name", name).put("key", Base64.getEncoder().encodeToString(key)))
        save()
    }

    @Synchronized
    override fun remove(id: String) {
        peers().remove(id)
        save()
    }

    @Synchronized
    fun count(): Int = peers().length() + iphones.count() + (if (TubeIdentity.known(dir)) 1 else 0)

    @Synchronized
    fun clear() {
        json.remove("peers")
        iphones.clear()
        TubeIdentity.forget(dir)
        save()
    }

    private fun save() {
        runCatching { file.writeText(json.toString()) }.onFailure { Diag.log("Altro schermo: abbinamenti non salvati (${it.javaClass.simpleName})") }
    }

    companion object {
        private var instance: MirrorPeers? = null

        @Synchronized
        fun get(context: Context): MirrorPeers = instance ?: MirrorPeers(
            File(context.noBackupFilesDir, "mirror_peers.json"), deviceName(context),
        ).also { instance = it }

        private fun deviceName(context: Context): String =
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }
}
