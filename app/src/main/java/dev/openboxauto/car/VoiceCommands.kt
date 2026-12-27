package dev.openboxauto.car

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import dev.openboxauto.Diag
import dev.openboxauto.R
import dev.openboxauto.smarthome.SmartAction
import dev.openboxauto.smarthome.SmartHome
import java.util.Locale

/**
 * Comandi vocali dal microfono di OpenBoxAuto (barra di Android Auto).
 *
 * Il riconoscimento e' quello di sistema (Google), nella lingua del telefono. Che cosa vuol dire la frase lo decide
 * [VoicePhrases], in tutte e cinque le lingue dell'app insieme:
 * - "apri YouTube", "avvia Maps", "YouTube a destra", "apri Chrome a sinistra"
 * - "dividi" / "schermo diviso", "schermo intero" / "unisci", "sette a tre", "meta'"
 * - "home" / "menu", "indietro", "widget" / "cruscotto", "app"
 * - "spegni lo schermo del telefono", "accendi lo schermo del telefono"
 * - il nome di un pulsante della Domotica, da solo o dopo "attiva" / "avvia"
 * - "metti Radio Deejay", "ferma la radio", "prossima stazione"
 * - "portami a casa", "distributore piu' economico", "dove ho parcheggiato" ([VoiceTasks])
 * - "assistente" / "Gemini" / qualsiasi altra frase: si apre l'assistente AI scelto.
 *
 * Il microfono usato e' quello del telefono: Android Auto passa il microfono dell'auto solo
 * al proprio assistente. La frase non va mai nel registro: solo che tipo di comando era.
 */
internal class VoiceCommands(private val context: Context, private val actions: Actions) {

    interface Actions {
        /** [quiet]: senza «Apro …», quando segue un'altra risposta (vedi [notify]). */
        fun openApp(pane: Int?, component: String, label: String, quiet: Boolean = false)
        fun setSplit(on: Boolean)
        /** Rapporto fisso dello schermo diviso (0.7 = 7:3); divide lo schermo se serve. */
        fun setRatio(ratio: Float)
        fun home()
        fun widgets()
        fun apps()
        fun back()
        fun phonePanel(on: Boolean)
        fun assistant()
        fun smartHome(action: SmartAction)
        /** Apre qualcosa nel riquadro attivo con gli argomenti di `am start`; false se l'auto non e' pronta. */
        fun start(args: List<String>): Boolean
        /** Messaggio sullo schermo. Android Auto ne mostra tre al minuto e scarta gli altri: uno solo per comando. */
        fun notify(text: String)
    }

    private var recognizer: SpeechRecognizer? = null

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Va chiamato sul thread principale. */
    fun listen() {
        if (!hasPermission()) {
            actions.notify(context.getString(R.string.car_voice_need_mic))
            Diag.log("Comandi vocali: manca il permesso del microfono, apro l'assistente")
            actions.assistant()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            Diag.log("Comandi vocali: riconoscimento non disponibile, apro l'assistente")
            actions.assistant()
            return
        }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                actions.notify(context.getString(R.string.car_voice_listening))
            }
            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                handle(heard)
                release()
            }
            override fun onError(error: Int) {
                Diag.log("Comandi vocali: errore $error")
                actions.notify(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            context.getString(R.string.car_voice_not_understood)
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            context.getString(R.string.car_voice_no_permission)
                        else -> context.getString(R.string.car_voice_error, error)
                    }
                )
                release()
            }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            // La lingua del telefono: le parole chiave si capiscono comunque in tutte e cinque.
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        })
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    // ---- dalla frase al comando ----

    private val tasks = VoiceTasks(context, actions)

    fun handle(heard: List<String>) {
        val apps by lazy(::installed)
        val command = VoicePhrases({ apps }, { SmartHome.actions(context) }, { tasks.places() }, { tasks.stations() }, CarRadioActivity.COMPONENT)
            .understand(heard)
        Diag.log("Comando vocale: ${kind(command)}")
        tasks.forget()
        when (command) {
            is VoiceCommand.Split -> actions.setSplit(command.on)
            is VoiceCommand.Ratio -> actions.setRatio(command.ratio)
            VoiceCommand.Home -> actions.home()
            VoiceCommand.Widgets -> actions.widgets()
            VoiceCommand.Apps -> actions.apps()
            VoiceCommand.Back -> actions.back()
            is VoiceCommand.PhonePanel -> actions.phonePanel(command.on)
            VoiceCommand.Assistant -> actions.assistant()
            is VoiceCommand.Smart -> actions.smartHome(command.action)
            is VoiceCommand.OpenApp -> actions.openApp(command.pane, command.app.component, command.app.label)
            VoiceCommand.RadioOn -> tasks.radioOn()
            is VoiceCommand.RadioOff -> tasks.radioOff(command.close)
            is VoiceCommand.RadioStep -> tasks.radioStep(command.by)
            is VoiceCommand.Play -> tasks.play(command.station)
            is VoiceCommand.FindStation -> tasks.find(command, ::free)
            is VoiceCommand.GoTo -> tasks.goTo(command.id)
            is VoiceCommand.Fuel -> tasks.fuel(command.cheapest)
            VoiceCommand.FindCar -> tasks.findCar()
            VoiceCommand.SaveParking -> tasks.saveParking()
            VoiceCommand.Free -> free()
        }
    }

    /** Nessun comando: la frase e' per l'assistente AI. */
    private fun free() {
        actions.notify(context.getString(R.string.car_voice_opening_assistant))
        actions.assistant()
    }

    /** Per il registro: che tipo di comando, mai la frase ne' i nomi. */
    private fun kind(c: VoiceCommand): String = when (c) {
        is VoiceCommand.OpenApp -> "app"
        is VoiceCommand.Smart -> "domotica"
        is VoiceCommand.Play, is VoiceCommand.FindStation, VoiceCommand.RadioOn, is VoiceCommand.RadioOff, is VoiceCommand.RadioStep -> "radio"
        is VoiceCommand.GoTo -> "destinazione"
        is VoiceCommand.Fuel -> "distributore"
        VoiceCommand.FindCar, VoiceCommand.SaveParking -> "parcheggio"
        VoiceCommand.Assistant, VoiceCommand.Free -> "assistente"
        else -> "schermo"
    }

    private fun installed(): List<VoiceApp> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { VoiceApp("${it.activityInfo.packageName}/${it.activityInfo.name}", it.loadLabel(pm).toString()) }
            .plus(VoiceApp(CarMirrorActivity.COMPONENT, context.getString(R.string.mirror_app)))
            .plus(VoiceApp(CarRadioActivity.COMPONENT, context.getString(R.string.radio_name)))
    }
}
