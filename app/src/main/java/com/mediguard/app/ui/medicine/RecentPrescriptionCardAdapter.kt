package com.mediguard.app.ui.medicine

import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.data.local.entity.DocumentEntity
import com.mediguard.app.databinding.ItemRecentPrescriptionCardBinding
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RecentPrescriptionCardAdapter(
    private val onItemClick: (DocumentEntity) -> Unit,
    private val onDeleteClick: ((DocumentEntity) -> Unit)? = null
) : ListAdapter<DocumentEntity, RecentPrescriptionCardAdapter.ViewHolder>(DiffCallback) {

    private val dateFormat = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemRecentPrescriptionCardBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position), position, itemCount)
    }

    inner class ViewHolder(
        private val binding: ItemRecentPrescriptionCardBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(item: DocumentEntity, position: Int, total: Int) {
            val titleStr = if (!item.title.isNullOrBlank()) {
                item.title
            } else {
                "Prescription #${total - position}"
            }
            binding.tvPrescriptionTitle.text = titleStr
            binding.tvPrescriptionDate.text = dateFormat.format(Date(item.createdAt))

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
                    binding.ivPrescriptionPhoto.setImageBitmap(bmp)
                    binding.ivPrescriptionPhoto.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                } else {
                    binding.ivPrescriptionPhoto.setImageResource(R.drawable.ic_prescription_doc)
                    binding.ivPrescriptionPhoto.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                }
            } else if (item.mimeType.contains("pdf")) {
                binding.ivPrescriptionPhoto.setImageResource(R.drawable.ic_pdf_rounded)
                binding.ivPrescriptionPhoto.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            } else {
                binding.ivPrescriptionPhoto.setImageResource(R.drawable.ic_prescription_doc)
                binding.ivPrescriptionPhoto.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            }

            if (!item.ocrText.isNullOrBlank() || item.status == "SAVED" || item.status == "SCANNED") {
                binding.tvStatusBadge.text = "✓ Analyzed"
                binding.tvStatusBadge.setBackgroundResource(R.drawable.bg_pill_green)
                binding.tvStatusBadge.setTextColor(Color.parseColor("#047857"))
                binding.tvStatusBadge.visibility = View.VISIBLE
            } else {
                binding.tvStatusBadge.text = "Ready to scan"
                binding.tvStatusBadge.setBackgroundResource(R.drawable.bg_pill_grey)
                binding.tvStatusBadge.setTextColor(Color.parseColor("#475569"))
                binding.tvStatusBadge.visibility = View.VISIBLE
            }

            binding.root.setOnClickListener {
                onItemClick(item)
            }

            binding.btnDeletePrescription.setOnClickListener {
                onDeleteClick?.invoke(item)
            }
        }
    }

    companion object {
        private val DiffCallback = object : DiffUtil.ItemCallback<DocumentEntity>() {
            override fun areItemsTheSame(oldItem: DocumentEntity, newItem: DocumentEntity): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: DocumentEntity, newItem: DocumentEntity): Boolean =
                oldItem == newItem
        }
    }
}
