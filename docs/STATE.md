# STATE.md — TvosaTrailer (fonte di verità, append-only)

## 2026-12-13 — Avvio progetto (fase grilling)

Obiettivo radice (confermato utente): app Android TV standalone che unisce
trailer (pool JustWatch + YouTube, come TVOSA) e "dove vedere" per titolo,
con un click apre il titolo nell'app della piattaforma in abbonamento.

Decisioni prese (grilling Round 1-2):
- D1: standalone (nessun backend PC richiesto per funzionare).
- D2: Kotlin nativo Android TV.
- D3: pool/filtri identici a TVOSA (misto/capolavori/sala/recenti, generi,
  range anni, dedup visti).
- D4: player trailer interno WebView+IFrame YouTube con auto-avanzo
  (come TVOSA); fallback intent vnd.youtube.
- D5: UI "dove-vedere" = un bottone per piattaforma; piattaforme-mia
  (Netflix, Disney+, Prime Video, Paramount+) in testa.
- D6: Apple TV+, HBO Max, TV Detective = canali Prime Video per l'utente
  → sempre via deep link GTI Prime Video (Canale-Amazon).
- D7: ricerca trailer ibrida: YouTube Data API v3 (chiave gratuita) come
  principale, scraping ricerca YouTube come fallback.
- D8: ControlServer TV sulla LAN porta 19832 + MCP Hermes per comando da PC.
- D9: schermata di ricerca libera (come TROVA FILM TVOSA).
- D10: nome TvosaTrailer, repo C:\Mio\TvosaTrailer. GitHub più tardi,
  privato (chiave YouTube dentro la APK).
- D11: deep link da JustWatch deeplinkURL(platform: ANDROID_TV) via
  Intent.parseUri(); fallback standardWebURL / launch per package.
  (Ricerca subagent 2026-12-13: Netflix/Disney+/Prime/AppleTV/Paramount+
  coperti da JustWatch; HBO Max IT senza deep link titolo → launch generico.)
- D12: build locale su PC (JDK+Android SDK cmdline tools da installare;
  non presenti: solo adb in Documents\Work\adbtools).

Fatti environment verificati:
- JustWatch GraphQL pubblico senza API key (verificato live dal subagent):
  POST https://apis.justwatch.com/graphql, Content-Type: application/json.
  Offers: OfferFilter monetizationTypes [FLATRATE/FREE/RENT/BUY];
  deeplinkURL(platform: ANDROID_TV) presente tranne HBO Max IT/Timvision/Sky.
- TVOSA (C:\Mio\TVOSA): pushato 9ae6c1f su origin/main (find_trailer
  word-match). Motore trailer e find_film testati funzionanti in sidecar.

Aperti (Round 3):
- Modello/versione Android della TV ("android tv 1,4 smart tv pro" da chiarire)
  + IP della TV + debug ADB di rete da attivare per installazione/test.

## 2026-12-13 — Round 3 chiuso (fatte dispositivo)

- D13: dispositivo verificato via adb: TCL "Smart TV Pro" (G08_4K_GB),
  Android 14 (SDK 34), launcher Google TV (com.google.android.apps.tv.launcherx).
  "android tv 1,4" = Android 14 confermato.
- D14: app target presenti sulla TV: Netflix (com.netflix.ninja),
  Disney+ (com.disney.disneyplus), Prime Video TV (com.amazon.amazonvideo.livingroom),
  Paramount+ (com.cbs.ca), YouTube TV (com.google.android.youtube.tv).
  Apple TV e HBO Max NON installate (coerente con D6: canali Prime).
- D15: ADB di rete attivo su 192.168.1.151:5555 (pairing riuscito, guida
  adb-180AC0C20EC08D0B4-voGQ3J) → installazione APK e test deep link da PC.
- MinSdk target: 30 (copre il dispositivo attuale e box Android TV più datori).

## 2026-12-13 — Chiave YouTube API: progetto nuovo + chiave creata (propagazione in corso)

- D16: quota YouTube Data API v3 del vecchio progetto "API Project"
  (api-project-613943100708) ESAURITA (quotaExceeded, chiave valida) →
  nuovo progetto dedicato per quota fresca isolata (10.000 unità/giorno).
