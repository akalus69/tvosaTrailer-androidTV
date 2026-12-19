# Spec A1 — Generi/anni da TMDB nei filtri (ibrido TMDB + JustWatch)

**Stato**: bozza per review · 14/12/2026 · pre-authoring (nessun codice scritto)
**Contesto**: estende la spec MVP (`docs/spec.md`, decisioni D1–D19). Decisioni di questo giro: **Q1–Q8** (grill 14/12).
**Glossario**: i termini sono quelli di `CONTEXT.md` (TvosaTrailer, Nastro, Pool, Pozo, Motore, Dove-vedere, Piattaforma-mia, Deep-link, Visti, **Giallo**…).

---

## Problem Statement

Dal divano, quando filtro i titoli per genere e anni, il catalogo da cui pesca l'app è quello di JustWatch IT — che per alcuni generi è molto povero e per altri fuorviante. In 9 anni di «azione»uscivano solo ~24 titoli; e sotto «giallo» comparivano action (The Batman, Ballerina…) perché JustWatch IT non ha il genere «mystery» e usa «crime»/«thriller», troppo larghi. Risultato: poche scelte e titoli che non corrispondono a quello che chiedo.

## Solution

Il passo **generi/anni** dei Filtri pesca i titoli da **TMDB** (catalogo molto più ricco, generi puliti: «giallo» = Mistery+Crime veri), mentre **trailer** (YouTube) e **«dove vedere»** (offerte JustWatch) restano dove sono. Ogni titolo TMDB viene abbinato a un nodo JustWatch per titolo+anno: se c'è match, «dove vedere» e la watchlist «uscito» funzionano come oggi; se non c'è, il titolo si vede comunque e si può comunque guardare il trailer, con «dove vedere: non trovato». Se TMDB non risponde, l'app ricade automaticamente sul filtro JustWatch di oggi (con un avviso) — non si blocca mai.

## User Stories

1. Come spettatore, voglio che il filtro generi/anni usi un catalogo ricco (TMDB), così da vedere molte più scelte invece di una ventina di titoli.
2. Come spettatore, voglio che «giallo» mostri solo titoli che SONO mystery o crime, così da non trovare action spacciata per giallo.
3. Come spettatore, voglio che un titolo action che è anche crime/mystery possa comparire sotto «giallo», così da non perdere ibridi giusti (es. *Heat*).
4. Come spettatore, voglio che la selezione multipla di generi funzioni come oggi, così da combinare i filtri a piacimento.
5. Come spettatore, voglio la ricerca per anni a bucket (2027-2029 · 2026 · 2020-2025 · quinquennali…), così da restringere il periodo.
6. Come spettatore, voglio lo scroll infinito dei risultati, così da esplorare tutto il catalogo senza pause.
7. Come spettatore, voglio che il progresso sia salvato per ricerca (tipo+generi+anni), così da non rivedere gli stessi trailer.
8. Come spettatore, voglio che un titolo senza match JustWatch mostri comunque il trailer, così da poterlo guardare anche senza «dove vedere».
9. Come spettatore, voglio che «dove vedere» dica chiaramente «non trovato» quando non c'è match, così da non pensare che l'app abbia un bug.
10. Come spettatore, voglio che l'app ricada da sola sul filtro JustWatch se TMDB non risponde, così da non restare mai bloccato.
11. Come spettatore, voglio un avviso discreto quando scatta il fallback, così da sapere perché i risultati sono «quelli di prima».
12. Come spettatore, voglio che «sport» (film) continui a funzionare via JustWatch, così da non avere un genere morto.
13. Come spettatore, voglio che anche le serie usino i generi giusti (con fallback dove TMDB non ha il genere), così da filtrare anche le serie.
14. Come spettatore, voglio che i titoli della mia lista senza match vengano salvati e ri-abbinati al riavvio, così che diventino verificabili per «uscito» quando JustWatch li trova.
15. Come spettatore, voglio che i titoli della watchlist non vengano mai marcati «uscito» finché non sono abbinati, così da non being ingannato.
16. Come utente del repo, voglio che la chiave TMDB stia fuori dal repo (file locale gitignored), così da poter rendere pubblico il repo.
17. Come utente del repo, voglio che l'app mostri l'attribuzione TMDB, così da rispettare i Termini di Servizio del piano free.
18. Come spettatore, voglio che il nastro (pool) e la ricerca libera restino su JustWatch, così da non cambiare il comportamento che già mi piace.
19. Come spettatore, voglio che trailer e «dove vedere» continuino a funzionare identici, così da non dover ri-imparare l'app.

## Implementation Decisions

