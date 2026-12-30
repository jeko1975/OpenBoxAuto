# Bug risolti

## 2026-12-30 — Accoppiamento del Debug wireless: l'app si chiudeva (commit d8295a2 e f5c0cc0)

- **Sintomo**: scritto il codice nella notifica, l'accoppiamento riusciva ma dopo 10 s Android chiudeva l'app (Pixel 7, 0.41.0).
- **Cause**: (1) `PairingReceiver` teneva aperto il broadcast (`goAsync`) per tutto l'accoppiamento e l'avvio del servizio, e Android
  concede 10 s; bastava anche la ricerca della porta, che ne dura 12. (2) L'avvio falliva due volte su tre: il comando aspettava il nome
  `openboxauto_shell`, che sh e setsid hanno gia' fra gli argomenti, quindi non aspettava e adbd uccideva il processo appena nato.
- **Correzione**: il lavoro lo fa `PairJob` (JobService); il nome si cerca solo all'inizio della riga di comando, e l'attesa finisce anche
  se il processo sorvegliato sparisce (setsid si sdoppia: senza, 8 s persi a ogni avvio, visto provando la release).
- **Prova**: `ManifestJobsTest`, `ShellCommandTest` e Realme (Android 11). Da rivedere sul Pixel, dove il lavoro e' di tipo urgente.

## 2026-12-30 — Distributori: niente prezzi con una plug-in scollegata (commit 1dd7123)

- **Sintomo**: con una Geely EM-i nel garage e il carburante su «Come dice l'auto», la scheda diceva «Manca il carburante dell'auto».
- **Causa**: senza adattatore collegato, o se l'auto non da' il PID 51, nessuno dice il carburante.
- **Correzione**: le ibride plug-in riconosciute dal nome (`Ev.petrolPlugIn`) valgono benzina; restano fuori quelle che esistono anche a
  gasolio (Mercedes, Volvo D6). Scelta nel garage e risposta dell'auto valgono sempre prima.

## 2026-12-30 — OBD: errori trovati con le risposte registrate su auto vere (commit d3f662e)

Trovati facendo leggere al nostro codice le risposte raccolte da OBDb su 553 modelli; stesse correzioni in OpenCarScan. Non provati in auto.

- **Pressione del collettore 10 invece di 100 kPa** su Renault e Dacia, 64 invece di 100 su Fiat e Jeep: l'auto dichiara la sua scala
  (PID 4F e 50) e non la si leggeva. Riguarda anche la sonda lambda dei diesel Volkswagen e l'aria aspirata di certe Peugeot.
- **Giri, tensione e temperature che saltavano** sulle ibride (Renault, Dacia, Jeep, Fiat, Volvo, Honda): valeva la prima centralina
  che rispondeva. Ora vale quella del motore; per la velocita' la piu' alta, senza i 192 e 255 che vogliono dire «non disponibile».
- **38 centraline** che rispondono e non si cercavano.

## 2026-12-30 — OBD: errori trovati confrontando il codice con altri progetti (commit cd81fcd)

Nessuno segnalato dall'uso; stesse correzioni in OpenCarScan. Provati con adattatori finti (`Elm327Test`, `EcusTest`), non in auto.

- **Telaio inventato** se due centraline lo davano insieme: i pezzi si mescolavano. Ora si separano per centralina.
- **Codici inventati** con un clone che non sa dire il protocollo: ora si legge il nome (`ATDP`), e se manca non si decodifica.
- **«Auto non trovata»** se l'elenco dei valori arrivava vuoto: si provano i soliti.
- **MG**: la ricerca centraline chiedeva la 740, che sulle ZS EV puo' far suonare l'antifurto. Non si chiede piu'.
- **Centraline non trovate** su Mitsubishi, Nissan e Renault a 29 bit, Subaru, Fiat e Jeep, VW elettriche, Volvo.
- **Valori**: autonomia delle VW elettriche in piu' del 61%, temperatura massima della Polestar 2, AdBlue a 0% senza sensore,
  NOx 65535 a freddo, ibride lette con la tabella dell'elettrica omonima, FF di una centralina al posto del valore di un'altra.
- **Altri**: «aspetta» (7F xx 78) alla cancellazione preso per un rifiuto; la ricerca dei protocolli uno per uno si spegneva per sempre.

## 2026-12-29 — OBD: le risposte su piu' righe andavano perse (commit a4aae8d)

- **Sintomo**: i valori con una risposta lunga mancavano. Trovato confrontando OpenCarScan con altri progetti, non segnalato.
- **Causa**: `Elm327` non univa i pezzi numerati (`0:`, `1:`...) di una risposta CAN lunga.
- **Correzione**: i pezzi si uniscono prima di leggere il valore; stessa correzione in OpenCarScan.
- **Prova**: `Elm327Test` e simulatore. In auto non provato.

## 2026-12-29 — Riquadro ancora schiacciato: la riparazione rinunciava troppo presto (commit ab35dc4)

- **Sintomo**: due cambi di misura ravvicinati (schermo intero, diviso, intero) e il contenuto restava stretto a sinistra, col nero
  accanto, fino al cambio dopo. Trovato provando la radio, non segnalato.
- **Causa** (dedotta dal registro): `OpenBoxService.check` guardava dopo 150 ms e, se il display aveva ancora la misura di prima, lo
  credeva ridimensionato di nuovo e usciva. A sistema occupato la misura nuova arriva dopo: 260 ms fra la fine del cambio e l'avviso.
- **Correzione**: il servizio ricorda l'ultima misura chiesta (`asked`): il controllo smette solo se ne e' arrivata un'altra, altrimenti
  aspetta e riguarda ogni 150 ms, fino a 14 volte. Anche «cambia solo la densita'» si decide su quella chiesta, non su quella letta.
- **Prova**: Realme + DHU: 34 cambi, di cui 10 a 0,7 s l'uno dall'altro con la radio in ascolto; 8 volte il difetto, riparato sempre al
  primo tentativo. Sul Pixel non provato.

## 2026-12-29 — App coperte a sinistra nello schermo diviso di Android Auto (commit ccdd014)

- **Sintomo**: col launcher di Android Auto aperto OpenBoxAuto sta nel riquadro stretto di destra e di YouTube si vedeva solo il lato destro.
  Con la guida a destra (schermo specchiato) succedeva sempre, accanto a qualsiasi altra app.
- **Causa**: i riquadri sapevano lasciare libera solo la destra (`setReservedRight`) e partivano sempre da x = 0. Il cruscotto si salvava
  da solo con `CarPaneState.hiddenSides`.
- **Correzione**: `Compositor.setReserved(left, right)`: disegno, tocchi, barra divisoria e avviso sui video partono da `reservedLeft`.
  Il margine (`KeyPad.rim`) si legge a destra quando la sinistra e' coperta, se no restava una striscia nera di 16 px.
- **Prova**: Realme + DHU, guida a sinistra e a destra (`driverposition = right`): riquadro singolo e doppio, barra fissa e a scomparsa,
  sei cambi rapidi, ricerca di YouTube e tastiera, Meteo dal cruscotto, barra divisoria presa e lasciata.
  Guida a destra con la barra a scomparsa: provata dopo la 0.35.4, stesse disposizioni, nessun difetto.

## 2026-12-29 — Servizio fermo dopo un aggiornamento: Debug wireless senza annuncio e accoppiamento scaduto (commit ff51c66)

- **Sintomo**: sul Realme, aggiornata l'app, il servizio non ripartiva: «porta del Debug wireless non trovata». In auto la pagina d'attesa.
- **Causa**, doppia: (1) `mdnsd` si era riavviato (Android 11 lo ferma e lo riaccende secondo chi lo usa) e adbd, acceso da prima, non si
  riannuncia: la porta era aperta ma nessuno la diceva, nemmeno al PC. (2) L'accoppiamento del 22/12 era scaduto: Android dimentica le
  chiavi adb dopo 7 giorni (`adb_allowed_connection_time`) e i collegamenti col Debug wireless non spostano la data, solo quelli USB
  (`AdbDebuggingManager`: `MSG_WIFI_DEVICE_CONNECTED` non chiama `setLastConnectionTime`). Ricollegarsi ogni tanto quindi non serve: provato.
