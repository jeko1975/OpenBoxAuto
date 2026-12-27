package dev.openboxauto;

import android.content.Intent;
import android.os.Bundle;
import android.view.Surface;

// Servizio che gira come utente shell (processo ShellMain, avviato dall'app con il Debug
// wireless o dal PC con adb): crea il display dell'auto, ci avvia le app e ci inietta i tocchi.
// I codici 16777114 e 1 vengono dalle versioni con Shizuku: tenuti per non rinumerare.
interface IOpenBoxService {
    void destroy() = 16777114;
    void exit() = 1;

    // Utente, versione di Android e permessi rilevanti: per la diagnosi.
    String whoami() = 2;

    // Display virtuale agganciato alla superficie di Android Auto. Restituisce il displayId.
    int createDisplay(in Surface surface, int width, int height, int dpi) = 3;
    void releaseDisplay(int displayId) = 4;

    // Avvia un'activity ("pacchetto/classe") sul display. Restituisce l'output di am.
    String launch(int displayId, String component) = 5;

    void injectMotion(int displayId, int action, float x, float y, long downTime, long eventTime) = 6;
    void injectKey(int displayId, int keyCode) = 7;

    // Nuove dimensioni del display (spostamento della barra dello schermo diviso).
    void resizeDisplay(int displayId, int width, int height, int dpi) = 8;

    // `am start --display N` con argomenti liberi (azione, categoria, componente...).
    String start(int displayId, in List<String> args) = 9;

    // Accende o spegne solo il pannello del telefono (il telefono resta acceso, come scrcpy).
    // Restituisce false se l'API nascosta non c'e'.
    boolean setPhonePanel(boolean on) = 10;

    // App in primo piano su ogni display: righe "displayId pacchetto" (da `am stack list`).
    String topPackages() = 11;

    // Configurazione guidata: scrive un'impostazione globale fra quelle ammesse
    // (stay_on_while_plugged_in, force_resizable_activities). False se non ammessa o fallita.
    boolean putGlobalSetting(String key, String value) = 12;

    // Widget dell'auto: invia la PendingIntent (il binder IIntentSender) come shell, con le
    // opzioni (display di lancio) verificate sull'uid della shell. Vedi CarWidgetHost.
    void sendIntentSender(IBinder target, in Intent fillIn, String resolvedType, in Bundle options) = 13;

    // `am force-stop` di un'app (riavvio delle app che tornano dall'auto al telefono).
    boolean forceStop(String packageName) = 14;

    // Registro delle chiusure (crash/CrashLog): l'ultima chiusura improvvisa di questo processo, o null.
    // Si consegna una volta sola.
    String takeCrash() = 15;

    // Solo build di debug: chiude il processo con un errore finto.
    void debugCrash() = 16;

    // Su questo display la tastiera non si vede (Android 11, o nascosta dal blocco se locked): se ne apre una nostra.
    boolean needsCarKeyboard(int displayId, boolean locked) = 17;

    // Campo di testo attivo sul display con la tastiera chiesta (car/TextField.pack), o null.
    String textField(int displayId) = 18;

    // Scrive il testo come tasti. False, senza scrivere niente, se una lettera non ha un tasto.
    boolean typeText(int displayId, String text) = 19;

    // Reinstalla questa stessa app dal suo APK con la provenienza dal Play Store (service/Reinstall). Se riesce
    // l'app si chiude prima della risposta e si riapre da sola; se torna, il testo e' l'errore.
    String reinstallFromPlay() = 20;

    // YouTube nel riquadro: dov'e' il video, la finestra e il titolo (car/TubeScreen.pack); null se li' c'e' un'altra app.
    String youTube(int displayId) = 21;
}
