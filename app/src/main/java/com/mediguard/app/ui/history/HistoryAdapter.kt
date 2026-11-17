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

        val dosageForm = com.mediguard.app.domain.medicine.DosageForm.resolve(null, null, item.medicationName)
        dosageForm.applyToImageView(
            imageView = binding.ivStatus,
            cardView = binding.cardStatusIcon,
            preferCataloguePng = true
        )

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
