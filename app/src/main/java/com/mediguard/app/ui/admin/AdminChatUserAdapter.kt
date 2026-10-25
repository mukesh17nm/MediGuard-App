package com.mediguard.app.ui.admin

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.remote.dto.AdminChatUserSummary
import com.mediguard.app.databinding.ItemAdminChatUserBinding
import com.mediguard.app.util.DateTimeUtils

class AdminChatUserAdapter(
    private val onOpenThread: (AdminChatUserSummary) -> Unit
) : ListAdapter<AdminChatUserSummary, AdminChatUserAdapter.ChatUserViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChatUserViewHolder {
        val binding = ItemAdminChatUserBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ChatUserViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ChatUserViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ChatUserViewHolder(
        private val binding: ItemAdminChatUserBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: AdminChatUserSummary) {
            val displayName = item.userDisplayName ?: "Patient (${item.userId.take(8)})"
            binding.tvUserName.text = displayName
            binding.tvUserAvatar.text = displayName.firstOrNull()?.uppercase() ?: "P"
            binding.tvUserEmail.text = item.userEmail ?: "UID: ${item.userId}"
            binding.tvMessageCountBadge.text = "${item.messageCount} msgs"
            binding.tvMessageSnippet.text = item.lastMessagePreview ?: "No message snippet available"
            binding.tvLastActiveDate.text = "Last active: ${DateTimeUtils.formatToLocalDisplay(item.lastMessageAt)}"

            binding.btnOpenThread.setOnClickListener {
                onOpenThread(item)
            }
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<AdminChatUserSummary>() {
        override fun areItemsTheSame(oldItem: AdminChatUserSummary, newItem: AdminChatUserSummary): Boolean {
            return oldItem.userId == newItem.userId
        }

        override fun areContentsTheSame(oldItem: AdminChatUserSummary, newItem: AdminChatUserSummary): Boolean {
            return oldItem == newItem
        }
    }
}