- **Correzione**: l'avvio prova prima l'ultima porta riuscita; se la chiave e' rifiutata lo dice subito, senza toccare il Debug wireless; se
  l'annuncio manca lo spegne e lo riaccende. Guida: «Accoppiamento senza scadenza» (`adb_allowed_connection_time=0`), a scelta dell'utente.
- **Prova**: Realme: porta ricordata dopo un aggiornamento (servizio su in 4 s), ricerca in rete, riannuncio visto una volta dal vero.

## 2026-12-28 — Riquadro schiacciato in una parte dello schermo dopo un cambio di misura (commit e469415)

- **Sintomo**: passando da schermo diviso a intero, a volte il contenuto restava stretto nella larghezza di prima, col nero accanto.
  Trovato provando la barra dei comandi, non segnalato; poteva succedere anche con «Dividi/Intero» e col dock.
- **Causa**: `resizeDisplay` stacca la superficie per 80 ms; a sistema occupato stacco e riaggancio si fondono e SurfaceFlinger tiene la
  vecchia area (`destinationClip` in `dumpsys SurfaceFlinger`).
- **Correzione**: 150 ms dopo ogni cambio `OpenBoxService.check` legge l'area (`Projection.stale`) e, se e' vecchia, riaggancia la
  superficie con pause di 200, 400, 800 ms.
- **Prova**: `ProjectionTest`; Realme (Android 11): 54 cambi, 4 volte il difetto, riparato sempre al primo tentativo. Il formato di
  Android 12 e successivi e' letto dal Pixel, ma la riparazione li' non e' provata.

## 2026-12-28 — Schermo diviso di Android Auto: cruscotto e tastiera tagliati a destra (commit 7417cfc)

- **Sintomo**: con un'altra app affiancata da Android Auto, le schede e i tasti di destra finivano sotto l'altra app.
- **Causa**: la superficie resta larga come tutto lo schermo e cambia solo l'area visibile; se ne teneva conto solo nella pagina Radio.
- **Correzione**: il cruscotto prende i margini da `CarPaneState.hidden` e ricalcola colonne e barra dei Preferiti sulla larghezza che
  resta (`CarDashboardActivity.fit`); la tastiera sta in `KeyPad.span`. Lo sfondo resta su tutto il display.
- **Prova**: `KeyPadTest`; Realme col DHU: diviso all'avvio e in diretta, tasti di destra, ritorno a schermo intero con la tastiera aperta,
  due riquadri. Non provato in auto. La barra dei comandi e' stata spostata dopo (0.35.2).

## 2026-12-28 — Android 17: riquadro fermo sull'immagine vecchia passando a «Intero» (commit 6e03d0a)
- **Sintomo**: sul Pixel 7, passando da schermo diviso a «Intero» con YouTube aperto, a volte (2 su 3) il riquadro
  restava fermo su un'immagine vecchia, tagliata o stirata; il video andava avanti e i tocchi non arrivavano.
- **Causa**: `OpenBoxService.resizeDisplay` toglie la superficie per 80 ms, il display risulta spento e Android manda in
  fondo le sue app con un'animazione che a volte finisce dopo la riaccensione: «0 Layers» in `dumpsys SurfaceFlinger`,
  senza alcun blocco «Display-off» (diverso dal difetto del 22/12).
- **Correzione**: da Android 14 al posto del vuoto c'e' una superficie d'appoggio (`resurface`), il display non si spegne mai.
  Provato sul Pixel 7: 22 cambi con «Intero» o rapporto, nessun blocco. Android 14-16 non provati.

## 2026-12-28 — Radio: codici della regia nel titolo del brano (commit ebfad12)

- **Sintomo**: con 105, Virgin, Monte Carlo, R101 e RDS relax il titolo era seguito da «~~1972~~237~2026-12-28T…». Circa 30 delle 150 stazioni
  italiane piu' ascoltate. Trovato provando OpenRadioTuner, che ha la stessa radio; non segnalato.
- **Causa**: quelle stazioni mandano nel titolo anche album, anno, codici e orari, separati da `~` o da `*`; si toglieva solo `text="..."`.
- **Correzione**: `RadioRules.song` tiene i primi due pezzi (titolo e artista, nell'ordine in cui arrivano) e toglie le note fra graffe in fondo.
- **Prova**: `RadioRulesTest`; Realme con Virgin Radio Classic Rock e RDS relax. La stessa correzione e' in OpenRadioTuner.

## 2026-12-27 — Meteo: «Alba 00:00» e «Tramonto 00:00» oltre i circoli polari (commit d730f00)

- **Sintomo**: dove il sole non sorge (Kiruna a dicembre) o non tramonta, la schermata Meteo diceva alba e tramonto alle 00:00. Trovato
  registrando il video dimostrativo, non segnalato.
- **Causa**: in quei giorni Open-Meteo scrive mezzanotte in tutti e due, e l'app la prendeva per un orario. Verso mezzanotte, col cielo
  sereno, poteva comparire anche lo sfondo del tramonto.
- **Correzione**: `OpenMeteoSource.sunTimes`: due mezzanotti insieme vogliono dire «nessun orario» e le due voci non si mostrano.
- **Prova**: `WeatherSunTest`; un anno di dati di Kiruna; Realme con posti finti (Kiruna, Antartide, Roma), prima e dopo.

## 2026-12-27 — Distributori: sigle della benzina ancora tagliate nella scheda stretta (commit 84107ac)

- **Sintomo**: scegliendo la 98, al confine la riga francese diceva «FR SP…», come per la SP95; in Spagna, in italiano, «95 E10» diventava
  «95 E…». C'era anche nella 0.33.0. Trovato provando sul simulatore le sigle non ancora viste, non segnalato.
- **Causa**: la sigla corta c'era solo per la Spagna; e Android fa le lettere larghe un numero intero di pixel, quindi il carattere ridotto in
  proporzione poteva non bastare e la riga si tagliava, anche se al minimo ci stava.
- **Correzione**: `PumpFuel.short` vale anche per la Francia; `FuelStopsView.line` rimisura e, se serve, scende al carattere minimo.
- **Prova**: Realme col simulatore, italiano e tedesco: «ES 98», «FR 98» e «95 E10» interi; Milano e Ventimiglia identici a prima.

## 2026-12-27 — Backup automatico: ad auto scollegata le copie non partivano da sole (commit b63f36c)

- **Sintomo**: nella 0.33.0 il controllo ogni 12 ore e quello all'apertura dell'app non facevano la copia e non lo dicevano; nel registro
  «errore RuntimeException». Accensione e «Fai adesso» funzionavano. Trovato provando sul telefono col simulatore spento.
- **Causa**: per sapere se l'auto e' collegata si creava `CarConnection` sul thread del backup, e fuori dal thread principale lancia
  un'eccezione. Ad auto collegata si passava da un'altra strada: la prova fatta prima della 0.33.0 non poteva vederlo.
- **Correzione**: `AutoBackup.askOn` crea, ascolta e lascia `CarConnection` sul thread principale; se la domanda non riesce si rimanda.
- **Prova**: Realme (Android 11) senza auto: tre copie dal controllo forzato e una aprendo l'app. Test in `AutoBackupTest`.

## 2026-12-27 — «OpenBoxAuto si e' chiusa da sola» dopo un aggiornamento (commit cf91e68)

- **Sintomo**: aggiornando l'app con l'auto collegata, «Da sistemare» diceva che si era chiusa da sola. Visto provando la 0.33.0.
- **Causa**: ColorOS scrive il motivo generico 13 (`REASON_OTHER`), un secondo dopo l'installazione, invece di «aggiornamento».
- **Correzione**: le chiusure decise dal sistema a meno di 10 secondi dall'ora dell'installazione non contano (`CrashKind.duringUpdate`);
  errori e blocchi veri si', sempre.
- **Prova**: Realme (Android 11) col simulatore: stessa installazione e stesso motivo, niente avviso. Test in `CrashTest`.

## 2026-12-27 — Distributori: al confine non si capiva se la benzina spagnola era E5 o E10 (commit 142e625)

- **Sintomo**: nella scheda stretta dell'auto, con distributori francesi e spagnoli insieme, si leggeva «27/12 · ES 95…». Trovato provando
  il confine sul simulatore, non segnalato.
- **Causa**: con la sigla del paese davanti, «ES 95 E5» non ci sta nemmeno col carattere piu' piccolo, e si taglia in fondo.
- **Correzione**: se in una riga non ci sta, tutte usano la sigla corta (`PumpFuel.short`): «E5», «E10» o «98». Test sulle sigle.
- **Prova**: Realme col simulatore, italiano e tedesco: «ES E5» intero. Milano, Ventimiglia e la dashboard del telefono identici a prima.
  «ES E10» e «ES 98» visti solo nei test.

## 2026-12-27 — Backup automatico: testi tagliati nella sezione e in «Da sistemare» (commit b36e0f0)

- **Sintomo**: visto provando sul telefono. Da spento, in italiano, la spiegazione finiva con «qualcosa e' …»; con la cartella sparita
  «Da sistemare» si fermava prima della data dell'ultima copia, e in tedesco nella sezione mancava l'ora.
- **Causa**: le righe dell'app si fermano a 3 righe di testo (6 per l'ultima copia), e accanto a un pulsante lo spazio e' stretto.
- **Correzione**: fino a 10 righe per queste voci e per tutte quelle di «Da sistemare»; `PhoneUi.switchRow` accetta il numero di righe.
- **Prova**: Realme (Android 11), italiano (da spento) e tedesco (tutti e tre i testi). Inglese, francese e spagnolo non guardati.

