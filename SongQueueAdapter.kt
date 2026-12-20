package com.karen.karaoke.mic

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class SongQueueAdapter(
    private val onRemoveClicked: (Int) -> Unit
) : RecyclerView.Adapter<SongQueueAdapter.VH>() {

    private val items = mutableListOf<TvQueueEntry>()

    fun submitList(newItems: List<TvQueueEntry>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_queue, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.tvIndex.text = "${position + 1}."
        holder.tvTitle.text = item.title
        holder.tvAddedBy.text = "Diminta oleh ${item.addedBy}"
        holder.btnRemove.setOnClickListener { onRemoveClicked(position) }
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvIndex: TextView = v.findViewById(R.id.tvQueueIndex)
        val tvTitle: TextView = v.findViewById(R.id.tvQueueTitle)
        val tvAddedBy: TextView = v.findViewById(R.id.tvQueueAddedBy)
        val btnRemove: Button = v.findViewById(R.id.btnRemoveQueue)
    }
}
