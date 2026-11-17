package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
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
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.databinding.FragmentAdminFeedbackBinding
import kotlinx.coroutines.launch

class AdminFeedbackFragment : Fragment() {

    private var _binding: FragmentAdminFeedbackBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var feedbackAdapter: AdminFeedbackAdapter
    private var currentStatusFilter: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminFeedbackBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupFilters()
        setupHeaderActions()
        setupBottomNav()
        binding.btnRetryFeedback.setOnClickListener {
            adminViewModel.loadFeedback(null, currentStatusFilter)
        }

        observeViewModel()

        adminViewModel.loadFeedback()
    }

    override fun onResume() {
        super.onResume()
        binding.adminBottomNav.selectedItemId = R.id.nav_admin_feedback
        adminViewModel.refreshUnreadBadge()
        adminViewModel.loadFeedback(null, currentStatusFilter)
    }

    private fun setupRecyclerView() {
        feedbackAdapter = AdminFeedbackAdapter { feedback ->
            showReviewDialog(feedback)
        }
        binding.rvAdminFeedbackList.layoutManager = LinearLayoutManager(requireContext())
        binding.rvAdminFeedbackList.adapter = feedbackAdapter
    }

    private fun setupFilters() {
        binding.chipGroupFeedbackStatus.setOnCheckedStateChangeListener { _, checkedIds ->
            currentStatusFilter = when {
                checkedIds.contains(R.id.chipStatusPending) -> "PENDING"
                checkedIds.contains(R.id.chipStatusReviewed) -> "REVIEWED"
                checkedIds.contains(R.id.chipStatusResolved) -> "RESOLVED"
                else -> null
            }
            updateChipStyles()
            adminViewModel.loadFeedback(null, currentStatusFilter)
        }
    }

    private fun updateChipStyles() {
        val teal = Color.parseColor("#00897B")
        val white = Color.WHITE
        val greyText = Color.parseColor("#374151")
        val strokeColor = Color.parseColor("#E5E7EB")

        val chips = listOf(
            binding.chipStatusAll,
            binding.chipStatusPending,
            binding.chipStatusReviewed,
            binding.chipStatusResolved
        )

        for (chip in chips) {
            if (chip.isChecked) {
                chip.chipBackgroundColor = ColorStateList.valueOf(teal)
                chip.setTextColor(white)
                chip.chipStrokeWidth = 0f
            } else {
                chip.chipBackgroundColor = ColorStateList.valueOf(white)
                chip.setTextColor(greyText)
                chip.chipStrokeColor = ColorStateList.valueOf(strokeColor)
                chip.chipStrokeWidth = 2f
            }
        }
    }

    private fun setupHeaderActions() {
        binding.btnNotificationBell.setOnClickListener {
            findNavController().navigate(R.id.action_admin_feedback_to_notifications)
        }
    }

    private fun setupBottomNav() {
        binding.adminBottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_admin_dashboard -> {
                    findNavController().navigate(R.id.action_admin_feedback_to_dashboard)
                    true
                }
                R.id.nav_admin_users -> {
                    findNavController().navigate(R.id.action_admin_feedback_to_users)
                    true
                }
                R.id.nav_admin_feedback -> true
                R.id.nav_admin_reports -> {
                    findNavController().navigate(R.id.action_admin_feedback_to_reports)
                    true
                }
                R.id.nav_admin_more -> {
                    findNavController().navigate(R.id.action_admin_feedback_to_send_notification)
                    true
                }
                else -> false
            }
        }
    }

    private fun showReviewDialog(feedback: FeedbackDto) {
        val statuses = arrayOf("PENDING", "REVIEWED", "RESOLVED")
        var selectedStatus = feedback.status

        val input = EditText(requireContext()).apply {
            hint = "Admin review notes (optional)"
            textSize = 14f
            setPadding(32, 24, 32, 24)
        }

        val container = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(input)
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Review Feedback: ${feedback.subject}")
            .setSingleChoiceItems(statuses, statuses.indexOf(feedback.status).coerceAtLeast(0)) { _, which ->
                selectedStatus = statuses[which]
            }
            .setView(container)
            .setPositiveButton("Update Status") { _, _ ->
                val notes = input.text.toString().trim().ifBlank { null }
                val feedbackId = feedback.id
                if (!feedbackId.isNullOrBlank()) {
                    adminViewModel.updateFeedbackStatus(feedbackId, selectedStatus, notes)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.feedbackError.collect { error ->
                        if (error != null) {
                            binding.layoutFeedbackError.visibility = View.VISIBLE
                            binding.tvFeedbackErrorMessage.text = error
                            binding.rvAdminFeedbackList.visibility = View.GONE
                            binding.tvEmptyFeedbackMessage.visibility = View.GONE
                        } else {
                            binding.layoutFeedbackError.visibility = View.GONE
                        }
                    }
                }

                launch {
                    adminViewModel.feedbackList.collect { list ->
                        feedbackAdapter.submitList(list)
                        val hasError = adminViewModel.feedbackError.value != null
                        if (!hasError) {
                            binding.rvAdminFeedbackList.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
                            binding.tvEmptyFeedbackMessage.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                        }
                    }
                }

                launch {
                    adminViewModel.unreadNotifCount.collect { count ->
                        if (count > 0) {
                            binding.tvBellBadge.visibility = View.VISIBLE
                            binding.tvBellBadge.text = if (count > 99) "99+" else if (count == 1L) "+1" else count.toString()
                        } else {
                            binding.tvBellBadge.visibility = View.GONE
                        }
                    }
                }

                launch {
                    adminViewModel.isLoading.collect { loading ->
                        binding.progressFeedbackLoading.visibility = if (loading) View.VISIBLE else View.GONE
                    }
                }

                launch {
                    adminViewModel.messageEvent.collect { message ->
                        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
