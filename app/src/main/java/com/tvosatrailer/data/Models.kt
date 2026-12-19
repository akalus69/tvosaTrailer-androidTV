package com.tvosatrailer.data

/**
 * Modello dati condiviso (seam T3/T4 → UI T7).
 * Nomi e semantica allineati al sidecar Python di TVOSA (tools/tvosa_mcp.py,
 * tools/tvosa_trailer.py) per mantenere il portale identico (D3).
 */

/** Titolo JustWatch (nodo da searchTitles o dai pozzi popularTitles). */
data class JwTitle(
    val id: String,           // node id GraphQL (es. "tm28142")
    val objectId: String,     // objectId JustWatch
    val objectType: String,   // "MOVIE" | "SHOW"
    val titolo: String,
    val anno: Int?,
    val generi: List<String> = emptyList(),
    val pozzo: String? = null, // "sala" | "recenti" | "capolavori" (dal blend)
    val tmdbSeen: String? = null // A1: chiave dedup per titoli da TMDB ("tmdb:<id>")
)

/** Hit TMDB (discover) — ponte A1 verso l'abbinamento JustWatch: un titolo
 *  trovato dal filtro generi/anni TMDB, da abbinare a un nodo JustWatch per
 *  «dove vedere»/trailer. [serie] = viene da /discover/tv (objectType SHOW). */
data class TmdbHit(
    val id: Int,
    val titolo: String,
    val anno: Int?,
    val generi: List<Int>,
    val serie: Boolean
)

/** Offerta JustWatch ("dove vedere") per piattaforma Android TV. */
data class JwOffer(
    val piattaforma: String,   // package.clearName (es. "Amazon Prime Video")
    val technicalName: String, // package.technicalName (es. "amazonprimevideo")
    val monetization: String,  // FLATRATE | FREE | PURE | RENT | BUY | CINEMA
    val presentation: String?, // SD | HD | ...
    val prezzo: Double?,
    val valuta: String?,
    val deeplink: String?      // intent://... — deeplinkURL(platform: ANDROID_TV)
)

/** Trailer YouTube trovato per un titolo (findTrailer di TVOSA). */
data class Trailer(
    val videoId: String,
    val titolo: String,
    val durataSec: Int
)

/** Titolo della watchlist — una lista sola per due gesti (rich. utente
 *  14/12): «Segna» (daUscire=true: nessun link TV, l'app avvisa all'avvio
 *  quando è uscito in streaming e lo rimuove) e «Guarda dopo»
 *  (daUscire=false: coda personale, aperta dai Filtri → «La mia lista»,
 *  nessun controllo uscite). [id] è il node id JustWatch. */
data class WatchItem(
    val id: String,
    val titolo: String,
    val anno: Int? = null,
    val daUscire: Boolean = true
)