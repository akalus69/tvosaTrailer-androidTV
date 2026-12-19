package com.tvosatrailer.data

import android.content.Context
import org.json.JSONObject

/**
 * C — «Ricorda il trailer scelto per ogni film» (richiesta utente 14/12/2026).
 *
 * Store persistente: per ogni titolo (chiave = titolo normalizzato + anno)
 * l'ultimo trailer VISTO DAVVERO (videoId). Scritto da PlayerActivity alla
 * chiusura (comprese le alternative scelte col tasto GIÙ: a quel punto
 * currentVideoId è quello scelto dall'utente); riproposto dai playFrom
 * PRIMA di cercare su YouTube (avvio immediato, senza ricerca).
 * Se il trailer salvato si rivela morto (errore IFrame), il chiamante lo
 * rimuove e cerca di nuovo normalmente — mai a rischio di blocco.
 *
 * Si salva solo se il video è arrivato in riproduzione (didPlay): un trailer
 * mai partito non va «ricordato» (non viziare la prossima proposta).
 */
object TrailerPrefs {
    private const val PREFS = "***"
    private const val KEY = "***"

    /** Chiave canonica: titolo normalizzato (minuscolo, spazi compressi) + anno. */
    fun key(titolo: String, anno: Int?): String {
        val t = titolo.trim().lowercase().replace(Regex("\\s+"), " ")
        return "$t|${anno ?: 0}"
    }

    private fun json(ctx: Context): JSONObject {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "{}") ?: "{}"
        return runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
    }

    private fun put(ctx: Context, obj: JSONObject) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, obj.toString()).apply()
    }

    /** Ultimo trailer visto per questo titolo (videoId), o null. */
    fun get(ctx: Context, titolo: String, anno: Int?): String? {
        val o = json(ctx).optJSONObject(key(titolo, anno)) ?: return null
        return o.optString("videoId", "").takeIf { it.isNotEmpty() }
    }

    /** Salva (sovrascrive) il trailer scelto per questo titolo. */
    fun save(ctx: Context, titolo: String, anno: Int?, videoId: String, jwId: String?) {
        if (videoId.isEmpty() || titolo.isBlank()) return
        val obj = json(ctx)
        val e = JSONObject()
        e.put("videoId", videoId)
        e.put("titolo", titolo)
        e.put("anno", anno ?: 0)
        e.put("jwId", jwId ?: "")
        obj.put(key(titolo, anno), e)
        put(ctx, obj)
    }

    /** Rimuove il trailer salvato (es. si è rivelato morto). */
    fun remove(ctx: Context, titolo: String, anno: Int?) {
        val obj = json(ctx)
        if (obj.remove(key(titolo, anno)) != null) put(ctx, obj)
    }
}