package com.tvosatrailer

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tvosatrailer.data.JwTitle
import com.tvosatrailer.data.TmdbHit
import com.tvosatrailer.data.Trailer
import com.tvosatrailer.data.TrailerPrefs
import com.tvosatrailer.data.Watchlist
import com.tvosatrailer.data.justwatch.JustWatchClient
import com.tvosatrailer.data.tmdb.TmdbClient
import com.tvosatrailer.data.youtube.YouTubeClient
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * T7 — "Filtri" (sostituisce la ricerca libera, che su TV non serve a molto):
 * lista di scelte per TIPO (film/serie/entrambi) → GENERI (multi-selezione ✓,
 * con icona emoji per genere) → ANNI (multi-selezione ✓, schema 2027-2029 ·
 * 2026 · 2020-2025 · quinquennali fino al 1970 · 1949-1969 · fino al 1949)
 * → risultati per popolarità JustWatch nei filtri, con SCROLL INFINITO.
 * Nei passi GENERI/ANNI il tasto DX = «Avanti» (senza dover scorrere fino
 * al pulsante in fondo — richiesta utente 13/12 notte).
 * (+100 per ogni intervallo selezionato quando il focus arriva in fondo).
 *
 * Il progresso è salvato PER RICERCA: i titoli già avviati con questo filtro
 * (tipo+generi+anni) non riappaiono se si riapre la stessa ricerca
 * (SharedPreferences "tvosa", chiave seen_f_<firma>).
 *
 * OK su un risultato = trailer con la stessa catena del nastro (ENDED →
 * successivo, SX → precedente, GIÙ = trailerAlternativo per lo stesso
 * titolo, SU = dove vedere); BACK = passo precedente.
 * Cap sui salti consecutivi senza trailer (MAX_SKIPS) e stop sugli errori:
 * niente cascate infinite di ricerche.
 */
class FilterActivity : Activity() {

    private val jw = JustWatchClient()
    private val tmdb = TmdbClient(BuildConfig.TMDB_API_KEY)
    private val yt = YouTubeClient(BuildConfig.YOUTUBE_API_KEY, BuildConfig.YOUTUBE_API_KEY2)

    private enum class Step { TIPO, GENERI, ANNI, RISULTATI, LISTA }

    private lateinit var steps: Map<Step, View>
    private lateinit var loading: TextView
    private lateinit var risTitle: TextView
    private lateinit var risRecycler: RecyclerView
    private lateinit var adapter: TitleAdapter

    private var step = Step.TIPO
    private var tipo: String? = null
    private val generiScelti = linkedSetOf<String>()
    private val anniScelti = linkedSetOf<String>() // etichette dei bucket quinquennali (✓ multi)
    private var risultati: List<JwTitle> = emptyList()
    private var index = 0
    private var busy = false
    private var cursors: List<String?> = emptyList() // un cursore per intervallo anni ("" = esaurito)
    private var useTmdb = false // A1: questo filtro pesca da TMDB (generi/anni coperti)?
    private var tmdbPages: List<Int?> = emptyList() // A1: pagina TMDB per intervallo (EXHAUSTED = fine)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val matchSem = Semaphore(6) // abbinamenti JustWatch paralleli (evita 429)
    private var loadingMore = false
    private var filterSig = ""
    private var skips = 0 // salti consecutivi senza trailer (cap: MAX_SKIPS)
    private val seenFilter = mutableSetOf<String>()

    /** A — annulla il lancio trailer in volo al cambio di step (14/12):
     *  showStep lo incrementa; playFrom/playFromList lo ricontrollano prima
     *  di lanciare il player (GIÙ/BACK durante la ricerca = annulla). */
    private var playGen = 0

    /** C — l'ultimo lancio ha usato un trailer «ricordato» (fallback del
     *  trailer morto: si rimuove e si cerca di nuovo). */
    private var lastFromSaved = false

    /** 5 — modalità «rivedere i già visti?» a fine filtri: true = i risultati
     *  includono i titoli già visti con questo filtro. */
    private var rivediVisti = false
    private lateinit var rivediOverlay: View
    private lateinit var rivediText: TextView
    private lateinit var rivediNo: Button