## 2026-12-27 — Comandi vocali: la risposta a schermo della radio andava persa (commit 82dd126)

- **Sintomo**: «metti radio ...» con un nome che non c'e' o con piu' stazioni: si sentiva la risposta ma sullo schermo non compariva niente.
  Trovato provando i comandi col simulatore, non segnalato.
- **Causa**: Android Auto mostra tre messaggi al minuto per app e scarta gli altri senza dirlo. Un solo comando ne mandava tre («Carico le
  stazioni…», «Apro Radio», la risposta) e, dopo «In ascolto…», la risposta era sempre quella scartata.
- **Correzione**: un messaggio solo per comando; «Carico le stazioni…» esce solo se l'elenco tarda piu' di un secondo e mezzo.
- **Prova**: sul Realme col simulatore, tre comandi nello stesso minuto: si vedono tutte e tre le risposte.

## 2026-12-27 — Backup automatico: il controllo periodico non era dichiarato nel manifest (commit 5d65ae4)

- **Sintomo**: trovato rileggendo il codice, prima di qualunque versione e senza averlo visto succedere: il controllo ogni 12 ore non
  poteva partire, e accendere il backup avrebbe potuto chiudere l'app. C'era dal primo commit della funzione (874506e).
- **Causa**: `AutoBackupJob` mancava da `AndroidManifest.xml`. Si compila lo stesso, e i test provavano la copia, non la programmazione.
- **Correzione**: servizio dichiarato; se Android rifiuta il controllo l'app non si chiude e lo scrive nel registro. Test nuovo
  `ManifestJobsTest`: ogni `JobService` deve essere nel manifest col suo permesso.
- **Prova**: Realme (Android 11): accensione senza chiusure, lavoro registrato; forzato, parte e con l'auto collegata rimanda.

## 2026-12-25 — Comandi vocali: la frase detta finiva nel registro (commit 76f0023)

- **Sintomo**: trovato rileggendo il codice, non segnalato. Nel registro sul telefono restavano, parola per parola, tutte le ipotesi del
  riconoscimento: anche un indirizzo o un nome detti all'assistente. Nei resoconti delle chiusure improvvise no, li' erano gia' tolte.
- **Causa**: `VoiceCommands` scriveva «Comando vocale: ...» con la frase, dai tempi delle prime prove.
- **Correzione**: si scrive solo il tipo di comando (app, radio, destinazione, assistente...). Lo stesso per il comando di prova di debug.
- **Prova**: riletto il codice; il 27/12/2026, dopo una trentina di comandi sul Realme, nel registro c'e' solo il tipo di comando.

## 2026-12-24 — Distributori: in una scheda stretta non si vedeva il giorno del prezzo, fuori dall'italiano (commit 5c1f14d)

- **Sintomo**: coi distributori italiani e il telefono in tedesco, spagnolo, francese o inglese si leggeva «Selbstbedien…» e il giorno
  del prezzo spariva. Trovato provando la prima riga accorciata, non segnalato.
- **Causa**: la riga scriveva prima self o servito e poi il giorno; fuori dall'italiano quelle parole sono lunghe e si taglia in fondo.
- **Correzione**: `FuelStopsView` misura le righe; se in una «servizio · giorno» non ci sta nemmeno col carattere piu' piccolo, il giorno
  passa davanti in tutto l'elenco.
- **Prova**: Realme (Android 11) sul DHU nelle cinque lingue; in italiano l'immagine e' identica a prima. Nessun test automatico: e'
  una misura a schermo.

## 2026-12-24 — La scheda Meteo teneva il cruscotto a 30 fotogrammi al secondo (commit 1793841)

- **Sintomo**: trovato misurando le schede. Col Meteo in vista il telefono spendeva piu' di un core in piu', quasi tutto fuori dall'app:
  composizione dello schermo e invio del video all'auto.
- **Causa**: le icone delle ore si muovevano a 30 fotogrammi al secondo, ognuna col suo tempo. Disegnarle costa poco, ma ogni
  fotogramma rifa' tutto lo schermo.
- **Correzione**: sul cruscotto si muovono a 10 fotogrammi al secondo e nello stesso istante (`IconClock.calm`).
- **Prova**: Realme (Android 11) sul DHU, stile Ore con nebbia, 10 secondi prima e dopo: da 30 a 12 fotogrammi al secondo; Meteo e
  Agenda da sole da 140% a 82% di un core, cruscotto intero da 133% a 98%. Test `IconClockTest`. Non provati auto, pioggia, neve,
  temporale, altri stili, dashboard del telefono.

## 2026-12-24 — Profili delle schede: con una schermata per ogni auto si poteva cambiare quella sbagliata (commit fe9054b)

- **Sintomo**: trovato rileggendo i profili insieme a «Schermata diversa per ogni auto», non segnalato. L'annullamento poteva comparire
  su un'altra auto con le stesse schede; se l'OBD cambiava auto con la conferma aperta, il profilo finiva sull'altra. Con una schermata
  per tutte, invece, l'annullamento spariva cambiando auto e toccando le schede.
- **Causa**: si guardava l'auto in uso senza sapere se la schermata era sua o comune, e la conferma scriveva cio' che era stato letto prima.
- **Correzione**: l'annullamento ricorda di quale schermata era (`SetupProfiles.screenOf`); alla conferma si ricontrolla e, se le schede
  sono altre, si chiede di nuovo. Pagina e conferma dicono di quale auto e' la schermata.
- **Prova**: Realme (Android 11) sul DHU con due auto finte, cambiando auto con la conferma aperta. Quattro test nuovi in
  `SetupProfileTest`. Non provato in auto, col cambio fatto davvero dall'OBD.

## 2026-12-24 — La scheda Stato si rianimava ogni pochi secondi (commit 62b317f)

- **Sintomo**: col cruscotto aperto la scheda Stato si ridisegnava circa 13 volte al secondo, anche senza niente di nuovo da mostrare.
- **Causa**: confrontava la memoria usata con tutti i decimali, che cambia a quasi ogni lettura (una ogni 3 secondi), e faceva ripartire
  un'animazione di 0,8 secondi, anche negli stili senza anelli.
