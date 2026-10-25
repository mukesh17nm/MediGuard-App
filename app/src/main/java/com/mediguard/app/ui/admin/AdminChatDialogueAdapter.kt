package com.mediguard.app.ui.admin

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.remote.dto.MessageDto
import com.mediguard.app.databinding.ItemAdminChatDialogueBinding
import com.mediguard.app.util.DateTimeUtils

class AdminChatDialogueAdapter : ListAdapter<MessageDto, AdminChatDialogueAdapter.DialogueViewHolder>(DiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): DialogueViewHolder {
        val binding = ItemAdminChatDialogueBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return DialogueViewHolder(binding)
    }

    override fun onBindViewHolder(holder: DialogueViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class DialogueViewHolder(
        private val binding: ItemAdminChatDialogueBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: MessageDto) {
            val formattedTime = DateTimeUtils.formatToLocalDisplay(item.createdAt)

            if (item.isFromUser) {
                binding.layoutUserMsg.visibility = View.VISIBLE
                binding.layoutAiMsg.visibility = View.GONE
                binding.tvUserMsgContent.text = item.content
                binding.tvUserMsgTime.text = formattedTime
            } else {
                binding.layoutAiMsg.visibility = View.VISIBLE
                binding.layoutUserMsg.visibility = View.GONE
                binding.tvAiMsgContent.text = item.content
                binding.tvAiMsgTime.text = formattedTime
            }
        }
    }

    companion object DiffCallback : DiffUtil.ItemCallback<MessageDto>() {
        override fun areItemsTheSame(oldItem: MessageDto, newItem: MessageDto): Boolean {
            return oldItem.id == newItem.id || (oldItem.timestamp == newItem.timestamp && oldItem.content == newItem.content)
        }

        override fun areContentsTheSame(oldItem: MessageDto, newItem: MessageDto): Boolean {
            return oldItem == newItem
        }
    }
}
