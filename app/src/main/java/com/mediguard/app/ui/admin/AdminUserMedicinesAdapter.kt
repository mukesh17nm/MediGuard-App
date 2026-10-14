package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.data.remote.dto.MedicineDto
import com.mediguard.app.databinding.ItemAdminUserMedicineBinding

class AdminUserMedicinesAdapter : ListAdapter<MedicineDto, AdminUserMedicinesAdapter.MedicineViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MedicineViewHolder {
        val binding = ItemAdminUserMedicineBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return MedicineViewHolder(binding)
    }

    override fun onBindViewHolder(holder: MedicineViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class MedicineViewHolder(
        private val binding: ItemAdminUserMedicineBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MedicineDto) {
            val context = binding.root.context
            val displayName = buildString {
                append(item.name)
                if (item.strength.isNotBlank()) append(" ").append(item.strength)
            }
            binding.tvMedicineName.text = displayName

            val doseText = if (item.dose.isNotBlank()) "Dose: ${item.dose} ${item.unit}" else "Unit: ${item.unit}"
            binding.tvMedicineDosage.text = doseText

            binding.tvMedicineFrequency.text = if (item.frequency.isNotBlank()) item.frequency else "As needed"

            val instructions = item.instructions.ifBlank { item.notes.orEmpty() }
            binding.tvMedicineInstructions.text = if (instructions.isNotBlank()) instructions else "No specific instructions provided"

            val isActive = item.status.equals("ACTIVE", ignoreCase = true)
            binding.tvMedicineStatusBadge.text = item.status.uppercase()
            if (isActive) {
                val bg = ContextCompat.getColor(context, R.color.badge_success_bg)
                val text = ContextCompat.getColor(context, R.color.badge_success_text)
                binding.tvMedicineStatusBadge.backgroundTintList = ColorStateList.valueOf(bg)
                binding.tvMedicineStatusBadge.setTextColor(text)
            } else {
                val bg = ContextCompat.getColor(context, R.color.badge_neutral_bg)
                val text = ContextCompat.getColor(context, R.color.badge_neutral_text)
                binding.tvMedicineStatusBadge.backgroundTintList = ColorStateList.valueOf(bg)
                binding.tvMedicineStatusBadge.setTextColor(text)
            }
        }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<MedicineDto>() {
            override fun areItemsTheSame(oldItem: MedicineDto, newItem: MedicineDto): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: MedicineDto, newItem: MedicineDto): Boolean {
                return oldItem == newItem
            }
        }
    }
}
