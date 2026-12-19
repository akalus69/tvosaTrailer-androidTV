package com.tvosatrailer.data.youtube

import android.util.Log
import com.tvosatrailer.data.Trailer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Client YouTube (T4) — cerca il trailer per un titolo, a cascata su DUE
 * strategie + DUE chiavi:
 *
 *   1. YouTube Data API v3 con chiave primaria (.youtube_key);
 *   2. su 429/quota → chiave di riserva (.youtube_key2);
 *   3. su quota esaurita su ENTRAMBE le chiavi (o API irraggiungibile)
 *      → FALLDOWN A SCRAPING: pagina di ricerca YouTube (ytInitialData),
 *      nessuna chiave, nessuna quota. Ultimo gradino, richiesto
 *      dall'utente il 13/12/2026 («se è scaduta la chiave si deve attivare
 *      il falldown sulla ricerca scraping»).
 *
 * REGOLA FONDAMENTALE (verificata 2026-12-13, docs/STATE.md): la chiave API
 * va passing con l'header `x-goog-api-key`. Google rifiuta il parametro query
 * `?key=<valore>` per QUALSIASI chiave con un 400 fuorviante
 * "API key not valid. Please pass a valid API key." (domain "global",
 * reason badRequest). NON usare mai ?key=<valore>.
 *
 * Ricerca trailer = port di find_trailer (TVOSA tools/tvosa_trailer.py):
 *  1. tre varianti di query: "… trailer italiano ufficiale",
 *     "… trailer italiano", "… official trailer";
 *  2. MIGLIORE candidato con durata ≤ 300 s (5 min) e almeno una parola
 *     distintiva in comune col titolo (parole > 4 caratteri, non in STOP,
 *     non numeriche; se TUTTE le parole del titolo sono ≤ 4 caratteri si
 *     rilassa a ≥ 3 — altrimenti "John Wick"/"Slow West"/"Fury" non
 *     matcherebbero mai e sarebbero "senza trailer" per errore);
 *  3. +3 ai titoli che indicano la versione italiana ("Ita", "Italiano",
 *     "doppiato") → preferenza reale per l'audio italiano, con fallback
 *     alla versione originale se non esiste una traccia italiana;
 *  4. se niente → null (il nastro salta da solo al candidato successivo).
 *
 * findTrailerCandidates ritorna TUTTI i candidati validi dal migliore in
 * giù: serve al tasto GIÙ del player («un altro trailer per lo stesso
 * titolo», richiesta utente 13/12 notte — a furia di candidati se ne
 * trova uno giusto, es. la versione italiana).
 *
 * Lo scraping gestisce i DUE layout di ricerca YouTube (A/B test per query,
 * verificato dal vivo il 13/12/2026): `videoRenderer` (classico: videoId,
 * title.runs, lengthText.simpleText) e `lockupViewModel` (nuovo: contentId,
 * metadata.lockupMetadataViewModel.title.content, durata dal badge
 * thumbnailBadgeViewModel.text). Gli shorts (shortsLockupViewModel /
 * reelItemRenderer) sono esclusi per costruzione.
 *
 * Funzioni sincrone: chiamare da un thread di background.
 */
class YouTubeClient(private val ytKey: String, private val ytKey2: String = "") {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        // Tetto GLOBALE per richiesta (fix 14/12): senza callTimeout una
        // chiamata impallata poteva bloccare il thread «cerco trailer…»
        // per decine di secondi (schermo nero percepito come morto).
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Chiave attiva: su 429/quota passa alla di riserva (ytKey2). */
    @Volatile
    private var activeKey: String = ytKey

    /** true quando ENTRAMBE le chiavi sono esaurite: da qui in poi si scrapa
     *  direttamente, senza sperperare richieste API (sticky per processo). */
    @Volatile
    private var keysDown: Boolean = false

    companion object {
        private const val TAG = "TvosaTrailer"
        private const val BASE = "https://www.googleapis.com/youtube/v3"
        private const val MAX_DURATION_SEC = 300
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        /** Parole ignorate nella coerenza lessicale (_STOP di TVOSA). */
        private val STOP = setOf(
            "trailer", "ufficiale", "italiano", "italiana", "official", "teaser",
            "final", "film", "movie", "cinema", "clips", "clip", "scene", "dalla", "parte"
        )
    }

