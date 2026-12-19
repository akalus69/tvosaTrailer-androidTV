package com.tvosatrailer.data.justwatch

import com.tvosatrailer.data.JwOffer
import com.tvosatrailer.data.JwTitle
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Client JustWatch GraphQL (T3) — portale identico a TVOSA (D3).
 *
 * Endpoint: POST https://apis.justwatch.com/graphql (API non ufficiale:
 * retry su 422/5xx, nessun SLA — spec §10).
 *
 * Campi verificati sperimentalmente il 13/12/2026 (l'introspezione del
 * GraphQL di JustWatch è bloccata — restituisce liste vuote):
 *  - offers(country: IT, platform: ANDROID_TV, filter: {}) accetta il campo
 *    deeplinkURL(platform: ANDROID_TV) → intent:// reali per le app TV
 *    (es. Prime Video GTI, Sky/Now TV). ANDROID_TV è un Platform valido.
 *  - releaseYear è IntFilter {min, max} — NON "range"/"eq" (lezione TVOSA
 *    2026-10-29: un anno alla volta per gli intervalli, limite ~100/query).
 *
 * Porting fedele di tools/tvosa_mcp.py (find_film) e tools/tvosa_trailer.py
 * (base_filter, jw_popular, jw_range, well_*, pick_wells, blend 60/20/20).
 *
 * Funzioni sincrone e memo NON thread-safe: chiamare da un unico thread di
 * background (Dispatchers.IO con mutex, o un worker).
 */
