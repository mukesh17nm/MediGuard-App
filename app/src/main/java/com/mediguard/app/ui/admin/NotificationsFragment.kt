package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentNotificationsBinding
import kotlinx.coroutines.launch

class NotificationsFragment : Fragment() {

    private var _binding: FragmentNotificationsBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var notificationAdapter: NotificationAdapter
    private var currentFilter: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentNotificationsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupFilters()
        setupListeners()
        observeViewModel()

        adminViewModel.loadNotifications()
    }

    private fun setupRecyclerView() {
        notificationAdapter = NotificationAdapter { notification ->
            if (!notification.isRead) {
                notification.id?.let { adminViewModel.markNotificationAsRead(it) }
            }
        }
        binding.rvNotificationsList.layoutManager = LinearLayoutManager(requireContext())
        binding.rvNotificationsList.adapter = notificationAdapter
    }

    private fun setupFilters() {
        binding.chipGroupNotifFilters.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = when {
                checkedIds.contains(R.id.chipNotifAnnouncements) -> "ANNOUNCEMENT"
                checkedIds.contains(R.id.chipNotifAlerts) -> "ALERT"
                else -> null
            }
            updateChipStyles()
            adminViewModel.loadNotifications(currentFilter)
        }
    }

    private fun updateChipStyles() {
        val teal = Color.parseColor("#00897B")
        val white = Color.WHITE
        val greyText = Color.parseColor("#374151")
        val strokeColor = Color.parseColor("#E5E7EB")

        val chips = listOf(
            binding.chipNotifAll,
            binding.chipNotifAnnouncements,
            binding.chipNotifAlerts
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

    private fun setupListeners() {
        binding.btnNotifBack.setOnClickListener {
            findNavController().popBackStack()
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.notificationsList.collect { list ->
                        notificationAdapter.submitList(list)
                        binding.tvEmptyNotificationsMessage.visibility =
                            if (list.isEmpty()) View.VISIBLE else View.GONE
                    }
                }

                launch {
                    adminViewModel.unreadNotifCount.collect { count ->
                        binding.tvHeaderUnreadBadge.text = "$count Unread"
                    }
                }

                launch {
                    adminViewModel.isLoading.collect { loading ->
                        binding.progressNotificationsLoading.visibility =
                            if (loading) View.VISIBLE else View.GONE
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
