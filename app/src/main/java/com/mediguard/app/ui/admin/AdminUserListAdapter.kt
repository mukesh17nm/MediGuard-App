package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.databinding.ItemAdminUserCardBinding
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class AdminUserListAdapter(
    private val onUserClicked: (ProfileDto) -> Unit
) : ListAdapter<ProfileDto, AdminUserListAdapter.UserViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): UserViewHolder {
        val binding = ItemAdminUserCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return UserViewHolder(binding)
    }

    override fun onBindViewHolder(holder: UserViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class UserViewHolder(
        private val binding: ItemAdminUserCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ProfileDto) {
            val name = item.fullName ?: item.displayName ?: "User"
            binding.tvUserCardName.text = name
            binding.tvUserCardEmail.text = item.email ?: "No email"

            val initial = name.firstOrNull()?.uppercaseChar()?.toString() ?: "U"
            binding.tvUserCardAvatar.text = initial

            val context = binding.root.context
            // Role Badge
            val isAdmin = item.role == "ADMIN"
            if (isAdmin) {
                binding.tvUserCardRoleBadge.text = "Admin"
                val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_bg)
                val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_purple_text)
                binding.tvUserCardRoleBadge.backgroundTintList = ColorStateList.valueOf(bg)
                binding.tvUserCardRoleBadge.setTextColor(text)
            } else {
                binding.tvUserCardRoleBadge.text = "Patient"
                val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_bg)
                val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_info_text)
                binding.tvUserCardRoleBadge.backgroundTintList = ColorStateList.valueOf(bg)
                binding.tvUserCardRoleBadge.setTextColor(text)
            }

            // Status Badge
            val isSuspended = item.isSuspended == true
            if (isSuspended) {
                binding.tvUserCardStatusBadge.text = "Suspended"
                val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_bg)
                val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_error_text)
                binding.tvUserCardStatusBadge.backgroundTintList = ColorStateList.valueOf(bg)
                binding.tvUserCardStatusBadge.setTextColor(text)
            } else {
                binding.tvUserCardStatusBadge.text = "Active"
                val bg = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_bg)
                val text = androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_text)
                binding.tvUserCardStatusBadge.backgroundTintList = ColorStateList.valueOf(bg)
                binding.tvUserCardStatusBadge.setTextColor(text)
            }

            // Date
            binding.tvUserCardDate.text = formatRegistrationDate(item.createdAt)

            binding.root.setOnClickListener {
                onUserClicked(item)
            }
        }

        private fun formatRegistrationDate(raw: String?): String {
            return com.mediguard.app.util.DateTimeUtils.formatToLocalDisplay(raw)
        }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<ProfileDto>() {
            override fun areItemsTheSame(oldItem: ProfileDto, newItem: ProfileDto): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: ProfileDto, newItem: ProfileDto): Boolean {
                return oldItem == newItem
            }
        }
    }
}