    /** Parole distintive: minuscole, più lunghe di minLen, non stopword, non numeriche. */
    private fun words(s: String?, minLen: Int = 4): Set<String> {
        val lower = (s ?: "").lowercase()
        return lower.split(Regex("[^a-z0-9]+"))
            .filter { it.length > minLen && it !in STOP && it.none { c -> c.isDigit() } }
            .toSet()
    }

    /**
     * Parole distintive di titolo/video: se tutte ≤ 4 caratteri si rilassa a
     * ≥ 3. Senza questo, titoli come "John Wick", "Slow West", "Fury" non
     * matcherebbero mai nessun video e sarebbero "senza trailer" per errore
     * (visto il 13/12/2026 durante la cascata di salti).
     */
    private fun distinctiveWords(s: String?): Set<String> {
        val w = words(s)
        return if (w.isEmpty()) words(s, minLen = 3) else w
    }

    /** Marcatori di versione italiana nel titolo del video (bonus di scoring). */
    private val itMarker =
        Regex("""\b(ita|italiano|italiana|italian|doppiato|doppiata)\b""", RegexOption.IGNORE_CASE)

    /** +3 se il titolo del video indica una versione italiana/doppiata. */
    private fun languageBonus(title: String?): Int =
        if (title != null && itMarker.containsMatchIn(title)) 3 else 0

    /**
     * Cascata completa: API (chiave A → chiave B) → scraping.
     * Lista vuota dall'API SENZA eccezione = il titolo è davvero senza
     * trailer (non scrapare: la ricerca è andata a buon fine).
     */
    fun findTrailer(titolo: String, anno: Int? = null): Trailer? =
        findTrailerCandidates(titolo, anno).firstOrNull()

