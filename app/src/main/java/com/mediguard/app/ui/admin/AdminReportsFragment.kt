package com.mediguard.app.ui.admin

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.FileProvider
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
import com.mediguard.app.databinding.FragmentAdminReportsBinding
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class AdminReportsFragment : Fragment() {

    private var _binding: FragmentAdminReportsBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var auditAdapter: AdminAuditAdapter
    private lateinit var loginTimelineAdapter: UserTimelineAdapter
    private var currentTabIndex = 0 // 0: Admin Actions, 1: Login Activity, 2: System Health
    private var activeFilterUserId: String? = null
    private var activeFilterUserName: String? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminReportsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        activeFilterUserId = arguments?.getString("filterUserId")
        activeFilterUserName = arguments?.getString("filterUserName")

        setupRecyclerViews()
        setupTabs()
        setupHeaderActions()
        setupBottomNav()
        setupFilterBanner()

        binding.btnRetryReports.setOnClickListener {
            adminViewModel.loadReports(activeFilterUserId)
        }
        observeViewModel()

        adminViewModel.loadReports(activeFilterUserId)
    }

    override fun onResume() {
        super.onResume()
        binding.adminBottomNav.selectedItemId = R.id.nav_admin_reports
        adminViewModel.refreshUnreadBadge()
        adminViewModel.loadReports(activeFilterUserId)
    }

    private fun setupFilterBanner() {
        if (!activeFilterUserId.isNullOrBlank()) {
            binding.cardFilterBanner.visibility = View.VISIBLE
            val display = activeFilterUserName ?: activeFilterUserId
            binding.tvFilterIndicator.text = "Filtered by user: $display"
            binding.btnClearFilter.setOnClickListener {
                activeFilterUserId = null
                activeFilterUserName = null
                arguments?.remove("filterUserId")
                arguments?.remove("filterUserName")
                binding.cardFilterBanner.visibility = View.GONE
                adminViewModel.loadReports(null)
            }
        } else {
            binding.cardFilterBanner.visibility = View.GONE
        }
    }

    private fun setupRecyclerViews() {
        auditAdapter = AdminAuditAdapter()
        loginTimelineAdapter = UserTimelineAdapter()

        binding.rvReportsList.layoutManager = LinearLayoutManager(requireContext())
        binding.rvReportsList.adapter = auditAdapter
    }

    private fun setupTabs() {
        binding.tabAdminActions.setOnClickListener { switchTab(0) }
        binding.tabLoginActivity.setOnClickListener { switchTab(1) }
        binding.tabSystemHealth.setOnClickListener { switchTab(2) }
    }

    private fun switchTab(index: Int) {
        currentTabIndex = index
        val activeBg = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.brand_teal)
        val inactiveBg = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.badge_neutral_bg)
        val activeText = Color.WHITE
        val inactiveText = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.badge_neutral_text)

        binding.tabAdminActions.backgroundTintList = ColorStateList.valueOf(if (index == 0) activeBg else inactiveBg)
        binding.tabAdminActions.setTextColor(if (index == 0) activeText else inactiveText)

        binding.tabLoginActivity.backgroundTintList = ColorStateList.valueOf(if (index == 1) activeBg else inactiveBg)
        binding.tabLoginActivity.setTextColor(if (index == 1) activeText else inactiveText)

        binding.tabSystemHealth.backgroundTintList = ColorStateList.valueOf(if (index == 2) activeBg else inactiveBg)
        binding.tabSystemHealth.setTextColor(if (index == 2) activeText else inactiveText)

        val hasError = adminViewModel.reportsError.value != null

        when (index) {
            0 -> {
                binding.cardSystemHealth.visibility = View.GONE
                if (hasError) {
                    binding.layoutReportsError.visibility = View.VISIBLE
                    binding.rvReportsList.visibility = View.GONE
                    binding.tvEmptyReportsMessage.visibility = View.GONE
                } else {
                    binding.layoutReportsError.visibility = View.GONE
                    binding.rvReportsList.visibility = View.VISIBLE
                    binding.rvReportsList.adapter = auditAdapter
                    val empty = adminViewModel.adminAuditLogs.value.isEmpty()
                    binding.tvEmptyReportsMessage.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.rvReportsList.visibility = if (empty) View.GONE else View.VISIBLE
                }
            }
            1 -> {
                binding.cardSystemHealth.visibility = View.GONE
                if (hasError) {
                    binding.layoutReportsError.visibility = View.VISIBLE
                    binding.rvReportsList.visibility = View.GONE
                    binding.tvEmptyReportsMessage.visibility = View.GONE
                } else {
                    binding.layoutReportsError.visibility = View.GONE
                    binding.rvReportsList.visibility = View.VISIBLE
                    binding.rvReportsList.adapter = loginTimelineAdapter
                    val empty = adminViewModel.loginActivityReport.value.isEmpty()
                    binding.tvEmptyReportsMessage.visibility = if (empty) View.VISIBLE else View.GONE
                    binding.rvReportsList.visibility = if (empty) View.GONE else View.VISIBLE
                }
            }
            2 -> {
                binding.layoutReportsError.visibility = View.GONE
                binding.rvReportsList.visibility = View.GONE
                binding.tvEmptyReportsMessage.visibility = View.GONE
                binding.cardSystemHealth.visibility = View.VISIBLE
            }
        }
    }

    private fun setupHeaderActions() {
        binding.btnNotificationBell.setOnClickListener {
            findNavController().navigate(R.id.action_admin_reports_to_notifications)
        }

        binding.btnExportCsv.setOnClickListener {
            exportCurrentReportToCsv()
        }
    }

    private fun exportCurrentReportToCsv() {
        try {
            val fileName = when (currentTabIndex) {
                0 -> "admin_audit_logs_${System.currentTimeMillis()}.csv"
                1 -> "login_activity_${System.currentTimeMillis()}.csv"
                else -> "system_health_report_${System.currentTimeMillis()}.csv"
            }

            val csvContent = buildString {
                when (currentTabIndex) {
                    0 -> {
                        append("Timestamp,Action,Admin ID,Target User ID,Details\n")
                        adminViewModel.adminAuditLogs.value.forEach {
                            append("\"${it.createdAt ?: ""}\",\"${it.action}\",\"${it.adminId ?: ""}\",\"${it.targetUserId ?: ""}\",\"${it.detailsFormatted ?: ""}\"\n")
                        }
                    }
                    1 -> {
                        append("Timestamp,Event,Session ID,Platform,Device Info,City\n")
                        adminViewModel.loginActivityReport.value.forEach {
                            append("\"${it.createdAt}\",\"${it.eventType}\",\"${it.sessionId}\",\"${it.platform}\",\"${it.deviceInfo ?: ""}\",\"${it.city ?: ""}\"\n")
                        }
                    }
                    else -> {
                        append("Component,Status\n")
                        val healthMap = adminViewModel.systemHealth.value
                        append("PostgreSQL / PostgREST Connectivity,\"${healthMap["postgres"] ?: "Untested"}\"\n")
                        append("Supabase GoTrue Auth,\"${healthMap["gotrue"] ?: "Untested"}\"\n")
                        append("Broadcast Notification Service Table,\"${healthMap["broadcast"] ?: "Untested"}\"\n")
                        append("Session Pipeline Table,\"${healthMap["sessions"] ?: "Untested"}\"\n")
                    }
                }
            }

            val file = File(requireContext().cacheDir, fileName)
            FileOutputStream(file).use { it.write(csvContent.toByteArray()) }

            val uri = FileProvider.getUriForFile(
                requireContext(),
                "${requireContext().packageName}.fileprovider",
                file
            )

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Export Report CSV"))
        } catch (e: Exception) {
            val sanitized = adminViewModel.sanitizeErrorMessage(e)
            Toast.makeText(requireContext(), "Failed to export report: $sanitized", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindHealthBadge(textView: android.widget.TextView, status: String) {
        textView.text = status
        val context = requireContext()
        when {
            status.contains("Operational", ignoreCase = true) || status.contains("Active", ignoreCase = true) || status.contains("Passed", ignoreCase = true) -> {
                val bg = androidx.core.content.ContextCompat.getColor(context, R.color.badge_success_bg)
                val text = androidx.core.content.ContextCompat.getColor(context, R.color.badge_success_text)
                textView.backgroundTintList = ColorStateList.valueOf(bg)
                textView.setTextColor(text)
            }
            status.contains("Pending", ignoreCase = true) || status.contains("No Session", ignoreCase = true) || status.contains("No Active", ignoreCase = true) -> {
                val bg = androidx.core.content.ContextCompat.getColor(context, R.color.badge_warning_bg)
                val text = androidx.core.content.ContextCompat.getColor(context, R.color.badge_warning_text)
                textView.backgroundTintList = ColorStateList.valueOf(bg)
                textView.setTextColor(text)
            }
            else -> {
                val bg = androidx.core.content.ContextCompat.getColor(context, R.color.badge_error_bg)
                val text = androidx.core.content.ContextCompat.getColor(context, R.color.badge_error_text)
                textView.backgroundTintList = ColorStateList.valueOf(bg)
                textView.setTextColor(text)
            }
        }
    }

    private fun setupBottomNav() {
        binding.adminBottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_admin_dashboard -> {
                    findNavController().navigate(R.id.action_admin_reports_to_dashboard)
                    true
                }
                R.id.nav_admin_users -> {
                    findNavController().navigate(R.id.action_admin_reports_to_users)
                    true
                }
                R.id.nav_admin_feedback -> {
                    findNavController().navigate(R.id.action_admin_reports_to_feedback)
                    true
                }
                R.id.nav_admin_reports -> true
                R.id.nav_admin_more -> {
                    findNavController().navigate(R.id.action_admin_reports_to_send_notification)
                    true
                }
                else -> false
            }
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.reportsError.collect { error ->
                        if (error != null) {
                            if (currentTabIndex != 2) {
                                binding.layoutReportsError.visibility = View.VISIBLE
                                binding.tvReportsErrorMessage.text = error
                                binding.rvReportsList.visibility = View.GONE
                                binding.tvEmptyReportsMessage.visibility = View.GONE
                            }
                        } else {
                            binding.layoutReportsError.visibility = View.GONE
                            if (currentTabIndex == 0) {
                                val empty = adminViewModel.adminAuditLogs.value.isEmpty()
                                binding.tvEmptyReportsMessage.visibility = if (empty) View.VISIBLE else View.GONE
                                binding.rvReportsList.visibility = if (empty) View.GONE else View.VISIBLE
                            } else if (currentTabIndex == 1) {
                                val empty = adminViewModel.loginActivityReport.value.isEmpty()
                                binding.tvEmptyReportsMessage.visibility = if (empty) View.VISIBLE else View.GONE
                                binding.rvReportsList.visibility = if (empty) View.GONE else View.VISIBLE
                            }
                        }
                    }
                }

                launch {
                    adminViewModel.adminAuditLogs.collect { logs ->
                        auditAdapter.submitList(logs)
                        if (currentTabIndex == 0 && adminViewModel.reportsError.value == null) {
                            val empty = logs.isEmpty()
                            binding.tvEmptyReportsMessage.visibility = if (empty) View.VISIBLE else View.GONE
                            binding.rvReportsList.visibility = if (empty) View.GONE else View.VISIBLE
                        }
                    }
                }

                launch {
                    adminViewModel.loginActivityReport.collect { activities ->
                        loginTimelineAdapter.submitList(activities)
                        if (currentTabIndex == 1 && adminViewModel.reportsError.value == null) {
                            val empty = activities.isEmpty()
                            binding.tvEmptyReportsMessage.visibility = if (empty) View.VISIBLE else View.GONE
                            binding.rvReportsList.visibility = if (empty) View.GONE else View.VISIBLE
                        }
                    }
                }

                launch {
                    adminViewModel.systemHealth.collect { health ->
                        bindHealthBadge(binding.tvStatusPostgresRls, health["postgres"] ?: "Untested")
                        bindHealthBadge(binding.tvStatusGoTrueAuth, health["gotrue"] ?: "Untested")
                        bindHealthBadge(binding.tvStatusBroadcastService, health["broadcast"] ?: "Untested")
                        bindHealthBadge(binding.tvStatusSessionPipeline, health["sessions"] ?: "Untested")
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
                        binding.progressReportsLoading.visibility =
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