- **Ambito (Q1=A)**: TMDB entra SOLO nel passo generi/anni dei Filtri. Nastro (pool), pozzi e ricerca libera restano JustWatch.
- **Nuovo modulo client TMDB** (specchio del client JustWatch): discover per tipo+generi+anni con paginazione; i risultati escono già nel modello `JwTitle` esistente, quindi UI, player, «dove vedere» e watchlist a valle **non cambiano**.
- **Mappa generi** (IT → id TMDB), tabelle separate film/serie. Multi-genere = **AND/intersezione** (semantica `with_genres` di TMDB verificata: probe `80,9648`→5621 < singolo genere + test TV 14/12; l'utente ha confermato «che li fonda con + filtri è il comportamento che mi aspetto»):

  | Genere (IT) | Film | Serie |
  |---|---|---|
  | azione | 28 | 10759 |
  | avventura | 12 | 10759 |
  | commedia | 35 | 35 |
  | dramma | 18 | 18 |
  | thriller | 53 | — (fallback) |
  | **giallo** | **80, 9648** | **80, 9648** |
  | orrore | 27 | — (fallback) |
  | romantico | 10749 | — (fallback) |
  | fantasy | 14 | 10765 |
  | fantascienza | 878 | 10765 |
  | animazione | 16 | 16 |
  | storia | 36 | — (fallback) |
  | guerra | 10752 | 10768 |
  | famiglia | 10751 | 10751 |
  | musica | 10402 | — (fallback) |
  | documentario | 99 | 99 |
  | western | 37 | 37 |
  | sport | — (fallback) | — (fallback) |

  «—» = TMDB non ha quel genere per quel tipo → **fallback JustWatch per quella combo** (principio Q6=A generalizzato).
- **«Giallo» (Q2=C + Q7=B)**: `with_genres=80,9648` (Mistery+Crime). **Nessuna esclusione aggiuntiva**: il filtro Mystery+Crime È la garanzia; l'azione «sopra» è ammessa, l'azione pura non esce (non è Mystery/Crime). Niente `without_genres`; `escludeAzione()` NON si applica al percorso TMDB (resta solo sul fallback JustWatch).
- **Parametro data (verificato)**: film `primary_release_date.gte/lte`; serie `first_air_date.gte/lte`. (`release_date` NON filtra — era l'errore dello spike.)
- **Query discover**: `language=it-IT`, `sort_by=popularity.desc`, `include_adult=false`, paginata (`page`). `watch_region` non usato (le offerte vengono da JustWatch).
- **Abbinamento TMDB→JustWatch**: ricerca JustWatch per titolo (`searchTitles`), scelta del miglior match per titolo+anno (poi ±1 se non esatto). Riusa il seam JustWatch esistente; la scelta del match è una piccola funzione pura.
- **Nessun match (Q4=A)**: il titolo si mostra comunque (trailer giocabile); «dove vedere» mostra «non trovato»; nessun marking «uscito».
- **Fallback (Q3=A)**: errore/429 TMDB → filtro JustWatch attuale + toast; l'app non si blocca mai (coerente con la cascata trailer API A→B→scraping).
- **Chiave (Q5, D10/D19)**: `.tmdb_key` (gitignored) → iniezione a build in `BuildConfig.TMDB_API_KEY`, identico a `.youtube_key`. Mai nel sorgente committato.
- **Attribuzione TMDB**: l'app deve riportare l'attribuzione richiesta dai ToS («This product uses the TMDB API but is not endorsed or certified by TMDB» — wording esatto da confermare a implementazione).
- **Rate limit/cache**: piano free TMDB generoso (~50 req/s); reste comunque educate: cache delle pagine discover per run di filtro (come il memo JustWatch), niente re-query della stessa pagina.
- **Watchlist (Q8=C)**: i titoli salvati senza match restano in lista (titolo+anno) e al riavvio si riprova l'abbinamento; appena JustWatch li trova diventano verificabili per «uscito». Mai marcati «uscito» restando non abbinati.

## Testing Decisions

- **Un solo seam nuovo**: il client TMDB (specchio del client JustWatch). Tutto il resto riusa seam esistenti.
- **Cosa rende un buon test**: verifica solo il comportamento esterno (output della mappa generi, scelta del parametro data, selezione del miglior match), mai i dettagli interni.
- **Logica pura unit-testabile** (senza rete): mappa generi (film/serie + fallback), scelta parametro data (film vs serie), pick-best match (titolo+anno ±1).
- **Seam riusati**: `searchTitles` (abbinamento), `findTrailer` (trailer), `doveVedere / offers / contaComeUscito` («dove vedere»/«uscito»).
- **Prior art**: non esistono ancora test Kotlin; il precedente sono gli spike Python (`spike_tmdb.py`, `spike_match.py`, i probe generi/date di oggi).
- **Verifica di rete/UI**: logcat + screenshot sulla TV (flusso consolidato), come per i giri precedenti.

## Out of Scope

- TMDB nel nastro (pool)/pozzi e nella ricerca libera (restano JustWatch — Q1=A).
- TMDB per «dove vedere»/offerte (restano JustWatch — è il cuore dell'ibrido A1).
- Costruzione di un super-database proprio (opzione B del confronto) — scartata, vince A1.
- Nuovi gesti D-pad o redesign UI: cambia solo la sorgente dati del filtro generi/anni.
- ADR separati (opzionale: il repo non usa ancora `docs/adr/`; le decisioni durature stanno in `STATE.md`).

## Further Notes

- Fatti verificati il 14/12 (nessuno ipotetico):
  - Anni film: `primary_release_date.gte/lte` filtra (8539 risultati 2021-2025); `release_date` no.
  - Anni serie: `first_air_date.gte/lte` filtra (3333 risultati 2020-2025).
  - Generi serie TMDB: 16, con fusioni e buchi (tabella sopra).
  - «Giallo» = 80+9648: risultati puliti (Seven, Zodiac, Knives Out, *Anatomia di una caduta*).
  - Abbinamento TMDB→JustWatch: 12/12 exact sui campioni di spike.
- Confermato a implementazione: semantica `with_genres` multi-valore = **AND/intersezione** (probe `80,9648`→5621 < singolo genere + test TV 14/12 + conferma utente «che li fonda»). Restano aperti: wording attribuzione TMDB (ToS, da mettere in UI); rate-limit TMDB sotto carico (non osservato nei test; abbinamento JustWatch parallelo sem 6 ok).
- Decisioni di riferimento: Q1–Q8 (grill 14/12) e D1–D19 (`docs/spec.md`).