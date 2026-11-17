package com.mediguard.app.ui.more

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.databinding.ItemMedicalMemoryBinding
import com.mediguard.app.domain.medicalmemory.MedicalMemoryCategory
import com.mediguard.app.domain.medicalmemory.MedicalMemoryItem
import com.mediguard.app.domain.medicalmemory.MedicalMemoryVerificationStatus

class MedicalMemoryAdapter(
    private val onDeleteClicked: (MedicalMemoryItem) -> Unit
) : ListAdapter<MedicalMemoryItem, MedicalMemoryAdapter.ViewHolder>(MemoryDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemMedicalMemoryBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(
        private val binding: ItemMedicalMemoryBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MedicalMemoryItem) {
            binding.tvMemoryTitle.text = item.title

            // Configure category badge & icon
            when (item.category) {
                MedicalMemoryCategory.ALLERGY, MedicalMemoryCategory.ADVERSE_REACTION -> {
                    binding.cardCategoryIcon.setCardBackgroundColor(Color.parseColor("#FEE2E2"))
                    binding.ivCategoryIcon.setImageResource(R.drawable.ic_alert_triangle)
                    binding.ivCategoryIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#DC2626"))
                }
                MedicalMemoryCategory.MEDICATION, MedicalMemoryCategory.PRESCRIPTION -> {
                    binding.cardCategoryIcon.setCardBackgroundColor(Color.parseColor("#DBEAFE"))
                    binding.ivCategoryIcon.setImageResource(R.drawable.ic_pill_capsule)
                    binding.ivCategoryIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#2563EB"))
                }
                MedicalMemoryCategory.SYMPTOM -> {
                    binding.cardCategoryIcon.setCardBackgroundColor(Color.parseColor("#EDE9FE"))
                    binding.ivCategoryIcon.setImageResource(R.drawable.ic_stat_clock)
                    binding.ivCategoryIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#7C3AED"))
                }
                MedicalMemoryCategory.MEDICAL_CONDITION -> {
                    binding.cardCategoryIcon.setCardBackgroundColor(Color.parseColor("#E0F2FE"))
                    binding.ivCategoryIcon.setImageResource(R.drawable.ic_doc_report)
                    binding.ivCategoryIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#0284C7"))
                }
                MedicalMemoryCategory.PERSONAL_PROFILE -> {
                    binding.cardCategoryIcon.setCardBackgroundColor(Color.parseColor("#DCFCE7"))
                    binding.ivCategoryIcon.setImageResource(R.drawable.ic_sync_shield)
                    binding.ivCategoryIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#16A34A"))
                }
                else -> {
                    binding.cardCategoryIcon.setCardBackgroundColor(Color.parseColor("#F1F5F9"))
                    binding.ivCategoryIcon.setImageResource(R.drawable.ic_info_circle)
                    binding.ivCategoryIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#475569"))
                }
            }

            // Configure status badge
            val statusText = item.verificationStatus.name.replace("_", " ")
            binding.tvStatusBadge.text = statusText
            when (item.verificationStatus) {
                MedicalMemoryVerificationStatus.USER_REPORTED -> {
                    binding.tvStatusBadge.setBackgroundColor(Color.parseColor("#FEF3C7"))
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#D97706"))
                }
                MedicalMemoryVerificationStatus.SUSPECTED -> {
                    binding.tvStatusBadge.setBackgroundColor(Color.parseColor("#FFEDD5"))
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#EA580C"))
                }
                MedicalMemoryVerificationStatus.PRESCRIBED -> {
                    binding.tvStatusBadge.setBackgroundColor(Color.parseColor("#DBEAFE"))
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#1D4ED8"))
                }
                MedicalMemoryVerificationStatus.CLINICALLY_VERIFIED -> {
                    binding.tvStatusBadge.setBackgroundColor(Color.parseColor("#DCFCE7"))
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#15803D"))
                }
                MedicalMemoryVerificationStatus.CONFLICTING -> {
                    binding.tvStatusBadge.setBackgroundColor(Color.parseColor("#FEE2E2"))
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#B91C1C"))
                }
                MedicalMemoryVerificationStatus.UNVERIFIED -> {
                    binding.tvStatusBadge.setBackgroundColor(Color.parseColor("#F1F5F9"))
                    binding.tvStatusBadge.setTextColor(Color.parseColor("#64748B"))
                }
            }

            // Build content display
            val details = item.content.entries
                .filter { (k, v) -> k != "raw_quote" && k != "source_type" && v.isNotBlank() }
                .joinToString("  •  ") { (k, v) ->
                    val cleanKey = k.replace("_", " ").replaceFirstChar { it.uppercase() }
                    "$cleanKey: $v"
                }
            val quotePart = item.content["raw_quote"]?.let { "\n\"$it\"" } ?: ""
            binding.tvMemoryContent.text = (details + quotePart).trim().ifBlank { item.title }

            // Build provenance footer
            val sourceName = item.sourceType.name.replace("_", " ").lowercase().replaceFirstChar { it.uppercase() }
            val dateStr = item.effectiveDate.takeIf { it.isNotBlank() } ?: "Recently recorded"
            val confidencePct = (item.confidence * 100).toInt()
            binding.tvMemorySource.text = "Source: $sourceName • $dateStr • AI Confidence: $confidencePct%"

            binding.btnDeleteMemory.setOnClickListener {
                onDeleteClicked(item)
            }
        }
    }

    private class MemoryDiffCallback : DiffUtil.ItemCallback<MedicalMemoryItem>() {
        override fun areItemsTheSame(oldItem: MedicalMemoryItem, newItem: MedicalMemoryItem): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: MedicalMemoryItem, newItem: MedicalMemoryItem): Boolean {
            return oldItem == newItem
        }
    }
}
