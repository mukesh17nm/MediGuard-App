package com.mediguard.app.ui.history

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.databinding.ItemHistoryTimelineBinding
import java.util.Locale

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

        val name = item.medicationName.lowercase(Locale.ROOT)
        when {
            name.contains("insulin") || name.contains("inject") -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#F3E8FF"))
                binding.ivStatus.setImageResource(R.drawable.ic_syringe)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.parseColor("#9333EA"))
            }
            name.contains("para") -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#FEF3E2"))
                binding.ivStatus.setImageResource(R.drawable.ic_pills_multi)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
            }
            name.contains("bi complex") -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#E8F8F0"))
                binding.ivStatus.setImageResource(R.drawable.ic_pill_capsule)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.parseColor("#00875A"))
            }
            else -> {
                binding.cardStatusIcon.setCardBackgroundColor(Color.parseColor("#E0F2FE"))
                binding.ivStatus.setImageResource(R.drawable.ic_pill_capsule)
                binding.ivStatus.imageTintList = ColorStateList.valueOf(Color.parseColor("#0284C7"))
            }
        }

        val context = binding.root.context
        when (item.status) {
            "Taken" -> {
                binding.cardStatusPill.setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_success_bg))
                binding.tvStatus.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_success_text))
            }
            "Pending" -> {
                binding.cardStatusPill.setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_warning_bg))
                binding.tvStatus.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_warning_text))
            }
            "Missed" -> {
                binding.cardStatusPill.setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_error_bg))
                binding.tvStatus.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_error_text))
            }
            "Skipped" -> {
                binding.cardStatusPill.setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_neutral_bg))
                binding.tvStatus.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_neutral_text))
            }
            else -> {
                binding.cardStatusPill.setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_neutral_bg))
                binding.tvStatus.setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.badge_neutral_text))
            }
        }
    }

    override fun getItemCount() = items.size
}