- **Correzione**: confronta quello che si vede (`StatusLook`) e anima solo i salti degli Indicatori. In Elenco le righe uguali non si
  riscrivono.
- **Prova**: Realme (Android 11) sul DHU, stile Indicatori, stessa traccia di 20 secondi prima e dopo: 271 disegni e poi 1. Test
  `StatusLookTest`. Non provati auto, altri stili sul DHU, dashboard del telefono.

## 2026-12-24 — I loghi delle radio si riscaricavano a ogni avvio, con molte nazioni (commit 111f1b2)

- **Sintomo**: a radio spenta l'app scaricava circa 250 KB al secondo in Wi-Fi. L'ha fatto vedere il conto dei dati appena aggiunto.
- **Causa**: il tetto era di 8000 file, ma cinque nazioni da 2000 loghi (piu' quelli dei siti) lo passano. A ogni avvio se ne buttavano 2000 e poi
  si riscaricavano. Coi dati mobili no: li' si scaricano solo quando si vedono.
- **Correzione**: tetto a 16000 file (circa 160 MB nella cache), e quelli scaricati da soli si fermano prima di arrivarci (`RadioLogos.room`).
- **Prova**: Realme (Android 11), cinque nazioni: prima 8400 file e circa 9 MB ogni 40 secondi, dopo nessun byte in 30 secondi a loghi finiti. Il giro
  completo di cinque nazioni da zero non e' stato rifatto. Test in `RadioNetTest`.

## 2026-12-24 — La scheda Viaggio ridisegnava di continuo, la Musica cercava la sua app ogni secondo (commit 1b7154d)

- **Sintomo**: col cruscotto aperto e un viaggio in corso, cioe' sempre in auto, l'app disegnava circa 45 volte al secondo anche da
  fermi. Trovato misurando il peso della scheda Musica.
- **Causa**: Viaggio confrontava anche la durata, che cambia ogni secondo, e faceva ripartire un'animazione di 0,9 secondi, con tutti
  gli stili tranne Classico. Musica chiedeva al sistema due volte al secondo se l'app predefinita si apre, e riscriveva testi uguali.
- **Correzione**: Viaggio confronta quello che si vede (`TripLook`) e anima solo i salti. Musica tiene la risposta per 30 secondi. I testi
  uguali non si riscrivono (`TextView.put`).
- **Prova**: Realme (Android 11) sul DHU, stessa traccia di 10 secondi prima e dopo, tutte le schede accese: Viaggio 438 disegni e poi 0,
  Musica 20 e poi 9 ms al secondo. Con un percorso finto a 130 km/h chilometri e barre salgono. Test `TripLookTest`, `MusicAppTest`. Non
  provati auto, altri stili sul DHU, musica che suona, dashboard del telefono.

## 2026-12-24 — La scheda Agenda leggeva il calendario ogni secondo (commit e395763)

- **Sintomo**: col cruscotto visibile il registro del Realme segnava `Access 'Calendar' [query]` circa ogni secondo.
- **Causa**: il limite di una lettura al minuto valeva solo se l'elenco aveva righe. Con gli stili disegnati (tutti tranne
  «Elenco») l'elenco e' sempre vuoto, quindi si rileggeva a ogni giro del secondo.
- **Correzione**: si rilegge al cambio di minuto (`Agenda.due`), o subito se cambiano lo stile o il permesso o si ricostruisce il
  cruscotto. Al cambio di minuto, e non dopo 60 secondi, perche' un impegno finito sparisca subito.
- **Prova**: Realme (Android 11) sul DHU, letture nel registro con Linea del tempo: 14 in 15 secondi prima, una al minuto dopo; una al
  minuto anche con Elenco. Il conto alla rovescia di Prossimo continua a scendere. Test `AgendaTest`. Non provati auto, dashboard
  del telefono e permesso tolto e ridato.

## 2026-12-24 — Col telefono addormentato i tocchi sull'auto non facevano niente, Android 11 e 12 (commit fb4d12b)

- **Sintomo**: sul DHU la scheda Radio non rispondeva: play non partiva e il tocco non apriva la pagina.
- **Causa**: non era la radio. Fino ad Android 12 il riquadro non ha una veglia sua: col telefono addormentato si vede ancora,
  ma Android scarta i tocchi. Vale per tutte le schede e le app; il registro segnava il tocco come arrivato.
- **Correzione**: prima del tocco (o del tasto Indietro) il servizio sveglia il telefono e aspetta che sia sveglio, circa 0,2 s.
- **Prova**: Realme (Android 11) sul DHU, telefono addormentato ogni volta: play fino a «In onda», pausa, pagina Radio, Indietro;
  riaddormentato, la radio continua. Non provati Android 12, blocco schermo con PIN, app di altri e auto.

## 2026-12-24 — RADAR di K.I.T.T. apriva un altro navigatore, o Maps su un'altra citta' (commit 3881197)

- **Sintomo**: come per la scheda Navigazione (sotto): RADAR non apriva sempre il navigatore scelto, e Maps tornava avanti
  con l'ultima mappa guardata.
- **Causa**: RADAR aveva un'apertura sua, rimasta quella vecchia.
- **Correzione**: una sola apertura per scheda e RADAR, `Navigators.launch`. AUTO CRUISE con un viaggio in corso mostra quello,
  anche se il navigatore scelto e' un altro.
- **Prova**: Realme (Android 11) sul DHU, schermo acceso: Maps lasciato su Roma; viaggio di Maps in corso con Maps scelto (torna
  avanti) e con Waze scelto (RADAR apre Waze, AUTO CRUISE torna a Maps), viaggio sempre attivo; scheda Navigazione ricontrollata.
  Non provati dashboard del telefono, Pixel 7 e auto.

## 2026-12-24 — Con lo schermo del telefono spento la navigazione di Maps non partiva (commit ec9a30d)

- **Sintomo**: verso una destinazione Maps si apriva nel riquadro, ma restava sulla mappa. A schermo acceso partiva.
- **Causa**: a schermo spento Maps 26.50 ignora gli indirizzi `google.navigation:` (e `geo:`), sia da chiuso sia gia' aperto.
- **Correzione**: Destinazioni, distributori, Parcheggio e K.I.T.T. usano l'indirizzo web documentato da Google
  (`Navigators.mapsDirections`). Nel registro il posto dell'auto e le destinazioni con gli spazi non restano piu'
  (`Navigators.withoutPlace`).
- **Resta com'era**: con una navigazione gia' avviata Maps chiede «Uscire dal navigatore?» e, senza risposta, tiene la prima.
- **Prova**: Realme (Android 11) sul DHU, vecchio e nuovo indirizzo con `am start`, schermo acceso e spento, Maps chiuso e
  aperto, ogni volta una citta' diversa: il nuovo parte in tutti e quattro i casi, il vecchio solo a schermo acceso. Tocco su
  Destinazioni e Parcheggio provato a schermo acceso: a schermo spento, con Android 11, i tocchi nelle app non arrivano.
  Test `NavigatorsTest`. Non provati distributori, K.I.T.T., dashboard del telefono, Pixel 7 e auto.

## 2026-12-24 — La scheda Navigazione apriva un altro navigatore, e Maps su Roma (commit 6511df5)

- **Sintomo**: il tocco sulla scheda non apriva sempre il navigatore scelto nella configurazione; Google Maps si apriva su
  un'altra citta' invece che dove si e'.
- **Causa**: l'app che naviga, o Waze anche solo aperto in sottofondo, passava davanti a quella scelta. Maps gia' in memoria,
  aperto come dall'icona, torna avanti con l'ultima mappa guardata: nel codice non c'era nessuna coordinata di Roma.
- **Correzione**: si apre sempre il navigatore scelto. Maps riceve la mappa centrata sulla posizione attuale
  (`Navigators.mapUrl`); senza una posizione degli ultimi 10 minuti riparte da capo, senza coordinate; se sta navigando torna
  avanti e basta, perche' con una mappa nuova chiede «Uscire dal navigatore?».
