package com.mediguard.app.ui.history

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.mediguard.app.R
import com.mediguard.app.databinding.ItemCalendarDayBinding
import java.util.Date

class CalendarDayAdapter(
    private var days: List<CalendarDay> = emptyList(),
    private val onDayClick: (CalendarDay) -> Unit
) : RecyclerView.Adapter<CalendarDayAdapter.CalendarDayViewHolder>() {

    fun updateDays(newDays: List<CalendarDay>) {
        this.days = newDays
        notifyDataSetChanged()
    }

    class CalendarDayViewHolder(val binding: ItemCalendarDayBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CalendarDayViewHolder {
        val binding = ItemCalendarDayBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return CalendarDayViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CalendarDayViewHolder, position: Int) {
        val day = days[position]
        val binding = holder.binding

        binding.tvDayOfWeek.text = day.dayOfWeek
        binding.tvDayOfMonth.text = day.dayOfMonth.toString()

        if (day.isFuture) {
            binding.root.alpha = 0.35f
            binding.cardCalendarDay.isEnabled = false
        } else {
            binding.root.alpha = 1.0f
            binding.cardCalendarDay.isEnabled = true
        }

        val context = binding.root.context
        val isDark = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

        // Selection styling matching screenshot & Dark Mode adaptive
        if (day.isSelected) {
            val tealColor = if (isDark) Color.parseColor("#2DD4BF") else Color.parseColor("#00674F")
            val selectedBg = if (isDark) Color.parseColor("#064E3B") else Color.parseColor("#E8F8F0")
            binding.cardCalendarDay.strokeWidth = 3
            binding.cardCalendarDay.strokeColor = tealColor
            binding.cardCalendarDay.setCardBackgroundColor(selectedBg)
            binding.tvDayOfWeek.setTextColor(tealColor)
            binding.tvDayOfMonth.setTextColor(tealColor)
        } else {
            val unselectedBg = if (isDark) Color.parseColor("#1E293B") else Color.parseColor("#F8FAFC")
            val primaryText = if (isDark) Color.parseColor("#F8FAFC") else Color.parseColor("#0F172A")
            val secondaryText = if (isDark) Color.parseColor("#94A3B8") else Color.parseColor("#64748B")
            binding.cardCalendarDay.strokeWidth = 0
            binding.cardCalendarDay.strokeColor = Color.TRANSPARENT
            binding.cardCalendarDay.setCardBackgroundColor(unselectedBg)
            binding.tvDayOfWeek.setTextColor(secondaryText)
            binding.tvDayOfMonth.setTextColor(primaryText)
        }

        // Status indicator
        when (day.outcome) {
            DayOutcome.ALL_TAKEN -> {
                binding.ivStatusDot.setImageResource(R.drawable.ic_status_dot)
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(Color.parseColor("#10B981"))
                binding.ivStatusDot.contentDescription = "All doses taken"
            }
            DayOutcome.PENDING -> {
                binding.ivStatusDot.setImageResource(R.drawable.ic_status_dot)
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(Color.parseColor("#F59E0B"))
                binding.ivStatusDot.contentDescription = "Pending scheduled doses"
            }
            DayOutcome.MISSED -> {
                binding.ivStatusDot.setImageResource(R.drawable.ic_status_dot)
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(Color.parseColor("#EF4444"))
                binding.ivStatusDot.contentDescription = "One or more missed doses"
            }
            DayOutcome.MIXED -> {
                binding.ivStatusDot.setImageResource(R.drawable.ic_status_dot_mixed)
                binding.ivStatusDot.imageTintList = null
                binding.ivStatusDot.contentDescription = "Mixed dose outcomes"
            }
            DayOutcome.NEUTRAL -> {
                binding.ivStatusDot.setImageResource(R.drawable.ic_status_dot)
                binding.ivStatusDot.imageTintList = ColorStateList.valueOf(Color.parseColor("#D1D5DB"))
                binding.ivStatusDot.contentDescription = "No scheduled doses"
            }
        }

        binding.cardCalendarDay.setOnClickListener {
            if (!day.isFuture) {
                onDayClick(day)
            }
        }
    }

    override fun getItemCount(): Int = days.size
}
