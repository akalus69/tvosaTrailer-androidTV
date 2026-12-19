# TvosaTrailer — Glossario (CONTEXT.md)

App Android TV standalone (Kotlin nativo) che unisce le due funzionalità TVOSA:
nastro di trailer + ricerca "dove vedere", con apertura un-click del titolo
nelle app in abbonamento dell'utente via deep link.

## Termini

- **TvosaTrailer**: l'app Android TV. Nome definitivo (scelta utente 2026-12-13).
- **Nastro**: sequenza continua di trailer con autoplay e avanzamento automatico
  a fine trailer (eredità di TVOSA "nastro continuo" v3.0).
- **Pool**: lista di titoli candidati generata dal motore con filtri
  (pozzo/miscela, generi, range anni). Identico a TVOSA.
- **Pozo**: sorgente di candidati: *recenti* (POPULAR JustWatch), *sala*
  (al cinema ora), *capolavori* (IMDB_SCORE top), *misto* (blend 6/2/2).
- **Giallo**: genere filtro per titoli a base investigativa/mistero (delitti da
  risolvere, indagini, colpi di scena). Distinto da «thriller» (tensione) e
  «azione» (scontri). Regola utente: nel «giallo» compaiono solo titoli che
  SONO Mystery o Crime — va bene che portino anche Action o altri generi
  «sopra»; mai action pura (che non è Mystery/Crime).
- **Motore**: componente che interroga JustWatch GraphQL (pool) e YouTube
  (ricerca trailer). Ibrido: YouTube Data API v3 come principale, scraping
  della ricerca come fallback (scelta utente 2026-12-13).
- **Dove-vedere**: per ogni titolo, le offerte JustWatch IT (abbonamento /
  gratis / noleggio / acquisto) con un bottone per ciascuna piattaforma.
- **Piattaforma-mia**: piattaforma in abbonamento dell'utente. Default:
  Netflix, Disney+, Prime Video, Paramount+. Modificabile in Opzioni.
  I bottoni delle piattaforme-mie sono in testa alla lista.
- **Canale-Amazon**: offerta JustWatch la cui piattaforma è un canale Prime
  Video (es. Apple TV+ Amazon Channel, HBO Max Amazon Channel, TV Detective).
  Si apre SEMPRE dentro Prime Video tramite deep link GTI
  (scelta utente: le sottoscrizioni Apple TV+/HBO Max/TV Detective passano da Prime).
- **Deep-link**: URI `intent://` fornito da JustWatch
  (`deeplinkURL(platform: ANDROID_TV)`), lanciato con `Intent.parseUri()`.
  Fallback: `standardWebURL`, poi apertura generica per package.
- **Visti**: titoli già proposti/riprodotti. Dedup persistente sull'app
  (resistente al riavvio) con reset in Opzioni. Evoluzione rispetto a TVOSA
  (dedup solo di sessione).
- **ControlServer TV**: server HTTP dentro l'app, sulla LAN, porta **19832**
  (diversa dal 19831 del ControlServer TVOSA su PC). Espone: stato, carica
  pool con filtri, apri trailer, cerca dove-vedere, apri deep-link.
- **MCP TvosaTrailer**: server MCP Hermes che parla con il ControlServer TV,
  così l'agente comanda la TV dal PC ("carica thriller 2010-2015",
  "apri Sicario su Netflix").

## Fuori scope (MVP)

- Registrazione/recording (TVOSA resta l'app per quello).
- Palinsesto/EPG TV.
- Multilingua: fuori scope (solo UI italiano).