- **Attenzione**: con lo schermo del telefono spento Maps 26.50 ignora `geo:lat,lon`; l'indirizzo
  `https://www.google.com/maps/@?api=1&map_action=map&center=...` vale sempre.
- **Prova**: Realme (Android 11) sul DHU: Maps lasciato su Roma, Waze aperto ma non scelto, Waze scelto con Maps che naviga,
  navigazione di Maps in corso. Senza posizione provato solo il comando, non il tocco. Test `NavigatorsTest`. Non provato sul
  Pixel 7 ne' in auto.

## 2026-12-24 — Casella di ricerca al centro di Chrome senza tastiera sull'auto (commit d0d4066)

- **Sintomo**: nella scheda nuova di Chrome, dopo aver annullato la tastiera dalla barra degli indirizzi, toccando la casella
  di Google al centro non compariva niente.
- **Causa**: la casella attiva lo stesso campo della barra. Per `KeyboardTrigger` era un tocco altrove con lo stesso campo, che
  non deve riaprire la tastiera (serve per l'Invia delle chat).
- **Correzione**: si guarda anche quando l'app ha chiesto la tastiera l'ultima volta (storico di `dumpsys input_method`): se e'
  dopo il tocco, si riapre.
- **Prova**: `TextFieldTest`; Realme sul DHU, con la tastiera di Android Auto e con la nostra, fino ai risultati. Sul Pixel solo
  la lettura dello storico.

## 2026-12-24 — Barra dei comandi che si ridimensiona premendo App (commit b8027fd)

- **Sintomo**: con la barra di destra sempre visibile, premendo App i pulsanti cambiavano altezza e posto, con uno
  sfarfallio; lo stesso aprendo un'app o dividendo lo schermo.
- **Causa**: «Modifica» (solo sopra i widget) e il rapporto (solo con lo schermo diviso) entravano e uscivano dalla
  colonna, che si ridistribuiva. In piu' fra il cruscotto e la griglia il riquadro risulta per un attimo «altra app», e
  ogni passaggio la ridisegnava.
- **Correzione**: nella barra fissa i pulsanti sono sempre otto, spenti quando non servono (`NavRail.commands`); si
  ridisegna solo se qualcosa cambia, e per «altra app» si aspettano 600 ms (`SurfaceRenderer.paneListener`).
- **Prova**: Realme sul DHU, circa 20 immagini al secondo premendo App, Widget, Dividi, Intero e Home: nessun pulsante si
  sposta, un cambio solo per tocco (due con Dividi: prima Intero e rapporto, poi Modifica). Test `NavRailTest`.

## 2026-12-24 — Puntino a capo nella scheda Meteo (commit bc8665f)

- **Sintomo**: negli stili «grande» e «minimale» il « · » restava in fondo alla prima riga o in testa alla seconda.
- **Correzione**: la riga e' una `PartsLine`: se i pezzi non stanno sulla stessa riga va a capo senza puntino.
- **Prova**: Realme sul DHU, cinque stili; test `PartsLineTest`.

## 2026-12-24 — Minima e massima spezzate su due righe nella scheda Meteo (commit 27b62db)

- **Sintomo**: negli stili «grande» e «minimale», con una descrizione lunga, si leggeva «27°/» e sotto «29°».
- **Causa**: Android va a capo anche dopo una barra.
- **Correzione**: `TempUnit.range` mette attorno alla barra due caratteri invisibili (U+2060) che lo vietano: se non c'e'
  posto scendono insieme. Vale per la scheda e per le anteprime degli stili.
- **Prova**: Realme (Android 11) sul DHU, cinque stili: sempre insieme, nessun segno visibile. Test
  `TemperatureTest.minimaEMassimaInsieme`.

## 2026-12-24 — Col telefono bloccato la tastiera non si vedeva nelle app sull'auto (commit f544f7d)

- **Sintomo**: sul Pixel 7 bloccato, toccando un campo in un'app il cursore c'era ma la tastiera no; nel cruscotto si'.
- **Causa**: il blocco nasconde la finestra della tastiera (`mPolicyVisibility=false`) se l'app non si dichiara visibile sopra
  il blocco. Il 22/12 (67df4cc) era stato provato solo il cruscotto, che lo fa.
- **Correzione**: in quel caso si apre la tastiera di Android Auto (`CarKeyboard`), come con Android 11.
- **Prova**: `TextFieldTest`; Pixel 7 bloccato col DHU, ricerca delle Impostazioni e di Maps.

## 2026-12-24 — Sole sbiadito dopo un temporale nelle icone del meteo (commit 3c2762c)

- **Sintomo**: dove piu' icone usano lo stesso disegnatore, come nel grafico delle ore, il sole disegnato dopo un
  temporale usciva scuro e trasparente.
- **Causa**: il fulmine lampeggia cambiando la trasparenza del pennello condiviso, e le sfumature del sole la prendevano.
- **Correzione**: `sun` in `WeatherIcon.kt` rimette il pennello opaco prima di disegnare.
- **Prova**: icone disegnate sul Pixel 7 dal codice di prima e da quello nuovo: dopo un temporale il sole e' pieno, le
  icone di giorno sono identiche. Non riprovato sul DHU.

## 2026-12-24 — Nuvola coi buchi nelle icone del meteo di notte (commit ac28f2d)

- **Sintomo**: di notte, con «parzialmente nuvoloso», la nuvola aveva spicchi vuoti a scacchi, nella scheda e nella
  schermata Meteo. Nel grafico delle ore succedeva anche alle nuvole di giorno disegnate dopo una luna.
- **Causa**: la falce di luna usa `Path.op`, che lascia il percorso condiviso col riempimento pari-dispari;
  `Path.reset()` non lo azzera, e i cerchi sovrapposti della nuvola si annullavano a vicenda.
- **Correzione**: `cloud` in `WeatherIcon.kt` imposta da se' il riempimento pieno.
- **Prova**: icone disegnate sul Pixel 7 dal codice di prima e da quello nuovo: di notte e dopo una luna la nuvola
  e' piena, di giorno le icone sono identiche. Non riprovato sul DHU.

## 2026-12-24 — Con Android 11 la tastiera usciva sul telefono invece che sull'auto (commit 065a316)

- **Sintomo**: sul Realme, toccando un campo in un riquadro (visto in Chrome) la tastiera si apriva sul telefono.
- **Causa**: `setShouldShowIme` da' `SecurityException` «untrusted virtual display»: Android 11 vuole un display fidato e la shell
  non ha `ADD_TRUSTED_DISPLAY`. La correzione del 22/12 (67df4cc) valeva solo da Android 12 e l'errore finiva nel registro.
- **Correzione**: dove Android la rifiuta si apre la tastiera di Android Auto e il testo va all'app come tasti (`CarKeyboard`).
- **Prova**: `TextFieldTest`; Realme col DHU, ricerca delle Impostazioni e Chrome, anche a schermo diviso.

## 2026-12-24 — Gradi diversi fra scheda Meteo, schermata Meteo e avviso ghiaccio (commit 11314a6)

- **Sintomo**: con 5,8 °C la scheda Meteo scriveva 5° e la schermata 6°; con -10,5 °C l'avviso ghiaccio diceva -11 e
  il meteo -10.
- **Causa**: tre arrotondamenti: `toInt` (taglia) nella scheda, `roundToInt` nella schermata, `String.format` (mezzo grado
  lontano dallo zero) negli avvisi.
- **Correzione**: i gradi interi passano tutti da `TempUnit.whole`: il piu' vicino, il mezzo grado verso l'alto. Le soglie si
  confrontano col valore letto e non cambiano.
- **Prova**: `TemperatureTest.unSoloArrotondamento`, da -45 a 130 gradi a decimi, in °C e °F.

## 2026-12-23 — L'app si chiudeva se l'auto si staccava mentre la sessione partiva (commit 3070784)

- **Sintomo**: chiusura improvvisa sul Pixel 7 col DHU, presa dal registro delle chiusure: `HostException`,
  «Accessed the car host after it became invalidated», in `SurfaceRenderer.onCreate`.
- **Causa**: la libreria di Android Auto lancia `HostException` a chi chiama un'auto che non c'e' piu', e
  `setSurfaceCallback` all'avvio della sessione non era protetto. Nemmeno l'aggiornamento dei pulsanti
  (`Screen.invalidate`), che puo' capitare in qualunque momento.
- **Correzione**: le due chiamate passano da `hostCall` (`car/HostCalls.kt`): una riga in Diagnosi e la sessione
  finisce da se'. Gli altri errori si vedono ancora. Test in `HostCallsTest`.
- **Prova**: Pixel 7 col DHU chiuso a sessione in partenza, con una pausa di 4 secondi messa apposta: senza la
  correzione si chiude con lo stesso errore, con la correzione resta aperta (due volte su due). Il collegamento
  normale va. I pulsanti a auto staccata non sono stati provati sul telefono.

## 2026-12-23 — Il primo tocco sulla striscia degli avvisi finiva all'app sotto (commit bec838b)
- **Sintomo**: sull'auto, toccando la striscia di un avviso dopo un po' che non si toccava lo schermo, si apriva
  l'app o la scheda che stava sotto (sul DHU: Spotify dalla scheda Musica).
- **Causa**: al primo tocco Android Auto mostra il pulsante «indietro» e restringe l'area visibile; la striscia
  scendeva di 76 px, e il tocco, che arriva circa mezzo secondo dopo, si confrontava col posto nuovo.
- **Correzione**: `BannerSpot` tiene buono anche il posto di prima per 1,2 s, se la misura e' la stessa. Test in
  `BannerSpotTest`; visto sul DHU col Pixel 7. Il riquadro stretto non cambia: li' il primo tocco lo prende Android
  Auto per ingrandire l'app.

## 2026-12-23 — Pressione atmosferica due volte nei dati del guasto (commit c42c517)
- **Sintomo**: nella pagina delle anomalie, sotto «Al momento del guasto», «Pressione atmosferica» c'era due
  volte con lo stesso valore.
- **Causa**: il PID 33 era nell'elenco dei valori dal vivo e anche in quello dei soli dati del guasto
  (`FreezePid.ALL`).
- **Correzione**: tolto il secondo. Test in `ObdDiagTest`; visto sul Realme col simulatore.

## 2026-12-23 — Telaio del simulatore OBD rimasto sull'auto del garage (commit 128e51b)
- **Sintomo**: su un telefono di prova l'auto del garage, con l'adattatore vero, aveva il telaio
  inventato del simulatore. Al primo collegamento l'auto vera sarebbe stata aggiunta come un'altra.
- **Causa**: `Garage.onVinRead` non guardava da dove arrivava il telaio: riempiva il campo vuoto
  dell'auto in uso, o creava un'auto se il garage era vuoto.
- **Correzione**: il telaio del simulatore si ignora. Solo le build di debug hanno il simulatore.
  Un telaio finto gia' salvato non si toglie da solo: si svuota il campo nella scheda dell'auto.
  Test in `GarageVinTest`; non ancora provato con un'auto vera.

## 2026-12-23 — «Nessuna release disponibile» anche senza rete (commit 5cbf344)
- **Sintomo**: accendendo «Cerca aggiornamenti» senza internet la riga diceva che su GitHub non
  c'erano release. Nella stessa pagina «Apri la dashboard» citava un'icona che non esiste piu'.
- **Causa**: `UpdateCheck` dava lo stesso esito per ogni controllo fallito, e il testo era quello di
  quando il repository era privato.
- **Correzione**: il messaggio resta solo per il 404 di GitHub (`Unavailable.noRelease`); negli altri
  casi `update_failed`. Testi nelle cinque lingue. Compilato, non guardato su un telefono.

## 2026-12-23 — Cinque difetti trovati scrivendo i test (commit 429778b)
Trovati dai test sul PC, non segnalati da nessuno; non riprovati sui telefoni.
- **Consumo zero mostrato come «0,0 km/l»**: in rilascio, con l'auto che dichiara il consumo (PID
  5E), km/l e mpg mostravano il valore peggiore al posto del migliore. `FuelUnit.economy` ora si
  ferma a 999. In l/100 km era gia' giusto.
