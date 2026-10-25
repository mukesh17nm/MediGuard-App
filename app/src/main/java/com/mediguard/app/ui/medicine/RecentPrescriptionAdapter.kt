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
            val displayName = if (!item.title.isNullOrBlank()) {
                item.title
            } else if (item.fileName.startsWith("prescription_")) {
                "Prescription"
            } else {
                item.fileName
            }
            binding.tvDocFileName.text = displayName
            binding.tvDocDate.text = dateFormat.format(Date(item.createdAt))

            val context = binding.root.context
            val localFile = item.localPath?.let { File(it) }?.takeIf { it.exists() }
                ?: File(context.filesDir, "prescriptions/${item.fileName}").takeIf { it.exists() }
                ?: File(context.cacheDir, "prescriptions/${item.fileName}").takeIf { it.exists() }

            if (localFile != null && item.mimeType.startsWith("image")) {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = 2
                }
                val bmp = BitmapFactory.decodeFile(localFile.absolutePath, options)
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

            when (item.status) {
                "SAVED" -> {
                    binding.ivDocTypeIcon.setImageResource(R.drawable.ic_check_circle_teal)
                    binding.ivDocTypeIcon.visibility = android.view.View.VISIBLE
                }
                "SCANNED" -> {
                    binding.ivDocTypeIcon.setImageResource(R.drawable.ic_check_circle_teal)
                    binding.ivDocTypeIcon.visibility = android.view.View.VISIBLE
                }
                else -> {
                    binding.ivDocTypeIcon.visibility = android.view.View.GONE
                }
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
