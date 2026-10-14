package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.data.remote.dto.LoginActivityDto
import com.mediguard.app.databinding.ItemTimelineActivityBinding
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class UserTimelineAdapter : ListAdapter<LoginActivityDto, UserTimelineAdapter.TimelineViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TimelineViewHolder {
        val binding = ItemTimelineActivityBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return TimelineViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TimelineViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class TimelineViewHolder(
        private val binding: ItemTimelineActivityBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: LoginActivityDto) {
            val context = binding.root.context
            val successBg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_bg)
            val successText = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_text)
            val errorBg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_bg)
            val errorText = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_text)
            val infoBg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_bg)
            val infoText = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_text)
            val warningBg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_warning_bg)
            val warningText = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_warning_text)
            val neutralBg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_neutral_bg)
            val neutralText = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_neutral_text)

            when (item.eventType.uppercase()) {
                "LOGIN" -> {
                    binding.tvTimelineTitle.text = "User logged in"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_timeline_login)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(successBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(successText)
                }
                "LOGOUT" -> {
                    binding.tvTimelineTitle.text = "User logged out"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_timeline_logout)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(errorBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(errorText)
                }
                "MEDICINE_ADDED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Medicine Added"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_timeline_medicine)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(infoBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(infoText)
                }
                "MEDICINE_UPDATED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Medicine Updated"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_timeline_medicine)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(warningBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(warningText)
                }
                "MEDICINE_DELETED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Medicine Removed"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_timeline_medicine)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(errorBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(errorText)
                }
                "REMINDER_CHANGED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Reminders Configured"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_notification_bell)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(infoBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(infoText)
                }
                "DOSE_TAKEN" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Dose Taken"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_check_circle_teal)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(successBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(successText)
                }
                "DOSE_SKIPPED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Dose Skipped"
                    binding.ivTimelineIcon.setImageResource(android.R.drawable.ic_media_pause)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(neutralBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(neutralText)
                }
                "DOSE_MISSED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Dose Missed"
                    binding.ivTimelineIcon.setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(errorBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(errorText)
                }
                "PRESCRIPTION_UPLOADED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Prescription Uploaded"
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_prescription_doc)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(infoBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(infoText)
                }
                "PROFILE_UPDATED" -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else "Profile Updated"
                    binding.ivTimelineIcon.setImageResource(R.drawable.avatar_placeholder)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(infoBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(infoText)
                }
                else -> {
                    binding.tvTimelineTitle.text = if (!item.platform.isNullOrBlank() && item.platform != "Android") item.platform else item.eventType.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
                    binding.ivTimelineIcon.setImageResource(R.drawable.ic_clock_recent)
                    binding.ivTimelineIcon.backgroundTintList = ColorStateList.valueOf(neutralBg)
                    binding.ivTimelineIcon.imageTintList = ColorStateList.valueOf(neutralText)
                }
            }

            binding.tvTimelineTimestamp.text = formatTimestamp(item.createdAt)

            val details = buildString {
                if (!item.deviceInfo.isNullOrBlank()) {
                    append(item.deviceInfo)
                }
                if (!item.city.isNullOrBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(item.city)
                }
            }
            binding.tvTimelineDetails.text = if (details.isNotBlank()) details else "Android activity"
        }

        private fun formatTimestamp(raw: String?): String {
            return com.mediguard.app.util.DateTimeUtils.formatToLocalDisplay(raw)
        }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<LoginActivityDto>() {
            override fun areItemsTheSame(oldItem: LoginActivityDto, newItem: LoginActivityDto): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: LoginActivityDto, newItem: LoginActivityDto): Boolean {
                return oldItem == newItem
            }
        }
    }
}
