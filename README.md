# 📺 TvosaTrailer — trailer e «dove vedere» su Android TV

App **Android TV nativa in Kotlin** (leanback classico, D-pad) che porta sul divano
due cose: un **nastro di trailer** da guardare senza alzarti, e **dove vedere** i
film — offerte JustWatch con deep-link diretti alle app TV.

> 🎥 **Guardala in azione**: [TvosaTrailer — A movie night](docs/media/tvosatrailer-movie-night.mp4)
> (demo su TV reale, ~40 MB — clic per aprire il player GitHub)

**Stato**: v0.1.0 — in uso quotidiano sul divano (TV TCL, Android 14).
Log del progetto: [`docs/STATE.md`](docs/STATE.md) (fonte di verità, append-only).

## Funzioni

- 🎬 **Nastro trailer** — pool di titoli JustWatch, trailer YouTube in autoplay,
  avanzamento automatico a fine video, dedup persistente (i visti non riappaiono)
- 🎛️ **Flow filtri** — tipo (film/serie) → generi (multi-selezione) → anni (multi)
  → risultati con scroll infinito. Generi e anni pescati da **TMDB** (tante più
  combinazioni rispetto a JustWatch), con fallback automatico se TMDB non risponde
- 🔍 **Ricerca trailer a cascata** — API YouTube (2 chiavi in rotazione) → scraping
  della ricerca YouTube come fallback; preferenza per il trailer in italiano
- 📺 **Player a D-pad** — OK pausa/riprendi · **GIÙ** = cerca un altro link per lo
  stesso film · **DX/SX** = successivo/precedente · **SU** = dove vedere
- 🧠 **Trailer ricordato** — per ogni titolo viene salvato il trailer scelto
  (alternative GIÙ comprese) e alla prossima riproduzione riparte **subito**,
  senza nuova ricerca
- 📍 **Dove vedere** — offerte JustWatch IT, un bottone per piattaforma (deep-link
  `intent://` verso l'app TV), piattaforme in abbonamento/gratis in testa
- ⭐ **Watchlist** — «Segna» / «Guarda dopo» i titoli (anche senza trailer): al
  lancio l'app avvisa se sono usciti in streaming
- 🔁 **«Rivedere i già visti?»** — a fine filtri chiede se rivedere i titoli già
  visti con quella combinazione di filtri, oppure saltarli tutti

## Requisiti

- **Android TV / Google TV** con Android 11+ (minSdk 30) — testata su TCL Android 14
- **JDK 17** + **Gradle 8.7+** (oppure Android Studio)
- **adb** per installare sulla TV (debug ADB via rete)

## 🔑 Configurazione delle chiavi (tutte FREE — 5 minuti)

L'app usa due servizi esterni. Tutte le chiavi sono **gratuite** e si colocano in
**file nella root del progetto**, già elencati in `.gitignore`:
**non vengono mai committate né pushate**.

### 1) TMDB — generi e anni nei filtri (free)

TMDB alimenta il flow filtri: combinazioni genere/anno che JustWatch non copre
(e la ricerca «giallo» = Mystery + Crime).

1. Crea un account gratuito su [themoviedb.org](https://www.themoviedb.org/)
2. Vai su **Settings → API** e richiedi l'API key (piano **Developer**, gratuito:
   basta accettare i termini)
3. Copia la **API Key (v3 — 32 caratteri)**
4. Nella root del progetto crea il file `.tmdb_key` con dentro solo la chiave:

```text
.tmdb_key   →   la-tu…e-32
```

> Senza `.tmdb_key` i filtri funzionano lo stesso: l'app ripiega su JustWatch
> (meno titoli per alcuni generi, es. sport/musica).

### 2) YouTube Data API v3 — ricerca trailer (free, opzionale ma consigliata)

1. Vai su [Google Cloud Console](https://console.cloud.google.com/) e crea un
   progetto (gratuito)
2. **APIs & Services → Library** → abilita **YouTube Data API v3**
3. **APIs & Services → Credentials → Create credentials → API key**
4. Crea due file nella root del progetto, uno per chiave (l'app le ruota
   automaticamente quando una esaurisce la quota giornaliera):

```text
.youtube_key    →   AIza...
.youtube_key2   →   AIza...
```

> Il free tier (10.000 unità/giorno per chiave) è più che sufficiente per uso
> personale. Senza chiavi l'app ripiega sullo **scraping** della ricerca YouTube:
> funziona, ma è il gradino meno affidabile.

### Dove finiscono le chiavi

`app/build.gradle.kts` le legge **a build time** dai file qui sopra e le inietta in
`BuildConfig` (`TMDB_API_KEY`, `YOUTUBE_API_KEY`, `YOUTUBE_API_KEY2`). File
mancante → degrada graceful (fallback), nessun crash.
**Le chiavi non sono mai nel codice sorgente né nel repo** (e nemmeno negli APK
pubblici: non distribuirne di build con le tue chiavi dentro).

## 🔨 Build e installazione

```bash
# dalla root del progetto
gradle assembleDebug                    # oppure: apri in Android Studio

# installa sulla TV (debug ADB via rete)
adb connect <IP-DELLA-TV>:5555
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.tvosatrailer/.MainActivity
```

Attivare il debug ADB sulla TV: *Impostazioni → Info sul dispositivo → tap 7 volte
su «Build» → Opzioni sviluppatore → Debug ADB / Debug ADB di rete*.

## 📂 Struttura del progetto

```text
app/src/main/java/com/tvosatrailer/
  MainActivity.kt            nastro trailer (pool, autoplay, D-pad, GIÙ → filtri)
  FilterActivity.kt          flow filtri: tipo → generi → anni → risultati
  PlayerActivity.kt          player WebView + YouTube IFrame API (stato, retry, watchdog)
  DoveVedereActivity.kt      offerte JustWatch + deep-link + watchlist
  TitleAdapter.kt            card del nastro / dei risultati
  data/
    Models.kt                modelli (JwTitle, TmdbHit, Trailer, …)
    justwatch/JustWatchClient.kt    GraphQL JustWatch (titoli, well, offerte)
    tmdb/TmdbClient.kt              discover TMDB (generi, anni, multi-genere AND)
    youtube/YouTubeClient.kt        ricerca trailer (API a cascata + scraping)
    TrailerPrefs.kt                 memoria del trailer scelto per titolo
    Watchlist.kt                    «Segna» / «Guarda dopo»
docs/
  STATE.md                   log del progetto (fonte di verità, append-only)
  spec.md                    spec MVP (decisioni D1–D19)
  spec-a1-tmdb.md            spec filtri TMDB (decisioni Q1–Q8)
CONTEXT.md                   glossario del dominio
docs/media/                  video demo
```

## 🎬 Video

**TvosaTrailer — A movie night** — demo completa su TV reale:

[`docs/media/tvosatrailer-movie-night.mp4`](docs/media/tvosatrailer-movie-night.mp4)

Clic → apre il player GitHub; tasto destro → «Salva file con nome» per scaricare.

---

*Dati: [TMDB](https://www.themoviedb.org/) e [JustWatch](https://www.justwatch.com/).*

*This product uses the TMDB API but is not endorsed or certified by TMDB.*