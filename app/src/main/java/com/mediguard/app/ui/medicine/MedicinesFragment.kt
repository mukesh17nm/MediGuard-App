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

    enum class MedicineFilter { ALL, ACTIVE, COMPLETED }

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

        // Search text watcher
        binding.etSearch.addTextChangedListener { text ->
            searchQuery = text?.toString()?.trim().orEmpty()
            applyFilterAndSearch()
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

        binding.cardHeaderSearch.setOnClickListener {
            binding.etSearch.requestFocus()
        }
    }

    private fun updateFilterChipStyles() {
        val activeCount = rawMedicines.count { it.status.equals("Active", ignoreCase = true) }
        val completedCount = rawMedicines.count { it.status.equals("Completed", ignoreCase = true) }
        val allCount = rawMedicines.size

        binding.tvChipAll.text = "All ($allCount)"
        binding.tvChipActive.text = "Active ($activeCount)"
        binding.tvChipCompleted.text = "Completed ($completedCount)"

        setChipStyle(binding.chipAll, selectedFilter == MedicineFilter.ALL)
        setChipStyle(binding.chipActive, selectedFilter == MedicineFilter.ACTIVE)
        setChipStyle(binding.chipCompleted, selectedFilter == MedicineFilter.COMPLETED)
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
            val matchesFilter = when (selectedFilter) {
                MedicineFilter.ALL -> true
                MedicineFilter.ACTIVE -> med.status.equals("Active", ignoreCase = true)
                MedicineFilter.COMPLETED -> med.status.equals("Completed", ignoreCase = true)
            }
            val matchesSearch = if (searchQuery.isBlank()) {
                true
            } else {
                med.name.contains(searchQuery, ignoreCase = true) ||
                med.strength.contains(searchQuery, ignoreCase = true) ||
                med.dose.contains(searchQuery, ignoreCase = true)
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
            } else if (selectedFilter == MedicineFilter.COMPLETED) {
                binding.tvEmptyTitle.text = "No completed medicines"
                binding.tvEmptySubtitle.text = "Active courses will appear here once marked completed"
            } else {
                binding.tvEmptyTitle.text = "No medicines found"
                binding.tvEmptySubtitle.text = "Tap Add Medicine to schedule your daily doses"
            }
        } else {
            binding.layoutEmptyMedicines.visibility = View.GONE
            binding.rvMedicines.visibility = View.VISIBLE
        }
    }

    private fun showMedicineActionDialog(medicine: MedicineEntity) {
        val isCompleted = medicine.status.equals("Completed", ignoreCase = true)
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
                        // Edit
                        val bundle = Bundle().apply {
                            putString("medicineId", medicine.id)
                        }
                        findNavController().navigate(R.id.action_medicines_to_addMedicine, bundle)
                    }
                    1 -> {
                        // Toggle Complete / Active
                        viewModel.toggleMedicineStatus(medicine)
                        val msg = if (isCompleted) "${medicine.name} marked Active" else "${medicine.name} marked Completed"
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                    2 -> {
                        // Delete Confirmation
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