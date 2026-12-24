package dev.openboxauto.mirror

import android.content.Context
import dev.openboxauto.Diag
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Come YouTube conosce questo schermo. In un file fuori dai backup: chi ha il segreto puo' fingersi noi. */
class TubeIdentity private constructor(private val file: File) {
    private val json = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())
    /** Sulla rete di casa. */
    val uuid = own("uuid")
    /** Verso YouTube. */
    val device = own("device")
    var screen = json.optString("screen"); private set
    var secret = json.optString("secret"); private set
    /** Qualcuno ha gia' trasmesso: all'apertura ci si ricollega, prima no e con YouTube non si parla. */
    val known get() = screen.isNotEmpty()

    private fun own(key: String): String = json.optString(key).ifEmpty { UUID.randomUUID().toString().also { json.put(key, it); save() } }

    fun set(screen: String, secret: String) {
        this.screen = screen
        this.secret = secret
        json.put("screen", screen).put("secret", secret)
        save()
    }

    private fun save() { runCatching { file.writeText(json.toString()) } }

    companion object {
        private fun file(dir: File) = File(dir, "tube.json")
        fun of(noBackupDir: File) = TubeIdentity(file(noBackupDir))
        fun known(noBackupDir: File) = runCatching { JSONObject(file(noBackupDir).readText()).optString("screen").isNotEmpty() }.getOrDefault(false)
        /** Il prossimo telefono trovera' uno schermo nuovo: quelli di prima non ci arrivano piu'. */
        fun forget(noBackupDir: File) { file(noBackupDir).delete() }
    }
}

/**
 * Il canale fra l'app YouTube e questo schermo, che passa da YouTube (la «Lounge»): di la' i comandi, di qua cosa si vede.
 * Ci presentiamo col nome di questa app. [onMessage] e [onLink] arrivano su un thread della rete.
 */
class TubeLounge(context: Context, private val name: String, private val onMessage: (TubeMessage) -> Unit, private val onLink: (Boolean) -> Unit) {

    val identity = TubeIdentity.of(context.noBackupFilesDir)
    private val net = Executors.newSingleThreadScheduledExecutor { Thread(it, "tube-net") }
    @Volatile private var closed = false
    /** Collegati, o in attesa di esserlo di nuovo. */
    @Volatile var open = false; private set
    @Volatile private var turn = 0
    @Volatile private var poll: HttpURLConnection? = null
    private var music = false
    private var token = ""
    @Volatile private var sid = ""
    @Volatile private var gsession = ""
    @Volatile private var last = 0
    private var rid = 0
    private var offset = 0
    private var failures = 0

    private class Refused(val code: Int) : IOException("HTTP $code")

    /** Si ricollega chi ha gia' trasmesso. */
    fun resume() { if (identity.known) later { connect() } }

    /** Il telefono ha chiesto di partire e aspetta di trovarci con questo codice. */
    fun launch(l: TubeRules.Launch): Boolean = wait {
        if (!open || music != l.music) { music = l.music; connect() }
        if (sid.isEmpty()) throw IOException("non collegati")
        post("pairing/register_pairing_code", screen() + ("pairing_code" to l.code))
        true
    } ?: false

    /** Il codice da scrivere nell'app YouTube, quando il telefono non trova lo schermo. */
    fun code(done: (String?) -> Unit) = later {
        done(runCatching {
            if (!open) connect()
            TubeRules.code(post("pairing/get_pairing_code?ctx=pair", screen() + ("lounge_token" to token)))
        }.onFailure { Diag.log("YouTube: codice non avuto (${why(it)})") }.getOrNull())
    }

    fun send(vararg messages: Pair<String, Map<String, String>>) = later {
        if (sid.isEmpty()) return@later
        val body = linkedMapOf("count" to "${messages.size}", "ofs" to "$offset")
        offset += messages.size
        messages.forEachIndexed { i, (name, fields) ->
            body["req${i}__sc"] = name
            fields.forEach { (k, v) -> body["req${i}_$k"] = v }
        }
        val url = "bc/bind?" + query("SID" to sid, "RID" to "${rid++}", "AID" to "$last", "gsessionid" to gsession)
        try {
            try { post(url, body) } catch (e: Refused) { throw e } catch (_: IOException) { post(url, body) } // stesso RID: non si raddoppia
        } catch (e: IOException) {
            Diag.log("YouTube: invio non riuscito (${why(e)})")
            if (e is Refused) connect()
        }
    }

    // ---- sul thread «net» ----

    private fun later(what: () -> Unit) {
        if (!closed) runCatching { net.execute { if (!closed) runCatching(what).onFailure { Diag.log("YouTube: ${why(it)}") } } }
    }

    private fun <T> wait(what: () -> T): T? = runCatching { net.submit<T> { what() }.get(12, TimeUnit.SECONDS) }
        .onFailure { Diag.log("YouTube: avvio non riuscito (${why(it.cause ?: it)})") }.getOrNull()

    private fun connect() {
        turn++
        runCatching { poll?.disconnect() }
        sid = ""; gsession = ""; last = 0; offset = 0
        rid = (41_000..49_999).random()
        open = true
        try {
            if (!identity.known) newScreen()
            try {
                begin()
            } catch (e: Refused) {
                if (e.code !in 400..499) throw e
                newScreen() // YouTube non ci riconosce piu'
                begin()
            }
            failures = 0
            Diag.log("YouTube: collegato")
            val t = turn
            Thread({ listen(t) }, "tube-listen").start()
            onLink(true)
        } catch (e: Exception) {
            onLink(false)
            again()
            throw e
        }
    }

