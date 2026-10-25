package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.remote.dto.DocumentDto
import com.mediguard.app.databinding.ItemAdminPrescriptionBinding
import com.mediguard.app.util.DateTimeUtils

class AdminPrescriptionAdapter(
    private val onViewDocument: (DocumentDto) -> Unit
) : ListAdapter<DocumentDto, AdminPrescriptionAdapter.PrescriptionViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PrescriptionViewHolder {
        val binding = ItemAdminPrescriptionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return PrescriptionViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PrescriptionViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class PrescriptionViewHolder(
        private val binding: ItemAdminPrescriptionBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DocumentDto) {
            binding.tvFileName.text = item.fileName
            binding.tvPatientId.text = "Patient UID: ${item.userId}"
            binding.tvUploadDate.text = "Uploaded: ${DateTimeUtils.formatToLocalDisplay(item.createdAt)}"

            val isPdf = item.fileName.endsWith(".pdf", ignoreCase = true) || item.mimeType.contains("pdf", ignoreCase = true)
            if (isPdf) {
                binding.tvMimeBadge.text = "PDF DOC"
                binding.tvMimeBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FEF3C7"))
                binding.tvMimeBadge.setTextColor(Color.parseColor("#92400E"))
            } else {
                binding.tvMimeBadge.text = "IMAGE"
                binding.tvMimeBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E0F2F1"))
                binding.tvMimeBadge.setTextColor(Color.parseColor("#004D40"))
            }

            binding.btnViewDocument.setOnClickListener {
                onViewDocument(item)
            }
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<DocumentDto>() {
        override fun areItemsTheSame(oldItem: DocumentDto, newItem: DocumentDto): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: DocumentDto, newItem: DocumentDto): Boolean {
            return oldItem == newItem
        }
    }
}