- **«L'auto non risponde» coi dati arrivati**: `Elm327` buttava tutta la riga che inizia con
  «SEARCHING...» o «BUS INIT: ...OK»; un adattatore che ci mette dietro la risposta senza andare a
  capo sembrava muto. Ora toglie solo il messaggio. Caso noto di alcuni cloni, non visto su uno vero.
- **Backup tagliato accettato in silenzio**: un file interrotto dopo le impostazioni si
  ripristinava senza le immagini e i suoni, senza dirlo. Ora, se manca qualcosa dell'elenco che il
  file porta con se', si rifiuta e si spiega.
- **Tipo sbagliato nel backup**: una chiave salvata come testo dove l'app aspetta un si/no la
  faceva chiudere a ogni avvio. Una chiave che sul telefono ha gia' un altro tipo si salta. Resta
  scoperta la chiave mai usata su quel telefono: il file va preso solo da chi ci si fida.
- **Voci ignorate di uno zip fuori dal limite di lettura**: un file ostile poteva tenere occupato
  il telefono a lungo. Ora contano anche quelle nei 48 MB.

## 2026-12-23 — Scheda Consumi: costo tagliato nel grafico e unita' automatica sbagliata (commit 0373d50)
- **Sintomo**: nel «Grafico del viaggio» il costo col giorno dei prezzi MIMIT usciva coi puntini
  al posto della cifra («€0.…»). Fra le unita', «Automatica (…)» mostrava quella scelta adesso:
  con l'app in inglese britannico diceva l/100 km invece di mpg.
- **Causa**: `FuelView.line` rimpiccioliva il testo alla larghezza esatta, ma la larghezza non
  scala esatta col corpo e `ellipsize` lo trovava piu' largo di un soffio. `FuelPrefs.unitLabel`
  chiedeva l'unita' in uso invece di quella dell'automatico.
- **Correzione**: il testo si riduce al 97% del giusto; il costo prende tutto il posto che la
  media lascia e, se non basta, salta la parola «Costo». L'etichetta calcola l'unita' automatica.
  Provato sul Pixel 7 col DHU, in italiano e in inglese britannico.

## 2026-12-23 — Seconda riga del cruscotto tagliata a pochi pixel (commit f11e844)
- **Sintomo**: sul DHU, con quattro schede e le righe automatiche, reinstallando l'app o
  riavviando il servizio col cruscotto aperto la seconda riga tornava alta circa 12 px e
  restava cosi' finche' la griglia non si ricostruiva.
- **Causa**: la griglia si misura la prima volta quando il riquadro e' ancora alto 0, con righe
  di ripiego (2 x 300 px, 640 in tutto). Arrivata l'altezza vera si chiamava
  `content.requestLayout()`, che non tocca la griglia: con le stesse misure richieste Android le
  ridava dalla cache i 640 px e la rimisurava solo dentro `layout()`, con le righe giuste
  (562 px) in uno spazio vecchio che tagliava la seconda. Con molte schede non si vedeva
  perche' una scheda che si aggiorna fa rimisurare anche la griglia.
- **Correzione**: si chiama `requestLayout()` sulla griglia, o su `CardPager` a pagine, che ne
  svuota la cache. Vale per ogni vista che legge una misura da fuori (`availableHeight`):
  rimisurare il contenitore non basta. Provato sul Pixel 7 col DHU: quattro riavvii di fila con
  la seconda riga intera; 14 schede, 3 righe fisse e a pagine invariati.

## 2026-12-23 — Targa e telaio nel file di backup (commit 70ce2d4)
- **Sintomo**: il file salvato da «Backup» conteneva targa e numero di telaio delle auto del
  garage, anche se la documentazione del codice diceva che restano sul telefono.
