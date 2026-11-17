package com.mediguard.app.ui.medicine

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.addTextChangedListener
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.databinding.FragmentMedicinesBinding
import com.mediguard.app.domain.medicine.CalculatedMedicineStatus
import com.mediguard.app.domain.medicine.MedicineStatusHelper
import kotlinx.coroutines.launch

class MedicinesFragment : Fragment() {
    private var _binding: FragmentMedicinesBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MedicineViewModel by viewModels {
        ViewModelFactory(requireActivity().application as com.mediguard.app.MediGuardApplication)
    }

    private lateinit var adapter: MedicineAdapter
    private var rawMedicines: List<MedicineEntity> = emptyList()
    private var selectedFilter: MedicineFilter = MedicineFilter.ALL
    private var searchQuery: String = ""

    enum class MedicineFilter { ALL, ACTIVE, COMPLETED, EXPIRED, PAUSED }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentMedicinesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupListeners()
        observeViewModel()
    }

    private fun setupRecyclerView() {
        adapter = MedicineAdapter(
            onItemClick = { medicine ->
                showMedicineActionDialog(medicine)
            },
            onMenuClick = { medicine, _ ->
                showMedicineActionDialog(medicine)
            }
        )
        binding.rvMedicines.layoutManager = LinearLayoutManager(requireContext())
        binding.rvMedicines.adapter = adapter
    }

    private fun setupListeners() {
        binding.fabAddMedicine.setOnClickListener {
            findNavController().navigate(R.id.action_medicines_to_addMedicine)
        }

        binding.swipeRefreshLayout.setOnRefreshListener {
            binding.swipeRefreshLayout.isRefreshing = false
        }

        // Live search text watcher
        binding.etSearch.addTextChangedListener { text ->
            searchQuery = text?.toString()?.trim().orEmpty()
            applyFilterAndSearch()
        }

        // Filter button (tune slider) opens interactive dialog
        binding.ivFilterTune.setOnClickListener {
            showFilterDialog()
        }

        // Chip Filters
        binding.chipAll.setOnClickListener {
            selectedFilter = MedicineFilter.ALL
            updateFilterChipStyles()
            applyFilterAndSearch()
        }

        binding.chipActive.setOnClickListener {
            selectedFilter = MedicineFilter.ACTIVE
            updateFilterChipStyles()
            applyFilterAndSearch()
        }

        binding.chipCompleted.setOnClickListener {
            selectedFilter = MedicineFilter.COMPLETED
            updateFilterChipStyles()
            applyFilterAndSearch()
        }

        binding.chipExpired.setOnClickListener {
            selectedFilter = MedicineFilter.EXPIRED
            updateFilterChipStyles()
            applyFilterAndSearch()
        }

        binding.chipPaused.setOnClickListener {
            selectedFilter = MedicineFilter.PAUSED
            updateFilterChipStyles()
            applyFilterAndSearch()
        }

        binding.cardHeaderSearch.setOnClickListener {
            binding.etSearch.requestFocus()
        }
    }

    private fun showFilterDialog() {
        val filterOptions = arrayOf(
            "All Medicines",
            "Active Only",
            "Completed Courses",
            "Expired Medicines",
            "Paused Medicines"
        )
        val currentIndex = when (selectedFilter) {
            MedicineFilter.ALL -> 0
            MedicineFilter.ACTIVE -> 1
            MedicineFilter.COMPLETED -> 2
            MedicineFilter.EXPIRED -> 3
            MedicineFilter.PAUSED -> 4
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Filter Medicines")
            .setSingleChoiceItems(filterOptions, currentIndex) { dialog, which ->
                selectedFilter = when (which) {
                    0 -> MedicineFilter.ALL
                    1 -> MedicineFilter.ACTIVE
                    2 -> MedicineFilter.COMPLETED
                    3 -> MedicineFilter.EXPIRED
                    4 -> MedicineFilter.PAUSED
                    else -> MedicineFilter.ALL
                }
                updateFilterChipStyles()
                applyFilterAndSearch()
                dialog.dismiss()
            }
            .setNeutralButton("Clear All Filters") { _, _ ->
                selectedFilter = MedicineFilter.ALL
                searchQuery = ""
                binding.etSearch.setText("")
                updateFilterChipStyles()
                applyFilterAndSearch()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateFilterChipStyles() {
        val allCount = rawMedicines.size
        val activeCount = rawMedicines.count {
            MedicineStatusHelper.getEffectiveStatus(it) == CalculatedMedicineStatus.ACTIVE
        }
        val completedCount = rawMedicines.count {
            MedicineStatusHelper.getEffectiveStatus(it) == CalculatedMedicineStatus.COMPLETED
        }
        val expiredCount = rawMedicines.count {
            MedicineStatusHelper.getEffectiveStatus(it) == CalculatedMedicineStatus.EXPIRED
        }
        val pausedCount = rawMedicines.count {
            MedicineStatusHelper.getEffectiveStatus(it) == CalculatedMedicineStatus.PAUSED
        }

        binding.tvChipAll.text = "All ($allCount)"
        binding.tvChipActive.text = "Active ($activeCount)"
        binding.tvChipCompleted.text = "Completed ($completedCount)"
        binding.tvChipExpired.text = "Expired ($expiredCount)"
        binding.tvChipPaused.text = "Paused ($pausedCount)"

        setChipStyle(binding.chipAll, selectedFilter == MedicineFilter.ALL)
        setChipStyle(binding.chipActive, selectedFilter == MedicineFilter.ACTIVE)
        setChipStyle(binding.chipCompleted, selectedFilter == MedicineFilter.COMPLETED)
        setChipStyle(binding.chipExpired, selectedFilter == MedicineFilter.EXPIRED)
        setChipStyle(binding.chipPaused, selectedFilter == MedicineFilter.PAUSED)
    }

    private fun setChipStyle(card: MaterialCardView, isSelected: Boolean) {
        val context = card.context
        val isDark = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES

        val selectedBg = if (isDark) Color.parseColor("#2DD4BF") else Color.parseColor("#00674F")
        val unselectedBg = if (isDark) Color.parseColor("#1E293B") else Color.parseColor("#FFFFFF")
        val selectedTextColor = if (isDark) Color.parseColor("#0F172A") else Color.WHITE
        val unselectedTextColor = if (isDark) Color.parseColor("#E2E8F0") else Color.parseColor("#00674F")

        card.setCardBackgroundColor(if (isSelected) selectedBg else unselectedBg)
        card.strokeWidth = if (isSelected) 0 else 1
        card.strokeColor = if (isSelected) 0 else if (isDark) Color.parseColor("#334155") else Color.parseColor("#E2E8F0")

        val textView = card.getChildAt(0) as? TextView
        textView?.setTextColor(if (isSelected) selectedTextColor else unselectedTextColor)
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.allMedicines.collect { medicines ->
                    rawMedicines = medicines
                    updateFilterChipStyles()
                    loadScheduleTimesForMedicines(medicines)
                    applyFilterAndSearch()
                }
            }
        }
    }

    private fun loadScheduleTimesForMedicines(medicines: List<MedicineEntity>) {
        viewLifecycleOwner.lifecycleScope.launch {
            val timesMap = mutableMapOf<String, List<String>>()
            for (med in medicines) {
                val schedules = viewModel.getSchedulesForMedicine(med.id)
                timesMap[med.id] = schedules.map { it.timeOfDay }
            }
            adapter.updateScheduleTimes(timesMap)
        }
    }

    private fun applyFilterAndSearch() {
        val filtered = rawMedicines.filter { med ->
            val effectiveStatus = MedicineStatusHelper.getEffectiveStatus(med)
            val matchesFilter = when (selectedFilter) {
                MedicineFilter.ALL -> true
                MedicineFilter.ACTIVE -> effectiveStatus == CalculatedMedicineStatus.ACTIVE
                MedicineFilter.COMPLETED -> effectiveStatus == CalculatedMedicineStatus.COMPLETED
                MedicineFilter.EXPIRED -> effectiveStatus == CalculatedMedicineStatus.EXPIRED
                MedicineFilter.PAUSED -> effectiveStatus == CalculatedMedicineStatus.PAUSED
            }
            val matchesSearch = if (searchQuery.isBlank()) {
                true
            } else {
                med.name.contains(searchQuery, ignoreCase = true) ||
                med.strength.contains(searchQuery, ignoreCase = true) ||
                med.dose.contains(searchQuery, ignoreCase = true) ||
                med.instructions.contains(searchQuery, ignoreCase = true)
            }
            matchesFilter && matchesSearch
        }

        adapter.submitList(filtered)

        if (filtered.isEmpty()) {
            binding.layoutEmptyMedicines.visibility = View.VISIBLE
            binding.rvMedicines.visibility = View.GONE
            if (searchQuery.isNotBlank()) {
                binding.tvEmptyTitle.text = "No matches for \"$searchQuery\""
                binding.tvEmptySubtitle.text = "Check the spelling or clear search filter"
            } else {
                when (selectedFilter) {
                    MedicineFilter.ACTIVE -> {
                        binding.tvEmptyTitle.text = "No active medicines"
                        binding.tvEmptySubtitle.text = "Active courses will appear here"
                    }
                    MedicineFilter.COMPLETED -> {
                        binding.tvEmptyTitle.text = "No completed medicines"
                        binding.tvEmptySubtitle.text = "Courses with past end dates appear here"
                    }
                    MedicineFilter.EXPIRED -> {
                        binding.tvEmptyTitle.text = "No expired medicines"
                        binding.tvEmptySubtitle.text = "Medicines past their expiry date appear here"
                    }
                    MedicineFilter.PAUSED -> {
                        binding.tvEmptyTitle.text = "No paused medicines"
                        binding.tvEmptySubtitle.text = "Paused courses appear here"
                    }
                    MedicineFilter.ALL -> {
                        binding.tvEmptyTitle.text = "No medicines found"
                        binding.tvEmptySubtitle.text = "Tap Add Medicine to schedule your daily doses"
                    }
                }
            }
        } else {
            binding.layoutEmptyMedicines.visibility = View.GONE
            binding.rvMedicines.visibility = View.VISIBLE
        }
    }

    private fun showMedicineActionDialog(medicine: MedicineEntity) {
        val effectiveStatus = MedicineStatusHelper.getEffectiveStatus(medicine)
        val isCompleted = effectiveStatus == CalculatedMedicineStatus.COMPLETED
        val toggleActionTitle = if (isCompleted) "Reactivate Course" else "Mark as Completed"

        val options = arrayOf(
            "Edit Medicine & Reminders",
            toggleActionTitle,
            "Delete Medicine"
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(medicine.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val bundle = Bundle().apply {
                            putString("medicineId", medicine.id)
                        }
                        findNavController().navigate(R.id.action_medicines_to_addMedicine, bundle)
                    }
                    1 -> {
                        viewModel.toggleMedicineStatus(medicine)
                        val msg = if (isCompleted) "${medicine.name} marked Active" else "${medicine.name} marked Completed"
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Delete ${medicine.name}?")
                            .setMessage("Are you sure you want to delete this medicine? Existing dose records in history will be safely preserved.")
                            .setPositiveButton("Delete") { _, _ ->
                                viewModel.deleteMedicine(medicine.id)
                                Toast.makeText(requireContext(), "${medicine.name} deleted", Toast.LENGTH_SHORT).show()
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
