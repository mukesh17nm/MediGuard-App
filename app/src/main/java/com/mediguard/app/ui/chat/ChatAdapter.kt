package com.mediguard.app.ui.chat

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.data.local.entity.MessageEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChatAdapter : ListAdapter<MessageEntity, ChatAdapter.ViewHolder>(DiffCallback) {

    private val timeFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val userLayout: LinearLayout = view.findViewById(R.id.userMessageLayout)
        val assistantLayout: LinearLayout = view.findViewById(R.id.assistantMessageLayout)
        val tvUserText: TextView = view.findViewById(R.id.tvUserText)
        val tvAssistantText: TextView = view.findViewById(R.id.tvAssistantText)
        val tvUserTime: TextView = view.findViewById(R.id.tvUserTime)
        val tvAssistantTime: TextView = view.findViewById(R.id.tvAssistantTime)

        init {
            tvAssistantText.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }

        fun bind(msg: MessageEntity) {
            val formattedTime = timeFormat.format(Date(msg.timestamp))
            if (msg.isFromUser) {
                userLayout.visibility = View.VISIBLE
                assistantLayout.visibility = View.GONE
                tvUserText.text = msg.content
                tvUserTime.text = formattedTime
            } else {
                userLayout.visibility = View.GONE
                assistantLayout.visibility = View.VISIBLE
                tvAssistantText.text = com.mediguard.app.util.MarkdownRenderer.render(itemView.context, msg.content, hideSources = false)
                tvAssistantTime.text = formattedTime
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_chat_message, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    companion object DiffCallback : DiffUtil.ItemCallback<MessageEntity>() {
        override fun areItemsTheSame(oldItem: MessageEntity, newItem: MessageEntity): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: MessageEntity, newItem: MessageEntity): Boolean {
            return oldItem == newItem
        }
    }
}