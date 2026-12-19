package com.tvosatrailer

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tvosatrailer.data.JwTitle
import com.tvosatrailer.data.Trailer
import com.tvosatrailer.data.TrailerPrefs
import com.tvosatrailer.data.WatchItem
import com.tvosatrailer.data.Watchlist
import com.tvosatrailer.data.justwatch.JustWatchClient
import com.tvosatrailer.data.youtube.YouTubeClient
import java.util.Random

/**
 * Activity principale (LEANBACK_LAUNCHER) — nastro titoli (T7 / R1).
 *
 * All'avvio: pool JustWatch (pozzi misti 60/20/20, dedup tra lanci) → riga di
 * card focusabili → il primo titolo parte in trailer autoplay; a fine trailer
 * (ENDED o >95%) avanzamento automatico al successivo (R1/A2). OK su una card
 * = play quel titolo; senza trailer si salta al successivo (TVOSA: meglio
 * None che un generico); pool esaurito → pool nuovo (blend esclude i visti).
 * Nel player: DX successivo · SX precedente · SU "dove vedere"
 * (DoveVedereActivity, T9/T6) · OK pausa/ripresa. GIÙ = flow "Filtri".
 *
 * Cap sui salti consecutivi (MAX_SKIPS) e stop sull'errore di ricerca:
 * niente più cascate infinite "cerca tutti i trailer uno dietro l'altro"
 * (vista il 13/12/2026 con quota YouTube esaurita sulla chiave primaria).
 */
class MainActivity : Activity() {

    private val jw = JustWatchClient()
    private val yt = YouTubeClient(BuildConfig.YOUTUBE_API_KEY, BuildConfig.YOUTUBE_API_KEY2)

    private lateinit var recycler: RecyclerView
    private lateinit var status: TextView
    private lateinit var adapter: TitleAdapter

    /** Dedup (R1): titoli già proposti, persistiti tra i lanci (nuovo ciclo a esaurimento). */
    private val seen = mutableSetOf<String>()
    private val prefs by lazy { getSharedPreferences("tvosa", Context.MODE_PRIVATE) }
    private var pool: List<JwTitle> = emptyList()
    private var index = 0
    private var busy = false
    private var skips = 0 // salti consecutivi senza trailer (cap: MAX_SKIPS)

    /** A — annulla il lancio trailer in volo se si naviga via (14/12): viene
     *  incrementato da GIÙ (verso i filtri) e da onStop (HOME/cambio app);
     *  playFrom lo cattura prima della ricerca e lo ricontrolla prima di
     *  lanciare il player — il player non «spunta» mai su una schermata
     *  che l'utente ha lasciato. */
    private var navGen = 0

    /** C — l'ultimo lancio ha usato un trailer «ricordato» (per il fallback
     *  del trailer morto: si rimuove e si cerca di nuovo). */
    private var lastFromSaved = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        recycler = findViewById(R.id.ribbon)
        status = findViewById(R.id.status)
        recycler.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        adapter = TitleAdapter { pos -> onCardClick(pos) }
        recycler.adapter = adapter

