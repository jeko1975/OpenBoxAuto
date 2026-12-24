package dev.openboxauto.smarthome

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.openboxauto.R
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Disegno di un pulsante; [key] e' quello salvato. */
enum class SmartIcon(val key: String, @DrawableRes val res: Int, @StringRes val label: Int) {
    LIGHT("light", R.drawable.ic_smart_light, R.string.smart_icon_light),
    POWER("power", R.drawable.ic_smart_power, R.string.smart_icon_power),
    GATE("gate", R.drawable.ic_smart_gate, R.string.smart_icon_gate),
    SHUTTER("shutter", R.drawable.ic_smart_shutter, R.string.smart_icon_shutter),
    HOME("home", R.drawable.ic_smart_home, R.string.smart_icon_home),
    ROUTINE("routine", R.drawable.ic_smart_routine, R.string.smart_icon_routine);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: ROUTINE
    }
}

/**
 * Un pulsante della scheda «Domotica»: chiama [url] (webhook di una scena eWeLink, servizio ponte per le routine di Alexa,
 * Home Assistant...). Chi ha l'indirizzo comanda il dispositivo: e' un segreto, e non va mai nel registro.
 * [sensitive]: cancelli e portoni. Chiede conferma sullo schermo, vuole il telefono sbloccato e non parte a voce.
 */
class SmartAction(
    val id: String,
    val name: String,
    val icon: SmartIcon,
    val url: String,
    val post: Boolean = false,
    val sensitive: Boolean = false,
) {
    /** Senza indirizzo: se finisce in un registro non lo svela. */
    override fun toString() = "SmartAction($id)"
}

/** Com'e' andato un comando. «Inviato» non vuol dire acceso: il servizio dice solo di averlo ricevuto. */
enum class SmartOutcome { SENT, REFUSED, NOT_SENT, UNKNOWN }

/** Regole senza Android, provate in SmartRulesTest. */
object SmartRules {

    const val MAX_ACTIONS = 12
    const val MAX_NAME = 24
    private const val MAX_URL = 2000

    /** L'indirizzo ripulito dagli spazi attorno, o null se non e' un https valido (in http il segreto viaggerebbe in chiaro). */
    fun cleanUrl(text: String): String? {
        val t = text.trim()
        if (t.length > MAX_URL) return null
        val u = runCatching { URI(t) }.getOrNull() ?: return null
        return t.takeIf { u.scheme.equals("https", true) && !u.host.isNullOrEmpty() && u.userInfo == null }
    }

    /** Solo il nome del sito, per riconoscere un pulsante senza mostrare il segreto. */
    fun host(url: String): String = runCatching { URI(url).host }.getOrNull().orEmpty()

    /** Esito dalla risposta. Alcuni servizi rispondono 200 anche quando rifiutano, e lo dicono nel testo. */
    fun outcome(code: Int, body: String): SmartOutcome = when {
        code in 200..299 -> if (saysError(body)) SmartOutcome.REFUSED else SmartOutcome.SENT
        code >= 500 -> SmartOutcome.UNKNOWN
        else -> SmartOutcome.REFUSED // anche i rinvii: l'indirizzo segreto non si manda a un altro sito
    }

    /** {"error": 0} e' un si' (eWeLink); {"error": 405}, {"error": "INVALID_TOKEN"} e {"success": false} sono un no. */
    private fun saysError(body: String): Boolean {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return false
        if (o.has("success") && !o.optBoolean("success", true)) return true
        return when (val e = o.opt("error")) {
            is Number -> e.toInt() != 0
            is Boolean -> e
            is String -> e.isNotBlank() && e != "0"
            is JSONObject -> true
            else -> false
        }
    }

    /**
     * Il pulsante chiamato a voce: il nome esatto, da solo o dopo «attiva», «avvia»... Niente somiglianze e niente «accendi» o
     * «spegni» davanti: con un pulsante «Luci» che accende, «spegni luci» le accenderebbe. Le parole sono gia' normalizzate.
     */
    fun match(phrase: String, actions: List<SmartAction>, words: (String) -> String): SmartAction? {
        if (phrase.isBlank()) return null
        val named = actions.map { words(it.name) to it }.filter { it.first.isNotEmpty() }
        named.firstOrNull { it.first == phrase }?.let { return it.second }
        val rest = START.find(phrase)?.let { phrase.substring(it.range.last + 1) } ?: return null
        return named.firstOrNull { it.first == rest || it.first == ARTICLE.replace(rest, "") }?.second
    }

    private val START = Regex("^(?:attiva|avvia|esegui|fai partire|lancia|activate|run|start|trigger|active|lance|execute|demarre|" +
        "aktiviere|starte|activa|ejecuta|inicia|lanza) ")
    private val ARTICLE = Regex("^(?:il|lo|la|l|i|gli|le|the|les|der|die|das|den|el|los|las) ")

    fun toJson(actions: List<SmartAction>): String = JSONArray().apply {
        actions.forEach { a ->
            put(JSONObject().put("id", a.id).put("name", a.name).put("icon", a.icon.key).put("url", a.url)
                .put("post", a.post).put("sensitive", a.sensitive))
        }
    }.toString()

    /** Un indirizzo che non e' (piu') valido non entra. Se manca il campo, il pulsante e' delicato. */
    fun fromJson(text: String): List<SmartAction> {
        val a = JSONArray(text)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val url = cleanUrl(o.optString("url")) ?: return@mapNotNull null
            val id = o.optString("id").ifEmpty { return@mapNotNull null }
            SmartAction(id, o.optString("name"), SmartIcon.of(o.optString("icon")), url, o.optBoolean("post"), o.optBoolean("sensitive", true))
        }
    }
}
