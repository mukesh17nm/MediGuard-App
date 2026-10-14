package com.mediguard.app.ui.medicine

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.databinding.ItemMedicineBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MedicineAdapter(
    private val onItemClick: (MedicineEntity) -> Unit = {},
    private val onMenuClick: (MedicineEntity, View) -> Unit = { _, _ -> }
) : ListAdapter<MedicineEntity, MedicineAdapter.MedicineViewHolder>(MedicineDiffCallback()) {

    private var scheduleTimesMap: Map<String, List<String>> = emptyMap()

    fun updateScheduleTimes(map: Map<String, List<String>>) {
        scheduleTimesMap = map
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MedicineViewHolder {
        val binding = ItemMedicineBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return MedicineViewHolder(binding, onItemClick, onMenuClick)
    }

    override fun onBindViewHolder(holder: MedicineViewHolder, position: Int) {
        val medicine = getItem(position)
        val times = scheduleTimesMap[medicine.id] ?: emptyList()
        holder.bind(medicine, times)
    }

    class MedicineViewHolder(
        private val binding: ItemMedicineBinding,
        private val onItemClick: (MedicineEntity) -> Unit,
        private val onMenuClick: (MedicineEntity, View) -> Unit
    ) : RecyclerView.ViewHolder(binding.root) {

        private val dateFormatter = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

        fun bind(medicine: MedicineEntity, scheduleTimes: List<String>) {
            binding.tvMedicineName.text = medicine.name
            binding.tvDosage.text = "${medicine.strength} • ${medicine.frequency}"
            binding.tvStatus.text = medicine.status

            // Format dates
            val startStr = dateFormatter.format(Date(medicine.startDate))
            val dateStr = if (medicine.endDate != null && medicine.endDate!! > 0) {
                "$startStr - ${dateFormatter.format(Date(medicine.endDate!!))}"
            } else {
                "Starts $startStr (Continuous)"
            }
            binding.tvDates.text = dateStr

            // Actual schedule times
            if (scheduleTimes.isNotEmpty()) {
                binding.tvTimes.text = scheduleTimes.joinToString(" • ")
            } else {
                binding.tvTimes.text = when {
                    medicine.frequency.contains("3") -> "08:00 AM • 01:00 PM • 08:00 PM"
                    medicine.frequency.contains("2") -> "08:00 AM • 08:00 PM"
                    medicine.frequency.contains("1") -> "08:00 AM"
                    else -> "Scheduled Daily"
                }
            }

            // Status pill styling
            val isCompleted = medicine.status.equals("Completed", ignoreCase = true)
            if (isCompleted) {
                binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#F3F4F6"))
                binding.tvStatus.setTextColor(Color.parseColor("#6B7280"))
                binding.cardPillIcon.setCardBackgroundColor(Color.parseColor("#E0E7FF"))
            } else {
                binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#DCFCE7"))
                binding.tvStatus.setTextColor(Color.parseColor("#10B981"))
                binding.cardPillIcon.setCardBackgroundColor(Color.parseColor("#DCFCE7"))
            }

            // Display tablet photo or default vector
            val instructions = medicine.instructions.orEmpty()
            var photoLoaded = false
            if (instructions.startsWith("IMG:")) {
                val photoPath = instructions.substringAfter("IMG:").substringBefore("|")
                val photoFile = java.io.File(photoPath)
                if (photoFile.exists()) {
                    val bmp = android.graphics.BitmapFactory.decodeFile(photoFile.absolutePath)
                    if (bmp != null) {
                        binding.ivPillIcon.setImageBitmap(bmp)
                        binding.ivPillIcon.imageTintList = null
                        binding.ivPillIcon.scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                        binding.ivPillIcon.layoutParams = android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT
                        )
                        photoLoaded = true
                    }
                }
            }

            if (!photoLoaded) {
                binding.ivPillIcon.setImageResource(android.R.drawable.ic_menu_agenda)
                binding.ivPillIcon.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                val density = binding.root.context.resources.displayMetrics.density
                val size24dp = (24 * density).toInt()
                val lp = android.widget.FrameLayout.LayoutParams(size24dp, size24dp).apply {
                    gravity = android.view.Gravity.CENTER
                }
                binding.ivPillIcon.layoutParams = lp
                if (isCompleted) {
                    binding.ivPillIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#4F46E5"))
                } else {
                    binding.ivPillIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
                }
            }

            binding.ivMenu.setOnClickListener {
                onMenuClick(medicine, it)
            }

            binding.root.setOnClickListener {
                onItemClick(medicine)
            }
        }
    }

    class MedicineDiffCallback : DiffUtil.ItemCallback<MedicineEntity>() {
        override fun areItemsTheSame(oldItem: MedicineEntity, newItem: MedicineEntity): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: MedicineEntity, newItem: MedicineEntity): Boolean {
            return oldItem == newItem
        }
    }
}