        seen.addAll(prefs.getStringSet(PREF_SEEN, emptySet()) ?: emptySet())
        startWatchlistCheckThenLoadPool()
    }

    /** Tasto GIÙ sul nastro → flow "Filtri" (tipo/generi/anni → risultati). */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN &&
            event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN
        ) {
            Log.d(TAG, "Tasto GIÙ: filtri")
            navGen++ // A: la ricerca/lancio trailer in volo si annulla
            startActivity(Intent(this, FilterActivity::class.java))
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** A — HOME/cambio app annulla la ricerca in volo: al ritorno il nastro
     *  resta fermo (scelta utente «annulla e non lanciare», 14/12). */
    override fun onStop() {
        navGen++
        super.onStop()
    }

    private fun onCardClick(pos: Int) {
        if (busy) return
        playFrom(pos)
    }

    /** Segna un titolo come proposto: dedup in memoria + persistenza tra i lanci. */
    private fun markSeen(id: String) {
        seen.add(id)
        prefs.edit().putStringSet(PREF_SEEN, seen.toSet()).apply()
    }

    /** Carica un pool fresco (blend 60/20/20 con dedup) e parte dal primo (R1). */
    private fun loadPool() {
        if (busy) return
        busy = true
        status.setText(R.string.status_carico_pool)
        Thread {
            try {
                val f = jw.baseFilter()
                val wells = jw.pickWells("misto", f)
                var (titles, _) = jw.blend(wells, POOL_SIZE, 0, Random().nextInt(1_000_000), seen)
                if (titles.size < 3 && seen.isNotEmpty()) {
                    // Pozzi esauriti per i visti: nuovo ciclo (azzera dedup) e riprova
                    seen.clear()
                    prefs.edit().putStringSet(PREF_SEEN, emptySet()).apply()
                    titles = jw.blend(wells, POOL_SIZE, 0, Random().nextInt(1_000_000), seen).first
                }
                runOnUiThread {
                    busy = false
                    skips = 0
                    pool = titles
                    index = 0
                    adapter.submit(titles)
                    Log.d(TAG, "Pool caricato: ${titles.size} titoli, primo: ${titles.firstOrNull()?.titolo}")
                    recycler.scrollToPosition(0)
                    recycler.post {
                        recycler.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    }
                    if (titles.isEmpty()) {
                        status.setText(R.string.status_pool_vuoto)
                    } else {
                        status.text = getString(R.string.status_coda, titles.size)
                        playFrom(0)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    status.text =
                        getString(R.string.status_errore_jw, e.message ?: "sconosciuto")
                }
            }
        }.start()
    }

    /**
     * Trova e lancia il trailer dell'esimo titolo; se manca → salta (R1),
     * ma con cap sui salti consecutivi (MAX_SKIPS): se YouTube non risponde
     * o i titoli senza trailer sono troppi di fila, ci si ferma sul nastro
     * invece di cascatare tutto il pool.
     * backward=true (tasto SX): il salto va all'INDIETRO — "trailer
     * precedente" deve skippare i titoli senza trailer anche a ritroso,
     * altrimenti SX su uno slot vuoto rimbalza in avanti (visto con Fjörd).
     */
    private fun playFrom(i: Int, backward: Boolean = false) {
        if (busy) return
        if (i >= pool.size) {
            loadPool() // pool esaurito: ne carica uno nuovo (blend esclude i visti)
            return
        }
        if (i < 0) {
            // Nessun trailer precedente: resta sul nastro
            status.text = getString(
                R.string.status_in_coda, (pool.size - index - 1).coerceAtLeast(0)
            )
            return
        }
        if (skips >= MAX_SKIPS) {
            skips = 0
            status.text = getString(R.string.troppi_senza_trailer)
            Log.w(TAG, "Troppi salti consecutivi ($MAX_SKIPS) → mi fermo sul nastro")
            return
        }
        busy = true
        val gen = navGen // A: se l'utente naviga via, questo lancio si annulla
        index = i
        recycler.scrollToPosition(i)
        recycler.post {
            recycler.findViewHolderForAdapterPosition(i)?.itemView?.requestFocus()
        }
        val t = pool[i]
        status.text = getString(R.string.status_cerco, t.titolo)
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
                    if (gen != navGen || isFinishing) {
                        Log.d(TAG, "playFrom annullato (navigazione) per ${t.titolo}")
                        status.text = getString(
                            R.string.status_in_coda, (pool.size - index - 1).coerceAtLeast(0)
                        )
                        return@runOnUiThread
                    }
                    markSeen(t.id) // proposto = visto (dedup R1), anche senza trailer
                    if (trailer == null) {
                        skips++
                        val next = if (backward) i - 1 else i + 1
                        Log.w(
                            TAG,
                            "Nessun trailer per ${t.titolo} → " +
                                "${if (backward) "precedente" else "successivo"}"
                        )
                        status.text = getString(R.string.status_nessun_trailer, t.titolo)
                        playFrom(next, backward)
                    } else {
                        skips = 0
                        lastFromSaved = saved != null
                        Log.d(
                            TAG,
                            "Trailer ${t.titolo}: ${trailer.videoId}" +
                                if (saved != null) " (ricordato)" else ""
                        )
                        val intent = Intent(this, PlayerActivity::class.java)
                            .putExtra(PlayerActivity.EXTRA_VIDEO_ID, trailer.videoId)
                            .putExtra(PlayerActivity.EXTRA_JW_ID, t.id)
                            .putExtra(PlayerActivity.EXTRA_TITOLO, t.titolo)
                            .putExtra(PlayerActivity.EXTRA_ANNO, t.anno)
                        startActivityForResult(intent, REQ_TRAILER)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    busy = false
                    if (gen != navGen || isFinishing) return@runOnUiThread
                    markSeen(t.id)
                    // Errore di ricerca: mi fermo e lo mostro — niente skip
                    // automatico (niente cascate silenziose).
                    Log.w(TAG, "playFrom ${t.titolo}: ${e.message}")
                    status.text =
                        getString(R.string.status_errore_yt, e.message ?: "sconosciuto")
                }
            }
        }.start()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_TRAILER) return
        val ended = data?.getBooleanExtra(PlayerActivity.EXTRA_ENDED, false) == true
        val prev = data?.getBooleanExtra(PlayerActivity.EXTRA_PREV, false) == true
        val errCode = data?.getIntExtra(PlayerActivity.EXTRA_ERROR_CODE, 0) ?: 0
        val titolo = pool.getOrNull(index)?.titolo ?: "?"
        if (prev) {
            // Tasto SX durante il trailer: riavvolgi al titolo precedente
            if (index > 0) {
                Log.d(TAG, "Tasto SX: $titolo → precedente")
                playFrom(index - 1, backward = true)
            } else {
                status.text = getString(
                    R.string.status_in_coda, (pool.size - index - 1).coerceAtLeast(0)
                )
            }
        } else if (ended) {
            Log.d(TAG, "Trailer finito: $titolo → successivo")
            playFrom(index + 1) // R1/A2: a fine trailer avanzamento automatico
        } else if (errCode != 0) {
            val t = pool.getOrNull(index)
            if (lastFromSaved && t != null) {
                // C — il trailer ricordato era morto: lo rimuovo e cerco di
                // nuovo per STESSO titolo (non si perde il titolo).
                Log.w(TAG, "Trailer ricordato morto per ${t.titolo} (YT $errCode) → nuova ricerca")
                TrailerPrefs.remove(this, t.titolo, t.anno)
                lastFromSaved = false
                playFrom(index) // stessa posizione: cerca di nuovo (saved rimosso)
            } else {
                // IFrame non riproducibile (es. embedding vietato, 101/150/152): salta
                Log.w(TAG, "Trailer $titolo non riproducibile (YT $errCode) → successivo")
                status.text = getString(R.string.status_yt_error, errCode)
                playFrom(index + 1)
            }
        } else {
            val remaining = (pool.size - index - 1).coerceAtLeast(0)
            status.text = getString(R.string.status_in_coda, remaining)
        }
    }

    /**
     * Watchlist «Segna» (richiesta utente 13/12/2026): all'avvio, se ci sono
     * titoli in lista d'attesa, controllo se sono usciti in streaming
     * (offerta JustWatch con deeplink TV la cui monetizzazione è abbonamento
     * o gratis — rich. 14/12: noleggio/acquisto NON conta, l'utente non paga
     * il singolo film). Se sí: dialog di scoperta e rimozione dalla lista;
     * poi carico il pool. Con watchlist vuota il controllo è istantaneo e
     * non ritarda il nastro (comportamento invariato). Gli errori
     * per-singolo-titolo non tolgono nulla dalla lista: il titolo resta in
     * attesa al lancio successivo.
     */
    private fun startWatchlistCheckThenLoadPool() {
        // Solo i «Segna» (daUscire=true) sono in attesa di uscita: i
        // «Guarda dopo» (daUscire=false) sono una coda personale, già
        // disponibile, da NON controllare (si apre dai Filtri → «La mia lista»).
        val attese = Watchlist.load(prefs).filter { it.daUscire }
        if (attese.isEmpty()) {
            loadPool()
            return
        }
        status.setText(R.string.status_controllo_attese)
        Log.d(TAG, "Watchlist: controllo ${attese.size} titoli in attesa")
        Thread {
            val usciti = ArrayList<WatchItem>()
            for (a in attese) {
                try {
                    val groups = jw.doveVedere(a.id)
                    // «Uscito» = disponibile in abbonamento/gratis (rich.
                    // 14/12: noleggio/acquisto NON conta — l'utente non paga
                    // il singolo film).
                    val haOffertaTv = groups.values.flatten().any { JustWatchClient.contaComeUscito(it) }
                    if (haOffertaTv) usciti.add(a)
                    Log.d(TAG, "Watchlist: ${a.titolo} → ${if (haOffertaTv) "USCITO!" else "ancora in attesa"}")
                } catch (e: Exception) {
                    Log.w(TAG, "Watchlist: controllo ${a.titolo} fallito (${e.message}) — resta in attesa")
                }
            }
            if (usciti.isNotEmpty()) {
                for (u in usciti) Watchlist.remove(prefs, u.id)
                Log.d(TAG, "Watchlist: usciti in streaming = ${usciti.map { it.titolo }}")
                runOnUiThread { showUscitiDialog(usciti) }
            } else {
                runOnUiThread { loadPool() }
            }
        }.start()
    }

    /** Dialog «È uscito in streaming!» — al dismiss carico il pool e parto.
     *  AlertDialog di framework: il tema è Theme.Leanback (niente attributi
     *  AppCompat per le dialog dell'appcompat). */
    private fun showUscitiDialog(usciti: List<WatchItem>) {
        val elenco = usciti.joinToString("\n") {
            "• ${it.titolo}" + (it.anno?.let { a -> " ($a)" } ?: "")
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.usciti_titolo)
            .setMessage(getString(R.string.usciti_testo) + "\n\n" + elenco)
            .setPositiveButton(R.string.usciti_ok) { d, _ -> d.dismiss() }
            .setOnDismissListener { loadPool() }
            .show()
    }

    companion object {
        private const val TAG = "TvosaTrailer"
        private const val PREF_SEEN = "seen_ids"
        private const val REQ_TRAILER = 101
        private const val POOL_SIZE = 12 // A2: ≥ 10 titoli in coda
        private const val MAX_SKIPS = 4  // cap salti consecutivi (anti-cascata)
    }
}