package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.remote.dto.AdminAuditLogDto
import com.mediguard.app.databinding.ItemAdminAuditLogBinding
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class AdminAuditAdapter : ListAdapter<AdminAuditLogDto, AdminAuditAdapter.AuditViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AuditViewHolder {
        val binding = ItemAdminAuditLogBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return AuditViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AuditViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class AuditViewHolder(
        private val binding: ItemAdminAuditLogBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AdminAuditLogDto) {
            binding.tvAuditActionBadge.text = item.action
            binding.tvAuditTimestamp.text = formatTimestamp(item.createdAt)

            val adminId = item.adminId ?: ""
            val adminSnippet = if (adminId.length > 8) "${adminId.take(4)}...${adminId.takeLast(4)}" else adminId.ifBlank { "Admin" }
            binding.tvAuditAdmin.text = "Admin: $adminSnippet"

            val targetId = item.targetUserId
            if (!targetId.isNullOrBlank()) {
                val targetSnippet = if (targetId.length > 8) "${targetId.take(4)}...${targetId.takeLast(4)}" else targetId
                binding.tvAuditTarget.text = "Target: $targetSnippet"
            } else {
                binding.tvAuditTarget.text = "Target: System"
            }

            val details = buildString {
                if (!item.detailsFormatted.isNullOrBlank()) append(item.detailsFormatted)
                if (!item.adminEmail.isNullOrBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append("By: ").append(item.adminEmail)
                }
            }
            binding.tvAuditDetails.text = if (details.isNotBlank()) details else "No additional notes"

            val context = binding.root.context
            when {
                item.action.contains("SUSPEND", ignoreCase = true) -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_text)
                    binding.tvAuditActionBadge.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.tvAuditActionBadge.setTextColor(text)
                }
                item.action.contains("ROLE", ignoreCase = true) -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_text)
                    binding.tvAuditActionBadge.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.tvAuditActionBadge.setTextColor(text)
                }
                item.action.contains("NOTIFICATION", ignoreCase = true) || item.action.contains("BROADCAST", ignoreCase = true) -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_text)
                    binding.tvAuditActionBadge.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.tvAuditActionBadge.setTextColor(text)
                }
                else -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_text)
                    binding.tvAuditActionBadge.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.tvAuditActionBadge.setTextColor(text)
                }
            }
        }

        private fun formatTimestamp(raw: String?): String {
            return com.mediguard.app.util.DateTimeUtils.formatToLocalDisplay(raw)
        }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<AdminAuditLogDto>() {
            override fun areItemsTheSame(oldItem: AdminAuditLogDto, newItem: AdminAuditLogDto): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: AdminAuditLogDto, newItem: AdminAuditLogDto): Boolean {
                return oldItem == newItem
            }
        }
    }
}
