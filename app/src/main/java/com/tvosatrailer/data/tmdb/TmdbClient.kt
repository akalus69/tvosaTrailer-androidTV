package com.tvosatrailer.data.tmdb

import com.tvosatrailer.data.JwTitle
import com.tvosatrailer.data.TmdbHit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Client TMDB (A1) — discover per generi/anni dei Filtri. Specchio del client
 * JustWatch (stessa struttura OkHttp + JSONObject + retry), ma interroga
 * https://api.themoviedb.org/3.
 *
 * Ruolo (spec docs/spec-a1-tmdb.md): il passo generi/anni pesca i titoli da
 * TMDB (catalogo ricco, generi puliti); trailer e «dove vedere» restano
 * YouTube/JustWatch. I risultati escono come [TmdbHit], che FilterActivity
 * abbin a un nodo JustWatch (searchTitles + [pickBest]).
 *
 * Fatti verificati 14/12 (probe):
 *  - with_genres multi-valore = AND (titoli con TUTTI i generi): «giallo»
 *    80,9648 dà crime E mystery insieme (richiesta utente «insieme»).
 *  - anni FILM: primary_release_date.gte/lte; anni SERIE: first_air_date.gte/lte.
 *  - generi serie: 16, con buchi (thriller/orrore/romantico/storia/musica/sport
 *    assenti) → quelle combo ripiegano su JustWatch ([supports]).
 *
 * Funzioni sincrone e NON thread-safe: chiamare da un unico thread di
 * background (come JustWatchClient).
 */
