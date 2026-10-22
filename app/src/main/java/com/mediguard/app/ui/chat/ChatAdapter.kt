package com.mediguard.app.ui.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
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
        val cardUserImage: View = view.findViewById(R.id.cardUserImage)
        val ivUserAttachedImage: ImageView = view.findViewById(R.id.ivUserAttachedImage)
        val btnCopyAssistant: View = view.findViewById(R.id.btnCopyAssistant)
        val cardAssistantBubble: View = view.findViewById(R.id.cardAssistantBubble)

        init {
            tvAssistantText.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }

        fun bind(msg: MessageEntity) {
            val formattedTime = timeFormat.format(Date(msg.timestamp))
            if (msg.isFromUser) {
                userLayout.visibility = View.VISIBLE
                assistantLayout.visibility = View.GONE
                tvUserTime.text = formattedTime

                // Check for embedded photo URI [IMAGE:uri]
                val imageMatch = Regex("""^\[IMAGE:([^\]]+)\]\s*""").find(msg.content)
                if (imageMatch != null) {
                    val uriString = imageMatch.groupValues[1]
                    val remainingText = msg.content.substring(imageMatch.range.last + 1).trim()
                    cardUserImage.visibility = View.VISIBLE
                    runCatching {
                        val parsedUri = Uri.parse(uriString)
                        ivUserAttachedImage.setImageURI(parsedUri)
                    }.onFailure {
                        cardUserImage.visibility = View.GONE
                    }

                    if (remainingText.isNotEmpty()) {
                        tvUserText.visibility = View.VISIBLE
                        tvUserText.text = remainingText
                    } else {
                        tvUserText.visibility = View.GONE
                    }
                } else {
                    cardUserImage.visibility = View.GONE
                    tvUserText.visibility = View.VISIBLE
                    tvUserText.text = msg.content
                }
            } else {
                userLayout.visibility = View.GONE
                assistantLayout.visibility = View.VISIBLE
                tvAssistantText.text = com.mediguard.app.util.MarkdownRenderer.render(itemView.context, msg.content, hideSources = false)
                tvAssistantTime.text = formattedTime

                btnCopyAssistant.setOnClickListener {
                    copyToClipboard(itemView.context, msg.content)
                }

                cardAssistantBubble.setOnLongClickListener {
                    copyToClipboard(itemView.context, msg.content)
                    true
                }
            }
        }
    }

    private fun copyToClipboard(context: Context, text: String) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = ClipData.newPlainText("MediGuard AI Reply", text)
            clipboard?.setPrimaryClip(clip)
            Toast.makeText(context, "Copied reply to clipboard", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(context, "Failed to copy text", Toast.LENGTH_SHORT).show()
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