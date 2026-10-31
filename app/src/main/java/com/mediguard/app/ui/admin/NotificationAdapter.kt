package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import com.mediguard.app.databinding.ItemNotificationCardBinding
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class NotificationAdapter(
    private var isAdmin: Boolean = false,
    private val onNotificationClick: (BroadcastNotificationDto) -> Unit,
    private val onDeleteClick: ((BroadcastNotificationDto) -> Unit)? = null
) : ListAdapter<BroadcastNotificationDto, NotificationAdapter.NotificationViewHolder>(DiffCallback) {

    fun setAdminMode(admin: Boolean) {
        if (this.isAdmin != admin) {
            this.isAdmin = admin
            notifyDataSetChanged()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NotificationViewHolder {
        val binding = ItemNotificationCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return NotificationViewHolder(binding)
    }

    override fun onBindViewHolder(holder: NotificationViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class NotificationViewHolder(
        private val binding: ItemNotificationCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: BroadcastNotificationDto) {
            binding.tvNotifTitle.text = item.title
            binding.tvNotifMessage.text = item.message
            binding.tvNotifTimestamp.text = formatTimestamp(item.scheduledAt ?: item.createdAt)

            val aud = item.targetAudience.trim()
            if (aud.startsWith("USER:", ignoreCase = true) ||
                (!aud.equals("ALL", ignoreCase = true) &&
                 !aud.equals("PATIENTS", ignoreCase = true) &&
                 !aud.equals("ADMINS", ignoreCase = true))) {
                binding.tvAudienceTag.visibility = View.VISIBLE
                binding.tvAudienceTag.text = "👤 Direct Patient Notification"
            } else if (aud.equals("PATIENTS", ignoreCase = true)) {
                binding.tvAudienceTag.visibility = View.VISIBLE
                binding.tvAudienceTag.text = "👥 Patients Only"
            } else {
                binding.tvAudienceTag.visibility = View.GONE
            }

            val isRead = item.isRead
            if (isRead) {
                binding.dotUnreadIndicator.visibility = View.GONE
                binding.cardNotification.setCardBackgroundColor(Color.parseColor("#F9FAFB"))
                binding.tvNotifTitle.setTextColor(Color.parseColor("#374151"))
            } else {
                binding.dotUnreadIndicator.visibility = View.VISIBLE
                binding.cardNotification.setCardBackgroundColor(Color.WHITE)
                binding.tvNotifTitle.setTextColor(Color.parseColor("#111827"))
            }

            val context = binding.root.context
            // Category iconography
            when (item.category) {
                "MAINTENANCE" -> {
                    binding.ivNotifCategoryIcon.setImageResource(android.R.drawable.ic_dialog_alert)
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_warning_bg)
                    val tint = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_warning_text)
                    binding.ivNotifCategoryIcon.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.ivNotifCategoryIcon.imageTintList = ColorStateList.valueOf(tint)
                }
                "IMPORTANT", "ALERT" -> {
                    binding.ivNotifCategoryIcon.setImageResource(android.R.drawable.ic_dialog_alert)
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_bg)
                    val tint = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_text)
                    binding.ivNotifCategoryIcon.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.ivNotifCategoryIcon.imageTintList = ColorStateList.valueOf(tint)
                }
                "NEW_FEATURE" -> {
                    binding.ivNotifCategoryIcon.setImageResource(R.drawable.ic_category_megaphone)
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_bg)
                    val tint = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_text)
                    binding.ivNotifCategoryIcon.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.ivNotifCategoryIcon.imageTintList = ColorStateList.valueOf(tint)
                }
                "REMINDER" -> {
                    binding.ivNotifCategoryIcon.setImageResource(R.drawable.ic_timeline_medicine)
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_bg)
                    val tint = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_text)
                    binding.ivNotifCategoryIcon.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.ivNotifCategoryIcon.imageTintList = ColorStateList.valueOf(tint)
                }
                else -> {
                    binding.ivNotifCategoryIcon.setImageResource(R.drawable.ic_category_megaphone)
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_bg)
                    val tint = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_text)
                    binding.ivNotifCategoryIcon.backgroundTintList = ColorStateList.valueOf(bg)
                    binding.ivNotifCategoryIcon.imageTintList = ColorStateList.valueOf(tint)
                }
            }

            binding.root.setOnClickListener {
                onNotificationClick(item)
            }

            if (isAdmin) {
                binding.btnDeleteNotif.visibility = View.VISIBLE
                binding.btnDeleteNotif.setOnClickListener {
                    onDeleteClick?.invoke(item)
                }
            } else {
                binding.btnDeleteNotif.visibility = View.GONE
                binding.btnDeleteNotif.setOnClickListener(null)
            }
        }

        private fun formatTimestamp(raw: String?): String {
            return com.mediguard.app.util.DateTimeUtils.formatToLocalDisplay(raw)
        }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<BroadcastNotificationDto>() {
            override fun areItemsTheSame(
                oldItem: BroadcastNotificationDto,
                newItem: BroadcastNotificationDto
            ): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(
                oldItem: BroadcastNotificationDto,
                newItem: BroadcastNotificationDto
            ): Boolean {
                return oldItem == newItem
            }
        }
    }
}