class TmdbClient(private val apiKey: String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    companion object {
        const val URL = "https://api.themoviedb.org/3"
        const val EXHAUSTED = -1 // sentinel: pagina/catalogo esaurito

        /** Generi TMDB per FILM (etichetta IT → id). «sport» assente → fallback. */
        val MOVIE_GENRES: Map<String, List<Int>> = mapOf(
            "azione" to listOf(28), "avventura" to listOf(12),
            "commedia" to listOf(35), "dramma" to listOf(18),
            "thriller" to listOf(53), "giallo" to listOf(80, 9648),
            "orrore" to listOf(27), "romantico" to listOf(10749),
            "fantasy" to listOf(14), "fantascienza" to listOf(878),
            "animazione" to listOf(16), "storia" to listOf(36),
            "guerra" to listOf(10752), "famiglia" to listOf(10751),
            "musica" to listOf(10402), "documentario" to listOf(99),
            "western" to listOf(37)
        )

        /** Generi TMDB per SERIE (etichetta IT → id). Buchi TMDB serie:
         *  thriller/orrore/romantico/storia/musica/sport assenti → fallback. */
        val TV_GENRES: Map<String, List<Int>> = mapOf(
            "azione" to listOf(10759), "avventura" to listOf(10759),
            "commedia" to listOf(35), "dramma" to listOf(18),
            "giallo" to listOf(80, 9648), "fantasy" to listOf(10765),
            "fantascienza" to listOf(10765), "animazione" to listOf(16),
            "guerra" to listOf(10768), "famiglia" to listOf(10751),
            "documentario" to listOf(99), "western" to listOf(37)
        )

        /** La combo (tipo, generi) è coperta da TMDB? Se un genere manca per
         *  quel tipo (sport; o thriller/orrore… nelle serie) → false → il
         *  FilterActivity ripiega su JustWatch (principio Q6=A). «Entrambi»
         *  (tipo=null) exige il genere sia in film sia in serie. */
        fun supports(tipo: String?, generi: List<String>): Boolean {
            if (generi.isEmpty()) return true
            for (g in generi) {
                val key = g.trim().lowercase()
                val inMovie = MOVIE_GENRES.containsKey(key)
                val inTv = TV_GENRES.containsKey(key)
                when (tipo?.trim()?.lowercase()) {
                    "film" -> if (!inMovie) return false
                    "serie" -> if (!inTv) return false
                    else -> if (!inMovie || !inTv) return false
                }
            }
            return true
        }

        /** Id generi TMDB per i generi scelti (AND: i titoli li hanno tutti). */
        fun genreIds(generi: List<String>, serie: Boolean): List<Int> {
            val table = if (serie) TV_GENRES else MOVIE_GENRES
            val ids = LinkedHashSet<Int>()
            for (g in generi) table[g.trim().lowercase()]?.let { ids.addAll(it) }
            return ids.toList()
        }

        /** Parametri data per l'intervallo anni "min-max" (null = tutti gli
         *  anni). Film: primary_release_date; serie: first_air_date (verificati). */
        fun dateParams(serie: Boolean, annoRange: String?): Map<String, String> {
            if (annoRange.isNullOrBlank()) return emptyMap()
            val parts = annoRange.split("-", limit = 2)
            val min = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return emptyMap()
            val max = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: min
            if (max < min) return emptyMap()
            val key = if (serie) "first_air_date" else "primary_release_date"
            return mapOf("$key.gte" to "$min-01-01", "$key.lte" to "$max-12-31")
        }

        /** Miglior abbinamento JustWatch per un hit TMDB: anno esatto, poi ±1,
         *  poi primo candidato. Funzione PURA (testabile senza rete).
         *  null = nessun candidato JustWatch (titolo senza match, Q4=A). */
        fun pickBest(hit: TmdbHit, candidates: List<JwTitle>): JwTitle? {
            if (candidates.isEmpty()) return null
            val y = hit.anno
            candidates.firstOrNull { it.anno == y }?.let { return it }
            if (y != null) {
                candidates.firstOrNull { it.anno != null && abs(it.anno - y) == 1 }
                    ?.let { return it }
            }
            return candidates.first()
        }
    }

    // ---------- rete ----------

    private fun fetch(path: String, params: Map<String, String>): String {
        val q = StringBuilder()
        for ((k, v) in params) {
            if (q.isNotEmpty()) q.append('&')
            q.append(URLEncoder.encode(k, "UTF-8")).append('=')
                .append(URLEncoder.encode(v, "UTF-8"))
        }
        val url = URL + path + if (q.isNotEmpty()) "?$q" else ""
        var lastError: Exception? = null
        for (attempt in 0 until 3) {
            try {
                val req = Request.Builder().url(url)
                    .header("User-Agent", "TvosaTrailer/0.1 (Android TV)")
                    .header("Accept", "application/json")
                if (apiKey.contains('.')) req.header("Authorization", "Bearer $apiKey")
                client.newCall(req.build()).execute().use { response ->
                    val text = response.body?.string() ?: ""
                    if (!response.isSuccessful) error("HTTP ${response.code}: ${text.take(200)}")
                    return text
                }
            } catch (e: Exception) {
                lastError = e
                Thread.sleep(500L * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("TMDB get fallito senza errore")
    }

    // ---------- discover ----------

    /** Una pagina di discover (film o serie) → [TmdbHit]. */
    fun discoverPage(
        serie: Boolean,
        genreIds: List<Int>,
        annoRange: String?,
        page: Int
    ): List<TmdbHit> {
        val params = LinkedHashMap<String, String>()
        params["language"] = "it-IT"
        params["sort_by"] = "popularity.desc"
        params["include_adult"] = "false"
        params["page"] = page.toString()
        if (genreIds.isNotEmpty()) params["with_genres"] = genreIds.joinToString(",")
        params.putAll(dateParams(serie, annoRange))
        if (!apiKey.contains('.')) params["api_key"] = apiKey // v3 hex
        val path = if (serie) "/discover/tv" else "/discover/movie"
        val data = org.json.JSONObject(fetch(path, params))
        val results = data.optJSONArray("results") ?: return emptyList()
        val out = mutableListOf<TmdbHit>()
        for (i in 0 until results.length()) {
            val o = results.optJSONObject(i) ?: continue
            val id = o.optInt("id", 0)
            if (id == 0) continue
            val titolo = o.optString(if (serie) "name" else "title", "")
            if (titolo.isEmpty()) continue
            val dateStr = o.optString(if (serie) "first_air_date" else "release_date", "")
            val anno = dateStr.take(4).toIntOrNull()
            val gArr = o.optJSONArray("genre_ids")
            val gids = ArrayList<Int>()
            if (gArr != null) for (g in 0 until gArr.length()) gids.add(gArr.optInt(g))
            out.add(TmdbHit(id, titolo, anno, gids, serie))
        }
        return out
    }

    /**
     * Discover multi-intervallo (scroll infinito, come titlesPageMulti di
     * JustWatch): una query per intervallo anni selezionato (OR tra i bucket);
     * per «entrambi» film+serie insieme (dedup per id TMDB).
     * pages[i]: null = prima pagina · EXHAUSTED = saltare · n = pagina da
     * scaricare. Ritorna (hit, nuovi pages).
     */
    fun discoverMulti(
        tipo: String?,
        generi: List<String>,
        annoRanges: List<String?>,
        pages: List<Int?>
    ): Pair<List<TmdbHit>, List<Int?>> {
        val movieIds = genreIds(generi, false)
        val tvIds = genreIds(generi, true)
        val t = tipo?.trim()?.lowercase()
        val wantMovie = t != "serie"
        val wantTv = t != "film"
        val out = ArrayList<TmdbHit>()
        val newPages = ArrayList<Int?>(annoRanges.size)
        val seen = HashSet<Int>()
        for (i in annoRanges.indices) {
            val p = pages.getOrElse(i) { null } ?: 1
            if (p == EXHAUSTED) {
                newPages.add(EXHAUSTED)
                continue
            }
            val range = annoRanges[i]
            var gotAny = false
            if (wantMovie) {
                for (h in discoverPage(false, movieIds, range, p)) {
                    if (seen.add(h.id)) {
                        out.add(h)
                        gotAny = true
                    }
                }
            }
            if (wantTv) {
                for (h in discoverPage(true, tvIds, range, p)) {
                    if (seen.add(h.id)) {
                        out.add(h)
                        gotAny = true
                    }
                }
            }
            newPages.add(if (gotAny) p + 1 else EXHAUSTED)
        }
        return out to newPages
    }
}