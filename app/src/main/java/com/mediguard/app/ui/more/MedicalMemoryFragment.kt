package com.mediguard.app.ui.more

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
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentMedicalMemoryBinding
import com.mediguard.app.domain.medicalmemory.MedicalMemoryCategory
import com.mediguard.app.domain.medicalmemory.MedicalMemoryItem
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MedicalMemoryFragment : Fragment() {

    private var _binding: FragmentMedicalMemoryBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MedicalMemoryViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var adapter: MedicalMemoryAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMedicalMemoryBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupTopBar()
        setupRecyclerView()
        setupMasterToggle()
        setupFilterChips()
        setupSummaryActions()
        setupDangerZone()
        observeViewModel()
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnInfo.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("About Medical Memory")
                .setMessage(
                    "MediGuard Talk safely recalls your reported allergies, prescriptions, and symptoms across conversations.\n\n" +
                    "• Safety Shield: If you reported an allergy to Paracetamol, the AI warns you even days later and never recommends Dolo, Calpol, or Crocin.\n" +
                    "• Evidence Separation: User-reported notes are kept separate from clinically verified medical facts.\n" +
                    "• Full User Control: You can inspect, modify, or permanently purge any memory entry at any time."
                )
                .setPositiveButton("Got It", null)
                .show()
        }
    }

    private fun setupRecyclerView() {
        adapter = MedicalMemoryAdapter(
            onDeleteClicked = { item -> confirmDeleteSingleMemory(item) }
        )
        binding.rvMemories.layoutManager = LinearLayoutManager(requireContext())
        binding.rvMemories.adapter = adapter
    }

    private fun setupMasterToggle() {
        binding.switchMemoryEnabled.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked != viewModel.isMemoryEnabled.value) {
                viewModel.toggleMemoryCollection(isChecked)
            }
        }
    }

    private fun setupFilterChips() {
        binding.chipGroupFilters.setOnCheckedStateChangeListener { _, checkedIds ->
            val selectedId = checkedIds.firstOrNull() ?: R.id.chipFilterAll
            when (selectedId) {
                R.id.chipFilterAll -> {
                    viewModel.setCategoryFilter(null)
                    binding.cardSummaryView.visibility = View.GONE
                    binding.rvMemories.visibility = View.VISIBLE
                }
                R.id.chipFilterAllergies -> {
                    viewModel.setCategoryFilter(MedicalMemoryCategory.ALLERGY)
                    binding.cardSummaryView.visibility = View.GONE
                    binding.rvMemories.visibility = View.VISIBLE
                }
                R.id.chipFilterMedications -> {
                    viewModel.setCategoryFilter(MedicalMemoryCategory.MEDICATION)
                    binding.cardSummaryView.visibility = View.GONE
                    binding.rvMemories.visibility = View.VISIBLE
                }
                R.id.chipFilterSymptoms -> {
                    viewModel.setCategoryFilter(MedicalMemoryCategory.SYMPTOM)
                    binding.cardSummaryView.visibility = View.GONE
                    binding.rvMemories.visibility = View.VISIBLE
                }
                R.id.chipFilterSummary -> {
                    binding.cardSummaryView.visibility = View.VISIBLE
                    binding.rvMemories.visibility = View.GONE
                }
            }
        }
    }

    private fun setupSummaryActions() {
        binding.btnClearSummary.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Reset AI Summary?")
                .setMessage("This will remove the current cached AI summary. A refreshed summary will automatically be generated from your active medical items on your next question.")
                .setPositiveButton("Reset") { _, _ ->
                    viewModel.clearSummary()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun setupDangerZone() {
        binding.btnClearAllMemories.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Erase All Personal Medical Memory?")
                .setMessage(
                    "Are you sure you want to permanently erase all personal medical memories and AI summaries?\n\n" +
                    "• Derived medical facts, reported allergies, and symptoms will be permanently deleted from this device and your Supabase cloud account.\n" +
                    "• Your original prescriptions, medicine records, and conversation history are not automatically deleted.\n" +
                    "• Historical records will not recreate erased memories.\n\n" +
                    "This action cannot be undone."
                )
                .setPositiveButton("Erase Everything") { _, _ ->
                    viewModel.eraseAllPersonalMedicalMemory()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun confirmDeleteSingleMemory(item: MedicalMemoryItem) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete Memory Item?")
            .setMessage("Remove '${item.title}' from your medical profile? MediGuard will no longer consider this in future consultations.")
            .setPositiveButton("Delete") { _, _ ->
                viewModel.deleteMemory(item.id)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.isMemoryEnabled.collectLatest { enabled ->
                        binding.switchMemoryEnabled.isChecked = enabled
                    }
                }

                launch {
                    viewModel.filteredMemories.collectLatest { items ->
                        adapter.submitList(items)
                        val isSummaryTab = binding.chipFilterSummary.isChecked
                        if (!isSummaryTab) {
                            binding.layoutEmptyState.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                        }
                    }
                }

                launch {
                    viewModel.summary.collectLatest { summary ->
                        if (summary != null && summary.summaryMarkdown.isNotBlank()) {
                            binding.tvSummaryMarkdown.text = summary.summaryMarkdown
                        } else {
                            binding.tvSummaryMarkdown.text = "No summary has been generated yet. It will be generated automatically when you consult MediGuard Talk."
                        }
                    }
                }

                launch {
                    viewModel.isLoading.collectLatest { loading ->
                        binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
                    }
                }

                launch {
                    viewModel.statusMessage.collectLatest { msg ->
                        if (!msg.isNullOrBlank()) {
                            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                            viewModel.clearStatusMessage()
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadData()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
