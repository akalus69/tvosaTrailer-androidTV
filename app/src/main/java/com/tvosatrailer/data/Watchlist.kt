package com.tvosatrailer.data

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Watchlist unificata (richieste utente 13/12 e 14/12/2026) — una sola
 * lista per due gesti, distinti dal flag [WatchItem.daUscire]:
 * - «Segna» (daUscire=true): titolo senza link TV, in attesa di uscita —
 *   all'avvio MainActivity ne richiede le offerte JustWatch
 *   ([com.tvosatrailer.data.justwatch.JustWatchClient.doveVedere]) e se
 *   comparisce un'offerta con deeplink TV lo segnala («È uscito in
 *   streaming!») e lo rimuove;
 * - «Guarda dopo» (daUscire=false): coda personale di titoli già
 *   disponibili, aperta dai Filtri → «La mia lista» (nessun controllo
 *   all'avvio).
 * Persistiti in SharedPreferences ("tvosa", chiave "watchlist") come JSON.
 */
object Watchlist {
    private const val KEY = "watchlist"

    fun load(prefs: SharedPreferences): List<WatchItem> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id", "")
                if (id.isEmpty()) return@mapNotNull null
                WatchItem(
                    id = id,
                    titolo = o.optString("titolo", ""),
                    anno = o.optInt("anno", 0).takeIf { it != 0 },
                    daUscire = o.optBoolean("daUscire", true) // vecchie voci: in attesa
                )
            }
        } catch (e: Exception) {
            emptyList() // JSON corrotto: si riparte da lista vuota
        }
    }

    private fun save(prefs: SharedPreferences, items: List<WatchItem>) {
        val arr = JSONArray()
        for (it in items) {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("titolo", it.titolo)
                    .put("anno", it.anno ?: 0)
                    .put("daUscire", it.daUscire)
            )
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    /** Aggiunge il titolo se non già presente. Ritorna true se aggiunto. */
    fun add(prefs: SharedPreferences, item: WatchItem): Boolean {
        val items = load(prefs).toMutableList()
        if (items.any { it.id == item.id }) return false
        items.add(item)
        save(prefs, items)
        return true
    }

    fun remove(prefs: SharedPreferences, id: String) {
        save(prefs, load(prefs).filterNot { it.id == id })
    }

    fun contains(prefs: SharedPreferences, id: String): Boolean =
        load(prefs).any { it.id == id }
}