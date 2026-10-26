package com.mediguard.app.ui.history

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentHistoryBinding
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryFragment : Fragment() {
    private var _binding: FragmentHistoryBinding? = null
    private val binding get() = _binding!!

    private val viewModel: HistoryViewModel by viewModels {
        ViewModelFactory(requireActivity().application as com.mediguard.app.MediGuardApplication)
    }

    private lateinit var adapter: HistoryAdapter
    private lateinit var calendarAdapter: CalendarDayAdapter

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHistoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = HistoryAdapter()
        binding.rvTimeline.layoutManager = LinearLayoutManager(requireContext())
        binding.rvTimeline.adapter = adapter

        calendarAdapter = CalendarDayAdapter { day ->
            viewModel.selectDate(day)
        }
        binding.rvCalendarDays.adapter = calendarAdapter

        // Month Navigation
        binding.btnPrevMonth.setOnClickListener {
            viewModel.navigatePreviousMonth()
        }

        binding.btnNextMonth.setOnClickListener {
            viewModel.navigateNextMonth()
        }

        // Segmented Tab Clicks
        binding.btnDay.setOnClickListener {
            viewModel.setPeriod(HistoryPeriod.DAY)
        }

        binding.btnWeek.setOnClickListener {
            viewModel.setPeriod(HistoryPeriod.WEEK)
        }

        // Date Navigation
        binding.btnPrevDate.setOnClickListener {
            viewModel.navigatePrevious()
        }

        binding.btnNextDate.setOnClickListener {
            viewModel.navigateNext()
        }

        // Delete History
        binding.btnDeleteHistory.setOnClickListener {
            val currentState = viewModel.uiState.value
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Clear Dose History?")
                .setMessage("Are you sure you want to clear dose records for ${currentState.dateLabel}? Your active medicines and reminder schedules will NOT be deleted.")
                .setPositiveButton("Clear") { _, _ ->
                    viewModel.clearHistoryForCurrentPeriod()
                    Toast.makeText(requireContext(), "History cleared for selected period", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // View Calendar Picker
        binding.btnViewCalendar.setOnClickListener {
            val picker = com.google.android.material.datepicker.MaterialDatePicker.Builder.datePicker()
                .setTitleText("Select Date for Adherence History")
                .setSelection(viewModel.getSelectedDateMillis())
                .build()

            picker.addOnPositiveButtonClickListener { selection ->
                viewModel.selectTimestamp(selection)
            }
            picker.show(childFragmentManager, "ADHERENCE_DATE_PICKER")
        }

        // See All Doses Toggle
        binding.tvSeeAllDoses.setOnClickListener {
            if (viewModel.uiState.value.period != HistoryPeriod.WEEK) {
                viewModel.setPeriod(HistoryPeriod.WEEK)
            } else {
                binding.rvTimeline.smoothScrollToPosition(0)
            }
        }

        observeViewModel()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    updateSegmentedButtons(state.period)

                    binding.tvMonthYear.text = state.monthYearLabel
                    binding.btnNextMonth.isEnabled = state.canNavigateNextMonth
                    binding.btnNextMonth.alpha = if (state.canNavigateNextMonth) 1.0f else 0.35f

                    calendarAdapter.updateDays(state.calendarDays)
                    val selectedIdx = state.calendarDays.indexOfFirst { it.isSelected }
                    if (selectedIdx != -1) {
                        binding.rvCalendarDays.scrollToPosition(selectedIdx)
                    }

                    binding.tvDateRange.text = state.dateLabel
                    binding.btnNextDate.isEnabled = state.canNavigateNext
                    binding.btnNextDate.alpha = if (state.canNavigateNext) 1.0f else 0.35f

                    binding.adherenceRing.progress = state.adherencePercent
                    binding.tvAdherencePercent.text = "${state.adherencePercent}%"

                    binding.tvTakenCount.text = state.takenCount.toString()
                    binding.tvPendingCount.text = state.pendingCount.toString()
                    binding.tvMissedCount.text = state.missedCount.toString()

                    val timeSdf = if (state.period == HistoryPeriod.DAY) {
                        SimpleDateFormat("hh:mm a", Locale.getDefault())
                    } else {
                        SimpleDateFormat("EEE, hh:mm a", Locale.getDefault())
                    }

                    val historyItems = state.items.map {
                        HistoryItem(
                            id = it.history.id,
                            medicationName = it.medicine.name,
                            dosage = it.medicine.dose.ifEmpty { it.medicine.strength },
                            time = timeSdf.format(Date(it.history.scheduledTimeMs)),
                            status = it.history.status
                        )
                    }

                    adapter.updateList(historyItems)

                    if (historyItems.isEmpty()) {
                        binding.layoutEmptyHistory.visibility = View.VISIBLE
                        binding.rvTimeline.visibility = View.GONE
                    } else {
                        binding.layoutEmptyHistory.visibility = View.GONE
                        binding.rvTimeline.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun updateSegmentedButtons(period: HistoryPeriod) {
        val selectedBg = Color.parseColor("#00695C")
        val unselectedBg = Color.TRANSPARENT
        val selectedText = Color.WHITE
        val unselectedText = Color.parseColor("#6B7280")

        if (period == HistoryPeriod.DAY) {
            binding.btnDay.setCardBackgroundColor(selectedBg)
            binding.tvDay.setTextColor(selectedText)
            binding.btnWeek.setCardBackgroundColor(unselectedBg)
            binding.tvWeek.setTextColor(unselectedText)
        } else {
            binding.btnDay.setCardBackgroundColor(unselectedBg)
            binding.tvDay.setTextColor(unselectedText)
            binding.btnWeek.setCardBackgroundColor(selectedBg)
            binding.tvWeek.setTextColor(selectedText)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}