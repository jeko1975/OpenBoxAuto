<p align="center"><img src="docs/logo.svg" alt="OpenBoxAuto" width="440"></p>

<p align="center"><a href="README.md">English</a> · <b>Italiano</b></p>

# OpenBoxAuto

<p align="center">
  <img src="docs/demo/openboxauto-demo.webp" width="800" alt="Dimostrazione animata di OpenBoxAuto sullo schermo dell'auto: cruscotto a schede, Google Maps, schermo diviso con la Calcolatrice, prossima svolta, strumenti OBD, stile K.I.T.T., codici di errore spiegati, stili delle schede">
  <br><a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-demo.mp4">Scarica il video</a> (MP4, 55 s, senza audio, 10 MB)
  <br><sub>Ripreso sul Desktop Head Unit di Google, l'emulatore dello schermo dell'auto, con dati di prova; i valori OBD sono simulati.</sub>
</p>

<p align="center">
  <img src="docs/demo/openboxauto-demo-2.webp" width="800" alt="Seconda dimostrazione animata di OpenBoxAuto: radio via internet con stazioni a schede, lettore grande, ventidue stili animati in grande, canali tematici ed equalizzatore, meteo a schermo intero, neve lungo il percorso, messaggi letti e risposta a voce, chiamate ai contatti scelti, avviso autovelox, distributori coi prezzi, scadenza della sosta, pulsante del cancello vicino a casa, sfondi e colori della notte">
  <br><b>Seconda parte:</b> radio, meteo, messaggi, chiamate, avvisi, prezzi dei carburanti, domotica. <a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-demo-2.mp4">Scarica il video</a> (MP4, 95 s, senza audio, 16 MB)
  <br><sub>Stesso emulatore, dati di prova: contatti, messaggi, pulsanti di casa e avvisi sono inventati.</sub>
</p>

<p align="center">
  <img src="docs/demo/openboxauto-demo-obd.webp" width="800" alt="Terza dimostrazione animata di OpenBoxAuto: stili del cruscotto OBD, limiti su qualunque valore, grafici dal vivo, riassunto e riproduzione del viaggio, riflesso sul parabrezza, strumenti">
  <br><b>Terza parte:</b> i dati dell'auto dall'OBD. <a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-demo-obd.mp4">Scarica il video</a> (MP4, 56 s, senza audio, 9 MB)
  <br><sub>Emulatore e telefono, valori del simulatore integrato.</sub>
</p>

Trasforma un telefono Android in una "AI box" in stile Ottocast, senza hardware aggiuntivo.
Telefono di sviluppo: **Realme X2 Pro (RMX1931EEA), Android 11, senza root**. Dal 22/12 senza
Shizuku: il servizio lo avvia l'app stessa con il Debug wireless.
Provata anche su un **Pixel 7 con Android 17** col DHU (vedi [Pixel e Android 17](#pixel-e-android-17)):
cruscotto, griglia delle app, schermo diviso, tocchi, Google Maps, Waze, Instagram e Meteo di
Google in orizzontale.
Il Realme GT2 europeo non si sblocca dall'app ufficiale (Deep Testing), quindi niente root per ora. Il telefono, collegato **col cavo** ad Android Auto (Geely Starray), porta sullo
schermo dell'auto **qualsiasi app**, comprese quelle di streaming. Lo schermo del telefono resta
indipendente.

> ⚠️ **Le funzioni OBD si usano a proprio rischio.** Gli autori non rispondono di eventuali danni all'auto, a persone o a cose. Leggi l'[esclusione di responsabilità](#esclusione-di-responsabilità-per-le-funzioni-obd) prima di collegare un adattatore.

## Accoppiamento passo per passo

<p align="center">
  <img src="docs/demo/openboxauto-pairing-it.webp" width="800" alt="Accoppiamento passo per passo: Sistema, Accoppia, Debug wireless, Associa dispositivo con codice di accoppiamento, codice di 6 cifre scritto nella notifica di OpenBoxAuto, servizio pronto">
  <br><a href="https://github.com/jeko1975/OpenBoxAuto/raw/main/docs/demo/openboxauto-pairing-it.mp4">Scarica il video</a> (MP4, 35 s, senza audio, 4 MB)
  <br><sub>Schermate vere di un Pixel 7 in inglese; altre notifiche e nomi di rete sono tolti.</sub>
</p>

## Installazione

1. Sul telefono scarica l'ultimo `OpenBoxAuto-<versione>.apk` dalle
   [Release](https://github.com/jeko1975/OpenBoxAuto/releases/latest) e aprilo. Android chiede di
   consentire le installazioni dal browser o dal gestore dei file. (Il file `.sha256` accanto serve a
   controllare lo scaricamento.)
2. Apri OpenBoxAuto e segui la configurazione guidata, un passo per schermata: Debug wireless,
   *Origini sconosciute* di Android Auto, permessi, opzioni sviluppatore. Servono Android 11 o
   successivo e una rete Wi-Fi: niente root, niente computer.
3. Collega l'auto e apri **OpenBoxAuto** dal launcher di Android Auto.

**Se OpenBoxAuto sparisce da Android Auto**: scollega e ricollega l'auto; guarda che sia spuntata nell'elenco delle app delle
impostazioni di Android Auto; spegni e riaccendi *Origini sconosciute*; termina Android Auto dalle impostazioni del telefono e
ricollega. Se non torna: OpenBoxAuto → Diagnosi → **Provenienza dal Play Store**, che pero' **non sempre basta**: su un Pixel 7 con un'auto vera
(30/12/2026) Android Auto ha chiesto al Play Store se l'app era dell'account e l'ha nascosta lo stesso («app owners empty», «Package DENIED»
nel registro). Col DHU quel controllo non c'e'. Non disinstallare l'app: si perdono le impostazioni. Puo' succedere anche con tutto a posto: per
[Google](https://developer.android.com/training/cars/testing#unknown-sources) *Origini sconosciute* non vale per le app fatte con
la libreria per auto, come questa, che dovrebbero arrivare dal Play Store.

Se Android rifiuta l'*accesso alle notifiche* come impostazione con limitazioni: Impostazioni → App →
OpenBoxAuto → ⋮ → **Consenti impostazioni con limitazioni** (da Android 13), poi riprova.

**Per aggiornare** apri il nuovo APK sopra la versione vecchia: le impostazioni restano. Una build di
debug (compilata da te o scaricata da Actions) ha un'altra firma: va prima disinstallata, e le
impostazioni si perdono. Esporta prima la configurazione.

## Esclusione di responsabilità per le funzioni OBD

**Chi usa le funzioni OBD di OpenBoxAuto lo fa interamente a proprio rischio, e lo accetta.**

- **Nessuna garanzia.** OpenBoxAuto è un progetto amatoriale e gratuito, fornito «così com'è». Valori, codici di errore, descrizioni e avvisi possono essere sbagliati, in ritardo, incompleti o mancare. L'app non è uno strumento di diagnosi professionale ed è stata provata su pochissime auto vere.
- **Nessuna responsabilità.** Nei limiti massimi consentiti dalla legge, gli autori e chi collabora al progetto non rispondono di alcun danno o costo che derivi dall'uso dell'app, dal non poterla usare o dall'essersi fidati di quello che mostra. Sono compresi i danni all'auto, alle sue centraline, alla batteria, all'antifurto, all'adattatore, al telefono o al PC, e poi guasti, riparazioni, perdita di dati o della garanzia, multe, incidenti e danni a persone o cose.
- **La tua auto, il tuo adattatore.** L'app parla con le centraline attraverso un adattatore che non produciamo e non controlliamo. Certe auto reagiscono male anche alle sole letture. Se succede qualcosa di strano (spie, clacson, antifurto, comportamenti insoliti) stacca subito l'adattatore. Non lasciarlo collegato ad auto parcheggiata: può scaricare la batteria.
- **Cancellare i codici di errore** elimina dati che al meccanico possono servire e azzera i controlli sulle emissioni. Non ripara il guasto. Non cancellarli senza conoscerne la causa.
- **In strada.** Non usare mai l'app mentre guidi e rispetta le leggi del tuo paese. Non affidarle mai la sicurezza: gli strumenti e le spie dell'auto vengono sempre prima.
- **Prima di riparare o sostituire qualcosa** fai controllare l'auto da un meccanico qualificato.

Se non accetti, non usare le funzioni OBD. Queste condizioni si aggiungono alle sezioni 15 e 16 della [licenza GPL-3.0](LICENSE) e non limitano i diritti e le responsabilità che la legge non permette di escludere.

## Provato con

| Telefono | Android | Schermo | Che cosa |
|---|---|---|---|
| Realme X2 Pro | 11 (ColorOS) | Geely Starray, col cavo; Desktop Head Unit | Il telefono su cui si sviluppa OpenBoxAuto |
| Pixel 7 | 17 | Solo Desktop Head Unit, non in auto | Cruscotto, griglia delle app, schermo diviso, tocchi, Google Maps, Waze, Instagram e Meteo di Google in orizzontale |

Il Desktop Head Unit e' l'emulatore di Google dello schermo dell'auto. Le novita' della 0.22.0, della
0.23.0, della 0.24.0, della 0.25.0, della 0.26.0, della 0.27.0, della 0.28.0, della 0.29.0, della 0.30.0, della 0.31.0, della 0.31.1, della 0.32.0, della 0.33.0, della 0.33.1, della 0.34.0, della 0.34.1, della 0.35.0, della 0.35.1, della 0.35.2, della 0.35.3, della 0.35.4, della 0.35.5, della 0.35.6, della 0.36.0, della 0.37.0, della 0.38.0, della 0.38.1, della 0.38.2, della 0.38.3, della 0.39.0 e della 0.40.0 non sono ancora state provate in auto.

**Hai un altro telefono o un'altra auto?** Dicci come va, anche se funziona tutto:
[segnala che cosa hai provato](https://github.com/jeko1975/OpenBoxAuto/issues/new?title=Provato%20con%3A%20&body=Telefono%20e%20versione%20di%20Android%3A%0AAuto%20%28marca%2C%20modello%2C%20anno%3B%20niente%20targa%20o%20telaio%29%3A%0ACavo%20o%20senza%20fili%3A%0AVersione%20di%20OpenBoxAuto%3A%0AChe%20cosa%20funziona%3A%0AChe%20cosa%20no%3A%0A).
Per qualcosa che non va c'e' il [modulo dei problemi](https://github.com/jeko1975/OpenBoxAuto/issues/new/choose).
Le segnalazioni sono pubbliche: niente indirizzi, targhe, telai o nomi del Wi-Fi.

## Schermate

Dal Desktop Head Unit di Google (800x480), telefono in italiano; dati personali sfocati.

| Cruscotto a widget | Schermo diviso |
|---|---|
| ![Cruscotto a widget](docs/screenshots/dashboard.png) | ![Schermo diviso: cruscotto e Calcolatrice](docs/screenshots/split-screen.png) |
| **Meteo a tutto schermo** | **Griglia delle app** |
| ![Meteo a tutto schermo](docs/screenshots/weather.png) | ![Griglia delle app con preferiti e categorie](docs/screenshots/app-grid.png) |
| **Stili delle schede** (riquadri grandi, dati di prova) | **Avviso dei messaggi** |
| ![Cruscotto con orologio neon, tachimetro LED, contachilometri, indicatori, agenda e radar del parcheggio](docs/screenshots/card-styles.png) | ![Striscia dell'avviso di un messaggio sopra il cruscotto](docs/screenshots/message-alert.png) |
| **Preferiti come barra a sinistra** | **Preferiti 3x verticale** |
| ![Cruscotto con la scheda Preferiti come barra verticale a sinistra e le altre schede accanto](docs/screenshots/favorites-bar-left.png) | ![Cruscotto con la scheda Preferiti alta tre celle, 12 app su tre righe](docs/screenshots/favorites-3x-vertical.png) |
| **Cruscotto OBD, classico** | **Cruscotto OBD, digitale** |
| ![Cruscotto OBD a tutto schermo con contagiri e tachimetro](docs/screenshots/obd-dashboard.png) | ![Cruscotto OBD digitale](docs/screenshots/obd-digital.png) |
| **Valori, codici di errore e funzioni OBD** | |
| ![Valori OBD e codici spiegati: memorizzati, in attesa, permanenti](docs/screenshots/obd-codes.png) | |

Le schermate OBD usano il simulatore ELM327 integrato. Sul telefono:

| App sul telefono | Stili delle schede |
|---|---|
| <img src="docs/screenshots/phone-app.png" alt="Pagina principale dell'app sul telefono" width="300"> | <img src="docs/screenshots/phone-styles.png" alt="Scelta dello stile dell'orologio" width="300"> |

Le nove misure della scheda Preferiti (da sinistra a destra, dall'alto): 1x, 2x e 3x orizzontali;
2x e 3x verticali, barra a sinistra; barra a destra, sopra e sotto. Dati di prova, senza le
schede con dati personali.

![Le nove misure della scheda Preferiti sul cruscotto dell'auto](docs/screenshots/favorites-sizes.png)

I venticinque sfondi dell'auto disegnati dall'app (gli ultimi cinque si muovono):

![I venticinque sfondi disegnati: paesaggi, cielo e spazio, citta' e strada, astratti e animati](docs/screenshots/backgrounds.jpg)

La scelta dello stile di una scheda con le anteprime animate (tachimetro, riquadri grandi, dati
inventati):

![Griglia dei dieci stili del tachimetro, ognuno disegnato come una piccola scheda animata, quello scelto col bordo azzurro](docs/screenshots/style-previews.png)

Lo stile K.I.T.T. del cruscotto OBD: scanner, voce a barre e tasti luminosi che si premono, con i loro suoni.

![Cruscotto OBD nello stile K.I.T.T.: velocita' in cifre rosse nell'arco di LED, voce a tre colonne di barre fra due colonne di tasti luminosi, arco verde dei giri e barre a destra](docs/screenshots/obd-kitt.png)

## Cosa deve fare

Sono gli obiettivi di partenza. Ad oggi mancano lo streaming con DRM (senza root resta nero) e
l'apertura automatica sul telefono di un'app a scelta.

- **Schermo dell'auto**: un launcher con le app del telefono, che girano su un display virtuale
  proiettato in Android Auto. Nessun blocco in marcia.
- **Schermo del telefono**: al collegamento si sceglie (o si applica in automatico) un profilo:
  - *Standby*: pannello spento, sistema acceso;
  - *Dashboard*: widget personalizzabili;
  - *App a scelta*: per esempio un'app OBD come Car Scanner.
- **Streaming**: Netflix, Prime Video, Disney+, YouTube... devono funzionare. Le app bancarie non
  interessano.

## Architettura

```
 Android Auto (app Google)  <-- cavo USB -->  Geely Starray
        |  superficie del NavigationTemplate (Car App Library ufficiale)
        v
 OpenBoxAuto (app)  -- Surface + gesti -->  servizio root (app_process, uid system)
        |                                     - display virtuale trusted / secure / sempre sbloccato
        |                                     - avvio delle app sul display dell'auto
        |                                     - iniezione dei tocchi (InputManager, displayId)
        |                                     - spegnimento del pannello del telefono (power mode)
        v
 schermo del telefono: profilo standby / dashboard / app
```

### Scelte e cosa prendiamo dagli altri progetti (solo come esempio, codice nostro)

| Tema | Riferimento | Cosa ne ricaviamo |
|---|---|---|
| Superficie su Android Auto | [AnyAuto](https://github.com/GitMag/AnyAuto) (GPL-3.0), docs Google "Draw maps" | Template di navigazione + `ACCESS_SURFACE` e gesti ricostruiti in MotionEvent. Nessun SDK non ufficiale. |
| Display virtuale, input, pannello spento | [scrcpy](https://github.com/Genymobile/scrcpy) (Apache-2.0) | `--new-display`, iniezione con displayId, `setDisplayPowerMode` per spegnere il pannello senza sospendere. |
| App installate fuori dal Play Store | [UnknownAuto](https://github.com/GitMag/UnknownAuto/wiki) | Android Auto controlla l'installer: noi installiamo con `pm install -i com.android.vending`. |
| Server con app_process | [DiLink-Auto](https://github.com/andersonlucasg3/dilink-auto-android) (MIT) | jar avviato con `app_process` con privilegi elevati. |

Senza root il servizio gira come **uid shell** (avviato dall'app con il Debug wireless; fino al
0.18 con Shizuku), come AnyAuto: le app normali vanno
sull'auto, ma quelle con DRM (Netflix, Prime, Disney+) risultano nere: i menu si vedono, il
video diventa nero appena parte (visto anche in auto il 23/12/2026). Solo con il root il
servizio puo' girare come **uid system** e creare display **secure**, la condizione perche' le app
che impostano FLAG_SECURE non vengano oscurate. Il codice terra' separate le due modalita'.

### Streaming e DRM (da verificare sul telefono)

- Le app di streaming proteggono la finestra (FLAG_SECURE): serve un display virtuale *secure*
  (permesso di sistema, quindi uid system tramite root).
- Con Widevine **L1** i fotogrammi decodificati sono "protetti" e non si possono comporre su un
  display virtuale: resterebbero neri comunque. Soluzione prevista: forzare Widevine **L3**
  (modulo Magisk che disattiva liboemcrypto). Le app riproducono allora in definizione standard
  (circa 480-540p, che il flusso di Android Auto verso l'auto ridimensiona comunque).
- Da misurare sul GT2: livello Widevine prima e dopo lo sblocco del bootloader.

## Fasi

1. **Prototipo 1 (questo, senza root)**: l'app compare in Android Auto sullo Starray e disegna
   sullo schermo dell'auto una pagina di prova (orologio, fps, tasti, lista). Verifica: superficie,
   fluidita' in marcia, tocchi, scorrimenti. Standby "nero" sul telefono.
2. **Prototipo 2 (Shizuku, fatto in parte)**: servizio privilegiato con l'utente shell
   (`service/OpenBoxService.kt`, avviato da Shizuku, dal 22/12 dall'app stessa) che crea il display dell'auto sulla
   superficie di Android Auto, ci apre le app vere con `am start --display` e inietta i tocchi.
   Sul display gira il launcher `car/CarLauncherActivity.kt` (griglia delle app del telefono);
   Home e Indietro stanno nella barra di Android Auto.
3. **Schermo diviso e assistente (0.3.0)**: `car/Compositor.kt` disegna con OpenGL uno o due
   display virtuali affiancati sulla superficie di Android Auto, con una barra mobile in mezzo.
   Ogni riquadro e' un display vero della sua larghezza (mai stirato). I display non dipendono
   dalla superficie: se Android Auto la toglie (cambio di app) le app restano aperte.
   Icona microfono nella barra di Android Auto per l'assistente AI scelto sul telefono,
   Gemini di default (`AiAssistants.kt`). Il microfono nella fila in basso di Android Auto e'
   invece l'assistente di Android Auto stesso.
4. **Pannello del telefono spento (0.4.0)**: `PhonePanel.kt` + `setPhonePanel` nel servizio
   (`SurfaceControl.setDisplayPowerMode`, come scrcpy). Si spegne solo il pannello: Android
   resta sveglio e le app sull'auto continuano. Pulsante nell'app e opzione "spegni quando
   l'auto e' collegata"; si riaccende col tasto di accensione premuto due volte, scollegando
   l'auto o chiudendo il servizio.
5. **Preferiti e recenti (0.5.0)**: il launcher dell'auto ha tre sezioni, Preferiti, Recenti
   (ultime app aperte, una riga) e Tutte le app (`LauncherPrefs.kt`). Android Auto non passa la
   pressione prolungata: i preferiti si modificano con "★ Modifica preferiti" (tocco = aggiungi
   o togli, poi "Fine") oppure dall'app sul telefono, dove si svuotano anche i recenti.
   Il pulsante sta a sinistra perche' in alto a destra compare la barra di Android Auto.
6. **Comandi vocali (0.6.0)**: il microfono di OpenBoxAuto nella barra di Android Auto ascolta
   un comando (`car/VoiceCommands.kt`, riconoscimento vocale di sistema; per radio, strada, distributori e
   parcheggio vedi «0.33.0»):
   "apri YouTube", "Maps a destra", "apri Chrome a sinistra" (divide lo schermo se serve),
   "dividi", "schermo intero", "home", "indietro", "spegni/accendi lo schermo del telefono".
   Qualsiasi altra frase, o "assistente"/"Gemini", apre l'assistente AI scelto.
   Il microfono e' quello del telefono: Android Auto passa il microfono dell'auto solo al
   proprio assistente, che apre solo le app per Android Auto. Serve il permesso del microfono,
   chiesto all'apertura dell'app sul telefono.
   Prova senza voce (solo build di debug):
   `adb shell am start -n dev.openboxauto/.DebugVoiceActivity --es text "'apri la bussola a destra'"`.
   Provati cosi' il 21/12/2026: apri a destra (con divisione), indietro, schermo intero, home,
   frase libera all'assistente. Il riconoscimento della voce vera e' ancora da provare.
7. **Schermata a widget (0.7.0)**: in stile Ottocast P3 Pro, schede con ora e data, meteo,
   musica in riproduzione con i comandi, velocita' dal GPS, app preferite e batteria del
   telefono (`car/CarDashboardActivity.kt`). In auto si parte dai widget (si puo' scegliere la
   griglia delle app dall'app sul telefono); "App" e "Widget" in alto a sinistra passano
   dall'una all'altra, e Home riporta alla schermata iniziale scelta. Anche a voce: "widget",
   "app". Le colonne seguono la larghezza del riquadro: 3 a schermo intero, 2 a meta'.
   - Meteo: Open-Meteo, gratuito e senza chiave; si invia solo la posizione arrotondata a
     ~1 km, circa ogni 15 minuti (`Weather.kt`; quando, dalla 0.28.0, lo decide `WeatherKeeper.kt`).
   - Meteo e velocita' chiedono la posizione; la musica chiede l'accesso alle notifiche
     (`MediaListener.kt`), da attivare in Impostazioni con "Widget dell'auto" → "Attiva musica".
   - Quali schede mostrare: "Widget dell'auto" nell'app sul telefono (`WidgetPrefs.kt`).
   - Disposizione, sempre in "Widget dell'auto": «Scorrimento verticale» (di sempre) o «A
     pagine», sfogliate a sinistra/destra con i puntini sotto (`car/CardPager.kt`); righe e
     colonne visibili 1-4 o «Auto» (come prima). Nei riquadri stretti le colonne calano fino a
     restare larghe almeno 120 dp. A pagine, dall'ultima pagina uno scorrimento a sinistra apre
     la griglia delle app (prima lo faceva da ogni pagina); in modifica si sfoglia lo stesso.
     Esito della prova del 21/12/2026 sul Desktop Head Unit (800x400): predefinito identico a
     prima (3 colonne, scorrimento); 2 righe in scorrimento riempiono lo schermo; a pagine 2x3
     gli scorrimenti veri di Android Auto (rilascio 250 ms dopo, a dito fermo) cambiano pagina
     avanti e indietro, e dall'ultima si apre la griglia delle app. Schermo diviso 5:5: pagine
     2x2 in tutti e due i riquadri; 7:3 con 4 colonne scelte: 4 nel riquadro largo (738 dp), 2
     in quello stretto (312 dp, 3 pagine). In modifica: lo sfoglio parte anche da una scheda
     senza aprirne il menu, un tocco apre il menu, dall'ultima pagina la griglia non si apre.
     La prova ha fatto correggere le schede strette: cifre dell'orologio a palette che
     debordavano, icone dei Preferiti sovrapposte, «Auto» troncato nelle impostazioni.
     Con righe «Auto» a pagine la modifica toglie una riga (la barra in basso prende spazio).
     Per accendere la modifica senza toccare il DHU (build di debug):
     `adb shell am start -n dev.openboxauto/.DebugVoiceActivity --ez edit true`.
   Correzione: se il servizio Shizuku partiva dopo la superficie dell'auto, la pagina di prova
   teneva occupata la superficie e lo schermo restava fermo (EGL_BAD_ALLOC). Ora la pagina di
   prova la stacca prima di chiudersi e il compositore riprova l'aggancio per un secondo.
8. **Linguetta dei comandi (0.8.0)**: i pulsanti testuali di Android Auto (Home, Indietro,
   Dividi) coprivano la parte alta delle app. Ora sul bordo destro c'e' una linguetta
   (`car/NavRail.kt`), disegnata dal compositore sopra i riquadri come bitmap con trasparenza:
   toccandola si apre una barra verticale con Home, App/Widget, Indietro, Dividi/Intero e Voce.
   Si chiude toccando fuori, dopo un comando (Indietro la lascia aperta per premerlo piu'
   volte) o da sola dopo 12 secondi (erano 6: in auto pochi). In fondo "Fissa" la trasforma
   nel dock sempre in vista e nel dock "Nascondi" la riporta a scomparsa; sul telefono la
   stessa scelta e' "Menu di destra sull'auto" (a scomparsa, predefinito, o sempre in vista).
   Android Auto esige almeno un'azione nella sua barra
   ("Action strip must contain at least one action"), quindi resta solo il microfono,
   piccolo nell'angolo. Senza Shizuku (pagina di prova) resta anche Home.
   Correzione: i tocchi iniettati erano `TOOL_TYPE_UNKNOWN` e le schermate delle condizioni
   di ColorOS ("Accetta e continua" di Calcolatrice e Bussola) non rispondevano, mentre "Esci"
   si'. Ora sono come un dito vero (`TOOL_TYPE_FINGER`, pressione), come in scrcpy.
9. **Zoom delle app (0.9.0)**: sul telefono "Zoom delle app sull'auto" (100, 85, 75, 65%,
   `ZoomPrefs.kt`). I display dei riquadri restano alla risoluzione dello schermo ma con
   densita' minore, quindi le app vedono piu' spazio e disegnano piu' piccolo. Si applica
   subito, senza riaprire le app (`Compositor.setDpi`); la linguetta resta alla densita' vera.
   Provato: 75% = 120 dpi sull'emulatore, i widget si ridisegnano subito.
10. **Interfaccia in stile Ottocast P3 (0.10.0)**, quattro parti:
    - **Dock e rapporti dello schermo diviso**: sul telefono "Dock sempre visibile al posto
      della linguetta" (`DockPrefs.kt`, spento di default) mette sul bordo destro una colonna di
      56 dp sempre visibile con Home, App/Widget, Indietro, Dividi/Intero, rapporto, Voce, Modifica e
      Nascondi. Dalla 0.28.0 i pulsanti sono sempre questi, allo stesso posto: il rapporto a schermo intero e
      Modifica fuori dai widget sono spenti, non tolti. Il dock non copre le app: il compositore gli riserva la colonna
      (`Compositor.setReservedRight`) e il cambio si applica subito anche con l'auto collegata.
      Rapporti fissi 5:5, 7:3 e 3:7 (`Compositor.setRatio`) dal pulsante del dock o della
      linguetta e a voce ("meta'", "sette a tre", "tre a sette"); il trascinamento libero resta.
      Provato sull'emulatore: rapporti dal pulsante e a voce, dock acceso dal telefono, Intero.
    - **Widget di Android sull'auto**: la schermata a widget ospita anche i widget veri delle app
      installate (`car/CarWidgetHost.kt`, griglia `car/CardGrid.kt` con schede da 1-2 colonne e
      1-2 righe), scelti dal telefono con "Widget dell'auto" (`WidgetCenterActivity.kt`):
      caselle, frecce per l'ordine, "Aggiungi widget Android" (la prima volta Android chiede il
      consenso a creare widget), misura, "Rimuovi". I tocchi che aprono un'app: Android 11 non
      mette attivita' di altre app su un display virtuale della shell, quindi OpenBoxAuto invia
      il clic tramite Shizuku sul display dell'auto e, se Android lo blocca come avvio dallo
      sfondo, apre l'app del widget dalla sua schermata principale sullo stesso riquadro.
    - **Stato del telefono, sfondi e temi**: scheda "Stato" (`car/StatusCard.kt`: Wi-Fi e rete,
      Bluetooth, rete attiva, GPS, RAM e spazio, aggiornata ogni 3 s, solo permessi normali).
      "Sfondo e tema dell'auto" (`CarThemeActivity.kt`, `car/CarTheme.kt`): colore predefinito,
      sei sfumature scure, gli sfondi disegnati nel codice (dalla 0.22.0 venticinque, per
      categoria; `car/CarScenes.kt`: niente immagini da scaricare ne' licenze), oppure "Le tue
      foto": una raccolta di foto prese dalla galleria, da qualsiasi cartella (anche piu'
      insieme) o dallo sfondo del telefono (chiede il permesso sulla memoria), copiate
      nell'app e scurite; si tolgono tenendole premute. E colore dei titoli per scheda o
      accento unico. Nella griglia delle app
      le scritte hanno un'ombra, per leggerle anche sugli sfondi chiari.
    - **Scorrimento fra widget e app**: come il cassetto di Ottocast, sui widget uno
      scorrimento verso sinistra apre la griglia delle app, sulla griglia verso destra torna ai
      widget (`car/PaneSwipe.kt`). Nella build di debug `DebugThemeActivity --es bg s:<scena>`
      cambia lo sfondo da adb. Le scelte si vedono subito sull'auto (provato: "Notte blu" e "Ambra").
    - **Avvio automatico in auto** (`AutoStartPrefs.kt`, `AutoStartDialog.kt`): spento, app
      scelte (sinistra o intero e, facoltativa, destra: lo schermo si divide) oppure ultime app
      usate per riquadro. Parte una volta per sessione (`SurfaceRenderer.runAutoStart`), non
      quando Android Auto toglie e ridà la superficie; le app disinstallate si saltano.
      Provato sull'emulatore: con Contatti a sinistra e Calendar a destra lo schermo si divide
      e le due app si aprono appena collegata l'auto; "ultime app usate" le ricorda.
    - **Mostra video in movimento** (`DrivingPrefs.kt`, `car/MotionMonitor.kt`): interruttore
      sul telefono, acceso di serie. Spento, quando il GPS del telefono supera 10 km/h (ferma
      dopo 5 s sotto 4 km/h) i riquadri con un'app video (lista nota o categoria "video" del
      manifest) vengono coperti da un avviso e non ricevono tocchi; l'audio continua. L'app in
      primo piano di ogni display la dice il servizio (`topPackages`, da `am stack list`), ogni
      2 s solo mentre serve. Nella versione per il Play Store `DrivingPrefs.SWITCH_AVAILABLE =
      false`: l'interruttore sparisce e i video in movimento restano nascosti. Prova da adb:
      `DebugDriveActivity --ei kmh 50 --ez video false` (`--ei kmh -1` torna al GPS). Provato
      sull'emulatore con YouTube: coperto a 50 km/h, visibile da fermi o con l'interruttore acceso.
    - **App sul telefono rifatta** (`PhoneUi.kt`, tema `Theme.OpenBox`): scuro come l'auto,
      intestazione con lo stato dell'auto e di Shizuku, due riquadri grandi (dashboard del
      telefono, sfondo e tema) e la configurazione in schede per argomento (Schermo dell'auto,
      Dashboard del telefono, Voce, Telefono in auto, Diagnosi) con righe a icona, interruttori
      e scelte in finestra. Il registro eventi si apre a richiesta in Diagnosi.
    - **Dashboard del telefono** (`car/PhoneDashboardActivity`; fino al 22/12 aveva un'icona propria "OpenBox Dashboard", tolta perche' sembrava un doppione: si apre dalla casella «Dashboard» dell'app, dal collegamento «Dashboard» che compare tenendo premuta l'icona di OpenBoxAuto (trascinabile sulla Home, `res/xml/shortcuts.xml`), o dal collegamento sulla Home che si aggiunge tenendo premuta la casella): le
      stesse schede dell'auto e i widget Android, con un elenco proprio (`WidgetPrefs` con
      `phone = true`, chiavi `phone_widgets*`) scelto da "Widget del telefono". Sul telefono
      musica, preferiti e stato prendono tutta la larghezza; le app si aprono sul telefono.
      Provato sul Realme: dashboard, centro widget del telefono, configurazione.
    - **Categorie nella griglia delle app dell'auto** (`car/AppCategories.kt`): pastiglie in
      alto Tutte, Navigazione, Musica, Video, Comunicazione, Altro (solo quelle con app, col
      numero). Pacchetti noti, poi la categoria del manifest. "Tutte" resta la vista con
      Preferiti e Recenti. Tocco con alone sulle icone.
    - **"Da sistemare"** in cima alla configurazione: compare solo se manca qualcosa (Shizuku,
      posizione, microfono, accesso alla musica), con il pulsante che porta a sistemarlo.
      Prova in debug: `am start -n dev.openboxauto/.MainActivity --ez debug_todo true`.
    - **Scheda Agenda** (`Agenda.kt`): i prossimi 3 impegni del calendario del telefono nei
      7 giorni seguenti ("In corso", "15:30", "Domani 9:00", "tutto il giorno"), aggiornati
      ogni minuto. Sola lettura, permesso READ_CALENDAR chiesto da "Da sistemare" solo se la
      scheda e' attiva.
    - **Scheda Destinazioni** (`Destinations.kt`): Casa, Lavoro e un Preferito col nome a
      scelta; gli indirizzi si scrivono nella configurazione ("Destinazioni rapide"). Il
      tocco avvia la navigazione di Google Maps (`Navigators.mapsDirections`) nel riquadro
      dell'auto, o sul telefono dalla dashboard del telefono.
      Prove da adb (debug): `--es debug_dest "home=<indirizzo>"`, `--es debug_widgets "calendar,nav"`.
      Provato sull'emulatore: Maps parte in "Ricerca del percorso migliore" sul riquadro.
    - **Scheda Musica piu' ricca**: nome dell'app che suona, barra di avanzamento con i tempi
      (posizione stimata fra un aggiornamento e l'altro), sfondo tinto col colore medio della
      copertina; copertina o titolo aprono l'app. A riposo un'icona al posto del riquadro vuoto.
      Provato solo a riposo: sul Realme non c'e' musica (YouTube Music chiede l'accesso e il
      lettore Musica l'accettazione dell'informativa, lasciate all'utente).
    - Tocco sulla scheda Agenda: apre il calendario. Saluto della dashboard del telefono che
      si rimpicciolisce invece di troncarsi; le spiegazioni degli interruttori seguono lo stato
      (`PhoneUi.switchRow(subtitleOn = ...)`).
    - **Sfondo scuro di notte** (dalla 0.22.0 sostituito da «Giorno/notte»): la sessione
      di Android Auto scrive giorno/notte dell'auto (`CarContext.isDarkMode`, all'avvio e a
      ogni cambio) e cruscotto e griglia mettono un velo nero al 70% sopra sfondi colorati e
      immagini. La dashboard del telefono non cambia. Prova in debug:
      `am start -n dev.openboxauto/.DebugDriveActivity --ez night true` (poi `false`).
      Provato cosi' sull'emulatore; il cambio vero giorno/notte dell'auto e' da provare in auto.
    - La scheda Musica ignora le sessioni senza brano (l'app Google mostrava "—").
    - **Meteo con le prossime 4 ore** (ora, simbolo, temperatura; in azzurro se la pioggia e'
      probabile, dal 40%): stessa richiesta a Open-Meteo con `hourly`, nessun dato in piu'
      inviato. Tocco sulla scheda Meteo: app meteo del telefono; sulla scheda Ora: orologio
      (sveglie). Provato dalla dashboard del telefono (Meteo e Orologio di ColorOS).
    - **Indicatori ad arco**: Velocita' come contachilometri a 240° (0-160 km/h, verde, ambra
      da 60, corallo da 110) e batteria del telefono ad anello (verde, ambra sotto il 50%,
      corallo sotto il 20%; "in carica ⚡" sotto). Dal 22/12 sono lo stile predefinito delle
      due schede, che hanno altri stili (sotto).
    - **Stili della batteria** (`car/BatteryStyle.kt`, impostazioni → Schermo dell'auto →
      Batteria del telefono, oppure Configura sulla scheda Telefono): Anello, Liquido (bolla
      con le onde e le bollicine in carica), Pila orizzontale, Barra verticale, Tacche (10),
      Numero grande. Colore: azzurro attaccata alla corrente, poi verde, ambra sotto il 50%,
      corallo sotto il 20%. Sempre animata mentre si vede: in carica il movimento va verso il
      pieno (cometa sull'anello, strisce, bollicine, frecce in su, tacca che corre), in scarica
      scivola lento verso il vuoto; sotto il 20% il riempimento pulsa. Attaccata ma ferma
      (piena, carica adattiva, stato "non in carica") non si muove; in carica il fulmine giallo
      davanti alla percentuale.
    - **Stili del tachimetro** (`car/SpeedStyle.kt`, impostazioni → Tachimetro, oppure
      Configura sulla scheda Velocita' quando il permesso di posizione c'e'): Arco (come
      prima), Lancetta (quadrante con numeri, fasce verde/ambra/corallo e lancetta), Quadrante auto (fondo nero, ghiera
      cromata, tacche rosse oltre i 130 km/h, lancetta rossa e velocita' in cifre in una
      finestrella), Digitale
      (numero grande colorato con barra), LED (16 luci dal verde al rosso come un contagiri),
      Nastro (scala che scorre con la velocita' in una finestrella, come in aereo), Cartello
      (tondo bianco col bordo rosso, come un limite di velocita'), Sportivo (cifre inclinate e
      frecce che si accendono), Neon (cifre luminose con l'alone nel colore della velocita'),
      Retro' (quadrante crema, numeri neri e lancetta rossa). La
      velocita' nuova ci arriva in 600 ms (lancetta e nastro scorrono). In mph fondo scala 100
      e soglie convertite.
    - **Stili della scheda Meteo** (`car/WeatherStyle.kt`, impostazioni → Scheda Meteo, oppure
      Configura sulla scheda quando il permesso di posizione c'e'): Cielo (come prima),
      Grande (icona animata e temperatura grandi), Grafico (curva delle temperature di adesso
      e delle 4 ore dopo, area sfumata, icone animate sui punti, barrette azzurre della
      pioggia), Ore (adesso e le ore in colonne grandi, icona sopra la temperatura),
      Essenziale (senza cielo, sul fondo delle altre schede). Stessi dati di sempre
      (`Weather.cached()`), nessuna richiesta in piu'.
    - **Stili della scheda Musica** (`car/MediaStyle.kt`, impostazioni → Scheda Musica, oppure
      Configura sulla scheda quando l'accesso alle notifiche c'e'): Classico (come prima),
      Copertina (la copertina riempie la scheda con una sfumatura scura, titolo e comandi
      sopra), Vinile (disco con la copertina come etichetta, o l'icona dell'app, che gira a
      60°/s mentre suona e si ferma in pausa), Equalizzatore (titolo grande e 7 barre che
      saltano mentre suona, ferme e attenuate in pausa, nel colore della copertina; non e' lo
      spettro vero: servirebbe il microfono), Essenziale (titolo grande, niente copertina ne'
      barra, comandi grandi col Play in un tondo). Provati sul DHU in pausa e in riproduzione
      (Spotify non riparte da `cmd media_session`: si preme Play sulla scheda; sotto Android
      Auto il volume della musica del telefono non si cambia, si abbassa quello del PC).
    - **Stili della scheda Viaggio** (`car/TripStyle.kt`, impostazioni → Scheda Viaggio, oppure
      Configura sulla scheda quando la posizione e' concessa): Classico (come prima, `TripCard`),
      Riquadri (distanza, guida, media e massima in quattro riquadri; la massima nel colore del
      tachimetro), Contachilometri (rulli: i decimi girano col valore, le cifre a sinistra solo
      al passaggio 9→0, come quelli dell'auto), Anello (la parte del tempo passata a guidare,
      chilometri al centro e righe accanto), Barre (guida su totale, media e massima su 160 km/h).
      I numeri nuovi arrivano in 0,9 s. Per provarli con dei valori: `--ei kmh 130 --ez route true`
      (percorso finto), poi `--ei kmh -1 --ez route false`.
    - **Stili della scheda Agenda** (`car/AgendaStyle.kt`, impostazioni → Scheda Agenda, oppure
      Configura sulla scheda quando il calendario e' concesso): Elenco (come prima), Prossimo
      (il primo impegno in grande: foglietto col giorno, "tra 25 min" nelle prossime 24 ore,
      e mentre e' in corso un anello di quanto ne e' passato con un pallino che pulsa e "fino
      alle 14:20"; sotto il luogo o il successivo), Linea del tempo (pallini su una linea,
      quello in corso pulsa), Calendario (foglietto giorno/numero accanto a ogni impegno, il
      giorno di oggi nel colore della scheda), Riquadri (un riquadro per impegno, affiancati).
      L'animazione gira solo con un impegno in corso; i conti alla rovescia si ridisegnano a
      ogni minuto. Per provarli senza toccare il calendario vero (solo build di debug):
      `--ez agenda_demo true --es agenda_style next` mette tre impegni finti (uno in corso, uno
      fra poco con luogo, uno domani tutto il giorno); `--ez agenda_demo false` li toglie.
    - **Stili della scheda Parcheggio** (`car/ParkingStyle.kt`, impostazioni → Scheda Parcheggio,
      oppure Configura sulla scheda: col posto salvato chiede se cambiare lo stile o cancellare il
      parcheggio): Classico (come prima), Bussola (freccia verso l'auto col nord in alto: e' la
      direzione sulla mappa, non quella del telefono; la freccia gira dalla parte piu' corta;
      sul posto una P), Radar (fascio che fa un giro ogni 3 s, l'auto e' un punto che si accende
      al passaggio, distanza in scala logaritmica da 10 m a 5 km), Cartello (la P blu dei
      cartelli stradali), A piedi (minuti a 5 km/h e un puntino che cammina verso la P). Senza
      posto salvato tutti mostrano il messaggio del classico. Per vedere frecce e distanze si
      sposta per prova il posto: `--es park_lat … --es park_lng …` (annotare prima i valori veri,
      da `shared_prefs/openbox.xml`, e rimetterli allo stesso modo).
    - **Stili della scheda Stato** (`car/StatusStyle.kt`, impostazioni → Scheda Stato, oppure
      Configura sulla scheda, che prima non aveva impostazioni): Elenco (come prima,
      `StatusCard`), Riquadri (un riquadro per voce, tinto dallo stato), Pulsanti (tondi come le
      impostazioni rapide, pieni se accesi, col nome sotto), Indicatori (anelli di RAM e spazio
      occupati, ambra oltre il 75% e corallo oltre il 90%, tacche del segnale, pallini per
      Wi-Fi, Bluetooth e GPS), Spie (Wi-Fi, Bluetooth, rete e GPS accese come le spie del
      cruscotto, con l'alone; spente in grigio; sotto rete e memoria libera). Le letture sono le
      stesse dell'elenco, ogni 3 s; anelli e tacche arrivano ai valori nuovi animati.
    - **Stili della scheda Preferiti** (`car/FavoritesStyle.kt`, impostazioni → Stile della scheda
      Preferiti, oppure Configura sulla scheda → terza voce): decidono com'e' fatta ogni app,
      mentre quante ne stanno e dove le decide la misura (1x/2x/3x, barre). Classico (icona e
      nome), Solo icone (piu' grandi, senza nome), Bolle (icona in un tondo del suo colore),
      Riquadri (riquadro sfumato nel colore dell'icona), Dock (mensola col riflesso e un
      puntino sotto le app recenti). Il colore di ogni app e' la media dei pixel saturi della
      sua icona. Al tocco l'app si schiaccia e rimbalza. Si adattano alle celle e alle barre:
      dove l'altezza non basta il nome si toglie.
    - **Stili della scheda Destinazioni** (`car/DestinationsStyle.kt`, impostazioni → Destinazioni
      rapide → Stile, oppure Configura sulla scheda → ultima voce): Pulsanti (quelli di sempre),
      Elenco (icona, nome e indirizzo su una riga), Tondi (grandi pulsanti rotondi), Cartelli
      (cartelli stradali verdi con la freccia che accenna ad avanzare) e In evidenza (la prima
      destinazione grande con l'indirizzo, le altre piccole accanto o sotto). Al tocco la
      destinazione si schiaccia e la navigazione parte come prima.
    - **Stili della scheda Navigazione** (`car/NavStyle.kt`, impostazioni → Destinazioni rapide →
      Stile della scheda Navigazione, oppure Configura sulla scheda): Classico (freccia animata),
      Insegna (fascia piena con la freccia bianca e la distanza grande, l'arrivo in una striscia
      sotto), Avvicinamento (la freccia in un anello che si riempie man mano che la svolta si
      avvicina), Strada (strada in prospettiva con la mezzeria che scorre e la freccia in fondo)
      e Display (distanza grande e luminosa e una barra a tacche). L'avvicinamento si misura
      dalla distanza piu' lunga vista per la stessa via; sotto i 300 m l'anello e la distanza
      pulsano. Prova senza guidare: `DebugNavActivity --es distance "'900 m'"`, poi `'250 m'`.
    - **Stili della scheda OBD** (`car/ObdCardStyle.kt`, impostazioni OBD → Stile della scheda
      OBD, oppure Configura sulla scheda sull'auto): Classico (numeri grandi), Quadranti (un
      quadrante ad arco per valore), Barre (una riga per valore con la barra), Digitale
      (pannelli a cristalli liquidi con le «88» spente dietro) e Spie (riquadri del colore
      dello stato: azzurro motore freddo, ambra attenzione, rosso allarme, come batteria sotto
      12,4 V, carburante sotto il 20%, liquido oltre 98 °C). I numeri scorrono verso la lettura
      nuova. Diversi dagli stili del cruscotto OBD a tutto schermo. Prova col simulatore:
      `DebugObdActivity --es source sim`.
    - Prova in debug senza aprire le impostazioni (non copre l'app aperta sul telefono):
      `am start -n dev.openboxauto/.DebugDriveActivity --es battery_style liquid --es speed_style led --es weather_style chart --es media_style vinyl --es trip_style odometer --es agenda_style timeline --es parking_style radar --es status_style gauges --es favorites_style bubbles --es destinations_style signs --es nav_style ring --es obd_card_style gauges --ei kmh 72`;
      livello e carica finti con `dumpsys battery set level 15`, `dumpsys battery unplug`,
      `dumpsys battery set ac 1` + `set status 2`, alla fine `dumpsys battery reset`.
      Provati tutti sul Pixel 7 col DHU (22/12), in carica e in scarica.
    - **Stili dell'orologio** (`car/ClockFace.kt`, configurazione → Schermo dell'auto →
      Orologio): Digitale, Digitale con secondi, Analogico classico (con 12/3/6/9 soli nei
      quadranti piccoli), Analogico essenziale, A palette; dal 22/12 anche Anelli (ore,
      minuti e secondi riempiono tre anelli, secondi fluidi; ora e data accanto), Impilato
      (ore colorate sopra i minuti), Display LED (cifre rosse a 7 segmenti come una sveglia,
      segmenti spenti appena visibili, due punti che lampeggiano) e Neon (cifre con l'alone
      nel colore della scheda, due punti che lampeggiano). Vale per auto e dashboard del
      telefono; le cifre si rimpiccioliscono nelle schede strette. Prova in debug:
      `am start -n dev.openboxauto/.MainActivity --es debug_clock analog`, oppure senza
      aprire le impostazioni `am start -n dev.openboxauto/.DebugDriveActivity --es clock_style neon`.
      Provati tutti sulla dashboard del telefono.
    - **Ultimi ritocchi (0.12.0)**: scheda Stato con icone (Wi-Fi, Bluetooth, rete, GPS,
      memoria) tinte secondo lo stato; scheda Preferiti sempre piena (preferiti, poi recenti
      in grigio, poi "＋ Scegli": sull'auto apre la griglia gia' in modifica, extra
      `edit_favorites`; sul telefono la scelta dei preferiti, extra `choose_favorites`);
      griglia delle app con le sezioni in riquadri scuri e titoli colorati come le schede.
      Provato sull'emulatore: cruscotto, "＋" che apre la modifica, griglia; analogico e
      a palette anche nelle misure dell'auto.
    - **Configurare le schede (0.13.0)** (`CardSettings.kt`). Sul telefono si tiene premuta
      una scheda della dashboard; sull'auto si tocca «✎ Modifica» in alto, perche' Android
      Auto passa solo tocchi gia' finiti e niente pressione prolungata. In modifica le schede
      hanno un bordo tratteggiato e non aprono le app; un tocco apre il menu.
      - Il menu offre: Configura (se c'e'), Togli da questa dashboard e, sul telefono,
        Scegli e ordina le schede.
      - Cosa configura ogni scheda: widget Android → la loro schermata di configurazione
        (se il widget ne ha una); Ora → stile; Telefono → stile della batteria; Velocita' e
        Meteo → stile della scheda (prima il permesso di posizione, se manca); Destinazioni →
        indirizzi; Preferiti → scelta delle app; Musica e Agenda → accesso o permesso, solo se manca.
      - Le stesse impostazioni sono anche sotto ⚙ nell'elenco Widget del telefono, per auto
        e telefono.
      Provato sull'emulatore (Modifica → Ora → stile) e sul telefono (pressione prolungata,
      elenco con ⚙).
    - **Pagina d'attesa** (`car/CarStartView.kt`): finche' il servizio Shizuku non e' pronto
      l'auto mostra lo sfondo scelto, il nome, lo stato e cosa fare. Sostituisce la vecchia
      pagina di prova con i sei quadrati colorati, che si vedeva a ogni avvio.
    - Agenda: gli impegni di tutto il giorno mostrano solo il giorno ("Ven", "Domani"), non
      piu' "· tutto il giorno" troncato.
    - **0.14.0**:
      - Pastiglie «App» e «Modifica» in una barra in basso sul cruscotto dell'auto. Dopo ogni
        tocco Android Auto mostra per qualche secondo il suo pulsante del microfono in alto a
        destra. Finche' e' visibile, la fascia alta (88 px su 400 nel DHU, «Area visibile» nel
        log) non riceve tocchi, e le pastiglie in alto sembravano non rispondere.
      - In modifica le schede configurabili hanno un bollino azzurro con l'ingranaggio.
      - Il menu della scheda ha «◀ Sposta prima» e «Sposta dopo ▶»: sull'auto non si
        trascina, quindi si sposta di un posto alla volta (le schede nascoste non contano).
      - Dialoghi nello stile dell'app su auto e telefono (`Theme.OpenBox.Dialog`, pannello
        scuro arrotondato). Le schermate dell'auto usano `Theme.OpenBox.Car`.
      Provato sull'emulatore: Modifica subito dopo un tocco, Meteo spostato e rimesso a posto.
      Sul telefono: menu nel nuovo stile.
    - **0.14.1**: nella barra di Android Auto c'e' «App» (griglia delle app nel riquadro
      attivo) al posto del microfono. Android Auto esige almeno un pulsante in quella barra e
      non lo si puo' nascondere. Il microfono resta nella linguetta ("Voce").
      Provato sull'emulatore: tocco su una scheda, compare «App», si apre la griglia.
    - **0.15.0**:
      - Il pulsante della barra di Android Auto e la voce "altra" della linguetta seguono
        cosa mostra il riquadro attivo: «App» sopra i widget, «Widget» sopra la griglia; sopra
        un'altra app, la schermata che non e' la Home scelta.
      - Cruscotto e griglia scrivono cosa mostrano in `car/CarPaneState.kt` (onResume/onPause).
      - «Modifica» sta nella linguetta, dopo «Voce», solo quando il riquadro mostra i widget;
        diventa «Fine» quando e' accesa.
      - Il cruscotto dell'auto non ha piu' la barra in basso: compare solo in modifica, con
        «Fine» e la spiegazione.
      - Le righe di schede si allungano fino in fondo allo schermo (`CardGrid.availableHeight`,
        mai sotto i 150 dp). Sul telefono si scorre come prima.
      Provato sull'emulatore: App/Widget sopra griglia e widget, Modifica dalla linguetta,
      «Fine», righe a tutta altezza con e senza barra.
    - **0.15.1**:
      - Griglia delle app senza barre in alto: categorie e «★ Preferiti» in una barra in
        basso, sempre toccabile. «Widget» tolto: c'e' gia' nella barra di Android Auto e nella
        linguetta.
      - Dialoghi dell'auto piu' grandi (`Theme.OpenBox.Dialog.Car`): voci alte 60 dp, testo
        19sp, pulsanti 56 dp.
      Provato sull'emulatore: filtro Musica subito dopo un altro tocco.
    - **0.16.0**:
      - **Meteo a tutto schermo** (`car/CarWeatherActivity.kt`). Sull'auto il tocco sulla
        scheda Meteo apre una schermata meteo nostra, in orizzontale: il Meteo di ColorOS e'
        solo verticale.
        - Mostra temperatura e condizione grandi, i prossimi giorni, pioggia, vento, umidita',
          alba e tramonto, qualita' dell'aria e le prossime ore, con il grafico della
          temperatura e le barre della pioggia.
        - Lo sfondo segue il tempo e il giorno/notte. Un tocco aggiorna; Indietro o uno
          scorrimento tornano ai widget.
        - Dati di Open-Meteo, dietro l'interfaccia `WeatherSource` (gratuito, senza chiave;
          si invia solo la posizione arrotondata a ~1 km). La Weather API di Google vuole
          una chiave con fatturazione: per usarla basta un'altra `WeatherSource`.
        - Prova in debug: `am start -n dev.openboxauto/.DebugWeatherActivity`.
        - Sul telefono la scheda apre l'app meteo di sistema.
        - Provato sull'emulatore: tocco sulla scheda, schermata completa senza scorrere.
        - Animazioni: appena si entra il cielo si muove per circa 6 secondi (pioggia, neve,
          nuvole, raggi, stelle, lampi, nebbia) e poi si ferma; riparte a ogni aggiornamento
          o cambio di tempo (`SkyView`). Le icone del tempo sono disegnate nel codice e
          animate (`WeatherIconView`, `WeatherIconPainter`, tempo da `IconClock` a 30
          fotogrammi al secondo, solo a finestra visibile): nella scheda del cruscotto,
          nell'icona grande, nei prossimi giorni e nelle ore del grafico. La nebbia e' il
          simbolo ≡, perche' l'emoji di ColorOS e' un riquadro grigio.
          Prova in debug: `DebugWeatherActivity --ei code <WMO> [--ez night true]`.
      - **Cruscotto a schede**:
        - Sul telefono tieni premuta una scheda. Se la trascini la sposti: lasciata sopra
          un'altra ne prende il posto. Se la rilasci senza muoverla si apre il menu.
        - Sull'auto, in Modifica, «＋ Aggiungi» nella barra in basso rimette una scheda tolta,
          che torna in fondo.
        - Provati «＋ Aggiungi» sul Desktop Head Unit (la scheda rimessa compare in fondo, che
          si raggiunge scorrendo anche in modifica) e il trascinamento sul telefono, anche con
          un widget Android vero.
      - **Scheda Navigazione** (`NavInfo.kt`, id `navinfo`; `nav` sono le Destinazioni).
        Mostra la prossima manovra di Google Maps mentre si naviga: freccia, distanza, via e
        arrivo previsto.
        - I dati vengono dalla notifica di navigazione di Maps, letta da `MediaListener`:
          serve l'accesso alle notifiche, lo stesso della scheda Musica. Maps mette la
          distanza nel titolo («210 m»), la via nel testo e «3 min · 1,3 km · Arrivo 16:50»
          nel sottotesto; la freccia e' la large icon, colorata di bianco.
        - Senza navigazione: «Nessuna navigazione» e il suggerimento di partire da una delle
          Destinazioni rapide. Un tocco apre Maps nel riquadro (sull'auto) o sul telefono.
        - Provato il 21/12 sul telefono e sul Desktop Head Unit: navigazione verso Casa da
          Destinazioni, Maps in orizzontale nel riquadro, scheda aggiornata a ogni manovra,
          tocco che riapre Maps, scheda vuota dopo la chiusura.
    - **0.17.0 - multilingue**: inglese (predefinito), italiano, francese, tedesco e spagnolo.
      - L'app usa la lingua del sistema; se non e' fra le cinque, l'inglese. Su Android 13+ si
        sceglie anche solo per l'app (`res/xml/locales_config.xml`).
      - Testi in `res/values*/strings_{setup,dash,info,car,nav}.xml`, uno per parte dell'app;
        nel codice `getString(...)` o, fuori dalle Activity, `tr(...)`/`trn(...)` (`Text.kt`).
        I messaggi del registro restano in italiano.
      - Date, giorni e numeri nella lingua del sistema; orologio e ore seguono 12/24 h.
      - Comandi vocali: riconoscimento nella lingua del sistema, parole chiave delle cinque
        lingue insieme ("apri/open/ouvre/öffne/abre YouTube", "dividi/split/diviser/teilen/
        dividir"...).
      - Linguetta, avvisi sull'auto ed etichette del meteo seguono subito un cambio di lingua.
      - Provato sul telefono e sul DHU in italiano, inglese, tedesco, francese e spagnolo
        (configurazione, cruscotto, linguetta, griglia, meteo). Comandi vocali non provati a voce.
      - Per provare un'altra lingua senza toccare le Impostazioni: un piccolo programma
        `app_process` con `updatePersistentConfiguration` (permessi della shell adb).
    - **0.18.0**:
      - **Waze, oltre a Google Maps** (`Navigators.kt`). Nella sezione Destinazioni del
        telefono la riga «Navigatore» sceglie Maps o Waze (di base il primo installato); le
        Destinazioni partono nel navigatore scelto (indirizzo web di Maps o `waze://`).
        - Waze non mette la manovra nella sua notifica, nemmeno mentre naviga: con Waze
          aperto la scheda Navigazione dice «Waze aperto» e «Tocca per aprirlo. Waze non
          condivide le svolte»; il tocco apre Waze nel riquadro. Se una versione di Waze
          scrivesse la distanza nella notifica, la scheda la leggerebbe.
        - Senza navigazione il suggerimento e' «Avvia la navigazione da Destinazioni».
        - Nella scheda stretta (schermo diviso, sotto i 230 dp) la freccia passa da 64 a 40 dp
          e il testo resta intero.
        - Provato con una navigazione vera in Waze, sul telefono e sul DHU.
      - **Freccia della manovra animata** (`NavArrowView`): durante la navigazione la freccia
        "respira" con un'onda circolare dietro; sotto i 300 m il ritmo raddoppia. Prova in
        debug: `DebugNavActivity` finge una manovra.
      - **Schede ingrandite nelle celle grandi** (`CardGrid`): con poche righe o colonne
        (2x2, una riga) la scheda si impagina alla sua misura naturale e si ingrandisce tutta
        in proporzione, testi e icone compresi; nelle celle piccole resta com'era. I widget
        Android si adattano da soli e restano esclusi. Nelle schede piu' alte del contenuto
        (Meteo, Stato, Agenda) il contenuto si centra sotto il titolo (`CardBox`). Solo
        sull'auto. Provato sul DHU: 2x2, una riga, schermo diviso, tocchi in modifica.
      - **Risoluzione dei riquadri** (`RenderScale`, impostazioni → sotto «Zoom delle app»):
        le app di ColorOS (Calcolatrice, Meteo) non usano la densita' del display ma quella del
        telefono (480 dpi) e sui riquadri a 120 dpi uscivano 3 volte piu' grandi. Con
        «Tripla», di base, il display di un riquadro e' 3 volte piu' grande in pixel e in
        densita' (800x400 a 120 dpi → 2400x1200 a 360 dpi): le app vedono gli stessi dp e
        s'impaginano come prima, ma disegnano con il triplo dei pixel, e il compositore
        riduce l'immagine allo schermo dell'auto; i tocchi si moltiplicano per lo stesso
        fattore. «Doppia» e «Normale» (piu' leggera, il comportamento di prima) valgono
        subito, senza ricollegare l'auto (`Compositor.setScale`). Costo misurato col
        cruscotto aperto: SurfaceFlinger ~62% contro ~52%. Provato sul telefono e sul DHU,
        tocchi compresi.
    - **0.19.0** (22/12/2026; il servizio parte dall'app con il Debug wireless, senza Shizuku):
      - **Pubblicazione su GitHub** (vedi «Pubblicare» piu' sotto): GitHub Actions compila
        l'APK di debug a ogni push su main (`.github/workflows/build.yml`, artefatto
        scaricabile dall'esecuzione) e, a ogni tag `v*`, una release firmata con la chiave dei
        secret del repository (`release.yml`). Senza secret la release si ferma con un errore
        chiaro e non firma mai con la chiave di debug; anche in locale `assembleRelease` senza
        variabili d'ambiente da' solo `app-release-unsigned.apk`.
      - **Cerca aggiornamenti** (`UpdateCheck.kt`, telefono → Diagnosi), **spento di base**:
        acceso, una volta al giorno all'apertura dell'app chiede a GitHub l'ultima release
        (`releases/latest`) e, se e' piu' nuova, propone di aprirne la pagina nel browser (non
        scarica e non installa nulla da solo). Funziona dal 22/12/2026, quando il repository e'
        diventato pubblico con le sue release (il 23/12 l'API risponde 200 senza accesso). Se
        GitHub non si raggiunge la riga dice che il controllo non e' riuscito (dalla 0.23.0; prima
        diceva «Nessuna release disponibile per ora su GitHub»).
        Provato sul telefono il 21/12, col repository ancora privato: acceso → GitHub 404 → «Nessuna release disponibile per
        ora su GitHub»; rispento.
      - **Cielo animato dietro la scheda Meteo** (`SkyView.kt`): la scheda del cruscotto ha
        come sfondo lo stesso cielo della schermata Meteo a tutto schermo (pioggia, neve,
        nuvole, raggi, stelle, lampi, nebbia), secondo il tempo e il giorno/notte dei dati, con
        il velo notturno dell'auto. Un solo disegno (`SkyPainter`) per la schermata (`SkyView`)
        e per la scheda (`SkyDrawable`): nella scheda meno particelle, velo scuro uniforme e
        piu' scuro in basso dove stanno le ore, sole e fulmine piu' tenui e nell'angolo, ombra
        sui testi; senza dati resta il fondo scuro delle altre schede.
        - Si muove circa 6 secondi all'apparire del cruscotto e quando cambiano il tempo o il
          giorno/notte, poi resta fermo: un fondo sempre in movimento distrae chi guida e ogni
          fotogramma cambiato va ricodificato nel video verso l'auto (le icone piccole restano
          animate come prima). 30 fotogrammi al secondo e solo a finestra visibile; il
          movimento si calcola dall'istante d'inizio, cosi' una scheda ricostruita a meta'
          prosegue senza salti.
        - Il disegno segue la misura della scheda: stretta, larga, ingrandita nelle celle
          grandi (`CardGrid`) e sul telefono.
        - Provato sul DHU (pioggia, sereno, temporale, nebbia, notte, con
          `DebugWeatherActivity --ei code <WMO>`) e sul telefono (scheda stretta a due
          colonne). Non provati a vista: schermo diviso dell'auto, celle 2x2 e velo notturno
          acceso (stesso velo della schermata Meteo).
        - Debug: `adb shell am start -n dev.openboxauto/.DebugSnapActivity [--ei frames <n>
          --ei every <ms>]` salva in PNG il cruscotto di ogni riquadro in
          `/sdcard/Android/data/dev.openboxauto/files/snap/`: screencap non cattura i display
          virtuali dell'auto.
      - **Dove ho parcheggiato** (`Parking.kt`, scheda `parking`). Quando l'auto si scollega
        si salvano la posizione del telefono, l'ora e l'indirizzo (Geocoder, lingua del sistema).
        - Durante la sessione di Android Auto si seguono GPS e rete: i riquadri sull'auto sono
          attivita' visibili, quindi l'app e' in primo piano e gli aggiornamenti arrivano. Allo
          scollegamento si usa l'ultimo fix; se ha piu' di 2 minuti o e' oltre ±50 m se ne cerca
          uno fresco per 8 s (Android lascia la posizione per qualche secondo dopo l'uscita dal
          primo piano). Oltre i 15 minuti, senza fix fresco, non si salva nulla.
        - Due agganci: fine della sessione (`OpenBoxSession`) e `CarConnection` non piu'
          proiettata (`OpenBoxApp`, anche se OpenBoxAuto non era aperta in auto); il secondo
          entro un minuto dal primo si ignora.
        - Scheda «Parcheggio»: distanza da qui in grande, indirizzo, «12 min fa · 18:30». Il
          tocco apre Google Maps a piedi verso l'auto (`Navigators.mapsDirections`, o
          `geo:` senza Maps): sul telefono sul telefono, sull'auto nel riquadro. Di base e'
          nella dashboard del telefono e non in quella dell'auto (in auto la distanza e' zero).
          Configura = «Cancella il parcheggio» (o il permesso di posizione, se manca).
        - Notifica discreta «Posizione dell'auto salvata» con l'indirizzo; il tocco apre la
          strada a piedi. Da Android 13 serve il permesso delle notifiche, che non chiediamo;
          ColorOS spegne di serie le notifiche delle app installate da adb (sul Realme vanno
          accese da Impostazioni → Notifiche), altrimenti il registro dice «notifiche dell'app spente».
        - Provato il 21/12 sul telefono e sul DHU: salvataggio alla chiusura della sessione (fix di
          rete di 10 s, ±15 m) con l'indirizzo; scollegamento senza sessione visto da `CarConnection`
          ma senza posizione (app in background: Android non la da'); scheda sulla dashboard del
          telefono («Sei qui», indirizzo, «Adesso · 21:21»); tocco che apre Maps a piedi sul
          telefono e nel riquadro dell'auto. La notifica non si e' vista: notifiche dell'app spente.
        - Notifica riprovata il 22/12 con le notifiche dell'app accese: compare tra le «Notifiche
          silenziose» con l'icona P, «Posizione dell'auto salvata», l'indirizzo e «Tocca per
          tornarci a piedi»; il tocco apre Maps a piedi verso l'auto e la notifica sparisce.
        - Scheda sul cruscotto del DHU provata il 22/12: in fondo, sotto Destinazioni, con «Sei
          qui», l'indirizzo e «3 min fa · 01:39» (parcheggio salvato da solo alla chiusura di una
          sessione precedente); il tocco apre Maps a piedi nel riquadro dell'auto.
        - Privacy: posizione e indirizzo restano nelle preferenze dell'app; il registro non
          scrive le coordinate.
        - Prova senza scollegare (debug): `am start -n dev.openboxauto/.DebugDriveActivity --ez park true`.
      - **Avviso «Shizuku è fermo»** (`ShizukuWatch.kt`, `ShizukuGuideActivity.kt`; superato il
        22/12 da «Avvio del servizio senza Shizuku», qui sotto: i file ora sono `ServiceWatch.kt` e
        `ServiceGuideActivity.kt`). Senza root
        Shizuku si ferma a ogni riavvio del telefono e prima ce ne si accorgeva solo in auto.
        - Controlli: dopo l'accensione (`ShizukuBootReceiver` su BOOT_COMPLETED/
          LOCKED_BOOT_COMPLETED → `ShizukuCheckJob` di JobScheduler ~45 s dopo, per lasciar
          partire uno Shizuku avviato da root o dall'avvio automatico); all'apertura della
          sessione di Android Auto; al collegamento dell'auto (`CarConnection`), se il processo
          e' vivo (lo tiene vivo l'accesso alle notifiche della scheda Musica). Si decide dopo 6 s,
          il tempo che arrivi il binder di Shizuku.
        - Se Shizuku non risponde: notifica «Shizuku è fermo: OpenBoxAuto in auto non funziona»
          con «Apri Shizuku» e «Guida»; sparisce da sola appena Shizuku risponde.
        - La guida (anche da «Da sistemare» e da Diagnosi → Shizuku quando e' fermo): stato
          aggiornato ogni secondo, cosa preparare (Wi-Fi, opzioni sviluppatore), passi col debug
          wireless e pulsanti per Shizuku, opzioni sviluppatore e Wi-Fi; comando adb dal PC
          letto dall'APK installato (da Shizuku 13.6: `adb shell <nativeLibraryDir>/libshizuku.so`)
          con «Copia».
        - Riavvio automatico senza root, verificato il 21/12/2026: Shizuku ufficiale 13.6.0
          (quello sul Realme) si avvia da solo all'accensione solo **da Android 13**, su una rete
          Wi-Fi fidata; la guida lo spiega solo li'. Su Android 11 e 12 no: Android spegne il debug
          wireless a ogni riavvio. Il fork di thedjchi promette l'avvio all'accensione anche da
          Android 11, ma le sue note dicono che su 11 e 12 il debug wireless sulla rete va
          riconsentito a ogni riavvio: non e' automatico e non l'abbiamo provato.
        - Su ColorOS il sistema sveglia le app all'accensione solo con «Avvio automatico»
          consentito (Impostazioni → App): senza, resta il controllo all'apertura in auto.
        - Sul Realme le notifiche di OpenBoxAuto erano spente (`importance=NONE`, ColorOS con le
          app installate da adb): senza, l'avviso non si vede. «Da sistemare» mostra «Consenti
          le notifiche», che apre la pagina delle notifiche dell'app (su Android 13+ chiede il
          permesso). ColorOS tiene spenti anche i banner: la notifica resta nella tendina.
        - Pagina d'attesa: il riquadro centrale si stringeva alla larghezza dell'icona (96 dp)
          perche' i testi avevano la larghezza predefinita del LinearLayout verticale
          (MATCH_PARENT): «OpenBo» e il suggerimento una parola per riga. Ora WRAP_CONTENT.
        - Pagina d'attesa dell'auto: «Shizuku non è attivo», perche' succede (riavvio) e cosa
          fare, con il rimando alla notifica sul telefono.
        - Prove senza fermare Shizuku (build di debug): `am start -n dev.openboxauto/.DebugShizukuActivity
          --ez down true --es check now` (notifica), `--es check boot --ei delay 5`, `--ez guide true`,
          `--ez startview true` (pagina d'attesa sul telefono); `--ez down false --es check now` la toglie.
          BOOT_COMPLETED non si puo' mandare dalla shell adb (broadcast protetto): per questo
          `--es check boot` programma lo stesso lavoro dell'accensione.
        - Provato il 21/12 sul Realme in italiano, inglese, francese, tedesco e spagnolo:
          notifica (dalla prova, dal lavoro «dopo l'accensione» e alla riapertura della sessione
          di Android Auto dopo un'installazione), tocco che apre la guida, «Apri Shizuku», comando
          adb col percorso vero, stato «Tutto pronto» e notifica tolta quando Shizuku torna,
          pagina d'attesa. Il vero riavvio del telefono non e' stato provato (Shizuku serve alle
          altre prove).
      - **Scheda Viaggio** (`Trip.kt`, `car/TripCard.kt`, id `trip`): dal collegamento
        dell'auto, chilometri, tempo di guida (solo in movimento, con l'isteresi di
        `MotionMonitor`) e totale, velocita' media in movimento e massima.
        - Nessun GPS in piu': lo alimenta `MotionMonitor`, che ascolta gia' il GPS per tutta la
          sessione. Chilometri = somma delle distanze fra posizioni buone: scartate quelle con
          precisione oltre 25 m e i salti (oltre ~250 km/h fra due posizioni; tre di fila
          concordi spostano il punto di partenza), da fermi il tremolio non conta, passi minimi
          di 8 m. La massima vale solo se confermata da due posizioni vicine.
        - Riparte a ogni sessione dell'auto; si salva ogni minuto e alla fine (`trip_last`),
          quindi dopo lo scollegamento la scheda dice «Ultimo viaggio» con gli orari.
        - Larga (da 300 dp) chilometri a sinistra e righe a destra; stretta in colonna, e le
          righe che non stanno nelle celle basse si tralasciano. Miglia e mph con la regione
          US, GB, LR, MM (`Trip.miles()`); con la stessa regola anche la scheda Velocita'
          passa a mph, con l'arco fino a 100 mph invece di 160 km/h (colori alle stesse soglie).
          In prova `DebugDriveActivity --ez miles true|false` le forza senza cambiare regione, e
          la velocita' finta (`--ei kmh N`) arriva anche al tachimetro.
        - **Velocita' dall'OBD** quando c'e': con un adattatore scelto `MotionMonitor` tiene
          l'OBD collegato per tutta la sessione dell'auto (`Obd.acquire("movimento", pids =
          SPEED)`, anche con la scheda OBD spenta) e la velocita' dell'auto (`Obd.speedKmh()`,
          valida se letta negli ultimi 3 s) prende il posto di quella del GPS: tachimetro,
          fermo/in movimento e Viaggio. Nel Viaggio i chilometri diventano velocita' per tempo
          (media fra due letture, pause oltre 3 s non stimate) e la massima e' letta
          direttamente; intanto il GPS sposta solo il punto di partenza, cosi' se l'OBD tace si
          riprende col GPS senza contare due volte. Nel registro «Viaggio finito: X km (Y
          dall'OBD)». Prova: `DebugObdActivity --es source sim` (giro finto 0-110-0 in 90 s).
        - Prova in debug: `DebugDriveActivity --ei kmh 60 --ez route true` finge un percorso
          (una posizione al secondo in curva larga, ogni 20 una imprecisa, ogni 30 un salto di
          3 km: nel registro «Viaggio finito: … posizioni scartate N»); `--ei kmh -1 --ez route
          false` torna al GPS.
      - **Manovra sul quadro strumenti** (`car/ClusterNav.kt`). OpenBoxAuto e' un'app di
        navigazione per Android Auto: con `NavigationManager` dice all'auto che sta navigando e
        le manda la prossima manovra di Maps letta dalla notifica (`NavInfo`), perche' l'auto la
        mostri nel quadro strumenti o nell'head-up display. Maps in un riquadro non lo fa: per
        Android Auto non e' Maps a navigare ma un'app del telefono su un display nostro.
        - `navigationStarted()` alla prima manovra, `updateTrip()` a ogni cambio (non a ogni
          notifica uguale), `navigationEnded()` quando la navigazione di Maps finisce, a
          sessione chiusa o con l'interruttore spento. Il viaggio: distanza nell'unita' di Maps,
          via, freccia di Maps in bianco come icona, tempo e arrivo dal sottotesto («1 h 59 min
          · 174 km · Arrivo 00:01»). Tipo di svolta dal testo («Svolta a destra», «Rimani su»,
          rotatoria, inversione, nelle 5 lingue) o dal lato verso cui punta la freccia; se non
          si capisce, `TYPE_UNKNOWN` (meglio nessuna svolta che una sbagliata). Nel registro una
          riga per manovra con il tipo scelto.
        - Se l'auto ci ferma (`onStopNavigation`: per esempio parte la navigazione di un'altra
          app per Android Auto) non si riprende fino alla prossima navigazione.
        - Interruttore «Manovra sul quadro strumenti» nelle Destinazioni del telefono, acceso di
          base; vale subito anche con l'auto collegata.
        - Disturba? Provato il 21/12 sul DHU con una navigazione vera di Maps nel riquadro
          (verso Firenze, 174 km): Maps del telefono non prende il «navigation focus» di Android
          Auto, quindi la nostra navigazione non lo ferma; Maps ha continuato a navigare e a
          aggiornare la notifica, e chiudendo la navigazione in Maps Android Auto ha rilasciato
          il focus (`CarApp.H.Nav: started/ended navigation`, `GhNavFocusManager GRANTED` →
          `RELEASED`). La superficie e la schermata dell'auto non cambiano (a 800x480 nessuna
          scheda di svolta di Android Auto, nemmeno con un'altra app in primo piano). Effetti
          visti: quando la navigazione diventa attiva Android Auto chiude il proprio assistente
          se era aperto. Android Auto ci tratta gia' come navigatore predefinito appena si apre
          OpenBoxAuto (categoria NAVIGATION, anche prima di questa modifica): se si apre Google
          Maps per Android Auto (l'app dell'auto, non quella nel riquadro) e lo si fa navigare,
          lui prende il focus e noi ci fermiamo (non provato).
        - Quadro strumenti del DHU: si accende con `instrumentcluster = true` nel file di
          configurazione (`desktop-head-unit.exe -c <file>.ini`; `config\all_720p.ini` e
          `loaded_720p.ini` lo hanno gia'), che apre una seconda finestra «Instrument cluster».
          La console del DHU ha anche `screenshot <file>`, ma cattura solo lo schermo principale.
          Visto il 22/12 nella finestra del quadro del DHU, con la prova qui sotto: «maneuver:
          TURN_NORMAL_RIGHT», via e testo della manovra («Svolta a destra in Via Roma»), «step
          dist: 150m (disp: 150 m), time to step: 26s», «destination dist: 4200m (disp: 4,2 km),
          time to arrival: 720s, eta: 22:15». Con `--ez stop true` il quadro torna vuoto. Il DHU
          scrive i dati in testo e non disegna la freccia, quindi l'icona non e' verificata. Resta
          da provare sullo Starray, che e' il vero obiettivo: cosa mostrano davvero il quadro e
          l'HUD (freccia o simbolo dell'auto, distanza, via).
        - Prova senza guidare: `DebugNavActivity --es distance "'150 m'" --es street "'Svolta a
          destra in Via Roma'" --es arrival "'12 min · 4,2 km · Arrivo 22:15'" --ez arrow true`
          (`--ez stop true` la toglie). Se il DHU viene chiuso a forza (Stop-Process) Android
          Auto puo' restare bloccato sulla vecchia connessione: Android Auto → ⋮ → «Arresta» e
          «Avvia server unità principale»; meglio chiuderlo con `quit` nella sua console.
      - **Backup delle impostazioni** (`Backup.kt`, `BackupUi.kt`, sezione «Backup» della
        configurazione). «Esporta configurazione» (fino alla 0.21.0 «Salva le impostazioni in un
        file») scrive con il selettore di Android
        (Storage Access Framework) uno zip con `openboxauto-backup.json` (formato
        `openboxauto-backup`, versione 1, versione dell'app, data) e le immagini di sfondo
        della raccolta in `car_bg/` (fino a 20 MB, la scelta per prima; oltre si avvisa).
        Nel JSON vanno tutte le SharedPreferences `openbox*` con il tipo di ogni valore, cosi'
        le impostazioni nuove entrano da sole; restano fuori solo gli stati (`car_is_night`,
        `car_bg_ver`, simulazioni di debug, ultimo viaggio, ora del controllo aggiornamenti) e la
        posizione del parcheggio (`park_*`, anche per riservatezza): una funzione nuova che
        tiene uno stato nelle preferenze va aggiunta a `Backup.STATE_KEYS`. Nulla di segreto;
        targa, telaio e indirizzi: vedi la 0.22.0.
        - «Importa configurazione» (prima «Ripristina da un file») controlla formato e versione (un file di una versione piu'
          nuova si rifiuta), mostra un riepilogo (data, schede, preferiti, destinazioni,
          immagini, cosa non si trasferisce) e solo dopo la conferma sostituisce i file di
          preferenze presenti nel backup e ricostruisce la pagina; l'auto si aggiorna da sola.
        - Non si trasferiscono: i widget Android (un id vale solo nell'host che l'ha creato;
          si tiene se qui e' ancora legato allo stesso provider, se no si toglie e il
          riepilogo dice quali riaggiungere), le app non installate (preferiti, recenti e
          avvio automatico: saltate) e i permessi.
        - Accetta anche il solo JSON estratto dallo zip.
        - Provato il 21/12 sul Realme: salvataggio col selettore in Download (23 impostazioni,
          1 immagine, 74 KB), tre impostazioni cambiate, ripristino: preferenze identiche a
          prima tranne gli stati, pagina ricostruita. Rifiuto di un file di versione 2;
          riepilogo con app non installata, widget Android da riaggiungere e immagine mancante.
          Testi controllati in italiano, le altre lingue no.
        - Il selettore di file di Android (DocumentsUI) ignora i tocchi di `adb shell input`:
          la scelta del file l'ha fatta solo il salvataggio. Per provare il ripristino senza
          selettore (build di debug): copia il file in `/sdcard/Android/data/dev.openboxauto/files/`
          e `am start -n dev.openboxauto/.MainActivity --es debug_restore file:///sdcard/Android/data/dev.openboxauto/files/<file>`.
      - **Configurazione guidata** (`SetupGuideActivity.kt`, verifiche in `SetupChecks.kt`):
        alla prima apertura sul telefono un passo per schermata, con la spunta verde dove l'app
        verifica da sola e un pulsante che porta all'impostazione giusta.
        1. Servizio (dal 22/12, prima Shizuku): Wi-Fi, opzioni sviluppatore, su ColorOS
           «Disabilita il monitoraggio autorizzazione» (letto da `persist.sys.permission.enable`),
           accoppiamento con il Debug wireless (apre la notifica dove si scrive il codice),
           servizio attivo; su Android 10 il comando da lanciare dal PC.
        2. Android Auto: installato, poi i passi per modalita' sviluppatore e «Origini
           sconosciute» (non verificabili) con il pulsante per le sue impostazioni.
        3. Profilo delle schede (dalla 0.32.0, vedi sotto).
        4. Permessi spiegati: posizione, microfono, accesso alle notifiche, notifiche dell'app
           (per l'avviso «servizio fermo» e per scrivere il codice d'accoppiamento), calendario facoltativo. Negato due volte, il pulsante apre la pagina dell'app nelle Impostazioni.
        5. Opzioni sviluppatore: attive, «Rimani attivo», «Forza attivita' ridimensionabili».
           Con il servizio pronto le ultime due si accendono dalla guida (`putGlobalSetting` del
           servizio, solo quelle due chiavi), senza aprono le Opzioni sviluppatore.
        6. Fine: riepilogo dei passi e cosa fare in auto.
        Si salta in ogni momento («Salta», o Indietro dal primo passo) e si riapre da Diagnosi →
        «Configurazione guidata». Chi aveva gia' impostazioni salvate non la vede da sola.
        «Da sistemare» resta e usa le stesse verifiche. Prova in debug, senza cancellare i dati:
        `am start -n dev.openboxauto/.MainActivity --ez debug_guide true`.
      - **Scheda OBD** (`obd/`, `car/ObdCard.kt`, `ObdSettingsActivity.kt`, id `obd`, spenta di
        base): dati veri dell'auto da un adattatore ELM327 nella presa OBD.
        - Configurazione sul telefono (riga «Adattatore OBD» in Schermo dell'auto, o ⚙ della
          scheda nel centro widget): adattatore fra i dispositivi Bluetooth accoppiati (quelli
          con OBD/ELM/Vgate/Veepeak nel nome in cima; l'accoppiamento, PIN 1234 o 0000, si fa dalle
          impostazioni Bluetooth) o, per quelli Bluetooth LE che non si accoppiano, da «Cerca
          adattatori Bluetooth LE» (10 s, con nome, gli OBD in cima), valori della scheda (da 2 a 4), scheda accesa/spenta
          sull'auto, stato del collegamento. Sull'auto «Configura» della scheda sceglie solo i valori.
        - Collegamento: Bluetooth classico SPP (`BluetoothSppTransport`: normale, poi
          «insecure», poi canale 1, per i cloni) o Bluetooth LE (`BleTransport`, `obd/ObdBle.kt`,
          fonte `ble:<indirizzo>`): GATT, poi la coppia di caratteristiche notifica/scrittura,
          prima quelle conosciute (FFF0/FFF1/FFF2 di Veepeak e quasi tutti i cloni, FFE0/FFE1
          dei moduli HM-10, 18F0/2AF0/2AF1 di Vgate), se no la prima di un servizio non standard
          che le abbia (se nessuna va, il registro elenca servizi e caratteristiche). Comandi a
          pezzi da 20 byte, risposte dalle notifiche: per `Elm327` e' lo stesso flusso di byte.
          Il Wi-Fi e' arrivato con la 0.23.0 (`obd/ObdWifi.kt`).
          Dal confronto con una trentina di progetti aperti (0.39.0): WiCAN (FEE0), TOPDON, Kiwi 3, DODYMPS, iOBD2
          mini, FFE0 con scrittura su FFE2; mai scritture nei servizi che aggiornano il modulo Bluetooth (`skipped`);
          OBDLink CX e WiCAN si accoppiano da qui (`enableNotify`); indirizzi Wi-Fi conosciuti (`ObdWifi.PLACES`) e altre
          velocita' USB. Nessuno di questi e' provato su un adattatore vero.
        - Inizializzazione `ATZ ATE0 ATL0 ATS0 ATH0 ATSP0`, PID supportati da 0100/0120/0140,
          protocollo con `ATDPN`. Valori (mode 01): velocita' 0D, giri 0C, liquido 05, carico 04,
          carburante 2F, tensione centralina 42, aria aspirata 0F; si mostrano solo quelli che
          l'auto ha. Nei dettagli (tocco sulla scheda) tutti i valori, la spia motore (PID 01) e
          i codici memorizzati (mode 03, anche CAN multi-frame).
        - **Sola lettura**: `Elm327.ReadOnly` lascia partire solo quei comandi AT, `01xx` e `03`;
          qualsiasi altro (mode 04 che cancella i codici, mode che scrivono) solleva un'eccezione
          prima di arrivare all'adattatore. Nessun pulsante cancella i codici.
        - Consumo: `Obd` si collega solo mentre qualcuno guarda i dati (scheda visibile sullo
          schermo, dettagli o configurazione aperti), legge una volta al secondo e si scollega
          30 s dopo; finche' serve si ricollega da solo (2, 4... fino a 30 s fra un tentativo e
          l'altro, 10 s se l'auto non risponde). Con l'auto collegata il cruscotto e' aperto, quindi
          l'adattatore si collega da solo.
        - Permessi: fino ad Android 11 BLUETOOTH e BLUETOOTH_ADMIN (normali), e per la ricerca
          BLE la posizione precisa con la posizione accesa; da 12 BLUETOOTH_CONNECT (alla scelta
          dell'adattatore e in «Da sistemare») e BLUETOOTH_SCAN «neverForLocation» (alla ricerca).
        - Prova senza adattatore (debug): un ELM327 finto (`SimulatorTransport`) che risponde a
          byte come uno vero (eco, «SEARCHING...», CAN) con un giro di guida di 90 s e due codici
          (P0133, P0420). `am start -n dev.openboxauto/.DebugObdActivity --es source sim --ez card
          true`; `--es pids "0C,0D,05"` per un'auto che da' meno valori, `--ez dtc false` senza
          codici, `--es values "0D,0C,05,42"`, `--es source none --ez card false` per tornare
          com'era, `--ez settings true` apre la configurazione, `--ez garage true` il garage. Nella build di debug il
          simulatore e' anche nella scelta dell'adattatore.
        - Provato il 21/12 col simulatore sul Realme e sul DHU, in italiano: scheda sul cruscotto
          dell'auto e del telefono (4 valori in 2x2, 3 in una riga con l'auto che da' meno PID),
          dettagli (valori, «Non disponibili su questa auto», spia, P0133 e P0420, «Nessun codice
          memorizzato»), configurazione, scelta dell'adattatore (Bluetooth spento: avviso) e dei
          valori. I valori della scheda hanno una sola grandezza, calcolata sul valore piu' lungo
          possibile: l'adattamento automatico di ogni numero dava grandezze diverse nella stessa
          riga. Le altre 4 lingue non sono state guardate sul telefono; i dettagli sull'auto si
          aprono (registro) ma l'istantanea del cruscotto non cattura le finestre di dialogo.
        - **Da provare con l'adattatore vero sulla Geely Starray** (l'utente ha un Veepeak
          OBDCheck BLE+, Bluetooth LE): che la ricerca lo trovi e con che nome, quali
          caratteristiche usa (registro: «OBD: Bluetooth LE collegato (servizio …)»), che le
          risposte arrivino intere dalle notifiche, il collegamento dopo che il telefono lo ha
          perso (fuori portata, quadro spento); per gli adattatori classici quale dei tre
          tentativi riesce. Per tutti: tempo della ricerca del protocollo, quali PID da' l'auto
          (nel registro: «OBD: collegato a ... PID: ...»), formato dei codici di errore, la
          ricollegata dopo aver spento e riacceso il quadro, il consumo della batteria dell'auto
          con l'adattatore sempre inserito (molti ELM327 non si spengono da soli).
        - **Codici di errore spiegati** (`obd/ObdDtcInfo.kt`, `strings_obd_dtc.xml`): sotto ogni
          codice una riga sul suo significato. I generici (P0, P2, P34+, B0/C0/U0, B3/C3/U3) sono
          standard SAE J2012 / ISO 15031-6: 65 dei piu' comuni descritti nelle 5 lingue, schemi
          per mancate accensioni (P0301-P0312), iniettori (P0201-P0212) e sonde lambda
          (P0130-P0167, banco e sensore), per gli altri la famiglia dalla terza cifra (miscela,
          accensione, emissioni, cambio, rete...). Quelli del costruttore (P1, P30-P33, B1/B2,
          C1/C2, U1/U2) cambiano da marca a marca e un elenco pubblico non c'e': si dice che sono
          del costruttore. Un tocco sul codice lo cerca in rete (`ACTION_WEB_SEARCH`, se no
          Google nel browser) con marca e modello dell'auto in uso, mai il telaio.
        - **Telaio** (mode 09 PID 02, aggiunto alla lista bianca di `Elm327.ReadOnly`, sola
          lettura come il resto): letto una volta per collegamento, anche CAN multi-frame.
          `obd/ObdVehicle.kt` (`Vin`) lo decodifica senza rete: costruttore dal WMI (primi 3
          caratteri, i piu' diffusi d'Europa, Asia e America, Geely `L6T`), paese dal primo
          carattere, anno del modello dal decimo solo per USA, Canada, Messico, Cina, Corea e
          Giappone (in Europa non e' obbligatorio). Nel registro solo costruttore, paese e anno.
          Il simulatore risponde `L6T000000S0000001` (Geely 2025).
        - **Garage** (`Garage.kt`, `GarageActivity.kt`, `GarageCarActivity.kt`,
          `strings_garage.xml`; riga «Garage» in Schermo dell'auto e «Auto in uso» nella
          configurazione OBD): le auto dell'utente in un JSON nelle preferenze (`garage_cars`,
          entra nel backup), una in uso (`garage_current`). Per auto: nome, targa, marca e
          modello da elenchi con ricerca (`obd/ObdPicker.kt`: casella sopra la lista, per parte
          del nome, «Usa "…"» per scriverli a mano), anno, telaio (dall'adattatore o copiato dal
          libretto, controllato: 17 caratteri senza I, O, Q; «Usa marca e anno» del telaio),
          adattatore OBD (quello scelto nella configurazione con l'auto in uso) e scadenze
          (bollo, assicurazione, revisione, tagliando; `DatePickerDialog`, «Togli» le cancella).
          Le scadenze passate o entro 30 giorni sono in cima al garage (ambra, rosse se passate)
          e nella riga della pagina principale. Cambio d'auto: «Auto in uso» nel garage (con
          piu' di un'auto) o «Usa quest'auto» nella sua pagina; se l'auto ha un adattatore suo
          la scheda OBD passa a quello. Telaio letto dall'adattatore: se e' di un'altra auto del
          garage si passa a quella, se l'auto in uso non ne ha e' il suo, se no (garage vuoto o
          telaio diverso) si aggiunge un'auto nuova con marca e anno del telaio e la si usa.
          Marche: ~130 di tutto il mondo; modelli scritti nel codice per le marche nuove in
          Europa (cinesi soprattutto: Geely con Starray, BYD, MG, Leapmotor, Omoda, DR, EVO...),
          per le altre chiesti una volta a vPIC (NHTSA, gratuito, senza chiave: si manda solo il
          nome della marca) e tenuti in `obd_models_<marca>` (fuori dal backup): delle risposte
          si tengono solo le voci della marca esatta, e per le marche scritte nel codice vPIC
          non si interroga (per Geely ha moto e «1 series...»). La prima versione teneva marca,
          modello, anno e telaio in chiavi sole (`obd_make`...): diventano la prima auto.
        - **Promemoria delle scadenze** (`GarageReminder.kt`, canale «Scadenze del garage»): una
          notifica sul telefono a 30, 7 e 1 giorno, il giorno stesso e quando la scadenza e'
          passata, una volta per soglia (`garage_notified`, fuori dal backup); toccata apre l'auto.
          Controllo con un lavoro periodico di JobScheduler (ogni 12 ore, persistente: resta dopo
          un riavvio), all'avvio dell'app e subito quando si cambia una scadenza; una scadenza
          tolta o spostata toglie la sua notifica. Provato il 22/12 sul Realme: bollo a domani →
          notifica subito, il lavoro forzato (`cmd jobscheduler run -f dev.openboxauto 7310`) non
          la ripete, il tocco apre l'auto.
        - **Cruscotto OBD a tutto schermo** (`car/CarObdActivity.kt`, `CarObdActivity2` per il
          secondo riquadro, come il meteo): sull'auto il tocco sulla scheda OBD lo apre nel suo
          riquadro. Dalla dashboard del telefono si apre `PhoneObdActivity` (stessa classe, task
          della dashboard del telefono): funziona senza Android Auto e senza adattatore (allora
          lancette ferme e il messaggio «Scegli l'adattatore»), in orizzontale
          (`sensorLandscape`: gli stili sono disegnati sull'altezza, in verticale venivano
          minuscoli), con lo schermo sempre acceso; Indietro o «Torna ai widget» chiudono e basta.
          Provato il 22/12 sul Realme senza auto e senza adattatore: si apre, seconda pagina, ritorno
          alla dashboard. Due pagine, scorrendo:
          1. cruscotto disegnato a mano (`car/ObdClusterView.kt`) con velocita', giri, liquido,
             carburante e carico animati (l'indice insegue il valore letto) e il giro di prova
             delle lancette all'apertura; spie motore (codici), batteria (< 11,8 V), liquido
             (>= 112 °C) e carburante (<= 10%); gli altri valori in cifre e l'ora. Lo stile non
             cambia piu' al tocco (si cambiava per sbaglio). Stili (`obd/ObdDashStyle.kt`, chiave `obd_dash_style`, scelta anche
             sul telefono nella configurazione OBD e dalla seconda pagina): Classico, Sportivo,
             Digitale, Retro', K.I.T.T. (omaggio alla plancia dell'auto parlante della serie anni
             '80: scanner rosso, voce a barre, tasti luminosi che si premono, con i loro suoni e la
             voce del telefono; disegno e suoni nostri, nessuna immagine o audio della serie),
             Notte, piu' altri venti (vedi «0.36.0»).
          2. tutti i valori, spia e codici con la descrizione, e le funzioni: rileggere i codici,
             **cancellarli**, scegliere lo stile, tornare ai widget.
          Scorrendo verso destra dalla prima pagina o con Indietro si torna ai widget.
        - Lettura veloce: col cruscotto aperto `Obd.acquire(..., fast = true)` legge velocita',
          giri, carico, acceleratore e pressione del collettore (`ObdPid.FAST`) a ogni giro, con
          120 ms di pausa; gli altri valori uno ogni 6 giri. Nuovi PID: acceleratore 11,
          pressione del collettore 0B, olio 5C, temperatura esterna 46.
        - **Cancellazione dei codici (mode 04)**, chiesta dall'utente il 22/12 con protezioni:
          il pulsante c'e' solo con l'adattatore collegato e codici o spia accesa; prima del
          dialogo serve velocita' 0 e giri <= 1100 (motore spento o al minimo), poi la
          spiegazione delle conseguenze (spia spenta, test delle emissioni azzerati: la revisione
          puo' non passare per qualche giorno, il guasto torna se c'e') e una seconda conferma
          con l'elenco dei codici. Il worker (`Obd.clearDtcs`) rilegge velocita' e giri e rifiuta
          se non vanno, scrive nel registro i codici di prima, manda `04` con
          `Elm327.clearDtcs()` (unico comando fuori da `Elm327.ReadOnly`, che resta chiusa per
          tutto il resto) e rilegge i codici. Esito nella pagina (`Obd.Clear`). Nel simulatore il
          mode 04 cancella fino al prossimo collegamento; `--ez parked true` (DebugObdActivity)
          tiene l'auto finta ferma al minimo, e il giro di guida ha 15 s di sosta.
        - Provato il 22/12 col simulatore sul Realme in orizzontale: i sei stili, il cambio col
          tocco, la seconda pagina; cancellazione rifiutata a 52 km/h (dal worker) e a 113 km/h
          (dal pulsante), riuscita da fermi: «prima: P0133 P0420, spia true», «codici
          cancellati», poi nessun codice e spia spenta.
        - Provato il 22/12 col simulatore sul Realme, in italiano: telaio letto e decodificato
          (Geely, Cina, 2025), auto spostata dalle chiavi vecchie al garage, ricerca della marca
          («gee» → Geely) e dei modelli (Starray), targa, bollo «fra 9 giorni» in cima al garage
          e nella pagina principale, seconda auto, cambio a mano, ritorno automatico alla Geely
          leggendo il telaio, rimozione; dettagli con «Auto: Geely Starray 2025» e le descrizioni
          di P0133 e P0420; tocco sul codice: si apre la scelta fra Google e Chrome. Non provati:
          le altre 4 lingue, la ricerca dei modelli su vPIC per una marca non scritta nel codice,
          un telaio vero.
      - **Schermate nel README** (`docs/screenshots/`): cruscotto, schermo diviso, meteo e
        griglia catturati dalla finestra del DHU (area client 800x480, `CopyFromScreen` di
        .NET); localita' del meteo, rete Wi-Fi e un nome dell'Agenda sfocati prima del commit.
        Le viste si aprono senza toccare il DHU con `DebugVoiceActivity` («apri la
        calcolatrice a destra», «schermo intero», «app», «widget») e `DebugWeatherActivity`.
      - **Licenza GPL-3.0** (`LICENSE`, testo ufficiale di gnu.org; prima per poco MIT): chiunque
        puo' usare, modificare e ridistribuire il codice, ma chi distribuisce una versione
        modificata deve pubblicarne il sorgente con la stessa licenza (evita che finisca chiuso
        nei box e nelle autoradio). Compatibile con le dipendenze Apache-2.0 (Car App Library,
        AndroidX, HiddenApiBypass, icone Material); come AnyAuto, da cui prendiamo solo idee.
      - **Avviso dei messaggi sull'auto** (`MessageAlerts.kt`, `car/MessageBanner.kt`): quando
        arriva un messaggio sul telefono, una striscia in alto sullo schermo dell'auto (disegnata
        dal compositore sopra i riquadri, come la barra laterale) con icona dell'app, mittente e
        prime parole; sparisce da sola dopo 7 s, un tocco apre l'app nel riquadro attivo. In
        marcia (`MotionMonitor`) solo app e mittente, niente testo.
        - Fonte: le notifiche che `MediaListener` gia' legge. Conta come messaggio la categoria
          `msg`, una notifica MessagingStyle, o un'app di messaggi nota (WhatsApp, Telegram,
          Messaggi, Signal, Messenger, Instagram, Viber, Discord, Slack, Teams, Google Chat...)
          con categoria vuota o `social`. Escluse le notifiche fisse, i riepiloghi di gruppo,
          quelle piu' vecchie di 2 minuti, i messaggi scritti dall'utente stesso e i doppioni
          (stessa notifica aggiornata senza un messaggio nuovo).
        - Telefono, sezione auto: «Avvisi dei messaggi» (acceso/spento) e «App che avvisano»
          (elenco delle app note installate e di quelle da cui e' gia' arrivato un messaggio,
          togliendo la spunta l'app non avvisa piu').
        - Riservatezza: nel registro solo il pacchetto («Messaggio da com.whatsapp: avviso
          sull'auto»), mai mittente o testo.
        - Prova (debug): `am start -n dev.openboxauto/.DebugMessageActivity --es sender "'Mario
          Rossi'" --es text "'Arrivo tra dieci minuti'"` (`--es pkg` per l'app, default WhatsApp;
          `--ez enabled false` spegne gli avvisi; `--ez clear_seen true` dimentica le app viste).
          Messaggio vero: `cmd notification post -S messaging --conversation Mario --message
          "Mario:Ciao" tag testo` (arriva dalla shell, che non ha una schermata da aprire).
        - Provato il 22/12 sul Realme e sul DHU: avviso finto e notifiche vere di `cmd
          notification post`, da fermo (mittente e testo) e a 50 km/h simulati (solo «Nuovo
          messaggio · app»), in italiano, inglese, francese, tedesco e spagnolo; tocco che apre
          Messaggi nel riquadro; app esclusa (nessuna striscia, nel registro «app esclusa dagli
          avvisi»); righe e scelta delle app sul telefono. Nel registro mai mittente o testo.
        - La striscia sta nell'area visibile di Android Auto (`onVisibleAreaChanged`), non su
          tutta la superficie: sul DHU, con la scheda della musica di Android Auto a fianco,
          OpenBoxAuto si vede solo nella colonna di sinistra (22..464 su 800) e la prima
          versione finiva tagliata sotto la scheda. App non installata: icona dei messaggi.
        - La prima versione registrava l'ascoltatore in `onCreate`, che parte gia' dentro il
          costruttore di `SurfaceRenderer` prima che il campo fosse inizializzato: la sessione
          dell'auto cadeva subito (NullPointerException).
        - Con `DebugDriveActivity --ei kmh -1` (ritorno al GPS) resta l'ultimo stato finche' il
          GPS non da' una velocita': al chiuso l'auto resta «in movimento». Per tornare fermi
          prima `--ei kmh 0`, poi `-1`.
      - **Tasti del volante per le altre app** (`MediaRelay.kt`, `MediaRelayService`), **spento di
        base** (telefono, sezione auto). Android Auto manda i tasti media del volante e i comandi
        della sua scheda Musica solo a un'app media per Android Auto (MediaBrowserService +
        `<uses name="media"/>`): YouTube, un browser o una radio aperti in un riquadro non lo
        sono e il volante non li comandava. Acceso, OpenBoxAuto diventa una sorgente media: una
        `MediaSession` propria copia titolo, copertina e stato dell'app che suona davvero
        (sessioni attive lette con l'accesso alle notifiche, come la scheda Musica) e le inoltra
        play, pausa, avanti, indietro, stop e posizione.
        - L'app comandata e' quella in riproduzione, se no l'ultima scelta. Restano fuori le app
          che sono gia' media per Android Auto (Spotify, YouTube Music...: meta-data
          `com.google.android.gms.car.application` e un MediaBrowserService), che Android Auto
          comanda da se'. Nella scheda Musica di Android Auto, alla voce OpenBoxAuto, l'elenco
          delle app che hanno una sessione: un tocco sceglie quale comandare.
        - Il servizio e' `enabled="false"` nel manifest e l'interruttore lo accende e spegne
          (`setComponentEnabledSetting`): da spento OpenBoxAuto non compare tra le sorgenti media
          di Android Auto. `onGetRoot` risponde solo ad Android Auto, all'Assistente e a
          OpenBoxAuto stesso. La sessione vive finche' l'auto e' collegata (`OpenBoxSession`).
        - Audio focus: nessuno, OpenBoxAuto non riproduce niente. Con due app che suonano
          Android Auto sceglie tra le sorgenti, e nel registro di gearhead si vede «Multiple
          playing browser services ... choosing dev.openboxauto».
        - Registro: «Tasti del volante: comandano <pacchetto>», «Volante: tasto KEYCODE_... →
          <pacchetto>», «Volante/Android Auto: <comando> → <pacchetto>».
        - Provato il 22/12 sul Realme e sul DHU, con YouTube nel riquadro: Android Auto prende
          OpenBoxAuto come app in riproduzione con il titolo del video; `keycode
          media_play_pause`, `media_pause` e `media_play` nella console del DHU mettono in pausa
          e fanno ripartire YouTube (stato 3 ↔ 2). `media_next` e `media_previous` arrivano a
          YouTube ma con un video singolo non fanno nulla: YouTube non dichiara SKIP_NEXT/PREV
          e ignora i tasti. Non provati a mano i pulsanti della scheda Musica di Android Auto
          (stessi comandi, via `onPlay`/`onPause`/`onSkipTo...`).
        - Per scrivere nella console del DHU da uno script serve lanciarlo con lo stdin in una
          pipe (es. Python `subprocess.Popen(..., stdin=PIPE, creationflags=CREATE_NEW_CONSOLE)`
          e righe `keycode media_play_pause`); `cmd media_session` dalla shell non arriva alla
          sessione.
      - **Avvio del servizio senza Shizuku** (`adb/`, `service/ShellMain.kt`,
        `ShellBinderProvider.kt`, `ServiceBridge.kt`). Su richiesta dell'utente nessuna app
        esterna: OpenBoxAuto fa da se' quello che faceva Shizuku.
        - Client adb in Kotlin (`adb/`), scritto da zero sui sorgenti AOSP di adb e BoringSSL:
          - accoppiamento (`AdbPairing.kt`): TLS 1.3 verso la porta della finestra «Accoppia
            dispositivo con codice», 64 byte esportati dal TLS (etichetta `adb-label\0`), SPAKE2
            su Ed25519 come BoringSSL (`Spake2.kt`: costanti M e N, «password scalar hack», chiave
            di 64 byte; ricalcolate in Python prima di scrivere il codice), HKDF-SHA256 →
            AES-128-GCM, poi lo scambio della chiave pubblica adb (PeerInfo);
          - chiave (`AdbKey.kt`): RSA 2048 in `no_backup/` (privata PKCS8 + pubblica X.509), chiave
            pubblica nel formato di adb, certificato autofirmato scritto a mano in DER;
          - connessione (`AdbClient.kt`): CNXN → STLS → TLS con il certificato accoppiato → CNXN,
            poi `shell:` per i comandi;
          - porte (`AdbMdns.kt`): `_adb-tls-pairing._tcp` e `_adb-tls-connect._tcp` in mDNS
            (NsdManager), solo con un indirizzo di questo telefono, poi verso 127.0.0.1.
        - Dalla shell di adb l'app lancia `app_process` con `ShellMain` (nome
          `openboxauto_shell`, staccato con `setsid`); il processo consegna il binder di
          `IOpenBoxService` all'app chiamando il suo `ShellBinderProvider` (accetta solo uid 2000 o
          0). Se l'app muore il processo resta e riconsegna il binder quando l'app riparte; esce
          quando il suo APK non c'e' piu' (aggiornamento). Al primo avvio si da' anche
          `WRITE_SECURE_SETTINGS` (`pm grant`), che serve per riaccendere il Debug wireless.
        - Accoppiamento: «Accoppia» nella guida apre le opzioni sviluppatore e una notifica con
          risposta diretta; il codice di 6 cifre si scrive nella notifica. Dopo un riavvio
          (`BootReceiver` → `ServiceStartJob`, quando c'e' un Wi-Fi) e all'apertura dell'app
          OpenBoxAuto riaccende il Debug wireless, trova la porta e riavvia il servizio da solo.
        - Limiti: serve un Wi-Fi (anche l'hotspot di un altro telefono, internet non serve) per
          accoppiare e per ripartire dopo un riavvio; poi il servizio regge anche senza Wi-Fi fino
          al riavvio successivo (verificato: spegnere il Debug wireless non lo ferma). Android 10
          non ha il Debug wireless: la guida mostra il comando da lanciare dal PC.
        - Su Android 11 `exportKeyingMaterial` non e' pubblico (lo e' da Android 12) e la
          riflessione su Conscrypt e' bloccata (lista nera): serve
          [HiddenApiBypass](https://github.com/LSPosed/AndroidHiddenApiBypass) (Apache-2.0),
          unica dipendenza esterna, usata solo li'.
        - Provato il 22/12 sul Realme (Android 11) con Shizuku installato ma non usato:
          accoppiamento scrivendo il codice nella notifica dalla tendina, servizio avviato,
          cruscotto sul display virtuale del servizio (proprietario `com.android.shell`, uid
          2000); ripartenza da sola dopo un aggiornamento dell'app e dopo due riavvii del
          telefono (servizio attivo meno di un minuto dopo l'accensione, senza sbloccare e senza
          PC). Il DHU dopo i riavvii non e' stato ricollegato (l'USB era passato alla macchina
          virtuale).
        - Problemi trovati in prova e corretti:
          - il processo lanciato dalla connessione interna moriva con la sessione di adb (sh
            finiva prima che `setsid` lo staccasse): il comando ora aspetta fino a 5 s che il
            processo abbia preso il suo nome;
          - la chiave pubblica ricostruita dalla privata a ogni avvio non era quella accoppiata
            (adbd: «auth_key doesn't match»): ora si salva anche la pubblica;
          - dopo il riavvio, a schermo spento, mDNS rispondeva con la porta della volta prima
            (rimasta in cache) e adbd rifiutava: ogni porta si prova con una connessione TCP e se
            non risponde si ricomincia la ricerca; durante la ricerca l'app tiene il MulticastLock
            del Wi-Fi; i tentativi del lavoro dopo l'accensione sono ogni 30 s (lineari: con
            l'esponenziale, dopo una notte di errori il successivo era fra 3 ore);
          - su una rete non ancora fidata Android rimette subito a 0 `adb_wifi_enabled` e apre
            «Consentire il debug wireless su questa rete?» (`WifiDebuggingActivity`). Un
            «Consenti» senza «Consenti sempre su questa rete» vale solo fino al riavvio: la prima
            prova dopo il riavvio e' fallita per questo. Ora l'app lo riconosce, lo scrive
            nell'avviso («spunta Consenti sempre su questa rete e tocca Consenti») e aspetta la
            risposta fino a 2 minuti. La fiducia e' per access point (BSSID, si legge in
            `dumpsys adb`): un ripetitore o l'altra banda dello stesso router la chiedono di nuovo.
          - subito dopo un aggiornamento dell'app adbd ha rifiutato una volta il comando di
            avvio (CLSE senza OKAY), che il client prendeva per riuscito: ora e' un errore e
            l'avvio riprova una volta dopo 2 s (al secondo tentativo e' partito).
          - La porta di adbd (`service.adb.tls.port`) non e' leggibile dalle app (SELinux,
            `adbd_prop`): resta mDNS.
        - Prove (build di debug): `am start -n dev.openboxauto/.DebugServiceActivity --es pair
          "123456"` (accoppia col codice; `"123456 37123"` con la porta; aprendosi chiude pero' la finestra del codice: meglio `am
          broadcast -n dev.openboxauto/.DebugPairReceiver --es code "123456 37123"`), `--ez notify true` (la
          notifica dell'accoppiamento), `--ez start true` (avvio), `--ez bootjob true` (programma
          il lavoro dell'accensione). Notte simulata: `svc wifi disable`, `pkill -f
          openboxauto_shell`, `--ez bootjob true`, schermo spento, `svc wifi enable`.
    - **0.20.0** (22/12/2026; Android 17 sul Pixel 7, stili delle schede, OBD e Garage):
      - **Android 17** (Pixel 7, vedi [Pixel e Android 17](#pixel-e-android-17)): tocchi con
        `InputManagerGlobal`, opzioni sviluppatore lette dalla shell, niente crash di
        SurfaceFlinger alla morte dell'app, servizio che riparte anche se il Debug wireless ha
        perso l'annuncio mDNS, niente riquadro nero dopo un cambio di densita'.
      - **Riquadri grandi** (solo da Android 16): densita' dei riquadri abbassata fino a 600 dp
        sul lato corto, cosi' le app solo verticali (Instagram) riempiono il riquadro in
        orizzontale.
      - **Riavvia al ritorno sul telefono** (`car/PhoneReturn.kt`): le app scelte (es. eWeLink)
        si riavviano quando passano da un riquadro dell'auto al telefono e si chiudono quando
        l'auto si scollega. Corretta anche la lettura delle app nei riquadri da Android 12
        (`RootTask id=` al posto di `Stack id=`).
      - **Stili delle schede**: Orologio (anelli, impilato, LED, neon), Batteria e Tachimetro
        animati, Meteo, Musica, Viaggio, Agenda, Parcheggio e Stato con cinque stili ciascuno,
        scelti nelle impostazioni del telefono e validi su auto e telefono.
      - **Scheda OBD**: telaio (VIN) letto e decodificato offline, codici spiegati in 5 lingue,
        cruscotto a tutto schermo sull'auto con sei stili e cancellazione dei codici (solo da
        fermo, con due conferme).
      - **Garage**: le auto con targa, marca, modello, telaio e scadenze (bollo, assicurazione,
        revisione, tagliando), con promemoria sul telefono a 30, 7 e 1 giorno.
      - **Cruscotto dell'auto**: righe intere, niente schede tagliate in fondo.
    - **0.21.0** (23/12/2026; app sull'auto col telefono bloccato, tastiera sull'auto, misure dei
      Preferiti, anteprime animate degli stili, K.I.T.T.; OBD e K.I.T.T. provati in auto):
      - **Tastiera sullo schermo dell'auto** (67df4cc): nei campi di testo delle app nei
        riquadri compare la tastiera sull'auto, anche col telefono bloccato.
      - **Nuovi stili**: Velocita' (cartello, sportivo, neon, retro', quadrante auto) e scheda
        OBD (classico, quadranti, barre, digitale, spie).
      - **Collegamento «Dashboard»** al posto della seconda icona «OpenBox Dashboard», che
        sembrava un doppione dell'app: compare tenendo premuta l'icona di OpenBoxAuto.
      - **Streaming**: provato in auto, Netflix e simili restano neri appena parte il video
        (DRM, serve il root: vedi sopra).
      - **Misure della scheda Preferiti** (`car/FavoritesSize.kt`): 1x (come prima, 4 app),
        2x e 3x orizzontali (celle affiancate, 8 e 12 app), 2x e 3x verticali (celle una sopra
        l'altra, una riga di 4 app per cella), barra verticale a sinistra o a destra (alta quanto
        il cruscotto, app in colonna) e barra orizzontale sopra o sotto (larga quanto il
        cruscotto, app in riga). Le barre stanno fuori dalla griglia e non scorrono: la griglia
        delle altre schede si stringe accanto, e nelle barre le app sono quante ne stanno
        (`FavoritesStrip`), quindi di piu' con «Riquadri grandi». Le celle non superano colonne e
        righe scelte; nello schermo diviso troppo stretto la barra torna una scheda della
        griglia. Sulla dashboard del telefono le barre diventano la scheda larga, in cima o in
        fondo. Si sceglie da Configura sulla scheda (auto e telefono) o dalla riga «Misura della
        scheda Preferiti» nelle impostazioni. Prove: `am start -n
        dev.openboxauto/.DebugDriveActivity --es favorites_size 1x|2x|3x|2xv|3xv|left|right|top|bottom`,
        e `--es layout_mode scroll|pages`, `--ez large_panes true|false`. Provato sul DHU col
        Pixel 7 il 22/12: tutte le misure, con «Riquadri grandi» acceso e spento, a pagine (una
        3x verticale scende alle righe della pagina) e con lo schermo diviso; sul telefono la
        barra in alto va in cima come scheda larga.
      - **Indietro in alto**: dentro un'app (non i widget ne' la griglia) il pulsante della
        barra di Android Auto in alto a destra diventa la freccia Indietro e manda Back all'app
        del riquadro attivo (`MainScreen.kt`, `focusedShowsApp` in `SurfaceRenderer.kt`).
        Tornati al cruscotto o alla griglia torna «App»/«Widget»; con lo schermo diviso vale per
        il riquadro toccato per ultimo. Prima c'era anche la scritta «Indietro», che allargava il
        pulsante sopra l'app: ora e' solo la freccia, tonda e piccola come «App». Provato sul DHU
        col Pixel 7 il 22/12 con la Calcolatrice: Indietro fino al cruscotto, schermo diviso
        (Indietro chiude solo l'app di destra, a sinistra torna «App») e «Riquadri grandi» acceso.
      - **App sull'auto anche col telefono bloccato** (`service/OpenBoxService.kt`): da Android 13
        i display dei riquadri nascono «sempre sbloccati» (`VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED`,
        con `OWN_DISPLAY_GROUP`, senza il quale Android ignora lo sblocco; permesso della shell
        `ADD_ALWAYS_UNLOCKED_DISPLAY`), come il display di Android Auto. Prima, col telefono
        bloccato dal PIN, Android metteva la schermata di blocco anche sui riquadri e sull'auto
        restava solo l'orologio. Se il permesso manca si riprova senza (poi anche senza trusted).
        Il riquadro ha un gruppo di display suo: resta acceso anche quando il telefono spegne il
        suo schermo. Provato sul DHU col Pixel 7 il 22/12: telefono bloccato con il tasto di
        sospensione (schermo del telefono spento, gruppo 0 addormentato), cruscotto visibile,
        tocco sull'Agenda che apre Google Calendar nel riquadro, riquadro ancora acceso dopo un
        minuto senza tocchi. Poi, sempre a telefono bloccato e con «Resta attivo» spento: un video
        YouTube nel riquadro e' andato avanti per quattro minuti (da 0:02 a 4:02) e lo schermo
        diviso tiene accesi tutti e due i riquadri, ognuno col suo gruppo di display. Su
        Android 11/12 il flag non esiste e non cambia nulla.
      - **L'Agenda apre il calendario anche con piu' app calendario**: sul Pixel anche Tasker si
        dichiara app calendario e il tocco dava il selettore di sistema, che sul riquadro si
        chiudeva subito. Ora si sceglie l'app da soli: la predefinita, Google Calendar, poi la
        prima delle altre (`calendarComponent()` in `CarDashboardActivity.kt`).
      - **Preferiti senza app recenti**: la scheda e le barre mostrano solo le app scelte, piu' il
        «+» se avanzano posti. Prima i posti liberi si riempivano con le app recenti in grigio, e
        nella barra laterale (molti posti) comparivano app mai scelte, come il Calendario aperto
        dall'Agenda. Provato sul DHU col Pixel: barra a sinistra con i cinque preferiti e «Scegli».
      - **App musicale predefinita** (`MusicApp.kt`): si sceglie nelle impostazioni (riga «App
        musicale predefinita», sotto Scheda Musica) o in Configura sulla scheda Musica, fra le app
        musicali installate: le app media di Android Auto (MediaBrowserService con la
        dichiarazione per l'auto: senza, anche Acrobat, Edge o Tasker ne hanno uno), quelle della
        categoria `APP_MUSIC` e quelle gia' viste suonare. Quando non suona niente la scheda
        mostra icona e nome dell'app con «Tocca per aprire» (negli stili senza copertina ne'
        disco l'icona sta accanto al nome): il tocco la apre nel riquadro, il play ne avvia la
        riproduzione senza aprirla, con la sua sessione se c'e' gia', se no col suo
        `MediaBrowser` come fa Android Auto e, se l'app lo rifiuta, con un `KEYCODE_MEDIA_PLAY`
        mandato solo a lei. Con piu' sessioni la scheda preferisce la predefinita (fra quelle
        che suonano e, se non suona niente, fra quelle ferme con un brano). Senza predefinita
        resta tutto come prima. Prova: `am start -n dev.openboxauto/.MainActivity --es
        debug_music_app com.spotify.music` (`""` = nessuna). Provato sul DHU col Pixel 7 il
        22/12 con Spotify fermata (force-stop): scheda a riposo nei cinque stili, tocco che apre
        Spotify nel riquadro, play che la fa suonare e la scheda che passa al brano.
      - **Anteprime animate degli stili** (`car/StylePicker.kt`, `car/StylePreviews.kt`): la
        scelta dello stile di una scheda (Configura sulla scheda, sull'auto e sul telefono, e le
        righe di stile nelle impostazioni) non e' piu' un elenco di nomi ma una griglia di
        schede in miniatura, ognuna disegnata nel suo stile con le stesse viste del cruscotto
        (quadranti, cielo, vinile, equalizzatore, batteria in carica, frecce della navigazione,
        lancette OBD) alla misura di una scheda vera e rimpicciolita, col nome sotto; quella
        scelta ha il bordo azzurro e il tocco sceglie. I dati sono inventati (ora vera a parte):
        mai Wi-Fi, agenda, musica, posizione, indirizzi o app dell'utente, cosi' le schermate
        restano pubblicabili. Un battito al secondo muove ora, velocita', manovra e valori OBD;
        alla chiusura le viste si staccano e tutto si ferma. Colonne secondo la larghezza del
        riquadro (5 con «Riquadri grandi», 4 senza, 2 nello schermo diviso o sul telefono) e
        griglia che scorre fino allo stile scelto. Vale per tutte le schede con stili e per il
        cruscotto OBD a tutto schermo; la misura dei Preferiti e l'app musicale restano elenchi.
        Provato sul DHU col Pixel 7 il 22/12: tutte e 14 le scelte, con «Riquadri grandi»
        acceso e spento e nello schermo diviso. Con le 10 anteprime della Velocita' aperte il
        cruscotto dietro resta a ~31 fotogrammi al secondo come senza (CPU del processo da ~38%
        a ~44%).
      - **Stile K.I.T.T. del cruscotto OBD** (ex «Anni '80»: `car/ObdClusterView.kt`,
        `car/KittSfx.kt`; stessa chiave `eighties`, chi lo aveva lo ritrova): pannelli neri
        quadrettati come la plancia della serie. A sinistra la velocita' in cifre rosse a
        segmenti dentro un arco di LED, con i tasti AM/FM/CB; al centro la voce, tre colonne di
        barre rosse (quella in mezzo piu' alta) fra due colonne di tasti luminosi (ALT, OIL
        PRESS, SAT COMM, SCAN, TURBO BOOST, EJECT a strisce gialle e nere...) e i modi AUTO
        CRUISE / NORMAL CRUISE / PURSUIT; a destra un arco verde dei giri e le barre di
        liquido, carburante e carico; in alto ora, scanner rosso che va e viene (piu' veloce in
        PURSUIT e col turbo) e spie; in fondo gli altri valori. Gli archi hanno una luce che li
        percorre anche da fermi. I tasti sono finti ma si premono: si accendono e spengono, i
        modi si escludono a vicenda, ognuno col suo suono generato nell'app (bip, cinguettio,
        soffio dello scanner, turbo, espulsione), senza file audio. Toccando la voce parla con la
        sintesi vocale del telefono, nella lingua dell'app e con una voce maschile se c'e'
        (sul Pixel `it-it-x-itd`), passata da un filtro "da computer di bordo": dice velocita',
        giri, temperatura del motore e stato delle spie (o che l'adattatore non e' collegato);
        anche modi, turbo, espulsione e scanner si annunciano. Le barre seguono il volume vero
        della frase. Toccando la barra dello scanner parte il suo suono (la luce riparte da
        sinistra insieme al suono): quello sintetico e' rifatto dalle misure di una
        registrazione, senza usarne campioni (nota fissa a ~125 Hz con le armoniche pesate da un
        filtro che segue la curva misurata, due rigonfiamenti e una coda per ciclo di 1,24 s, a
        cui ora va anche la luce). **Suoni configurabili**: nelle impostazioni OBD, sezione
        «Suoni dello stile K.I.T.T.», scanner, turbo, espulsione, modi di guida e altri tasti si
        possono sostituire con un file audio del telefono, copiato nella memoria privata
        dell'app (`files/kitt_sound_<nome>`): resta solo su quel telefono, mai nel repository.
        Lo scanner scelto suona in ripetizione per la durata dei passaggi; un tasto con un file
        suo non si annuncia piu' con la voce. Suoni e voce escono
        come la voce di un navigatore (uso guida e focus audio breve che abbassa la musica un
        attimo): Android Auto porta alle casse dell'auto solo musica e guida, e apre il canale
        solo a chi chiede il focus. Come suoni di sistema uscivano dal telefono, come musica
        senza focus si perdevano quando nessuna app suonava. Un tocco fuori dai tasti non fa nulla: lo stile non cambia piu' toccando il
        cruscotto, si sceglie dalla seconda pagina o sul telefono. Riempie il riquadro: tre
        blocchi affiancati a schermo intero, velocita' sopra e voce sotto (tasti su due
        colonne) nello schermo diviso; l'avviso «scegli l'adattatore» diventa una riga da
        terminale in fondo invece di coprire i tasti. Frasi in 5 lingue. Provato sul DHU col
        Pixel 7 il 22/12 a schermo intero e diviso, senza adattatore: tasti, suoni, voce e
        anteprima nella griglia degli stili; stile riportato a Classico.
      - **Dashboard del telefono sempre accesa**: finche' e' in primo piano lo schermo non si
        spegne e il telefono non si blocca (`FLAG_KEEP_SCREEN_ON`); uscendo dalla dashboard o
        col tasto di accensione torna tutto normale.
    - **0.22.0** (23/12/2026; avvisi e diagnosi OBD, scheda Consumi, tasti veri di K.I.T.T.,
      giorno e notte, sfondi nuovi, tasti del volante, copia della configurazione; provata col
      simulatore OBD e il DHU, le novita' non ancora in auto):
      - **Copia della configurazione da un telefono all'altro** (`Backup.kt`, `BackupUi.kt`): il
        backup che c'era gia' diventa «Esporta configurazione» e «Importa configurazione».
        - **Targa e telaio** delle auto del garage non entrano piu' nel file (prima si');
          importando restano quelli che il telefono ha gia' per la stessa auto (stesso id).
        - **Indirizzi di Casa, Lavoro e Preferito**: casella all'esportazione, accesa. Tolta, il
          file non li ha (`dest_addresses: false`) e chi importa tiene i propri.
        - Il riepilogo dell'importazione **elenca i permessi che mancano** su quel telefono
          (servizio, posizione, microfono, notifiche, calendario se c'e' la scheda Agenda).
        - Entrano nel file anche i **suoni K.I.T.T.** scelti dall'utente (`kitt_sounds/`, nel
          limite di 20 MB con le immagini). «Condividi» alla fine dell'esportazione.
        - Il formato resta la versione 1: i file vecchi si importano ancora.
        - Prova senza selettore (build di debug): `am start -n dev.openboxauto/.MainActivity
          --es debug_backup file:///sdcard/Android/data/dev.openboxauto/files/<file>.zip`
          (`--ez debug_no_addresses true` = casella tolta), poi `debug_restore` sull'altro.
          A telefono bloccato serve anche `-f 0x10008000`, se no la richiesta aspetta lo sblocco.
        - Provato il 23/12 dal Pixel 7 (Android 17) al Realme X2 Pro (Android 11): 42 impostazioni
          e un suono personale, tutte uguali dopo l'importazione tranne preferiti, recenti e avvio
          automatico, da cui spariscono le app non installate (elencate nel riepilogo). Sul Realme
          anche selettore, casella e «Condividi»; la scelta del file da importare nel selettore no
          (ignora i tocchi di adb). Cruscotto sull'auto non guardato, solo la dashboard del telefono.
      - **Avanti e indietro del volante per riquadri e pagine** (`WheelKeys.kt`, `MediaRelay.kt`;
        telefono, sezione auto, spento di base). Nello schermo diviso cambiano il riquadro attivo
        (una cornice chiara lo segna per poco piu' di un secondo),
        a schermo intero la pagina del cruscotto (nello scorrimento una schermata di righe), in
        tondo; tenuti premuti 0,6 s aprono o chiudono lo schermo diviso. Con un'app a schermo
        intero, col cruscotto che sta tutto in una schermata o con un'altra app di Android Auto
        davanti, cambiano brano come prima. Play,
        pausa e i pulsanti sullo schermo di Android Auto comandano sempre la musica. Serve
        l'accesso alle notifiche.
        - I tasti non passano dalla Car App Library: Android Auto li manda come tasti
          (`dispatchMediaButtonEvent`) alla prima app in riproduzione del suo elenco di sessioni.
          OpenBoxAuto quindi copia la musica che suona, anche Spotify, e si mette prima: passa da
          pausa a riproduzione (sale in cima) e disattiva e riattiva la sessione (Android rimanda
          l'elenco solo allora). Al massimo 5 volte in 30 s. A musica ferma si dichiara in
          riproduzione per mezzo secondo: senza, salendo in auto col brano in pausa il primo
          tasto andava a Spotify e lo faceva ripartire. Non serve essere la sessione dei
          tasti media di Android: Android Auto non la guarda.
        - Da sapere: finche' e' acceso la scheda musica di Android Auto mostra OpenBoxAuto, col
          brano e «artista · Spotify», al posto dell'app che suona.
          Si rimette prima anche ogni volta che OpenBoxAuto torna sullo schermo: aprendo Spotify
          in Android Auto i tasti passano a Spotify.
        - Spostamento e avanti/indietro veloce non si copiano dalle app che sanno cambiare brano:
          con quelli Android Auto mostra «±10 secondi» al posto di brano precedente e successivo.
        - Registro: «Volante: sorgente «OpenBoxAuto» davanti a ...», «Volante: riquadro destro»,
          «Volante: pagina 2 di 2», «Volante: pressione lunga». Prove: `keycode media_next` nella
          console del DHU; la pressione lunga, che la console non ha, con
          `DebugWheelActivity --es key next --ei hold 900`.
        - Provato il 23/12 sul Pixel 7 col DHU e Spotify, in riproduzione e in pausa: riquadri,
          pagine, scorrimento, play e pausa, pulsanti sullo schermo. La pressione lunga e' provata
          solo col tasto simulato: resta da vedere come la manda un'auto vera.
      - **Giorno e notte automatici** («Sfondo e tema dell'auto» → «Giorno/notte»,
        `CarTheme.applyNight`): «Automatico (auto)», «Automatico (alba/tramonto)», «Sempre giorno»,
        «Sempre notte». Prende il posto dell'interruttore «Sfondo scuro di notte», che scuriva solo
        lo sfondo (chi l'aveva spento si ritrova «Sempre giorno»).
        - Di notte **un filtro di colore su tutta la schermata**: colori meno saturi, piu' bassi e
          piu' caldi, il bianco pieno diventa 189/178/153; sopra sfondi e immagini anche un velo
          nero al 50%. Vale per cruscotto, griglia delle app, meteo, cruscotto OBD, dock.
        - Il passaggio dura 2,5 s e **non ricrea il cruscotto**: cambia solo il colore dello strato
          (sfuma anche con le animazioni di Android spente).
        - «Auto» e' `CarContext.isDarkMode` (fari, sensore o impostazione di Android Auto: decide
          l'auto). «Alba/tramonto» calcola l'altezza del sole dall'ultima posizione nota
          (`car/SunPosition.kt`, senza rete), ogni minuto; senza posizione segue l'auto.
        - **Le app nei riquadri non si scuriscono**: Maps e gli altri navigatori hanno gia' il loro
          tema notte, e scurirli due volte li renderebbe illeggibili.
        - Prova (build di debug): `am start -n dev.openboxauto/.DebugThemeActivity --es daynight
          car|sun|day|night`, oppure `--ez carnight true|false` per fingere il segnale dell'auto.
      - **Sfondi rifatti e divisi in categorie**: 25 disegnati nel codice, sempre senza immagini da
        scaricare. Paesaggi (7), Cielo e spazio (3), Citta' e strada (3), Astratti (7), Animati (5);
        in piu' «Le tue foto», ora la prima categoria, e le sfumature. I dieci di prima sono
        ridisegnati e tengono il loro id; «Prisma» (l'arcobaleno) e' diventato «Cristalli».
        - `car/SceneKit.kt` gli attrezzi (rumore frattale, terreni illuminati, nuvole, acqua,
          riflessi), `car/SceneArt.kt` i fermi, `car/LiveScenes.kt` gli animati, `car/CarScenes.kt`
          l'elenco. Si preparano su un thread a parte; intanto si vede il colore dello sfondo.
        - **Animati** (aurora, mare di luna, lucciole, colori vivi, nastri di luce): 20 fotogrammi al
          secondo, lenti e senza lampi; fermi se la schermata non si vede, anche quando
          Android Auto mostra un'altra app (`CarScreen`). Si muovono anche con le animazioni
          di Android spente. Sfocati ai lati delle app in verticale restano fermi.
        - Lato massimo di un disegno 1920 px, poi si allarga: sullo schermo da 15,4" della Geely e
          coi riquadri a risoluzione tripla a piena misura servirebbero anche 30 MB.
        - Provato il 23/12 sul Pixel 7 col DHU (800x400): `daynight` dalla console, passaggio in
          circa 2,3 s nei due versi; cruscotto, griglia, meteo, OBD e dock di notte; le quattro
          scelte. Gli animati costano fino a una decina di punti di un core in piu' di uno sfondo
          fermo; con un'altra app davanti i disegni passano da 82 a 5 in 5 s. Sul PC: formati
          1920x1080, meta' schermo e verticale, pagina del telefono. Non ancora provati: in auto,
          l'alba e il tramonto dal vivo, la pagina del telefono sul Pixel (era bloccato).
      - **Scheda Consumi** (`obd/Fuel.kt`, `car/FuelCard.kt`, `strings_fuel.xml`, id `fuel`,
        spenta di base): consumo istantaneo e medio del viaggio, litri usati, autonomia e costo,
        dall'adattatore OBD. Il consumo viene dalla fonte migliore che l'auto da': quello
        dichiarato (PID 5E), se no il flusso d'aria (MAF, 10) diviso per il rapporto
        stechiometrico e la densita' del carburante, se no pressione, giri e temperatura
        dell'aria (0B, 0C, 0F) con la cilindrata del garage e un riempimento dell'85%. Lambda
        (44) si applica se c'e': **un gasolio che non da' ne' consumo ne' lambda risulta piu'
        alto del vero**, perche' brucia con aria in eccesso. Carburante dal garage o dal PID 51.
        - **Garage**: per ogni auto anche carburante, capacita' del serbatoio (serve per
          l'autonomia: livello 2F x capacita' / media) e cilindrata.
        - **Viaggio dei consumi** (`FuelTrip`): lo conta `MotionMonitor` per tutta la sessione,
          anche a scheda nascosta, con i chilometri della scheda Viaggio; i PID del consumo si
          leggono solo con la scheda accesa. Riparte a ogni collegamento o solo a mano.
          Autonomia con la media del viaggio dopo 3 km, prima con quella dei viaggi vecchi.
        - **Stili**: Numeri, Barra istantanea, Grafico del viaggio (al piu' 48 intervalli, che si
          uniscono a due a due: c'e' sempre tutto il viaggio), con anteprime animate.
        - **Configura** sulla scheda: stile, prezzo, unita' (l/100 km, km/l, mpg, o secondo il
          paese), azzeramento; sul telefono anche garage e adattatore. Prezzo salvato al litro.
        - **Prezzo dai dati aperti del MIMIT** (`obd/FuelPrices.kt`; Fonte: MIMIT, licenza IODL
          2.0; solo Italia): acceso di base ma scarica solo con la scheda in vista, senza un
          prezzo a mano (che vince sempre) e con l'ultima posizione nota in Italia. Mediana di
          benzina e gasolio al self entro 10 km, o 25 km con meno di 3 distributori; il GPL anche
          servito, perche' il self quasi non esiste. Fuori i prezzi comunicati piu' di 8 giorni
          prima dell'estrazione (l'obbligo e' settimanale) e quelli assurdi (benzina e gasolio
          fuori da 1-3,5 €, GPL da 0,4-2 €). La scheda scrive il giorno dei dati accanto a
          «Costo»; senza rete vale l'ultimo prezzo trovato.
          La posizione non esce dal telefono: si scaricano i due file nazionali interi (7,5 MB, il
          server non comprime), letti a righe; restano mediana, giorno, numero di distributori e,
          dalla 0.23.0, una copia ridotta di tutta Italia per la scheda Distributori. Una volta al giorno; su rete a consumo solo se il prezzo ha piu'
          di 3 giorni; dopo un errore si riprova dopo un'ora. Se separatore o intestazione
          cambiano (il 10/02/2026 da «;» a «|») il download fallisce e resta il prezzo vecchio.
          Prova: `DebugObdActivity --es mimit_at 45.46,9.19` scrive le mediane nel registro.
        - Chiavi: `fuel_style`, `fuel_price`, `fuel_unit`, `fuel_reset`, `fuel_mimit`;
          `fuel_trip`, `fuel_avg`, `fuel_mimit_data` e `fuel_mimit_next` sono stato e restano
          fuori dal backup.
        - Provato il 23/12 sul DHU col Pixel 7 e il simulatore: i tre stili, tutti i metodi di
          calcolo, i messaggi senza dati e senza adattatore, menu e anteprime; le mediane MIMIT
          coincidono con quelle calcolate a parte sugli stessi file. Provati anche la sezione Consumi
          del garage, l'azzeramento (a mano e a ogni collegamento), km/l, mpg USA e mpg UK nei tre
          stili e il prezzo a mano al gallone. Non ancora in auto.
        - Da fermi in l/h con un decimale, in gal/h con due (al minimo sono circa 0,2 gal/h).
        - Le barre del grafico seguono sempre i l/100 km: barra alta = si consuma di piu', anche in
          km/l e mpg (scelta voluta).
        - Prove: `DebugObdActivity --es source sim --ez fuel_card true --ei tank 50
          --es fuel_price 1.85`; con `--es pids` si tolgono i PID per provare gli altri metodi.
      - **Schede ferme quando l'auto mostra altro** (`car/CarScreen.kt`): con un'altra app di
        Android Auto davanti i display dei riquadri restano accesi (le app aperte non devono
        chiudersi), quindi per Android il cruscotto era sempre visibile e si ridisegnava a vuoto,
        circa 30 volte al secondo. Ora `SurfaceRenderer` segnala quando la superficie arriva e se
        ne va: `IconClock`, che muove le icone e le schede animate, si ferma e riparte al ritorno;
        numeri e lancette saltano al valore nuovo senza scorrere. Si ferma solo il disegno: dati,
        posizione, OBD e musica continuano, e la dashboard sul telefono non cambia. Chi aggiunge
        una scheda animata usa `IconClock`, o chiede a `CarScreen.hides(view)`.
        - Misurato il 23/12 sul Pixel 7 col DHU, Spotify davanti: da 154 a 5-7 fotogrammi in 5 s e
          da circa 22% a 2-3% di un core, anche con uno sfondo animato; al ritorno di nuovo 156.
          Con l'adattatore OBD collegato e in marcia non e' ancora stato misurato.
      - **Seconda riga del cruscotto non piu' tagliata** (`car/CarDashboardActivity.kt`): con
        poche schede e le righe automatiche, riaprendosi (app aggiornata, servizio riavviato) il
        cruscotto poteva restare con la seconda riga alta pochi pixel. Quando cambia l'altezza del
        riquadro ora si rimisura la griglia (o le pagine), non il suo contenitore: vedi
        `bug_risolti.md`. Provato il 23/12 sul Pixel 7 col DHU: quattro riavvii di fila con
        quattro schede; con 14 schede, 3 righe fisse e a pagine come prima.
        - Provati anche, una volta ciascuno, schermo diviso e barra di modifica, a scorrimento e a
          pagine: diviso 5:5, 7:3 e 3:7, modifica accesa e spenta a schermo intero e nel riquadro
          sinistro, riavvio del servizio a schermo diviso, ritorno a schermo intero; a pagine
          anche 14 schede a 5:5 (prime due pagine). Righe sempre intere.
      - **Avvisi OBD alla guida** (`obd/ObdAlerts.kt`, `obd/ObdAlertEngine.kt`,
        `strings_obd_alerts.xml`; «Adattatore OBD» → «Avvisi alla guida», accesi di base): una
        striscia in alto sopra qualsiasi riquadro, la stessa dei messaggi (`car/MessageBanner.kt`),
        col valore in grande. Dice il valore letto, non cosa e' guasto. Tocco: cruscotto OBD nel
        riquadro attivo.
        - **Quali e da quando** (soglie modificabili, ogni avviso si spegne): temperatura motore
          da 110 °C, per 8 s; tensione da 11,8 V in giu' a motore spento, per 30 s, e da 12,0 V a
          motore acceso, per 20 s (gli alternatori «intelligenti» scendono a 12,4 V anche se vanno
          bene); tensione da 15,2 V in su, per 15 s; carburante dal 10%, per un minuto intero
          (il galleggiante oscilla in curva); codice guasto nuovo o spia motore appena accesa.
        - **Niente falsi allarmi**: servono almeno 3 letture vere (5 per il carburante); dopo un
          avviso si tace finche' il valore non rientra con un margine (7 °C, 0,4 V, 8%). Solo la
          temperatura, se resta alta, si ricorda ogni 5 minuti. Si ignorano i valori impossibili
          (0 V, sonda staccata, galleggiante a zero secco) e la tensione nei 15 s dopo
          l'avviamento o lo spegnimento.
        - **Codici**: si confrontano con quelli gia' visti per l'auto in uso del garage
          (`obd_seen_faults_<id>`, stato, fuori dal backup). Un codice si dimentica solo quando la
          centralina dice di non averne piu': se torna, avvisa di nuovo.
        - **Letture lente** (`Obd.Watch`): durante la sessione dell'auto, anche senza la scheda OBD,
          un gruppo ogni 2 s a turno (liquido ogni 4 s, tensione coi giri e carburante ogni 8), la
          spia ogni 30 s, i codici solo se la spia o il loro numero cambia e comunque ogni 5
          minuti. Tutto in sola lettura.
        - **Colori e avvisi concordano**: scheda OBD, cruscotto e barra TEMP di K.I.T.T. usano le
          stesse soglie (`ObdLimits.level`); prima il liquido era rosso a 105 °C sulla scheda e a
          112 sul cruscotto.
        - **Suono** nelle casse dell'auto (`KittSfx`, come la voce di un navigatore), quattro note
          per i gravi e due per gli altri; si spegne a parte.
        - Un avviso dell'auto passa davanti a un messaggio, che si vede dopo; uno grave davanti a
          uno che non lo e'. Con un'altra app di Android Auto davanti (Maps, Spotify) la striscia
          non si puo' disegnare: il suono parte subito e l'avviso compare tornando a OpenBoxAuto,
          se sono passati meno di 5 minuti.
        - Test unitari, i primi del progetto: `.\build.ps1 testDebugUnitTest`.
        - Prova: `DebugObdActivity --es source sim --es force "05=113,42=11.5,2F=8,0C=0"` (liquido,
          tensione, carburante, giri), `--es codes "P0420,P0301"`, `--ez mil true`,
          `--es tap "400,60"` (tocco sullo schermo dell'auto).
        - Provato il 23/12 col simulatore sul Pixel 7 bloccato e il DHU: ogni avviso sui valori e
          sui codici, sopra YouTube e a schermo diviso, il tocco, un messaggio in attesa, lo
          spegnimento di un avviso, codici gia' visti dopo un riavvio, Spotify di Android Auto
          davanti, il rosso che passa davanti all'ambra, la sola spia. Non ancora in auto, ne' con
          un adattatore vero.
      - **Diagnosi OBD completa** (`obd/ObdDiag.kt` dati e decodificatori, `obd/ObdDiagInfo.kt`
        nomi, `obd/ObdDiagView.kt` pagina, `strings_obd_diag.xml`): nella seconda pagina del
        cruscotto OBD e in «Valori e codici di errore» sul telefono. Standard SAE J1979:
        - codici **memorizzati** (mode 03), **in attesa** (07) e **permanenti** (0A);
        - **dati salvati al momento del guasto** (mode 02, frame 00) col codice che li ha causati;
        - **controlli sulle emissioni** completati o no, dalla cancellazione (PID 01) e nel viaggio
          (PID 41), diversi fra benzina e diesel. «Completato» vuol dire eseguito, non superato, e la
          pagina non promette niente sulla revisione;
        - **test interni** (mode 06, solo CAN), col pulsante perche' e' la lettura piu' lunga:
          valore, limiti ed esito; fuori limite in cima. Prove e unita' del costruttore restano col
          loro numero. Valore e limiti tutti a zero = prova non ancora eseguita.
        - «Lettura non prevista» (`Outcome.UNSUPPORTED`: rifiuto 7F, o silenzio su CAN) e' diverso da
          «Nessun codice»; fuori dal CAN il silenzio e' ambiguo e lo si dice (`NO_ANSWER`).
        - **Sola lettura**: `Elm327.ReadOnly` ammette in piu' solo `02xx00`, `07`, `0A`, `06xx` e `ATH1`. Il
          mode 04 resta solo in `clearDtcs()`; il suo avviso ora dice che si azzerano anche i
          controlli e i dati del guasto, e che i permanenti restano.
        - Si legge solo aprendo la pagina ad auto ferma (`Obd.requestDiagnosis()`), non col
          cruscotto; fra una richiesta e l'altra, ogni 400 ms, si rileggono velocita' e giri. In
          marcia (da 5 km/h) solo spia e codici memorizzati.
        - **Chi ha risposto**: solo durante la diagnosi l'adattatore stampa le intestazioni (`ATH1`,
          aggiunto alla lista chiusa: cambia come l'adattatore scrive le risposte, non arriva
          all'auto; `ATSH` e simili restano fuori). Senza, i frame di due centraline con risposte
          lunghe si intreccerebbero senza poterli separare. `Elm327.diagnosis` torna ad `ATH0` in un
          finally anche con un errore, e se l'adattatore non lo conferma si rifa' il collegamento;
          velocita' e giri in mezzo passano da `Elm327.plain`, che le spegne prima. La centralina
          si scrive solo se ne rispondono piu' d'una. Coi cloni che rifiutano `ATH1` si legge
          senza: le risposte che non si possono separare sono «non riuscite», mai codici sbagliati.
        - `Obd.State.diag` (`Diagnosis`) e' solo dati, riusabile per un futuro rapporto.
        - Test unitari: `app/src/test/.../ObdDiagTest.kt`.
        - Prove senza auto: `DebugObdActivity --es source sim --ez parked true --es diag
          faults|clean|unsupported|diesel|multi|mixed|clone|can29|kline|iso` (`obd/SimulatedDiag.kt`).
        - Provato il 23/12 col simulatore sul Pixel 7 bloccato e il DHU: guasti, auto senza le
          letture nuove, due centraline, diesel, clone senza `ATH1`, CAN a 29 bit e K-line; test
          interni ed elenco intero; cancellazione con le due conferme (il permanente resta, i
          controlli ripartono da capo); in marcia restano spia e codici; schermo diviso, finestra
          «Valori e codici di errore», tedesco. Diagnosi in circa 2 s, test interni in 1,4 s: tempi
          del simulatore, non di un'auto. Gli altri casi (`clean`, `mixed`, `iso`) solo nei test
          unitari. Non ancora provata su un'auto.
        - **Da guardare sull'auto vera**, ad auto ferma e quadro acceso: quali parti dicono «non
          prevista»; se i controlli corrispondono a un altro lettore; quante prove danno i test
          interni e in quanto tempo (nel registro «OBD: diagnosi in … ms» e «OBD: test interni in
          … ms»); se le lancette restano fluide mentre legge. Non serve cancellare niente.
      - **Tasti veri nello stile K.I.T.T.** (`car/KittPanel.kt`, agganci in `ObdClusterView`,
        `CarObdActivity` e `SurfaceRenderer`): prima si accendevano e basta, ora ognuno fa qualcosa.
        Cio' che dice la voce compare anche nella riga in basso; un dato che l'auto non da' si dice
        che manca, non si inventa.
        - **A sinistra i dati**, con la luce accesa se va bene, lampeggiante se c'e' da guardare,
          spenta se il dato non c'e' (soglie degli avvisi OBD): ALT tensione (PID 42); OIL PRESS
          scadenza del tagliando dal garage, perche' la pressione dell'olio non e' fra i dati OBD
          standard; OIL TEMP olio (5C) o, se manca, il liquido, dicendolo; EGT catalizzatore (3C);
          FUEL livello, autonomia, consumo medio e costo del viaggio; P1 apre l'app scelta nelle
          impostazioni OBD, «Tasti K.I.T.T.».
        - **A destra le azioni**: AUX app musicale predefinita, SAT COMM assistente AI, SCAN legge i
          codici di errore (mode 03) e dice quanti sono, RADAR navigatore nell'altro riquadro (non
          ha dati sugli autovelox), TURBO BOOST pressione del turbo adesso e massima da quando il
          cruscotto e' aperto (collettore 0B meno aria esterna 33). EJECT resta di scena.
        - **Radio**: AM brano precedente, FM play/pausa (acceso se suona), CB comando vocale.
        - **Modi**: AUTO CRUISE divide lo schermo e avvia il navigatore verso Casa (se una
          navigazione e' gia' in corso la mostra e basta; se il navigatore non ha il permesso di
          posizione lo dice, perche' Maps si apre ma non parte e non spiega niente), NORMAL CRUISE schermo intero, PURSUIT
          solo velocita' e giri, grandi, senza gli avvisi dei messaggi (quelli dei guasti restano).
          Cambiano solo lo schermo, mai la guida: la voce ora dice «Navigazione attiva».
        - Sulla dashboard del telefono le app si aprono sul telefono; CB e' solo per l'auto. Nelle
          anteprime degli stili i tasti restano disegnati.
        - Prova (build di debug): `DebugObdActivity --es source sim --ez dash true` apre il
          cruscotto del telefono; con `--es pids 0C,0D,05` un'auto che da' pochi dati.
        - Provato il 23/12 col simulatore. Sul DHU col Pixel 7 (Android 17, telefono bloccato), a
          schermo intero: FM e AM con Spotify, OIL PRESS, FUEL, TURBO BOOST, SCAN, RADAR, AUX, SAT
          COMM, P1, CB («Ti ascolto…», nessun comando detto). AUTO CRUISE con Waze (indicazioni
          partite) e con Maps senza posizione (avviso); NORMAL CRUISE anche dal riquadro destro;
          in PURSUIT un messaggio non si vede e l'avviso di temperatura si'. Sulla dashboard del
          telefono del Realme (Android 11) i tasti dei dati, anche con un'auto che ne da' pochi, e
          la scelta di P1.
        - **Non provato**: su un'auto vera; AUTO CRUISE con Maps che ha la posizione; come si
          sentono le frasi della voce (dalle prove si vede solo la riga in basso).
    - **0.23.0** (23/12/2026; diario dei viaggi, scheda Distributori, storico della batteria,
      registrazioni OBD, avvisi degli autovelox fissi, adattatori OBD Wi-Fi; provata col simulatore
      OBD e il DHU, le novita' non ancora in auto):
      - **Adattatori OBD Wi-Fi** (`obd/ObdWifi.kt`, `ObdWifiDialog.kt`): in Adattatore OBD →
        «Adattatore Wi-Fi…» si scrivono indirizzo e porta (di base `192.168.0.10:35000`) e «Salva e
        prova» dice passo per passo se rispondono rete, adattatore e auto, e cosa fare se no. Sola
        lettura, ricollegamento e scollegamento come per il Bluetooth.
        - Si lega alla rete dell'adattatore solo quel socket: il resto del telefono resta sulla rete
          scelta da Android. Ci si collega solo se l'indirizzo e' nella sottorete di un Wi-Fi
          collegato, cosi' su un altro Wi-Fi non si bussa a un apparecchio di altri.
        - Cosa va insieme: con un adattatore Wi-Fi conviene **Android Auto col cavo**, perche' anche
          quello senza fili usa il Wi-Fi e di solito un telefono sta su una rete sola. Il servizio di
          OpenBoxAuto per partire vuole un Wi-Fi gia' autorizzato: va avviato prima di passare
          all'adattatore; una volta partito regge anche senza. Queste combinazioni NON sono provate.
        - Provato il 23/12 sul Realme X2 Pro (Android 11) attraverso la rete Wi-Fi con un ELM327 finto
          sul PC (`tools/elm327_finto.py`): valori, telaio, risposte un byte per volta, adattatore che
          chiude (ricollegato in 2 s), cambio di adattatore, rete sbagliata, nessuno in ascolto, quadro
          spento. Test: `ObdWifiTest`.
        - **Manca la prova con un adattatore vero**, e con una rete senza Internet: che gli altri dati
          restino sul mobile e' come funziona Android, non l'abbiamo misurato. Testi controllati sul
          telefono solo in italiano.
      - **Piu' test automatici** (da 44 a 97) su consumi e prezzi, backup, tasti del volante e
        protocollo ELM327; girano sul PC (`.\build.ps1 testDebugUnitTest`) e su GitHub a ogni push
        (`build.yml`). Preferenze, orologio e adattatore sono finti (`app/src/test`). Cinque difetti
        corretti, in `bug_risolti.md`. NON coperti: quello che disegna, il Bluetooth e i comandi
        che arrivano davvero da Android Auto.
      - **Pagina GitHub per chi scarica l'app**: note di versione scritte a mano
        (`docs/releases/`, usate da `release.yml`), moduli per problemi e richieste
        (`.github/ISSUE_TEMPLATE/`) con l'avviso di togliere i dati personali dal registro, sezioni
        «Installazione» e «Provato con». Corrette nel README inglese frasi non vere: i video in
        marcia sono visibili di base, l'indirizzo del parcheggio lo cerca il servizio di Android. I
        passi nuovi di `release.yml` sono provati sul PC e con l'avvio a mano su GitHub; la
        pubblicazione vera si vedra' col prossimo tag.
      - **Testi dell'app corretti**: senza rete «Cerca aggiornamenti» dice che il controllo non e'
        riuscito, non che manca la release; la riga «Apri la dashboard» spiega il collegamento
        (icona dell'app tenuta premuta) al posto della vecchia icona «OpenBox Dashboard». Compilato,
        NON guardato su un telefono.
      - **Scheda Distributori** (`obd/FuelStations.kt` calcolo, `obd/FuelStops.kt`,
        `car/FuelStopsCard.kt`, `strings_stations.xml`, id `stations`, spenta di base, solo
        Italia): da 3 a 5 distributori fra i piu' convenienti per il carburante dell'auto in uso,
        con prezzo, insegna, self o servito, giorno del prezzo e distanza **in linea d'aria** (lo
        scrive la scheda). Un tocco apre il navigatore scelto (Maps o Waze) verso le coordinate
        del distributore. Configura: ordine per prezzo o per distanza, raggio 5, 10, 20 o 50 km,
        e sul telefono il carburante nel garage.
        - **Dati**: lo stesso scaricamento dei prezzi MIMIT della scheda Consumi, una volta sola
          per tutte e due e con le stesse regole (una volta al giorno, ogni 3 giorni su rete a
          consumo, un'ora dopo un errore). Anche su rete a consumo la prima volta si scarica
          subito. Sul telefono resta una copia ridotta di tutta Italia (`mimit_stations.gz`, fuori
          dal backup): non dice dove si e', e spostandosi l'elenco cambia senza rete.
        - **Carburante** dal garage o dal PID 51; se nessuno lo dice la scheda lo chiede, non
          suppone benzina. Lo stesso per permesso, posizione (non piu' vecchia di un'ora), rete,
          e fuori dall'Italia.
        - **Prezzi vecchi**: oltre 8 giorni (l'obbligo e' settimanale) il prezzo e' spento, il suo
          tempo in ambra e nell'ordine per prezzo va in fondo; oltre 30 giorni non si mostra.
          L'eta' si conta da oggi, non dal giorno dei dati. Fuori anche i prezzi sotto l'85% della
          mediana della zona: sono errori di chi li comunica e sarebbero sempre i primi. Le
          stazioni in autostrada sono segnate.
        - **Avviso del carburante basso**: con la scheda accesa la seconda riga propone il piu'
          vicino fra quelli non piu' cari della mediana (prezzo fresco, non in autostrada, almeno
          entro 10 km) e il tocco ci porta. Se non c'e', o a scheda spenta, il tocco apre il
          cruscotto OBD come prima. Soglie e regole degli avvisi non cambiano.
        - Chiavi: `stations_order`, `stations_radius`. Prove: `DebugObdActivity --es at 45.46,9.19`
          (posizione inventata), `--ez stations_card true`, `--es stations_order distance`,
          `--ei stations_radius 20`. Test: `FuelStationsTest`.
        - **Colonnine di OpenStreetMap** (0.40.0; `obd/Chargers.kt`, elenchi in `data/chargers/`, `ChargersTest`): con una plug-in
          nel garage la scheda ha benzina e colonnine, con un'elettrica solo le colonnine; il menu le accende sempre o mai. Gli
          elenchi di Italia, Francia e Spagna li fa `tools/chargers.py` e GitHub li rifa' il 3 di ogni mese (`chargers.yml`); il
          telefono scarica quello del paese una volta alla settimana in Wi-Fi e la posizione non esce. AC o DC, potenza e prezzo al
          kWh solo se OSM li dice: in Italia il tipo c'e' per 1.655 posti su 7.296, il prezzo per 86. Ordine: distanza, con 2 km in
          piu' a chi non dice il tipo; prezzo spento dopo un anno. Il GSE raccoglie le tariffe ma sul suo sito le
          tiene spente (`SHOW_TARIFFS` in config.json), e non le da' a chi chiede.
        - **Listini dei gestori** (`obd/ChargerPrices.kt`, `data/chargers/prices_IT.tsv`, `tools/charger_prices.py`): GitHub li
          rilegge ogni giorno (`charger-prices.yml`) da Enel, Plenitude, Neogy, Electrip e Powy; per gli altri vale il prezzo con l'app
          Enel On Your Way. L'app li scarica una volta al giorno e li abbina per nome: 4.319 posti su 7.296. Segnati «~» e «listino»; vince il
          prezzo di OSM se c'e' ed e' recente; spenti dopo 60 giorni. Se un sito cambia, restano le sue tariffe di prima e il processo
          fallisce, cosi' GitHub avvisa. Plenitude vieta di estrarre la sua banca dati: si leggono solo i tre prezzi pubblicati,
          mai l'elenco delle colonnine. OpenCarScan legge lo stesso file. Visti sul Realme (Milano, posizione inventata); non in auto.
          Viste sul Realme con posizioni inventate (Italia e Francia), tocco e menu compresi, e col Pixel sul DHU; non in auto.
        - Provato il 23/12 sul DHU col Pixel 7, dati veri e posizione inventata: elenco per prezzo e
          per distanza (gli stessi distributori calcolati a parte sugli stessi file), prezzo
          vecchio, menu, i messaggi senza carburante, con un carburante senza prezzi, fuori
          dall'Italia e senza distributori nel raggio; l'avviso del carburante col simulatore OBD
          e il suo tocco (Maps riceve le coordinate giuste, ma su quel telefono non ha il permesso
          di posizione). Sulla dashboard del telefono del Realme (Android 11): scaricamento, elenco,
          tocco che fa partire la navigazione in Maps, scelta del carburante nel garage; lo stesso
          indirizzo in Waze fa partire il percorso. **Non provato**: in auto, senza rete, con una
          rete a consumo.

          <img src="docs/screenshots/fuel-stations.png" alt="Scheda Distributori: cinque distributori con prezzo, insegna, self o servito, giorno del prezzo e distanza in linea d'aria" width="237">
      - **Batteria dell'auto nel tempo** (`obd/BatteryTracker.kt`, `obd/BatteryHistory.kt`,
        `BatteryHistoryActivity`; accesa di base, si apre dalla configurazione OBD e da ogni auto del
        garage). A ogni accensione conserva la tensione, con un grafico giorno per giorno, la tendenza
        e l'elenco delle accensioni. Cosa si riesce a cogliere davvero:
        - **A riposo**: solo se il telefono si collega all'adattatore prima dell'avviamento. Vale una
          lettura a motore fermo seguita da un'altra a zero giri (se no potrebbe essere gia' il
          motorino), dopo almeno 4 ore dall'ultima volta che l'app ha visto il motore acceso. Start
          e stop, soste brevi e ibride che caricano gia' a motore spento (da 13,2 V) non contano.
        - **All'avviamento**: il calo dura meno di un secondo e si legge circa una volta al secondo,
          quindi la minima vera **non si puo' misurare**. Se una lettura ci cade dentro si vede fra le
          accensioni come «vista», con l'avvertenza; non entra nel grafico ne' nella tendenza.
        - **In carica**: valore di mezzo a motore acceso, da 30 secondi dopo l'accensione.
        - Fonte: PID 42 (centralina) o, se l'auto non lo da', `ATRV` (tensione sulla presa OBD, a passi
          di 0,1 V), che si legge anche a ogni collegamento e col quadro spento. Mai mescolate nella
          stessa linea. `ATRV` e' entrato nell'elenco dei comandi ammessi: legge e basta.
        - Tendenza prudente: «scende da N giorni» con almeno 5 giorni misurati in una settimana o piu',
          quasi tutti in discesa e un calo di almeno 0,15 V; dice anche cos'altro la abbassa.
        - Prima dell'avviamento giri e tensione si leggono a ogni giro, poi col passo degli avvisi.
      - **Registrazioni OBD** (`obd/ObdRecorder.kt`, `obd/ObdRecFile.kt`, `ObdRecordingsActivity`):
        a mano o a ogni viaggio (spenta di base), i valori letti con il loro orario.
        - Scrive cio' che si legge gia'; gli altri valori si chiedono a turno solo nel tempo che avanza
          in ogni giro, e mai col cruscotto a lancette aperto. Conti e scritture su un thread a parte.
        - File compatto (circa 4 byte per valore, 50-100 KB all'ora), leggibile anche se l'app viene
          chiusa a meta'. Limite di spazio a scelta (100 MB): oltre, si cancellano le piu' vecchie non
          segnate «da tenere»; la regola e' scritta nella schermata.
        - Grafico scorrevole con fino a quattro valori sovrapposti, ognuno nella sua scala; i codici
          guasto comparsi sono righe verticali. CSV per Excel italiano (punto e virgola, virgola
          decimale). Nel file ci sono solo orario, valori e codici.
        - **0-100** calcolato a registrazione finita, solo se c'e', con l'errore: velocita' arrotondata
          a 1 km/h e letta circa ogni secondo vogliono dire 1-2 secondi in piu' o in meno; col
          cruscotto a lancette aperto le letture sono piu' fitte e l'errore cala.
        - Lo storico resta sul telefono, fuori dal file della configurazione. I dati del simulatore
          stanno in una cartella a parte (`obd_history/sim`) e non toccano quelli dell'auto vera.
          Anche il suo telaio inventato resta fuori dal garage: per provare il garage si scrive a mano.
        - Prove (build di debug), `DebugObdActivity`: `--ez start true` auto finta che si avvia dopo 25 s,
          `--ei battery_days 40`, `--ez history true`, `--ez recordings true`, `--es rec start|stop`,
          `--ez rec_last true`.
        - Provato il 2026-12-23 col simulatore sul Realme X2 Pro: avviamento (12,20 V a riposo, una
          lettura a 9,60 V col motorino), 40 giorni finti con l'avviso del calo, registrazione avviata e
          fermata, grafico con quattro valori e cursore, codice comparso a meta' (segnato dopo 26 s),
          0-100, «da tenere», CSV salvato e controllato, scheda dell'auto.
          Sul Pixel 7 con il DHU: registrazione partita da sola con la sessione, tensione a riposo e in
          carica, cruscotto a lancette aperto durante la registrazione (circa 3 letture al secondo, il
          tempo che serve ai valori chiesti), file ancora leggibile dopo la chiusura forzata dell'app.
          Con le lancette aperte la lettura durante il motorino non c'e' stata: resta «non misurata».
          NON provato: l'auto vera (tensioni, avviamento, 0-100, consumo di spazio), lo zoom con due
          dita e lo scorrimento del grafico, la pulizia automatica a limite raggiunto (solo test unitari).
      - **Avvisi degli autovelox fissi** (`cams/`, `strings_cams.xml`, dati in `data/speedcams/`), **spenti
        di base**: una striscia sopra qualsiasi app, col cartello del limite e la distanza che scende.
        - **Dati**: `highway=speed_camera` e relazioni `enforcement` (velocita' e velocita' media) di
          OpenStreetMap, © OpenStreetMap contributors, licenza ODbL. Incompleti e a volte vecchi: l'app lo
          dice prima di accendere. In Italia 5396 postazioni il 23/12/2026, 4378 col limite.
        - **Da dove**: i telefoni non interrogano Overpass, le cui regole sconsigliano di usare i server
          pubblici come sorgente di un'app. Lo fa `tools/speedcams.py` (una richiesta per paese) e l'app
          scarica l'elenco del paese intero dal repository, circa 50 KB per l'Italia: la posizione non esce
          mai. Una volta alla settimana e in Wi-Fi; la prima volta su qualsiasi rete. La data mostrata e'
          quella dei dati di OpenStreetMap. **Gli elenchi li rifa' GitHub il 2 di
          ogni mese** (`.github/workflows/speedcams.yml`, commit su main); a mano con Actions → Elenchi
          autovelox, o `python tools/speedcams.py --all` (circa 10 minuti) e commit. Un elenco piu' vecchio,
          rovinato o con oltre il 30% di postazioni in meno non sostituisce quello pubblicato: l'esecuzione
          finisce in errore, si guarda e se e' giusto si usa `--force`.
        - **Senso di marcia**: dalla relazione (`from`, `to`), se no dalla strada accanto (a senso unico: il
          suo verso; se no i due sensi). Il tag `direction` da solo non basta: e' dove guarda la telecamera
          e nelle relazioni italiane coincide col senso di marcia in 84 casi ed e' opposto in 45, quindi
          dice solo quale strada. Risultato in Italia: 1569 con un senso preciso, 3826 nei due sensi.
        - **Quando avvisa** (`SpeedCamEngine`): circa 22 secondi prima (300 m a 50 km/h, 800 m a 130), se la
          postazione e' davanti e il senso e' il nostro. Un avviso solo per posto (pali entro 150 m); si ripete
          dopo 3 minuti e 2 km di distanza. Limite sconosciuto: «limite non segnato».
        - **Precedenza**: un avviso di guasto lo interrompe subito, anche nel suono; l'autovelox torna se e'
          ancora davanti. I messaggi aspettano. In PURSUIT resta.
        - **Tasto RADAR** (K.I.T.T.): acceso con gli avvisi attivi, lampeggia vicino a un autovelox; premuto
          dice distanza e limite del prossimo entro 3 km e apre il navigatore accanto. Con gli avvisi spenti
          apre solo il navigatore e la luce resta spenta (prima diceva se una navigazione era in corso).
        - **Paesi** (`SpeedCamCountries`, fonti viste il 23/12/2026): elenchi per i 16 paesi in cui risultano
          permessi (automobile club OeAMTC). Sospesi se la rete dell'operatore dice Germania (§ 23 StVO,
          testo letto), Svizzera, Liechtenstein, Francia, Bosnia, Bielorussia, Cipro, Irlanda, Macedonia del
          Nord, Slovacchia, Turchia (fonti secondarie; dove non concordano si sospende). Italia: l'art. 45
          comma 9-bis vieta i dispositivi che segnalano i rilevatori, ma la circolare del Ministero
          dell'Interno del 6/7/2007 ne esclude i navigatori con posizioni registrate prima.
        - Prova: `DebugCameraActivity --ei kmh 70` (percorso e postazioni inventati nell'oceano;
          `--es iso CH` rete di un altro paese, `--ez back true` ritorno, `--ez stop true` fine).
        - Test unitari: distanza, direzione, ripetizioni, file (`SpeedCamEngineTest`), precedenza sulla
          striscia (`BannerPriorityTest`), lettura di tutti gli elenchi pubblicati. Ripercorrendo sul PC 1500
          tratti di strada italiani di OpenStreetMap con le stesse regole: avvisato il 98% dei passaggi
          attesi, circa 100 avvisi su 1800 per postazioni di fianco e non su quella strada.
        - Provato il 23/12 col percorso finto sul Pixel 7 bloccato e il DHU: avviso col limite e senza, silenzio
          per il senso opposto e la strada che incrocia, distanza che scende, avviso del liquido caldo che
          lo interrompe e autovelox che torna, PURSUIT, RADAR (luce, lampeggio, distanza e Maps accanto),
          sospensione con rete svizzera finta, suono sul canale della guida, scaricamento vero dell'Italia.
          Sul Realme: sezione delle impostazioni, avvertenza prima di accendere, scelta del paese.
          **Non provati**: in auto col GPS vero, il cambio di rete a un confine, l'aggiornamento settimanale,
          il controllo della velocita' media sulla striscia.
      - **Diario dei viaggi** (`TripLog.kt`, `TripRecord.kt`, `TripStore.kt`, `TripLogActivity.kt`,
        impostazioni → Diario dei viaggi): ogni viaggio con l'auto collegata resta sul telefono, un
        mese alla volta, con i totali (km, ore di guida, litri, costo). Acceso di base, si spegne li'.
        - **Regola**: un viaggio va dalla prima partenza all'ultimo arresto di una sessione
          dell'auto (le attese da fermi a inizio e fine non contano). Se si riparte entro **10
          minuti** con la stessa auto e' lo stesso viaggio, e la sosta sta nel tempo totale. Sotto
          **500 m** o **un minuto** di guida non e' un viaggio e non si tiene.
        - **Cosa si salva**: orari, km, tempo di guida e totale, media e massima, auto del garage
          (mai la targa), litri, prezzo al litro. Solo il riepilogo: i campioni OBD no.
        - **Consumo e costo** vengono da `FuelTrip`: con il diario acceso i PID del consumo si
          leggono anche senza la scheda Consumi. Sono stime e cosi' si chiamano. Se l'auto non li da'
          si legge «nessun dato», mai zero; se li da' solo per un tratto (meno del 90% della strada)
          si dice quale. I totali dicono quanti viaggi sono senza dati o senza prezzo.
        - **Chiusura improvvisa**: la riga del viaggio in corso si riscrive ogni minuto in un
          database (`trips.db`). Se l'app muore si perde al piu' l'ultimo minuto e, ripartendo, la
          regola dei 10 minuti continua lo stesso viaggio.
        - **Telefono**: etichetta Personale o Lavoro per viaggio e filtro; dettaglio; eliminazione
          con conferma (anche del viaggio in corso, che allora non si registra piu').
        - **CSV** (`TripCsv.kt`): mese, anno o tutto, con il filtro scelto; selettore di file e poi
          «Condividi». In italiano punto e virgola, virgola decimale, date gg/mm/aaaa, UTF-8 con BOM;
          in inglese virgola e punto. Dato mancante = cella vuota, con il perche' nella colonna note.
        - **Auto**: un tocco sulla scheda Viaggio, in qualunque stile, mostra per 30 secondi i totali
          del mese (`car/TripMonthView.kt`): solo somme, mai i luoghi. Sulla dashboard del telefono lo
          stesso tocco apre il diario.
        - **Riservatezza**: nel diario non entrano mai coordinate. I luoghi sono spenti di base; accesi,
          si salva solo il nome del comune, chiesto al Geocoder di sistema (di solito Google) con la
          posizione arrotondata a circa 1 km. Si vedono solo sul telefono. Spegnendoli si puo' togliere
          quelli gia' salvati. L'interruttore dei luoghi non passa col backup.
        - **Backup**: il diario sta in `trips.json` nello zip, con una casella; i luoghi con una casella
          loro, spenta. Importando, i viaggi si aggiungono a quelli del telefono.
        - Le guide finte (percorso finto, simulatore OBD) non entrano nel diario, salvo
          `DebugTripActivity --ez test true`; la stessa activity aggiunge viaggi inventati (`seed`) e
          scrive il CSV senza selettore (`csv`).
        - Provato il 23/12 sul DHU col Pixel 7, percorso finto e simulatore OBD: viaggio con litri e
          costo, guida finta tenuta fuori senza `test`, app chiusa di colpo a meta' (alla ripresa lo
          stesso viaggio, con l'ora di partenza giusta), fine del viaggio, comune di partenza e arrivo
          senza coordinate nel database, totali del mese con gli stili classico, barre, anello e
          contachilometri. Sul Realme (Android 11), viaggi inventati: mesi, filtro, etichette,
          dettaglio, eliminazione, luoghi accesi, spenti e tolti, CSV con selettore e foglio di
          condivisione, backup con e senza luoghi, ripristino senza doppioni. Il CSV e' stato aperto in
          LibreOffice con le impostazioni italiane: date, ore e numeri giusti.
        - **Non provato**: in auto, il CSV in Excel, lo scollegamento vero dell'auto (chiusura chiamata a
          mano dalle prove), i testi in inglese, francese, tedesco e spagnolo sullo schermo. A riquadro
          stretto Android Auto usa il primo tocco per ingrandire il riquadro: i totali arrivano col secondo.

          <img src="docs/screenshots/trip-log.png" alt="Diario dei viaggi sul telefono: mese, filtro, totali di distanza, guida, carburante e costo, elenco dei viaggi" width="237">
    - **0.24.0** (23/12/2026; dati e codici di errore delle auto PSA, registro OBD da condividere; provata
      col simulatore OBD, le novita' non ancora in auto):
      - **Dati PSA** (`obd/Psa.kt`; Peugeot, Citroën, DS e Opel su piattaforma PSA, come Crossland X):
        carica, corrente e temperatura della batteria, chilometri totali, dal cambio olio e al
        prossimo; sui diesel fuliggine nel filtro, km dalla rigenerazione e media, vita residua del filtro,
        autonomia AdBlue. Stanno fra i valori OBD: scheda, dettagli, registrazioni.
        - **Come**: servizio 22 (UDS) alla centralina motore, richieste a 6A8 e risposte da 688, sui pin
          6 e 14 che ogni ELM327 ha. Sola lettura, senza aprire sessioni: `ReadOnly` ammette solo gli
          identificativi elencati, e `Elm327.exchange` non lascia andare a 6A8 nient'altro (nemmeno il
          mode 04). Alla fine si torna a 7DF; se l'adattatore non lo conferma si rifa' il collegamento e
          con quell'adattatore non si riprova. Carrozzeria, ABS e airbag stanno sui pin 3 e 8: con
          un ELM327 comune non si leggono.
        - **Quando**: marca del gruppo nel garage (o dal telaio) e CAN a 11 bit e 500 kbit/s. Una prova per
          collegamento, poi tre valori ogni 2 s, cosi' la velocita' non aspetta.
        - **Controllo**: liquido (D40A) o giri (D400) devono tornare con quelli standard, se no non
          si mostra niente. Un valore impossibile o tutto FF non si mostra.
        - **Fonti**: OBDb (208, 2008, 308, 3008; CC BY-SA 4.0) e CarScannerPSAConfigs (VD56, DCM71,
          MD1CS003): presi solo i dati con la stessa formula dappertutto. Temperatura e pressione dell'olio,
          rigenerazione in corso, marcia e additivo cambiano formula o codici: per ora solo
          grezzi nel registro («OBD: dati PSA: ...»), da cui si completano dopo il primo viaggio.
        - **Codici di errore** (`obd/PsaDtc.kt`): 269 codici in 51 componenti, dagli elenchi di undici centraline
          motore di arduino-psa-diag (GPL-3.0); testi scritti qui, nelle cinque lingue. Distinguono additivo
          (P1434, P1435, U0118...), AdBlue (P202D, P21C5...) e filtro. Dicono il componente, non la causa: la
          pagina delle anomalie lo scrive. Tolti i codici su cui gli elenchi non concordano. Valgono per
          Peugeot, Citroën e DS; per Opel e Vauxhall solo con modello (e anno) nati con PSA, o se l'auto ha gia'
          dato i dati PSA: sulle altre, di origine GM, gli stessi codici vogliono dire altro.
        - **Cerina**: l'app non azzera il contatore dell'additivo dopo il rabbocco. E' una procedura che
          scrive nelle centraline (additivo e motore), da fare con Diagbox.
        - Modelli Opel nella scelta del garage; telaio VXK riconosciuto come Opel.
        - Prova: `DebugObdActivity --es source sim --ez psa true`. Provato il 23/12 col simulatore sul Realme
          e coi test (`PsaTest`). **Non provato su un'auto**: da fare sulla Crossland X del 2017.
          Codici a scelta: `--es codes P1434,U0118,P202D`.
      - **Registro OBD da condividere** (`obd/ObdLog.kt`; impostazioni OBD, sezione dello stato): le righe
        «OBD: ...» e «Avviso OBD: ...» restano anche dopo la chiusura dell'app, in due file da 256 KB. Il
        pulsante dice cosa c'e' dentro, lo fa leggere e lo manda all'app scelta (`FileProvider`, solo la cartella
        `cache/share`). In testa: app, telefono, marca, modello e anno.
        - Prima di scrivere si tolgono telaio, indirizzi Bluetooth e di rete, nome dell'adattatore; targa e
          posizione non ci passano. I tentativi di collegamento uguali si scrivono una volta ogni 10 minuti.
        - Sulle PSA, ogni 5 minuti di collegamento, anche i dati grezzi ancora da capire («dati PSA in viaggio»), uno ogni 2 s: a
          motore freddo olio e liquido hanno la stessa temperatura e la formula giusta non si distingue.
        - Prove: `ObdLogTest`, `PsaDtcTest`; sul Realme col simulatore.
    - **0.25.0** (23/12/2026; codici PSA chiesti alla centralina motore, descrizioni di quasi tutti i codici; provata
      col simulatore OBD, le novita' non ancora in auto):
      - **Codici PSA chiesti alla centralina motore** (`Elm327.psaFaults`, `Psa.FAULTS`). La 0.24.0 spiegava i
        codici PSA ma li cercava solo con le letture standard (mode 03, 07 e 0A), dove un codice del
        costruttore come il P1435 (cerina) puo' non esserci. Ora si chiede anche `19 02 09` a 6A8: guasti presenti
        o confermati, sola lettura, senza aprire sessioni. Cancellare sarebbe il servizio 14, che non c'e'.
        - Pagina delle anomalie: sezione «Centralina motore (PSA)» con i soli codici che non sono gia' fra i
          memorizzati. Entrano anche in avvisi, tema K.I.T.T. e registrazioni.
        - **Risposte lunghe**: con due codici non basta un frame, e l'ELM327 da se' chiede il seguito solo agli
          indirizzi standard. Per la durata della lettura lo si imposta a mano (`ATFCSH6A8`, `ATFCSD30000A`,
          `ATFCSM1`), poi `ATFCSM0`; se non lo conferma si rifa' il collegamento. Un clone che non lo sa fare da'
          almeno il primo codice, segnato come lettura incompleta.
        - Rifiuto, silenzio o errore non diventano mai «nessun codice». Nel registro: «OBD: codici dalla
          centralina motore PSA: P1435; P1435-13/2F» (codice, tipo di guasto, stato).
        - Prova: `DebugObdActivity --es source sim --ez psa true --ez dtc false --es psacodes P1435`. Provato il
          23/12 col simulatore sul Realme e coi test (`PsaTest`). **Non provato su un'auto**.
      - **Descrizioni di quasi tutti i codici** (`obd/DtcTable.kt`, tabella in `resources/dev/openboxauto/obd/dtc.txt`,
        testi in `strings_obd_dtc_parts.xml`, cinque lingue). Dicono componente e tipo di guasto, mai la causa.
        - **Standard, per tutte le auto**: 8.543 codici P0, P2, P34 e oltre, U0 e U3, da Wal33D/dtc-database (MIT). Su circa
          2.000 il riscontro con fabiovila/OBDIICodes non ha dato disaccordi veri. Per esempio P0131: «Sonda lambda,
          banco 1, sensore 1, segnale troppo basso». Restano prima i 60 testi scritti a mano (P0420...); 39 codici
          senza un componente chiaro tengono la descrizione della famiglia.
        - **Carrozzeria e telaio (dal 29/12)**: altri 747 codici B0, B3 e C0 (airbag, cinture, ruote, ABS, freni, sterzo), con
          la ruota o il lato quando il codice lo dice. Una fonte sola (Wal33D). L'ELM327 di solito legge la centralina motore:
          questi codici si vedono solo se l'auto li da' alle richieste standard.
        - **Costruttori (dal 29/12)**: 2.146 codici P1 di Volkswagen/Audi/Seat/Škoda, Ford, GM, BMW/Mini, Mazda, Jaguar,
          Chrysler/Dodge/Jeep, Honda, Subaru, Kia, Nissan, Toyota, Lexus, Mitsubishi, Mercedes, Suzuki. Solo con la marca del
          garage; elenchi vecchi e senza riscontro, e il testo lo dice («da verificare sul manuale d'officina»).
          Fiat, Opel non PSA, Renault, Geely e le altre marche: non c'e' un elenco libero, resta «codice del costruttore».
          La tabella si rigenera con `tools/codici.py` del progetto OpenCarScan.
        - **PSA**: altri 1.056 codici oltre ai 269 della 0.24.0, dalle centraline motore di arduino-psa-diag; per altri 805
          vale la descrizione standard. In 158 i motori non concordano: si dicono tutti i componenti, «dipende dal
          motore». 29 non classificabili. Della centralina diesel EDC17C60 manca un codice solo su 433.
        - I P1 e U1 delle **altre marche** (Geely compresa) restano «del costruttore»: niente elenco pubblico affidabile.
        - Scartato mytrile (MIT): sbagliava anche il P0420. Classificazione fatta per parole chiave e controllata a
          campione: un singolo codice puo' essere impreciso.
        - Prove: `DtcTableTest`.
    - **0.26.0** (23/12/2026; storico dei guasti, rapporto PDF per il meccanico, manutenzione a chilometri; provata
      col simulatore OBD, le novita' non ancora in auto):
      - **Chilometri dell'auto** (`CarKm.kt`, `CarKmUi.kt`, `strings_upkeep.xml`): una funzione sola,
        `CarKm.current(context)` (auto in uso) o `CarKm.of(context, id)`, con valore, data e provenienza;
        `CarKm.text` li scrive nella lingua e nell'unita' dell'app. Si vedono e si scrivono nella pagina
        dell'auto, nel garage.
        - **Letti dall'auto** a ogni collegamento: dato PSA D49C, se no il PID standard A6 quando l'auto lo dichiara
          (`Elm327.odometer`: le pagine 60, 80 e A0 si chiedono solo se ci sono). Solo richieste di lettura.
        - **A mano**: valgono sempre, anche indietro.
        - **Stima**: fra una lettura e l'altra si aggiungono i viaggi del diario di quell'auto, e la scritta dice
          «stima». Col diario spento, o per i viaggi fatti senza il telefono, la strada manca.
        - **Letture che non tornano** (indietro, o oltre 300 km piu' 1500 al giorno): non sostituiscono quella
          buona, restano da parte (`car_kmodd_*`) e nel garage una riga ambra chiede quale tenere. Di quello scritto a
          mano, che si arrotonda, l'auto corregge da sola fino a 100 km indietro.
        - Una riga di preferenze per auto (`car_km_<id>`), nel backup; al ripristino resta la lettura piu' recente.
          Il simulatore ha la sua, fuori dal backup; `--ez km_test true` la fa valere per l'auto in uso.
        - Prove: `CarKmTest`, `Elm327Test`; il 23/12 sul Realme col simulatore (dato PSA, PID A6, lettura che torna
          indietro, stima dal diario). **Non provato su un'auto**: ne' il dato PSA ne' il PID A6.
      - **Manutenzione a chilometri** (`Upkeep.kt`, `UpkeepUi.kt`; sezione «Manutenzione» nella pagina dell'auto):
        tagliando, cambio olio, filtri, gomme, cinghia e voci libere, ogni tanti km, ogni tanti mesi o tutti e due
        (vale quello che arriva prima), contando dall'ultimo intervento. «Fatto» lo registra e il conto riparte.
        - **Intervalli**: li scrive l'utente, l'app non ne propone. Se manca l'ultimo intervento o mancano i
          chilometri dell'auto lo dice, invece di fare un conto. Con chilometri stimati scrive «circa».
        - **Cambio olio secondo l'auto** (PSA): riga a parte, con la data della lettura; non tocca il conto dell'utente.
        - **Avvisi**: ambra sotto il preavviso (1000 km, o 600 miglia; si cambia, uno per tutte le auto) o entro 30 giorni,
          rosso quando e' passata. In cima al garage, nella pagina principale, con una notifica e sul tasto OIL PRESS del tema
          K.I.T.T., che per queste voci lampeggia solo da fermi.
        - **Con l'auto collegata nessuna notifica**, nemmeno per le scadenze a data: arrivano a fine viaggio.
        - **Le scadenze a data di prima restano com'erano**: le voci nuove sono un campo in piu' (`upkeep`) dell'auto, nel
          backup col garage. Facendo il tagliando si puo' togliere anche la sua data vecchia.
        - I chilometri scritti per un intervento di oggi valgono anche come lettura dell'auto.
        - Prove: `UpkeepTest`; sul Realme a mano e col simulatore, anche in miglia. **Da provare in auto**: la notifica
          a fine viaggio e i dati veri delle PSA.
      - **Storico dei guasti** (`obd/FaultLog.kt`, `obd/FaultHistory.kt`, `obd/FaultText.kt`, `FaultHistoryActivity.kt`,
        `strings_faults.xml`): per ogni auto del garage e ogni codice la prima e l'ultima volta visto, quante volte e'
        ricomparso, il tipo (memorizzato, in attesa, permanente, centralina PSA), i chilometri se si sanno, quando l'app
        l'ha cancellato e se e' tornato. Si apre dalla pagina delle anomalie, dal garage e dalle impostazioni OBD;
        sotto ogni codice, anche sull'auto, una riga lo riassume.
        - **Assente solo se verificato**: una lettura fallita, incompleta o non prevista non toglie niente. Serve una
          lettura completa dello stesso tipo, a cui ha risposto la centralina che aveva dato il codice, e che non ne ha
          meno di quanti ne dichiara il PID 01.
        - **«Comparso il...»** solo se una lettura completa di prima non l'aveva; se no «visto la prima volta il...».
          Le date sono delle letture, non del guasto.
        - Dopo la cancellazione distingue «c'era ancora alla lettura dopo» da «tornato il...».
        - Chilometri da `CarKm`; se non li ha letti l'auto nelle ultime 12 ore si scrive «circa».
        - Un file per auto in `obd_history/auto/faults/`, senza targa ne' telaio; nel backup (voce `faults.json`, si puo'
          togliere) e al ripristino si unisce a quello del telefono. Il simulatore ha il suo, fuori dal backup.
          Acceso di base, si spegne dalla pagina; si cancella con conferma, e togliendo l'auto dal garage.
        - Prove: `FaultLogTest`, `FaultHistoryTest` (anche il backup); il 23/12 sul Realme col simulatore (sparito,
          ricomparso, lettura fallita, cancellato e tornato). **Non provato su un'auto**.
      - **Rapporto per il meccanico** (`report/`, `ReportActivity.kt`, `strings_report.xml`): PDF A4 da condividere o
        stampare, dallo storico dei guasti o dalla pagina dell'auto nel garage. Auto, chilometri, cosa e' stato letto e
        quando, guasti presenti e passati con la loro storia, dati salvati al guasto, batteria, controlli sulle
        emissioni; in fondo dice che un codice indica la parte, non la causa.
        - **Si vede prima di darlo**: anteprima delle pagine vere, e i pulsanti restano spenti finche' non e' pronta.
        - **Quello che non si e' letto si scrive** («Non letto», «Lettura non riuscita», «Ultima lettura completa: ...»):
          lo storico ricorda anche l'esito dell'ultima lettura di ogni tipo.
        - Ad auto scollegata valgono le ultime letture con la loro data; se e' collegata si rilegge all'apertura (sola
          lettura; in marcia solo i codici memorizzati) e il PDF si rifa' da solo.
        - **Targa e telaio** solo se spuntati, spenti a ogni apertura; un nome dell'auto che li contiene non si scrive.
          Mai posizione ne' adattatore.
        - `ReportContent` fa i blocchi di testo, `ReportLayout` li impagina senza Android, `ReportPdf` li disegna con
          `PdfDocument`: nessuna libreria in piu'. Il file sta in `cache/share/`, uno solo.
        - Prove: `ReportTest`, coi testi veri nelle cinque lingue; il 23/12 sul Realme col simulatore, PDF guardato
          pagina per pagina in italiano, condivisione e anteprima di stampa aperte. **Non provato** coi dati di un'auto
          vera, ne' stampato su carta.
    - **0.27.0** (23/12/2026; messaggi a voce, rifornimenti, chiusure improvvise, avvisi di viaggio, scadenza
      della sosta, viaggi di lavoro; provata coi simulatori, le novita' non ancora in auto):
      - **Avvisi di viaggio** (`drive/`, `strings_drive_alerts.xml`; sezione propria nella configurazione, accesi di
        base): avvisi che non sono guasti, sulla stessa striscia degli avvisi OBD. Funzionano anche senza adattatore.
        - **Precedenza** (`ObdAlertKind.rank`): prima i guasti dell'auto, poi gli autovelox, poi questi, poi i messaggi.
        - **Navigatore e telefonate**: mentre si naviga la striscia va in basso, perche' in alto c'e' la manovra; durante
          una telefonata (anche che squilla) l'avviso aspetta, e dopo 5 minuti non esce piu'.
        - **Come avvisano**: a voce (di base, con `CarVoice`), con un rintocco, o solo con la striscia. Aspettano che il
          navigatore finisca di parlare; se non finisce resta la striscia.
        - **Possibile ghiaccio** (`drive/IceRule.kt`): temperatura esterna a 3 °C o meno (soglia da 0 a 5). Vale il
          sensore dell'auto (PID 46, letto nel turno del carburante); se non c'e', il meteo che la scheda ha gia' scaricato,
          se ha meno di mezz'ora. La striscia dice quale dei due, e «possibile»: il ghiaccio non lo vede nessuno.
          - Servono tre letture in mezzo minuto. Dopo, tace finche' non risale di 2 °C per tre minuti di marcia: da
            fermi il sensore vicino al motore segna piu' del vero, e quella non e' una risalita.
          - Il meteo si aggiornava solo mentre si vedeva il cruscotto; dalla 0.28.0 anche con un'altra app davanti.
        - **Telefono caldo** (`drive/HeatRule.kt`, `car/AnimationSaver.kt`): un avviso quando Android dice che il telefono
          comincia a rallentare (stato termico «moderato») o la batteria arriva a 45 °C; uno solo in piu' se peggiora
          («grave», o 50 °C). Per 15 secondi almeno, e non lo si ridice prima di 20 minuti.
          - Intanto si fermano sfondi animati, cielo e icone del meteo, e K.I.T.T. va piu' piano; dopo due minuti di
            telefono raffreddato riprendono da dove erano. Le preferenze salvate non cambiano mai.
          - La risoluzione dei riquadri non si tocca: ridimensionerebbe i display con le app aperte.
        - **Pausa** (`drive/BreakRule.kt`): un promemoria dopo due ore di guida (da una a quattro), e di nuovo solo dopo
          altrettante. E' un conto a tempo e lo dice: non rileva la stanchezza.
          - Conta il tempo in movimento di `MotionMonitor`, come la scheda Viaggio. Una sosta di almeno 15 minuti azzera; semafori
            e soste brevi no, anche staccando il telefono: il conto si salva (`drive_break_state`, fuori dal backup).
        - Prove: `IceRuleTest`, `HeatRuleTest`, `BreakRuleTest`, `AlertQueueTest`; `DebugDriveAlertsActivity` finge la sessione dell'auto. Il 23/12 sul
          Realme e, con la striscia, sul Pixel 7 col DHU: ghiaccio dall'auto (simulatore), dal meteo, con la navigazione;
          telefono caldo con `cmd thermalservice override-status 2` e `3` (sfondo fermo, poi di nuovo in moto due minuti
          dopo `reset`); la pausa a due ore. **Da provare in auto**: il sensore vero, la voce nelle casse, una
          telefonata, il caldo vero, due ore di guida con le soste.
      - **Registro delle chiusure improvvise** (`crash/`, `CrashLogActivity.kt`, `service/ShellCrash.kt`,
        `strings_crash.xml`; telefono → Diagnosi → «Chiusure improvvise»): quando l'app o il servizio si chiudono da
        soli resta un testo da leggere, condividere o cancellare. Alla riapertura un avviso in cima alla schermata
        principale, solo sul telefono: niente finestre ne' notifiche.
        - **Errori dell'app**: un gestore scrive il file e poi lascia lavorare quello di Android. Non prende blocchi e
          non legge preferenze; se qualcosa va storto mentre scrive, si ignora.
        - **Blocchi (ANR), errori nativi, memoria finita, chiusure del sistema**: letti alla riapertura da
          `ApplicationExitInfo` (Android 11+). Aggiornamenti e arresti chiesti dall'utente non contano; le chiusure
          decise dal sistema contano solo se l'auto era collegata o una schermata era aperta, perche' in sottofondo sono normali.
          Di un blocco si tiene il thread principale e quello che lo fermava.
        - **Servizio**: scrive in `/data/local/tmp/openboxauto_shell.crash` (l'utente shell non arriva alla cartella
          dell'app) e l'app lo ritira quando si ricollega (`takeCrash`). Un secondo file segna che e' vivo: se c'e'
          ancora alla partenza, il precedente e' stato chiuso senza un errore.
        - **Contesto**: versione, telefono, auto collegata, schermate aperte, funzioni accese, ultimi 60 messaggi
          dell'app. Si salva anche un secondo dopo ogni cambio, cosi' c'e' pure per un blocco.
        - **Riservatezza** (`CrashText`): dei messaggi dell'app passano solo quelli in un elenco (`RULES`), di quelli con
          dati solo l'inizio: «Comando vocale …». Un messaggio nuovo resta fuori finche' non lo si aggiunge. Il testo
          di un errore si riporta solo per i tipi scritti dal sistema, e ripulito da indirizzi, posizioni, reti, targhe, telai e
          testi fra virgolette. Restano i nomi delle app aperte. La ripulitura non puo' essere perfetta: prima di
          condividere l'app dice di rileggerlo.
        - Al massimo 20 file da 32 KB per 60 giorni, 4 per lo stesso errore; in `no_backup/`, fuori anche dal backup dell'app.
        - Prova: `DebugCrashActivity --es app main|thread|stack|memory|native|kill|anr` o `--ez service true`.
        - Prove: `CrashTest`; il 23/12 chiusure vere su Realme (Android 11) e Pixel 7 (Android 17): errore nel thread
          principale e in sottofondo, ricorsione, memoria dell'app finita, errore nativo, servizio in errore e servizio ucciso; il blocco
          (ANR) e la chiusura del sistema a schermata aperta solo sul Realme. I dati finti messi negli errori non compaiono. Un blocco da
          cui l'app si riprende non lascia registro. **Non provato**: in auto, e con la memoria del telefono finita davvero.
      - **Scadenza della sosta a pagamento** (`ParkTimer.kt`, `ParkTimerPlan.kt` per i conti, `ParkTimerDialog.kt`,
        `car/ParkTimerStrip.kt`, `strings_parktimer.xml`): si dice quando scade la sosta e il telefono avvisa in tempo
        per tornare. E' un promemoria: non paga e non prolunga niente col gestore, e i testi lo dicono.
        - **Due tocchi**: «Imposta la scadenza» nella notifica «Posizione dell'auto salvata», o «＋ Scadenza» nella scheda
          Parcheggio (telefono e auto), poi 30 min, 1 h, 2 h o l'ora precisa. Anche senza posizione salvata e dalle
          impostazioni. Lo stesso dialogo prolunga (dalla scadenza; da adesso se e' gia' passata) e toglie.
        - **Avvisi**: 15 minuti prima (da 5 a 45; nelle soste brevi non prima di meta') e alla scadenza, con «Prolunga»,
          «Portami all'auto» (se la posizione c'e') e «Sono tornato». Fino al primo avviso resta una notifica silenziosa
          col conto alla rovescia.
        - **Auto lontana**: il primo avviso anticipa secondo i minuti a piedi in linea d'aria, piu' il 30% e 5 minuti, e la
          notifica dice che e' una stima e di che ora e' la posizione. Vale solo la posizione che il telefono conosce mentre
          si guarda la dashboard o il dialogo: dallo sfondo Android non la da', e non la chiediamo. Si salvano i minuti, non
          le coordinate. Un posto salvato da piu' di 12 ore non conta. Si spegne accanto all'anticipo.
        - **Puntualita'**: `setAlarmClock`, che Android non rimanda in Doze (compare come prossima sveglia). Da Android 14
          serve il permesso «Sveglie e promemoria»: lo si spiega e lo si chiede alla prima scadenza. Senza, allarmi non
          esatti sempre piu' vicini: il ritardo previsto e' di qualche minuto, non garantito.
        - **Riavvio, aggiornamento, cambio di ora o fuso, arresto forzato** (qui alla riapertura): gli allarmi si rifanno e
          gli avvisi persi si danno subito. Dopo un riavvio conta il primo sblocco; su ColorOS serve l'«Avvio automatico».
        - La scadenza e' un istante, quindi fuso e ora legale non la spostano. Ricollegando l'auto si chiude da sola; impostata
          dallo schermo dell'auto resta finche' non ci si scollega per almeno 2 minuti. Dimenticata, sparisce dopo 6 ore.
        - **ColorOS toglie suono e vibrazione ai canali di notifica** dell'app poco dopo che sono nati: se al primo avviso
          il canale e' gia' muto li da' l'app, secondo la suoneria del telefono (in silenzioso niente, durante una telefonata solo vibrazione).
        - Nel backup solo l'anticipo e l'interruttore (`parking_timer_*`), non la sosta (`park_timer_*`).
        - Prove: `ParkTimerTest`; `DebugParkTimerActivity --ei minutes 4` (avviso a meta'). Il 23/12 a schermo spento e in
          Doze forzato, soste di 4 minuti: avviso e scadenza con 0 s di ritardo sul Realme (Android 11, anche col suono
          dell'app) e sul Pixel 7 (Android 17); aggiornamento dell'app con la sosta in corso; sul DHU dialogo, ora precisa,
          conto nei cinque stili, sosta impostata dall'auto e chiusa al ricollegamento. Senza il permesso Android ha
          fatto partire l'allarme di una sosta di 8 minuti 2 min 48 s dopo l'ora.
          **Non provato**: un riavvio vero del telefono, piu' ore di fila in tasca, l'auto vera, l'anticipo camminando davvero.
      - **Leggere e rispondere a voce** (`car/MessageVoice.kt`, `MessageText.kt`, `ReplyDialog.kt`, `MessageReply.kt`,
        `car/Dictation.kt`, `MessageVoiceActivity.kt`, `strings_msg_voice.xml`): sulla striscia del messaggio due tasti
        grandi, **Leggi** e **Rispondi**. Impostazioni → sezione auto → «Leggere e rispondere a voce».
        - **Leggi**: la sintesi vocale del telefono, nella lingua dell'app. Via emoji e asterischi, dei collegamenti si
          dice solo il sito, nei gruppi chi ha scritto cosa, tre messaggi di fila sono un discorso solo, oltre 400
          caratteri si taglia a una frase. Un messaggio scritto in un'altra lingua si legge con la pronuncia dell'app.
          «Lettura automatica» (spenta di base) vale anche con Maps sullo schermo; «Solo il nome di chi scrive» per
          quando ci sono passeggeri.
        - **Rispondi** compare solo se la notifica ha l'azione di risposta (`RemoteInput`, come Android Auto e gli
          orologi), e non se l'app vuole il telefono sbloccato e non lo e'. Si detta, o si tocca una delle tre risposte
          pronte (modificabili); l'app dice «Rispondo a Mario: ... Invio?» e in un gruppo «a tutto il gruppo ...».
        - **Parte solo dopo un si' chiaro o il tocco su Invia.** Il si' vale nelle cinque lingue ma dev'essere tutta la
          frase, e nessuna delle ipotesi del riconoscimento deve contenere un no. Silenzio, errore, parole non capite,
          rilettura fallita, telefonata, guasto grave, comando vocale: non si invia. Neanche se la notifica sparisce o
          passa a un'altra chat, se no la risposta andrebbe alla persona sbagliata.
        - **Esito per quello che si sa**: «Risposta inviata» solo se l'app dei messaggi la mostra nella chat entro 5 s, se no
          «passata all'app dei messaggi: controlla sul telefono».
        - **Riservatezza**: nomi e testi restano in memoria e solo con l'auto collegata; non vanno nel registro ne' nel
          backup (le risposte pronte si', sono impostazioni). La dettatura usa il riconoscimento vocale di sistema, di
          solito Google, che puo' mandare l'audio via Internet: e' scritto nelle impostazioni. Il microfono e' quello del telefono.
        - **Android Auto** mostra i suoi avvisi e li legge al tocco; le due cose non si parlano. Con la lettura automatica
          spenta niente si legge due volte da solo; se la si accende e i messaggi sono doppi si spengono le notifiche dei
          messaggi nelle impostazioni di Android Auto.
      - **Una voce alla volta** (`car/CarVoice.kt`, `car/VoiceQueue.kt`): messaggi, avvisi e sosta parlano dalla stessa fila,
        con `CarVoice.say(context, testo, livello)`. Aspetta che finiscano navigatore, assistente e telefonate (dopo un po'
        salta), abbassa la musica, e se viene coperta si ferma e ridice la frase da capo.
      - **Tocchi sulla striscia degli avvisi** (`car/BannerSpot.kt`): al primo tocco Android Auto mostra il suo pulsante
        «indietro» e la striscia scendeva di 76 px; il tocco arrivava mezzo secondo dopo e finiva all'app sotto (sul DHU ha
        aperto Spotify). Ora per 1,2 s vale anche il posto di prima. Riguardava tutte le strisce, anche i guasti dell'auto.
        Nel riquadro stretto il primo tocco lo prende Android Auto per ingrandire l'app: la striscia si usa dal secondo.
      - **Prove di messaggi e voce** (23/12/2026, Pixel 7 con Android 17, DHU, solo notifiche finte e testo al posto della
        voce): Leggi e lettura automatica (l'audio esce dal canale voce di Android Auto e la musica riceve la richiesta di
        abbassarsi, ma era in pausa: non sentito a orecchio), tre messaggi di un gruppo in una lettura sola, Ferma,
        risposta dettata con «si'», «no», «cambia», silenzio, errore del microfono, microfono assente, risposta pronta con
        Invia, notifica sparita a meta', gruppo, notifica senza risposta, pagina delle impostazioni. Partita solo dopo si' o Invia.
        **Da provare in auto**: dettatura con voce vera (anche con un'altra app a schermo intero: Android puo' negare il
        microfono), voce nelle casse e volume della musica, Maps che parla nello stesso momento, telefonata durante la
        risposta, WhatsApp e simili veri, doppioni con gli avvisi di Android Auto.
      - **Viaggi di lavoro e rimborso** (`TripWork.kt`, `TripWorkUi.kt`, `TripTotalsActivity.kt`, `TripReportActivity.kt`,
        `TripRuleDialog.kt`, `TripTagActions.kt`, `report/TripReport.kt`, `strings_tripwork.xml`; dal diario dei viaggi):
        - **Etichetta** lavoro, personale o non segnato: un tocco sul pulsante di ogni viaggio, «Seleziona» o un tocco
          lungo per piu' viaggi insieme. Nota breve nel dettaglio. I viaggi di prima restano come sono.
        - **Regola** (auto, giorni, orario di partenza), spenta di base: propone soltanto. La proposta si calcola quando si
          guarda il diario e si vede col punto di domanda; finche' non si conferma il viaggio resta non segnato.
        - **In auto**: retro della scheda Viaggio (un tocco), due pulsanti solo da fermi; l'etichetta scelta si legge nel
          titolo, e vale anche se scelta prima di partire. **A fine viaggio**: due pulsanti nella notifica del parcheggio, se
          c'e'; nessuna notifica in piu'.
        - **Totali** per mese, anno o giorni scelti, per etichetta e per auto. Il viaggio in corso non si conta ancora.
          Rimborso = chilometri di lavoro per la tariffa di quell'auto, scritta dall'utente (nessuna proposta). Senza tariffa, o
          con una scritta nell'altra unita' (km o miglia), lo si dice e non si calcola. I non segnati si contano a parte.
        - **Arrotondamenti**: ogni viaggio al decimo di km, i totali sommano quei decimi, il rimborso di un'auto va al
          centesimo e il totale somma quei centesimi: chi ricontrolla ritrova gli stessi numeri.
        - **CSV**: nota, tariffa, rimborso e valuta sempre in fondo, dopo le colonne di prima. **PDF** (stessa impaginazione del
          rapporto per il meccanico): solo i viaggi di lavoro; luoghi e somme degli altri viaggi solo se spuntati, spenti ogni volta.
        - La tariffa e' una per auto e vale per tutto il periodo: se cambia nell'anno si fanno due periodi.
        - **Database**: la colonna `note` si aggiunge all'apertura senza alzare la versione, cosi' una versione di prima dell'app
          apre ancora `trips.db`. Tariffe, regola, etichette e note sono nel backup.
        - Con la scadenza della sosta impostata, la sua notifica prende il posto di quella del parcheggio: li' i due pulsanti
          non ci sono e si etichetta dal diario.
        - Prove: `TripWorkTest`, `TripLogTest`, `ReportTest`, `BackupTest`. `DebugTripActivity --ez testdb true` usa un diario a
          parte, che si cancella con `false`: quello vero non si tocca. Il 23/12 sul Realme con 90 viaggi inventati: etichette
          una alla volta e in blocco, nota, regola e conferma, totali per mese, anno e periodo, miglia, notifica, CSV; PDF
          guardato pagina per pagina, condivisione e anteprima di stampa aperte.
          Sul Pixel 7 col DHU, percorso finto: pulsanti solo da fermi, etichetta nel titolo e poi nel diario. **Non provato**:
          l'auto vera, le pagine sullo schermo nelle altre lingue, il PDF stampato su carta.
      - **Rifornimenti** (`Refuel.kt` i conti, `Refuels.kt` l'archivio, `RefuelActivity.kt`, `RefuelForm.kt`, `RefuelReminder.kt`,
        `strings_refuel.xml`): per ogni auto del garage un registro con consumo reale e spesa. Si apre dalla pagina
        principale, dall'auto nel garage e da *Configura* della scheda Consumi.
        - **Inserimento**: bastano due valori fra litri, prezzo e totale, il terzo si calcola (spento, per distinguerlo).
          Chilometri proposti da `CarKm`, da controllare sul quadro. Il prezzo dei distributori si prende solo toccandolo,
          dai dati MIMIT gia' sul telefono. Dove si e' fatto il pieno non si salva.
        - **Consumo da pieno a pieno**: i parziali si sommano al pieno dopo. Se ne manca uno lo segna l'utente e quel tratto
          non si calcola; senza due pieni la pagina dice che cosa manca. Chilometri indietro, carburanti diversi e consumi
          fuori da 1-35 l/100 km restano fuori dalle medie e si segnalano, prima di salvare e nell'elenco: niente si
          corregge da solo. Con chilometri stimati scrive «circa».
        - **Riepilogo**: consumo medio e ultimo, spesa per mese e anno, costo al chilometro, un grafico a barre. Valute
          diverse non si sommano, i rifornimenti senza prezzo si contano a parte.
        - **Confronto con la stima OBD** sulla stessa strada: contano i tratti in cui il diario ha i dati dell'auto per
          almeno il 60 %. La correzione e' spenta di base, si puo' accendere dopo tre tratti e vale solo per la scheda
          Consumi, che scrive «Media corretta»; viaggio e diario restano con la stima com'e' (se no si correggerebbe da
          sola). Cambiando cilindrata o carburante nel garage il fattore resta quello dei pieni gia' fatti.
        - **«Hai fatto rifornimento?»**: spento di base. Se il livello OBD sale di almeno 15 punti fra due viaggi, ad auto
          scollegata una notifica apre il rifornimento da scrivere. Col simulatore non guarda niente.
        - Miglia e galloni secondo le unita' scelte; nel Regno Unito il consumo e' in mpg ma il volume in litri, come alla
          pompa. Un'auto «Elettrica» (scelta nuova nel garage) non ha rifornimenti, serbatoio ne' cilindrata; niente kWh.
        - Un file per auto in `files/refuels/`; nel backup (voce `refuels.json`, si puo' togliere) e al ripristino si unisce
          a quello del telefono. Esporta in CSV con le regole del diario. Togliendo l'auto dal garage si cancella.
        - Prove: `RefuelTest`, `BackupTest`, `FuelTest`; il 23/12 sul Realme con un'auto di prova poi tolta (inserimento, correzione, cancellazione,
          prezzo dei distributori, grafici, CSV, backup fino al riepilogo del ripristino, miglia e galloni, auto elettrica) e sul DHU col simulatore OBD:
          «Media corretta» nella scheda e domanda a fine sessione col livello dal 20 all'88 %. **Non provato su un'auto**:
          il livello vero, che non tutte danno, e la correzione con viaggi veri.
    - **0.28.0** (24/12/2026; tastiera sull'auto con Android 11 e a telefono bloccato, meteo sempre fresco, gradi Fahrenheit;
      provata col DHU, le novita' non ancora in auto):
      - **Meteo fresco per tutto il viaggio** (`WeatherKeeper.kt`, regole in `WeatherSchedule.kt`): con l'auto collegata
        il meteo si aggiorna anche se sullo schermo c'e' un'altra app, cosi' l'avviso del ghiaccio dal meteo non tace piu'
        dopo mezz'ora. Un posto solo lo scarica, e scheda, schermata Meteo e avviso usano lo stesso dato.
        - **Quando**: ogni 15 minuti; prima, ma non prima di 5, se ci si e' spostati di 15 km o si e' saliti o scesi di
          300 m. Da fermi sono 4 richieste l'ora, in autostrada fra 7 e 10. La qualita' dell'aria si chiede solo con la schermata Meteo aperta.
        - **Solo se serve**: scheda Meteo fra quelle dell'auto, o avviso del ghiaccio acceso senza una temperatura dall'auto.
        - **Senza rete** aspetta; se il servizio non risponde riprova dopo 1, 2, 5 e poi ogni 10 minuti. Col risparmio
          dati di Android e rete a consumo si scarica solo quello che si sta guardando.
        - **Posizione**: quella del viaggio, senza un altro ascolto del GPS. Esce arrotondata a ~1 km, ora anche per il nome
          del posto (`Geocoder`, che la riceveva precisa). Nel registro niente coordinate: un errore del servizio poteva
          scriverci l'indirizzo della richiesta, con la posizione arrotondata.
        - **Dato vecchio**: oltre mezz'ora l'avviso non lo usa, e scheda e schermata Meteo dicono in ambra di che ora e'.
          Oltre 12 ore non si mostra piu'.
        - Un'interruzione breve di Android Auto non riscarica niente, e due sessioni insieme fanno un aggiornamento solo:
          chiudere la vecchia non spegne piu' gli avvisi di viaggio della nuova.
        - Prove: `WeatherScheduleTest`; `DebugWeatherActivity --ei older 20` (dato piu' vecchio) e `--ef lat .. --ef lon ..`
          (posto finto). Il 23/12 sul Pixel 7 col DHU e la Calcolatrice davanti: dato scaduto aggiornato entro mezzo minuto,
          posto finto in montagna e avviso «possibile ghiaccio» dal meteo appena arrivato; dato vecchio in ambra senza rete e
          aggiornato quando torna; DHU staccato e riattaccato senza nuove richieste; scheda e avviso spenti, nessuna
          richiesta. L'eta' del dato era finta: **da provare in auto** un viaggio di piu' di mezz'ora con Maps davanti,
          la quota del GPS in salita, le gallerie. Non provati sul telefono il risparmio dati e il sensore dell'auto (solo nei test).
      - **Celsius o Fahrenheit** (`Temperature.kt`, `strings_temperature.xml`): voce «Temperatura» nella configurazione,
        nella pagina OBD e nel menu della scheda Consumi: automatica, °C o °F. In automatico vale la preferenza di
        Android dove c'e' (da Android 14), se no il paese del telefono, mai la sola lingua: Stati Uniti e pochi altri in
        °F, Regno Unito e Italia in °C.
        - **Un formato solo**: schede, schermata Meteo, quadro OBD in tutti gli stili, K.I.T.T., avvisi scritti e a voce, storico
          guasti, grafici delle registrazioni, rapporto PDF. Un test cerca nel codice i «°C» scritti a mano altrove.
        - **Un arrotondamento solo**: al grado piu' vicino, il mezzo grado verso l'alto. Prima la scheda Meteo in °C tagliava i
          decimali (5,8 → 5, mentre la schermata Meteo scriveva 6) e a -10,5 l'avviso ghiaccio diceva -11 e il meteo -10. Le
          soglie si confrontano sempre col valore letto, decimali compresi: gli avvisi scattano quando scattavano prima.
        - **La conversione e' solo in uscita**: soglie, registri, storico, registrazioni e backup restano in Celsius. Il CSV
          e' uguale a prima, in °C, con l'unita' nell'intestazione.
        - **Soglie**: in °F il ghiaccio va da 32 a 40, il liquido da 210 a 250. Cambiare unita' non le sposta: 40 °F
          si salva come 4,5 °C e si mostra cosi'. L'arrotondamento al mezzo grado fa scattare l'avviso proprio al numero scritto.
        - Prova: `DebugObdActivity --es temp auto|c|f`.
        - Prove: `TemperatureTest`, `ReportTest`; il 23/12 sul Realme col simulatore OBD (sei stili del quadro, soglie, guasti,
          grafico, PDF) e sul DHU (cinque stili della scheda Meteo e cinque della scheda OBD, schermata Meteo, avvisi di liquido e
          ghiaccio, cambio di unita' a schermo acceso). **Non provati**: in auto; la preferenza di Android 14 e un telefono di un
          altro paese, solo nei test; le frasi a voce, solo nel testo.
      - **Tastiera sull'auto anche con Android 11 e col telefono bloccato** (`car/CarKeyboard.kt`, `KeyPad.kt`, `KeyboardScreen.kt`, `TextField.kt`): li' Android
        rifiuta la tastiera del telefono sui riquadri (display non «fidato», la shell non ha `ADD_TRUSTED_DISPLAY`) e la
        apriva sul telefono. Ora, toccando un campo, si apre quella di Android Auto (`SearchTemplate`), col suo
        microfono; confermando, il testo arriva all'app come tasti. Dove la tastiera vera funziona non cambia niente.
        - **Telefono bloccato** (provato con Android 17): la tastiera del telefono si vedeva nel cruscotto ma non nelle app,
          perche' il blocco nasconde la sua finestra (`mPolicyVisibility=false` in `dumpsys window InputMethod`). Anche li'
          ora si apre quella di Android Auto; da sbloccato e nel cruscotto resta quella del telefono.
        - **Due tastiere, a scelta** (nell'app, «Tastiera sull'auto», `KeyboardPrefs`): quella di Android Auto (di partenza), a
          tutto schermo, col microfono e una freccia sua che passa alla tastiera del telefono e non si puo' togliere; o la nostra, disegnata
          sul riquadro, con l'app visibile sopra e le lettere che arrivano subito.
        - **Limite della nostra**: due tocchi a meno di mezzo secondo circa arrivano da Android Auto come un solo
          `onScale(2.0)` con la posizione del primo (misurato col DHU, gearhead 18.2). La seconda lettera si perde: si scrive la prima e
          compare «Un tasto alla volta». Per questo non e' quella di partenza.
        - **La nostra in movimento** si chiude e non si apre («Per scrivere ferma l'auto, o usa Voce»).
        - **Indietro**: chiusa la tastiera, si manda all'app un Indietro che chiude la sua, nascosta; senza, il primo Indietro
          sembrava non fare niente. Non da bloccato: li' potrebbe arrivare all'app.
        - **Quando si apre**: dopo un tocco, se l'app del riquadro ha chiesto la tastiera (`dumpsys input_method`, letto solo
          fino al campo). Un tocco altrove con lo stesso campo attivo (Invia di una chat) non la riapre, un secondo tocco sul campo si'.
          Si riapre anche se l'app la chiede dopo il tocco: la casella al centro della scheda nuova di Chrome attiva lo stesso campo della barra.
        - **Invio** da solo dove il campo cerca o apre (barra degli indirizzi, ricerche), mai nelle chat.
        - **Password**: restano sulla tastiera del telefono, in auto si leggerebbero in chiaro; un avviso lo dice.
        - Le lettere accentate sono tasti veri; emoji e altri alfabeti passano dagli appunti, che perdono quello che c'era.
          Da bloccato Android nega gli appunti: un avviso chiede di sbloccare il telefono.
        - In movimento, per la sua, e' Android Auto a decidere se bloccarla. Nel registro mai il testo.
        - Con lo schermo del telefono spento Android 11 non fa arrivare i tocchi alle app: dalla 0.31.1 il primo tocco lo riaccende.
        - Prove: `TextFieldTest`, `KeyPadTest`; il 24/12 sul Realme col DHU: ricerca delle Impostazioni e Chrome (campo, password, chat con
          Invia, barra degli indirizzi, annullamento, schermo diviso), accenti ed emoji con `DebugVoiceActivity --es keys`.
          Sul Pixel 7 bloccato: ricerca delle Impostazioni e di Maps, accenti, avviso per le emoji, anche a schermo spento.
          Con le due tastiere, sul Realme: casella al centro della scheda nuova di Chrome dopo aver annullato, ricerca fino ai
          risultati. Con la nostra anche la casella nella pagina di google.com, maiuscole, simboli, cancella, tocchi veloci e
          velocita' simulata, password, schermo diviso e Home. Alla chiusura la tastiera del telefono, nascosta, puo'
          correggere l'ultima parola («ci» → «Ci»).
          **Non provati**: in auto, il microfono della tastiera, il blocco di quella di Android Auto in movimento, la nostra sul
          Pixel, Android 12-16.
    - **0.29.0** (24/12/2026; schermo di un altro telefono, iPhone compreso, «Trasmetti» di YouTube, navigatore scelto; provata
      col DHU, le novita' non ancora in auto, l'app YouTube vera da provare):
      - **Schermo di un altro telefono Android** (`mirror/`, `car/CarMirrorActivity.kt`): «Altro telefono» nella griglia delle app
        mostra in un riquadro lo schermo di un secondo telefono con OpenBoxAuto (Android 10 o successivo), sullo stesso
        Wi-Fi o sull'hotspot di uno dei due. Di la' basta «Mostra questo telefono su un'auto»: niente servizio, Debug wireless o
        Android Auto. Si guarda soltanto.
        - **Perche' con la nostra app sui due lati**: Google Cast accetta solo ricevitori certificati da Google; Miracast manca
          su molti telefoni (i Pixel) e usa il Wi-Fi Direct, che puo' dare fastidio ad Android Auto senza fili.
        - **Collegamento** (`MirrorLink.kt`): la prima volta codice di 6 cifre mostrato in auto e chiave concordata con SPAKE2, un
          tentativo per codice; poi la chiave resta sui due telefoni (`noBackupFilesDir`, fuori dai backup). Ogni pacchetto e'
          AES-256-GCM, con chiavi nuove a ogni collegamento. L'auto ascolta solo a schermata aperta e solo dalla rete locale.
        - **Come si trovano** (`MirrorNet.kt`): mDNS; se la rete e' l'hotspot dell'altro, il gateway; oppure l'indirizzo scritto a mano.
          Il collegamento si lega al Wi-Fi anche quando non ha Internet, se no uscirebbe dai dati mobili.
        - **Immagine e audio** (`MirrorCapture.kt`, `MirrorReceiver.kt`): H.264 fino a 1280 di lato lungo, 30 fotogrammi, 5 Mbit/s; con la
          rete lenta si buttano i fotogrammi in coda e si riparte da uno intero. L'audio e' quello delle app che lo permettono.
          Le finestre protette (Netflix) Android le da' nere.
        - Uscendo dalla schermata il telefono aspetta 10 minuti e, tornandoci, si ricollega da solo. Una sola schermata per
          volta: aperta nell'altro riquadro, si sposta. Con «Mostra video in movimento» spento si copre come le app video.
        - 10 test in `MirrorLinkTest`: codice giusto e sbagliato, chiave persa, pacchetti rovinati, niente in chiaro, misure.
        - Provato il 24/12 sul Realme X2 Pro (Android 11) col DHU, trasmettendo lo schermo del telefono a se stesso: ricerca,
          codice sbagliato e giusto, ricollegamento senza codice, telefono girato, schermo diviso, copertura in movimento, Ferma;
          video da 25 fotogrammi mostrato a circa 23. **Non provati**: due telefoni veri, l'hotspot, l'audio dalle casse, Android 14
          e successivi (li' si puo' trasmettere anche una sola app), in auto con Android Auto senza fili.
      - **Schermo di un iPhone o iPad** (`mirror/AirPlay*.kt`, `src/main/cpp`): stessa schermata «Altro telefono», sull'iPhone Centro di
        Controllo → «Duplica schermo». Niente da installare, ne' sull'iPhone ne' sul telefono dell'auto: il ricevitore AirPlay sta
        nell'APK (`libairplay.so`, 5 MB fra le tre architetture) e funziona senza Internet, anche sull'hotspot.
        - **Da dove viene** (`src/main/cpp/README.md`: versioni, modifiche, licenze): UxPlay, GPL-3.0 come noi, con libplist e OpenSSL.
          Contiene `playfair`, che rifa' la FairPlay di Apple usata per la chiave della duplicazione: e' il punto delicato di
          pubblicarlo. I video protetti restano neri lo stesso.
        - **Processo suo** (`:airplay`, `AirPlayService.kt`): la libreria e' in C e legge dalla rete. Se cade, l'auto resta com'e' e il
          ricevitore riparte. Vive solo mentre la schermata e' aperta. `OpenBoxApp` li' non avvia nient'altro.
        - **Codice** di 4 cifre, nuovo a ogni apertura; l'iPhone abbinato non lo chiede piu' (chiave pubblica in `noBackupFilesDir`,
          si dimentica con gli altri telefoni). Dopo 5 sbagliati si ferma fino alla riapertura. In UxPlay il codice si poteva
          saltare: corretto (vedi il README della cartella).
        - **Immagine** (`AirPlayPlayer.kt`): H.264 fino a 1920×1080, 30 fotogrammi. Un fotogramma intero non si puo' chiedere, percio' il
          decodificatore resta vivo quando la superficie cambia (schermo diviso). **Audio** AAC-ELD col volume dell'iPhone. Se l'iPhone
          sparisce per 12 s si torna alle istruzioni. Il Wi-Fi resta sveglio (`WifiLock`), anche per l'altro Android.
        - **Solo la duplicazione**: i video passati per indirizzo (YouTube e simili col tasto AirPlay) sono tolti, facevano cadere
          l'app di prova. Se trasmettono in due si vede l'ultimo.
        - 6 test in `AirPlayRulesTest`. Provato il 24/12 sul Realme (Android 11) col DHU e un iPhone finto dal PC: codice giusto,
          sbagliato, ripetuto e aggirato, ricollegamento, immagine cifrata in verticale e orizzontale, schermo diviso, fine, rete
          caduta, processo caduto, schermo del telefono spento. Poi con un iPhone vero, immagine e audio
          per mezzo minuto, senza cadute. **Non provati**: trasmissioni lunghe, l'hotspot, il Pixel, in auto.
      - **«Trasmetti» dell'app YouTube** (`mirror/Tube*.kt`), da Android o iPhone, sempre in «Altro telefono». Niente librerie nuove.
        - **Farsi trovare** (`TubeDial.kt`): DIAL, cioe' SSDP sulla 1900 e una pagina HTTP sulla 47821, solo a schermata aperta e solo dalla
          rete locale; le richieste nate da una pagina web si rifiutano. Come su ogni TV non c'e' un codice: chi e' sulla rete puo'
          trasmettere. Se il telefono non trova l'auto c'e' il **codice TV**, col pulsante.
        - **Comandi** (`TubeLounge.kt`): passano da YouTube («Lounge», protocollo non documentato, da yt-cast-receiver, MIT). Dal
          12/2026 serve `screenIdSecret`, senza risponde 403. Ci presentiamo come OpenBoxAuto. Con YouTube non si parla finche' nessuno
          trasmette o chiede il codice; dopo la prima volta ci si ricollega all'apertura. L'identita' sta in `noBackupFilesDir/tube.json` e si
          cancella con «Dimentica i telefoni abbinati». Nel registro mai gli indirizzi: contengono i segreti.
        - **Video** (`TubePlayer.kt`): lettore IFrame ufficiale in una WebView, con la sua pubblicita'. L'unica sorgente che si tocca;
          si esce con Indietro, non scorrendo. Se il motore cade riparte dallo stesso punto. Chi non permette il video fuori da
          YouTube: avviso, e dopo 4 s il prossimo. La riproduzione automatica dei consigliati non c'e'.
        - **Limiti**: Netflix e le altre app usano Google Cast, che vuole un ricevitore certificato. YouTube Music: collegamento
          previsto, non provato. A telefono addormentato, con Android 11, i tocchi sul lettore non arrivano (dal telefono che trasmette si').
        - 8 test in `TubeRulesTest`. Provato il 24/12 sul Realme col DHU e un telefono finto dal PC: ricerca, avvio, coda, salto, pausa di qua e
          di la', volume, codice TV, video rifiutato, schermo diviso, copertura in moto, AirPlay che subentra, lettore caduto.
          **Non provati**: l'app YouTube vera, l'hotspot, il Pixel, in auto.
    - **0.30.0** (24/12/2026; radio via internet; provata col DHU, non ancora in auto):
      - **Radio via internet** (`radio/`, `car/CarRadioActivity.kt`, `car/RadioCard.kt`): «Radio» nella griglia delle app, a voce e come
        scheda (di base spenta). Preferiti, Tutte, Cerca, paese; logo e, se la stazione lo manda, titolo del brano.
        - **Non e' un sintonizzatore**: i telefoni non hanno un chip DAB e la radio dell'auto Android Auto non la passa. Servirebbe una
          chiavetta RTL2832U sulla USB, con Android Auto senza fili. Qui serve Internet: a 128 kbit/s circa 58 MB l'ora.
        - **Elenco** (`RadioDirectory.kt`): Radio Browser, dominio pubblico. Tutte le stazioni del paese (Italia, 24/12: 1825 voci, 1638 senza i
          doppioni di nome), tenute una settimana in cache. Si cerca sul telefono per nome o provincia; il testo parte
          solo se li' non c'e' niente. Cosa si ascolta non si comunica a Radio Browser, tranne
          quando una stazione non risponde piu': allora gli si chiede l'indirizzo nuovo di quella.
        - **Paese** (`RadioPrefs.kt`): quello impostato in Android; un altro, o tutti, da «Paese delle stazioni» o dalla pagina.
        - **Riproduzione** (`Radio.kt`): Media3 ExoPlayer e HLS 1.6.1 (Apache-2.0; permesso dell'utente). L'APK di rilascio passa da 17,6 a 20,8 MB
          (+18%): e' tutta la libreria, con Guava. MP3, AAC, HLS. 30-60 s di scorta; se il flusso cade riprova per 5 minuti, 25 s se
          non e' mai partito. In chiaro (`usesCleartextTraffic`) perche' molte stazioni sono solo http.
        - **Android Auto**: sessione musicale e `RadioService` (in primo piano, notifica coi comandi): riquadro della musica, volante. Avanti e
          indietro girano fra i preferiti o nell'elenco da cui si e' partiti. Avendo l'app una sua schermata, Android Auto non mostra
          una sorgente «Radio» da sfogliare. Auto scollegata: pausa.
        - 8 test in `RadioRulesTest`; `DebugRadioActivity` fa il giro delle stazioni da solo. Provato il 24/12 sul Realme (Android 11) col DHU:
          partite tutte le prime 60 italiane e 57 su 60 di quelle HLS (due indirizzi morti, un certificato che Android 11 rifiuta); buco
          di rete di 45 s, telefono addormentato, ricerca con la tastiera dell'auto, altro paese, schermo diviso, due pagine insieme,
          comandi dal riquadro di Android Auto, dalla scheda e dal telefono, auto scollegata.
          **Non provati**: in auto, l'audio a orecchio, le indicazioni del navigatore sopra la radio, i tasti veri del volante, il Pixel.
    - **0.31.0** (24/12/2026; radio a schede, piu' nazioni e dodici stili, domotica; provata col DHU, non ancora in auto):
      - **Radio divisa in schede**: Preferite, Popolari (le 50 piu' ascoltate), una per categoria e Tutte in ordine alfabetico; ricerca e paese
        restano fermi a sinistra, le schede scorrono (li' lo scorrimento non chiude la pagina). Si cerca anche per genere.
        - **Categorizzatore automatico** (`RadioGenres.kt`), a ogni elenco scaricato: etichette e nome della stazione, in piu' lingue; poi cio' che
          fanno le radio dello stesso sito; poi quelle con lo stesso nome di base; se no «Locali e altre». Dei doppioni di nome si
          tengono le etichette. In Italia 1224 stazioni su 1638 hanno una categoria vera. Qualcuna sara' nel posto sbagliato: le etichette
          le scrive chi vuole.
        - **Piu' nazioni**: il codice accanto alla ricerca (o l'icona del mondo) apre «Nazioni», «Aggiorna elenco» e «Prova le stazioni»; se ne
          spuntano quante si vuole. Con piu' di una compare sopra le categorie la fila delle nazioni, e ognuna ha le sue schede; «Preferite» resta
          una sola, con quelle di tutte. Cerca, voce, aggiornamento e prova valgono per tutte quelle scelte.
        - **Loghi** (`RadioLogos.kt`): quelli dell'elenco (anche da un doppione della stazione) o, se mancano o non si aprono, l'icona del sito della
          radio, uno solo per sito; mai quella di Facebook e simili. Si scaricano da soli dopo l'elenco e dopo gli aggiornamenti, solo in Wi-Fi e
          per le 2000 piu' ascoltate di ogni nazione; coi dati mobili, quando si vedono. In Italia, 24/12: 1293 su 1616 provate (prima circa 770), 20 MB in
          cache. Chi non ne ha tiene le iniziali; si riprova dopo due settimane o con «Aggiorna elenco».
        - **Radio e musica si fermano a vicenda** (provato con YouTube Music, nei due versi). Con la scheda Radio accesa la scheda Musica non mostra
          piu' la radio: resta l'app di musica, da riprendere con un tocco.
        - **Paese ed elenco**: in cima alla scelta i paesi delle lingue dell'app; «Aggiorna elenco» (con la data) lo riscarica subito, se no una volta
          a settimana. Ogni paese scaricato resta in cache. Si scarica a blocchi di 1000, fino alle 5000 piu' ascoltate: solo Stati Uniti e
          Germania ne hanno di piu'. Sul Realme 16 s per gli Stati Uniti, 19 s per la Germania.
        - **Stazioni che non suonano** (`RadioHealth.kt`): restano in elenco, spente, con «Non suonava il 24/12 · tocca per riprovare», e in una
          scheda «Non funzionano»; avanti e indietro le saltano. Il ricordo sta nei file dell'app, non nella cache: aggiornare l'elenco non lo
          azzera; va via se la radio suona, o se sparisce dall'elenco scaricato. Si segna anche ascoltando, ma solo se intanto internet va.
        - **«Prova le stazioni»** (`RadioCheck.kt`), nella finestra del paese: le apre col lettore vero a volume zero, 5 per volta, e guarda che
          l'audio scorra; chi non parte si riprova alla fine con piu' tempo. Tutte, o solo quelle che non vanno. Senza internet si ferma.
          Italia, 24/12, Realme in Wi-Fi: 1606 su 1638 suonano, 32 mute, 6 minuti, 231 MB; delle 32, dal PC 25 non rispondono nemmeno li' e
          7 rispondono senza audio (flusso sparito, certificato non valido, accesso con password). Vale per la rete e il momento della prova.
        - **Dodici stili** (`RadioStyle.kt`), scelti a parte per la scheda e per la pagina, con le anteprime animate: Classico, Equalizzatore, Onde
          radio, Scala parlante, Occhio magico, VU meter, Giradischi, Cassetta, Autoradio anni 80, Neon, Oscilloscopio, Voce K.I.T.T. Si muovono col suono
          vero (`RadioBeat.kt`: quello gia' decodificato dal lettore, non il microfono; non si conserva) e in pausa si fermano. Il suono in auto
          arriva un po' dopo: il ritardo e' stimato (400 ms), non misurato. L'ago della scala parlante ha un posto fisso per ogni radio, non e' la
          frequenza vera. Sul Realme gli effetti costano circa un quarto di un core, solo mentre suona e si vedono; il Classico niente.
        - **Scheda piccola, larga, alta o grande**: piu' e' grande, piu' preferite mostra (2, 5 o piu', fino a 12), con un tocco suonano; pausa,
          avanti e indietro ci sono sempre, il resto della scheda apre la pagina.
        - 20 test in `RadioRulesTest` (uno coi dati veri, se `OPENBOX_RADIO_JSON` indica una risposta salvata). Provato il 24/12 sul Realme col
          DHU: schede, categorie, scorrimento, Stati Uniti, Germania, ritorno all'Italia, aggiornamento, schermo diviso, Italia con Regno Unito e Francia, i dodici stili in scheda e pagina, le quattro misure, il telefono. **Non provato** in auto.
      - **Domotica** (`smarthome/`, `car/SmartHomeCard.kt`, `SmartHomeActivity.kt`): scheda di pulsanti, di base spenta. Ogni pulsante chiama un indirizzo
        https: webhook di una scena eWeLink (piano Advanced), servizio ponte per le routine di Alexa, webhook di Home Assistant. Fino a 12
        pulsanti; se non ci stanno, «Altri» gira le pagine.
        - **Perche' cosi'**: «Accedi con Amazon» da' solo nome, email e CAP, e i trigger ufficiali delle routine sono solo per Stati Uniti e Canada
          (24/12/2026); l'API di eWeLink vuole un segreto dell'app, che in un repo pubblico non puo' stare. Niente accessi non ufficiali.
        - **Segreti** (`SmartStore.kt`): chi ha l'indirizzo comanda il dispositivo. Cifrato con una chiave del Keystore, in `no_backup`: non nelle
          preferenze «openbox*», che finiscono tutte nel file di backup. Dopo il salvataggio si vede solo il sito; nel registro solo il numero del
          pulsante e il codice di risposta. La finestra dove si scrive non si puo' fotografare.
        - **Invio** (`SmartCall.kt`): una volta sola. Niente nuovi tentativi (un secondo comando puo' richiudere un cancello) e niente rinvii ad altri
          siti. «Inviato» vuol dire ricevuto dal servizio, non eseguito; se la risposta non arriva l'esito e' «Incerto».
        - **Cancelli, portoni, allarmi**: conferma sullo schermo (si chiude da sola dopo 10 s), telefono sbloccato, mai a voce.
        - **Voce**: il nome esatto del pulsante, da solo o dopo «attiva»; solo dalla frase capita meglio. Niente somiglianze: con «Luci» che accende,
          «spegni luci» non fa niente.
        - Test in `SmartRulesTest` e `SmartCallTest` (server https sul PC). Provato il 24/12 sul Realme e sul DHU con pulsanti finti
          (`DebugSmartActivity --ei fill 5`, 0 li toglie): modulo, invio, esiti, conferma che si chiude da sola, «Altri», frasi a voce gia'
          trascritte, schermo diviso, dashboard del telefono. **Non provato** in auto, a telefono bloccato, parlando davvero, ne' con
          eWeLink, Alexa o Home Assistant veri.
        - Per le prove: i tocchi di `adb shell input -d <display>` sul riquadro si perdono se lo schermo del telefono e' spento
          (prima `input keyevent KEYCODE_WAKEUP`); quelli veri dell'auto passano dal servizio e non c'entrano.
    - **0.31.1** (24/12/2026; tocchi dall'auto col telefono addormentato; provata col DHU, non ancora in auto):
      - **I tocchi dall'auto arrivano anche col telefono addormentato, con Android 11 e 12** (`wakePhoneFor` in `service/OpenBoxService.kt`):
        li' il riquadro dorme col telefono, si vede ma Android scarta i tocchi, e sull'auto non rispondeva niente (trovato con la scheda
        Radio). Ora il primo tocco sveglia il telefono e poi arriva all'app, circa 0,2 s in piu'; lo schermo del telefono si accende e si
        rispegne col suo timeout. Da Android 13 il riquadro ha una veglia sua e non serve. Provato il 24/12 sul Realme col DHU: play,
        pausa, pagina Radio e Indietro. **Non provato** in auto, su Android 12, ne' con un blocco schermo (PIN).
    - **0.32.0** (24/12/2026; radio in viaggio, pulsante di casa, una schermata per auto, distributori in Francia e Spagna, meteo lungo il percorso, profili; provata col DHU, non ancora in auto):
      - **Da sapere per le prove**: installando l'app ad auto collegata e telefono addormentato, sul Realme ColorOS puo' congelarla per 30 secondi
        (`ColorHansManager: freeze uid`) e Android Auto scrive «non risponde». Visto una volta il 24/12; quattro avvii dopo erano normali.
      - **La radio riparte da sola in auto** (`radio/RadioResume.kt`; radio, «Ascolto», di base spento): ricollegando l'auto riprende l'ultima
        stazione, solo se suonava quando ci si era scollegati. Non parte se l'aveva fermata chi guida o un'altra app, ne' sopra ad altra musica.
        - Aspetta che la connessione regga 4 secondi: se balla parte una volta sola. Senza rete, o con una telefonata, aspetta fino a 15 minuti.
        - **Android Auto, chiudendosi, si prende l'audio** 1-2 secondi prima di dire «scollegata»: da qui sembra un'altra app. Se entro 10 secondi
          l'auto si scollega e non suona niente, vale come accesa.
        - Test `RadioResumeTest`. Provato il 24/12 sul Realme chiudendo e riaprendo il DHU, a radio accesa e in pausa; app
          reinstallata con l'auto collegata; con lo scollegamento simulato, connessione che balla, pausa a mano, altra musica, stazione che non risponde. **Non provati**: in auto,
          una telefonata vera, il telefono senza nessuna rete.
      - **La radio regge meglio con poca rete, e conta i dati** (`radio/RadioStream.kt`, `RadioLight.kt`, `RadioData.kt`).
        - **Scorta**: se il flusso cade si continua a sentire quella che c'e' mentre si riapre sotto; prima si buttava. Riaprendo si puo' risentire
          qualche secondo. Le stazioni HLS partono 45 secondi indietro. Dopo un vuoto si riparte con 3, 6 o 10 secondi da parte. Avvio non
          peggiorato: mediana di 25 stazioni 1,1-1,3 s, prima 1,3.
        - **Versione leggera** («Ascolto», di base spento): dopo un vuoto passa a un flusso piu' leggero della stessa stazione, e a schermo si legge
          «64 kbit/s». Vale solo se nell'elenco ce n'e' uno con stesso nome di base, stesso sito e stessa nazione (Italia: 19 stazioni, Francia 113);
          si sa dal primo aggiornamento dell'elenco in poi. Torna alla migliore dopo 3 minuti senza vuoti, misurando prima la rete; se inciampa
          di nuovo l'attesa raddoppia, fino a 24 minuti.
        - **Dati**: nel menu della radio, oggi e mese, coi dati mobili a parte. Sono i byte arrivati per ascolto, prove, elenchi e loghi.
        - Test `RadioNetTest`. Provato il 24/12 sul Realme col DHU, con una radio finta sul PC: flusso tagliato, muto per 12 e 35 secondi, lento, passaggio
          alla leggera e ritorno. Il conto e' vicino a quello di Android, che ci mette anche le intestazioni. **Non provati**: in auto con una rete
          debole vera, il passaggio con una stazione vera, i dati mobili.
      - **Radio: pausa e torna indietro** (`radio/RadioShift.kt`; «Ascolto», di base spento): dopo una pausa si riprende da dove si era. Tasti
        «indietro di 30 secondi» e «In diretta» («LIVE» nella scheda piccola); a schermo si legge di quanto si e' indietro.
        - **Fino a 5 minuti, solo nella memoria del telefono** (di meno per le stazioni oltre 320 kbit/s): circa 5 MB a 128 kbit/s. Sparisce
          cambiando stazione, fermando la radio, scollegando l'auto o dopo mezz'ora di pausa. Niente file, niente registrazioni.
        - **In pausa scarica ancora, per 5 minuti al massimo**, poi si ferma. Ripartendo si sente quello che c'e', e finito quello si salta alla diretta.
        - Vale per MP3, AAC e HLS. L'indietro e' anche nella notifica e nella sessione musicale. Il titolo e gli effetti seguono il suono che si sente.
        - Test `RadioShiftTest`. Provato il 24/12 sul Realme col DHU: MP3 e HLS dalla radio finta, due stazioni vere in MP3, telefono addormentato,
          pausa di 5 minuti fino allo stop, memoria finita, stazione avanti e indietro; tuner e scheda piccola nei dodici stili, mezzo schermo
          in due. **Non provati**: in auto, il tasto indietro nel riquadro di Android Auto e sul volante, gli effetti a tempo a occhio e orecchio.
      - **Navigazione animata anche senza un viaggio** (`car/NavIdle.kt`, `NavStyleView`, `NavArrowView`): la scena e' quella dello stile scelto, in
        attesa. Classico: il puntatore cerca la strada, con la sua onda; Insegna: prova le svolte, con un riflesso e le frecce che corrono;
        Avvicinamento: una scia gira nell'anello; Strada: curva piano verso un segnaposto; Display: la luce va e torna sulle tacche. I due
        testi vanno a capo invece di tagliarsi. Senza l'accesso alle notifiche la scena resta ferma e spenta. 15 fotogrammi al secondo (10 dalla 0.33.0): sul Realme
        pesa come la scheda Meteo animata, insieme a lei circa il 12% di un core in piu'. Ogni scheda animata scorsa fuori dallo schermo ora non si
        ridisegna. Provato il 24/12 sul Realme col DHU: i cinque stili, l'inizio e la fine di un viaggio finto. Test `NavIdleTest`. **Non provati**: in auto,
        con Waze aperto, senza l'accesso alle notifiche, la dashboard del telefono.
      - **La scheda Stato non si rianima a ogni oscillazione della memoria** (`StatusLook` in `car/StatusStyle.kt`): si ridisegna solo se cambia
        qualcosa che si vede; anelli e tacche si animano solo in Indicatori e per un salto (3 punti di memoria o spazio, 2 tacche). In Elenco
        le righe uguali non si riscrivono. Misurato il 24/12 sul Realme col DHU, 20 secondi con tutte le schede: da 271 disegni a 1. Test
        `StatusLookTest`. **Non provati**: in auto, gli altri stili sul DHU, la dashboard del telefono.
      - **Le schede Viaggio e Musica non lavorano piu' a vuoto ogni secondo**. Viaggio (`TripLook` in `car/TripStyle.kt`) si ridisegna
        solo se cambia qualcosa che si vede e si anima solo per un salto; in Contachilometri, in marcia, i rulli girano sempre. Musica: se
        l'app predefinita si puo' aprire si chiede al sistema ogni 30 secondi (`MusicApp.Remembered`), quindi un'app appena messa o tolta
        si vede entro mezzo minuto; sceglierne un'altra vale subito. Misurato il 24/12 sul Realme col DHU, 10 secondi con tutte le schede:
        il disegno di Viaggio passa da 438 volte a nessuna, il giro della Musica da 20 a 9 ms al secondo. Provato lo stile Barre fermo e
        con un percorso finto. Test `TripLookTest`, `MusicAppTest`. **Non provati**: in auto, gli altri stili sul DHU, con musica che suona, la
        dashboard del telefono.
      - **La scheda Agenda legge il calendario una volta al minuto con tutti gli stili** (`Agenda.due`): con quelli disegnati lo
        leggeva ogni secondo. Rilegge al cambio di minuto, e subito se cambiano lo stile o il permesso o si ricostruisce il cruscotto;
        un impegno aggiunto al calendario compare entro un minuto. Test `AgendaTest`. Provato il 24/12 sul Realme col DHU, contando le
        letture nel registro: Linea del tempo ed Elenco, cambio di stile, conto alla rovescia di Prossimo con gli impegni finti.
        **Non provati** in auto, sulla dashboard del telefono, ne' togliendo e ridando il permesso.
      - **Domotica: il pulsante compare arrivando a casa** (`smarthome/SmartNear.kt`, `smarthome/HomeNear.kt`, `car/HomeStrip.kt`,
        `SmartNearUi.kt`; di base spento). In Domotica, «Vicino a casa»: quale pulsante, il punto di casa, la distanza (100, 200 o 500 m).
        Arrivando, sulla striscia degli avvisi compare il pulsante, sopra qualsiasi app, per 90 secondi o finche' non si chiude.
        - **Non parte mai niente da solo.** Il tocco passa da `SmartHome.run` come quello sulla scheda: per cancelli e portoni telefono
          sbloccato e conferma, che qui si fa sulla striscia stessa e scade dopo 10 s. «Si', invia» sta dove prima c'era «Chiudi», cosi' un
          doppio tocco annulla; i tocchi arrivati appena la striscia compare non contano (erano per cio' che c'era sotto).
        - **Quando** (`HomeRule`): una volta per arrivo, venendo da almeno il doppio della distanza e comunque 300 m oltre (400, 500, 1000 m).
          Non compare partendo da casa, ne' passando avanti e indietro sul confine; una posizione sola non basta mai. Una sosta sotto la mezz'ora
          vicino a casa non fa dimenticare il viaggio. Compare anche se ci si passa soltanto davanti, e allontanandosi va via.
        - **Precedenze**: guasti, autovelox e avvisi di viaggio passano davanti e poi il pulsante torna; i messaggi nuovi aspettano. Navigando sta
          in basso, per non coprire la manovra.
        - **Il punto di casa** si prende con «Sono a casa adesso» (una ricerca sola, rifiutata se peggiore di 50 m) o dall'indirizzo Casa delle
          Destinazioni: in questo caso l'indirizzo va al servizio di Android che cerca gli indirizzi, di solito quello di Google, e la finestra
          lo dice prima. Resta cifrato come i pulsanti (`SmartStore`), fuori dal backup e dal registro. In viaggio si usa il GPS che l'app
          ascolta gia', nessun altro e niente posizione in background.
        - Test in `SmartNearTest` e `BannerPriorityTest`. Provato il 24/12 sul Realme e sul DHU con pulsanti finti e un percorso inventato
          (`DebugHomeNearActivity`): comparsa sopra il cruscotto e la pagina Meteo, schermo intero e diviso, conferma, Annulla, conferma
          scaduta, «Inviato» e «Non partito», Chiudi, partenza da casa (niente), autovelox che passa davanti; sul telefono accensione,
          indirizzo trovato, posizione imprecisa rifiutata, punto cancellato. **Non provato** in auto col GPS vero, con un comando vero, a
          telefono bloccato, navigando, ne' «Sono a casa adesso» fino in fondo (in casa la posizione era troppo imprecisa).
      - **Profili delle schede al primo avvio** (`SetupProfile.kt`, `SetupProfileUi.kt`): un passo della configurazione guidata chiede
        che cosa vedere sull'auto. Ogni profilo contiene quello prima:
        «Essenziale» (ora, meteo, musica, navigazione, destinazioni, preferiti), «Viaggio» (velocita', viaggio, radio,
        parcheggio, avvisi di ghiaccio, telefono caldo e pausa), «Auto e OBD» (OBD, consumi, avviso dei codici guasto, e la strada
        per garage e adattatore). «Scelgo io» lascia tutto com'e'. Ognuno dice schede, avvisi, permessi e rete; «Anteprima» mostra le
        schede vere con dati finti.
        - **Installazione nuova**: il tocco applica subito, e provandone piu' d'uno si torna sempre a com'era all'inizio. Se intanto si e'
          toccato l'elenco delle schede o spento un avviso, chiede.
        - **App gia' configurata**: configurazione → «Profilo delle schede». Prima della conferma si legge cosa compare, cosa si nasconde e
          quali avvisi si accendono; dopo, «Annulla l'ultimo profilo». L'ordine resta, le schede nuove vanno in fondo.
        - **Cosa cambia**: solo l'elenco delle schede dell'auto e quei quattro avvisi, che si accendono e non si spengono mai. Widget Android,
          Domotica e Distributori restano come li ha messi l'utente. Autovelox, aggiornamenti e lettura automatica dei messaggi non li
          accende nessun profilo. La scheda Consumi in Italia scarica circa 7,5 MB al giorno: e' scritto nel profilo.
        - Il profilo in uso si riconosce dalle schede, non si salva: vale anche dopo un ripristino dal backup, che cancella
          l'annullamento (`setup_guide`, fuori dal file) perche' le schede sono altre.
        - Il calendario si chiede solo se la scheda Agenda e' accesa: i profili non la mostrano.
        - **Con «Schermata diversa per ogni auto»** il profilo cambia solo la schermata dell'auto in uso, e la pagina e la conferma
          dicono quale. L'annullamento c'e' solo su quella schermata. Se l'OBD cambia auto con la conferma aperta, si chiede di nuovo.
        - 28 test in `SetupProfileTest`. Prova in debug: `MainActivity --es debug_profile TRAVEL` (senza conferma; "" annulla).
          Provato il 24/12 sul Realme (Android 11). Installazione nuova con un'app a parte, in italiano e in inglese: la guida si
          apre da sola, il profilo si applica senza chiedere, «Rimettile com'erano», anteprima, riepilogo. Nell'app vera, gia'
          configurata: conferma con le differenze, rinuncia, applicazione e annullamento, con le schede tornate nello stesso ordine.
          Sul DHU le schede dei tre profili, e due auto finte con una schermata per ciascuna: auto cambiata con la conferma aperta,
          annullamento solo sulla sua. **Non provati** in auto, da Android 12 in su (permesso «Dispositivi vicini»), con un
          adattatore OBD, in francese, tedesco e spagnolo sullo schermo, e con un ripristino vero dal backup (solo nei test).
      - **Schermata diversa per ogni auto** (`CarScreens.kt`, `CarScreensUi.kt`, `strings_carscreens.xml`; interruttore nel garage,
        **di base spento**): accendendola ogni auto parte dalla configurazione di adesso e da li' ognuna tiene la sua; cambiando auto,
        a mano o dal telaio letto dall'OBD, il cruscotto passa alla sua senza toccare le app aperte e la musica. Dal garage si copia
        la schermata da un'auto a un'altra, con conferma. Spegnendola resta quella in uso; se un'altra e' diversa si dice di chi e'
        quella che si perde e si chiede. La pagina «Widget dell'auto» sul telefono dice di quale auto e' la schermata.
        - **Per auto**: schede, ordine, misure dei widget, a colonna o a pagine, righe e colonne, stili di tutte le schede e del
          cruscotto OBD, misura dei Preferiti, sfondo, colore dei titoli, giorno/notte, zoom, risoluzione e grandezza dei riquadri,
          dock, schermata iniziale, app preferite, radio preferite, valori della scheda OBD, tasto P1 di K.I.T.T.
        - **Comuni**: destinazioni, navigatore e app di musica, Domotica, lingua, unita', permessi, servizio, avvisi, autovelox,
          messaggi, volante, tastiera, video in movimento, manovra sul quadro strumenti, avvio automatico, nazioni e ultima radio, app
          recenti, prezzo del carburante, garage e storici. Anche **quali schede** ha la dashboard del telefono, che non e' lo schermo
          di un'auto: gli stili pero' sono gli stessi dell'auto in uso.
        - **Una preferenza nuova** e' comune finche' non la si aggiunge a `CarScreens.PER_CAR`; quelle che finiscono in `_style` sono
          gia' per auto. Il resto del codice legge le chiavi di sempre, che sono dell'auto in uso; le altre stanno in
          `car_screen_<id>`. Il cambio e' **una sola scrittura** di un solo file (copia, configurazione nuova e auto in uso insieme):
          interrotto a meta' resta tutto com'era o tutto cambiato. Una copia rovinata non si applica, e resta la schermata di adesso.
        - **Backup**: comprende le schermate di tutte le auto, senza targa ne' telaio, con le stesse correzioni delle altre
          impostazioni (app e widget che mancano, immagini). Un widget Android usato da un'altra auto non si libera.
        - Test `CarScreensTest`. Provato il 24/12 sul Realme col DHU, con due auto finte: accensione con le due schermate identiche;
          cambio a mano dal garage e dal telaio di un adattatore Wi-Fi finto (`tools/elm327_finto.py`: il simulatore interno non
          cambia mai auto); schermo diviso con YouTube aperto (stesso processo e stessa attivita') e la radio in onda (stesso lettore
          audio); copia, spegnimento con e senza domanda; dashboard del telefono, che tiene le sue schede; app chiusa di forza 16
          volte attorno al cambio, sempre una configurazione intera. Per provare: `DebugObdActivity --ez car_screens true`,
          `--es use_car <id>`. **Non provati** in auto, sul Pixel 7, con widget Android veri, con zoom e risoluzione diversi fra le
          due auto e un backup vero da un telefono a un altro (solo nei test).
      - **Distributori e prezzo automatico anche in Francia e Spagna** (`obd/FuelCountries.kt` paese e scelta della benzina,
        `obd/FuelAbroad.kt` lettura dei file; il resto in `FuelPrices.kt`, `FuelStops.kt`, `FuelStopsCard.kt`). In Italia dati, regole e
        copia sul telefono sono quelli di prima. Fonti viste il 24/12/2026 sulle pagine ufficiali:
        - **Francia, dentro**: «flux instantané» di [prix-carburants.gouv.fr](https://www.prix-carburants.gouv.fr/rubrique/opendata/),
          preso dal portale del ministero dell'Economia
          ([data.economie.gouv.fr](https://data.economie.gouv.fr/explore/dataset/prix-des-carburants-en-france-flux-instantane-v2/),
          pubblicato dalla DGCCRF). Licence Ouverte 2.0: riuso libero citando fonte e data. Niente chiave ne' registrazione, al piu' 50.000
          richieste al giorno. Tutto il paese (9.850 distributori) in un CSV con le sole colonne che servono, 0,65 MB compressi, letto a
          flusso; si aggiorna ogni 10 minuti e ogni prezzo ha il suo giorno. **Insegne non pubblicate**: la scheda mostra via e paese.
          L'originale, lo zip di `donnees.roulez-eco.fr`, **su Android 11 non si scarica**: il suo certificato risale solo alla radice Sectigo
          R46, che li' non c'e' (il portale manda anche la catena vecchia).
        - **Spagna, dentro**: servizio REST del ministero (MITECO), quello del Geoportal Gasolineras. Si puo' riusare citando la fonte
          («Origen de los datos: Ministerio para la Transición Ecológica y el Reto Demográfico») e la data, senza far credere che il
          ministero appoggi l'app: sono le condizioni generali dei [dati aperti del MITECO](https://www.datosabiertos.miteco.gob.es/es/aviso-legal.html),
          le stesse che [datos.gob.es](https://datos.gob.es/es/noticias/reutilizacion-de-informacion-del-sector-publico-apps-de-combustible)
          riporta per le app sui carburanti. La scheda del dataset non c'e' piu' (404): una licenza scritta apposta per questo servizio non
          l'ho trovata. Niente chiave ne' registrazione, nessun limite dichiarato, aggiornato ogni mezz'ora. L'indirizzo che si trova in giro
          (`sedeaplicaciones.minetur.gob.es`) da' errore 503: risponde `energia.serviciosmin.gob.es`. Tutti i prodotti insieme sono 12,3 MB
          non compressi, percio' si chiede il file nazionale del solo carburante dell'auto (gasolio 4,3 MB, benzina 95 4,2, GPL 0,4). Il
          giorno del singolo prezzo non c'e': vale quello del file, che dice «prezzi in vigore in quel momento».
        - **Germania, fuori**: i prezzi (MTS-K) arrivano da servizi autorizzati; quello aperto, [Tankerkönig](https://creativecommons.tankerkoenig.de/),
          e' CC BY 4.0 ma vuole una chiave personale approvata a mano, solo ricerche entro 25 km da un punto, e soprattutto vieta le
          richieste non avviate dall'utente e i filtri che l'utente non ha chiesto: la scheda si aggiorna da sola, scarta i prezzi
          sbagliati e ne mostra al piu' cinque. Una chiave messa dall'utente non cambia queste regole, quindi non la si chiede. Un file nazionale
          coi prezzi di adesso non c'e' (lo storico e' solo per uso non commerciale). In Germania la scheda dice «Non disponibile qui».
        - **La posizione non esce mai**: sempre file nazionali interi, filtrati qui. Stesse regole dell'Italia: una volta al giorno, ogni 3
          giorni su rete a consumo (la prima volta subito), un'ora dopo un errore. Una copia per paese, fuori dal backup.
        - **Paese**: quello della rete dell'operatore, come per gli autovelox, creduto solo se il punto gli sta intorno; senza campo
          l'ultimo visto, senza SIM confini approssimati. Al confine l'elenco mescola le due copie, se quella dell'altro paese ha meno di 30
          giorni, e se ci sono tutti e due scrive FR, ES o IT; il controllo dei prezzi troppo bassi resta per paese, se no quelli spagnoli accanto ai
          francesi sembrerebbero errori. Col telefono agganciato a un'antenna oltre confine vale quel paese: in quel caso anche in Italia il
          costo del viaggio puo' usare la mediana francese.
        - **Carburanti** col nome della pompa, che non si traduce: Gazole, E10, SP95, SP98, E85, GPLc; Gasóleo A, 95 E5, 95 E10, 98 E5,
          98 E10, GLP. In Configura «Benzina in Francia e Spagna»: 95 anche E10 (di base), 95 senza E10, 98. L'E10 non va bene per
          tutte le auto: ogni riga dice quale benzina e'. Fuori gasoli «premium» e metano, come in Italia.
        - **Self o servito** non lo dicono ne' la Francia ne' la Spagna: al suo posto c'e' il nome del carburante, e la mediana del costo
          conta tutti. Prezzi vecchi come in Italia: segnati oltre 8 giorni, fuori oltre 30 (in Francia il GPL si aggiorna di rado, quindi
          una parte dei distributori non si vede). Autostrada: in Francia lo dicono i dati, in Spagna si riconosce dall'indirizzo («AUTOPISTA», «AP-7»).
        - **Fonti dei dati** in Configura della scheda, con licenze e posizione; con dati francesi o spagnoli la fonte e' anche sulla
          scheda, in una riga sua.
        - Chiavi: `fuel_petrol` (scelta, vale per tutte le auto del garage); `fuel_abroad_*` e' stato, fuori dal backup. Prove: `DebugObdActivity --es at 48.8566,2.3522 --es iso FR`,
          `--es petrol 95e5`. Test: `FuelAbroadTest`, con dati inventati nel formato vero.
        - Provato il 24/12 sul Realme (Android 11) col DHU, dati veri scaricati dal telefono e posizioni inventate: Milano e Ventimiglia con gli stessi
          elenchi di prima della modifica; Parigi, Nizza, Madrid, Las Palmas (gasolio, benzina 95 con e senza E10, 98); etanolo in Spagna («non ci
          sono prezzi»); Friburgo («Non disponibile qui»); confine di Ventimiglia e di Kehl coi due paesi; mediana e giorno nella scheda Consumi che
          cambiano col paese; scelta della benzina e fonti dal menu. Elenchi e mediane di Parigi, Nizza, Madrid e Las Palmas (GPL compreso)
          coincidono con un calcolo fatto a parte sugli stessi file. Provati la sera, sempre sul Realme col DHU: il tocco su un distributore di
          Parigi e di Madrid apre Maps col percorso fin la'; col carburante finto al 6 % l'avviso propone un distributore di Parigi e il tocco
          avvia la navigazione; «Prendi il prezzo dai distributori vicini» dei rifornimenti offre prezzi e mediana di Parigi e Madrid (senza
          salvare il rifornimento); scheda, menu e fonti in inglese, francese, tedesco e spagnolo (la prima riga si tagliava
          in tedesco e spagnolo: vedi «0.33.0»). **Non provato**: all'estero e in auto, il paese preso davvero dalla
          rete, il roaming, la rete a consumo e il telefono senza rete, la navigazione con Waze, il Pixel 7 e Android diversi dall'11.
      - **Meteo lungo il percorso** (`drive/RouteRule.kt` le regole, `drive/RouteWeather.kt` il resto, `strings_route.xml`; **di base
        spento**, in Avvisi di viaggio): con una destinazione avviata da OpenBoxAuto e la navigazione di Google Maps dice se piu' avanti e'
        prevista pioggia forte, neve o rischio di ghiaccio, e fra quanto, circa. Un avviso per fenomeno, ripetuto solo se peggiora, con
        precedenza, voce e silenzio degli altri avvisi di viaggio; nella pagina Meteo a schermo intero una riga di riepilogo.
        - **E' una stima**: Maps non da' il percorso, solo tempo e distanza che mancano. Si guardano fino a 10 punti sulla linea retta fra
          l'auto e l'arrivo, e l'ora in cui ci si passa e' in proporzione all'arrivo previsto. Nessun servizio che calcola percorsi.
        - **Quando tace**: meno di 25 km o 20 minuti, piu' di 600 km o 8 ore; strada molto piu' lunga della linea retta; tempo e distanza
          che non tornano; troppi punti in mare; dati mancanti o piu' vecchi di 45 minuti. Di neve e ghiaccio non si dice niente per i
          punti oltre 500 m piu' in alto dei vicini: in galleria o a fondovalle si passa altrove. Il riepilogo lo scrive.
        - **Soglie**: pioggia da 4 mm/h (piu' grave da 10), temporale da 2; neve da 0,2 cm/h (da 1,5); ghiaccio a 0 °C o meno con strada
          bagnata o nebbia, o pioggia che gela. Pioggia e neve solo con probabilita' di almeno il 40%. Se e' gia' stato detto «possibile ghiaccio»
          per dove si e' adesso, quello lungo il percorso si trattiene, tranne la pioggia che gela.
        - **Che cosa esce dal telefono**, solo in viaggio e solo se acceso; lo dice la finestra che lo accende. A Open-Meteo i punti, estremi
          compresi, arrotondati a 0,1° (circa 10 km), in una richiesta sola ogni mezz'ora e al massimo 16 per viaggio. Al servizio
          indirizzi di Android (Google) l'indirizzo della destinazione, una volta per viaggio. Niente nel registro.
        - **Open-Meteo**: gratuito per uso non commerciale, sotto le 10.000 richieste al giorno, citando la fonte (CC BY 4.0), come gia' fa
          la scheda Meteo.
        - **Limiti**: con Waze non funziona, perche' non pubblica tempo e distanza; ne' con una destinazione scelta dentro Maps.
        - Test `RouteRuleTest`. Prova in debug: `DebugRouteActivity --es sky rain|storm|snow|ice|clear|mountain|sea|offline|real`.
          Provato il 24/12 sul Realme (Android 11) col DHU, viaggio finto Milano-Bologna: accensione solo dopo la spiegazione, Annulla,
          spegnimento; previsioni finte di pioggia (detta una volta, ridetta quando peggiora), neve, ghiaccio (trattenuto con «possibile
          ghiaccio» gia' attivo), sereno, montagna, mare e rete assente; tocco sulla striscia, riepilogo, °F. Poi una richiesta vera a
          Open-Meteo e la ricerca di un indirizzo vero e di uno inventato. Nel registro nessun posto. **Non provati**: in auto, un viaggio vero
          con la navigazione di Maps aperta da una destinazione dell'app, se la stima ci prende, la voce ascoltata nelle casse, l'aggiornamento
          dopo mezz'ora, le altre lingue sullo schermo.
    - **0.33.0** (27/12/2026; comandi vocali per radio, strada e distributori, scheda Chiamate, backup automatico, provenienza dal Play Store senza PC, Meteo e Navigazione piu' leggeri; provata col DHU, non ancora in auto):
      - **Installare con la provenienza dal Play Store** (`tools/installa.ps1`): il 26/12, in auto, sul Pixel 7
        OpenBoxAuto non c'era piu' in Android Auto. Causa letta il 28/12, vedi sotto. Lo script aggiorna l'app da PC
        dichiarando `com.android.vending`, senza mai disinstallare, e dice la provenienza prima e dopo; `-SoloLettura` la legge
        soltanto. Vale per l'ultima installazione: un aggiornamento fatto in un altro modo la cambia.
        - Provato il 26/12 sul Realme: installa, impostazioni e viaggi identici, e dice che ColorOS scrive comunque «pc».
        - Provato il 28/12 sul Pixel (Android 17), dalla 0.29.0 alla 0.34.0: la provenienza resta, impostazioni e viaggi identici.
        - **Perche' era sparita**, dal registro di Android Auto (`dumpsys activity service com.google.android.projection.gearhead/.service.GearheadService`,
          sezioni «Rejected Apps» e «Last returned launcher components»): senza provenienza, a ogni collegamento con l'**auto vera** l'app era
          scartata («not available for category=NAVIGATION»), col DHU mai. In auto partiva solo perche' riaperta da sola come ultimo
          navigatore usato (sul DHU); al viaggio dopo l'ultimo era un altro, e nell'elenco non c'era. Quindi vederla sul DHU non dice
          niente sull'auto.
        - **In auto non basta** (30/12/2026, Pixel 7, con provenienza Play): Android Auto chiede al Play Store di chi e' l'app, vedi «Se OpenBoxAuto
          sparisce». Per Google serve un'installazione vera dal Play Store, anche dal canale di test interno.
      - **Provenienza dal Play Store, senza PC** (`InstallSourceUi.kt`, `service/Reinstall.kt`, `strings_install.xml`): pulsante in
        Diagnosi e nel passo Android Auto della configurazione guidata. L'app si reinstalla da sola, stessa versione, dallo stesso
        APK, dichiarando `com.android.vending`; si chiude, si riapre e dice com'e' andata. Le impostazioni restano.
        - Il servizio esce quando il suo APK sparisce, e senza Wi-Fi nessuno lo riavvierebbe: lo rilancia la stessa shell, dall'APK
          nuovo. Quindi va anche in viaggio, purche' il servizio fosse attivo prima.
        - Con un viaggio aperto non parte (l'app e' gia' sullo schermo dell'auto). Se un aggiornamento fatto in un altro modo toglie la
          provenienza, lo dice «Da sistemare», con «Lascia cosi'» per non ricordarlo piu'.
        - Provato il 26/12 sul Realme: 24 s in tutto, preferenze identiche, servizio ripartito senza usare il Debug wireless. ColorOS non
          accetta la provenienza, e l'app lo dice. **Non provato**: sul Pixel (Android 17), a Wi-Fi spento, in auto.
        - Guida iniziale e «Installazione» dicono ora che *Origini sconosciute* puo' non bastare, e che cosa fare.
      - **Comandi vocali per radio, strada, distributori e parcheggio** (`car/VoicePhrases.kt` e `radio/RadioVoice.kt` le regole,
        `car/VoiceTasks.kt` le azioni, `strings_voice.xml`), nelle cinque lingue insieme. L'elenco di che cosa si puo' dire e' sul telefono, in
        Voce → «Che cosa si puo' dire».
        - **Radio**: «metti Radio Deejay», «radio Deejay», «accendi / ferma / spegni la radio», «prossima stazione», «stazione precedente».
          Si cerca fra le preferite e l'ultima ascoltata, poi nell'elenco dei paesi scelti; vince il nome piu' uguale, e i nomi capiti male
          si tollerano se i numeri tornano (105 non e' 101). Con piu' stazioni ugualmente probabili («radio Rockstar») dice i nomi e apre
          la pagina Radio, non indovina. Senza la parola «radio» («metti Deejay») dall'elenco parte solo un nome uguale, e «suona» e «play»
          valgono solo per le proprie: di solito sono canzoni, e vanno all'assistente.
        - **Strada**: «portami a casa», «vai al lavoro», il nome dato al Preferito, anche da solo; col navigatore scelto. Se l'indirizzo
          manca lo dice. Solo nomi uguali: «portami a Casale» va all'assistente.
        - **Distributori**: «distributore piu' economico», «distributore piu' vicino»: dice insegna, prezzo e distanza in linea d'aria e parte. Raggio e
          carburante sono quelli della scheda. I prezzi si scaricano solo con la scheda Distributori accesa: a scheda spenta usa quelli
          che ci sono, se no lo dice.
        - **Parcheggio**: «dove ho parcheggiato» avvia la strada a piedi, come la scheda. «Ricorda il parcheggio» risponde che si salva da solo
          scollegando l'auto: a mano l'app non lo fa.
        - **Che cosa vince**: i comandi dello schermo, il nome esatto di un pulsante della Domotica, il nome esatto di un'app, poi questi, e per
          ultime le app dal nome somigliante. Quindi «radio» da sola e «metti la radio» aprono la pagina Radio, «metti Spotify» l'app, «vai a home» la
          schermata iniziale e «vai a casa» la strada. In inglese «go home» resta la schermata iniziale: per la strada «take me home».
        - Le risposte si vedono e si sentono (`CarVoice`); quando parte una radio si vedono soltanto. La frase detta non va piu' nel registro,
          solo che tipo di comando era; il nome della radio cercata non esce dal telefono.
        - Test `VoicePhrasesTest` e `RadioVoiceTest`: circa 350 frasi nelle cinque lingue, casi ambigui, e ogni esempio dell'elenco nell'app.
          Per provare senza parlare: `DebugVoiceActivity --es text "'metti radio zetta|metti radio zeta'"` («|» separa le ipotesi).
        - Android Auto mostra al massimo tre messaggi al minuto per app e scarta gli altri senza dirlo (visto sul simulatore): ogni risposta ne
          usa uno solo, e «Carico le stazioni…» esce solo se l'elenco tarda piu' di un secondo e mezzo. Quello che si sente non ha limiti.
        - **Provati** il 27/12/2026 su un Realme X2 Pro (Android 11) col simulatore dell'auto, scrivendo la frase: radio (avvio, avanti,
          indietro, ferma, accendi, spegni, preferite, nome inventato, piu' stazioni), destinazioni con Maps e con Waze e senza indirizzo,
          distributori nei due ordini, senza carburante scelto e a scheda spenta con e senza prezzi, parcheggio con e senza posto, schermo diviso,
          risposte a voce, registro senza la frase, elenco sul telefono nelle cinque lingue, e i comandi di prima. Con una navigazione gia' in
          corso Maps chiede «Uscire dal navigatore?», come toccando la scheda. Se il navigatore parla sopra la risposta, questa si ripete.
          **Non provati**: senza rete, e il messaggio «Carico le stazioni…». **Da provare in auto**: la voce vera, coi nomi delle radio come li
          scrive il riconoscimento, e il microfono con la radio accesa.
      - **Backup automatico** (`AutoBackup.kt`, `AutoBackupRules.kt`, `AutoBackupFolder.kt`, `AutoBackupUi.kt`; sezione «Backup», **spento di
        base**). Ogni giorno, settimana (di base) o mese, e solo se qualcosa e' cambiato, una copia nella cartella scelta col selettore di
        Android (permesso persistente). Anche la cartella di un'app cloud, se il telefono la offre: l'app non carica niente in rete da sola, lo
        dice prima di accendere.
        - **Che cosa c'e' nel file**: lo stesso zip di «Esporta configurazione» (impostazioni, sfondi, suoni) con le stesse caselle e gli stessi
          valori di base: indirizzi delle destinazioni, diario, guasti e rifornimenti si', luoghi del diario no. Si vedono e si cambiano prima di
          accendere e dopo. Mai targa, telaio, chiave adb e domotica. **Non e' cifrato**: chi apre la cartella lo legge.
        - **Quando**: `JobScheduler` ogni 12 ore senza svegliare il telefono apposta, e all'apertura dell'app perche' ColorOS la congela. Mai con
          l'auto collegata. Le app aperte di recente, l'ultima radio e simili, da sole, non contano come cambiamento. «Fai adesso» non fa un
          doppione: se niente e' cambiato e l'ultima copia c'e' ancora, lo dice.
        - **Scrittura**: nome provvisorio `.zip.part`, rilettura e confronto con l'impronta, poi il nome vero
          `OpenBoxAuto-auto-<data>_<ora>.zip`. Dove non si puo' rinominare si scrive col nome vero e si rilegge; un file tagliato il ripristino
          lo rifiuta. Un file rimasto a meta' per una chiusura si toglie la volta dopo.
        - **Copie vecchie**: se ne tengono 5 (o 3, o 10). Si tolgono solo dopo una copia nuova riletta, e solo quelle scritte da questa
          installazione, se riferimento, nome e misura sono ancora gli stessi. Backup a mano, file rinominati e copie di un'installazione
          precedente restano: quelle, se non servono, le cancella l'utente.
        - **Se non riesce** (cartella sparita, permesso revocato, spazio finito, copia riletta diversa): lo dicono «Da sistemare» e la sezione, con
          la data dell'ultima riuscita. Nessuna notifica; da sola riprova dopo almeno 6 ore.
        - **Dopo una reinstallazione**: «Ripristina da una copia automatica», nella sezione Backup e al primo passo della configurazione
          guidata: scelta la cartella, elenca le copie dalla piu' recente e apre il ripristino di sempre. Poi chiede se continuare nella stessa
          cartella. Accendendo il backup dove ci sono gia' copie, prima offre di ripristinare l'ultima.
        - Stato e cartella in `auto_backup`, fuori dal file (non comincia per «openbox»). Nel registro mai la cartella.
        - **Limiti**: con una cartella cloud si controlla cio' che l'app cloud rilegge, non che l'abbia caricato; se non dice la misura dei file,
          le copie vecchie non si tolgono. Android 11 e successivi non lasciano scegliere la radice della memoria (visto sul Realme, dove «Crea nuova
          cartella» basta) e di norma nemmeno Download: serve una cartella dentro. Se ColorOS ferma l'app e non la si apre, la copia aspetta.
        - Prove: `AutoBackupTest` (date, orologio sbagliato, spazio finito, copia rovinata, cartella sparita, chiusura a meta', niente
          rinomina, file dell'utente), con una cartella finta, e `ManifestJobsTest`. **Sul Realme (Android 11, 27/12)**, con una cartella di prova
          nella memoria del telefono: selettore, caselle, accensione con la prima copia, «Fai adesso» senza cambiamenti (nessun doppione) e dopo un
          cambiamento (seconda copia), file riletto dal PC (dentro niente targa, telaio, chiave adb o domotica), cartella sparita e tornata, elenco
          delle copie anche ad app senza memoria della cartella, ripristino aperto fino alla conferma, lavoro periodico registrato, rimesso dopo
          una chiusura forzata e tolto spegnendo; forzato con l'auto collegata, rimanda. Schermate in italiano e tedesco. **Dopo la 0.33.0** si e'
          visto che ad auto scollegata le copie non partivano da sole: vedi sotto, anche per le prove seguenti. **Non provati** nella 0.33.0: una copia
          fatta dal lavoro periodico ad auto scollegata, ColorOS che congela l'app per giorni, il ripristino portato fino in fondo da una copia
          automatica, le copie vecchie tolte da una cartella vera, il permesso revocato, le schermate in inglese, francese e spagnolo, un'app
          cloud, una scheda SD, una reinstallazione vera.
      - **Scheda «Chiamate»** (`calls/`, `car/CallsCard.kt`, `car/CallsStyle.kt`, `CallsActivity.kt`, `strings_calls.xml`; di base spenta): fino a
        6 contatti scelti dall'utente, da chiamare dallo schermo dell'auto. Tocco, conferma grande («Chiamo Anna?», Chiama o Annulla) che si
        chiude da sola dopo 8 secondi, telefonata. Quattro stili con anteprima: Cerchi, Riquadri, Elenco, In primo piano. Se non ci stanno tutti,
        «Altri» gira le pagine.
        - **Contatti**: si aggiungono sul telefono, uno alla volta, col selettore di Android, che da' all'app solo quel numero: il permesso di
          leggere la rubrica non c'e' nel manifest. Per questo niente foto, solo le iniziali su un colore: la foto senza quel permesso non si legge.
          Nome e ordine si cambiano, la rubrica no.
        - **Permesso** `CALL_PHONE`, chiesto spiegando perche' solo quando si aggiunge il primo contatto. Senza, il tocco apre il tastierino col
          numero pronto: sull'auto nel riquadro, dove si puo' toccare il tasto verde; sul telefono, sul telefono.
        - **Come parte** (`Calls.kt`): `TelecomManager.placeCall`, cioe' una richiesta al sistema e non un'app da aprire. Nel riquadro non si apre
          niente, e non serve lanciare qualcosa sul display 0. Nel codice di Android (letto il 25/12, ramo principale: Telecom) la schermata della
          telefonata va all'app di telefono dell'auto, se ce n'e' una attiva, altrimenti a quella del telefono; l'audio segue la strada delle
          telefonate normali, e un'app non la sceglie. Android Auto le gestisce di suo col vivavoce Bluetooth: **che lo faccia anche con queste, e
          che cosa si veda sopra OpenBoxAuto, va provato in auto**.
        - **Telefono bloccato o a schermo spento**: `placeCall` non apre schermate e il blocco non dovrebbe fermarla. Da provare, anche per il
          tastierino nel riquadro.
        - **Durante una telefonata**, anche che squilla o di un'app, la scheda lo dice al posto dei contatti e non ne fa partire un'altra. Lo si
          capisce dalla modalita' dell'audio, senza permessi: niente registro delle chiamate, niente numeri in arrivo, niente nome di chi chiama.
          Android non dice com'e' andata la richiesta: se in 15 secondi la linea non si occupa, la scheda scrive che la telefonata non e' partita.
        - **Mai con un tocco**, solo dal tastierino: numeri d'emergenza (quelli del paese li dice il telefono, `isEmergencyNumber`), numeri fino a
          4 cifre anche col prefisso davanti, i 116xxx, codici con * o #, numeri con pause.
        - **Due SIM senza una predefinita**: Android chiede ogni volta quale usare, probabilmente sul telefono; la schermata e la scheda lo dicono.
          Senza SIM lo si dice invece di provare.
        - **Riservatezza**: nomi e numeri sono dati di altre persone. Cifrati in `no_backup/` con una chiave del Keystore (`SecretFile.kt`, la stessa
          cifratura della Domotica, che ora la usa da li' con gli stessi file e la stessa chiave), fuori dal backup; nel registro solo il posto
          nell'elenco. Sul telefono si vedono le ultime tre cifre. I contatti sono comuni a tutte le auto, lo stile e' di ogni auto.
        - Test `CallRulesTest`, `CallsFitTest`. Prova in debug: `DebugCallsActivity --ei fill 5` mette contatti finti **senza numero**: non possono
          chiamare nessuno, e il registro scrive «avrei chiamato»; `--ez permission true` fa credere
          concesso il permesso solo a loro (i contatti veri guardano sempre quello vero, e nella release non ha effetto); `--es line ringing|busy|free|real` finge la linea.
          **Provata il 27/12 sul Realme col simulatore dell'auto, solo con contatti finti e permesso finto**: i quattro stili con 1, 3 e 6 contatti
          a schermo intero e con 6 nello schermo diviso, le anteprime, le pagine di «Altri», la scheda vuota; la conferma che si chiude da sola dopo
          8 secondi, Annulla, Chiama («avrei chiamato» nel registro) e l'avviso dopo 15 secondi che non e' partita; la linea che squilla o e'
          occupata, anche se si occupa a conferma aperta: non ne parte un'altra; senza permesso, «avrei aperto il tastierino». Sul telefono:
          la schermata, l'ordine, togliere un contatto, le finestre del nome e della spiegazione del permesso, la scheda sulla dashboard. Lo stesso in tedesco
          (scheda, conferma, schermata). Il punto di casa della Domotica, salvato prima dello spostamento della cifratura, si legge ancora.
          **Non provati**: il permesso vero e una telefonata vera, quindi l'audio, la schermata di Android Auto e il telefono bloccato; il selettore
          dei contatti (mostra la rubrica vera), il salvataggio di un nome cambiato, il tastierino vero, anche nel riquadro; due SIM; francese e spagnolo
          a schermo. I pulsanti della Domotica salvati prima dello spostamento: su quel telefono non ce n'erano.
      - **Scheda Navigazione piu' leggera: 10 fotogrammi al secondo in attesa, 15 con un viaggio** (erano 15 e 30; `IconClock.CALM_FPS`,
        `TRIP_FPS`), sugli stessi istanti delle icone del Meteo: insieme fanno 20 fotogrammi, non 25. Misurato il 24/12 sul Realme col DHU, stile
        Strada, manovra finta (app, composizione dello schermo e Android Auto): in attesa da 105% a 80% di un core, in viaggio da 135% a 97%,
        in viaggio col Meteo da 141% a 115%. Test `IconClockTest`. **Non provati**: in auto, con Google Maps che guida davvero, gli altri
        stili, la dashboard del telefono.
      - **Scheda Meteo piu' leggera: le icone si muovono a 10 fotogrammi al secondo, tutte insieme** (`IconClock.fps`), solo sul cruscotto; la
        pagina Meteo a tutto schermo resta a 30. Ogni fotogramma, anche di un'icona piccola, fa ricomporre lo schermo al telefono e
        ricodificare il video per l'auto: cinque icone ognuna col suo tempo tenevano il cruscotto a 30. Misurato il 24/12 sul Realme col DHU
        (app, composizione dello schermo e Android Auto, 10 secondi): Meteo e Agenda da sole da 140% a 82% di un core, il cruscotto con
        tutte le schede da 133% a 98%. Test `IconClockTest`. **Non provati**: in auto, pioggia, neve e temporale (li' i movimenti veloci si vedono
        piu' a scatti), gli altri stili, la dashboard del telefono.
      - **Distributori: prima riga piu' corta in tedesco e spagnolo** («bis 10 km Luftlinie», «10 km en línea recta»), che nelle schede strette
        si tagliava. Misurata col carattere del telefono anche con «Autogas (LPG)» e 50 km, e vista sul Realme col DHU nelle due lingue.
      - **Distributori: il giorno del prezzo si vede in tutte le lingue** (`FuelStopsCard.kt`). Coi dati italiani, in una scheda stretta,
        «Selbstbedienung», «Autoservicio», «Libre-service» e «Self-service» lo spingevano fuori. Ora, se anche una sola riga non ci sta col
        carattere piu' piccolo, in tutto l'elenco il giorno passa davanti e si taglia semmai il servizio. In italiano ci sta: resta «Self · 22/12».
        Visto il 24/12 sul Realme col DHU: tedesco, spagnolo, francese e inglese col giorno intero; italiano identico punto per punto, a 10 e a
        50 km. Vista anche la dashboard del telefono nelle cinque lingue: in verticale ci sta
        tutto e l'ordine resta «Selbstbedienung · 22.12.», in orizzontale il giorno passa davanti dove serve (tedesco, spagnolo, francese). Li' vanno
        anche Francia e Spagna con la fonte, Configura coi dati e il tocco, che apre Maps verso Madrid. Provato anche l'elenco
        misto al confine di Ventimiglia col telefono in tedesco, sull'auto e sul telefono: «21.12. · IT Sel…» accanto a «24.12. · FR E10»; negli elenchi
        misti il giorno e' davanti in tutte le righe, in ogni lingua e anche nelle schede larghe. Visto sulla dashboard
        del telefono, in italiano e in tedesco, anche il confine fra Irun e Hendaye: «21/12 · FR E10» accanto a «27/12 · ES 95 E5», con le due
        fonti in alto. Sullo schermo dell'auto simulata la scheda e' stretta e «ES 95 E5» si tagliava prima di dire E5 o E10:
        dove non ci sta diventa «ES E5», «ES E10» o «ES 98» in tutte le righe. **Non provato** in auto.
    - **0.33.1** (27/12/2026; copie automatiche che partono da sole, sigle della benzina intere; provata sul telefono e col DHU, non ancora in auto):
      - **Backup automatico: le copie ora partono da sole**. Nella 0.33.0, ad auto scollegata, il controllo ogni 12 ore e quello all'apertura
        dell'app si fermavano per un errore, senza dirlo: si salvava solo accendendo il backup e con «Fai adesso». Chi l'ha acceso nella 0.33.0
        non deve rifare niente: aggiornata l'app, la prima copia si fa da sola quando tocca.
        Provato il 27/12 sul Realme (Android 11) senza auto, con una cartella di prova e la data dell'ultima copia spostata indietro: tre copie
        dal controllo periodico, forzato, e una aprendo l'app; tenendone 3 si toglie solo la piu' vecchia fatta dall'app, mentre un file dell'utente
        e una copia di un'altra installazione restano. Schermate viste anche in inglese, francese e spagnolo, con l'avviso di cartella
        sparita negli ultimi due. **Non provati**: il controllo che scatta da solo dopo 12 ore, ColorOS che congela l'app per giorni, un ripristino portato fino in
        fondo da una copia automatica, il permesso revocato, un'app cloud, una scheda SD, una reinstallazione vera.
      - **Distributori: la sigla della benzina non si taglia piu'**. Nella scheda stretta dell'auto, al confine, la 98 francese diventava «FR SP…», come
        la SP95: ora le sigle corte valgono anche per la Francia («FR 98», «FR E5»). «95 E10» si tagliava in italiano anche se ci stava.
        Visto il 27/12 sul Realme col DHU, in italiano e tedesco: «ES 98», «FR 98» e «95 E10» interi; Milano e Ventimiglia identici a
        prima. «ES E10» e «FR E5» solo nei test: oggi in Spagna l'E10 l'hanno 28 distributori, il piu' vicino alla Francia a 54 km.
        Uguale in francese e spagnolo, anche a Ventimiglia: li' self e servito si tagliano ma si distinguono («IT Lib…» e «IT Av…», «IT Aut…» e
        «IT Co…»). In inglese, in miglia, le sigle ci stanno intere: «ES 95 E5», «ES 98 E5», «FR SP98»; self e servito «IT Self-…» e «IT Atte…», e
        negli Stati Uniti la data e' «12/27». **Non provato** in auto.
    - **0.34.0** (27/12/2026; video di YouTube a schermo intero, meteo senza alba e tramonto alle 00:00, secondo video dimostrativo; provata
      sul telefono e col DHU, non ancora in auto):
      - **Secondo video dimostrativo** (`docs/demo/openboxauto-demo-2.*`), con le funzioni che il primo non mostra. Per rifarlo in un'altra
        lingua i dati finti si scelgono: `DebugCallsActivity` e `DebugSmartActivity --es names "'Anna|Garage'"`, `DebugRouteActivity --es street`.
      - **Video di YouTube a schermo intero** (`car/YouTubeFull.kt`, `car/TubeRule.kt`, `car/ViewDump.kt`; chiave `youtube_full`, acceso di
        serie, riga nelle impostazioni dell'auto): da 600 dp di lato corto (schermi grandi, o «riquadri grandi» come sul Pixel) YouTube usa
        la grafica da tablet e il video occupa due terzi. Dopo un tocco nel riquadro si guarda per circa 12 s com'e' YouTube
        (`IOpenBoxService.youTube`: `dumpsys activity` per il posto di `watch_player`, `dumpsys media_session` per il titolo, 30 ms
        l'uno) e, se si e' aperto un video o ne e' stato scelto un altro, si scorre in su sul video come farebbe un dito. Chi esce dallo
        schermo intero ci resta finche' non sceglie un altro video. Nello schermo diviso il video e' gia' largo quanto
        il riquadro: va a schermo intero quando il riquadro si allarga («Intero», rapporto, barra), ogni volta, finche' non se ne esce
        (Indietro, pulsante del video, dito). Se nel riquadro c'e' YouTube, un tocco aspetta la lettura della schermata (al massimo 0,3 s). Il tasto F in YouTube 21.51 non fa nulla.
        **Provato** il 27/12 sul Realme (Android 11) col DHU, coi riquadri grandi finti (`wm density 320 -d <display>`, poi `reset`):
        dall'elenco, dalla miniatura, dai consigli, con la pubblicita', uscita con Indietro e col pulsante del video, tocco nella pagina,
        interruttore spento e acceso, schermo piccolo, schermo diviso. Il 28/12 anche sul Pixel (Android 17), riquadri
        grandi veri: elenco, miniatura e consigli in 1,5-2,5 s, Indietro, interruttore spento, schermo
        diviso (video largo quanto il riquadro). Dallo schermo diviso a «Intero» e al 7:3 e
        ritorno, anche con lo stesso video, 16 su 16; dopo Indietro resta piccolo. **Non provati**: in auto, l'uscita col dito (il DHU non
        scorre), questa versione sul Realme.
      - **Meteo: niente piu' «Alba 00:00» e «Tramonto 00:00»** dove il sole non sorge o non tramonta (oltre i circoli polari): le due voci
        non si mostrano. Visto il 27/12 sul Realme con posti finti: Kiruna (notte polare), Antartide (sole di mezzanotte) e Roma, dove restano.
    - **0.34.1** (28/12/2026; video di YouTube grande quando il riquadro si allarga, riquadro fermo su Android 17, titoli della radio puliti;
      provata sul Pixel col DHU e la radio sul Realme, non ancora in auto): i dettagli sono qui sopra e in `bug_risolti.md`.
    - **0.35.0** (28/12/2026; pagina Radio nuova ed equalizzatore; provata sul Realme col DHU, non ancora in auto):
      - **Pagina Radio nuova**, la stessa di OpenRadioTuner (`CarRadioActivity.kt`, `EqDialog.kt`, `EqView.kt`): stazioni a schede col logo
        grande, «Radio», «Cerca» e «Preferite» di lato (sotto, dove e' stretto) e in basso la barra di quella che suona; toccandola si apre
        il lettore grande con lo stile animato. In auto, da 480 dp di altezza, comandi e schede sono piu' grandi che sul telefono.
      - **Equalizzatore** (`RadioEq.kt`) a sette bande, dal lettore o dalle impostazioni della radio: preselezioni o curva libera, si sente
        subito. Neutro di base: il suono passa intatto. Lo stile «Equalizzatore» ora si chiama «Barre del suono».
      - **Schermo diviso di Android Auto**: la superficie resta larga come tutto lo schermo e cambia solo l'area visibile; la pagina Radio
        ora sta li' dentro (`CarPaneState.hiddenSides`). Cruscotto e tastiera no: a destra restano tagliati, come prima.
      - **Provato**: schermo intero, diviso di Android Auto, due riquadri, telefono in verticale, ricerca, lettore, giradischi,
        equalizzatore. **Non provati**: in auto, l'effetto dell'equalizzatore a orecchio, il Pixel.
    - **0.35.1** (28/12/2026; cruscotto e tastiera nello schermo diviso di Android Auto; provato sul Realme col DHU, non ancora in auto):
      - **Schermo diviso di Android Auto**: anche cruscotto e tastiera stanno nella parte che si vede e si riallargano da soli a schermo
        intero. La barra dei comandi a destra (Home, App, Dividi...) resta coperta finche' lo schermo e' diviso.
    - **0.35.2** (29/12/2026; barra dei comandi nello schermo diviso di Android Auto; provato sul Realme col DHU, non ancora in auto):
      - **Barra dei comandi nello schermo diviso di Android Auto**: sta nella parte che si vede. Fissa (dock): i riquadri finiscono prima
        dell'altra app (`SurfaceRenderer.paneReserve`), quindi anche YouTube e le altre app si vedono intere. A scomparsa: si sposta la
        linguetta e i riquadri restano larghi come prima.
      - **Riquadro schiacciato dopo un cambio di misura**: il servizio se ne accorge e lo ripara (`bug_risolti.md`).
    - **0.35.3** (29/12/2026; app intere con la barra a scomparsa e avvio del servizio; provato sul Realme col DHU, non ancora in auto):
      - **App intere anche con la barra a scomparsa**: nello schermo diviso di Android Auto i riquadri finiscono prima dell'altra app
        con tutte e due le barre. Senza dock arrivano fino al bordo vero, oltre il margine dell'area visibile (`KeyPad.rim`).
      - **Servizio che non ripartiva** (`bug_risolti.md`): l'avvio prova prima la porta dell'ultima volta e, se il Debug wireless non
        si annuncia piu', lo spegne e lo riaccende. Nella guida c'e' «Accoppiamento senza scadenza» (facoltativa).
    - **0.35.4** (29/12/2026; app intere anche a sinistra; provato sul Realme col DHU, non ancora in auto):
      - **App intere anche se Android Auto copre la sinistra** (`Compositor.setReserved`): succede col launcher aperto e, nelle auto
        con guida a destra, ogni volta che c'e' un'altra app accanto. Per provarla col DHU: `driverposition = right` nel `.ini`.
    - **0.35.5** (29/12/2026; stile della radio in grande e piu' codici OBD; radio provata sul Realme col DHU, OBD solo coi test, non ancora in auto):
      - **Stile animato della radio in grande** (`CarRadioActivity.heroPanel`): da 760 dp di larghezza visibile un riquadro a destra
        mostra lo stile, il nome, il brano e il pulsante dello stile; toccandolo si apre il lettore grande. Nella barra in basso resta
        lo stile in piccolo, se c'e' posto (non col Classico). Con «Dividi» e sul telefono provato, piu' stretti, la pagina e' quella di prima.
        `RadioFxView` disegna in scala. Provati i dodici stili. In OpenRadioTuner per Android c'e' da 640 dp.
      - **Riquadro schiacciato**: la riparazione non scattava se la misura nuova arrivava tardi (`bug_risolti.md`).
    - **0.35.6** (29/12/2026; vista sul Realme, non ancora in auto): lo stile radio «Voce K.I.T.T.» ha cinque colonne invece di tre, come in OpenRadioTuner.
      Il cruscotto OBD K.I.T.T. resta a tre.
    - **0.36.0** (29/12/2026; scelta con le anteprime vista sul Realme, gli stessi disegni visti a schermo
      intero in OpenCarScan, non ancora in auto): **venti stili nuovi del cruscotto OBD**, in tutto ventisei. Dieci ispirati ad auto
      vere (Stoccarda, Maranello, Torino, Oxford, Monaco, Dearborn, Kentucky, Suzuka, Parigi, Chivasso: solo la disposizione degli
      strumenti, niente marchi) e dieci di fantasia (Neon, Aviatore, Valvole, Terminale, Progetto, Rally, Endurance, Radica, Carta, Aurora).
      Sono descritti in un file (`resources/dev/openboxauto/obd/cruscotti.json`) e disegnati da `car/DashSkins.kt`: nome e testi in
      `strings_cruscotti.xml`. JSON e testi non si modificano a mano: li scrive `tools/stili.py` di OpenCarScan con `--in`;
      `DashSkins.kt` e' lo stesso file di OpenCarScan col pacchetto cambiato.
      Nella stessa versione (visti sul Realme, non ancora in auto) **dieci stili nuovi della radio**, in tutto ventidue, per la
      pagina e per la scheda: Corona, Matrice LED, Fiamme, Tramonto anni 80, Citta' di notte, Viaggio nello spazio, Altoparlante,
      Registratore a bobine, Pianoforte (si abbassano i tasti delle note che spiccano sulla media), Lampada lava. Stanno in `RadioStyle.kt`,
      uguali in OpenRadioTuner (Android e Windows): un ritocco va fatto in tutti e tre. `rnd` da' numeri a caso ma sempre gli stessi, cosi'
      stelle e finestre non saltano da un fotogramma all'altro.
    - **Canali tematici** (30/12/2026, 0.41.0; `radio/RadioFamily.kt`, `car/ChannelsDialog.kt`; regole uguali in OpenRadioTuner): sotto
      il disegno grande, accanto alle stazioni e nel lettore, un pulsante coi canali della stessa emittente: sito nello stesso dominio, o
      senza sito ma col nome che comincia come una di loro. Si cercano negli elenchi gia' scaricati. I siti che ospitano radio di tutti non contano.
    - **Radio che mancano dall'elenco** (30/12/2026, 0.41.0; come in OpenRadioTuner, da tenere uguali): Radio Browser non ha tutti i
      canali. RTL 102.5 Caliente, Napule' e Very Normal Christmas stanno in `radio/RadioExtra.kt` coi flussi del sito dell'emittente e si
      uniscono in memoria all'elenco dell'Italia (id `app-`); se Radio Browser li avra', restano i suoi. Per le altre, «Aggiungi una
      radio» nelle impostazioni della radio (`RadioAdd.kt`): si prova l'indirizzo (MP3, AAC, HLS, `.m3u`, `.pls`) e, se suona, va fra le
      preferite (id `mia-`); a Radio Browser non si dice. Togliendo la stella si perde l'indirizzo, quindi prima si chiede. Test `RadioExtraTest`, `RadioAddTest`.
    - **0.42.0** (2/1/2027; radio allineata a OpenRadioTuner 0.8.0; provata sul Realme e col DHU, non ancora in auto):
      - **Stesse funzioni, tranne quattro**: timer, sveglia, widget della Home e copia delle preferite restano solo in OpenRadioTuner, per scelta
        dell'utente. I file di `radio/` e le finestre in `car/` (`SettingsUi`, `ExtrasUi`, `MenuUi`, `CastUi`, `SkinUi`, `Skin`) vengono da
        li': un ritocco va fatto in tutti e due. `SettingsUi` sostituisce `EqDialog.kt`, `ChannelsDialog.kt` e le finestre radio di `CardSettings.kt`.
      - **Suono** (`RadioEq.kt`): piu' preselezioni, le proprie salvate col nome (tenendole premute si tolgono), stesso volume su tutte le
        stazioni, mono, bilanciamento, suono spaziale (Cuffie, Ampio, Stanza, Sala, Concerto) con l'intensita'.
      - **42 stili**; «Voce K.I.T.T.» della radio ora si chiama «Voce dell'auto» (id `kitt`, le scelte restano). Il cruscotto OBD non cambia.
      - **Gruppi, recenti, brani ascoltati, a caso** (`RadioGroups.kt`, `RadioHistory.kt`): da un gruppo, avanti e indietro restano nel gruppo.
        Cronologia e Bluetooth scelto restano fuori dalle copie delle impostazioni.
      - **Casse** (`RadioCast.kt`, `CastWire.kt`, `RadioDlna.kt`, `DlnaWire.kt`): Chromecast, Sonos e DLNA, solo dal telefono. In auto non si
        vedono neppure condivisione, ricerca del brano e «Aggiungi alla schermata Home», che aprirebbero altre app.
      - **Bluetooth** (`RadioBluetooth.kt`): il ricevitore e' spento finche' non si sceglie un dispositivo.
      - **Tema chiaro e colore dei comandi** (`Skin.kt`), a scelta: valgono per la pagina e le sue finestre; la scheda del cruscotto resta scura.
        `Skin.light` e' uno solo per tutta l'app, perche' pagina in auto e pagina sul telefono possono essere aperte insieme.
      - Le finestre si aprono al centro della parte che si vede (`Skin.place`). Col riquadro largo quello che sta in cima parte 24 dp piu' a
        destra: la freccia «Indietro» di Android Auto copriva il primo tasto.
      - **Non provati**: in auto, a orecchio, lo schermo diviso con queste finestre, casse vere e Bluetooth dell'auto.
    - **App bloccate in verticale** (es. Meteo di ColorOS): sul display dell'auto Android
      ruota il display (800x400 → 400x800) e l'app si vede in una striscia al centro. Bloccando
      la rotazione (`wm set-fix-to-user-rotation -d <id> enabled`) ColorOS la ristringe
      comunque in una finestra verticale (limiti 300–500 su 800). Su Android 11 senza root non
      si forza: `ignore-orientation-request` c'e' da Android 12L. Provato il 21/12, display
      riportato com'era.
    - **0.37.0** (29/12/2026; provata col simulatore OBD su Realme e DHU, non ancora in auto ne' con un cavo USB vero):
      - **Funzioni di OpenCarScan**: tutti i valori standard che l'auto da' (`obd/ObdPid.kt`), miglia e psi (`Units.kt`), cavi USB
        (`obd/ObdUsb.kt`), riassunto del viaggio (`obd/TripCalc.kt`), riproduzione sul cruscotto (`obd/Replay.kt`), grafico dal vivo,
        limiti e terminale di sola lettura (`ObdToolsActivity.kt`, `obd/ValueAlerts.kt`), riflesso sul parabrezza (`PhoneObdActivity`).
      - **Registrazioni**: quelle a mano vanno avanti a schermo spento (`RecordService.kt`). Il file e' ora `.ocs`, lo stesso di
        OpenCarScan, e si importa e si manda; i vecchi `.obr` si leggono ancora.
    - **0.38.0** (29/12/2026; provata col simulatore, **mai su un'auto vera**; uguali in OpenCarScan):
      - **Tutte le centraline** (`obd/Ecus.kt`, indirizzi e tipi di guasto in `moduli.txt`): col pulsante, ad auto ferma, si chiede a
        ogni centralina l'elenco dei guasti (UDS `19020D`) e il ricambio (`22F187`, F191, F189, F195; mai telaio o seriale). Marche con
        un elenco loro: gruppo Hyundai, gruppo Volkswagen, Ford, Toyota, Renault-Nissan, PSA, BMW, MG, Geely-Volvo, Mitsubishi, Subaru, Fiat-Jeep, Mercedes, GM e altre (indirizzi confrontati con Caruspex, MIT); le altre provano 700-7DE.
        La **740 non si chiede a nessuna marca sconosciuta ne' alle MG**: sulle ZS EV puo' far suonare l'antifurto (manuale OVMS). Prima si
        cerca chi risponde, a gruppi di 8 (`Elm327.present`), poi si legge (`Elm327.ecu`). Niente sessioni di diagnosi ne' cancellazione.
      - **Auto senza CAN** (0.39.0; provate solo col simulatore): righe `old` di `moduli.txt`, `Elm327.atOld`. Linea K: `ATSH81xxF1` e la
        prima richiesta apre il collegamento (coi protocolli 4 e 5; con ISO 9141 si prova il 5), guasti con `1802FF00`, `1800FF00` o `17FF00`, ricambio con
        `1A87`. J1850: `13` per Ford, `19FFFF00` per GM. Serve la marca; gruppo Volkswagen, BMW e Mini esclusi: protocollo e codici loro.
      - **Batteria delle elettriche** (`obd/Ev.kt`, `ev.txt` dai dati OBDb, CC BY-SA 4.0: lo scrive `tools/ev.py` di OpenCarScan):
        circa 300 nomi di modello di 50 marche (elettriche, plug-in, ibride) e una tabella per marca intera, scelti con marca e modello del garage. Vale anche per le auto che non danno nessun PID standard.
        I valori sono `ObdPid` coi numeri E0-EB, quindi vanno in grafici, limiti e registrazioni.
      - **Sola lettura**: gli indirizzi (`ATSH`, `ATCRA`...) e i servizi 19, 21 e 22 passano solo dentro `Elm327.at`, dalle tabelle;
        se poi l'adattatore non torna alle richieste standard il collegamento riparte e con lui non si riprova.
      - **Geely EM-i, EX5 e Volvo EX30** (0.38.1, 30/12/2026): centralina a `1DD01635`, da aciseau/geely-ex5-obd-mqtt-gateway e
        ifmeidan/ex-30-driver-display (MIT). Sulle EM-i **non ancora verificate**. A motore a 11 bit e batteria a 29 si cambia protocollo
        dentro `Elm327.at`; un'ibrida che si dichiara a benzina (PID 51) si interroga lo stesso.
      - **0.38.2** (30/12/2026), dalle risposte registrate su auto vere negli archivi OBDb: scale dichiarate dall'auto (PID 4F e 50,
        `ObdScales`); se piu' centraline danno valori diversi (ibride) vale quella col maggior numero di valori, e per la velocita' il piu' alto
        (`Elm327.best`); altri indirizzi in `moduli.txt`.
      - **0.38.3, tutti i modelli** (30/12/2026): di ogni valore vale la **prima** lettura che risponde e il primo formato credibile. Segno `m` in
        `ev.txt` = nome anche di auto a benzina: se ne' il nome (`Ev.surely`) ne' il PID 51 dicono elettrica o ibrida, serve prima una tensione
        di almeno 100 V. Ultima tabella per tutte: PID 9A, solo se l'auto lo dichiara. Un'auto muta alle richieste standard si interroga
        solo se il nome basta. Fonti in piu': profili WiCAN (GPL-3.0), LeapBat-SOH, esp32-obd2-phev.
      - Prova: `DebugObdActivity --es source sim --es ev Nissan:Leaf`, poi `--ez scan true`; `EcusTest`.
4. **Profili telefono**: scelta al collegamento, dashboard a widget, app a scelta (OBD).
5. **Streaming**: display secure + Widevine L3, prove con Netflix, Prime, Disney+.

## Compilare

Strumenti su `E:\Android` (SDK, cache di Gradle, chiave di debug), JDK 21 di sistema. Per il ricevitore AirPlay servono NDK
27.0.12077973 e CMake 3.22.1 dentro l'SDK; il sorgente di OpenSSL lo scarica la prima compilazione, in `app\.cxx`.

```powershell
.\build.ps1
```

L'APK esce in `app\build\outputs\apk\debug\app-debug.apk`.

## Pubblicare (GitHub Actions)

- **Debug**: ogni push su main avvia «Build debug» (`.github/workflows/build.yml`, JDK 21,
  Android SDK e Gradle 8.14.9 preparati dal runner, niente `E:\Android`). I push che toccano
  solo file `.md` o `docs/` non la avviano, e una build in corso non viene annullata dal push
  successivo: prima con le spinte ravvicinate risultavano build annullate con la X rossa. L'APK sta negli
  artefatti dell'esecuzione (Actions → l'esecuzione → Artifacts), o:
  `gh run download --repo jeko1975/OpenBoxAuto -n OpenBoxAuto-<versione>-debug-<sha7>`.
  La chiave di debug del runner cambia ogni volta: non si installa sopra un APK compilato in
  locale (prima `adb uninstall dev.openboxauto`, che cancella le impostazioni dell'app).
- **Release**: un tag `v<versionName>` (es. `v0.19.0`, deve coincidere con `versionName`)
  avvia «Release» (`release.yml`): firma con la chiave dei secret, verifica con `apksigner` che
  non sia quella di debug e pubblica `OpenBoxAuto-<versione>.apk` e il suo `.sha256` nelle
  Release. Le note sono quelle di `docs/releases/<versione>.md` (es. `docs/releases/0.22.0.md`), da
  scrivere **prima del tag**: inglese e sotto l'italiano, un paragrafo per riga perche' nelle
  release GitHub rispetta gli a capo. In fondo GitHub aggiunge il collegamento alle modifiche; senza il
  file restano solo le sue note, con un avviso nell'esecuzione. Un tag con `-` (es. `v0.20.0-beta1`) esce come
  pre-release. Da Actions → Release → Run workflow su main fa la stessa prova senza
  pubblicare (APK firmato fra gli artefatti, note nel riepilogo).
- **Play Store** (solo test interno): la prova da Actions lascia fra gli artefatti anche `OpenBoxAuto-<versione>-play`, col `.aab`
  firmato da caricare; ogni caricamento vuole un `versionCode` mai usato. La release passa da R8, che toglie il codice inutilizzato
  delle librerie ma lascia intero quello dell'app (perche', in `app/proguard-rules.pro`), e il pacchetto porta con se' i file con cui il
  Play Store legge gli errori, Kotlin e nativi. Le note nelle cinque lingue si incollano nella pagina della release.
- **Firma**: `app/build.gradle.kts` legge `OPENBOX_KEYSTORE_FILE`, `OPENBOX_KEYSTORE_PASSWORD`,
  `OPENBOX_KEY_ALIAS`, `OPENBOX_KEY_PASSWORD` dall'ambiente; nel repository non c'e' nessuna
  chiave (`*.jks` e `*.keystore` sono in `.gitignore`).

### Creare la chiave e caricarla nei secret (una volta sola)

La chiave firma tutte le versioni future: **se si perde, gli utenti dovranno disinstallare
l'app per aggiornarla**. Va tenuta fuori dal repository, con una copia di riserva (es. nel
gestore delle password insieme alle due password).

1. Crea il keystore (chiede le password e il nome; valido 30 anni):
   ```powershell
   & 'C:\Program Files\Eclipse Adoptium\jdk-21.0.8.9-hotspot\bin\keytool.exe' -genkeypair -v -keystore E:\Android\openboxauto-release.jks -alias openboxauto -keyalg RSA -keysize 4096 -validity 10950
   ```
2. Codificalo in base64 in un file di testo temporaneo:
   ```powershell
   [Convert]::ToBase64String([IO.File]::ReadAllBytes('E:\Android\openboxauto-release.jks')) | Out-File -Encoding ascii E:\Android\openboxauto-release.b64
   ```
3. Carica i quattro secret (le password le chiede `gh`, senza lasciarle nella cronologia):
   ```powershell
   Get-Content E:\Android\openboxauto-release.b64 -Raw | gh secret set OPENBOX_KEYSTORE_BASE64 --repo jeko1975/OpenBoxAuto
   ```
   ```powershell
   gh secret set OPENBOX_KEYSTORE_PASSWORD --repo jeko1975/OpenBoxAuto
   ```
   ```powershell
   gh secret set OPENBOX_KEY_ALIAS --repo jeko1975/OpenBoxAuto --body openboxauto
   ```
   ```powershell
   gh secret set OPENBOX_KEY_PASSWORD --repo jeko1975/OpenBoxAuto
   ```
   (Oppure dal sito: repository → Settings → Secrets and variables → Actions → New
   repository secret.) Con `keytool` recenti (PKCS12) la password della chiave e' la stessa
   del keystore.
4. Cancella il file `.b64` temporaneo (il `.jks` resta, con la sua copia di riserva).
5. Prova senza pubblicare: Actions → Release → Run workflow; poi la prima release vera con
   `git tag v0.19.0` e `git push origin v0.19.0`.

## Provare senza auto: Desktop Head Unit

L'emulatore di autoradio di Google (`extras;google;auto` dell'SDK, in
`E:\Android\Sdk\extras\google\auto`) simula lo schermo dell'auto sul PC.

1. Android Auto sul telefono (su Android 11 non ha icona: Impostazioni → Android Auto) → tocca
   10 volte "Versione" → menu ⋮ → **Avvia server unità principale**.
2. Sul PC, con il telefono collegato:
   ```powershell
   adb forward tcp:5277 tcp:5277
   ```
   ```powershell
   Start-Process E:\Android\Sdk\extras\google\auto\desktop-head-unit.exe -WorkingDirectory E:\Android\Sdk\extras\google\auto
   ```
   Va avviato con una finestra propria: se gli manca la console si chiude subito.

Esito del 21/12/2026: OpenBoxAuto compare nella barra di Android Auto, superficie 800x400 a
160 dpi, circa 60 fps, i tocchi arrivano. Gli scorrimenti no: servono la modalita' pan e il
pulsante PAN, che non compare (da sistemare).

Esito del prototipo 2 (21/12/2026): il servizio gira come uid 2000, crea il display (il
display "trusted" e' negato alla shell su Android 11, si usa quello normale), il launcher
mostra 33 app; Calcolatrice e YouTube si aprono sullo schermo dell'auto, YouTube a tutto
schermo in orizzontale. Home, Indietro e scorrimento funzionano (gli scorrimenti arrivano
senza modalita' pan: il "non scorre" del prototipo 1 era un difetto della prova).
La barra dei pulsanti di Android Auto si nasconde da sola: il primo tocco la fa ricomparire.
L'Orologio di ColorOS, aperto sul display dell'auto, fa perdere ad Android Auto lo schermo
(la superficie viene ritirata e ridata); dalla 0.3.0 le altre app sopravvivono.

Esito della 0.3.0 (21/12/2026): Dividi apre il secondo riquadro con il suo launcher; la barra
si prende con un tocco, si sposta trascinando e si lascia con un altro tocco; dopo lo
spostamento i display hanno la nuova larghezza (543 e 245 pixel, 4 e 2 colonne di icone).
Per il ridimensionamento il servizio stacca e riaggancia la superficie in due passaggi:
in uno solo SurfaceFlinger tiene la vecchia area e il riquadro che si allarga resta schiacciato.
Da Android 14 nel mezzo c'e' una superficie d'appoggio, se no il display risulta spento e su Android 17 le app a volte restano
nascoste (28/12/2026, `bug_risolti.md`). Android 14-16 non provati.
Il microfono apre l'app scelta sul riquadro attivo (nella 0.4.0 il pulsante doppione in basso
nel launcher e' stato tolto). L'app Gemini sul telefono non c'e':
si apre l'app Google (pulsante con l'onda per parlare). L'assistente vocale "di sistema"
(VOICE_COMMAND) non va bene: apre l'assistente sullo schermo del telefono e si chiude.

Esito della 0.4.0 (21/12/2026): con il pannello spento SurfaceFlinger riporta il display
interno in powerMode Off, Android resta Awake e lo schermo dell'auto scorre normalmente; due
pressioni del tasto di accensione lo riportano a On.

## Gesti sullo schermo dell'auto

Android Auto non passa i tocchi grezzi: manda tocchi singoli e scorrimenti, e lo scorrimento
non dice dove e' cominciato. Quindi:
- un tocco sceglie il riquadro attivo (linea blu in basso); scorrimenti, Home, Indietro e
  microfono agiscono su di lui;
- un tocco sulla barra fra i riquadri la prende (diventa blu), lo scorrimento orizzontale la
  sposta, un altro tocco la lascia.

## Servizio su Realme/ColorOS

Dal 22/12 senza Shizuku (la vecchia procedura e' nella storia di git).
1. Opzioni sviluppatore del telefono → **Disabilita il monitoraggio autorizzazione**: acceso
   (sul telefono di prova lo era gia'; con Shizuku, senza, adb aveva i permessi limitati).
2. In OpenBoxAuto → Diagnosi → servizio → **Accoppia**: si aprono le opzioni sviluppatore e
   compare una notifica. Accendi **Debug wireless**, aprilo, **Accoppia dispositivo con codice di
   accoppiamento**, poi scrivi le 6 cifre nella notifica di OpenBoxAuto (tendina). In alto deve
   comparire "Servizio pronto". Se Android chiede «Consentire il debug wireless su questa
   rete?», spunta **Consenti sempre su questa rete**: senza, dopo un riavvio chiede di nuovo.
3. Impostazioni → App → OpenBoxAuto → **Avvio automatico** consentito: senza, ColorOS non
   sveglia l'app all'accensione e il servizio riparte solo quando la apri.
4. Per non perdere lo schermo dell'auto: opzioni sviluppatore → **Non usare schermata di blocco**
   e **Mantieni lo schermo acceso durante la ricarica**. Con lo schermo spento Android mette in
   pausa anche le app sul display dell'auto.
5. Per lo schermo diviso: opzioni sviluppatore → **Forza attivita' ridimensionabili** acceso
   (`adb shell settings put global force_resizable_activities 1`; vale per le app aperte dopo).
   Senza, le app dichiarate non ridimensionabili (Calcolatrice di ColorOS) restano ferme alla
   larghezza con cui si sono aperte quando si sposta la barra: tagliate, spostate e con il
   pulsante ⟳ di Android, che riavvia l'app e sembra un crash. Con l'opzione si adattano;
   quelle bloccate in verticale restano con le bande nere ai lati se il riquadro e' largo.
   Effetto anche sul telefono: tutte le app si possono mettere in schermo diviso.

## Pixel e Android 17

Provato il 22/12/2026 su un Pixel 7 (Android 17, SDK 37) con il DHU: cruscotto, griglia delle
app, Maps in un riquadro, schermo diviso e tocchi funzionano. Differenze da Android 11:
- le app leggono sempre 0 per opzioni sviluppatore, debug USB e Debug wireless anche quando
  sono accesi (dalla shell si leggono 1). La guida considera le opzioni sviluppatore attive se
  il servizio e' collegato, e il Debug wireless si riconosce dalla porta annunciata con mDNS
  (`ServiceStarter.debugSettingsHidden`);
- `InputManager.getInstance()` non esiste piu': i tocchi passano da `InputManagerGlobal`
  (senza, nessun tocco arrivava ai riquadri);
- se il processo dell'app muore mentre proietta (arresto forzato, aggiornamento dell'APK,
  crash) Android Auto la riavvia subito e le ripassa la stessa superficie, che pero' resta
  agganciata con EGL al processo morto: Android Auto non la stacca piu' (provato oltre 70 s).
  La pagina d'attesa, un display virtuale su quella superficie, faceva fermare SurfaceFlinger
  («You can't generate an SkSurface for a read-only texture»: crea il display anche se
  l'aggancio fallisce, poi disegna nei buffer del vecchio produttore, che ha in cache in sola
  lettura) e l'interfaccia del telefono si riavviava. Ora `car/SurfaceProbe.kt` prova
  l'aggancio con EGL prima di creare il display; se dopo mezzo secondo la superficie e' ancora
  occupata stacca il vecchio produttore (`IGraphicBufferProducer.disconnect` con l'API EGL sul
  binder della superficie, quello che Android Auto avrebbe dovuto fare alla morte del
  processo). Provato il 22/12 sul Pixel 7 col DHU: `am force-stop` col compositore attivo e
  aggiornamento dell'APK durante la proiezione; SurfaceFlinger resta su, lo stacco riesce in
  ~0,5 s e il cruscotto torna da solo in ~2 s. Se lo stacco non riuscisse lo schermo dell'auto
  resta fermo sull'ultima immagine (niente crash): basta aprire un'altra app di Android Auto e
  tornare, che la superficie si rifa' nuova. Il difetto e' di Android (Android Auto che non
  stacca il produttore morto e SurfaceFlinger che si ferma invece di rifiutare il display):
  non provato con altre app Car App Library, per non riavviare di nuovo il telefono.
- dopo quei riavvii dell'interfaccia (system_server ripartito, adbd no) il Debug wireless
  restava acceso ma non si annunciava piu' in mDNS, e l'app lo credeva spento: ora su
  Android 17 lo spegne e lo riaccende, e adbd si riannuncia;
- **app solo verticali in orizzontale** (impostazioni → «Riquadri grandi», solo da Android 16,
  `RenderScale.large`): da Android 16 il sistema ignora il blocco in verticale sugli schermi
  con il lato corto di almeno 600 dp. Il riquadro ne ha 400 (2400x1200 a 480 dpi) e Instagram
  restava verticale con le bande; le eccezioni per singola app (`am compat` con
  OVERRIDE_ANY_ORIENTATION, OVERRIDE_ANY_ORIENTATION_TO_USER, FORCE_RESIZE_APP) non cambiano
  nulla. Con l'opzione la densita' scende quanto basta (320 dpi: 1200x600 dp, mai sotto la
  meta') e Instagram va a tutta larghezza in orizzontale, con l'impaginazione da tablet; ma
  tutto si vede un terzo piu' piccolo (il cruscotto passa da 2 a 4 righe). Vale subito, senza
  ricollegare l'auto. Il Meteo di Google va in orizzontale anche senza. Provato sul Pixel col
  DHU il 22/12; acceso sul Pixel.
- **Waze** (targetSdk 36) si apre nel riquadro a tutta larghezza in orizzontale, con il
  pannello di lato come sui tablet; calcola il percorso e lo mostra sulla cartina. Al chiuso,
  senza GPS, durante la guida mostra solo l'elenco delle svolte: la cartina di guida va
  provata in auto.
- **App che tornano dall'auto al telefono** (impostazioni → «Riavvia al ritorno sul
  telefono», `car/PhoneReturn.kt`): alcune app misurano lo schermo solo all'avvio del
  processo. eWeLink aperta in un riquadro (1200x600 dp coi riquadri grandi) e poi sul
  telefono restava impaginata come su un monitor, con elementi enormi e tagliati, anche se
  Android le passava le misure giuste; si sistemava solo chiudendola. Per le app scelte (di
  base nessuna) OpenBoxAuto guarda ogni 2 s quali app sono nei riquadri: se una passata
  dall'auto compare sul telefono la chiude (`am force-stop`, nuovo metodo `forceStop` del
  servizio) e la riapre li'; a fine sessione chiude quelle passate dall'auto che non sono sul
  telefono. Provato il 22/12 sul Pixel con eWeLink: riavviata in meno di 2 s, poi normale.
- `topPackages()` (app in primo piano su ogni display, usato anche per coprire i video in
  movimento) cercava le righe «Stack id=» di `am stack list`; da Android 12 sono «RootTask
  id=» e sul Pixel l'elenco restava vuoto. Ora le riconosce tutte e due.

Impostazioni usate sul Pixel: *Forza attivita' ridimensionabili* acceso, *Disattiva timeout
autorizzazione adb* acceso (`adb_allowed_connection_time=0`), *Mantieni attivo durante la
ricarica* gia' acceso; in Android Auto modalita' sviluppatore e *Origini sconosciute*.

## Installare e provare in auto (prototipo 1)

1. Sul telefono: Android Auto → Impostazioni → tocca piu' volte "Versione" per attivare le opzioni
   sviluppatore → menu ⋮ → Impostazioni sviluppatore → attiva **Origini sconosciute**.
2. Installa l'APK: `.\tools\installa.ps1` (o `adb install -r -i com.android.vending app\build\outputs\apk\debug\app-debug.apk`):
   dichiara il Play Store come provenienza, perche' Android Auto puo' nascondere le app che arrivano da altrove.
   Su Realme/ColorOS ogni installazione da adb viene registrata con installer "pc" (anche con
   `-i com.android.vending`) e UnknownAuto 1.7 non riesce ad aprire l'installer. Non serve: sul
   Realme X2 Pro con Android Auto 18.2 e la modalita' sviluppatore di Android Auto attiva,
   OpenBoxAuto compare lo stesso. La provenienza registrata si legge in alto nell'app.
3. Collega il cavo allo Starray, apri OpenBoxAuto dal launcher di Android Auto e prova tasti e
   scorrimenti (premi PAN per scorrere). Il registro degli eventi si legge aprendo l'app sul
   telefono.
