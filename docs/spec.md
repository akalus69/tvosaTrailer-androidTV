# SPEC — TvosaTrailer v0.1 (MVP)

> Stato: BOZZA per review utente · Fonte di verità operative: `docs/STATE.md` · Glossario: `CONTEXT.md`
> Flusso: grill (chiuso, D1–D19) → **spec** (questo documento) → implementazione con test → verifica su TV.
> REGOLA: mai commit/push senza ordine esplicito dell'utente (modifiche+test → OK → commit → OK → push).

---

## 1. Obiettivo (problema e soluzione)

**Problema.** TVOSA (PC) già unisce due funzionalità che funzionano: il nastro di trailer
(JustWatch → trailer YouTube, autoplay, auto-avanzo) e il "dove vedere" per titolo con
disponibilità JustWatch IT. Sulla TV (TCL Smart TV Pro, Android 14) non esiste invece un
modo standalone per: decidere cosa guardare a trailer e aprire un titolo nell'app della
piattaforma con un solo click.

**Soluzione.** App Android TV **standalone** in Kotlin nativo che porta sulla TV le due
funzionalità di TVOSA:
1. **Nastro trailer continuo**: pool di film/serie da JustWatch (filtri identici a TVOSA) →
   trailer YouTube in autoplay → a fine trailer avanzamento automatico al successivo.
2. **Dove vedere**: per ogni titolo, le piattaforme JustWatch IT, **un bottone per
   piattaforma**; se il titolo è su una piattaforma in abbonamento "mia", **un click apre
   il titolo dentro l'app** sulla TV (deep link).
In più: schermata di **ricerca libera**, e **controllo da PC via MCP** (come il
ControlServer di TVOSA, porta dedicata 19832).

---

## 2. Scope MVP

### Dentro
- Nastro trailer (pool + autoplay + auto-avanzo + dedup di sessione).
- Schermata "dove vedere" con un bottone per piattaforma, piattaforme-mia in testa,
  multi-chooser quando il titolo è su più piattaforme-mia (D12).
- Deep link verso le app installate sulla TV: Netflix, Disney+, Prime Video (anche canali
  Apple TV+/HBO Max/TV Detective via Prime — D6), Paramount+.
- Ricerca libera (JustWatch) + dettaglio titolo (dove vedere + trailer).
- Filtri identici a TVOSA: tipo pool (pozzo/miscela, sala, capolavori, recenti), generi,
  range anni.