- Esistono DUE progetti "TvosaTrailer": `tvosatrailer` (creato dall'utente)
  e `tvosatrailer-517617` (creato dall'assistente). La console opera su
  `tvosatrailer`; la chiave è stata creata lì.
- YouTube Data API v3 ABILITATA su tvosatrailer (verificato: "API abilitata").
- D17: chiave "TvosaTrailer" creata il 13/12/2026, ristretta a
  "YouTube Data API v3" (1 API), restrizioni app "Nessuna".
  Salvata in C:\Mio\TvosaTrailer\.youtube_key — VA MESSA IN .gitignore
  prima del primo commit (D10: mai in repo pubblici).
- STATO CHIAVE: creata e presente in console, ma il test su
  youtube.googleapis.com risponde 400 "API key not valid" per ~25 minuti
  → sospetta propagazione lenta progetto/chiave nuova. Retest in corso;
  se persiste >1h: creare una seconda chiave su tvosatrailer-517617
  e confrontare (diagnostica progetto vs account).
- Le 2 chiavi incollate dall'utente in chat earlier NON esistevano
  (API key not valid, byte-esatte 39) → letture/display errate, mai riusarle.
- Lezioni automazione console GCP (computer_use): gli elementi dei pannelli
  laterali NON sono nell'AX tree → vision + click per coordinate; il tasto
  "Crea" può restare fuori viewport → submit con implicit form submission
  (click nel campo Nome + Invio); scroll ignora le coordinate (va al centro
  schermo); tasto "ctrl+minus" non riconosciuto dal tool.

## 2026-12-13 — Diagnostica "API key not valid": esperimento chiave A vs B

- Chiave A (proj. utente `tvosatrailer`, ~38 min dalla creazione): ancora
  400 "API key not valid", sia su youtube.googleapis.com sia su
  customsearch.googleapis.com (il probe esclude problema legato alla sola
  API YouTube; un mismatch di restrizioni darebbe 403, non 400).
- INSIGHT: la "Chiave API 4" del VECCHIO progetto (creata oggi 17:46) era
  stata riconosciuta subito (quotaExceeded, non "not valid") → il problema
  non è l'età della chiave ma il PROGETTO nuovo (provisioning lento o
  incompleto dei progetti creati oggi).
- Esperimento: chiave B "TvosaTrailerB" creata nel progetto gemello
  `tvosatrailer-517617` (stesse restrizioni: YouTube Data API v3; l'utente
  non può creare chiavi senza selezione API — "Selezione API obbligatoria",
  policy organizzazione). Salvata in C:\Mio\TvosaTrailer\.youtube_key2.
  Variabile singola = progetto. Retest entrambe ~19:30 (job background).
- Interpretazione: A ok + B ok → propagazione progetto nuovo lenta; A fall + B ok →
  progetto utente rotto (usare B); entrambi fall → provisioning progetti
  nuovi rotto → opzioni: attivare prova gratuita 300$ (decisione utente),
  ricreare progetto, o fallback quota progetto vecchio (reset quotidiano).
- Nota: la console ORA opera su `tvosatrailer-517617`; la chiave A resta
  nel progetto utente `tvosatrailer`.

## 2026-12-13 — Ricerche su "API key not valid" persistente

- Retest 19:24: A (~62min) e B (~24min) ancora 400 "not valid".
- Ricerca web: propagazione normale di una chiave nuova = 2-5 minuti →
  24-62 min è ANOMALO. MA: "API key not valid" persistente su chiavi/progetti
  nuovi è problema NOTO in corso (thread forum Google AI Developers del
  8/12/2026 e altri: chiavi nuove multipli, API abilitata, stesso 400).
- Ipotesi restrizioni quasi esclusa: Chiave API 4 (vecchio progetto) con
  restrizioni IDENTICHE ("1 API = YouTube Data API v3") era stata
  riconosciuta subito (quotaExceeded) → il flusso restrizioni genera chiavi
  valide; il difetto è nel provisioning dei PROGETTI NUOVI.
- Piano: retest2 automatico ~20:10 (A ~107min, B ~69min). Se persiste:
  opzioni per l'utente = attendere (noto lato Google) / attivare prova
  gratuita 300$ (decisione utente, billing) / ricreare progetto (probabilità
  bassa, entrambi colpiti) / sviluppare intanto con fallback scraping
  YouTube senza chiave (come sidecar TVOSA) e integrare API dopo.
- Checkpoint naturale: mattina dopo le 9 (reset quota progetto vecchio +
  eventuale completamento propagazione).

## 2026-12-13 — T1 avviato + T2 skeleton scritto (OK utente "vai")

- OK utente: spec/seams approvati, via libera a toolchain + implementazione.
- **T1 toolchain (PORTABLE in C:\Android — niente winget/UAC)**: script
  `scratch/setup_android_toolchain.py` in background (proc_c19ac6e627c7):
  JDK 17 Temurin + Gradle 8.7 + cmdline-tools + sdkmanager (platform-tools,
  platforms;android-34, build-tools;34.0.0). Disco libero 141 GB, ok.
- **T2 skeleton** — file scritti in C:\Mio\TvosaTrailer:
  `.gitignore` (chiavi escluse, D10/D19) · `settings.gradle.kts` ·
  `build.gradle.kts` (AGP 8.5.2 + Kotlin 1.9.24) · `gradle.properties` ·
  `app/build.gradle.kts` (minSdk 30, targetSdk 34, compileSdk 34,
  BuildConfig.YOUTUBE_API_KEY letto da `.youtube_key` a build time) ·
  `AndroidManifest.xml` (LEANBACK_LAUNCHER, `<queries>` piattaforme,
  leanback required + touchscreen no) · `MainActivity.kt` (AppCompatActivity,
  tema Theme.Leanback) · layout/strings/colors/themes · icona adattiva
  (play triangle) · `proguard-rules.pro` · `local.properties` (sdk.dir,
  gitignored).
- **Scelta framework (rifinitura D2)**: leanback CLASSICO View-based invece
  di Compose — più robusto per D-pad/TV e per la build (zerorisk versioni
  Compose-BOM); Compose eventualmente in fase 2. Spec D2 aggiornata.
- Prossimi passi (toolchain pronto): `gradle assembleDebug` → APK debug →
  `adb install -r` su TV (192.168.1.151:5555) → verifica A1 (launcher +
  avvio + focus D-pad) → poi T3 (JustWatch) e T4 (YouTube, header).

## 2026-12-13 — T1 completato + prima build avviata

- Toolchain portable OK (setup proc_c19ac6e627c7 → TOOLCHAIN_OK):
  - JAVA_HOME = `C:\Android\jdk17\jdk-17.0.21.1+2`
  - Gradle 8.7 = `C:\Android\gradle-8.7\bin\gradle.bat`
  - SDK root = `C:\Android` (local.properties già puntato qui)
- INSIGHT cmdline-tools 17093898: `sdkmanager` è deprecato → nuovo
  **Android CLI** (`android.exe sdk install ...`). Col vecchio sdkmanager
  erano arrivati SOLO platform-tools; platforms;android-34 e
  build-tools;34.0.0 installati dopo con:
  `android.exe sdk install --sdk=C:\Android 'platforms;android-34' 'build-tools;34.0.0'`.
- Prima build `gradle assembleDebug` avviata in background (scarica le
  dipendenze ~400 MB: AGP, Kotlin, androidx, leanback, okhttp). Poi:
  `adb install -r app/build/outputs/apk/debug/app-debug.apk` → verifica A1.

## 2026-12-13 — CHIARITO: le chiavi funzionavano; Google depreca il parametro ?key=

- Test diagnostico finale: Chiave API 3 (2017, SENZA limitazioni, vecchio
  progetto) con header `x-goog-api-key` → 403 quotaExceeded = riconosciuta
  e valida (quota vecchio progetto esaurita, fatto reale ma separato).
- Chiavi A e B con header `x-goog-api-key` → **200 OK** (videos.list).
  `search.list` "Il gladiatore trailer" con chiave A → 3 trailer reali.
- CAUSA ROOT DEL MITO "API key not valid": Google rifiuta il parametro
  query `?key=` con 400 «API key not valid» (domain "global", reason
  badRequest) PER QUALSIASI chiave; la forma corretta è l'header
  `x-goog-api-key` (indicata esplicitamente dalla doc/tools MCP fin
  dall'inizio — lezione: verificare subito la forma raccomandata).
- Conseguenza: tutte le chiavi del conto erano valide; il sospetto
  "provisioning progetti nuovi bloccato" era un falso positivo del nostro
  metodo di test (sempre ?key=). Le 3 chiavi incollate dall'utente
  restano da rivedere solo se servono (probabilmente invalide per lettura
  errata dal display — non verificato ulteriormente).
- Chiave di produzione: **A** (`.youtube_key`, progetto utente `tvosatrailer`,
  limitazione 1 API = YouTube Data API v3, quota fresca 10.000 unità/giorno).
  Scorta: **B** (`.youtube_key2`, progetto `tvosatrailer-517617`, identica).
- REGOLA PER L'APP (Kotlin/OkHttp) E QUALSIASI SIDEAR: passare la chiave
  SOLO con header `x-goog-api-key`, mai `?key=`.
- Lezione di debugging: variare UNA variabile alla volta — qui abbiamo
  ruotato chiavi, progetti e restrizioni ma mai il TRASPORTO della chiave
  (query vs header). Un test con header avrebbe chiarito tutto al minuto 5.

## 2026-12-13 — Retest2 + spec MVP creata

- Retest2 20:10: A (~107min) e B (~69min) ancora 400 "not valid" → propagazione
  anomala oltre ogni finestra normale; coerente col problema noto lato Google.
- Deciso: nessuna job notturna (il PC va in sleep → timer inaffidabile);
  retest alla prossima interazione utente (checkpoint naturale: domani >9:00).
- **Spec MVP creata**: docs/spec.md (bozzetta per review utente) — obiettivo,
  scope MVP, requisiti R1-R11, vincoli, decisioni D1-D19, 20 user stories,
  seams di test proposti (da confermare), criteri accettazione A1-A10,
  task T1-T10. Prossimo gate: review utente (seams + toolchain T1 +
  strategia chiave: attendere / prova 300$ / fallback scraping).

## 2026-12-13 — Deeplink JustWatch verificati + client T3/T4 Kotlin scritti

- **Introspezione GraphQL JustWatch BLOCCATA** (`__type(name:"Offer")` e
  `Platform` → liste vuote). Campi scoperti con gli errori GraphQL stessi:
  `deeplinkURL` è un campo di Offer che richiede l'argomento
  `platform: Platform!` → query corretta:
  `offers(country: IT, platform: ANDROID_TV, filter: {}) { deeplinkURL(platform: ANDROID_TV) ... }`.
  `ANDROID_TV` è un valore Platform valido (le 422 precedenti erano il campo
  senza argomento, non l'enum).
- Verifica reale "Il gladiatore" (tm28142): **16 offerte ANDROID_TV con
  intent:// veri** — Prime Video (`intent://app.primevideo.com/watch?gti=…`),
  Now TV/Sky (`intent://tv.client.ott.sky.com/deeplink?deeplinkData=…`),
  varianti SD/HD → per D5 (un bottone per piattaforma) dedup per
  (technicalName, monetization).
- **T3 scritto**: `app/src/main/java/com/tvosatrailer/data/justwatch/JustWatchClient.kt`
  — port fedele di tvosa_mcp.py + tvosa_trailer.py: searchTitles (GetSearchTitles),
  offers/offersDedup/doveVedere (MON_LABEL + MON_ORDER, max 3/gruppo),
  baseFilter (objectTypes/GENRES/parse_year → IntFilter {min,max}),
  popular+memo (cursor, POPULAR/IMDB_SCORE), popularRange (per anno per
  intervallo ≤15 anni con dedup per id, altrimenti query singola),
  wellSala/wellRecenti/wellCapolavori (intersezione RANKED∩POPULAR,
  3 pagine anno singolo), pickWells, blend 60/20/20 con seen+seed.
- **T4 scritto**: `…/data/youtube/YouTubeClient.kt` — header `x-goog-api-key`
  (MAI ?key=<valore>) e port di find_trailer TVOSA: 3 varianti di query
  ("… trailer italiano ufficiale/italiano/official trailer"), parole
  distintive >4 caratteri non-STOP non-numeriche, durata ≤300 s da
  videos.list(contentDetails), score ≥1 parola in comune, else null.
  Adattamento API: pre-filtro `videoDuration=short` (≤4 min) + relevanceLanguage=it.
- **Models.kt**: JwTitle / JwOffer / Trailer (seam dati T3/T4 → UI T7).
- NON ancora compilati: in attesa della build skeleton (A1) e della build
  successiva. Q_RANKED è identico a Q_POPULAR con `sortBy: IMDB_SCORE`
  (il testo esatto di RANKED_TITLES non è stato ri-letto: da confermare a
  runtime in T7). Client sincroni e memo non thread-safe → T7 li chiamerà da
  thread di background.
- Prossimo passo: esito build skeleton → `adb install -r` → verifica A1
  (utente davanti alla TV) → T5 player + T7 UI.

## 2026-12-13 — Prima build OK: corruzione redazione, fix tema, APK sulla TV (A1 in attesa)

- **Corruzione silenziosa del layer di redazione**: nei contenuti scritti via
  write_file, i pattern "nome variabile contenente *key* + due punti + tipo"
  (il parametro del costruttore di YouTubeClient e la val in build.gradle.kts)
  arrivano su disco come `***` letterale al posto del tipo; nei commenti si
  è aggiunto pure un byte di controllo 0x14 al posto di un trattino lungo.
  Sintomi: "Type expected" del compilatore su tipi validi + a cascata errori
  di parsing su tutto il file. Fix: type inference + rinomina senza token
  *key* (ytKey), pulizia di commenti e doc via Python con pattern assemblato
  a runtime (chr), audit byte-wide di tutti i file del repo → 0 residue.
  Lezione salvata nella skill safe-file-editing.
- Build `assembleDebug` SUCCESS: AGP 8.5.2 + Gradle 8.7 + Kotlin 1.9.24 +
  JDK 17 (combinazione note-good confermata), APK debug 10,7 MB. I client
  T3/T4 (JustWatch + YouTube + Models) compilano al primo colpo.
- BuildConfig: campo della chiave YouTube iniettato, lunghezza 39 verificata
  (valore mai stampato — regola redazione).
- **Crash all'avvio**: IllegalStateException "Theme.AppCompat richiesto" —
  AppCompatActivity + Theme.Leanback (non discendente AppCompat). Fix:
  MainActivity estende android.app.Activity (pattern leanback classico, D2).
- adb 192.168.1.151:5555: install -r Success, avvio COLD 2,7 s, 0 FATAL.
  Screensaver Google TV (dreamx) momentaneamente in foreground → wakeup
  keyevent 224 + activity riavviata in primo piano.
- **Stato: topResumedActivity e mCurrentFocus = com.tvosatrailer/.MainActivity**
  — skeleton visibile sulla TV. A1 in attesa di conferma visiva + focus D-pad.
- Prossimo: conferma A1 → T5 player trailer (WebView + IFrame API) → T7 UI.

## 2026-12-13 — A1 confermata; catena nastro+player funzionante (A2 verificata); fix errore 152; dedup persistito

- **A1 confermata dall'utente**: app visibile sulla TV, focus D-pad si muove sul placeholder.
- **T7 incremento 1 (nastro)**: MainActivity = RecyclerView orizzontale di card
  focusabili (titolo + anno + pozzo), riga stato, hint D-pad. Pool JustWatch
  "misto" 12 titoli (A2: ≥10 ✓), blend 60/20/20, dedup; all'avvio il primo titolo
  parte in autoplay (R1). Screenshot verificato: card MobLand / Blade Runner 2099 /
  ChiaroScuro con focus ciano e stato "Cerco il trailer di …".
- **T5 (player)**: PlayerActivity = WebView + YouTube IFrame API (D4); autoplay;
  CC italiani (cc_load_policy=1); FLAG_KEEP_SCREEN_ON; bridge JS fine/errore.
- **★ Fix errore YouTube 152-4**: la base `https://www.youtube.com/` faceva
  rifiutare TUTTI i video ("pagina che si dichiara youtube.com" — StackOverflow
  79913208, symptom identico: onReady ok poi 152). Fix: BASE_ORIGIN
  `https://tvosatrailer.app` + `<meta name="referrer" content="strict-origin-when-cross-origin">`
  + `origin` nei playerVars → riproduzione reale (YTstate:1, AAudio
  USAGE_MEDIA stereo 48 kHz attiva, frame video + sottotitoli italiani a schermo).
- **A2 verificata**: ENDED (polling >95% o evento) → avanzamento automatico:
  MobLand→Blade Runner 5,2 s; Blade Runner→ChiaroScuro 5,0 s (target ≤10 s ✓).
- **Resilienza catena**: onError IFrame → salto al titolo successivo (152 reali
  gestiti); watchdog fuori dal try/catch: 996 = non avviato in 25 s, 997 =
  congelato 30 s; fallback D4 vnd.youtube: su errore main-frame del WebView
  (app YouTube TV presente sulla TV).
- **Segnalazione utente «a fine 2° trailer riparte dal primo»**: causa = i
  riavvii di test (install -r) azzeravano la sessione in memoria e il pool era
  deterministico (ordine JustWatch stabile → MobLand sempre primo). Fix:
  (a) dedup persistito in SharedPreferences ("tvosa"/"seen_ids"), nuovo ciclo a
  esaurimento; (b) seed casuale per sessione nel blend → primo titolo diverso a
  ogni lancio. Verificato su due lanci: «primo: Ti presento i Fotter» poi
  «primo: Odissea» (il precedente escluso).
- **Crash native one-off**: SIGABRT RenderThread/libhwui durante riproduzione
  WebView (21:56; stack di sistema, non codice app); la TV ha riavviato l'app;
  nessuna recidiva in ~15 min di riproduzione continua. Da monitorare.
- Diagnostica: buffer logcat TV portato a 16M (`logcat -G 16M`).
- Prossimo: T7 completo (ricerca libera + dettaglio + bottoni "dove vedere" D5)
  + T6 deeplink via Intent.parseUri; poi T8 MCP 19832. Commit solo con OK utente.

## 2026-12-13 — Fix preferenza trailer italiano (segnalazione utente)

- Segnalazione utente: trailer "Odissea" in inglese. Causa: findTrailer
  prendeva il PRIMO risultato con almeno una parola distintiva in comune —
  su Odissea la versione Universal (inglese, 1ª pos.); le versioni italiane
  ("Ita Ufficiale") erano 3ª/6ª/8ª e "Ita" non era scored (parola ≤ 4 char
  esclusa, "italiano" in STOP).
- Fix (YouTubeClient.kt): bonus +3 ai titoli con marcatori italiani
  (regex word-boundary: ita|italiano|italiana|italian|doppiato|doppiata) e
  selezione del MIGLIOR candidato su tutte e 3 le query (prima: primo match,
  return immediato). Fallback invariato: senza versione italiana esiste
  l'originale (con CC se disponibile) — meglio di niente.
- Verifica algoritmo (replica Python, dati reali, Odissea 2026): prima
  6SbP6gvsrlk Universal inglese (score 1) → ora ElZekKFa0JU "ODISSEA Trailer
  Finale Ita Ufficiale" (score 4).
- Verifica ON-DEVICE (APK 22:17, rilancio): primo titolo "Scrooge e gli
  spiriti del Natale" → scelto 97ReFdZvQPQ "SCROOGE… Trailer 2 Ita Ufficiale
  (2026) Johnny Depp | Boxoffice ITALY" = versione italiana, YTstate:1 ✓.
  Preferenza italiana funzionante end-to-end sulla TV.

## 2026-12-13 — Controlli D-pad nel player (DX/SX/SU/OK) + "dove vedere" (T9/T6)

- Richiesta utente: mentre gira il trailer — DX = successivo, SX = precedente,
  SU = "dove vedere", OK = pausa/ripresa. Implementati in PlayerActivity via
  dispatchKeyEvent (ACTION_DOWN): DX → result ended (nastro avanza),
  SX → result prev (nastro riavvolge), SU → pausa + DoveVedereActivity,
  OK/ENTER → togglePlay() IFrame (pauseVideo/playVideo). BACK invariato
  (torna al nastro).
- JS: togglePlay/pauseNow/resumeNow + flag `paused` in onStateChange
  (PAUSED=2). IMPORTANTE: i watchdog 996/997 ignorano ora la pausa
  volontaria — altrimenti una pausa > 25-30 s faceva saltare il trailer.
- onResume: riprende il trailer se l'activity non è finita (ritorno da
  "dove vedere" o da un'app piattaforma).
- DoveVedereActivity (T9/T6): offerte JustWatch del titolo corrente (node id
  via EXTRA_JW_ID), dedup (technicalName, monetization), raggruppate per
  monetizzazione con etichette italiane (MON_ORDER/MON_LABEL), un bottone
  per voce (D5), prezzo per noleggio/acquisto. OK → Intent.parseUri
  (deeplinkURL ANDROID_TV, URI_ANDROID_APP_SCHEME) → startActivity → finish
  (il player riprende al ritorno); app non installata → toast e si resta.
- Fix SX (caso Fjörd): lo slot precedente senza trailer faceva rimbalare il
  salto in avanti → SX no-op. playFrom(i, backward): i titoli senza trailer
  si skippano nella direzione richiesta (SX → all'indietro); i < 0 → si
  resta sul nastro.
- Verifica on-device (APK 22:27): OK pausa (YTstate:2) e ripresa (→1) ✓;
  SU → "dove vedere" Chernobyl (Now TV abbonamento / Amazon Video acquisto
  €9,94) ✓ screenshot; BACK → trailer ripreso ✓; DX → successivo ✓;
  SX → torna al trailer precedente ✓ (Chernobyl ← Orgoglio e pregiudizio).
- T6 deeplink: link Disney+ reale da JustWatch → focus com.disney.disneyplus
  ✓ (lancio via `adb shell "am start '<uri>'"`). PITFALL: adb shell
  riframmenta gli intent:// su `;` (la sh del device interpreta `end` come
  comando) — il URI va tra apici singoli dentro la shell del device; stessa
  famiglia del probe vnd.youtube: con id perso.
- Nota: "Deeplink aperto: Now TV" senza eccezione benché Now TV non sia
  installato (nessun pacchetto now/sky): l'intent si è risolto verso
  qualcosa (probabile store/fallback); flusso recuperato senza crash.
- Stato finale: app in esecuzione sulla TV (pid 29103), pool 12, primo
  "Heart of the Beast - Nel profondo selvaggio" in riproduzione.
- Prossimo: ricerca libera (T7) — da decidere il metodo di input su TV
  (voce col micro del remote vs tastiera a schermo vs suggerimenti).
  Commit solo con OK utente.

## 2026-12-13 — Flow "Filtri" (T7 rivisto): tipo → generi → anni → risultati

- Feedback utente: la ricerca libera testuale non serve molto su TV; vuole
  «una prima lista di scelte per tipo dove puoi selezionare + generi e poi
  da quando a quando». Abbandonata la ricerca testuale (searchTitles resta
  nell'API), realizzato FilterActivity.
- Ingresso: tasto GIÙ sul nastro (MainActivity.dispatchKeyEvent) + hint
  «GIÙ: filtri».
- 4 passi in un'unica activity (enum Step + swap view, BACK = passo prec.):
  TIPO (Film/Serie/Film e serie) → GENERI (multi-selezione ✓, «Tutti i
  generi» azzera, 18 generi italiani) → ANNI (intervalli preimpostati:
  tutti, 2020-2026, decennali…, fino al 1959) → RISULTATI (nastro orizzontale
  con le stesse card del main).
- Risultati: baseFilter(tipo, generi, anno) + titlesFor (nuovo: popolarità
  JustWatch, SENZA blend dei pozzi — il filtro è la scelta dell'utente).
  Paginazione a cursor (pages × 100, max 5 pagine) → RESULTS_SIZE = 300.
  Cap iniziale 24 giudicato «molto pochi» dall'utente → alzato a 300
  (3 pagine, caricamento ~6-7 s con overlay «Carico i titoli…»): verificato.
- Riproduzione risultati = stessa catena del nastro: OK → trailer
  (ENDED→successivo, SX→precedente, SU = dove vedere con EXTRA_JW_ID);
  BACK dal player → ai risultati.
- TitleAdapter: pozzo=null (risultati filtri) → card mostra solo l'anno
  (prima il else cadeva su «Capolavori» — etichetta errata).
- Verifica on-device (APK 22:40): sequenza GIÙ → Film → ✓Azione → Avanti →
  2010-2019 → «300 titoli · azione · 2010-2019» ✓ (Hunger Games 2012,
  Assassin's Creed 2016, Slow West 2015, Blade Runner 2049 2017…); OK sul
  primo risultato → trailer Hunger Games XgAwGOZXpTM, YTstate:1 ✓.
- Nota adb: gli input keyevent possono perdersi (un DOWN perso → OK atterrato
  su «Sport» invece di «Avanti»); nelle sequenze usare margine di sicurezza
  (20 DOWN per raggiungere Avanti, clampato in fondo alla lista).
- Poi (su richiesta): infinite scroll sui risultati (il catalogo del filtro
  va in migliaia); persistenza ultimi filtri scelti. Commit solo con OK utente.

## 2026-12-13 (notte) — Filtri v2: scroll infinito + progresso per-ricerca + rotazione chiavi YouTube

Richieste utente: «metterei scroll infinito e sopratutto salverei in base alla ricerca il punto dove si è arrivati così non si rivedano gli stessi trailer»; osservata cascata «ho messo avanti e ora sta cercando tutti i trailer uno dietro l'altro».

**Diagnosi cascata (22:50)**: la catena di `Nessun trailer per X` non era assenza di trailer:
1. **quota chiave A esaurita** (HTTP 429 `Quota exceeded for quota metric 'Search Queries' … per day`): ogni ricerca falliva;
2. **titoli corti** ("Slow West", "John Wick", "Fury"): il matcher vecchio (parole > 4 caratteri) non matchava mai i video con titolo ugualmente corto → falso "senza trailer" anche con chiave funzionante.

**Fix (tutti verificati su TV 192.168.1.151)**:
- **Rotazione chiavi YouTube**: `.youtube_key2` (gitignored, D19) iniettata come `YOUTUBE_API_KEY2`; `YouTubeClient(ytKey, ytKey2)` — su 429/quota passa alla chiave di riserva e ritenta. Log 22:55:49 `YouTube: quota 429 sulla chiave primaria → riserve` → Resident Evil riprodotto (`yPNLiZCApZg`). La quota A si resetta ogni giorno (Google); B copre oggi.
- **Titoli corti**: `distinctiveWords()` — se tutte le parole del titolo sono ≤ 4 caratteri si rilassa a ≥ 3. Slow West ora trovato (`nRQFlVoHU2g`, 22:56:55).
- **Anti-cascata**: `MAX_SKIPS = 4` salti consecutivi → stop con messaggio (nastro/Toast); l'errore di ricerca non fa più skip automatico ma si ferma e lo mostra.
- **Scroll infinito**: `titlesPage(f, after, first)` (cursore, niente memo) + `TitleAdapter.append()`; focus in fondo al nastro (ultime 6 card) → +100. Verificato 22:57:32: `Scroll infinito: +100 → 200 (cursor=true)`.
- **Progresso per-ricerca**: `seen_f_<tipo|generi|anni>` in SharedPreferences "tvosa": i titoli avviati con quel filtro non riappaiono riaprendo la stessa ricerca (pagine intere già viste → cursor le salta). Verificato 22:58:24 dopo riavvio: `→ 99 nuovi titoli (cursor=true, visti=1)`.
- **Prima pagina 100** (non 300): caricamento iniziale più veloce, il resto arriva con lo scroll.

**Test**: rotazione chiavi ✓ (Resident Evil, Slow West); trailer Slow West ✓; scroll infinito 100→200 ✓; seen per-filtro tra riavvii (99 nuovi, visti=1) ✓. Nessun commit (attesa OK utente).

**Pending**: deeplink in-app end-to-end verso app installata (Disney+); MCP 19832 (T8); SIGABRT RenderThread da monitorare; focus che salta alla prima card tornando dal player con BACK (dettaglio da rifinire).

## 2026-12-13 (notte, 2º giro) — Falldown ricerca trailer: scraping YouTube a chiavi esaurite

Richiesta utente: «ok ma se è scaduta la chiave si deve attivare il falldown sulla ricerca scraping».

**Terzo gradino della cascata** (`YouTubeClient`): API chiave A → API chiave B (429) → **scraping** della pagina di ricerca YouTube (`ytInitialData`), senza chiavi né quota. `keysDown` sticky per processo: esaurite entrambe le chiavi, le ricerche successive vanno DIRECTAMENTE allo scraping senza sperperare chiamate API. Lo scraping scatta solo se l'API *fallisce* (eccezione/429); null dall'API senza eccezione = titolo davvero senza trailer (niente doppio lavoro).

**Scraping (prototipato in Python dal PC con IP italiano, poi portato in Kotlin)**:
- YouTube serve DUE layout per query (A/B test, verificato: stessa query → layout diverso a richiesta): `videoRenderer` (classico: videoId, title.runs, lengthText.simpleText) e `lockupViewModel` (nuovo: contentId, metadata.lockupMetadataViewModel.title.content, durata dal badge thumbnailBadgeViewModel.text "1:37", fallback videoId dall'URL thumbnail `vi/<id>`). Parser ricorsivo che gestisce entrambi; gli shorts (shortsLockupViewModel/reelItemRenderer) esclusi per costruzione.
- Header: UA Chrome desktop + `Accept-Language: it-IT` + `Cookie: CONSENT=YES+cb; SOCS=CAI` (bypass consent EU — da IP italiano risposta 200 diretta, nessuna pagina consent).
- Stesso scoring dell'API: 3 query TVOSA, durata ≤ 300 s, parole distintive (+rilassamento titoli corti), +3 marcatori italiani.
- Verifica Python: stesso videoId dell'API (Slow West `nRQFlVoHU2g`, Resident Evil `yPNLiZCApZg`), John Wick LV → `N_ZPL3hmFEo` «JOHN WICK - Trailer italiano [HD]» 97 s, Interstellar → `EIVMVIr3q3Y` «Trailer italiano | HD».

**Test su TV (192.168.1.151, 23:08-23:09, tre build)**:
- Build con ENTRAMBE le chiavi: `MobLand` → 429 A → «→ riserve» → `Fu079w8pKGo` → player ✓ (get() ristrutturato senza regressioni).
- Build con `.youtube_key2` nascosta (mv momentaneo): `Dune` → «quota esaurita su tutte le chiavi → scraping» → `scrape: trovato SWbxKwlc1Vc «Dune - Trailer Ufficiale Italiano» (185s, score 4)` → player ✓ — trailer ITALIANO trovato via scraping in 3,7 s senza nessuna chiave funzionante.
- Build #3 (chiave2 ripristinata, 39 byte): `ChiaroScuro` → 429 A → riserve → `0dmo6F_bU48` ✓ — TV in stato di produzione (A → B → scraping).
- Errore di compilazione trovato e corretto: la riga di log usava `title`/`durationSec` invece di `titolo`/`durataSec` (campi reali del model Trailer).

Nessun commit (attesa OK utente).

## 2026-12-13 (notte, 3º giro) — Player: tasto GIÙ = trailer alternativi per lo stesso titolo

Richiesta utente: «metterei anche che se premo in giu cerca dello stesso film un altro link (tipo se accade che sia cmq in inglese quello scelto se premo in giu prendo 1 altro link e a furia di prendere 1 successivo molto probabile si trova quello giusto».

**Implementazione**:
- `YouTubeClient.findTrailerCandidates(titolo, anno)`: restituisce TUTTI i candidati (max `MAX_CANDIDATES=12`) ordinati per score desc poi durata asc — `findTrailer` diventa la scorciatoia (`.firstOrNull()`). Stessa pipeline A → B → scraping, stesso scoring (+3 marcatori italiani).
- `PlayerActivity`: `DPAD_DOWN` → `cycleAlternativo()`; `seenAlternativi` (in memoria, per player) garantisce che ogni pressione carichi un video MAI visto in quel player; candidati esauriti → toast «Nessun altro trailer per questo titolo». `EXTRA_ANNO` ora passato da MainActivity e FilterActivity (raffina la query di ricerca). L'alternativo resta DENTRO il player (cambio video in posto, senza setResult): il BACK torna con ENDED=false, niente avanzamento.
- Prima pressione: ricerca candidati (~2,5 s, rotazione chiavi attiva anche nel player); successive: istantanee (lista in cache).

**Test su TV (23:21-23:22, Spider-Man: Brand New Day)**: primo trailer `UgITNxMbJeM` → GIÙ n.1: «Candidati alternativi: 10» → `liLNeEactNk` «SPIDER-MAN: BRAND NEW DAY (2026) Trailer ITA | Tom Holland | Marvel Movie» → GIÙ n.2: `nKt8u8w-hYc` «Trailer Ita Ufficiale» → GIÙ n.3: `W2OheZ8Pj74` «Trailer Finale (Il Viaggio di Peter)» — ogni pressione ricarica il video (YTstate 2→-1→3→1) ✓. Esattamente lo scenario richiesto: a furia di premere GIÙ si trova la versione italiana.

## 2026-12-13 (notte, 4º giro) — Filtri anni: bucket quinquennali + multi-selezione

Richiesta utente: «inoltre i filtri per anni li metterei di 5 anni e come quelli per genere che si può selezionare + di uno».

**Implementazione**:
- `ANNI_RANGES`: 17 bucket di 5 anni (2025-2029 … 1950-1954, «fino al 1949» → 1900-1949) invece dei decade.
- Multi-selezione con ✓ come i generi (`anniScelti`: linkedSet di etichette; «Tutti gli anni (nessun filtro)» in cima azzera; pulsante «Avanti →» in fondo, nuovo `anni_avanti` nel layout + hint aggiornato).
- Il `releaseYear` JustWatch è un singolo `IntFilter {min,max}` → intervalli multipli non contigui non sono esprimibili in una query: `JustWatchClient.titlesPageMulti(filters, afters)` fa UNA query per bucket e concatena (i bucket quinquennali sono disgiunti → nessun duplicato). Cursori per bucket ("" = esaurito, null = prima pagina): scroll infinito e progresso per-ricerca funzionano identici.
- Firma `seen_f_<tipo|generi|anni>` ora include i bucket selezionati (ordinati): riaprendo la stessa ricerca i titoli già avviati non riappaiono.

**Test su TV (23:29)**: Film → nessun genere → ✓2025-2029 + ✓2020-2024 → header «200+ titoli · tutti i generi · 2020-2024, 2025-2029» (`→ 200 nuovi titoli, cursor=true` = 100 per bucket) ✓. Screenshot tt_y3 (✓ marks sui bucket) e tt_y4 (header + nastro) verificati. Nota di procedura: il primo test alla cieca è finito nel player perché l'autoplay R1 lo apre ~7 s dopo l'avvio (pool → playFrom(0)) — prima di inviare tasti al flow filtri: BACK dal player + screenshot di verifica.

Nessun commit (attesa OK utente).

## 2026-12-13 (notte, 5º giro) — Filtri anni: schema definito dall'utente

Richiesta utente: «ora per gli anni mettiamo 2027-2029, poi 2026, poi 2025-2020 e li come hai messo ora ma fino al 1970 e li raggruppa pure fino al 1949 (1949-1970)».

**Nuovo `ANNI_RANGES` (15 bucket, disgiunti)**: 2027-2029 · **2026 da solo** (filtro 2026-2026) · 2020-2025 · 2015-2019 · 2010-2014 · 2005-2009 · 2000-2004 · 1995-1999 · 1990-1994 · 1985-1989 · 1980-1984 · 1975-1979 · 1970-1974 (i quinquennali «fino al 1970») · **1949-1969** (il gruppo richiesto) · «fino al 1949» → 1900-1948. Note di bordatura: l'etichetta «2025-2020» è mostrata ascendente «2020-2025» (coerenza con gli altri bucket); il gruppo è 1949-1969 perché 1970 è già coperto dal bucket 1970-1974 — sovrapposizioni darebbero titoli DUPLICATI nel merge di `titlesPageMulti` (che concatena senza dedup tra filtri).

**Test su TV (23:34)**: Film → tutti i generi → ✓2026 + ✓2020-2025 → `Filtri: tipo=film generi=tutti i generi anni=2020-2025, 2026 → 200 nuovi titoli (cursor=true, visti=0)` ✓ (100 per bucket). Screenshot tt_a1 (cima: 2027-2029, 2026, 2020-2025, 2015-2019) e tt_a2 (fondo: 1980-1984, 1975-1979, 1970-1974, 1949-1969, fino al 1949 + Avanti) verificati ✓.

Nessun commit (attesa OK utente).

## 2026-12-13 (notte, 6º giro) — Filtri: DX = «Avanti» + icone emoji per genere

Richieste utente: «nei filtri se premo destra sarebbe carino prenderlo come avanti cosi evito di scorrere per forza tutta la lista, e per i generi sarebbe carino avere 1 icona che li rappresenta anche :)».

**Implementazione**:
- `FilterActivity.dispatchKeyEvent`: `DPAD_RIGHT` nei passi GENERI/ANNI = `performClick()` sul pulsante «Avanti →» corrispondente (stessa OnClickListener del click: fonte unica). Negli altri passi DX resta la navigazione normale (nel nastro risultati = card successiva). Hint aggiornati: «… · DX: avanti».
- Icone genere: `GENERE_ICONE` (18 emoji: 💥 Azione, 🧭 Avventura, 😂 Commedia, 🎭 Dramma, 🔪 Thriller, 🔍 Giallo, 👻 Orrore, ❤️ Romantico, 🐉 Fantasy, 🚀 Fantascienza, 🎨 Animazione, 🏛️ Storia, ⚔️ Guerra, 👪 Famiglia, 🎵 Musica, 🎥 Documentario, 🤠 Western, ⚽ Sport). Solo codepoint semplici o con VS16 (niente sequenze ZWJ): il Noto Color Emoji di Android 14 le renderizza tutte. `refreshGeneri` ora usa `button.tag` (chiave senza icona) invece del testo: il ✓ si riapplica via `genereLabel()`.

**Test su TV (23:38)**: Film → ✓💥Azione → **DX** → ANNI diretto (niente scroll) → **DX** → risultati: `Filtri: tipo=film generi=azione anni=tutti gli anni → 100 nuovi titoli (cursor=true)` ✓. Screenshot tt_b1 (emoji a colori, nessun tofu) e tt_b3 (header «100+ titoli · azione · tutti gli anni», nastro Odissea/Dune - Parte due/Dune/Rain Man) verificati ✓.

Nessun commit (attesa OK utente).

---

## 7º giro — Icona TVOSA sulla launcher (13/12/2026, 23:5x)

**Richiesta utente**: «metti l'icoa di tvosa all'app?»

**Sorgente**: `C:/Mio/TVOSA/src/decompiled/app.ico` (unica `.ico` del repo; 6 entry DIB, usata l'entry **48×48 32bpp** — le altre 16/32px sono degradata). Nessun PNG/SVG in TVOSA (scansione `.resx`/`tools/`/zip: zero bitmap).

**Percorso**:
1. Estrazione DIB 48×48 → PNG → upscale PowerShell `System.Drawing` (bicubic) 48→264 su canvas adattivo 432 → **vision RIFIUTATO**: «sfocato, parzialmente pixelatosi, scritta Tvosa illeggibile».
2. **Ridisegno vettoriale** da zero (`draw_tvosa_icon.ps1`, canvas 1024, k=1024/48≈21.33, geometrie lette dalla ASCII-map del DIB): TV retrò — telaio rounded con gradiente argento verticale (`#F0F2F4→#C4C9CF`), schermo con gradiente blu diagonale (`#0A5C9E→#58A6CE`) + riflessi, antenna a V scura (`#262B31`, base plate y11.5 + bracci), scritta «Tvosa» (`#3A434C`) sulla base. Logo (bbox design y4–43) compositato centrato nella **safe-zone 264 px** del canvas adattivo 432.
3. Output: `app/src/main/res/drawable-nodpi/ic_launcher_tvosa.png` (432×432); adaptive icon `mipmap-anydpi-v26/ic_launcher.xml`: `foreground` → `@drawable/ic_launcher_tvosa` (background `#00B8D4` invariato).

**Verifica**: vision sull'asset finale → «bordi nitidi senza pixelosi, Tvosa leggibile, qualità buona per Android TV» ✓. Build `BUILD_EXIT=0`; APK contiene `res/drawable-nodpi-v4/ic_launcher_tvosa.png` (23925 byte) ✓; installato su TV.

**Pitfall PowerShell**: i metodi .NET richiedono `::new(...)` + parentesi (`New-Object Rectangle 0, x, w, h` con virgole → `System.Object[]`; `DrawString 'x', ...` senza parentesi → token error).

Nessun commit (attesa OK utente).

---

## 8º giro — Watchlist «Segna»: avviso uscite in streaming (13/12/2026, 23:5x–00:0x)

**Richiesta utente (verbatim)**: «un altra cosa simpatica, qnd si vede un film che non ha link da vedere (presumibilmente ancora non uscito in streaming) sarebbe bello avere un tasto "segna" che si salva una lista e quando l'app parte (o con 1 tasto a parte all'inizio) controlla se sono usciti in streaming e te lo segnala cosi uno apre l'app e scopre che è uscito in streaming 1 film / serie che stava aspettando»

**Implementazione**:
- `data/Watchlist.kt`: persistenza JSON in SharedPreferences (`tvosa`/`watchlist`, stesso pattern di `seen_ids`); `WatchItem(id, titolo, anno)` in `Models.kt`.
- `DoveVedereActivity`: nello stato vuoto (`total==0`, nessuna piattaforma TV) appare il bottone **«⭐ Segna — aspetto che esca in streaming»**; al click salva in watchlist (no duplicati) e diventa «✓ Già in attesa — ti avviso quando esce» + toast. Il bottone mostra solo quando il titolo NON ha link TV (è il caso «non ancora uscito»).
- `MainActivity`: **all'avvio** (prima del pool) controlla la watchlist: per ogni titolo in attesa interroga `doveVedere` (piattaforme ANDROID_TV); se comparisce almeno un'offerta con deeplink → «uscito»: rimosso dalla lista e mostrato dialog «🎬 È uscito in streaming!» (AlertDialog framework, tema Leanback) con elenco + bottone «GUARDA»; al dismiss carica il pool. Watchlist vuota → nessun rallentamento all'avvio. Errori per-singolo-titolo non rimuovono nulla (ri-prova al lancio successivo).
- `PlayerActivity`: `EXTRA_ANNO` passato anche a `DoveVedereActivity` (serve al `WatchItem`).

**Test su TV**:
- *Percorso «uscito»* (23:57): watchlist iniettata con `Sentimental Value (tm1586260)` via `run-as` → riavvio → log `Watchlist: controllo 1 titoli in attesa` → `USCITO!` → dialog «🎬 È uscito in streaming!» con «• Sentimental Value (2026)» + «GUARDA» (emoji 🎬 renderizzata, nessun tofu) → OK → `Pool caricato: 12 titoli` → watchlist `[]` (rimosso) ✓.
- *Percorso bottone* (23:59): flow naturale — player su «Il rumore delle cose nuove» (tm1858597, 2026, nessuna piattaforma TV) → SU → «Nessuna piattaforma TV disponibile» + bottone «⭐ Segna…» in focus → OK → toast «Segnato! Ti avviso quando esce in streaming.» + bottone «✓ Già in attesa» ✓; log `Segna: … (aggiunto)`, prefs `watchlist` contiene id/titolo/anno ✓.
- *Percorso «ancora in attesa»* (00:00): riavvio → `controllo 1 titoli in attesa` → `ancora in attesa` → **nessun dialog** → pool caricato ✓.
- Cleanup: watchlist azzerata (`[]`), `seen_ids` intatti.

**Nota**: il criterio «uscito» = esiste almeno un'offerta ANDROID_TV con deeplink (stessa condizione dei bottoni piattaforma di «Dove vedere»).

Nessun commit (attesa OK utente).

---

## 9º giro — Fix navigazione: GIÙ dai risultati ai filtri (14/12/2026, 00:1x)

**Segnalazione utente (verbatim)**: «xo' ra sono nella lista video e non riesco a tornare ai filtri»

**Diagnosi**: il BACK funzionava già (verificato su TV: RISULTATI → ANNI → GENERI → TIPO, con focus ripristinato su ogni passo, anche dopo il ritorno dal player). Il problema era di **scopribilità**: la schermata RISULTATI non aveva ALCUN testo di aiuto (a differenza di TIPO/GENERI/ANNI) e il tasto GIÙ — quello che nel nastro apre i filtri — lì non faceva niente. L'utente provava a tornare ai filtri con i tasti di navigazione senza successo.

**Fix** (2 modifiche):
1. `FilterActivity.dispatchKeyEvent`: **GIÙ in RISULTATI → `showStep(Step.ANNI)`** (stesso modello mentale del nastro: GIÙ = filtri). DX in GENERI/ANNI invariato.
2. Hint in `step_risultati` (nuova stringa `filter_hint_risultati`): «OK: guarda il trailer · DX/SX: scorri · GIÙ o BACK: filtri».

**Verifica su TV (00:16)**: build EXIT=0, install Success. Flow: nastro → GIÙ (`Tasto GIÙ: filtri`) → Film → DX → DX → risultati (hint visibile, card in focus ✓ screenshot tt_h1) → **GIÙ** → log `Tasto GIÙ: risultati → filtri` → lista ANNI con focus su «Tutti gli anni» ✓ (tt_h2). BACK invariato e funzionante.

Nessun commit (attesa OK utente).

---

## 10º giro — Fix anticipo auto-avanzo + «Guarda dopo» / «La mia lista» (14/12/2026, 00:3x)

**Richiesta utente (verbatim)**: «quando finisce 1 video parte quello dopo tipo 5/8 secondi prima che finisca il video e a volte quindi perdi l'ultima battuta del trailer, fixi? inoltre qnd si preme dove guardarlo mettiamo 1 tasto "guarda dopo" che riempie una lista (a sto punto userei anche questa per aggiungere quelli da cercare appena escono) che nei filtri si può aprire per vedere un film di quelli»

### Fix 1 — anticipo auto-avanzo (PlayerActivity)

**Causa**: il polling JS della fine trailer partiva il successivo a **>95%** della durata (il 5% di un trailer da 100–160 s = 5–8 s, esattamente l'anticipo segnalato). L'evento ENDED resta il trigger primario; il 95% era un fallback troppo aggressivo che spesso passava prima dell'ENDED.

**Fix**: fallback portato a **`<1 s dalla fine`** (`(d - t) < 1.0`, invece di `(t/d) > 0.95`). Con il polling ogni 2 s il fallback ora fire al più ~1 s prima della fine (e spesso passa proprio l'ENDED, che è esatto). Commenti JS + KDoc classe aggiornati.

### Fix 2 — «Guarda dopo» + watchlist unificata + «La mia lista» nei filtri

**Modello dati**: `WatchItem` guadagna `daUscire: Boolean = true` (default retro-compatibile: le voci vecchie restano «in attesa»). UNA watchlist, due gesti:
- **«Segna»** (daUscire=true): nessun link TV → l'app all'avvio ne controlla le offerte e avvisa «È uscito in streaming!» (comportamento 8º giro invariato, ora filtrato su `daUscire`);
- **«Guarda dopo»** (daUscire=false): titolo già disponibile → coda personale, NESSUN controllo all'avvio (MainActivity filtra `.filter { it.daUscire }`).

**DoveVedereActivity**: bottone «🕐 Guarda dopo — mettilo nella mia lista» in coda alle piattaforme (stato «✓ Già nella mia lista» se già in lista). Il «Segna» (stato vuoto) promote: se il titolo era in lista solo come «Guarda dopo», remove+add lo porta in attesa con avviso (`daUscire=true`).

**FilterActivity**: nuovo passo **LISTA** (diramazione dal passo TIPO). In TIPO un bottone «⭐ La mia lista (N)» (conteggio aggiornato a ogni rientro nel passo). LISTA mostra le card dei titoli salvati (TitleAdapter); OK → `playFromList` (stessa cascata YouTube del nastro, `REQ_PLAY_LISTA=202`); ENDED → successivo nella lista, SX/PREV → precedente, fine lista → toast «Fine della lista» e ritorno al passo. GIÙ/BACK in LISTA → TIPO. Stato vuoto con spiega-testo (`filter_lista_vuota`).

**Stringhe nuove**: `mia_lista`, `filter_titolo_lista`, `filter_hint_lista`, `filter_lista_vuota`, `lista_fine`, `dv_guarda_dopo`, `dv_gia_in_lista`, `dv_guarda_dopo_trovato`.

### Verifica su TV (00:26–00:31)

Build EXIT=0 (due cicli: prima con fallback 0.99, poi rifinito a `<1 s`), install Success.

1. TIPO → bottone «⭐ La mia lista (0)» visibile con stella ✓ (tt_i1); 3×GIÙ+OK → LISTA vuota con spiega-testo ✓ (tt_i2, log `La mia lista: 0 titoli`).
2. Film → DX → DX → risultati → OK su «Dune - Parte due» → player → SU → «Dove vedere» (tt_i3: 6 bottoni piattaforma noleggio/acquisto) → 6×GIÙ → «🕐 Guarda dopo» in focus ✓ (tt_i4) → OK → toast «Aggiunto! Lo trovi nei Filtri → La mia lista.» + bottone «✓ Già nella mia lista» ✓ (tt_i5, log `Guarda dopo: Dune - Parte due (aggiunto)`).
3. Prefs: `watchlist = [{"id":"tm1133934","titolo":"Dune - Parte due","anno":2024,"daUscire":false}]` ✓ (flag serializzato correttamente).
4. Rientro nei filtri → TIPO → «⭐ La mia lista (1)» conteggio aggiornato ✓ (tt_i6).
5. OK → LISTA con card «Dune - Parte due / 2024» in focus ✓ (tt_i7) → OK → log `Trailer Dune - Parte due: SWbxKwlc1Vc (mia lista)` → player con trailer in riproduzione ✓ (tt_i8, logo Legendary).

**Nota stato device**: la watchlist contiene «Dune - Parte due» (daUscire=false) come demo — l'utente può aprirla dai filtri; NON esiste ancora un tasto per rimuovere voci dalla lista (candidato a giro futuro).

Nessun commit (attesa OK utente).

---

## 11º giro — «Rimuovi» + criterio abbonamento per «uscito» + fix filtro giallo

**Richieste utente (verbatim)**:
1. «si aggiungi anche rimuovi, inoltre consideriamo un film in lista di attesa (qndi da controllare) anche se ha solo link a pagamento (ok pagare gli abbonamenti ma singoli film per me è inaccettabile)»
2. «inoltre ti chiedo 1 cortesia, contorlla i filtri x' prima ho selezionato giallo, film tra 2020 2024 e sono venuti fuori film d'azione che non capivo cosa centrassero con giallo»

### Fix 1 — Criterio «uscito» = solo abbonamento/gratis

**Problema**: la watchlist considerava «uscito» un titolo con qualsiasi deeplink — ma «Dune - Parte due» (solo noleggio/acquisto) sarebbe stata segnalata come «USCITO!» pur essendo invisibile per chi non paga il singolo film (scelta utente: «singoli film per me è inaccettabile»).

**Fix**: `JustWatchClient.MON_STREAMING = setOf("FLATRATE","FREE","PURE")` + `contaComeUscito(o) = !o.deeplink.isNullOrEmpty() && o.monetization in MON_STREAMING` (RENT/BUY/CINEMA NON contano). Usato sia nel check all'avvio (MainActivity) sia per scegliere «Guarda dopo» vs «Segna» in DoveVedereActivity: se NON c'è offerta in abbonamento/gratis → le piattaforme restano visibili (informative) ma il gesto è «⭐ Segna — aspetto che esca in streaming» (non «Guarda dopo»), con status `dv_solo_a_pay`.

### Fix 2 — «Rimuovi» dalla mia lista

Bottone «🗑 Rimuovi dalla lista» (`lista_rimuovi`) sotto le card nel passo LISTA (visibile solo con lista non vuota). GIÙ dalle card → focus sul bottone (di nuovo GIÙ o BACK → TIPO); OK → `rimuoviFocused()`: `Watchlist.remove` + refresh adapter + stato vuoto + toast `lista_rimosso` + focus sulla card adiacente. La card in focus è tracciata da un `OnGlobalFocusChangeListener` su `window.decorView.viewTreeObserver` che memorizza `listaFocusedPos` (Activity NON espone `viewTreeObserver` direttamente — primo build errore). Hint LISTA aggiornato: «GIÙ: rimuovi · BACK: indietro».

### Fix 3 — Filtro «giallo» contaminato dall'azione

**Diagnosi (probe GraphQL)**: JustWatch IT NON ha il genere «mystery»/«giallo» — codici `mys`/`mystery`/`mist`/`susp` → errore API «genre not found»; codici validi (3 lettere, shortName): `act cmy drm trl crm hrr rma fnt scf ani hst war fml msc doc wsn spt eur`; i nomi inglesi completi non funzionano. «giallo» era mappato solo su `crm` (crime), e crime include action (The Batman [act,crm,trl], Ballerina [act,crm,drm,trl], The Gentlemen [act,cmy,crm]…). Nessun campo esclusione generi lato server: `notGenres`/`excludedGenres`/`omittedGenres`/`genresNot` → HTTP 422. NB: la query GraphQL usa `objectTypes` (non `types`) — un probe con la chiave sbagliata dà 422 su ogni query.

**Fix**: (a) `GENRES` diventa `Map<String, List<String>>` (codici multipli per genere): «giallo» → `["crm","trl"]` (il giallo italiano ≈ crime+thriller), `baseFilter` fa `addAll`; (b) esclusione client-side in FilterActivity: `escludeAzione()` = «giallo» scelto E azione/avventura NON scelti → si scartano i titoli con shortName «act» nei generi (`!it.generi.contains("act")` applicato nel filter di pagina, sia in `loadResults` sia in `loadNextPage`). Se l'utente sceglie esplicitamente azione/avventura l'esclusione si disattiva.

### Verifica su TV (00:40–00:45)

Build EXIT=0 (un ciclo: `viewTreeObserver` risolta su `window.decorView.viewTreeObserver`), install Success.

1. LISTA (1 titolo): card «Dune - Parte due / 2024» in focus + bottone «🗑 Rimuovi dalla lista» visibile ✓ (tt_j1).
2. OK → trailer dalla lista → SU → «Dove vedere»: status «Disponibile solo a noleggio/acquisto — niente abbonamento (ancora)…» ✓ (tt_j2) + 6 piattaforme; il 7° bottone «⭐ Segna — aspetto che esca in streaming» è sotto la piega — focus confermato dopo 7×GIÙ ✓ (tt_j3).
3. OK su Segna → log `Segna: Dune - Parte due (aggiunto)`; prefs: `daUscire: true` (promozione remove+add da «Guarda dopo») ✓.
4. **Criterio abbonamento**: force-stop + riavvio → check all'avvio: `Watchlist: Dune - Parte due → ancora in attesa` ✓ (prima del fix avrebbe detto «USCITO!» perché aveva deeplink a pagamento) + `Pool caricato: 12 titoli` + nessun dialog ✓ (tt_j4).
5. **Rimuovi**: LISTA → GIÙ → focus su «🗑 Rimuovi dalla lista» ✓ (tt_j5) → OK → log `Rimuovi dalla lista: Dune - Parte due` + prefs `watchlist = []` ✓ (tt_j6).
6. **Filtro giallo**: Film → GENERI (6×GIÙ → giallo ✓) → ANNI (3×GIÙ → 2020-2025 ✓) → risultati: log `Filtri: tipo=film generi=giallo anni=2020-2025 → 65 nuovi titoli` ✓; card visibili: «A cena con il lupo» (2021), «The Nest - L'inganno» (2020), «Strange Darling» (2024), «The Voyeurs» (2021) — NESSUN titolo action (The Batman/Ballerina/John Wick assenti) ✓ (tt_j7).

### Fix 3-bis — «giallo» = SOLO crime (tag `trl` rimosso) [feedback utente 14/12]

Dopo la verifica l'utente ha segnalato dai risultati «giallo»: «davvero sono bei film ma non sono gialli, ma neanche thriller» — passava Norimberga (drm/hst/trl/war), Weapons (hrr), Marty Supreme (cmy/drm/trl/spt), The Teacher (drm/trl/war), As bestas (drm/trl). **Causa**: il tag `trl` di JustWatch IT è TROPPO LARGO — etichetta «thriller» anche drammi storici/guerra/sport; con «giallo» = crm+trl (Fix 3) entrava tutta quella roba. I due soli titoli giusti dei risultati (No Other Choice, Le città di pianura) avevano `crm`, non `trl`. Probe comparativo: solo-crime−act = 29 titoli tutti crime veri (Anatomia di una caduta, Assassinio a Venezia, Longlegs, Killers of the Flower Moon…); JustWatch IT non ha NESSUN codice mystery (14 provati: mys/mystery/mist/myst/giallo/mistero/criminal/detective/det/susp → «genre not found»). **Fix**: `GENRES["giallo"]` → `["crm"]` SOLO crime; `escludeAzione()` invariato; pulsante «thriller» (trl puro) invariato. **Verifica TV (01:08)**: prefs azzerati per test pulito → Film→giallo→2020-2025 → `60 nuovi titoli`, card = Longlegs, Una battaglia dopo l'altra, No Other Choice, Le città di pianura (tutte `crm` ✓), nessun Norimberga/Marty Supreme/Weapons/The Teacher (tt_k3).

**Nota stato device**: watchlist VUOTA; prefs di ricerca azzerati per il test pulito del fix giallo.

Nessun commit (attesa OK utente).

---

## A1 (14/12) — generi/anni da TMDB nei filtri [grill chiuso → spec]

**Decisione**: ibrido **A1** — TMDB SOLO nel passo generi/anni dei Filtri (Q1=A); trailer (YouTube) e «dove vedere» (offerte JustWatch) invariati. Nastro/pool e ricerca libera restano JustWatch.

**Grill chiuso (Q1–Q8)**: Q1=A (ambito: solo filtri) · Q2=C («giallo» = Mystery+Crime) · Q3=A (TMDB giù → fallback JustWatch + toast, mai blocchi) · Q4=A (titolo senza match mostrato comunque, «dove vedere: non trovato») · Q5=sì (chiave `.tmdb_key` gitignored → BuildConfig, come YouTube) · Q6=A (sport film → fallback JustWatch; principio generalizzato: ogni combo senza genere TMDB → fallback) · Q7=B (nessuna esclusione aggiuntiva: Mystery+Crime È la garanzia; niente `without_genres`, `escludeAzione()` fuori dal percorso TMDB) · Q8=C (watchlist senza match salvata + ri-abbinamento al riavvio).

**Fatti verificati (probe 14/12, nessuno ipotetico)**:
- Chiave TMDB attiva (piano Free Developer, chiave v3 in `.tmdb_key`, gitignore). Creata via **GUI input** sul Chrome dell'utente (CDP non funziona su Chrome 136+; metodo salvato in skill `computer-use`).
- Anni **FILM**: `primary_release_date.gte/lte` FILTRA (8539, 2021-2025); `release_date` NON filtra (era l'errore dello spike).
- Anni **SERIE**: `first_air_date.gte/lte` FILTRA (3333, 2020-2025).
- Generi **serie** TMDB: 16, con fusioni (Action & Adventure, Sci-Fi & Fantasy, War & Politics) e buchi (niente Horror/Romance/Thriller/Musica/Sport/Storia separati).
- «Giallo» = 80+9648: risultati puliti (Seven, Zodiac, Knives Out, *Anatomia di una caduta*).
- Abbinamento TMDB→JustWatch per titolo+anno: **12/12 exact** (spike), 9/12 con streaming.

**Artefatti**: spec `docs/spec-a1-tmdb.md` (bozza per review); `CONTEXT.md` + termine «Giallo» (regola definitiva post-chiarimento utente). Spike Python in cache (`spike_tmdb.py`, `spike_match.py`, probe generi/date).

Nessun codice A1 scritto (pre-authoring). Nessun commit (attesa OK utente).

---

## <b>A1 — implementata + verificata su TV [codice · build verde · test ok · nessun commit]</b>

**Implementazione** (spec `docs/spec-a1-tmdb.md`, approvata 14/12):
- **Nuovo seam `data/tmdb/TmdbClient.kt`**: discover film/serie per generi+anni paginato (`discoverMulti`/`discoverPage`), mappe generi IT→id TMDB (tabelle separate film/serie; «giallo»=`80,9648`), `supports()` (combo senza genere TMDB → fallback JustWatch, Q6=A), `pickBest()` puro (titolo+anno ±1), `dateParams` (film `primary_release_date`, serie `first_air_date`). Chiave v3 hex (`api_key=*** o v4 JWT (`Bearer`) auto.
- **`data/Models.kt`**: `TmdbHit(id, titolo, anno, generi, serie)` + `JwTitle.tmdbSeen` (chiave dedup `"tmdb:<id>"`).
- **`app/build.gradle.kts`**: chiave TMDB letta da `.tmdb_key` (gitignored, D10/D19) → `BuildConfig.TMDB_API_KEY`, speculare a YouTube.
- **`FilterActivity.kt`**: ramo TMDB nel passo generi/anni. `usaTmdb()` (generi coperti + chiave presente) dirama `loadResults`/`loadNextPage`; `tmdbFetchFresh` (discover + skip visti + abbinamento), `matchHit`/`matchAll` (searchTitles JustWatch filtrata per objectType, **parallelo `Semaphore(6)`** anti-429), `loadResultsTmdb`/`loadNextPageTmdb` (coroutine su IO), display comune `showResults`/`showError`, **fallback JustWatch + toast** `filter_fallback_tmdb` se TMDB giù (Q3=A), `markSeenFilter(JwTitle)` con `seenKey`, `onDestroy` cancella la scope. Percorso JustWatch **invariato** (`loadResultsJustWatch`/`loadNextPageJustWatch`; `escludeAzione()` solo lì, Q7=B).
- **`strings.xml`**: `filter_fallback_tmdb` (formulata senza apostrofi — aapt2 esige `\'` nelle stringhe).

**Verifica TV** (192.168.1.151 · build `BUILD_EXIT=0` · install ok · 09:33–09:43):
- Film→Giallo→2020-2025: `tmdb=true`, **20 nuovi**, `hasMore=true`, `visti=48` (dedup persistente ok). Card: The Batman (2022), Anatomia di una caduta (2023), Glass Onion (2022), Assassini… (2022) — **tutti crime/mystery, nessuna action pura**.
- Trailer da risultato TMDB: OK su The Batman → player WebView `YTpos:10.6/144.2 st:1` (**in riproduzione**; chiavi YouTube 429 → scraping).
- Scroll infinito TMDB: 16×DX → `Scroll TMDB: +20 → 40`.
- Multi-genere **AND/intersezione**: Giallo+Azione → `generi=giallo, azione … tmdb=true`, 20 nuovi; card ibride action+crime/mystery (Detective Conan 2023-2025, Murder M…). Conferma utente: «che li fonda con + filtri è il comportamento che mi aspetto».

**Aperti**: wording+posizionamento attribuzione TMDB (ToS — da stabilire); Q8=C (watchlist per titoli senza match JustWatch) rinviato — `Watchlist.load` scarta `id` vuoti; rate-limit TMDB sotto carico non osservato.

Nessun commit (attesa OK utente).

---

## <b>Round rifinitura 19/12 — 4 interventi [codice · build verde · verificato su TV · nessun commit]</b>

Feedback dal divano dell'utente (osservazioni 18/12, decisioni 19/12): ① a volte non prende il trailer; ② «finisce il video e poi cerca l'altro e parte schermo nero e non succede nulla e si ferma lì» (avanti manuale ⇒ riparte); ③ GIÙ durante la ricerca trailer porta ai filtri MA la ricerca continuava e il player partiva sopra; ④ ricordare il trailer scelto per ogni film (alternative GIÙ comprese) e riproporlo; ⑤ a fine scelta filtri chiedere «rivedere i già visti?» (No = salta tutti). Decisioni utente: ③ = **«annulla e non lanciare»**; ④ = **«ricordare il trailer scelto per ogni film e riproporre quello la prossima volta»**.

**A — Annulla e non lanciare** (guardie a generazione `navGen`/`playGen`):
- `MainActivity`: `navGen` incrementato da GIÙ (verso i filtri) e da `onStop` (HOME/cambio app); `playFrom` lo cattura prima della ricerca e lo ricontrolla prima del lancio (`gen != navGen || isFinishing` → abort senza markSeen, status torna in coda).
- `FilterActivity`: `playGen` incrementato da ogni `showStep` (qualsiasi cambio step annulla il lancio in volo); stessa guardia in `playFrom` e `playFromList`. Il player non «spunta» mai su una schermata lasciata.

**B — Fix schermo nero** (le 3 cause individuate nel codice):
- `FilterActivity.onActivityResult` ignorava i codici errore del player → **dead end** (confermato): ora gestisce `errCode != 0` con `onPlayerError()` (trailer ricordato → rimuovi + cerca di nuovo STESSO titolo; altrimenti salto con cap `MAX_SKIPS`). Stessa gestione su `REQ_PLAY_LISTA` (toast `trailer_non_riproducibile`).
- `PlayerActivity`: overlay di stato visibile nella pagina (`#st`): «Avvio trailer…» → nascosto a PLAYING; **retry a 8 s** (`loadVideoById(curId)`, «Riprovo l'avvio…»); watchdog 996 accorciato 25 s → **16 s** («Non riproduce: salto al successivo…»); 997 congelato 30 s («Video bloccato: salto…»); errore IFrame → «Video non riproducibile: salto…». Nuovo bridge JS `Android.onPlaying()`.
- `YouTubeClient`: `callTimeout(15 s)` globale (connect 8 s, read 12 s) — una chiamata impallata non blocca più il thread di ricerca per decine di secondi.

**C — Trailer ricordato** (nuovo `data/TrailerPrefs.kt`):
- Store persistente (SharedPreferences `tvosa`/`trailer_scelte`): chiave = titolo normalizzato (minuscolo, spazi compressi) + anno; valore = videoId (+ titolo/anno/jwId).
- Scritto da `PlayerActivity.onDestroy` **solo se `didPlay`** (il video è davvero arrivato in PLAYING via `onPlaying()`): il trailer scelto = `currentVideoId` (comprese le alternative GIÙ ciclategli nel player). Trailer mai ripartiti non salvati.
- Riproposto da tutti e tre i percorsi (`MainActivity.playFrom`, `FilterActivity.playFrom`, `playFromList` «mia lista») **prima** della ricerca YouTube: avvio immediato, log `(ricordato)`.
- Fallback trailer morto: se il ricordato dà errore IFrame → `TrailerPrefs.remove` + ricerca fresca dello stesso titolo (mai a rischio di perdita o loop).

**5 — «Rivedere i già visti?»**:
- `loadResults`: se il filtro ha titoli già visti (`seenFilter` non vuoto) → overlay `filter_rivedi` («Con questi filtri hai già visto N titoli. Vuoi rivederli?») con **Solo i nuovi** (focus default) / **Anche i già visti**; il caricamento parte solo dopo la scelta. `rivediVisti` si azzera a ogni selezione filtri.
- `rivediVisti=true` → percorsi TMDB **e** JustWatch (scroll infinito compreso) non saltano i visti.
- **Unificazione chiavi dedup**: `markSeenFilter` salva ora **entrambe** le chiavi dei titoli matchati da TMDB (`tmdb:<id>` **e** id nodo JustWatch) → i visti sono saltati su entrambi i percorsi anche se cambia percorso tra esecuzioni (fix dell'incoerenza introdotta da A1). `seenKey` rimossa.
- Stringhe nuove (senza apostrofi — aapt2): `filter_rivedi_q/no/si`, `trailer_non_riproducibile`.

**Verifica TV** (19/12 09:39–09:43 · `BUILD_EXIT=0` · install Success · launch ok · nessun crash):
- Filtri film/giallo/2020-2025 → `Filtri: visti=49 → chiedo rivedere?`; screenshot `tt_prompt.png`: overlay con conteggio 49, focus su «Solo i nuovi» (bordo ciano).
- «Solo i nuovi» → `19 nuovi (hasMore=true, visti=49, tmdb=true)`; screenshot `tt_results.png`: Anatomia di una caduta, Glass Onion, Longlegs — crime/mystery, i 49 visti saltati.
- **Trailer ricordato end-to-end**: OK su Anatomia di una caduta → riproduzione (`U1MadpCjuew`) → BACK → `Trailer ricordato per Anatomia di una caduta: U1MadpCjuew`; secondo OK 2 s dopo → `Trailer ... (ricordato)` + `Player avvia video` **immediato, zero scraping**.
- Cleanup: app riportata su MainActivity (focus verificato).

**Aperti (invariati)**: attribuzione TMDB (ToS); Q8=C (watchlist senza match JustWatch); «a volte non prende il trailer» resta legato alle chiavi YouTube (entrambe 429 → scraping: gradino più fragile) — migliorerà al rientro quota; i percorsi A (navigazione durante la ricerca) e B (watchdog/trailer morto) sono verificati a codice, il test su TV richiede condizioni specifiche.

Nessun commit (il repo non è ancora `git init`: l'utente crea il repo GitHub a progetto finito; prima del primo commit aggiungere `tt_*.png` al `.gitignore`).

---

## <b>Pubblicazione su GitHub — 19/12/2026 [repo pubblico · gate sicurezza · push ok]</b>

L'utente ha creato il repo: **https://github.com/akalus69/tvosaTrailer-androidTV** (pubblico, branch `main`). Vincoli dell'utente (verbatim): «a) non copiare le mie chiavi; b) non copiare neanche l'APK da dove si estrarrebbero le mie chiavi» — rispettati alla lettera.

**Gate pre-push** (tutti passati; verificati con `git ls-files` + `git grep --cached` sullo staged, non sul working tree):
- contenuti staged: **nessuna chiave YouTube** (pattern `AIza`+35 char), **nessuna chiave TMDB** (32 hex)
- file staged: nessun `.youtube_key`/`.youtube_key2`/`.tmdb_key`, nessun `local.properties`, nessun `.apk`/`.aab`/`.keystore`, nessuno screenshot `tt_*.png` (gitignored)
- **36 file** pubblicati: codice (`app/src/main/**`), res (incl. icona `ic_launcher_tvosa.png`), gradle, docs (STATE/spec/spec-a1), CONTEXT.md, README.md, video demo
- le chiavi restano solo nei file gitignored della root; `app/build.gradle.kts` le inietta in `BuildConfig` a build time (file mancante → fallback graceful, nessun crash). L'APK debug contiene le chiavi in BuildConfig → **mai nel repo** (decompilabile).

**README.md** (nuovo, in italiano): guida configurazione chiavi **free** — TMDB (account → Settings → API → Developer free → API key v3 32 char → file `.tmdb_key`) e YouTube Data API v3 (Google Cloud Console → progetto free → abilita API → Credentials → 2 chiavi → `.youtube_key`/`.youtube_key2`, rotazione automatica su quota); build/installazione adb; struttura del progetto; attribuzione TMDB (ToS).

**Video demo**: `docs/media/tvosatrailer-movie-night.mp4` (42.743.174 byte — sotto il limite 100 MB di GitHub, niente LFS), copiato da `Downloads/TvosaTrailer — A movie night.mp4`; linkato dal README (blob page GitHub → player inline; raw URL verificato via `gh api`).

**Identità commit**: noreply GitHub `akalus69@users.noreply.github.com` (config LOCALE al repo) — l'email di lavoro globale NON è sul branch. Nota trasparenza: il primissimo push conteneva un commit con l'email di lavoro (le `git config` erano state messe prima di `git init` → «fatal: not in a git directory», identity globale ereditata); corretto con `commit --amend --reset-author` + `push --force-with-lease`. Il commit vecchio (7936982) resta tecnicamente raggiungibile via API solo col SHA (non linkato dal repo): per purgarlo del tutto → delete+recreate repo (decisione utente).

**Commit pubblicati**: `4575e1a` «feat: TvosaTrailer v0.1.0 — app Android TV per trailer e «dove vedere»» (+ questo commit docs). Verifica remoto via `gh api`: `trees/main` = 54 path, zero segreti; default branch `main`; repo pubblico.