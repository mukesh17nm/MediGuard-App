package com.mediguard.app.ui.admin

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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.databinding.FragmentAdminDashboardBinding
import com.mediguard.app.ui.auth.AuthViewModel
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AdminDashboardFragment : Fragment() {

    private var _binding: FragmentAdminDashboardBinding? = null
    private val binding get() = _binding!!

    private val authViewModel: AuthViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminDashboardBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        verifyAdminAccess()
        setupBottomNav()
        setupHeaderActions()
        setupCardInteractions()
        observeViewModel()

        adminViewModel.loadDashboard()
    }

    override fun onResume() {
        super.onResume()
        binding.adminBottomNav.selectedItemId = R.id.nav_admin_dashboard
        adminViewModel.refreshUnreadBadge()
        adminViewModel.loadDashboard()
    }

    private fun setupHeaderActions() {
        binding.btnNotificationBell.setOnClickListener {
            safeNavigate(R.id.action_admin_dashboard_to_notifications)
        }

        binding.tvAdminAvatar.setOnClickListener {
            showAdminProfileDialog()
        }

        binding.btnDateFilter.setOnClickListener {
            showDateRangeDialog()
        }

        binding.tvGrowthPeriodPill.setOnClickListener {
            showChartRangeDialog()
        }
    }

    private fun setupCardInteractions() {
        binding.cardAdminPrescriptions.setOnClickListener {
            safeNavigate(R.id.action_admin_dashboard_to_prescriptions)
        }

        binding.cardAdminChats.setOnClickListener {
            safeNavigate(R.id.action_admin_dashboard_to_chats)
        }

        binding.cardTotalUsers.setOnClickListener {
            safeNavigate(R.id.action_admin_dashboard_to_users)
        }

        binding.cardActiveUsers.setOnClickListener {
            safeNavigate(R.id.action_admin_dashboard_to_users)
        }

        binding.cardSuspendedUsers.setOnClickListener {
            safeNavigate(R.id.action_admin_dashboard_to_users)
        }

        binding.cardTotalFeedback.setOnClickListener {
            safeNavigate(R.id.action_admin_dashboard_to_feedback)
        }
    }

    private fun showDateRangeDialog() {
        val options = arrayOf("Last 7 Days", "Last 14 Days", "Last 30 Days", "All Time")
        val days = intArrayOf(7, 14, 30, 365)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Dashboard Range")
            .setItems(options) { _, which ->
                binding.tvDateRangeText.text = "${options[which]} ▾"
                adminViewModel.setDateRange(days[which])
            }
            .show()
    }

    private fun showChartRangeDialog() {
        val options = arrayOf("Last 7 Days", "Last 10 Days", "Last 30 Days")
        val days = intArrayOf(7, 10, 30)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("User Growth Window")
            .setItems(options) { _, which ->
                binding.tvGrowthPeriodPill.text = "${options[which]} ▾"
                adminViewModel.setChartRange(days[which])
            }
            .show()
    }

    private fun setupBottomNav() {
        binding.adminBottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_admin_dashboard -> true
                R.id.nav_admin_users -> {
                    safeNavigate(R.id.action_admin_dashboard_to_users)
                    true
                }
                R.id.nav_admin_feedback -> {
                    safeNavigate(R.id.action_admin_dashboard_to_feedback)
                    true
                }
                R.id.nav_admin_reports -> {
                    safeNavigate(R.id.action_admin_dashboard_to_reports)
                    true
                }
                R.id.nav_admin_more -> {
                    showMoreMenuDialog()
                    false
                }
                else -> false
            }
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.dashboardStats.collect { stats ->
                        binding.tvTotalUsersValue.text = formatCount(stats.totalUsers)
                        binding.tvActiveUsersValue.text = formatCount(stats.activeUsers)
                        binding.tvSuspendedValue.text = formatCount(stats.suspendedUsers)
                        binding.tvTotalFeedbackValue.text = formatCount(stats.totalFeedback)

                        binding.tvUserGrowthBadge.text = stats.userGrowthPercent
                        binding.tvActiveRateBadge.text = stats.activeRatePercent
                        binding.tvSuspendedBadge.text = stats.suspendedPercent
                        binding.tvFeedbackGrowthBadge.text = stats.feedbackGrowthPercent
                    }
                }

                launch {
                    adminViewModel.growthChartPoints.collect { points ->
                        if (points.isNotEmpty()) {
                            binding.chartUserGrowth.setData(points)
                        }
                    }
                }

                launch {
                    adminViewModel.feedbackCategoryStats.collect { categoryStats ->
                        binding.chartFeedbackDonut.setData(categoryStats)

                        val bug = categoryStats.find { it.categoryName == "Bug Report" }
                        val feat = categoryStats.find { it.categoryName == "Feature Request" }
                        val ui = categoryStats.find { it.categoryName == "UI/UX" }
                        val gen = categoryStats.find { it.categoryName == "General" }
                        val other = categoryStats.find { it.categoryName == "Other" }

                        binding.tvLegendBugReport.text = "${bug?.count ?: 0} (${bug?.percentage ?: 0}%)"
                        binding.tvLegendFeatureRequest.text = "${feat?.count ?: 0} (${feat?.percentage ?: 0}%)"
                        binding.tvLegendUiUx.text = "${ui?.count ?: 0} (${ui?.percentage ?: 0}%)"
                        binding.tvLegendGeneral.text = "${gen?.count ?: 0} (${gen?.percentage ?: 0}%)"
                        binding.tvLegendOther.text = "${other?.count ?: 0} (${other?.percentage ?: 0}%)"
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
                        binding.progressAdminDashboard.visibility = if (loading) View.VISIBLE else View.GONE
                    }
                }
            }
        }
    }

    private fun formatCount(number: Int): String {
        return java.text.NumberFormat.getIntegerInstance().format(number)
    }

    private fun showAdminProfileDialog() {
        val email = SupabaseService.client.auth.currentSessionOrNull()?.user?.email ?: "Administrator"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Admin Control Center")
            .setMessage("Logged in as $email\nRole: Verified Administrator")
            .setPositiveButton("Send Notification") { _, _ ->
                safeNavigate(R.id.action_admin_dashboard_to_send_notification)
            }
            .setNegativeButton("Sign Out") { _, _ ->
                performAdminSignOut()
            }
            .setNeutralButton("Close", null)
            .show()
    }

    private fun showMoreMenuDialog() {
        val options = arrayOf(
            "Prescription Viewer",
            "MediGuard Talk Chats",
            "Send Broadcast Notification",
            "Sent Notifications History",
            "Admin Audit Log",
            "Sign Out"
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Administrative Actions")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> safeNavigate(R.id.action_admin_dashboard_to_prescriptions)
                    1 -> safeNavigate(R.id.action_admin_dashboard_to_chats)
                    2 -> safeNavigate(R.id.action_admin_dashboard_to_send_notification)
                    3 -> safeNavigate(R.id.action_admin_dashboard_to_notifications)
                    4 -> safeNavigate(R.id.action_admin_dashboard_to_reports)
                    5 -> performAdminSignOut()
                }
            }
            .show()
    }

    private fun performAdminSignOut() {
        lifecycleScope.launch {
            try {
                binding.progressAdminDashboard.visibility = View.VISIBLE
                withContext(Dispatchers.IO) {
                    try {
                        SupabaseService.client.auth.signOut(io.github.jan.supabase.gotrue.SignOutScope.LOCAL)
                    } catch (_: Exception) {}
                    try {
                        SupabaseService.client.auth.clearSession()
                    } catch (_: Exception) {}
                }
                authViewModel.forceLogout()
            } catch (_: Exception) {
            } finally {
                binding.progressAdminDashboard.visibility = View.GONE
                safeNavigateToWelcome()
            }
        }
    }

    private fun verifyAdminAccess() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val sessionUser = SupabaseService.client.auth.currentSessionOrNull()?.user
                val userId = sessionUser?.id
                if (userId.isNullOrBlank()) {
                    safeNavigateToWelcome()
                    return@launch
                }

                val profile = withContext(Dispatchers.IO) {
                    SupabaseService.client.postgrest["profiles"]
                        .select { filter { eq("id", userId) } }
                        .decodeSingleOrNull<ProfileDto>()
                }

                // If user is a verified regular patient, safely route them to patient home without wiping their session
                if (profile?.role == "USER" && profile.isSuspended != true) {
                    if (isAdded) {
                        val navOptions = androidx.navigation.NavOptions.Builder()
                            .setPopUpTo(R.id.nav_graph, true)
                            .build()
                        findNavController().navigate(R.id.nav_home, null, navOptions)
                    }
                    return@launch
                }

                // Fail closed check
                if (profile == null || profile.role != "ADMIN" || profile.isSuspended == true) {
                    if (isAdded && findNavController().currentDestination?.id == R.id.nav_admin_dashboard) {
                        Toast.makeText(
                            requireContext(),
                            "Access Denied: Verified administrator privileges required",
                            Toast.LENGTH_LONG
                        ).show()
                        withContext(Dispatchers.IO) {
                            try { SupabaseService.client.auth.clearSession() } catch (_: Exception) {}
                        }
                        authViewModel.forceLogout()
                        safeNavigateToWelcome()
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun safeNavigate(actionId: Int) {
        if (!isAdded) return
        try {
            findNavController().navigate(actionId)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Navigation error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun safeNavigateToWelcome() {
        if (!isAdded) return
        try {
            val navController = findNavController()
            val navOptions = androidx.navigation.NavOptions.Builder()
                .setPopUpTo(R.id.nav_graph, true)
                .build()
            navController.navigate(R.id.nav_welcome, null, navOptions)
        } catch (_: Exception) {}
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