    // «La mia lista» (richiesta utente 14/12): i titoli salvati da «Dove
    // vedere» con «Guarda dopo»/«Segna» — una sola watchlist, aperta da
    // una diramazione del passo TIPO per rigiocarne i trailer.
    private val prefs by lazy { getSharedPreferences("tvosa", MODE_PRIVATE) }
    private lateinit var listaRecycler: RecyclerView
    private lateinit var listaAdapter: TitleAdapter
    private lateinit var listaEmpty: TextView
    private var listaTitoli: List<JwTitle> = emptyList()
    private var listaIndex = 0
    private var miaListaBtn: Button? = null
    private lateinit var listaRimuovi: Button
    private var listaFocusedPos = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_filter)

        loading = findViewById(R.id.filter_loading)
        risTitle = findViewById(R.id.ris_title)
        risRecycler = findViewById(R.id.ris_recycler)
        risRecycler.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        adapter = TitleAdapter { pos -> playFrom(pos) }
        risRecycler.adapter = adapter
        listaEmpty = findViewById(R.id.lista_vuota)
        listaRecycler = findViewById(R.id.lista_recycler)
        listaRecycler.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        listaAdapter = TitleAdapter { pos -> playFromList(pos) }
        listaRecycler.adapter = listaAdapter
        listaRimuovi = findViewById(R.id.lista_rimuovi)
        listaRimuovi.setOnClickListener { rimuoviFocused() }
        // Traccia la card in focus (serve a «Rimuovi»): il listener globale
        // aggiorna la posizione quando il focus è una card del recycler.
        window.decorView.viewTreeObserver.addOnGlobalFocusChangeListener { _, newFocus ->
            if (newFocus != null && newFocus.parent === listaRecycler) {
                val p = listaRecycler.getChildAdapterPosition(newFocus)
                if (p >= 0) listaFocusedPos = p
            }
        }
        // Scroll infinito: quando il focus arriva in fondo al nastro,
        // carica un'altra pagina (per ogni intervallo di anni selezionato).
        risRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                val count = rv.adapter?.itemCount ?: return
                if (lm.findLastVisibleItemPosition() >= count - 6) loadNextPage()
            }
        })

        steps = mapOf(
            Step.TIPO to findViewById(R.id.step_tipo),
            Step.GENERI to findViewById(R.id.step_generi),
            Step.ANNI to findViewById(R.id.step_anni),
            Step.RISULTATI to findViewById(R.id.step_risultati),
            Step.LISTA to findViewById(R.id.step_lista)
        )

        buildTipo()
        buildGeneri()
        buildAnni()
        findViewById<Button>(R.id.generi_avanti).setOnClickListener { showStep(Step.ANNI) }
        findViewById<Button>(R.id.anni_avanti).setOnClickListener { loadResults() }
        // 5 — overlay «rivedere i già visti?»: scelta a fine filtri, prima
        // del caricamento (solo se il filtro ha titoli già visti).
        rivediOverlay = findViewById(R.id.filter_rivedi)
        rivediText = findViewById(R.id.rivedi_text)
        rivediNo = findViewById(R.id.rivedi_no)
        findViewById<Button>(R.id.rivedi_no).setOnClickListener {
            rivediVisti = false
            startLoadAfterRivedi()
        }
        findViewById<Button>(R.id.rivedi_si).setOnClickListener {
            rivediVisti = true
            startLoadAfterRivedi()
        }
        showStep(Step.TIPO)
    }

    override fun onDestroy() {
        scope.cancel() // interrompe le coroutine TMDB in volo
        super.onDestroy()
    }

    /** Tasto DX nei passi GENERI/ANNI = «Avanti»: evita di dover scorrere
     *  tutta la lista fino al pulsante in fondo (richiesta utente 13/12
     *  notte). Tasto GIÙ nei RISULTATI = torna ai filtri (stesso modello
     *  mentale del nastro, dove GIÙ apre i filtri — richiesta utente 14/12:
     *  «non riesco a tornare ai filtri»). Negli altri passi DX resta la
     *  navigazione normale (nel nastro dei risultati = card successiva). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> when (step) {
                    Step.GENERI -> {
                        findViewById<Button>(R.id.generi_avanti).performClick()
                        return true
                    }
                    Step.ANNI -> {
                        findViewById<Button>(R.id.anni_avanti).performClick()
                        return true
                    }
                    else -> {}
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> when (step) {
                    Step.RISULTATI -> {
                        Log.d(TAG, "Tasto GIÙ: risultati → filtri")
                        showStep(Step.ANNI)
                        return true
                    }
                    Step.LISTA -> {
                        // GIÙ dalle card → bottone «Rimuovi»; di nuovo GIÙ
                        // (o BACK) → passo TIPO.
                        if (listaTitoli.isNotEmpty() && !listaRimuovi.hasFocus()) {
                            listaRimuovi.requestFocus()
                        } else {
                            showStep(Step.TIPO)
                        }
                        return true
                    }
                    else -> {}
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------- navigazione tra passi ----------

    private fun showStep(s: Step) {
        step = s
        playGen++ // A: ogni cambio di step annulla lanci trailer in volo
        for ((k, v) in steps) {
            v.visibility = if (k == s) View.VISIBLE else View.GONE
        }
        loading.visibility = View.GONE
        rivediOverlay.visibility = View.GONE
        when (s) {
            Step.TIPO -> {
                miaListaBtn?.text = miaListaLabel() // conteggio aggiornato
                focusFirst(R.id.tipo_list)
            }
            Step.GENERI -> focusFirst(R.id.generi_list)
            Step.ANNI -> focusFirst(R.id.anni_list)
            Step.RISULTATI -> risRecycler.post {
                risRecycler.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
            Step.LISTA -> listaRecycler.post {
                if (listaTitoli.isNotEmpty()) {
                    listaRecycler.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
        }
    }

    private fun focusFirst(boxId: Int) {
        val box = findViewById<LinearLayout>(boxId)
        box.post {
            if (box.childCount > 0) box.getChildAt(0).requestFocus()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when (step) {
            Step.RISULTATI -> showStep(Step.ANNI)
            Step.LISTA -> showStep(Step.TIPO)
            Step.ANNI -> showStep(Step.GENERI)
            Step.GENERI -> showStep(Step.TIPO)
            Step.TIPO -> super.onBackPressed()
        }
    }

    // ---------- passo 1: tipo ----------

    private fun buildTipo() {
        val box = findViewById<LinearLayout>(R.id.tipo_list)
        box.addView(choiceButton("Film") { tipo = "film"; showStep(Step.GENERI) })
        box.addView(choiceButton("Serie") { tipo = "serie"; showStep(Step.GENERI) })
        box.addView(choiceButton("Film e serie") { tipo = null; showStep(Step.GENERI) })
        val lista = choiceButton(miaListaLabel()) { openLista() }
        (lista.layoutParams as LinearLayout.LayoutParams).topMargin = 40
        miaListaBtn = lista
        box.addView(lista)
    }

    /** Etichetta del bottone «La mia lista» col conteggio corrente. */
    private fun miaListaLabel(): String {
        val n = Watchlist.load(prefs).size
        return "⭐ ${getString(R.string.mia_lista)} ($n)"
    }

    // ---------- passo 2: generi (multi-selezione) ----------

    private fun buildGeneri() {
        val box = findViewById<LinearLayout>(R.id.generi_list)
        box.addView(choiceButton("Tutti i generi (nessun filtro)") {
            generiScelti.clear()
            refreshGeneri(box)
        })
        for (g in GENERI_UI) {
            val b = choiceButton(genereLabel(g)) {
                if (!generiScelti.remove(g)) generiScelti.add(g)
                refreshGeneri(box)
            }
            b.tag = g // chiave senza icona: il ✓ si riapplica dal tag, non dal testo
            box.addView(b)
        }
    }

    /** "💥 Azione": icona (emoji) + etichetta capitalize. */
    private fun genereLabel(g: String) =
        "${GENERE_ICONE[g] ?: ""} ${g.replaceFirstChar { it.uppercase() }}"

    private fun refreshGeneri(box: LinearLayout) {
        for (i in 0 until box.childCount) {
            val b = box.getChildAt(i) as? Button ?: continue
            val key = b.tag as? String ?: continue // voce reset: testo statico
            b.text = if (key in generiScelti) "✓ ${genereLabel(key)}" else genereLabel(key)
        }
    }

    // ---------- passo 3: anni (multi-selezione, bucket di 5 anni) ----------

    private fun buildAnni() {
        val box = findViewById<LinearLayout>(R.id.anni_list)
        box.addView(choiceButton("Tutti gli anni (nessun filtro)") {
            anniScelti.clear()
            refreshAnni(box)
        })
        for ((label, _) in ANNI_RANGES) {
            box.addView(choiceButton(label) {
                if (!anniScelti.remove(label)) anniScelti.add(label)
                refreshAnni(box)
            })
        }
    }

    private fun refreshAnni(box: LinearLayout) {
        for (i in 0 until box.childCount) {
            val b = box.getChildAt(i) as? Button ?: continue
            val raw = b.text.toString().removePrefix("✓ ")
            b.text = if (raw in anniScelti) "✓ $raw" else raw
        }
    }

    // ---------- la mia lista (diramazione dal passo TIPO) ----------

    /** «La mia lista» (richiesta utente 14/12): i titoli salvati da «Dove
     *  vedere» con «Guarda dopo» o «Segna» (una sola watchlist). OK su un
     *  titolo = trailer (stessa cascata del nastro); ENDED → successivo. */
    private fun openLista() {
        listaTitoli = Watchlist.load(prefs).map {
            JwTitle(
                id = it.id,
                objectId = it.id,
                objectType = "MOVIE", // irrilevante qui: servono id/titolo/anno
                titolo = it.titolo,
                anno = it.anno
            )
        }
        val vuota = listaTitoli.isEmpty()
        listaEmpty.visibility = if (vuota) View.VISIBLE else View.GONE
        listaRecycler.visibility = if (vuota) View.GONE else View.VISIBLE
        listaRimuovi.visibility = if (vuota) View.GONE else View.VISIBLE
        listaFocusedPos = 0
        listaAdapter.submit(listaTitoli)
        Log.d(TAG, "La mia lista: ${listaTitoli.size} titoli")
        showStep(Step.LISTA)
    }

    /** «Rimuovi» (richiesta utente 14/12): cancella la card in focus dalla
     *  watchlist (una sola voce per id) e rinfresca il passo. */
    private fun rimuoviFocused() {
        val pos = listaFocusedPos
        if (pos < 0 || pos >= listaTitoli.size) return
        val t = listaTitoli[pos]
        Watchlist.remove(prefs, t.id)
        listaTitoli = listaTitoli.filterIndexed { i, _ -> i != pos }
        listaAdapter.submit(listaTitoli)
        val vuota = listaTitoli.isEmpty()
        listaEmpty.visibility = if (vuota) View.VISIBLE else View.GONE
        listaRimuovi.visibility = if (vuota) View.GONE else View.VISIBLE
        Toast.makeText(this, getString(R.string.lista_rimosso, t.titolo), Toast.LENGTH_SHORT).show()
        Log.d(TAG, "Rimuovi dalla lista: ${t.titolo}")
        if (!vuota) {
            val nuovo = pos.coerceAtMost(listaTitoli.size - 1)
            listaRecycler.post {
                listaRecycler.findViewHolderForAdapterPosition(nuovo)?.itemView?.requestFocus()
            }
        }
    }

    /** Trailer dell-esimo titolo della mia lista; fine lista → toast e
     *  ritorno al passo lista (niente cap sui salti: lista piccola e
     *  scelta esplicita dell'utente). */
    private fun playFromList(i: Int, backward: Boolean = false) {
        if (busy) return
        if (i >= listaTitoli.size) {
            Toast.makeText(this, getString(R.string.lista_fine), Toast.LENGTH_SHORT).show()
            showStep(Step.LISTA)
            return
        }
        if (i < 0) {
            showStep(Step.LISTA)
            return
        }
        busy = true
        val gen = playGen // A: cambio di step durante la ricerca = annulla
        listaIndex = i
        val t = listaTitoli[i]
        loading.visibility = View.VISIBLE
        loading.text = getString(R.string.status_cerco, t.titolo)
        Thread {
            try {
                val saved = TrailerPrefs.get(this, t.titolo, t.anno)
                val trailer = if (saved != null) Trailer(saved, t.titolo, 0)
                else yt.findTrailer(t.titolo, t.anno)
                runOnUiThread {
                    busy = false
                    loading.visibility = View.GONE
                    if (gen != playGen || isFinishing) {
                        Log.d(TAG, "playFromList annullato per ${t.titolo}")
                        return@runOnUiThread
                    }
                    if (trailer == null) {
                        Log.w(TAG, "Nessun trailer per ${t.titolo} (mia lista)")
                        Toast.makeText(
                            this,
                            getString(R.string.status_nessun_trailer, t.titolo),
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        lastFromSaved = saved != null
                        Log.d(
                            TAG,
                            "Trailer ${t.titolo}: ${trailer.videoId} (mia lista)" +
                                if (saved != null) " (ricordato)" else ""
                        )
                        startActivityForResult(
                            Intent(this, PlayerActivity::class.java)
                                .putExtra(PlayerActivity.EXTRA_VIDEO_ID, trailer.videoId)
                                .putExtra(PlayerActivity.EXTRA_JW_ID, t.id)
                                .putExtra(PlayerActivity.EXTRA_TITOLO, t.titolo)
                                .putExtra(PlayerActivity.EXTRA_ANNO, t.anno),
                            REQ_PLAY_LISTA
                        )
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    loading.visibility = View.GONE
                    if (gen != playGen || isFinishing) return@runOnUiThread
                    Log.w(TAG, "playFromList ${t.titolo} (mia lista): ${e.message}")
                    Toast.makeText(
                        this,
                        getString(R.string.errore_trailer_trovare, e.message ?: "sconosciuto"),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    // ---------- passo 4: risultati ----------

    /** Un filtro JustWatch per intervallo di anni selezionato (OR tra i
     *  bucket); nessuno selezionato → tutti gli anni (filtro senza releaseYear). */
    private fun yearFilters(): List<JSONObject> {
        val ranges: List<String?> =
            if (anniScelti.isEmpty()) listOf(null)
            else anniScelti.map { ANNI_RANGES.toMap()[it] }
        return ranges.map { jw.baseFilter(tipo, generiScelti.toList(), it) }
    }

    /** Filtro «giallo» (richiesta utente 14/12): JustWatch IT non ha il
     *  genere «mystery» (probe 14/12: codici mys/mystery/… invalidi), quindi
     *  «giallo» mappa su crm+trl — ma crime/thriller si sovrappongono molto
     *  all'azione (sotto «giallo» comparivano The Batman, Ballerina…).
     *  JustWatch non permette di escludere generi via API (notGenres/
     *  excludedGenres → 422), quindi i titoli tag «act» si scartano a client.
     *  Disattivata se l'utente ha scelto esplicitamente azione/avventura. */
    private fun escludeAzione(): Boolean =
        generiScelti.contains("giallo") &&
            !generiScelti.contains("azione") &&
            !generiScelti.contains("avventura")

    // ---------- A1: seam TMDB (passo generi/anni) ----------

    /** Intervalli anni risolti "min-max" (null = tutti) per TMDB. */
    private fun tmdbYearRanges(): List<String?> =
        if (anniScelti.isEmpty()) listOf(null)
        else anniScelti.map { ANNI_RANGES.toMap()[it] }

    /** Questo filtro va pescato da TMDB? (generi coperti + chiave presente).
     *  Falso se un genere scelto manca per il tipo (Q6=A → fallback JustWatch). */
    private fun usaTmdb(): Boolean =
        BuildConfig.TMDB_API_KEY.isNotEmpty() &&
            TmdbClient.supports(tipo, generiScelti.toList())

    /** Abbinamento TMDB → nodo JustWatch (searchTitles filtrata per tipo).
     *  Ritorna il JwTitle con tmdbSeen; senza match, id="" (Q4=A: il titolo si
     *  mostra comunque, «dove vedere: non trovato»). */
    private fun matchHit(hit: TmdbHit): JwTitle {
        val seen = "tmdb:${hit.id}"
        val wantObj = if (hit.serie) "SHOW" else "MOVIE"
        val all = runCatching { jw.searchTitles(hit.titolo, 8) }.getOrNull() ?: emptyList()
        val sameType = all.filter { it.objectType.equals(wantObj, ignoreCase = true) }
        val pool = if (sameType.isNotEmpty()) sameType else all
        val best = TmdbClient.pickBest(hit, pool)
        return if (best != null) {
            best.copy(tmdbSeen = seen)
        } else {
            JwTitle(
                id = "", objectId = "", objectType = wantObj,
                titolo = hit.titolo, anno = hit.anno,
                generi = emptyList(), tmdbSeen = seen
            )
        }
    }

    /** Abbinamento parallelo (semaphore: evita 429 JustWatch). */
    private suspend fun matchAll(hits: List<TmdbHit>): List<JwTitle> =
        coroutineScope {
            hits.map { hit ->
                async(Dispatchers.IO) { matchSem.withPermit { matchHit(hit) } }
            }.awaitAll()
        }

    /** Pagine TMDB (saltando i visti) → (titoli abbinati, nuove pagine).
     *  Prima pagina e scroll infinito usano la stessa routine. */
    private suspend fun tmdbFetchFresh(
        ranges: List<String?>,
        start: List<Int?>
    ): Pair<List<JwTitle>, List<Int?>> {
        val generi = generiScelti.toList()
        val fresh = mutableListOf<JwTitle>()
        var pages = start
        var guard = 0
        while (fresh.isEmpty() && pages.any { it != TmdbClient.EXHAUSTED } && guard < 10) {
            val (hits, newPages) = tmdb.discoverMulti(tipo, generi, ranges, pages)
            pages = newPages
            guard++
            val freshHits = hits.filter { rivediVisti || "tmdb:${it.id}" !in seenFilter }
            if (freshHits.isEmpty()) continue
            fresh.addAll(matchAll(freshHits))
        }
        return fresh to pages
    }

    /** Caricamento risultati via TMDB (coroutine su IO). */
    private fun loadResultsTmdb() {
        val ranges = tmdbYearRanges()
        scope.launch(Dispatchers.IO) {
            try {
                val (fresh, pages) = tmdbFetchFresh(ranges, ranges.map { null })
                tmdbPages = pages
                withContext(Dispatchers.Main) {
                    showResults(fresh, pages.any { it != TmdbClient.EXHAUSTED })
                }
            } catch (e: Exception) {
                // Q3=A: TMDB giù → fallback JustWatch + toast (l'app non si blocca)
                Log.w(TAG, "TMDB errore, fallback JustWatch: ${e.message}")
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@FilterActivity,
                        getString(R.string.filter_fallback_tmdb),
                        Toast.LENGTH_LONG
                    ).show()
                    useTmdb = false
                    loadResultsJustWatch()
                }
            }
        }
    }

    /** Scroll infinito via TMDB: un'altra pagina + append in coda. */
    private fun loadNextPageTmdb() {
        loadingMore = true
        val ranges = tmdbYearRanges()
        scope.launch(Dispatchers.IO) {
            val fresh = mutableListOf<JwTitle>()
            var pages = tmdbPages
            try {
                val (nf, newPages) = tmdbFetchFresh(ranges, pages)
                fresh.addAll(nf)
                pages = newPages
            } catch (e: Exception) {
                Log.w(TAG, "Scroll TMDB errore: ${e.message}")
                pages = pages.map { TmdbClient.EXHAUSTED }
            }
            tmdbPages = pages
            withContext(Dispatchers.Main) {
                loadingMore = false
                if (fresh.isNotEmpty()) {
                    risultati = risultati + fresh
                    adapter.append(fresh)
                    updateRisTitle(plus = pages.any { it != TmdbClient.EXHAUSTED })
                    Log.d(TAG, "Scroll TMDB: +${fresh.size} → ${risultati.size}")
                }
            }
        }
    }

    /** Display comune dei risultati (chiamare sul thread UI). */
    private fun showResults(fresh: List<JwTitle>, hasMore: Boolean) {
        busy = false
        loading.visibility = View.GONE
        risultati = fresh
        index = 0
        adapter.submit(fresh)
        updateRisTitle(plus = hasMore)
        if (fresh.isEmpty() && !hasMore) {
            risTitle.text = getString(R.string.filter_esaurito)
        }
        Log.d(
            TAG,
            "Filtri: tipo=${tipo ?: "entrambi"} generi=${generiLabel()} " +
                "anni=${anniLabel()} → ${fresh.size} nuovi (hasMore=$hasMore, " +
                "visti=${seenFilter.size}, tmdb=$useTmdb)"
        )
        risRecycler.scrollToPosition(0)
        risRecycler.post {
            risRecycler.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }
    }

    /** Errore comune dei risultati (chiamare sul thread UI). */
    private fun showError(e: Exception) {
        busy = false
        loading.visibility = View.GONE
        risTitle.text = getString(R.string.filter_errore, e.message ?: "sconosciuto")
        Log.w(TAG, "Filtri errore: ${e.message}")
    }

    /** Risultati per la combinazione scelta. Q3=A: TMDB giù → fallback
     *  JustWatch (con toast) — lo schermo non resta mai vuoto.
     *  5 (14/12): se il filtro ha titoli già visti, PRIMA del caricamento
     *  chiede «rivederli?» — No = salta tutti i visti, Sì = li include. */
    private fun loadResults() {
        if (busy) return
        busy = true
        rivediVisti = false // scelta nuova a ogni selezione filtri
        showStep(Step.RISULTATI)
        risTitle.text = ""
        adapter.submit(emptyList())
        filterSig = buildSig()
        skips = 0
        seenFilter.clear()
        seenFilter.addAll(
            getSharedPreferences("tvosa", MODE_PRIVATE)
                .getStringSet("seen_f_$filterSig", emptySet()) ?: emptySet()
        )
        useTmdb = usaTmdb()
        tmdbPages = emptyList()
        if (seenFilter.isNotEmpty()) {
            // 5 — chiede: rivedere o solo nuovi? Il caricamento parte solo
            // dopo la scelta (fino allora i risultati restano vuoti).
            busy = false
            loading.visibility = View.GONE
            rivediText.text = getString(R.string.filter_rivedi_q, seenFilter.size)
            rivediOverlay.visibility = View.VISIBLE
            rivediOverlay.post { rivediNo.requestFocus() }
            Log.d(TAG, "Filtri: visti=${seenFilter.size} → chiedo rivedere?")
            return
        }
        loading.visibility = View.VISIBLE
        loading.text = getString(R.string.filter_carico)
        startLoad()
    }

    /** Avvia il caricamento vero e proprio dopo la scelta «rivedere» (5). */
    private fun startLoadAfterRivedi() {
        rivediOverlay.visibility = View.GONE
        if (busy) return
        busy = true
        loading.visibility = View.VISIBLE
        loading.text = getString(R.string.filter_carico)
        startLoad()
    }

    private fun startLoad() {
        if (useTmdb) loadResultsTmdb() else loadResultsJustWatch()
    }

    /** Percorso JustWatch (invariato): una query per intervallo anni, titoli già
     *  visti saltati, «giallo» senza action pura (escludeAzione). */
    private fun loadResultsJustWatch() {
        val filters = yearFilters()
        Thread {
            try {
                val fresh = mutableListOf<JwTitle>()
                var afters: List<String?> = filters.map { null }
                var guard = 0
                while (fresh.isEmpty() && afters.any { it != "" } && guard < 10) {
                    val (page, next) = jw.titlesPageMulti(filters, afters)
                    afters = next
                    guard++
                    val nf = page.filter { (rivediVisti || it.id !in seenFilter) && (!escludeAzione() || !it.generi.contains("act")) }
                    if (nf.isNotEmpty()) fresh.addAll(nf)
                }
                cursors = afters
                runOnUiThread { showResults(fresh, afters.any { it != "" }) }
            } catch (e: Exception) {
                runOnUiThread { showError(e) }
            }
        }.start()
    }

    /** Scroll infinito: un'altra pagina quando il focus arriva in fondo al
     *  nastro. Rama TMDB o JustWatch secondo come è stata caricata la prima
     *  pagina (useTmdb). */
    private fun loadNextPage() {
        if (busy || loadingMore) return
        if (useTmdb) {
            if (tmdbPages.all { it == TmdbClient.EXHAUSTED }) return
            loadNextPageTmdb()
        } else {
            if (cursors.all { it == "" }) return
            loadNextPageJustWatch()
        }
    }

    /** Scroll infinito JustWatch (invariato). */
    private fun loadNextPageJustWatch() {
        loadingMore = true
        val filters = yearFilters()
        Thread {
            val fresh = mutableListOf<JwTitle>()
            var afters = cursors
            var guard = 0
            while (fresh.isEmpty() && afters.any { it != "" } && guard < 10) {
                try {
                    val (page, next) = jw.titlesPageMulti(filters, afters)
                    afters = next
                    guard++
                    val nf = page.filter { (rivediVisti || it.id !in seenFilter) && (!escludeAzione() || !it.generi.contains("act")) }
                    if (nf.isNotEmpty()) fresh.addAll(nf)
                } catch (e: Exception) {
                    Log.w(TAG, "Scroll infinito errore: ${e.message}")
                    afters = afters.map { "" }
                }
            }
            runOnUiThread {
                loadingMore = false
                cursors = afters
                if (fresh.isNotEmpty()) {
                    risultati = risultati + fresh
                    adapter.append(fresh)
                    updateRisTitle(plus = afters.any { it != "" })
                    Log.d(
                        TAG,
                        "Scroll infinito: +${fresh.size} → ${risultati.size} " +
                            "(cursor=${afters.any { it != "" }})"
                    )
                } else {
                    Log.d(TAG, "Scroll infinito: nient'altro (cursor=${afters.any { it != "" }})")
                }
            }
        }.start()
    }

    /** Progresso per-filtro: i titoli avviati non riappaiono in questa
     *  ricerca. Chiavi UNIFICATE (14/12): i titoli matchati da TMDB vengono
     *  salvati con ENTRAMBE le chiavi ("tmdb:<id>" E l'id nodo JustWatch) —
     *  così sono saltati su entrambi i percorsi (TMDB e fallback JustWatch),
     *  anche se il percorso cambia tra esecuzioni dello stesso filtro. */
    private fun markSeenFilter(t: JwTitle) {
        val keys = listOfNotNull(t.tmdbSeen, t.id.takeIf { it.isNotEmpty() })
        if (keys.isEmpty()) return
        seenFilter.addAll(keys)
        getSharedPreferences("tvosa", MODE_PRIVATE).edit()
            .putStringSet("seen_f_$filterSig", seenFilter.toSet())
            .apply()
    }

    /** Firma stabile della ricerca corrente (chiave del progresso salvato). */
    private fun buildSig(): String =
        "${tipo ?: "entrambi"}|${generiScelti.sorted().joinToString(",")}|${anniScelti.sorted().joinToString(",")}"

    private fun generiLabel() =
        generiScelti.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "tutti i generi"

    private fun anniLabel() =
        if (anniScelti.isEmpty()) "tutti gli anni" else anniScelti.sorted().joinToString(", ")

    private fun updateRisTitle(plus: Boolean) {
        val n = risultati.size
        val g = generiLabel()
        val a = anniLabel()
        risTitle.text = if (plus) {
            getString(R.string.filter_risultati_piu, n, g, a)
        } else {
            getString(R.string.filter_risultati, n, g, a)
        }
    }

    /** Trailer dell-esimo risultato; se manca il trailer salta in
     *  direzione richiesta, ma con il cap MAX_SKIPS: troppi salti di
     *  fila → torna ai risultati invece di cascata su tutta la lista. */
    private fun playFrom(i: Int, backward: Boolean = false) {
        if (busy) return
        if (i >= risultati.size || i < 0) {
            showStep(Step.RISULTATI)
            return
        }
        if (skips >= MAX_SKIPS) {
            skips = 0
            Toast.makeText(this, getString(R.string.troppi_senza_trailer), Toast.LENGTH_LONG).show()
            Log.w(TAG, "Troppi salti consecutivi ($MAX_SKIPS) → ai risultati")
            showStep(Step.RISULTATI)
            return
        }
        busy = true
        val gen = playGen // A: cambio di step durante la ricerca = annulla
        index = i
        val t = risultati[i]
        loading.visibility = View.VISIBLE
        loading.text = getString(R.string.status_cerco, t.titolo)
        Thread {
            try {
                // C — trailer «ricordato» (richiesta utente 14/12): se il
                // titolo ha già un trailer salvato (l'ultimo visto davvero,
                // alternative GIÙ comprese) si rilancia subito, senza cercare
                // su YouTube.
                val saved = TrailerPrefs.get(this, t.titolo, t.anno)
                val trailer = if (saved != null) Trailer(saved, t.titolo, 0)
                else yt.findTrailer(t.titolo, t.anno)
                runOnUiThread {
                    busy = false
                    loading.visibility = View.GONE
                    if (gen != playGen || isFinishing) {
                        Log.d(TAG, "playFrom annullato (cambio step) per ${t.titolo}")
                        return@runOnUiThread
                    }
                    if (trailer == null) {
                        skips++
                        Log.w(
                            TAG,
                            "Nessun trailer per ${t.titolo} → " +
                                "${if (backward) "precedente" else "successivo"}"
                        )
                        playFrom(if (backward) i - 1 else i + 1, backward)
                    } else {
                        skips = 0
                        lastFromSaved = saved != null
                        Log.d(
                            TAG,
                            "Trailer ${t.titolo}: ${trailer.videoId}" +
                                if (saved != null) " (ricordato)" else ""
                        )
                        markSeenFilter(t)
                        startActivityForResult(
                            Intent(this, PlayerActivity::class.java)
                                .putExtra(PlayerActivity.EXTRA_VIDEO_ID, trailer.videoId)
                                .putExtra(PlayerActivity.EXTRA_JW_ID, t.id)
                                .putExtra(PlayerActivity.EXTRA_TITOLO, t.titolo)
                                .putExtra(PlayerActivity.EXTRA_ANNO, t.anno),
                            REQ_PLAY
                        )
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    loading.visibility = View.GONE
                    if (gen != playGen || isFinishing) return@runOnUiThread
                    Log.w(TAG, "playFrom ${t.titolo}: ${e.message}")
                    Toast.makeText(
                        this,
                        getString(R.string.errore_trailer_trovare, e.message ?: "sconosciuto"),
                        Toast.LENGTH_LONG
                    ).show()
                    showStep(Step.RISULTATI)
                }
            }
        }.start()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PLAY && resultCode == Activity.RESULT_OK) {
            val ended = data?.getBooleanExtra(PlayerActivity.EXTRA_ENDED, false) ?: false
            val backward = data?.getBooleanExtra(PlayerActivity.EXTRA_PREV, false) ?: false
            val errCode = data?.getIntExtra(PlayerActivity.EXTRA_ERROR_CODE, 0) ?: 0
            // I trailerAlternativi scelti col tasto GIÙ restano DENTRO il
            // player (cambio video in posto, senza setResult): qui arrivano
            // ENDED (successivo), PREV (precedente col SX) ed ERROR (non
            // riproducibile — fix 14/12: prima era ignorato → dead end).
            when {
                ended && !backward -> playFrom(index + 1, backward = false)
                backward -> playFrom(index - 1, backward = true)
                errCode != 0 -> onPlayerError()
            }
        } else if (requestCode == REQ_PLAY_LISTA && resultCode == Activity.RESULT_OK) {
            val ended = data?.getBooleanExtra(PlayerActivity.EXTRA_ENDED, false) ?: false
            val backward = data?.getBooleanExtra(PlayerActivity.EXTRA_PREV, false) ?: false
            val errCode = data?.getIntExtra(PlayerActivity.EXTRA_ERROR_CODE, 0) ?: 0
            when {
                ended && !backward -> playFromList(listaIndex + 1)
                backward -> playFromList(listaIndex - 1, backward = true)
                errCode != 0 -> {
                    val t = listaTitoli.getOrNull(listaIndex)
                    if (lastFromSaved && t != null) {
                        // C — il trailer ricordato era morto: rimuovo e cerco.
                        Log.w(TAG, "Trailer ricordato morto (mia lista) → nuova ricerca")
                        TrailerPrefs.remove(this, t.titolo, t.anno)
                        lastFromSaved = false
                        playFromList(listaIndex)
                    } else {
                        Log.w(TAG, "Mia lista: trailer ${t?.titolo} non riproducibile (YT $errCode)")
                        Toast.makeText(
                            this,
                            getString(R.string.trailer_non_riproducibile, errCode),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    /** B — errore del player sui risultati (fix 14/12: prima era ignorato →
     *  «schermo nero e non succede nulla»). Trailer ricordato: lo rimuovo e
     *  cerco di nuovo STESSO titolo; altrimenti salto al successivo con cap
     *  MAX_SKIPS (come i trailer mancanti). */
    private fun onPlayerError() {
        val t = risultati.getOrNull(index)
        if (lastFromSaved && t != null) {
            Log.w(TAG, "Trailer ricordato morto per ${t.titolo} → nuova ricerca")
            TrailerPrefs.remove(this, t.titolo, t.anno)
            lastFromSaved = false
            playFrom(index, backward = false)
        } else {
            skips++
            if (skips >= MAX_SKIPS) {
                skips = 0
                Toast.makeText(
                    this, getString(R.string.troppi_senza_trailer), Toast.LENGTH_LONG
                ).show()
                showStep(Step.RISULTATI)
            } else {
                Log.w(TAG, "Trailer non riproducibile (errore YT) → successivo")
                playFrom(index + 1, backward = false)
            }
        }
    }

    /** Bottone lista con il look delle card del nastro (stesso stile delle
     *  piattaforme in DoveVedereActivity): focus = bordo blu, non scale. */
    private fun choiceButton(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.textSize = 18f
        b.setPadding(32, 28, 32, 28)
        b.setBackgroundResource(R.drawable.card_bg)
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lp.bottomMargin = 12
        b.layoutParams = lp
        b.setOnClickListener { onClick() }
        return b
    }

    companion object {
        private const val TAG = "TvosaTrailer"
        private const val REQ_PLAY = 201
        private const val REQ_PLAY_LISTA = 202
        private const val MAX_SKIPS = 4 // cap salti consecutivi (anti-cascata)

        /** Generi mostrati (etichette italiane; baseFilter le mappa in GENRES). */
        private val GENERI_UI = listOf(
            "azione", "avventura", "commedia", "dramma", "thriller", "giallo",
            "orrore", "romantico", "fantasy", "fantascienza", "animazione",
            "storia", "guerra", "famiglia", "musica", "documentario", "western", "sport"
        )

        /** Icone (emoji) per genere — richiesta utente 13/12 notte. Solo
         *  codepoint semplici o con VS16 (niente sequenze ZWJ): il font
         *  Noto Color Emoji di Android 14 le renderizza tutte. */
        private val GENERE_ICONE = mapOf(
            "azione" to "💥", "avventura" to "🧭", "commedia" to "😂",
            "dramma" to "🎭", "thriller" to "🔪", "giallo" to "🔍",
            "orrore" to "👻", "romantico" to "❤️", "fantasy" to "🐉",
            "fantascienza" to "🚀", "animazione" to "🎨", "storia" to "🏛️",
            "guerra" to "⚔️", "famiglia" to "👪", "musica" to "🎵",
            "documentario" to "🎥", "western" to "🤠", "sport" to "⚽"
        )

        /** "Da quando a quando": schema su richiesta utente 13/12 notte
         *  (seconda revisione): 2027-2029 · 2026 da solo · 2020-2025 ·
         *  poi i quinquennali di prima ma solo fino al 1970 (1970-1974) ·
         *  gruppo 1949-1969 · «fino al 1949» (1900-1948). Etichetta →
         *  filtro "min-max" per baseFilter. I bucket sono DISGIUNTI
         *  (sovrapposizioni = titoli duplicati nel merge): il
         *  multi-selezione è un OR di intervalli (titlesPageMulti, una
         *  query per bucket). Etichette in ordine ascendente (min-max),
         *  mostrate dalla più recente alla più vecchia. */
        private val ANNI_RANGES = listOf(
            "2027-2029" to "2027-2029",
            "2026" to "2026-2026",
            "2020-2025" to "2020-2025",
            "2015-2019" to "2015-2019",
            "2010-2014" to "2010-2014",
            "2005-2009" to "2005-2009",
            "2000-2004" to "2000-2004",
            "1995-1999" to "1995-1999",
            "1990-1994" to "1990-1994",
            "1985-1989" to "1985-1989",
            "1980-1984" to "1980-1984",
            "1975-1979" to "1975-1979",
            "1970-1974" to "1970-1974",
            "1949-1969" to "1949-1969",
            "fino al 1949" to "1900-1948"
        )
    }
}