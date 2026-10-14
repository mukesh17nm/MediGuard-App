package com.mediguard.app.ui.history

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.databinding.ItemHistoryTimelineBinding

data class HistoryItem(
    val id: String = "",
    val medicationName: String,
    val dosage: String,
    val time: String,
    val status: String
)

class HistoryAdapter(private var items: List<HistoryItem> = emptyList()) :
    RecyclerView.Adapter<HistoryAdapter.HistoryViewHolder>() {

    fun updateList(newItems: List<HistoryItem>) {
        this.items = newItems
        notifyDataSetChanged()
    }

    class HistoryViewHolder(val binding: ItemHistoryTimelineBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): HistoryViewHolder {
        val binding = ItemHistoryTimelineBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return HistoryViewHolder(binding)
    }

    override fun onBindViewHolder(holder: HistoryViewHolder, position: Int) {
        val item = items[position]
        val binding = holder.binding

        binding.tvMedicationName.text = item.medicationName
        binding.tvDosage.text = item.dosage
        binding.tvTime.text = item.time
        binding.tvStatus.text = item.status

        when (item.status) {
            "Taken" -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#10B981"))
                binding.ivStatus.setImageResource(android.R.drawable.checkbox_on_background)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.WHITE)
                binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#DCFCE7"))
                binding.tvStatus.setTextColor(Color.parseColor("#10B981"))
            }
            "Pending" -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#F59E0B"))
                binding.ivStatus.setImageResource(android.R.drawable.ic_menu_recent_history)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.WHITE)
                binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#FEF3C7"))
                binding.tvStatus.setTextColor(Color.parseColor("#D97706"))
            }
            "Missed" -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#EF4444"))
                binding.ivStatus.setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.WHITE)
                binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#FEE2E2"))
                binding.tvStatus.setTextColor(Color.parseColor("#DC2626"))
            }
            "Skipped" -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#64748B"))
                binding.ivStatus.setImageResource(android.R.drawable.ic_media_pause)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.WHITE)
                binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#F1F5F9"))
                binding.tvStatus.setTextColor(Color.parseColor("#475569"))
            }
            else -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#9CA3AF"))
                binding.ivStatus.setImageResource(android.R.drawable.ic_menu_info_details)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.WHITE)
                binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#F3F4F6"))
                binding.tvStatus.setTextColor(Color.parseColor("#4B5563"))
            }
        }
    }

    override fun getItemCount() = items.size
}