    private fun again() {
        val t = turn
        val wait = minOf(60L, 3L shl minOf(failures++, 5))
        runCatching { net.schedule({ if (!closed && t == turn) runCatching { connect() }.onFailure { Diag.log("YouTube: ${why(it)}") } }, wait, TimeUnit.SECONDS) }
    }

    private fun newScreen() {
        val j = JSONObject(get("pairing/generate_screen_id?enable_screen_id_secret_generation=true"))
        identity.set(j.getString("screenId"), j.getString("screenIdSecret"))
    }

    private fun begin() {
        token = JSONObject(post("pairing/get_lounge_token_batch", mapOf("screen_ids" to identity.screen)))
            .getJSONArray("screens").getJSONObject(0).getString("loungeToken")
        val info = JSONObject().put("brand", "OpenBoxAuto").put("model", "OpenBoxAuto").put("year", 0).put("os", "Android")
            .put("osVersion", android.os.Build.VERSION.RELEASE).put("chipset", "").put("clientName", "OPENBOXAUTO")
            .put("dialAdditionalDataSupportLevel", "unsupported").put("mdxDialServerType", "MDX_DIAL_SERVER_TYPE_UNKNOWN")
        val first = TubeChunks().add(post("bc/bind?" + query("RID" to "${rid++}", "CVER" to "1", "deviceInfo" to info.toString()), mapOf("count" to "0")))
        first.forEach(::take)
        if (sid.isEmpty() || gsession.isEmpty()) throw IOException("sessione incompleta")
    }

    private fun take(m: TubeMessage) {
        last = maxOf(last, m.id)
        when (m.name) {
            "c" -> sid = m.args.optString(0)
            "S" -> gsession = m.args.optString(0)
            "noop" -> Unit
            else -> runCatching { onMessage(m) }.onFailure { Diag.error("YouTube, ${m.name}", it) }
        }
    }

    // ---- canale in arrivo ----

    private fun listen(t: Int) {
        var errors = 0
        while (!closed && t == turn) {
            try {
                val c = request("bc/bind?" + query("RID" to "rpc", "SID" to sid, "CI" to "0", "AID" to "$last", "gsessionid" to gsession, "TYPE" to "xmlhttp"))
                poll = c
                c.readTimeout = 60_000 // tace al massimo mezzo minuto
                if (c.responseCode != 200) throw Refused(c.responseCode)
                val chunks = TubeChunks()
                val chars = CharArray(4096)
                c.inputStream.reader().use { r ->
                    while (!closed && t == turn) {
                        val n = r.read(chars)
                        if (n < 0) break
                        chunks.add(String(chars, 0, n)).forEach { if (t == turn) take(it) }
                        errors = 0
                    }
                }
            } catch (e: Exception) {
                if (closed || t != turn) return
                if (e is Refused || ++errors > 5) {
                    Diag.log("YouTube: canale perso (${why(e)})")
                    later { if (t == turn) { onLink(false); connect() } }
                    return
                }
                runCatching { Thread.sleep(1000L * errors) }
            }
        }
    }

    // ---- HTTP ----

    private fun secret() = mapOf("screenIdSecret" to identity.secret, "enforce_screen_id_secret_validation" to "true")

    private fun screen() = mapOf("access_type" to "permanent", "app" to APP, "screen_id" to identity.screen, "screenId" to identity.screen,
        "screen_name" to name, "device_id" to identity.device) + secret()

    private fun query(vararg more: Pair<String, String>) = form(linkedMapOf("device" to "LOUNGE_SCREEN", "id" to identity.device, "name" to name,
        "app" to APP, "theme" to (if (music) "m" else "cl"), "capabilities" to "dsp,mic,dpa,ntb", "cst" to "m", "mdxVersion" to "2",
        "loungeIdToken" to token, "VER" to "8", "v" to "2", "t" to "1", "zx" to UUID.randomUUID().toString().take(8)) + secret() + more)

    private fun form(m: Map<String, String>) = m.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }

    private fun request(path: String) = (URL(BASE + path).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 8000
        instanceFollowRedirects = false
        setRequestProperty("User-Agent", "OpenBoxAuto")
    }

    private fun get(path: String) = read(request(path))

    private fun post(path: String, body: Map<String, String>): String = read(request(path).apply {
        requestMethod = "POST"
        doOutput = true
        outputStream.use { it.write(form(body).toByteArray()) }
    })

    private fun read(c: HttpURLConnection): String {
        if (c.responseCode != 200) throw Refused(c.responseCode)
        return c.inputStream.use { String(it.readBytes()) }
    }

    /** Mai il messaggio intero: puo' portarsi dietro l'indirizzo coi segreti. */
    private fun why(e: Throwable) = if (e is Refused) "HTTP ${e.code}" else e.javaClass.simpleName

    fun close() {
        if (closed) return
        if (sid.isNotEmpty()) send("loungeScreenDisconnected" to emptyMap())
        closeIn(500)
    }

    private fun closeIn(ms: Long) {
        // L'ultimo saluto parte, poi si chiude tutto.
        runCatching { net.schedule({ closed = true; turn++; runCatching { poll?.disconnect() }; net.shutdownNow() }, ms, TimeUnit.MILLISECONDS) }
    }

    private companion object {
        const val BASE = "https://www.youtube.com/api/lounge/"
        const val APP = "openboxauto"
    }
}
