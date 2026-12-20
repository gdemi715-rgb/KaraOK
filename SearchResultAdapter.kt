package com.karen.karaoke.mic

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class SearchResultAdapter(
    private val onAddClicked: (KaraokeSongItem) -> Unit
) : RecyclerView.Adapter<SearchResultAdapter.VH>() {

    private val items = mutableListOf<KaraokeSongItem>()

    fun submitList(newItems: List<KaraokeSongItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_song_result, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.tvTitle.text = item.title
        holder.tvMeta.text = if (item.duration.isNotEmpty()) "${item.channel} • ${item.duration}" else item.channel
        holder.btnAdd.setOnClickListener { onAddClicked(item) }
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvTitle: TextView = v.findViewById(R.id.tvSongTitle)
        val tvMeta: TextView = v.findViewById(R.id.tvSongMeta)
        val btnAdd: Button = v.findViewById(R.id.btnAddQueue)
    }
}
