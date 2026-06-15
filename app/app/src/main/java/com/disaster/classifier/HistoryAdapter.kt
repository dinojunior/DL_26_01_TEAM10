package com.disaster.classifier

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter(
    private var items: List<HistoryItem>,
    private val onItemClick: (HistoryItem) -> Unit = {}
) : RecyclerView.Adapter<HistoryAdapter.ViewHolder>() {

    private val sdf = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvPriority: TextView = view.findViewById(R.id.tvItemPriority)
        val tvLabel: TextView = view.findViewById(R.id.tvItemLabel)
        val tvText: TextView = view.findViewById(R.id.tvItemText)
        val tvTime: TextView = view.findViewById(R.id.tvItemTime)
        val tvConfidence: TextView = view.findViewById(R.id.tvItemConfidence)
        val tvStage: TextView = view.findViewById(R.id.tvItemStage)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_history, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        val isUrgent = item.priority.contains("긴급") ||
                item.priority.equals("Urgent", ignoreCase = true)
        val isCaution = item.priority.contains("주의") ||
                item.priority.equals("Caution", ignoreCase = true)

        val color = when {
            isUrgent -> ctx.getColor(R.color.priority_urgent)
            isCaution -> ctx.getColor(R.color.priority_caution)
            else -> ctx.getColor(R.color.priority_normal)
        }
        holder.tvPriority.setBackgroundColor(color)
        holder.tvPriority.text = item.priority
        holder.tvLabel.text = item.label
        holder.tvText.text = item.originalText.take(80)
        holder.tvTime.text = sdf.format(Date(item.timestamp))
        holder.tvConfidence.text = "${(item.confidence * 100).toInt()}%"
        holder.tvStage.text = when (item.stage) {
            "llm"      -> ctx.getString(R.string.stage_llm, item.llm_provider ?: "")
            "ondevice" -> ctx.getString(R.string.stage_ondevice)
            else       -> ctx.getString(R.string.stage_model)
        }

        holder.itemView.setOnClickListener { onItemClick(item) }
    }

    override fun getItemCount() = items.size

    fun updateItems(newItems: List<HistoryItem>) {
        items = newItems
        notifyDataSetChanged()
    }
}
