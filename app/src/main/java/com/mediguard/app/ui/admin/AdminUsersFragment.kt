package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentAdminUsersBinding
import kotlinx.coroutines.launch

class AdminUsersFragment : Fragment() {

    private var _binding: FragmentAdminUsersBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var userListAdapter: AdminUserListAdapter
    private var currentFilter: String = "ALL"

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminUsersBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupRecyclerView()
        setupFilters()
        setupSearch()
        setupBottomNav()
        setupHeaderActions()
        observeViewModel()

        adminViewModel.loadUsers()
    }

    override fun onResume() {
        super.onResume()
        binding.adminBottomNav.selectedItemId = R.id.nav_admin_users
        adminViewModel.refreshUnreadBadge()
        adminViewModel.loadUsers(binding.etSearchUsersQuery.text?.toString(), currentFilter)
    }

    private fun setupRecyclerView() {
        userListAdapter = AdminUserListAdapter { profile ->
            val bundle = Bundle().apply {
                putString("userId", profile.id)
            }
            findNavController().navigate(R.id.action_admin_users_to_details, bundle)
        }
        binding.rvAdminUsersList.layoutManager = LinearLayoutManager(requireContext())
        binding.rvAdminUsersList.adapter = userListAdapter
    }

    private var totalCount = 0
    private var patientsCount = 0
    private var adminsCount = 0
    private var suspendedCount = 0

    private fun setupFilters() {
        binding.btnFilterUsers.setOnClickListener {
            val filterOptions = arrayOf("All Users", "Patients Only", "Admins Only", "Suspended Accounts")
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle("Filter Users")
                .setItems(filterOptions) { _, which ->
                    when (which) {
                        0 -> binding.chipAllUsers.isChecked = true
                        1 -> binding.chipPatients.isChecked = true
                        2 -> binding.chipAdmins.isChecked = true
                        3 -> binding.chipSuspended.isChecked = true
                    }
                }
                .show()
        }

        binding.chipGroupUsersFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = when {
                checkedIds.contains(R.id.chipPatients) -> "PATIENTS"
                checkedIds.contains(R.id.chipAdmins) -> "ADMINS"
                checkedIds.contains(R.id.chipSuspended) -> "SUSPENDED"
                else -> "ALL"
            }
            updateChipStyles()
            adminViewModel.loadUsers(binding.etSearchUsersQuery.text?.toString(), currentFilter)
        }
    }

    private fun updateChipStyles() {
        val teal = Color.parseColor("#00897B")
        val white = Color.WHITE
        val greyText = Color.parseColor("#374151")
        val strokeColor = Color.parseColor("#E5E7EB")

        val chips = listOf(
            binding.chipAllUsers,
            binding.chipPatients,
            binding.chipAdmins,
            binding.chipSuspended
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

    private fun setupSearch() {
        binding.etSearchUsersQuery.doAfterTextChanged { text ->
            adminViewModel.loadUsers(text?.toString(), currentFilter)
        }
    }

    private fun setupHeaderActions() {
        binding.btnNotificationBell.setOnClickListener {
            findNavController().navigate(R.id.action_admin_users_to_notifications)
        }
    }

    private fun setupBottomNav() {
        binding.adminBottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_admin_dashboard -> {
                    findNavController().navigate(R.id.action_admin_users_to_dashboard)
                    true
                }
                R.id.nav_admin_users -> true
                R.id.nav_admin_feedback -> {
                    findNavController().navigate(R.id.action_admin_users_to_feedback)
                    true
                }
                R.id.nav_admin_reports -> {
                    findNavController().navigate(R.id.action_admin_users_to_reports)
                    true
                }
                R.id.nav_admin_more -> {
                    findNavController().navigate(R.id.action_admin_users_to_send_notification)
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
                    adminViewModel.usersList.collect { list ->
                        userListAdapter.submitList(list)
                        binding.tvEmptyUsersMessage.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE

                        // Track stable counts when on unfiltered view
                        if (currentFilter == "ALL" && binding.etSearchUsersQuery.text.isNullOrBlank()) {
                            totalCount = list.size
                            patientsCount = list.count { it.role != "ADMIN" && it.isSuspended != true }
                            adminsCount = list.count { it.role == "ADMIN" }
                            suspendedCount = list.count { it.isSuspended == true }
                        }

                        binding.chipAllUsers.text = if (totalCount > 0) "All ($totalCount)" else "All"
                        binding.chipPatients.text = if (patientsCount > 0) "Patients ($patientsCount)" else "Patients"
                        binding.chipAdmins.text = if (adminsCount > 0) "Admins ($adminsCount)" else "Admins"
                        binding.chipSuspended.text = if (suspendedCount > 0) "Suspended ($suspendedCount)" else "Suspended"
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
                        binding.progressUsersLoading.visibility = if (loading) View.VISIBLE else View.GONE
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