- Player trailer interno: WebView + YouTube IFrame API (autoplay, auto-avanzo); fallback
  intent `vnd.youtube:<videoId>` (perde l'auto-avanzo).
- ControlServer MCP in LAN sulla porta **19832** + registrazione dei tool MCP per Hermes
  (comandi da PC).
- UI solo italiano (D: multilingua fuori scope), navigabile col telecomando D-pad.
- Installazione via adb sulla TV (192.168.1.151:5555, Android 14/SDK 34).

### Fuori scope
- Registrazione/EPG (restano a TVOSA).
- Multilingua (solo UI italiano).
- HBO Max/Timvision come app diretta: JustWatch **non** dà deep link → fallback web/app.
- Apple TV+ e HBO Max come app separate: non installate sulla TV; sono canali Prime (D6).
- iOS/mobile: solo Android TV (leanback).
- Account/login Utente, sincronizzazione cloud, storico persistente oltre la sessione.
- Backend sul PC: l'app NON dipende da TVOSA né da nessun server locale (D1).

---

## 3. Requisiti funzionali

- **R1 — Nastro**: all'avvio (e su "next") mostra una riga di poster; il primo titolo parte
  in trailer autoplay; a fine trailer (>95% riprodotto o evento ENDED) avanzamento
  automatico al titolo successivo del pool; i titoli già proposti in sessione non si
  ripetono (dedup, come TVOSA).
- **R2 — Pool/filtri**: stessi filtri di TVOSA — tipo pool (pozzo/miscela, sala, capolavori,
  recenti), generi, range anni; interrogazione JustWatch GraphQL diretta (senza chiave).
- **R3 — Trailer per titolo**: ricerca trailer YouTube (ibrida D7: YouTube Data API v3 +
  scraping ricerca YouTube come fallback); durata trailer preferibilmente ≤ ~5 min;
  coerenza lessicale col titolo (regola imparata su TVOSA: scarta risultati col titolo
  non pertinente).
- **R4 — Dove vedere**: disponibilità JustWatch IT per titolo; **un bottone per
  piattaforma**; piattaforme-mia (Netflix, Disney+, Prime Video, Paramount+) in testa;
  badge "in abbonamento" (MonetizationType FLATRATE) distinto da noleggio/acquisto.
- **R5 — Deep link**: click su bottone piattaforma-mia → apre il titolo nell'app:
  Netflix (`nflx://` / app link `https://www.netflix.com/...` senza `www`; su TV serve
  `S.source="30"` **Stringa**); Disney+ (`disneyplus://<uuid>`, `browse/entity-<uuid>`,
  `/play/<uuid>`); Prime Video (GTI/`intent://` da `deeplinkURL` JustWatch — vale anche
  per i canali Apple TV+, HBO Max, TV Detective — D6); Paramount+ (`com.cbs.ca`,
  `deeplinkURL`). Ogni lancio con `try/catch ActivityNotFoundException` + fallback
  (apertura app generica / web). Selettore profilo: il deep link riprende da solo dopo
  5–10 s (atteso, gestito come latenza normale).
- **R6 — Multi-chooser (D12)**: se il titolo è su più piattaforme-mia, il bottone mostra
  un chooser (scelta piattaforma) invece di aprire direttamente.
- **R7 — Ricerca libera**: ricerca JustWatch per testo → risultati → dettaglio titolo con
  dove vedere + trailer giocabile.
- **R8 — Player**: WebView + YouTube IFrame API con Referer; autoplay; evento fine →
  callback "next" del nastro. Fallback: intent `vnd.youtube:<videoId>` (perde auto-avanzo).
- **R9 — MCP ControlServer (D8)**: server HTTP in LAN porta **19832** con comandi
  (es. `status`, `play_trailer <query>`, `next`, `open_platform <titolo> <piattaforma>`,
  `pool <filtri>`); tool MCP registered per Hermes → comando da PC come TVOSA.
- **R10 — UI TV**: launcher leanback (`LEANBACK_LAUNCHER`), focus visibile, navigazione
  D-pad, testi grandi; solo italiano.
- **R11 — Standalone (D1)**: nessuna dipendenza dal PC: JustWatch GraphQL e YouTube
  (API o scraping) chiamati direttamente dall'app.

---

## 4. Vincoli tecnici

- **Stack**: Kotlin nativo, **leanback classico View-based** (D-pad nativo;
  Compose eventualmente in fase 2), **minSdk 30** (target
  SDK 34 = Android 14 della TV).
- **Dispositivo**: TCL Smart TV Pro G08_4K_GB, Android 14; adb di rete
  `192.168.1.151:5555` (paired). Pacchetti TV censiti: `com.netflix.ninja`,
  `com.disney.disneyplus`, `com.amazon.amazonvideo.livingroom`, `com.cbs.ca`,
  `com.google.android.youtube.tv`.
- **JustWatch**: API GraphQL **non ufficiale** → cache locale, retry su 422/5xx, nessun
  SLA; `deeplinkURL(platform: ANDROID_TV)` fornisce URI `intent://` completi
  (es. `intent://www.netflix.com/watch/<id>#Intent;launchFlags=0x00800000;scheme=https;package=com.netflix.ninja;S.source=30;end`).
- **Android 12+**: intent espliciti / package espliciti / scheme custom con try/catch;
  Netflix e Disney+ hanno FLAG_SECURE (niente screenshot — irrilevante per noi).
- **YouTube Data API v3**: quota gratuita 10.000 unità/giorno; `search.list` = 100 unità
  → ~100 ricerche/giorno (cache trailer risolti per titolo+anno). **TRASPORTE CHIAVE
  OBBLIGATORIO**: le chiamate DEVONO passare la chiave nell'header `x-goog-api-key`,
  MAI nel parametro query `?key=` — Google lo depreca con 400 «API key not valid»
  (domain global) per qualsiasi chiave (verificato 13/12/2026; in Kotlin: OkHttp
  interceptor). Chiavi valide e testate (videos.list + search.list → 200 OK):
  A = produzione (progetto `tvosatrailer`), B = scorta (`tvosatrailer-517617`).
  Fallback scraping senza chiave (pattern sidecar TVOSA) resta la rete di sicurezza.
- **Chiave API nella APK** (D10): il repo GitHub sarà pubblico → chiave ESCLUSA dal
  versioning (`.gitignore` + file `.youtube_key` locale; iniezione a build/tempo runtime
  da file locale, mai hardcoded nel sorgente committato).
- **Toolchain build**: JDK 17 + Android SDK cmdline-tools + Gradle da installare
  (~1,5 GB) — in attesa OK utente.
- **Regole processo utente**: STATE.md = fonte di verità (log append-only); commit
  descrittivi in italiano; MAI commit/push senza ordine esplicito.

---

## 5. Decisioni (dal grill, riepilogo — dettaglio in STATE.md)

| ID | Decisione |
|----|-----------|
| D1 | Standalone: JustWatch GraphQL + YouTube direttamente dall'app, nessun backend PC |
| D2 | Kotlin nativo (leanback classico View-based, non Compose — rifinitura 13/12: più robusto per D-pad/TV e build), non Flutter/RN: deep link = intent puri |
| D3 | Pool e filtri identici a TVOSA (pozzo/miscela, sala, capolavori, recenti; generi; anni; dedup) |
| D4 | Player: WebView + YouTube IFrame API (autoplay + auto-avanzo); fallback intent `vnd.youtube:` |
| D5 | UI "dove vedere" = un bottone per piattaforma; piattaforme-mia in testa |
| D6 | Canali Prime (Apple TV+, HBO Max, TV Detective) → sempre via deep link GTI di Prime Video |
| D7 | Ricerca trailer ibrida: YouTube Data API v3 + scraping come fallback |
| D8 | ControlServer MCP LAN porta 19832 + tool MCP Hermes |
| D9 | Schermata di ricerca libera oltre al nastro |
| D10 | Repo locale subito; GitHub pubblico più tardi con chiave esclusa |
| D11 | Nome `TvosaTrailer`, cartella `C:\Mio\TvosaTrailer` |
| D12 | Multi-chooser se titolo su più piattaforme-mia |
| D13–D15 | Dispositivo verificato via adb (TCL G08_4K_GB, Android 14/SDK 34, adb :5555) |
| D16–D17 | Progetto GCP dedicato TvosaTrailer (quota fresca isolata); chiave limitata a YouTube Data API v3 |
| D18–D19 | Esperimento chiavi A/B (progetto utente vs gemello); chiavi in `.youtube_key`/`.youtube_key2`, gitignore |
| — | minSdk 30 |

---

## 6. User stories

1. Come utente sulla TV, voglio accendere e trovare subito un nastro di trailer, così decido cosa guardare senza cercare nulla.
2. Come utente, voglio che il trailer parta in autoplay, così non devo premere play.
3. Come utente, voglio che a fine trailer parta automaticamente il titolo successivo, così il nastro scorre da solo.
4. Come utente, voglio che un titolo già proposto in sessione non si ripeta, così vedo sempre cose nuove.
5. Come utente, voglio filtrare il pool per genere e range anni (come su TVOSA), così trovo titoli che mi interessano.
6. Come utente, voglio scegliere il tipo di pool (pozzo/miscela, sala, capolavori, recenti), così ricreo le serate di TVOSA.
7. Come utente, voglio premere un tasto e vedere "dove vedere" il titolo in corso, così capisco su quale piattaforma guardarlo.
8. Come utente, voglio un bottone per piattaforma con Netflix/Disney+/Prime/Paramount+ in testa, così trovo subito le mie.
9. Come utente, voglio che il badge distingua "in abbonamento" da noleggio/acquisto, così non pago due volte.
10. Come utente, voglio che un click sul bottone di una piattaforma-mia apra il titolo DENTRO l'app, così non cerco nulla col telecomando.
11. Come utente, voglio che se il titolo è su più piattaforme-mia mi venga chiesto quale, così scelgo io (D12).
12. Come utente, voglio che i canali Prime (Apple TV+, HBO Max, TV Detective) si aprano su Prime Video, così non mi perdo nulla (D6).
13. Come utente, voglio cercare un titolo digitando il nome, così trovo dove vederlo e il trailer anche fuori dal nastro.
14. Come utente, voglio guardare il trailer dalla ricerca, così valuto se vedere il titolo.
15. Come utente, voglio controllare l'app dal PC (Hermes/MCP), così posso mandare "play trailer X" dal PC (D8).
16. Come utente, voglio che l'app funzioni col PC spento, così è un'app TV vera (D1).
17. Come utente, voglio un'interfaccia solo italiano e leggibile da divano, così uso l'app senza sforzo.
18. Come utente, voglio navigare tutto col telecomando (D-pad, focus chiaro), così non mi perdo.
19. Come utente, voglio che se un deep link fallisce l'app non muoia ma ripieghi (app generica/web), così resta usabile.
20. Come maintainer, voglio la chiave API fuori dal repo git, così posso pubblicarlo (D10).

---

## 7. Decisioni di test (seams proposti — da confermare con utente)

Un solo seam principale per modulo, test del comportamento esterno (niente test di
dettagli interni):

1. **JustWatch client** (pool, ricerca, disponibilità, deeplinkURL): testato contro
   risposte GraphQL fake (fixture) + un test di integration con la API vera (opportunely,
   perché non ufficiale: 422/5xx → retry atteso).
2. **Trailer search** (YouTube API + scraping fallback): testato con risposte fake; il
   selettore fallback (API → scraping) testato forzando l'errore API.
3. **Deep link builder**: test puri di costruzione URI per piattaforma (Netflix
   `S.source="30"` Stringa, Disney uuid, Prime GTI, Paramount) + mapping
   piattaforma→package; `ActivityNotFoundException` → fallback.
4. **Player state machine**: eventi IFrame (READY → PLAYING → ENDED) → callback next;
   testata senza WebView reale (astrazione eventi).
5. **MCP ControlServer**: test dei handler comandi (status/play/next/open_platform) su
   HTTP finto.
6. **E2E su TV** (manuale, via adb): criteri di accettazione §8 A1–A10.

Prior art: sidecar TVOSA (`tools/tvosa_trailer.py`, `tvosa_find.py`) — logica pool/trailer
già validata; i test replicano quel comportamento a livello unità.

---

## 8. Criteri di accettazione (MVP, verificabili su TV reale)

- **A1**: APK installata via adb → TvosaTrailer appare nel launcher TV e si apre.
- **A2**: Nastro: ≥10 titoli in coda; trailer autoplay; a fine trailer parte il successivo
  (misurato: transizione ≤ 10 s dall'evento ENDED).
- **A3**: "Il gladiatore" → dove vedere con bottoni piattaforme IT; bottone piattaforma-mia
  in abbonamento → il titolo si apre nell'app respectiva entro ~15 s (selettore profilo
  incluso).
- **A4**: Ricerca "gladiatore" → dettaglio con dove vedere + trailer giocabile in WebView.
- **A5**: Filtro genere+anni cambia il pool in modo coerente (confronto con TVOSA stesso filtro).
- **A6**: Da PC (Hermes): comando `play_trailer "Sicario"` → la TV riproduce il trailer;
  `status` → titolo corrente.
- **A7**: Con PC spento: nastro + dove vedere + deep link funzionano (standalone).
- **A8**: Dedup: nessun titolo ripetuto nel nastro della stessa sessione.
- **A9**: Tutta la UI in italiano; navigazione D-pad completa (focus visibile ovunque).
- **A10**: Verifica segreto: `git status`/repo pubblico senza `.youtube_key*`; chiavi solo
  in file locali gitignored.

---

## 9. Task di implementazione (ordine proposto)

| # | Task | Dipendenze | Stato |
|---|------|-----------|-------|
| T1 | Toolchain: JDK 17 + Android SDK cmdline-tools + Gradle (~1,5 GB) — portable in `C:\Android` | OK utente | 🔄 download in background (13/12) |
| T2 | Skeleton progetto (leanback classico, minSdk 30, manifest LEANBACK_LAUNCHER, build con chiave da file gitignored) | T1 | ✅ file scritti 13/12 |
| T3 | Client JustWatch GraphQL (pool, ricerca, disponibilità, deeplinkURL) + cache/retry | T2 | — |
| T4 | Trailer search: client YouTube Data API v3 (header `x-goog-api-key`, MAI `?key=<valore> + fallback scraping (pattern TVOSA) | T2 | ✓ chiave A validata 13/12 |
| T5 | Player WebView + IFrame API + state machine auto-avanzo | T2 | — |
| T6 | Deep link manager (Netflix/Disney/Prime/Paramount + fallback + multi-chooser D12) | T3 | — |
| T7 | UI: nastro home, dettaglio/dove vedere, ricerca, filtri | T3, T5, T6 | — |
| T8 | MCP ControlServer :19832 + registrazione tool Hermes | T2 | — |
| T9 | Test unità (seams §7) + E2E accettazione A1–A10 su TV via adb | T2–T8 | — |
| T10 | Repo git locale + `.gitignore` (chiavi) + push GitHub pubblico | T9, OK utente | — |

---

## 10. Note aggiuntive / rischi

- **Rischio chiave YouTube: RISOLTO (13/12/2026)** — non era un blocco Google: il
  parametro `?key=` è deprecato (400 «API key not valid» per ogni chiave); con header
  `x-goog-api-key` le chiavi A/B rispondono 200 OK (videos.list e search.list verificati
  con "Il gladiatore trailer" → 3 risultati reali). Dettaglio in STATE.md. Rete di
  sicurezza: fallback scraping (T4).
- **JustWatch non ufficiale**: può cambiare o rate-limare; isolare in T3 (un solo modulo).
- **Quota YouTube**: ~100 ricerche/giorno col nastro attivo → cache trailer risolti
  (memo locale per titolo+anno) per non bruciare quota.
- **Netflix `source="30"`**: deve essere **Stringa** (nn Int) — bug noto documentato.
- **App link Netflix senza `www`** → `ActivityNotFoundException`: usare sempre
  `https://www.netflix.com/...` o scheme `nflx://`.
- **Processo**: ogni modifica seguita da test; commit/push solo su ordine esplicito.