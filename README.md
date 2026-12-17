# Budget al volo — Android budget tracker from payment notifications

**Privacy-first Android expense tracker / budget app using Google Wallet and Poste Italiane payment notifications.**

Keywords: Android, Java, budget tracker, expense tracker, personal finance, Google Wallet, Google Pay, Poste Italiane, Postepay, NotificationListenerService, offline-first, privacy-first.


**Il budget che si aggiorna dai pagamenti che fai già.**

Budget al volo è un prototipo Android per impostare un budget personale e sapere in ogni momento quanto resta, riducendo al minimo l'inserimento manuale delle spese.

Imposti il budget del periodo — per esempio 300 € — e l'app mostra totale speso, rimanente, percentuale utilizzata e barra di avanzamento.

> Nei mockup i dati sono di esempio.

![Cover di Budget al volo](assets/01-cover.png)

## Perché

Le app di budget funzionano solo se ricordi di registrare ogni spesa. Budget al volo prova a partire da un segnale già presente sul telefono: le notifiche di pagamento.

- Con **Google Wallet/Google Pay**, la notifica di acquisto può contenere importo ed esercente: la spesa viene registrata automaticamente.
- Con **carta fisica o pagamento online**, la notifica Poste può segnalare soltanto un movimento in uscita, senza importo: l'app prepara un movimento “Da completare” e chiede solo di inserire quanto hai speso.
- Se lo stesso pagamento genera più notifiche, l'anti-doppione cerca di conteggiarlo una sola volta.

## Schermata principale

![Dashboard di Budget al volo](assets/02-dashboard.png)

La schermata principale mette in evidenza il rimanente e distingue la fonte di ogni spesa:

- **WALLET**: registrata automaticamente da una notifica Wallet/Pay;
- **POSTE**: completata dopo una notifica Poste di movimento;
- **MANUALE**: aggiunta direttamente dall'utente.

## Google Wallet automatico

![Flusso Google Wallet automatico](assets/03-wallet-automatico.png)

Quando una notifica di acquisto Wallet/Pay contiene importo ed esercente, Budget al volo la elabora localmente e scala la spesa dal budget. Non serve inserire dati della carta e non c'è un collegamento diretto alla banca.

## Carta fisica e pagamenti online

![Flusso carta fisica e online](assets/04-fisico-online.png)

La notifica Poste generica non contiene l'importo. Budget al volo non inventa spese: crea un movimento in attesa, avvisa l'utente e permette di completarlo con un inserimento rapido.

Se Poste invia due notifiche generiche identiche o simili per lo stesso pagamento entro 15 minuti, resta un solo movimento da completare.

## Funzioni

- Budget personale modificabile.
- Totale speso, rimanente e percentuale utilizzata.
- Registrazione automatica da notifiche di acquisto Google Wallet/Google Pay.
- Movimenti “Da completare” da notifiche Poste senza importo.
- Inserimento manuale sempre disponibile.
- Anti-doppione Wallet/Poste.
- Anti-doppione per notifiche Poste generiche entro 15 minuti.
- Badge della fonte per ogni spesa.
- Diagnostica locale sulle notifiche duplicate assorbite.
- Interfaccia dark con accenti verde lime.
- Dati conservati localmente sul telefono.

## Privacy

Budget al volo è progettata per funzionare localmente:

- nessun account;
- nessun collegamento diretto alla banca;
- nessun dato della carta richiesto o salvato;
- nessun permesso Internet dichiarato dall'APK;
- budget, spese, movimenti in attesa e diagnostica salvati sul dispositivo.

L'app richiede l'accesso alle notifiche Android per elaborare le notifiche di pagamento rilevanti. Richiede anche il permesso di mostrare le proprie notifiche, usato per segnalare i movimenti da completare.

## Limiti noti

- Se la notifica Poste non contiene l'importo, l'utente deve inserirlo manualmente.
- La finestra anti-doppione di 15 minuti è un compromesso: due pagamenti veri, distinti e molto ravvicinati, con notifiche generiche identiche, potrebbero essere conteggiati come uno solo.
- Anche l'accoppiamento tra notifiche Wallet e Poste usa finestre temporali e può richiedere correzioni manuali in casi ambigui.
- Il parser dipende dal formato delle notifiche Wallet/Pay e Poste, che può cambiare nel tempo o variare tra dispositivi.
- È un prototipo personale, provato principalmente su un telefono OPPO.
- Non sostituisce l'app ufficiale della banca/Poste né l'estratto conto.

## English summary

Budget al volo is a privacy-first Android budget tracker prototype. It updates a personal budget from payment notifications already present on the phone: Google Wallet/Google Pay purchase notifications can be recorded automatically when they include amount and merchant, while generic Poste Italiane/Postepay movement notifications create a quick “to complete” item because they do not include the amount. Data stays on device, there is no bank connection, no card data and no Internet permission in the APK.

## Download

Le build di prova sono pubblicate nelle **GitHub Releases** del repository.

Prima di installare l'APK, controlla versione, permessi e checksum SHA-256 indicati nelle note della release.

## Roadmap e feedback

Idee da valutare in base ai feedback:

- onboarding più chiaro per il permesso di accesso alle notifiche;
- gestione più flessibile dei periodi di budget;
- categorie di spesa;
- esportazione/backup locale;
- strategie anti-doppione più affidabili;
- compatibilità con altri formati di notifica e dispositivi;
- valutazione di una distribuzione più ampia, incluse le policy del Play Store sul Notification Listener.

Feedback particolarmente utili:

1. Il flusso “Da completare” è abbastanza veloce?
2. Come spiegheresti il permesso di accesso alle notifiche senza spaventare l'utente?
3. Dati solo locali: vantaggio o limite?
4. Come distingueresti notifiche duplicate da pagamenti veri ravvicinati senza importo né esercente?
5. Su quale dispositivo e con quali notifiche hai provato l'app?

## Codice sorgente

Il codice sorgente Android è in `app/src/main` (Java, AndroidManifest e risorse). La build di prova pubblicata nelle GitHub Releases è la v0.5; il sorgente nel repository include anche la diagnostica locale v0.6 usata per verificare che la notifica Poste generica non contiene importo/esercente nascosti negli extras Android.

Per compilare serve Android SDK command line con build-tools 34.0.0 e platform android-34. Lo script `build.sh` usa `JAVA_HOME` e `ANDROID_HOME` se impostati, genera un keystore debug locale se manca e produce `build/BudgetAlVolo.apk`. Non committare mai keystore o APK firmati con chiavi personali.

## Licenza

MIT License. Vedi `LICENSE`.
 
