package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.databinding.ItemAdminFeedbackBinding

class AdminFeedbackAdapter(
    private val onReviewClicked: (FeedbackDto) -> Unit
) : ListAdapter<FeedbackDto, AdminFeedbackAdapter.ViewHolder>(FeedbackDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAdminFeedbackBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemAdminFeedbackBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FeedbackDto) {
            binding.tvFeedbackSubject.text = item.subject
            binding.tvFeedbackMessage.text = item.message
            binding.tvFeedbackDate.text = item.createdAt?.take(10) ?: "Recent"

            // User ID snippet
            val userSnippet = if (item.userId.length > 8) "${item.userId.take(4)}...${item.userId.takeLast(4)}" else item.userId
            binding.tvFeedbackUser.text = "User: $userSnippet"

            // Rating
            binding.ratingBarItem.rating = (item.rating ?: 5).toFloat()

            val context = binding.root.context
            // Category tag
            binding.tvFeedbackCategory.text = item.category.replace("_", " ")
            when (item.category) {
                "BUG_REPORT" -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_text)
                    binding.tvFeedbackCategory.setTextColor(text)
                    binding.tvFeedbackCategory.backgroundTintList = ColorStateList.valueOf(bg)
                }
                "FEATURE_REQUEST" -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_text)
                    binding.tvFeedbackCategory.setTextColor(text)
                    binding.tvFeedbackCategory.backgroundTintList = ColorStateList.valueOf(bg)
                }
                "USABILITY" -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_text)
                    binding.tvFeedbackCategory.setTextColor(text)
                    binding.tvFeedbackCategory.backgroundTintList = ColorStateList.valueOf(bg)
                }
                else -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_text)
                    binding.tvFeedbackCategory.setTextColor(text)
                    binding.tvFeedbackCategory.backgroundTintList = ColorStateList.valueOf(bg)
                }
            }

            // Status tag
            binding.tvFeedbackStatus.text = item.status
            when (item.status) {
                "PENDING" -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_warning_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_warning_text)
                    binding.tvFeedbackStatus.setTextColor(text)
                    binding.tvFeedbackStatus.backgroundTintList = ColorStateList.valueOf(bg)
                }
                "REVIEWED" -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_text)
                    binding.tvFeedbackStatus.setTextColor(text)
                    binding.tvFeedbackStatus.backgroundTintList = ColorStateList.valueOf(bg)
                }
                "RESOLVED" -> {
                    val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_bg)
                    val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_text)
                    binding.tvFeedbackStatus.setTextColor(text)
                    binding.tvFeedbackStatus.backgroundTintList = ColorStateList.valueOf(bg)
                }
            }

            binding.btnUpdateFeedbackStatus.setOnClickListener {
                onReviewClicked(item)
            }
        }
    }

    class FeedbackDiffCallback : DiffUtil.ItemCallback<FeedbackDto>() {
        override fun areItemsTheSame(oldItem: FeedbackDto, newItem: FeedbackDto) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: FeedbackDto, newItem: FeedbackDto) = oldItem == newItem
    }
}