class JustWatchClient(
    private val country: String = "IT",
    private val language: String = "it"
) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /** Memo in memoria dei pool (come _MEMO di TVOSA): stesso filtro → niente re-query. */
    private val memo = HashMap<String, List<JwTitle>>()

    companion object {
        const val URL = "https://apis.justwatch.com/graphql"

        const val Q_SEARCH = """
query GetSearchTitles(${'$'}searchTitlesFilter: TitleFilter!, ${'$'}country: Country!, ${'$'}language: Language!, ${'$'}first: Int!) {
  popularTitles(country: ${'$'}country, filter: ${'$'}searchTitlesFilter, first: ${'$'}first, sortBy: POPULAR, sortRandomSeed: 0) {
    edges {
      node {
        id
        objectId
        objectType
        content(country: ${'$'}country, language: ${'$'}language) {
          title
          originalReleaseYear
        }
      }
    }
  }
}"""

        const val Q_OFFERS = """
query GetTitleOffers(${'$'}nodeId: ID!, ${'$'}country: Country!, ${'$'}filterBuy: OfferFilter!) {
  node(id: ${'$'}nodeId) {
    ... on MovieOrShowOrSeasonOrEpisode {
      o: offers(country: ${'$'}country, platform: ANDROID_TV, filter: ${'$'}filterBuy) {
        deeplinkURL(platform: ANDROID_TV)
        monetizationType
        presentationType
        retailPriceValue
        currency
        package {
          clearName
          technicalName
        }
      }
    }
  }
}"""

        const val Q_POPULAR = """
query T(${'$'}country: Country!, ${'$'}language: Language!, ${'$'}filter: TitleFilter!, ${'$'}first: Int!, ${'$'}after: String) {
  popularTitles(country: ${'$'}country, filter: ${'$'}filter, first: ${'$'}first, after: ${'$'}after, sortBy: POPULAR, sortRandomSeed: 0) {
    pageInfo { hasNextPage }
    edges {
      cursor
      node {
        id
        objectId
        objectType
        content(country: ${'$'}country, language: ${'$'}language) {
          title
          originalReleaseYear
          genres { shortName }
        }
      }
    }
  }
}"""

        const val Q_RANKED = """
query T(${'$'}country: Country!, ${'$'}language: Language!, ${'$'}filter: TitleFilter!, ${'$'}first: Int!, ${'$'}after: String) {
  popularTitles(country: ${'$'}country, filter: ${'$'}filter, first: ${'$'}first, after: ${'$'}after, sortBy: IMDB_SCORE, sortRandomSeed: 0) {
    pageInfo { hasNextPage }
    edges {
      cursor
      node {
        id
        objectId
        objectType
        content(country: ${'$'}country, language: ${'$'}language) {
          title
          originalReleaseYear
          genres { shortName }
        }
      }
    }
  }
}"""

        /** Generi italiani → codici corti JustWatch IT (GENRES di TVOSA, verificati 2026-10-29;
         *  probe 14/12: JustWatch IT NON ha codici «mystery/giallo». «giallo» = SOLO crm (crime):
         *  il tag trl è troppo largo — JustWatch IT etichetta «thriller» anche drammi storici,
         *  guerra e sport (Norimberga, Marty Supreme, The Teacher…) e contaminava il giallo
         *  (feedback utente 14/12). L'azione si esclude a client (escludeAzione). Il pulsante
         *  «thriller» resta trl puro. Codici multipli per genere. */
        val GENRES: Map<String, List<String>> = mapOf(
            "azione" to listOf("act"), "avventura" to listOf("act"),
            "commedia" to listOf("cmy"), "dramma" to listOf("drm"),
            "thriller" to listOf("trl"),
            "giallo" to listOf("crm"), "crime" to listOf("crm"), "poliziesco" to listOf("crm"),
            "orrore" to listOf("hrr"), "horror" to listOf("hrr"),
            "romantico" to listOf("rma"), "romance" to listOf("rma"),
            "fantasy" to listOf("fnt"), "fantascienza" to listOf("scf"),
            "scifi" to listOf("scf"), "scienza" to listOf("scf"),
            "animazione" to listOf("ani"), "cartoni" to listOf("ani"),
            "storia" to listOf("hst"), "guerra" to listOf("war"),
            "famiglia" to listOf("fml"), "bambini" to listOf("fml"),
            "musica" to listOf("msc"), "documentario" to listOf("doc"),
            "western" to listOf("wsn"), "sport" to listOf("spt")
        )

        /** Etichette italiane delle monetizzazioni (MON_LABEL di tvosa_mcp.py). */
        val MON_LABEL: Map<String, String> = mapOf(
            "FLATRATE" to "in abbonamento",
            "FREE" to "GRATIS (con pubblicita)",
            "PURE" to "gratis (on demand gratuito)",
            "RENT" to "noleggio",
            "BUY" to "acquisto",
            "CINEMA" to "al cinema"
        )

        /** Ordine di visualizzazione monetizzazioni (find_film TVOSA). */
        val MON_ORDER = listOf("CINEMA", "FREE", "FLATRATE", "RENT", "BUY", "PURE")

        /** Monetizzazioni che contano come «uscito in streaming» (rich.
         *  utente 14/12): abbonamento (FLATRATE) o gratis (FREE/PURE).
         *  Noleggio/acquisto (RENT/BUY) e cinema (CINEMA) NON contano:
         *  l'utente non paga il singolo film. */
        private val MON_STREAMING = setOf("FLATRATE", "FREE", "PURE")

        /** Criterio «uscito in streaming» per la watchlist «Segna» e per
         *  «Dove vedere» (decide «Segna» vs «Guarda dopo»): offerta con
         *  deeplink TV la cui monetizzazione è abbonamento o gratis. */
        fun contaComeUscito(o: JwOffer): Boolean =
            !o.deeplink.isNullOrEmpty() && o.monetization in MON_STREAMING
    }

    // ---------- rete ----------

    /** POST GraphQL con retry/backoff semplice (3 tentativi) su errori di rete o HTTP. */
    private fun gql(query: String, variables: JSONObject, operationName: String? = null): JSONObject {
        val body = JSONObject()
            .put("query", query)
            .put("variables", variables)
            .also { if (operationName != null) it.put("operationName", operationName) }
            .toString()
        var lastError: Exception? = null
        for (attempt in 0 until 3) {
            try {
                val request = Request.Builder()
                    .url(URL)
                    .post(body.toRequestBody(jsonType))
                    .header("User-Agent", "TvosaTrailer/0.1 (Android TV)")
                    .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string() ?: ""
                    if (!response.isSuccessful) error("HTTP ${response.code}: ${text.take(200)}")
                    return JSONObject(text)
                }
            } catch (e: Exception) {
                lastError = e
                Thread.sleep(500L * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("gql fallito senza errore")
    }

    // ---------- ricerca + offerte (T3/T6) ----------

    /** Ricerca titoli per query libera (GetSearchTitles, come find_film TVOSA). */
    fun searchTitles(query: String, first: Int = 5): List<JwTitle> {
        val vars = JSONObject()
            .put("searchTitlesFilter", JSONObject()
                .put("searchQuery", query)
                .put("includeTitlesWithoutUrl", true))
            .put("country", country)
            .put("language", language)
            .put("first", first)
        val data = gql(Q_SEARCH, vars, "GetSearchTitles").optJSONObject("data")
        val edges = data?.optJSONObject("popularTitles")?.optJSONArray("edges") ?: JSONArray()
        val out = mutableListOf<JwTitle>()
        for (i in 0 until edges.length()) {
            val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
            val content = node.optJSONObject("content") ?: continue
            val title = content.optString("title", "")
            if (title.isEmpty()) continue
            val year = content.optInt("originalReleaseYear", 0)
            out.add(JwTitle(
                id = node.optString("id", ""),
                objectId = node.optString("objectId", ""),
                objectType = node.optString("objectType", ""),
                titolo = title,
                anno = if (year > 0) year else null
            ))
        }
        return out
    }

    /**
     * Una pagina di titoli per filtro esplicito (flow "Filtri" — scroll
     * infinito): ritorna (titoli, cursore next); cursore null = catalogo
     * esaurito. Senza memo: ogni pagina si scarica una volta sola per run.
     */
    fun titlesPage(f: JSONObject, after: String? = null, first: Int = 100): Pair<List<JwTitle>, String?> {
        val vars = JSONObject()
            .put("country", country)
            .put("language", language)
            .put("filter", f)
            .put("first", first)
        after?.let { vars.put("after", it) }
        val pt = gql(Q_POPULAR, vars, "T").optJSONObject("data")
            ?.optJSONObject("popularTitles")
            ?: return emptyList<JwTitle>() to null
        val edges = pt.optJSONArray("edges") ?: JSONArray()
        val out = mutableListOf<JwTitle>()
        for (i in 0 until edges.length()) {
            val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
            val c = node.optJSONObject("content") ?: continue
            val title = c.optString("title", "")
            if (title.isEmpty()) continue
            val genresArr = c.optJSONArray("genres")
            val genres = ArrayList<String>()
            if (genresArr != null) {
                for (g in 0 until genresArr.length()) {
                    genres.add(genresArr.optJSONObject(g)?.optString("shortName", "") ?: "")
                }
            }
            val year = c.optInt("originalReleaseYear", 0)
            out.add(JwTitle(
                id = node.optString("id", ""),
                objectId = node.optString("objectId", ""),
                objectType = node.optString("objectType", ""),
                titolo = title,
                anno = if (year > 0) year else null,
                generi = genres
            ))
        }
        val hasNext = pt.optJSONObject("pageInfo")?.optBoolean("hasNextPage", false) ?: false
        val lastCursor = if (edges.length() > 0) {
            edges.optJSONObject(edges.length() - 1)?.optString("cursor", "")
        } else ""
        val next = if (hasNext && !lastCursor.isNullOrEmpty()) lastCursor else null
        return out to next
    }

    /**
     * Come titlesPage ma per PIÙ filtri insieme (flow "Filtri" con più
     * intervalli di anni selezionati, richiesta utente 13/12 notte): una
     * query per filtro, risultati concatenati nell'ordine dei filtri (i
     * bucket quinquennali sono disgiunti → nessun duplicato tra filtri).
     *
     * afters[i]: null = prima pagina da scaricare · "" = filtro esaurito
     * (saltare) · cursore = pagina successiva da scaricare.
     * Ritorna (titoli, nuovi cursori): "" = quel filtro è esaurito,
     * altrimenti il cursore next da passing al round successivo.
     */
    fun titlesPageMulti(
        filters: List<JSONObject>,
        afters: List<String?>,
        first: Int = 100
    ): Pair<List<JwTitle>, List<String?>> {
        val out = ArrayList<JwTitle>()
        val cursors = ArrayList<String?>(filters.size)
        for (i in filters.indices) {
            val a = afters.getOrElse(i) { null }
            if (a == "") {
                cursors.add("")
                continue
            }
            val (page, next) = titlesPage(filters[i], a, first)
            out.addAll(page)
            cursors.add(next ?: "")
        }
        return out to cursors
    }

    /** Offerte Android TV (con deeplink intent://) per un nodo JustWatch, grezze. */
    fun offers(nodeId: String): List<JwOffer> {
        val vars = JSONObject()
            .put("nodeId", nodeId)
            .put("country", country)
            .put("filterBuy", JSONObject())
        val data = gql(Q_OFFERS, vars, "GetTitleOffers").optJSONObject("data")
        val arr = data?.optJSONObject("node")?.optJSONArray("o") ?: JSONArray()
        val out = mutableListOf<JwOffer>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val pkg = o.optJSONObject("package")
            val price = if (o.isNull("retailPriceValue")) null
            else o.optDouble("retailPriceValue", 0.0).takeIf { it > 0.0 }
            out.add(JwOffer(
                piattaforma = pkg?.optString("clearName", "") ?: "",
                technicalName = pkg?.optString("technicalName", "") ?: "",
                monetization = o.optString("monetizationType", ""),
                presentation = o.optString("presentationType", "").ifEmpty { null },
                prezzo = price,
                valuta = o.optString("currency", "").ifEmpty { null },
                deeplink = o.optString("deeplinkURL", "").ifEmpty { null }
            ))
        }
        return out
    }

    /**
     * Offerte deduplicate per (piattaforma, monetizzazione): giustwatch restituisce
     * varianti SD/HD della stessa piattaforma — per "un bottone per piattaforma" (D5)
     * ne tiene una sola (la prima).
     */
    fun offersDedup(nodeId: String): List<JwOffer> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<JwOffer>()
        for (o in offers(nodeId)) {
            if (seen.add("${o.technicalName}|${o.monetization}")) out.add(o)
        }
        return out
    }

    /**
     * "Dove vedere" per un nodo: offerte deduplicate, raggruppate per
     * monetizzazione in ordine TVOSA (cinema → gratis → abbonamento → noleggio →
     * acquisto), max 3 per gruppo, etichette italiane.
     */
    fun doveVedere(nodeId: String): Map<String, List<JwOffer>> {
        val grouped = LinkedHashMap<String, MutableList<JwOffer>>()
        for (o in offersDedup(nodeId)) {
            grouped.getOrPut(o.monetization) { mutableListOf() }.add(o)
        }
        val out = LinkedHashMap<String, List<JwOffer>>()
        for (mon in MON_ORDER + grouped.keys) {
            val list = grouped[mon] ?: continue
            out[MON_LABEL[mon] ?: mon] = list.take(3)
        }
        return out
    }

    // ---------- pool (D3, identici a TVOSA) ----------

    /**
     * Costruisce il TitleFilter (base_filter di TVOSA).
     * tipo: "film" | "serie" | null (entrambi); generi: nomi italiani (→ codici
     * GENRES); anno: "2015" oppure intervallo "2010-2020" (parse_year TVOSA)
     * → releaseYear IntFilter {min, max} — NON range/eq.
     */
    fun baseFilter(tipo: String? = null, generi: List<String> = emptyList(), anno: String? = null): JSONObject {
        val f = JSONObject()
        val types = JSONArray()
        when (tipo?.trim()?.lowercase()) {
            "film" -> types.put("MOVIE")
            "serie" -> types.put("SHOW")
            else -> { types.put("MOVIE"); types.put("SHOW") }
        }
        f.put("objectTypes", types)
        if (generi.isNotEmpty()) {
            val codes = LinkedHashSet<String>()
            for (g in generi) GENRES[g.trim().lowercase()]?.let { codes.addAll(it) }
            if (codes.isNotEmpty()) f.put("genres", JSONArray(codes.toList()))
        }
        if (!anno.isNullOrBlank()) {
            val parts = anno.split("-", limit = 2)
            val min = parts.getOrNull(0)?.trim()?.toIntOrNull()
            val max = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: min
            if (min != null && max != null && max >= min) {
                f.put("releaseYear", JSONObject().put("min", min).put("max", max))
            }
        }
        return f
    }

    /**
     * Pagina popularTitles (POPULAR o IMDB_SCORE) con cursor + memo
     * (jw_popular di TVOSA). JustWatch limita ~100 risultati per query:
     * per intervalli di anni si usa popularRange (anno per anno).
     */
    private fun popular(f: JSONObject, ranked: Boolean = false, first: Int = 100, pages: Int = 1): List<JwTitle> {
        val key = "${f}|r=$ranked|f=$first|p=$pages"
        memo[key]?.let { return it }
        val q = if (ranked) Q_RANKED else Q_POPULAR
        val out = mutableListOf<JwTitle>()
        var after: String? = null
        for (page in 0 until maxOf(1, pages)) {
            val vars = JSONObject()
                .put("country", country)
                .put("language", language)
                .put("filter", f)
                .put("first", first)
            after?.let { vars.put("after", it) }
            val pt = gql(q, vars, "T").optJSONObject("data")?.optJSONObject("popularTitles") ?: break
            val edges = pt.optJSONArray("edges") ?: JSONArray()
            for (i in 0 until edges.length()) {
                val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
                val c = node.optJSONObject("content") ?: continue
                val title = c.optString("title", "")
                if (title.isEmpty()) continue
                val genresArr = c.optJSONArray("genres")
                val genres = ArrayList<String>()
                if (genresArr != null) {
                    for (g in 0 until genresArr.length()) {
                        genres.add(genresArr.optJSONObject(g)?.optString("shortName", "") ?: "")
                    }
                }
                val year = c.optInt("originalReleaseYear", 0)
                out.add(JwTitle(
                    id = node.optString("id", ""),
                    objectId = node.optString("objectId", ""),
                    objectType = node.optString("objectType", ""),
                    titolo = title,
                    anno = if (year > 0) year else null,
                    generi = genres
                ))
            }
            val hasNext = pt.optJSONObject("pageInfo")?.optBoolean("hasNextPage", false) ?: false
            val lastCursor = if (edges.length() > 0) edges.optJSONObject(edges.length() - 1)?.optString("cursor", "") else ""
            if (!hasNext || lastCursor.isNullOrEmpty()) break
            after = lastCursor
        }
        memo[key] = out
        return out
    }

    /**
     * Intervallo di anni: JustWatch limita ~100/query → anno per anno dal più
     * recente, dedup per id (jw_range TVOSA). Range > 15 anni o anno singolo:
     * una query sola col range.
     */
    private fun popularRange(f: JSONObject, ranked: Boolean = false): List<JwTitle> {
        val ry = f.optJSONObject("releaseYear") ?: return popular(f, ranked)
        val ymin = ry.optInt("min")
        val ymax = ry.optInt("max")
        if (ymax == ymin || ymax - ymin > 15) return popular(f, ranked)
        val out = mutableListOf<JwTitle>()
        val ids = mutableSetOf<String>()
        for (y in ymax downTo ymin) {
            val f2 = JSONObject(f.toString())
                .put("releaseYear", JSONObject().put("min", y).put("max", y))
            for (t in popular(f2, ranked)) {
                if (ids.add(t.id)) out.add(t)
            }
        }
        return out
    }

    /** Pozzo "sala": monetizationTypes [CINEMA] (in sala ora). */
    fun wellSala(f: JSONObject): List<JwTitle> {
        val f2 = JSONObject(f.toString()).put("monetizationTypes", JSONArray().put("CINEMA"))
        return popular(f2)
    }

    /** Pozzo "recenti": anno ≥ (anno corrente − 1) ≈ 12 mesi (proxy anno, come TVOSA). */
    fun wellRecenti(f: JSONObject): List<JwTitle> {
        if (f.has("releaseYear")) return popularRange(f)
        val minYear = Calendar.getInstance().get(Calendar.YEAR) - 1
        return popular(f).filter { (it.anno ?: 0) >= minYear }
    }

    /**
     * Pozzo "capolavori": intersezione RANKED (voto IMDb) ∩ POPULAR — toglie la
     * spazzatura poco vista che vince a poche valutazioni. Con intervallo di
     * anni la classifica va presa ANNO PER ANNO (fix TVOSA 2026-11-02); con
     * anno singolo 3 pagine di cursor per la cernita.
     */
    fun wellCapolavori(f: JSONObject): List<JwTitle> {
        val ry = f.optJSONObject("releaseYear")
        val inRange = ry != null && ry.optInt("max") > ry.optInt("min")
        val ranked: List<JwTitle>
        val popularIds: Set<String>
        if (inRange) {
            ranked = popularRange(f, ranked = true)
            popularIds = popularRange(f, ranked = false).map { it.id }.toSet()
        } else {
            ranked = popular(f, ranked = true, pages = 3)
            popularIds = popular(f, ranked = false, pages = 3).map { it.id }.toSet()
        }
        return ranked.filter { it.id in popularIds }
    }

    /** Pozzi per modalità (pick_wells TVOSA): modalità singola → 1 pozzo; altrimenti tutti e 3. */
    fun pickWells(mode: String, f: JSONObject): Map<String, List<JwTitle>> = when (mode.trim().lowercase()) {
        "sala" -> mapOf("sala" to wellSala(f))
        "recenti" -> mapOf("recenti" to wellRecenti(f))
        "capolavori" -> mapOf("capolavori" to wellCapolavori(f))
        else -> mapOf(
            "sala" to wellSala(f),
            "recenti" to wellRecenti(f),
            "capolavori" to wellCapolavori(f)
        )
    }

    /**
     * Blend 60/20/20 (Q16 TVOSA): ogni blocco di 10 = 6 recenti + 2 sala +
     * 2 capolavori; nessun duplicato (visti in sessione + piazzati nel pool).
     * Con un solo pozzo lo prende in ordine. seed ≠ null → shuffle deterministico.
     * Ritorna (pezzi del pool, totale candidati) come blend di TVOSA.
     */
    fun blend(
        wells: Map<String, List<JwTitle>>,
        poolSize: Int,
        offset: Int,
        seed: Int? = null,
        seen: Set<String> = emptySet()
    ): Pair<List<JwTitle>, Int> {
        val placed = mutableSetOf<String>()
        fun keyOf(t: JwTitle) = t.id.ifEmpty { "${t.titolo}|${t.anno}" }
        fun fresh(t: JwTitle): Boolean {
            val k = keyOf(t)
            if (k in seen || k in placed) return false
            placed.add(k)
            return true
        }
        val cand = mutableListOf<JwTitle>()
        if (wells.size == 1) {
            val (name, items) = wells.entries.first()
            for (t in items) if (fresh(t)) cand.add(t.copy(pozzo = name))
        } else {
            val quotas = mapOf("recenti" to 6, "sala" to 2, "capolavori" to 2)
            val idx = HashMap<String, Int>()
            for (k in wells.keys) idx[k] = 0
            val needed = offset + poolSize + 20
            while (cand.size < needed) {
                var added = false
                for (name in listOf("recenti", "sala", "capolavori")) {
                    val items = wells[name] ?: continue
                    repeat(quotas[name] ?: 0) {
                        var i = idx[name] ?: 0
                        while (i < items.size) {
                            val t = items[i]
                            i++
                            if (fresh(t)) {
                                cand.add(t.copy(pozzo = name))
                                added = true
                                break
                            }
                        }
                        idx[name] = i
                    }
                }
                if (!added) break
            }
        }
        if (seed != null) cand.shuffle(Random(seed))
        val slice = cand.drop(offset).take(poolSize)
        return slice to cand.size
    }
}