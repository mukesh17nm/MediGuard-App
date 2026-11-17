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
import com.mediguard.app.domain.medicine.CalculatedMedicineStatus
import com.mediguard.app.domain.medicine.DosageForm
import com.mediguard.app.domain.medicine.MedicineStatusHelper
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

            // Dynamic status calculation
            val effectiveStatus = MedicineStatusHelper.getEffectiveStatus(medicine)
            binding.tvStatus.text = effectiveStatus.displayName

            // Format dates
            val startStr = dateFormatter.format(Date(medicine.startDate))
            val endDate = medicine.endDate
            val dateStr = if (endDate != null && endDate > 0) {
                "$startStr - ${dateFormatter.format(Date(endDate))}"
            } else {
                "Starts $startStr (Continuous)"
            }
            binding.tvDates.text = dateStr

            // Actual schedule times
            if (scheduleTimes.isNotEmpty()) {
                binding.tvTimes.text = scheduleTimes.joinToString(" • ")
            } else if (medicine.frequency.isNotBlank()) {
                binding.tvTimes.text = medicine.frequency
            } else {
                binding.tvTimes.text = "Scheduled Daily"
            }

            // Status pill styling
            val context = binding.root.context
            when (effectiveStatus) {
                CalculatedMedicineStatus.ACTIVE -> {
                    binding.cardStatusPill.setCardBackgroundColor(
                        androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_bg)
                    )
                    binding.tvStatus.setTextColor(
                        androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_success_text)
                    )
                    binding.viewStatusDot.setBackgroundResource(com.mediguard.app.R.drawable.bg_circle_green)
                }
                CalculatedMedicineStatus.COMPLETED -> {
                    binding.cardStatusPill.setCardBackgroundColor(
                        androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_neutral_bg)
                    )
                    binding.tvStatus.setTextColor(
                        androidx.core.content.ContextCompat.getColor(context, com.mediguard.app.R.color.badge_neutral_text)
                    )
                    binding.viewStatusDot.setBackgroundResource(com.mediguard.app.R.drawable.bg_circle_gray)
                }
                CalculatedMedicineStatus.EXPIRED -> {
                    binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#FEE2E2"))
                    binding.tvStatus.setTextColor(Color.parseColor("#DC2626"))
                    binding.viewStatusDot.setBackgroundResource(com.mediguard.app.R.drawable.bg_pill_red)
                }
                CalculatedMedicineStatus.PAUSED -> {
                    binding.cardStatusPill.setCardBackgroundColor(Color.parseColor("#FEF3C7"))
                    binding.tvStatus.setTextColor(Color.parseColor("#D97706"))
                    binding.viewStatusDot.setBackgroundResource(com.mediguard.app.R.drawable.bg_pill_yellow)
                }
            }

            // Display tablet photo or styled form vector icon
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
                val dosageForm = DosageForm.resolve(medicine.unit, medicine.instructions, medicine.name)
                val density = binding.root.context.resources.displayMetrics.density
                val size26dp = (26 * density).toInt()
                val lp = android.widget.FrameLayout.LayoutParams(size26dp, size26dp).apply {
                    gravity = android.view.Gravity.CENTER
                }
                binding.ivPillIcon.layoutParams = lp
                binding.ivPillIcon.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE

                dosageForm.applyToImageView(
                    imageView = binding.ivPillIcon,
                    cardView = binding.cardPillIcon,
                    preferCataloguePng = true
                )
            }

            binding.ivMenu.setOnClickListener {
                onMenuClick(medicine, it)
            }
            binding.cardMenu.setOnClickListener {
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