    /**
     * Tutti i candidati trailer, dal MIGLIORE in giù (score: parole
     * distintive + bonus italiano; a parità, i più corti prima). Serve al
     * tasto GIÙ del player: «un altro trailer per lo stesso titolo» — si
     * cicla fra i candidati finché non si trova quello giusto (es. la
     * versione italiana, richiesta utente 13/12 notte).
     */
    fun findTrailerCandidates(titolo: String, anno: Int? = null): List<Trailer> {
        if (!keysDown) {
            try {
                val c = candidatesApi(titolo, anno)
                if (c.isNotEmpty()) return c
                // API ok ma nessun candidato: davvero senza trailer, non scrapare
                return emptyList()
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "findTrailer: API YouTube non disponibile (${e.message?.take(120)}) → scraping"
                )
            }
        } else {
            Log.d(TAG, "findTrailer: chiavi YouTube esaurite → scraping diretto")
        }
        return candidatesScrape(titolo, anno)
    }

    // ---------- strategia 1+2: YouTube Data API v3 ----------

    /**
     * GET con header chiave (MAI ?key=<valore>) e retry/backoff semplice
     * (3 tentativi). Su 429/quota: chiave primaria → chiave di riserva;
     * anche la riserva esaurita (o assente) → keysDown=true e stop (lo
     * scraping prende il sopravvento nel findTrailer).
     */
    private fun get(path: String, params: Map<String, String>): JSONObject {
        val qs = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        var lastError: Exception? = null
        for (attempt in 0 until 3) {
            if (keysDown) break // chiavi esaurite: nessun altro tentativo API
            val key = activeKey
            try {
                val request = Request.Builder()
                    .url("$BASE/$path?$qs")
                    .header("x-goog-api-key", key) // ← header, MAI ?key=<valore>
                    .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body?.string() ?: ""
                    if (response.isSuccessful) {
                        return JSONObject(text)
                    }
                    val quota =
                        response.code == 429 || text.contains("quotaExceeded", ignoreCase = true)
                    if (quota && key == ytKey && ytKey2.isNotEmpty() && activeKey == ytKey) {
                        Log.w(TAG, "YouTube: quota 429 sulla chiave primaria → riserve")
                        activeKey = ytKey2
                        return@use // il loop ritenta, ora con la chiave di riserva
                    }
                    if (quota) {
                        keysDown = true
                        Log.w(TAG, "YouTube: quota esaurita su tutte le chiavi → scraping")
                        lastError = IllegalStateException("quota YouTube esaurita (429)")
                        return@use
                    }
                    lastError = IllegalStateException("HTTP ${response.code}: ${text.take(200)}")
                }
            } catch (e: Exception) {
                lastError = e
            }
            if (keysDown) break
            Thread.sleep(500L * (attempt + 1))
        }
        throw lastError ?: IllegalStateException("get fallito senza errore")
    }

    /**
     * Ricerca via Data API v3 (logica originale, verificata): tre query,
     * search.list + videos.list per le durate reali (videoDuration=short come
     * pre-filtro ≤ 4 min, la verifica esatta ≤ 300 s resta), candidato =
     * durata ≤ 300 s + ≥ 1 parola distintiva in comune, +3 marcatori italiani.
     * TUTTI i candidati validi dal migliore in giù (per videoId vale il
     * punteggio migliore fra le query); lista vuota se nessuno.
     */
    private fun candidatesApi(titolo: String, anno: Int?): List<Trailer> {
        val want = distinctiveWords(titolo)
        if (want.isEmpty()) return emptyList()
        val year = anno?.toString() ?: ""
        val best = HashMap<String, Pair<Int, Trailer>>() // videoId → (score, trailer)

        for (q in queriesFor(titolo, year)) {
            val search = get("search", mapOf(
                "part" to "snippet",
                "q" to q,
                "type" to "video",
                "maxResults" to "5",
                "relevanceLanguage" to "it",
                "videoDuration" to "short" // ≤ 4 min; la verifica ≤ 300 s resta sotto
            ))
            val items = search.optJSONArray("items") ?: continue
            val ids = ArrayList<String>()
            val vtitles = HashMap<String, String>()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val vid = item.optJSONObject("id")?.optString("videoId", "") ?: ""
                if (vid.isEmpty()) continue
                ids.add(vid)
                vtitles[vid] = item.optJSONObject("snippet")?.optString("title", "") ?: ""
            }
            if (ids.isEmpty()) continue

            // durate reali da videos.list(contentDetails)
            val details = get("videos", mapOf(
                "part" to "contentDetails",
                "id" to ids.joinToString(",")
            ))
            val detItems = details.optJSONArray("items") ?: continue
            val durations = HashMap<String, Int>()
            for (i in 0 until detItems.length()) {
                val item = detItems.optJSONObject(i) ?: continue
                durations[item.optString("id", "")] = parseIso8601Duration(
                    item.optJSONObject("contentDetails")?.optString("duration", "") ?: ""
                )
            }

            // Candidato: durata ≤ 300 s, ≥ 1 parola distintiva in comune col
            // titolo; +3 ai titoli con marcatori italiani ("Ita"/"Italiano"/
            // "doppiato"). Per videoId vale il punteggio MIGLIORE fra le query.
            for (vid in ids) {
                val dur = durations[vid] ?: continue
                if (dur <= 0 || dur > MAX_DURATION_SEC) continue // non è un trailer: film interi/featurette
                val vtitle = vtitles[vid] ?: ""
                val match = distinctiveWords(vtitle).intersect(want).size
                if (match < 1) continue
                val score = match + languageBonus(vtitle)
                val prev = best[vid]
                if (prev == null || score > prev.first) {
                    best[vid] = score to Trailer(vid, vtitle, dur)
                }
            }
        }
        return sortCandidates(best)
    }

    /** Candidati ordinati: score desc, a parità durata crescente. */
    private fun sortCandidates(best: HashMap<String, Pair<Int, Trailer>>): List<Trailer> =
        best.values
            .sortedWith(
                compareByDescending<Pair<Int, Trailer>> { it.first }
                    .thenBy { it.second.durataSec }
            )
            .map { it.second }

    /** Le tre query di TVOSA (stesse per API e scraping). */
    private fun queriesFor(titolo: String, year: String): List<String> = listOf(
        "$titolo $year trailer italiano ufficiale",
        "$titolo $year trailer italiano",
        "$titolo $year official trailer"
    ).map { it.trim().replace(Regex("\\s+"), " ") }

    /** Durata ISO-8601 (es. "PT2M31S") → secondi; 0 se assente/non parsabile. */
    private fun parseIso8601Duration(d: String): Int {
        val m = Regex("PT(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?").find(d) ?: return 0
        val h = m.groupValues[1].toIntOrNull() ?: 0
        val min = m.groupValues[2].toIntOrNull() ?: 0
        val s = m.groupValues[3].toIntOrNull() ?: 0
        return h * 3600 + min * 60 + s
    }

    // ---------- strategia 3: scraping (fallback senza quota) ----------

    /**
     * Fallback senza chiave né quota: scraping della pagina di ricerca YouTube
     * (ytInitialData). Stesso scoring dell'API (parole distintive + bonus
     * italiano + cap ≤ 300 s), tutti i candidati dal migliore in giù.
     * Verificato dal vivo il 13/12/2026: trova gli STESSI videoId dell'API
     * (Slow West nRQFlVoHU2g, Resident Evil yPNLiZCApZg, Dune SWbxKwlc1Vc
     * «Trailer Ufficiale Italiano») su entrambi i layout A/B.
     */
    private fun candidatesScrape(titolo: String, anno: Int?): List<Trailer> {
        val want = distinctiveWords(titolo)
        if (want.isEmpty()) return emptyList()
        val year = anno?.toString() ?: ""
        val best = HashMap<String, Pair<Int, Trailer>>()
        for (q in queriesFor(titolo, year)) {
            val data = fetchSearchData(q) ?: continue
            for ((vid, vtitle, dur) in collectVideos(data)) {
                if (dur <= 0 || dur > MAX_DURATION_SEC) continue
                val match = distinctiveWords(vtitle).intersect(want).size
                if (match < 1) continue
                val score = match + languageBonus(vtitle)
                val prev = best[vid]
                if (prev == null || score > prev.first) {
                    best[vid] = score to Trailer(vid, vtitle, dur)
                }
            }
        }
        val list = sortCandidates(best)
        if (list.isNotEmpty()) {
            Log.d(TAG, "scrape: ${list.size} candidati per «$titolo», migliore «${list.first().titolo}»")
        } else {
            Log.w(TAG, "scrape: nessun candidato per «$titolo»")
        }
        return list
    }

    /** Scarica la pagina di ricerca estraendo il JSON ytInitialData. */
    private fun fetchSearchData(q: String): JSONObject? {
        val url = "https://www.youtube.com/results?search_query=" +
            URLEncoder.encode(q, "UTF-8") + "&hl=it&gl=IT"
        for (attempt in 0 until 2) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", DESKTOP_UA)
                    .header("Accept-Language", "it-IT,it;q=0.9,en;q=0.8")
                    .header("Cookie", "CONSENT=YES+cb; SOCS=CAI") // bypass pagina consent EU
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "scrape: HTTP ${response.code} per «$q»")
                        return null
                    }
                    val html = response.body?.string() ?: return null
                    val start = html.indexOf("ytInitialData")
                    if (start < 0) {
                        Log.w(TAG, "scrape: ytInitialData assente per «$q»")
                        return null
                    }
                    val open = html.indexOf('{', start)
                    if (open < 0) return null
                    // bilancia graffe e stringhe (il JSON contiene {, }, \ dentro le stringhe)
                    var depth = 0
                    var inStr = false
                    var esc = false
                    var end = -1
                    for (j in open until html.length) {
                        val c = html[j]
                        if (inStr) {
                            when {
                                esc -> esc = false
                                c == '\\' -> esc = true
                                c == '"' -> inStr = false
                            }
                            continue
                        }
                        when (c) {
                            '"' -> inStr = true
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    end = j
                                    break
                                }
                            }
                        }
                    }
                    if (end < 0) {
                        Log.w(TAG, "scrape: JSON troncato per «$q»")
                        return null
                    }
                    return JSONObject(html.substring(open, end + 1))
                }
            } catch (e: Exception) {
                Log.w(TAG, "scrape: errore per «$q»: ${e.message}")
                Thread.sleep(400L * (attempt + 1))
            }
        }
        return null
    }

    /**
     * Raccoglie (videoId, titolo, durata sec) dai DUE layout di ricerca
     * YouTube (A/B test per query): videoRenderer e lockupViewModel.
     * Gli shorts sono esclusi per costruzione (renderer diversi).
     */
    private fun collectVideos(data: JSONObject): List<Triple<String, String, Int>> {
        val out = ArrayList<Triple<String, String, Int>>()
        fun walk(o: Any?) {
            when (o) {
                is JSONObject -> {
                    o.optJSONObject("videoRenderer")?.let { parseVideoRenderer(it, out) }
                    o.optJSONObject("lockupViewModel")?.let { parseLockupViewModel(it, out) }
                    val it = o.keys()
                    while (it.hasNext()) walk(o.get(it.next()))
                }
                is JSONArray -> {
                    for (i in 0 until o.length()) walk(o.get(i))
                }
            }
        }
        walk(data)
        return out
    }

    /** Layout classico: videoId + title.runs + lengthText.simpleText. */
    private fun parseVideoRenderer(vr: JSONObject, out: ArrayList<Triple<String, String, Int>>) {
        val vid = vr.optString("videoId", "")
        if (vid.isEmpty()) return
        val title = jsonText(vr.optJSONObject("title"))
        val dur = parseLengthText(jsonText(vr.optJSONObject("lengthText")))
        out.add(Triple(vid, title, dur))
    }

    /** Layout nuovo: contentId + metadata.lockupMetadataViewModel.title.content
     *  + durata dal badge thumbnailBadgeViewModel.text (es. "1:37"). */
    private fun parseLockupViewModel(lv: JSONObject, out: ArrayList<Triple<String, String, Int>>) {
        var vid = lv.optString("contentId", "")
        if (vid.isEmpty()) {
            // fallback: videoId dall'URL della thumbnail (i.ytimg.com/vi/<id>/…)
            val m = Regex("/vi/([A-Za-z0-9_-]{11})").find(lv.toString())
            vid = m?.groupValues?.get(1) ?: ""
        }
        if (vid.isEmpty()) return
        val md = lv.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
        val title = md?.optJSONObject("title")?.optString("content", "") ?: ""
        var dur = 0
        fun findTime(o: Any?) {
            if (dur > 0) return
            when (o) {
                is JSONObject -> {
                    o.optJSONObject("thumbnailBadgeViewModel")?.let { badge ->
                        val p = parseLengthText(badge.optString("text", ""))
                        if (p > 0) {
                            dur = p
                            return
                        }
                    }
                    val it = o.keys()
                    while (it.hasNext()) findTime(o.get(it.next()))
                }
                is JSONArray -> {
                    for (i in 0 until o.length()) findTime(o.get(i))
                }
            }
        }
        findTime(lv)
        if (dur == 0 && md != null) {
            // seconda chance: una parte metadata a forma di orario ("1:37")
            val rows = md.optJSONObject("metadata")
                ?.optJSONObject("contentMetadataViewModel")
                ?.optJSONArray("metadataRows")
            if (rows != null) {
                outer@
                for (i in 0 until rows.length()) {
                    val parts = rows.optJSONObject(i)?.optJSONArray("metadataParts") ?: continue
                    for (k in 0 until parts.length()) {
                        val t = parts.optJSONObject(k)
                            ?.optJSONObject("text")?.optString("content", "") ?: continue
                        val p = parseLengthText(t)
                        if (p > 0) {
                            dur = p
                            break@outer
                        }
                    }
                }
            }
        }
        out.add(Triple(vid, title, dur))
    }

    /** Testo da simpleText / runs[].text / content (i formati YouTube variano). */
    private fun jsonText(o: JSONObject?): String {
        o ?: return ""
        val simple = o.optString("simpleText", "")
        if (simple.isNotEmpty()) return simple
        val runs = o.optJSONArray("runs")
        if (runs != null) {
            val sb = StringBuilder()
            for (i in 0 until runs.length()) {
                sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
            }
            return sb.toString()
        }
        return o.optString("content", "")
    }

    /** "2:33" → 153, "1:02:33" → 3753; 0 se non è un orario. */
    private fun parseLengthText(s: String?): Int {
        if (s.isNullOrBlank()) return 0
        val parts = s.split(":")
        return try {
            when (parts.size) {
                2 -> parts[0].trim().toInt() * 60 + parts[1].trim().toInt()
                3 -> parts[0].trim().toInt() * 3600 +
                    parts[1].trim().toInt() * 60 + parts[2].trim().toInt()
                else -> 0
            }
        } catch (e: NumberFormatException) {
            0
        }
    }
}