- **Causa**: il garage sta in un JSON nelle preferenze (`garage_cars`), che `Backup.kt` copiava
  intero; anche la vecchia chiave `obd_vin` entrava nel file.
- **Correzione**: l'esportazione toglie `plate` e `vin` da ogni auto e salta `obd_vin`;
  importando restano quelli che il telefono ha gia' per la stessa auto. I file salvati con la
  0.21.0 o prima li contengono ancora: non vanno condivisi. Provato sul Pixel 7: un'auto nel
  garage, nel file senza targa ne' telaio.

## 2026-12-22 — Nessuna tastiera nei campi di testo sull'auto (commit 67df4cc)
- **Sintomo**: sul cruscotto dell'auto, toccando un campo (indirizzi di Casa e Lavoro dalle
  Destinazioni) il cursore compariva ma nessuna tastiera.
- **Causa**: i display virtuali dei riquadri avevano la politica della tastiera di serie,
  che la manda al display del telefono (spento o bloccato in auto); spostata sul display
  dell'auto, col telefono bloccato Android la nascondeva perche' il cruscotto non era
  dichiarato visibile sopra il blocco.
- **Correzione**: il servizio imposta `setDisplayImePolicy(display, LOCAL)` per ogni display
  dei riquadri (via `ServiceManager`, non `WindowManagerGlobal`, che su Android 17 fallisce),
  e il cruscotto dell'auto chiama `setShowWhenLocked(true)`. Provato sul DHU col Pixel 7
  bloccato: Gboard sull'auto, lettere scritte nel campo, dettatura col tasto microfono.

## 2026-12-22 — Cruscotto sull'auto nero dopo lo spegnimento dello schermo (commit 5aad6d1)
- **Sintomo**: sul Pixel 7 col PIN e «Resta attivo» spento, 15 s dopo lo spegnimento dello
  schermo del telefono il DHU diventava nero sopra la barra di Android Auto, anche dopo
  averlo sbloccato; tornava solo con `input -d <display> keyevent WAKEUP`.
- **Causa**: con `OWN_DISPLAY_GROUP` (commit b54d373) il display dei riquadri ha un gruppo
  proprio con una veglia propria, che si addormentava col timeout dello schermo
  (`dumpsys power`: gruppo in `mWakefulness=0`); il risveglio normale vale solo per il telefono.
- **Correzione**: il servizio prende per ogni display col gruppo proprio un wake lock dello
  schermo legato a quel display (`PowerManager.newWakeLock` con `displayId`) e lo rilascia col
  display. Provato sul DHU: telefono spento e bloccato per oltre un minuto, cruscotto acceso.

## 2026-12-22 — Col telefono bloccato sull'auto solo l'orologio (commit b54d373)
- **Sintomo**: sul Pixel 7 (Android 17) col PIN, appena il telefono si bloccava (timeout dello
  schermo) il DHU mostrava solo l'orologio al posto del cruscotto e delle app.
- **Causa**: Android applicava la schermata di blocco anche ai display dei riquadri, creati
  solo con `FLAG_TRUSTED`; il display di Android Auto invece e' «sempre sbloccato».
- **Correzione**: da Android 13 i riquadri nascono con `VIRTUAL_DISPLAY_FLAG_ALWAYS_UNLOCKED` e
  `OWN_DISPLAY_GROUP` (senza il gruppo proprio Android ignora lo sblocco). Provato sul DHU col
  Pixel bloccato: cruscotto visibile, app aperte dal riquadro, riquadro acceso dopo un minuto.

## 2026-12-22 — Il tocco sull'Agenda non apriva il calendario sul Pixel (commit b54d373)
- **Sintomo**: toccando la scheda Agenda sull'auto non si apriva niente.
- **Causa**: sul Pixel anche Tasker si dichiara app calendario; senza una predefinita
  `resolveActivity` restituiva il selettore di sistema (`ResolverActivity`), che sul display
  dell'auto si chiudeva subito.
- **Correzione**: `calendarComponent()` sceglie da solo: la predefinita, Google Calendar, poi la
  prima delle altre. Provato sul DHU: il tocco apre Google Calendar nel riquadro.

## 2026-12-22 — Android 12+: nessuna app vista nei riquadri (commit e879130)
- **Sintomo**: sul Pixel (Android 17) `topPackages()` restituiva un elenco vuoto: la
  copertura dei video con l'auto in movimento non poteva riconoscere le app nei riquadri.
- **Causa**: il servizio cercava in `am stack list` le righe «Stack id=… displayId=…», che da
  Android 12 si chiamano «RootTask id=…».
- **Correzione**: la regex riconosce tutte e due le forme. Verificato sul Pixel: il riavvio
  delle app tornate sul telefono, che usa lo stesso elenco, ha riconosciuto eWeLink nel
  riquadro.

## 2026-12-22 — eWeLink impaginata come su un monitor dopo l'auto (commit e879130)
- **Sintomo**: eWeLink aperta in un riquadro dell'auto e poi sul telefono restava con
  elementi enormi e tagliati, anche se Android le passava le misure del telefono.
- **Causa**: l'app misura lo schermo solo all'avvio del processo (1200x600 dp nel riquadro
  coi riquadri grandi).
- **Correzione**: nuova impostazione «Riavvia al ritorno sul telefono» (`car/PhoneReturn.kt`):
  le app scelte si chiudono e si riaprono appena passano sul telefono, e si chiudono a fine
  sessione. Provato sul Pixel 7 con eWeLink.

## 2026-12-22 — Android 17: riquadro nero dopo un cambio di densità (commit 9105777)
- **Sintomo**: spegnendo «Riquadri grandi» il riquadro diventava nero e ogni app aperta
  (Waze, Meteo) restava ferma; `dumpsys window displays` mostrava sul display del riquadro
  `mSleeping=true` con il blocco «Display-off».
- **Causa**: `OpenBoxService.resizeDisplay` stacca e riattacca la superficie per far
  aggiornare l'area a SurfaceFlinger, anche quando cambia solo la densità. Lo stacco spegne
  il display per un attimo; su Android 17 il blocco messo allo spegnimento a volte resta
  dopo la riaccensione (2 volte su 6 sul Pixel 7).
- **Correzione**: se la misura del display non cambia, niente stacco. Provato con 6 cambi di
  densità e 8 di misura (dock e linguetta) senza blocchi.

## 2026-12-22 — Android 17: servizio fermo con il Debug wireless acceso (commit bf7f53a)
- **Sintomo**: sul Pixel 7, appena accoppiato, «Avvia» restava su «In attesa: sul telefono
  spunta Consenti sempre su questa rete», ma nessuna finestra compariva; il registro ripeteva
  solo l'annuncio mDNS del Realme.
- **Causa**: dopo i riavvii dell'interfaccia (system_server ripartito, adbd no) il Debug
  wireless restava acceso sulla porta 43683 ma non si annunciava piu' in mDNS (non lo vedeva
  nemmeno `adb mdns services` dal PC). Su Android 17 l'app lo riconosce solo dall'annuncio:
  lo credeva spento e scriveva `adb_wifi_enabled=1`, gia' 1, senza effetto.
- **Correzione**: su Android 17 lo spegne e lo riaccende, cosi' adbd riparte e si annuncia.
  Provato sul Pixel: dopo lo spegni/accendi l'app ha avviato il servizio da sola.

## 2026-12-22 — Android 17: SurfaceFlinger si ferma quando l'app muore mentre proietta (commit 1d9149c)
- **Sintomo**: sul Pixel 7 (Android 17), con `am force-stop` o con l'aggiornamento dell'APK
  durante la proiezione, SurfaceFlinger andava in SIGABRT («You can't generate an SkSurface for
  a read-only texture», `SkiaRenderEngine::drawLayersInternal`) e l'interfaccia del telefono si
  riavviava (poi serviva il PIN).
