package com.mediguard.app.ui.admin

import android.content.Context
import android.content.res.ColorStateList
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
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.databinding.FragmentNotificationsBinding
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotificationsFragment : Fragment() {

    private var _binding: FragmentNotificationsBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var notificationAdapter: NotificationAdapter
    private var currentFilter: String? = null
    private var isCurrentUserAdmin: Boolean = false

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
        checkAdminStatus()

        adminViewModel.loadNotifications()
        adminViewModel.loadUsers()
    }

    private fun checkAdminStatus() {
        val session = SupabaseService.client.auth.currentSessionOrNull()
        val userId = session?.user?.id
        if (userId != null) {
            val savedRole = requireContext().getSharedPreferences("auth_prefs", Context.MODE_PRIVATE)
                .getString("verified_role_$userId", null)
            isCurrentUserAdmin = savedRole.equals("ADMIN", ignoreCase = true)
            notificationAdapter.setAdminMode(isCurrentUserAdmin)

            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    val profile = withContext(Dispatchers.IO) {
                        SupabaseService.client.postgrest["profiles"]
                            .select { filter { eq("id", userId) } }
                            .decodeSingleOrNull<ProfileDto>()
                    }
                    val isAdmin = profile?.role.equals("ADMIN", ignoreCase = true)
                    if (isAdmin != isCurrentUserAdmin) {
                        isCurrentUserAdmin = isAdmin
                        notificationAdapter.setAdminMode(isAdmin)
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private fun setupRecyclerView() {
        notificationAdapter = NotificationAdapter(
            isAdmin = isCurrentUserAdmin,
            onNotificationClick = { notification ->
                if (!notification.isRead) {
                    notification.id?.let { adminViewModel.markNotificationAsRead(it) }
                }
            },
            onDeleteClick = { notification ->
                confirmAndDeleteNotification(notification)
            }
        )
        binding.rvNotificationsList.layoutManager = LinearLayoutManager(requireContext())
        binding.rvNotificationsList.adapter = notificationAdapter
    }

    private fun confirmAndDeleteNotification(notification: BroadcastNotificationDto) {
        val notifId = notification.id ?: return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Delete Broadcast Notification?")
            .setMessage("Are you sure you want to delete \"${notification.title}\"?\n\nThis notification will be permanently removed and will no longer be visible to any user or patient.")
            .setPositiveButton("Delete") { _, _ ->
                adminViewModel.deleteBroadcastNotification(notifId) { success ->
                    if (success) {
                        Toast.makeText(requireContext(), "Broadcast deleted for all users", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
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
                    adminViewModel.usersList.collect { users ->
                        val map = users.associate { u ->
                            val name = u.fullName ?: u.displayName ?: u.email ?: "User"
                            u.id to name
                        }
                        notificationAdapter.setUserNamesMap(map)
                    }
                }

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

                launch {
                    adminViewModel.messageEvent.collect { msg ->
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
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
