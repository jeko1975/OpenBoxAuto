# OpenBoxAuto

Trasforma un telefono Android in una "AI box" in stile Ottocast, senza hardware aggiuntivo.
Telefono di sviluppo: **Realme X2 Pro (RMX1931EEA), Android 11, senza root, con Shizuku**.
Il Realme GT2 europeo non si sblocca dall'app ufficiale (Deep Testing), quindi niente root per ora. Il telefono, collegato **col cavo** ad Android Auto (Geely Starray), porta sullo
schermo dell'auto **qualsiasi app**, comprese quelle di streaming. Lo schermo del telefono resta
indipendente.

## Cosa deve fare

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

Senza root il servizio gira con Shizuku come **uid shell**, come AnyAuto: le app normali vanno
sull'auto, ma quelle con DRM (Netflix, Prime, Disney+) risultano nere. Solo con il root il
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
2. **Prototipo 2 (root)**: servizio privilegiato, display virtuale trusted/secure, avvio di
   un'app vera (YouTube) sull'auto con i tocchi; pannello del telefono spento.
3. **Launcher auto**: griglia app, Home/Indietro/recenti nelle barre di Android Auto.
4. **Profili telefono**: scelta al collegamento, dashboard a widget, app a scelta (OBD).
5. **Streaming**: display secure + Widevine L3, prove con Netflix, Prime, Disney+.

## Compilare

Strumenti su `E:\Android` (SDK, cache di Gradle, chiave di debug), JDK 21 di sistema.

```powershell
.\build.ps1
```

L'APK esce in `app\build\outputs\apk\debug\app-debug.apk`.

## Installare e provare in auto (prototipo 1)

1. Sul telefono: Android Auto → Impostazioni → tocca piu' volte "Versione" per attivare le opzioni
   sviluppatore → menu ⋮ → Impostazioni sviluppatore → attiva **Origini sconosciute**.
2. Android Auto mostra le app per l'auto solo se risultano installate dal Play Store, e su Realme
   `adb install -i com.android.vending` non basta: il sistema registra comunque "pc" come
   installer. Si installa con [UnknownAuto](https://github.com/GitMag/UnknownAuto) (MIT, via
   Shizuku): copia l'APK sul telefono e installalo da UnknownAuto.
   ```powershell
   adb push app\build\outputs\apk\debug\app-debug.apk /sdcard/Download/OpenBoxAuto.apk
   ```
   Verifica: `adb shell dumpsys package dev.openboxauto | findstr installer` deve indicare
   `com.android.vending`.
3. Collega il cavo allo Starray, apri OpenBoxAuto dal launcher di Android Auto e prova tasti e
   scorrimenti (premi PAN per scorrere). Il registro degli eventi si legge aprendo l'app sul
   telefono.
