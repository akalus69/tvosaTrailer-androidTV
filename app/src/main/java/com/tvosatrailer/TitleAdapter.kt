package com.tvosatrailer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.tvosatrailer.data.JwTitle

/**
 * Adapter della riga nastro (T7): una card focusabile per titolo
 * (titolo + anno + pozzo). OK/D-pad = click → play quel trailer.
 */
class TitleAdapter(private val onClick: (Int) -> Unit) :
    RecyclerView.Adapter<TitleAdapter.Holder>() {

    private val items = mutableListOf<JwTitle>()

    fun submit(list: List<JwTitle>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    /** Scroll infinito (flow Filtri): accoda in coda senza rifare tutto il bind. */
    fun append(list: List<JwTitle>) {
        val start = items.size
        items.addAll(list)
        notifyItemRangeInserted(start, list.size)
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val root: LinearLayout = view as LinearLayout
        val title: TextView = view.findViewById(R.id.card_title)
        val sub: TextView = view.findViewById(R.id.card_sub)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_title_card, parent, false)
        return Holder(v)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val t = items[position]
        holder.title.text = t.titolo
        val anno = t.anno?.toString() ?: "?"
        val pozzo = when (t.pozzo) {
            "sala" -> "In sala"
            "recenti" -> "Recenti"
            "capolavori" -> "Capolavori"
            else -> null // risultati filtri/ricerca: niente etichetta pozzo
        }
        holder.sub.text = if (pozzo != null) "$anno · $pozzo" else anno
        holder.root.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onClick(pos)
        }
    }

    override fun getItemCount(): Int = items.size
}