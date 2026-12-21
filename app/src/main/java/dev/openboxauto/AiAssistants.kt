package dev.openboxauto

import android.content.Context

/**
 * Assistenti AI vocali che si possono aprire sullo schermo dell'auto (icona microfono).
 * La voce in ingresso e la risposta parlata sono quelle dell'app scelta (Gemini Live,
 * modalita' vocale di ChatGPT, ecc.); l'audio esce dalle casse dell'auto tramite Android Auto.
 */
object AiAssistants {

    /** [labelRes] = nome da tradurre; altrimenti [name] (marchio, uguale in ogni lingua). */
    data class Choice(val id: String, private val name: String, val packages: List<String>, private val labelRes: Int = 0) {
        val label: String get() = if (labelRes != 0) tr(labelRes) else name
    }

    private const val GEMINI_APP = "com.google.android.apps.bard"
    private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"

    // I pacchetti sono in ordine di preferenza. L'assistente vocale "di sistema"
    // (VOICE_COMMAND/ASSIST) non serve: e' un passaggio che apre l'assistente sullo schermo
    // del telefono, non su un display secondario. Per Gemini senza app si usa l'app Google,
    // che ha la conversazione vocale (pulsante con l'onda) con risposta parlata.
    val all = listOf(
        Choice("gemini", "Gemini", listOf(GEMINI_APP, GOOGLE_APP)),
        Choice("chatgpt", "ChatGPT", listOf("com.openai.chatgpt")),
        Choice("claude", "Claude", listOf("com.anthropic.claude")),
        Choice("copilot", "Copilot", listOf("com.microsoft.copilot")),
        Choice("perplexity", "Perplexity", listOf("ai.perplexity.app.android")),
        Choice("google", "Google", listOf(GOOGLE_APP), R.string.setup_ai_google),
    )

    private const val PREFS = "openbox"
    private const val KEY = "assistant"
    private const val DEFAULT = "gemini"

    fun selected(context: Context): Choice {
        val id = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, DEFAULT)
        return all.firstOrNull { it.id == id } ?: all.first()
    }

    fun select(context: Context, id: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, id).apply()
        Diag.log("Assistente AI: $id")
    }

    /** Activity principale dell'app, o null se non e' installata. */
    fun component(context: Context, choice: Choice): String? =
        choice.packages.firstNotNullOfOrNull { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg)?.component?.flattenToShortString()
        }

    /** Descrizione per la schermata del telefono. */
    fun describe(context: Context, choice: Choice): String {
        val comp = component(context, choice)
        return when {
            comp == null -> context.getString(R.string.setup_ai_not_installed, choice.label)
            choice.id == "gemini" && !comp.startsWith(GEMINI_APP) ->
                context.getString(R.string.setup_ai_gemini_via_google)
            else -> choice.label
        }
    }

    /**
     * Argomenti di `am start` per aprire l'assistente scelto. Se nessuna app della scelta e'
     * installata si apre l'app Google.
     */
    fun amArgs(context: Context): List<String> {
        val choice = selected(context)
        val comp = component(context, choice)
            ?: context.packageManager.getLaunchIntentForPackage(GOOGLE_APP)?.component?.flattenToShortString()
        return if (comp != null) {
            listOf(
                "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
                "-f", "0x10200000", "-n", comp,
            )
        } else {
            listOf("-a", "android.intent.action.VOICE_COMMAND", "-f", "0x10000000")
        }
    }
}
