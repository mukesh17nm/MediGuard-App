package com.mediguard.app.ui.medicine

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.mediguard.app.R
import com.mediguard.app.databinding.ItemPrescriptionMedicineBinding
import com.mediguard.app.domain.model.ExtractedMedicine
import com.mediguard.app.domain.model.FieldConfidence

class PrescriptionMedicineAdapter(
    private val onEditClick: (ExtractedMedicine, Int) -> Unit,
    private val onDeleteClick: (ExtractedMedicine, Int) -> Unit,
    private val onSelectionChanged: (ExtractedMedicine, Boolean) -> Unit,
    private val onAddReminderTime: (ExtractedMedicine, Int) -> Unit,
    private val onRemoveReminderTime: (ExtractedMedicine, String, Int) -> Unit
) : ListAdapter<ExtractedMedicine, PrescriptionMedicineAdapter.ViewHolder>(DiffCallback) {

    var isReminderSelectionMode: Boolean = false
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemPrescriptionMedicineBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), position)
    }

    inner class ViewHolder(private val binding: ItemPrescriptionMedicineBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(medicine: ExtractedMedicine, position: Int) {
            val context = binding.root.context

            // Title & Strength
            val displayTitle = if (!medicine.strength.isNullOrBlank() && !medicine.medicineName.contains(medicine.strength!!)) {
                "${medicine.medicineName} ${medicine.strength}"
            } else {
                medicine.medicineName
            }
            binding.tvMedicineName.text = displayTitle

            // Selection Checkbox
            binding.cbSelect.isChecked = medicine.isSelectedForReminder
            binding.cbSelect.setOnCheckedChangeListener { _, isChecked ->
                medicine.isSelectedForReminder = isChecked
                onSelectionChanged(medicine, isChecked)
            }

            // Confidence / Verification Badge
            val requiresReview = medicine.needsManualReview || medicine.needsConfirmation || medicine.isUncertain || medicine.confidence == FieldConfidence.LOW
            if (requiresReview) {
                binding.tvStatusBadge.text = if (medicine.isUncertain) "⚠️ Uncertain" else "⚠️ Needs Review"
                binding.tvStatusBadge.setTextColor(Color.parseColor("#B45309")) // Amber 700
                binding.tvStatusBadge.background = ContextCompat.getDrawable(context, R.drawable.shape_menu_icon_bg_orange)

                binding.layoutWarning.visibility = View.VISIBLE
                val reason = when {
                    medicine.uncertaintyFlags.isNotEmpty() -> medicine.uncertaintyFlags.joinToString("\n• ", prefix = "• ")
                    medicine.confidence == FieldConfidence.LOW -> "Handwritten or unverified medicine name. Please confirm details."
                    medicine.strength == null && medicine.dosage == null -> "Strength and dosage not detected from prescription text."
                    medicine.frequency == null -> "Frequency/dosing schedule not detected in prescription."
                    else -> "Please verify medicine details before saving."
                }
                binding.tvWarningText.text = reason
            } else {
                binding.tvStatusBadge.text = "Verified"
                binding.tvStatusBadge.setTextColor(ContextCompat.getColor(context, R.color.brand_teal))
                binding.tvStatusBadge.background = ContextCompat.getDrawable(context, R.drawable.bg_chip_active)
                binding.layoutWarning.visibility = View.GONE
            }

            // Details Table / Grid
            binding.tvMedicineStrength.text = if (!medicine.strength.isNullOrBlank()) {
                "Strength: ${medicine.strength}"
            } else {
                "Strength: Not detected"
            }

            binding.tvMedicineDose.text = if (!medicine.dosage.isNullOrBlank()) {
                "Dose: ${medicine.dosage}"
            } else {
                "Dose: Not detected"
            }

            binding.tvMedicineFrequency.text = if (!medicine.frequency.isNullOrBlank()) {
                "Freq: ${medicine.frequency}"
            } else {
                "Freq: Not detected (Manual entry required)"
            }

            binding.tvMedicineDuration.text = buildString {
                append("Duration: ")
                if (!medicine.duration.isNullOrBlank()) {
                    append(medicine.duration)
                } else {
                    append("Not specified")
                }
                if (!medicine.quantity.isNullOrBlank()) {
                    append(" (Qty: ${medicine.quantity})")
                }
            }

            binding.tvMedicineRoute.text = "Route: ${medicine.route ?: "Oral"}"

            val instructionsBody = buildString {
                if (!medicine.mealInstructions.isNullOrBlank()) {
                    append(medicine.mealInstructions)
                }
                if (!medicine.specialInstructions.isNullOrBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(medicine.specialInstructions)
                }
            }
            binding.tvMedicineInstructions.text = if (instructionsBody.isNotEmpty()) {
                "Instructions: $instructionsBody"
            } else {
                "Instructions: Standard administration"
            }

            val genericInfo = if (!medicine.genericName.isNullOrBlank() && !medicine.medicineName.equals(medicine.genericName, true)) {
                "Generic: ${medicine.genericName} • "
            } else ""
            binding.tvMedicineUses.text = "$genericInfo${medicine.uses ?: "Prescription medication (Consult physician)"}"
            binding.tvMedicineWarnings.text = "Warnings: ${medicine.warnings ?: "Take strictly as prescribed. Check for interactions."}"

            // Reminders Section
            binding.layoutReminderTimesSection.visibility = if (isReminderSelectionMode) View.VISIBLE else View.GONE

            if (isReminderSelectionMode) {
                renderReminderChips(medicine, position)
            }

            // Action Buttons
            binding.btnEdit.setOnClickListener {
                onEditClick(medicine, position)
            }

            binding.btnDelete.setOnClickListener {
                onDeleteClick(medicine, position)
            }

            binding.btnAddReminderTime.setOnClickListener {
                onAddReminderTime(medicine, position)
            }
        }

        private fun renderReminderChips(medicine: ExtractedMedicine, position: Int) {
            val context = binding.root.context
            binding.chipGroupReminderTimes.removeAllViews()

            if (medicine.reminderTimes.isEmpty()) {
                binding.tvNoReminderTimesHint.visibility = View.VISIBLE
            } else {
                binding.tvNoReminderTimesHint.visibility = View.GONE
                for (time in medicine.reminderTimes) {
                    val chip = Chip(context).apply {
                        text = time
                        isCloseIconVisible = true
                        chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#E0F2F1"))
                        setTextColor(Color.parseColor("#004D40"))
                        closeIconTint = ColorStateList.valueOf(Color.parseColor("#004D40"))
                        chipStrokeWidth = 1f
                        chipStrokeColor = ColorStateList.valueOf(Color.parseColor("#80CBC4"))
                        setOnCloseIconClickListener {
                            onRemoveReminderTime(medicine, time, position)
                        }
                    }
                    binding.chipGroupReminderTimes.addView(chip)
                }
            }
        }
    }

    object DiffCallback : DiffUtil.ItemCallback<ExtractedMedicine>() {
        override fun areItemsTheSame(oldItem: ExtractedMedicine, newItem: ExtractedMedicine): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: ExtractedMedicine, newItem: ExtractedMedicine): Boolean {
            val timesEqual = oldItem.reminderTimes.size == newItem.reminderTimes.size &&
                    oldItem.reminderTimes.zip(newItem.reminderTimes).all { (a, b) -> a == b }
            return oldItem == newItem &&
                    oldItem.isSelectedForReminder == newItem.isSelectedForReminder &&
                    timesEqual
        }
    }
}
