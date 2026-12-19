package com.tvosatrailer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.tvosatrailer.data.JwOffer
import com.tvosatrailer.data.WatchItem
import com.tvosatrailer.data.Watchlist
import com.tvosatrailer.data.justwatch.JustWatchClient

/**
 * T9/T6 — "Dove vedere": piattaforme Android TV per il titolo corrente
 * (offerte JustWatch deduplicate per piattaforma+monetizzazione, D5: un
 * bottone per voce). OK su un bottone → deeplink intent:// dell'app
 * piattaforma (T6); se l'app non è installata → toast e si resta qui.
 * In coda: «Guarda dopo» (se c'è un'offerta in abbonamento/gratis) oppure
 * «Segna» (se non c'è nulla, o solo noleggio/acquisto/cinema — rich.
 * 14/12: pagare il singolo film non conta come «uscito»). Entrambi
 * alimentano la mia watchlist (vedi Watchlist.kt).
 * BACK → torna al trailer (il player lo riprende al ritorno).
 */
class DoveVedereActivity : Activity() {

    private val jw = JustWatchClient()
    private lateinit var status: TextView
    private lateinit var container: LinearLayout
    private val prefs by lazy { getSharedPreferences("tvosa", Context.MODE_PRIVATE) }

    /** Titolo corrente (dall'Intent) — serve al bottone «Segna». */
    private var curNodeId = ""
    private var curTitolo = ""
    private var curAnno: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dove_vedere)
        status = findViewById(R.id.dv_status)
        container = findViewById(R.id.dv_container)

        val nodeId = intent.getStringExtra(PlayerActivity.EXTRA_JW_ID) ?: ""
        val titolo = intent.getStringExtra(PlayerActivity.EXTRA_TITOLO) ?: ""
        val anno = intent.getIntExtra(PlayerActivity.EXTRA_ANNO, 0).takeIf { it != 0 }
        curNodeId = nodeId
        curTitolo = titolo
        curAnno = anno
        findViewById<TextView>(R.id.dv_header).text =
            getString(R.string.dv_header, titolo)

        if (nodeId.isEmpty()) {
            status.setText(R.string.dv_vuoto)
            return
        }
        Log.d("TvosaTrailer", "Dove vedere: $titolo ($nodeId)")
        Thread {
            try {
                val groups = jw.doveVedere(nodeId)
                runOnUiThread { render(groups) }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = getString(R.string.dv_errore, e.message ?: "sconosciuto")
                    Log.w("TvosaTrailer", "Dove vedere errore: ${e.message}")
                }
            }
        }.start()
    }

    /** Costruisce i gruppi (etichetta monetizzazione) + un bottone per offerta. */
    private fun render(groups: Map<String, List<JwOffer>>) {
        container.removeAllViews()
        var total = 0
        for ((label, offers) in groups) {
            val usable = offers.filter { !it.deeplink.isNullOrEmpty() }
            if (usable.isEmpty()) continue
            val head = TextView(this).apply {
                text = label
                textSize = 15f
                setTextColor(0xFF26C6DA.toInt())
                setPadding(0, 24, 0, 8)
            }
            container.addView(head)
            for (o in usable) {
                container.addView(makeButton(o))
                total++
            }
        }
        val haStreaming = groups.values.flatten().any { JustWatchClient.contaComeUscito(it) }
        if (total == 0) {
            // Nessun link TV: il titolo (presumibilmente) non è ancora
            // uscito in streaming → offre «Segna» per aspettarne l'uscita.
            status.setText(R.string.dv_vuoto)
            val segna = makeSegnaButton()
            container.addView(segna)
            container.post { segna.requestFocus() }
        } else if (!haStreaming) {
            // Solo noleggio/acquisto/cinema (rich. 14/12: pagare il singolo
            // film non è accettabile) → per l'utente NON è uscito: mostra
            // le piattaforme (informative) e «Segna» per aspettarlo in
            // abbonamento.
            status.setText(R.string.dv_solo_a_pay)
            val segna = makeSegnaButton()
            container.addView(segna)
            container.post { focusPrimoBottone() }
        } else {
            status.text = ""
            // «Guarda dopo» (rich. utente 14/12): in coda alle piattaforme,
            // stessa watchlist di «Segna» (senza avviso di uscita).
            container.addView(makeGuardaDopoButton())
            container.post { focusPrimoBottone() }
        }
    }

    /** Focus sul primo bottone piattaforma (il bottone «Segna»/«Guarda
     *  dopo» è in coda dopo di essi). */
    private fun focusPrimoBottone() {
        for (i in 0 until container.childCount) {
            val v = container.getChildAt(i)
            if (v is Button) {
                v.requestFocus()
                break
            }
        }
    }

    private fun makeButton(o: JwOffer): Button {
        val price = if (o.prezzo != null) {
            " — ${o.prezzo} ${o.valuta ?: ""}".trimEnd()
        } else {
            ""
        }
        return Button(this).apply {
            text = o.piattaforma + price
            textSize = 17f
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.card_bg)
            setPadding(32, 20, 32, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 8, 0, 8) }
            setOnClickListener { launch(o) }
        }
    }

    /**
     * «Segna» (watchlist): il titolo non ha link TV — lo salvo in lista
     * d'attesa; al prossimo lancio MainActivity segnalerà se è uscito in
     * streaming (offerta JustWatch con deeplink TV).
     */
    private fun makeSegnaButton(): Button {
        val giaInAttesa = Watchlist.load(prefs).any { it.id == curNodeId && it.daUscire }
        return Button(this).apply {
            text = if (giaInAttesa) getString(R.string.dv_gia_attesa)
            else getString(R.string.dv_segna)
            textSize = 16f
            isAllCaps = false
            isFocusable = true
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.card_bg)
            setPadding(32, 20, 32, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 20, 0, 8) }
            setOnClickListener {
                // Se era in lista solo come «Guarda dopo» passa in attesa
                // con avviso di uscita (remove+add: un solo record per id).
                Watchlist.remove(prefs, curNodeId)
                val aggiunto = Watchlist.add(prefs, WatchItem(curNodeId, curTitolo, curAnno, daUscire = true))
                Toast.makeText(
                    this@DoveVedereActivity,
                    if (aggiunto) R.string.dv_segnato else R.string.dv_gia_attesa,
                    Toast.LENGTH_LONG
                ).show()
                text = getString(R.string.dv_gia_attesa)
                Log.d(
                    "TvosaTrailer",
                    "Segna: $curTitolo (${if (aggiunto) "aggiunto" else "già in lista"})"
                )
            }
        }
    }

    /**
     * «Guarda dopo» (richiesta utente 14/12): il titolo è disponibile —
     * lo metto nella mia lista (la stessa watchlist di «Segna», senza
     * avviso di uscita). Si riapre dai Filtri → «La mia lista».
     */
    private fun makeGuardaDopoButton(): Button {
        val giaInLista = Watchlist.contains(prefs, curNodeId)
        return Button(this).apply {
            text = if (giaInLista) getString(R.string.dv_gia_in_lista)
            else getString(R.string.dv_guarda_dopo)
            textSize = 16f
            isAllCaps = false
            isFocusable = true
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundResource(R.drawable.card_bg)
            setPadding(32, 20, 32, 20)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 20, 0, 8) }
            setOnClickListener {
                if (!Watchlist.contains(prefs, curNodeId)) {
                    Watchlist.add(prefs, WatchItem(curNodeId, curTitolo, curAnno, daUscire = false))
                    Toast.makeText(
                        this@DoveVedereActivity,
                        R.string.dv_guarda_dopo_trovato,
                        Toast.LENGTH_LONG
                    ).show()
                    Log.d("TvosaTrailer", "Guarda dopo: $curTitolo (aggiunto)")
                } else {
                    Toast.makeText(
                        this@DoveVedereActivity,
                        R.string.dv_gia_in_lista,
                        Toast.LENGTH_SHORT
                    ).show()
                    Log.d("TvosaTrailer", "Guarda dopo: $curTitolo (già in lista)")
                }
                text = getString(R.string.dv_gia_in_lista)
            }
        }
    }

    /** T6: deeplink intent:// dell'offerta → app piattaforma; assente → toast. */
    private fun launch(o: JwOffer) {
        val url = o.deeplink ?: return
        try {
            val target = Intent.parseUri(url, Intent.URI_ANDROID_APP_SCHEME)
            startActivity(target)
            Log.d("TvosaTrailer", "Deeplink aperto: ${o.piattaforma}")
            finish() // torna al player (trailer in pausa: riprenderà al ritorno)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                getString(R.string.dv_app_mancante, o.piattaforma),
                Toast.LENGTH_LONG
            ).show()
            Log.w("TvosaTrailer", "Deeplink fallito (${o.piattaforma}): ${e.message}")
        }
    }
}