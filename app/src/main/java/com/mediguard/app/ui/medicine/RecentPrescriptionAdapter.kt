package com.mediguard.app.ui.medicine

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.data.local.entity.DocumentEntity
import com.mediguard.app.databinding.ItemRecentPrescriptionBinding
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecentPrescriptionAdapter(
    private val onItemClick: (DocumentEntity) -> Unit
) : ListAdapter<DocumentEntity, RecentPrescriptionAdapter.ViewHolder>(DiffCallback) {

    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemRecentPrescriptionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(
        private val binding: ItemRecentPrescriptionBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DocumentEntity) {
            binding.tvDocFileName.text = item.fileName
            binding.tvDocDate.text = dateFormat.format(Date(item.createdAt))

            // Check if local file exists or show appropriate icon
            val localFile = File(item.objectPath)
            if (localFile.exists() && item.mimeType.startsWith("image")) {
                val bmp = BitmapFactory.decodeFile(localFile.absolutePath)
                if (bmp != null) {
                    binding.ivDocThumbnail.setImageBitmap(bmp)
                } else {
                    binding.ivDocThumbnail.setImageResource(R.drawable.ic_prescription_doc)
                }
            } else if (item.mimeType.contains("pdf")) {
                binding.ivDocThumbnail.setImageResource(R.drawable.ic_pdf_rounded)
            } else {
                binding.ivDocThumbnail.setImageResource(R.drawable.ic_prescription_doc)
            }

            binding.root.setOnClickListener {
                onItemClick(item)
            }
        }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<DocumentEntity>() {
            override fun areItemsTheSame(oldItem: DocumentEntity, newItem: DocumentEntity): Boolean {
                return oldItem.id == newItem.id
            }

            override fun areContentsTheSame(oldItem: DocumentEntity, newItem: DocumentEntity): Boolean {
                return oldItem == newItem
            }
        }
    }
}
