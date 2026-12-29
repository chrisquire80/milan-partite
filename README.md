# Milan Partite

Milan Partite 2.0 è la ricostruzione Android nativa indipendente dalla versione 1.x. Le vecchie release restano disponibili. Il package di produzione è `it.milanpartite.next`; la build debug usa `it.milanpartite.next.test`. Nessuna sostituisce la vecchia app.

## Build
Android Studio / Gradle 8.13, Android SDK 36, Java 17 o 21.
```sh
gradle :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```
Debug: APK installabile di test. Release: APK non firmato salvo configurazione esplicita, R8 e resource shrinking abilitati. Non caricare una release 2.x come latest finché non è stata firmata e verificata. La vecchia app non deve ricevere un APK incompatibile.

## Configurazione
- Inserire la propria chiave API-Football nelle impostazioni. La copertura delle stagioni dipende dal piano.
- Opzionale: una chiave football-data.org, e/o URL HTTPS di un feed autorizzato con formato `{"matches":[...]}`. Il feed deve usare lo schema di Match.json in Models.kt; non invia chiavi API a terzi. Non è incluso un connettore LiveScore privato; nessun scraping. Le fonti secondarie possono avere dati in ritardo, copertura e dettagli limitati.
- Telegram: creare un bot con BotFather, avviare la chat, inserire token e chat ID; salvare e fare test. Zepp deve essere configurato per inoltrare Telegram. Le chiavi sono cifrate con Android Keystore.
- Segui live è un servizio in primo piano avviato dall'utente, durante la finestra partita. WorkManager aggiorna periodicamente il calendario; non garantisce aggiornamenti live a schermo spento senza il servizio attivo. I Live Updates richiedono Android 16 e l'approvazione del sistema. La pillola usa il punteggio dal lato Milan (M2-1) solo con il consenso, altrimenti LIVE, la partita si rimuove dalla notifica o con Ferma. In Avvisi si può mostrare esplicitamente il punteggio sul blocco schermo (disattivato di default e non esportato nel backup). Revocare il consenso rimuove la diretta; riavviare Segui live per proseguire privatamente. Il canale dedicato ai gol può mostrare una notifica flottante, se le impostazioni del dispositivo lo permettono. Le rettifiche/finali restano nel canale ordinario. Il promemoria usa l'allarme esatto se autorizzato, altrimenti approssimativo.
- Match Day si configura in Avvisi. Cerca le formazioni prima della partita, rileva il calcio d’inizio e aggiorna gol e finale con i dati disponibili. Android può differire il lavoro in background; per aggiornamenti più frequenti avvia Segui live. Gli avvisi compatti seguono le impostazioni di inoltro dello smartwatch, senza app separata.
- Il Centro partita indica lo stato di ciascuna sezione (in controllo, dati ricevuti, ultimo dato, non disponibile o fonte non indicata) e conserva il momento di osservazione originario. Nomi e stato restano accessibili con caratteri grandi. La breve transizione della scheda avviene soltanto dopo una scelta esplicita; un accento nella barra compare quando i dati della sezione visibile cambiano tra due osservazioni recenti della stessa fonte. Apertura, dati invariati o in cache, cambi di fonte e animazioni di sistema disattivate non producono accenti; il risultato è immediatamente visibile e No spoiler ha precedenza.
- No spoiler nasconde risultato, cronaca, statistiche e formazioni nel Centro partita finché non li mostri. Blocca gli avvisi di inizio, gol e risultato; l’avviso neutro di disponibilità della formazione non mostra punteggio né giocatori. L’attivazione rimuove le notifiche presenti sul telefono e chiude il monitoraggio.
- Backup JSON esporta solo preferenze non sensibili; le credenziali vanno reimmesse. Nessuna migrazione automatica dall'APK 1.x.

- Un breve accento rosso sul punteggio appare solo per un singolo gol rilevato tra due osservazioni fresche della stessa partita durante la sessione visibile. Non viene riprodotto all'apertura, in No spoiler, su dati vecchi, rettifiche o quando le animazioni di sistema sono disattivate. Il punteggio resta immediatamente leggibile; notifiche e widget sono invariati.

## Firma stabile
Generare un keystore su un proprio computer con Android Studio o `keytool`, salvare due copie cifrate offline, e NON inserirlo in GitHub o nel repository. Impostare la variabile MILAN_SIGNING_PROPERTIES sul percorso assoluto di un file privato contenente storeFile (percorso assoluto al keystore), storePassword, keyAlias, keyPassword. Eseguire assembleRelease e verificare la firma con apksigner. Il debug firmato con una chiave generata localmente è esclusivamente per collaudo; non è una firma di produzione. Non pubblicare password, token o keystore.

## Limiti
Nessun servizio cloud distribuito in questa versione; il monitoraggio remoto 24/7 richiederebbe provider e backend configurati. TV viene mostrato solo quando fornito dal feed autorizzato. Cronaca, formazioni testuali e statistiche vengono mostrate se realmente presenti; la classifica usa API-Football. Le notifiche e la compatibilità smartwatch richiedono test su dispositivo. La sezione aggiornamento cerca release 2.x stabili e rimanda alla pagina di release (nessuna installazione silenziosa).

## Candidato Match Day
La Home mostra la prossima gara con conto alla rovescia, accessi espliciti a Centro partita e impostazioni Avvisi. Il confronto prepartita della Serie A riguarda solo la stagione corrente, con fonte e orario della classifica; la forma è quella realmente fornita dalla classifica oppure, per il Milan soltanto, dai risultati verificati nell'archivio. La forma dell'avversario mancante non viene ricavata dagli scontri diretti. La richiesta opzionale API-Football usa esclusivamente una quota residua confermata superiore a 10 e una cache di 30 minuti. Nel Centro partita sono valorizzati possesso, tiri e tiri in porta senza inventare dati, con colori assegnati alla squadra corretta anche in trasferta. La mappa dei tiri è esplicitamente non disponibile finché una fonte autorizzata non fornisce coordinate reali. Restano gli stemmi ufficiali tramite TeamCrests, il Diavolo dell'app, No Spoiler, le sezioni con orario di osservazione originale e le impostazioni di accessibilità. Nessuna modifica al canale stabile o alla firma.
