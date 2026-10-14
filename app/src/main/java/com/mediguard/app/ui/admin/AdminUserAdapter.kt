package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.databinding.ItemAdminUserBinding

class AdminUserAdapter(
    private val onToggleRoleClicked: (ProfileDto) -> Unit,
    private val onToggleSuspensionClicked: (ProfileDto) -> Unit
) : ListAdapter<ProfileDto, AdminUserAdapter.ViewHolder>(ProfileDiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAdminUserBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(private val binding: ItemAdminUserBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: ProfileDto) {
            val name = item.fullName?.ifBlank { null } ?: item.displayName?.ifBlank { null } ?: "MediGuard User"
            binding.tvUserName.text = name
            binding.tvUserEmail.text = item.email ?: "No email"

            val idSnippet = if (item.id.length > 8) "${item.id.take(4)}...${item.id.takeLast(4)}" else item.id
            binding.tvUserId.text = "UID: $idSnippet"

            val role = item.role ?: "USER"
            binding.tvUserRoleBadge.text = role
            if (role == "ADMIN") {
                binding.tvUserRoleBadge.setTextColor(Color.parseColor("#C62828"))
                binding.tvUserRoleBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#FFEBEE"))
                binding.btnToggleRole.text = "Demote to User"
            } else {
                binding.tvUserRoleBadge.setTextColor(Color.parseColor("#00695C"))
                binding.tvUserRoleBadge.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#E0F2F1"))
                binding.btnToggleRole.text = "Promote to Admin"
            }

            val isSuspended = item.isSuspended == true
            if (isSuspended) {
                binding.tvUserSuspendedBadge.visibility = View.VISIBLE
                binding.btnToggleSuspension.text = "Unsuspend"
                binding.btnToggleSuspension.setTextColor(Color.parseColor("#2E7D32"))
            } else {
                binding.tvUserSuspendedBadge.visibility = View.GONE
                binding.btnToggleSuspension.text = "Suspend"
                binding.btnToggleSuspension.setTextColor(Color.parseColor("#C62828"))
            }

            binding.btnToggleRole.setOnClickListener {
                onToggleRoleClicked(item)
            }

            binding.btnToggleSuspension.setOnClickListener {
                onToggleSuspensionClicked(item)
            }
        }
    }

    class ProfileDiffCallback : DiffUtil.ItemCallback<ProfileDto>() {
        override fun areItemsTheSame(oldItem: ProfileDto, newItem: ProfileDto) = oldItem.id == newItem.id
        override fun areContentsTheSame(oldItem: ProfileDto, newItem: ProfileDto) = oldItem == newItem
    }
}