- **Causa**: Android Auto riavvia subito il CarAppService e gli ripassa la stessa SurfaceView,
  ancora agganciata con EGL al processo morto: su Android 17 non la stacca piu'. Col servizio
  non ancora collegato l'app creava la pagina d'attesa, un display virtuale su quella
  superficie; SurfaceFlinger lo creava anche se l'aggancio falliva («Unable to connect BQ
  producer: -22») e disegnava nei buffer del vecchio produttore, che aveva in cache come
  texture di sola lettura. Non erano ne' il display «CarAppService» (senza superficie) ne' i
  display del servizio.
- **Correzione**: `car/SurfaceProbe.kt` prova l'aggancio con EGL prima di creare il display;
  dopo 0,5 s di occupazione stacca il vecchio produttore (`IGraphicBufferProducer.disconnect`
  con l'API EGL sul binder della superficie). Appena libera, se il servizio e' pronto riprova
  il compositore. Provato sul DHU: force-stop col compositore attivo e aggiornamento dell'APK,
  nessun crash, cruscotto di nuovo in ~2 s.

## 2026-12-22 — Android 17: nessun tocco nei riquadri (commit e1cf54d)
- **Sintomo**: sul Pixel 7 (Android 17) cruscotto e app si vedevano sul DHU ma nessun tocco
  arrivava ai riquadri; nel registro `NoSuchMethodException: InputManager.getInstance`.
- **Causa**: Android 17 ha tolto `InputManager.getInstance()`, che `OpenBoxService` usava per
  iniettare gli eventi.
- **Correzione**: se manca si usa `InputManagerGlobal.getInstance().injectInputEvent` (c'e' da
  Android 14). Provato sul DHU: griglia, filtri, Maps nel riquadro e nello schermo diviso.

## 2026-12-22 — Android 17: guida con le opzioni sviluppatore «spente» (commit e1cf54d)
- **Sintomo**: la guida iniziale sul Pixel 7 chiedeva di attivare le opzioni sviluppatore, gia'
  attive.
- **Causa**: da Android 17 le app leggono 0 per `development_settings_enabled`, `adb_enabled` e
  `adb_wifi_enabled` (dalla shell 1).
- **Correzione**: le opzioni sviluppatore contano come attive se il servizio e' collegato; il
  Debug wireless si riconosce dalla porta annunciata con mDNS (`ServiceStarter.debugSettingsHidden`).

## 2026-12-22 — Build di debug di GitHub segnate come fallite (commit 11e1035)
- **Sintomo**: su GitHub Actions alcune esecuzioni di «Build debug» comparivano con la X rossa
  («Canceling since a higher priority waiting request for build-refs/heads/main exists»).
- **Causa**: `build.yml` aveva `concurrency` con `cancel-in-progress: true`: con le sessioni
  parallele che spingevano su main a pochi secondi l'una dall'altra, ogni push annullava la
  build del precedente. Il codice compilava: erano annullamenti, non errori.
- **Correzione**: tolto il gruppo di concorrenza, ogni push ha la sua build; i push che
  toccano solo `*.md` o `docs/` non la avviano, per i minuti di Actions del repository privato.
  La «Release» fallita del 21/12 invece e' voluta: mancano i secret della firma.

## 2026-12-21 — Pagina d'attesa dell'auto con i testi in colonna (commit 98419d7)
- **Sintomo**: senza Shizuku pronto la pagina d'attesa mostrava «OpenBo» troncato e il
  suggerimento una parola per riga, in un riquadro stretto quanto l'icona.
- **Causa**: in `CarStartView` titolo, riga di stato e suggerimento erano aggiunti al
  LinearLayout verticale senza LayoutParams: la larghezza predefinita e' MATCH_PARENT e in un
  genitore WRAP_CONTENT non conta nel calcolo, quindi il riquadro prendeva i 96 dp dell'icona.
- **Correzione**: LayoutParams WRAP_CONTENT espliciti; il suggerimento ha `maxWidth` 560 dp.
  Provato sul telefono con `DebugShizukuActivity --ez down true --ez startview true` in italiano e tedesco.

## 2026-12-21 — Schermo dell'auto fermo dopo "Indietro" sui widget (commit 7fba16a)
- **Sintomo**: dopo un "Indietro" dal dock sulla schermata a widget, l'auto restava con
  l'ultima immagine (orologio fermo), oppure ricompariva un'app vecchia (la Calcolatrice).
- **Causa**: `CarDashboardActivity` e `CarLauncherActivity` non gestivano Indietro: Android
  chiudeva la schermata iniziale del riquadro e sul display virtuale non restava nulla di vivo.
- **Correzione**: Indietro sui widget non fa nulla, come sulla home del telefono; sulla griglia
  torna ai widget se sono la schermata iniziale. Provato sull'emulatore.

## 2026-12-21 — Calcolatrice tagliata e "in crash" spostando la barra (commit 5dc40a6)
- **Sintomo**: con la Calcolatrice in un riquadro, spostando la barra dello schermo diviso
  l'app restava spostata e tagliata; toccandola in basso a destra si chiudeva e riapriva.
- **Causa**: l'app e' `RESIZE_MODE_UNRESIZEABLE`. Al ridimensionamento del display Android la
  lascia alla misura iniziale in modalita' compatibilita' e mostra il pulsante ⟳, che riavvia
  il processo ("Request to restart process"): non era un crash.
- **Correzione**: opzione sviluppatore `force_resizable_activities` = 1 (con il si'
  dell'utente), documentata nel README. Provato: la Calcolatrice si adatta al riquadro, senza ⟳.

## 2026-12-21 — "Accetta e continua" delle app ColorOS non rispondeva in auto (commit 06556ea)
- **Sintomo**: aprendo la Calcolatrice (o la Bussola) in un riquadro, la schermata delle
  condizioni ignorava il pulsante "Accetta e continua"; "Esci" invece funzionava.
- **Causa**: i tocchi iniettati dal servizio Shizuku erano creati con
  `MotionEvent.obtain(downTime, eventTime, action, x, y, meta)`, quindi con
  `TOOL_TYPE_UNKNOWN` e senza pressione; quella schermata di ColorOS li scarta.
- **Correzione**: `OpenBoxService.injectMotion` crea l'evento con `PointerProperties`
  (`TOOL_TYPE_FINGER`) e `PointerCoords` (pressione, dimensione), come scrcpy.
  Verificato dall'utente sull'emulatore dell'auto: ora "Accetta e continua" funziona.

## 2026-12-21 — Schermo dell'auto fermo sulla pagina di prova (commit b1d6a81)
- **Sintomo**: dopo l'installazione o l'avvio, lo schermo dell'auto restava sulla pagina di
  prova ("servizio in avvio", 0 fps) anche dopo che il servizio Shizuku era pronto, e i tocchi
  non cambiavano l'immagine.
- **Causa**: se il servizio Shizuku si collegava dopo l'arrivo della superficie di Android
  Auto, si mostrava prima la pagina di prova su un display virtuale agganciato alla superficie.
  Al passaggio al compositore quel display si staccava in ritardo, e `eglCreateWindowSurface`
  falliva con `EGL_BAD_ALLOC` ("already connected to another API").
- **Correzione**: la pagina di prova stacca la superficie (`surface = null`) prima di
  rilasciare il display; `Compositor.attach` riprova l'aggancio fino a 20 volte ogni 50 ms e,
  se non ci riesce, segnala l'errore invece di restare fermo.

## 2026-12-21 — Quadrati colorati per un attimo all'avvio sull'auto (commit 110907e)
- **Sintomo**: in alcune transizioni (avvio della sessione, dopo un'installazione) l'auto
  mostrava per un attimo la vecchia schermata con sei quadrati colorati ("Tasto 1…6"), le
  righe e la pallina degli fps.
- **Causa**: finche' il servizio Shizuku non era pronto, il renderer mostrava `CarTestView`,
  la pagina di prova dei primi prototipi, rimasta come ripiego.
- **Correzione**: `CarTestView` diventa `CarStartView`, una pagina d'attesa con lo sfondo
  scelto, il nome, lo stato di Shizuku e cosa fare. Il renderer la usa allo stesso posto.
