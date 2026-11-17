package com.mediguard.app.ui.admin

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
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
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.databinding.FragmentAdminSendNotificationBinding
import kotlinx.coroutines.launch

class AdminSendNotificationFragment : Fragment() {

    private var _binding: FragmentAdminSendNotificationBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private var availableUsers: List<ProfileDto> = emptyList()
    private var selectedTargetUserId: String? = null
    private var selectedTargetUserName: String? = null
    private var currentSelectedAudienceId: Int = R.id.rbAudienceAll

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminSendNotificationBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        handleNavigationArguments()
        setupListeners()
        observeUsers()

        adminViewModel.loadUsers()
    }

    private fun handleNavigationArguments() {
        val argUserId = arguments?.getString("targetUserId")
        val argUserName = arguments?.getString("targetUserName")

        if (!argUserId.isNullOrBlank()) {
            selectedTargetUserId = argUserId
            selectedTargetUserName = argUserName ?: "Selected Patient"
            selectAudience(R.id.rbAudienceIndividual)
            binding.actvSelectUser.setText(selectedTargetUserName, false)
            binding.tvSelectedUserInfo.visibility = View.VISIBLE
            binding.tvSelectedUserInfo.text = "Target: $selectedTargetUserName"
        }
    }

    private fun setupListeners() {
        binding.btnSendNotifBack.setOnClickListener {
            findNavController().popBackStack()
        }

        binding.btnViewBroadcastHistory.setOnClickListener {
            findNavController().navigate(R.id.action_admin_send_notification_to_notifications)
        }

        setupAudienceSelection()

        binding.actvSelectUser.setOnItemClickListener { _, _, position, _ ->
            if (position in availableUsers.indices) {
                val selectedUser = availableUsers[position]
                selectedTargetUserId = selectedUser.id
                val displayName = selectedUser.fullName ?: selectedUser.displayName ?: selectedUser.email ?: "User"
                selectedTargetUserName = "$displayName (${selectedUser.email ?: selectedUser.id.take(8)})"
                binding.tvSelectedUserInfo.visibility = View.VISIBLE
                binding.tvSelectedUserInfo.text = "Target: $selectedTargetUserName"
                binding.tilSelectUser.error = null
            }
        }

        binding.btnSubmitBroadcast.setOnClickListener {
            validateAndSubmit()
        }
    }

    private fun setupAudienceSelection() {
        val audienceButtons = listOf(
            binding.rbAudienceAll,
            binding.rbAudiencePatients,
            binding.rbAudienceAdmins,
            binding.rbAudienceIndividual
        )

        audienceButtons.forEach { rb ->
            rb.setOnClickListener {
                handleAudienceClick(rb.id)
            }
        }
    }

    private fun handleAudienceClick(clickedId: Int) {
        // Tapping an already selected non-default audience toggles/deselects back to "All Users"
        val targetId = if (clickedId == currentSelectedAudienceId && clickedId != R.id.rbAudienceAll) {
            R.id.rbAudienceAll
        } else {
            clickedId
        }

        selectAudience(targetId)
    }

    private fun selectAudience(selectedId: Int) {
        currentSelectedAudienceId = selectedId
        val audienceButtons = listOf(
            binding.rbAudienceAll,
            binding.rbAudiencePatients,
            binding.rbAudienceAdmins,
            binding.rbAudienceIndividual
        )

        // Enforce strict mutual exclusion: exactly one radio button is checked, all others deselected
        for (button in audienceButtons) {
            button.isChecked = (button.id == selectedId)
        }

        val isIndividual = (selectedId == R.id.rbAudienceIndividual)
        binding.layoutIndividualUserPicker.visibility = if (isIndividual) View.VISIBLE else View.GONE
        if (isIndividual) {
            if (availableUsers.isEmpty()) {
                adminViewModel.loadUsers()
            }
        } else {
            binding.tilSelectUser.error = null
        }
    }

    private fun observeUsers() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                adminViewModel.usersList.collect { users ->
                    availableUsers = users
                    val userLabels = users.map { u ->
                        val name = u.fullName ?: u.displayName ?: "Patient"
                        val email = u.email ?: u.id.take(8)
                        val roleBadge = if (u.role.equals("ADMIN", ignoreCase = true)) " [ADMIN]" else ""
                        "$name ($email)$roleBadge"
                    }
                    val adapter = ArrayAdapter(
                        requireContext(),
                        android.R.layout.simple_dropdown_item_1line,
                        userLabels
                    )
                    binding.actvSelectUser.setAdapter(adapter)

                    // Re-bind if preselected
                    if (!selectedTargetUserId.isNullOrBlank()) {
                        val found = users.firstOrNull { it.id == selectedTargetUserId }
                        if (found != null) {
                            val name = found.fullName ?: found.displayName ?: found.email ?: "Patient"
                            selectedTargetUserName = "$name (${found.email ?: found.id.take(8)})"
                            binding.actvSelectUser.setText(selectedTargetUserName, false)
                            binding.tvSelectedUserInfo.text = "Target: $selectedTargetUserName"
                        }
                    }
                }
            }
        }
    }

    private fun validateAndSubmit() {
        val title = binding.etNotifTitle.text?.toString()?.trim().orEmpty()
        val message = binding.etNotifMessage.text?.toString()?.trim().orEmpty()

        if (title.length < 3) {
            binding.tilNotifTitle.error = "Title must be at least 3 characters"
            return
        } else {
            binding.tilNotifTitle.error = null
        }

        if (message.length < 5) {
            binding.tilNotifMessage.error = "Message content must be at least 5 characters"
            return
        } else {
            binding.tilNotifMessage.error = null
        }

        val checkedAudienceId = when {
            binding.rbAudienceIndividual.isChecked -> R.id.rbAudienceIndividual
            binding.rbAudiencePatients.isChecked -> R.id.rbAudiencePatients
            binding.rbAudienceAdmins.isChecked -> R.id.rbAudienceAdmins
            else -> R.id.rbAudienceAll
        }
        val (audience, audienceLabel) = when (checkedAudienceId) {
            R.id.rbAudienceIndividual -> {
                if (selectedTargetUserId.isNullOrBlank()) {
                    binding.tilSelectUser.error = "Please select a recipient patient"
                    return
                }
                binding.tilSelectUser.error = null
                "USER:$selectedTargetUserId" to (selectedTargetUserName ?: "Selected User")
            }
            R.id.rbAudiencePatients -> "PATIENTS" to "All Patients"
            R.id.rbAudienceAdmins -> "ADMINS" to "All Admins"
            else -> "ALL" to "All Users"
        }

        val category = when (binding.rgCategory.checkedRadioButtonId) {
            R.id.rbCategoryMaintenance -> "MAINTENANCE"
            R.id.rbCategoryAlert -> "IMPORTANT"
            R.id.rbCategoryGeneral -> "GENERAL"
            else -> "GENERAL"
        }

        val calculatedExpiresAt = when (binding.rgExpiry.checkedRadioButtonId) {
            R.id.rbExpiry24h -> {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    java.time.Instant.now().plus(24, java.time.temporal.ChronoUnit.HOURS).toString()
                } else null
            }
            R.id.rbExpiry7d -> {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    java.time.Instant.now().plus(7, java.time.temporal.ChronoUnit.DAYS).toString()
                } else null
            }
            else -> null
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Confirm Notification")
            .setMessage("Are you sure you want to send \"$title\" to $audienceLabel?")
            .setPositiveButton("Send Notification") { _, _ ->
                binding.btnSubmitBroadcast.isEnabled = false
                adminViewModel.sendBroadcast(
                    title = title,
                    message = message,
                    category = category,
                    targetAudience = audience,
                    scheduledAt = null,
                    expiresAt = calculatedExpiresAt
                ) { success ->
                    binding.btnSubmitBroadcast.isEnabled = true
                    if (success) {
                        Toast.makeText(requireContext(), "Notification sent successfully", Toast.LENGTH_SHORT).show()
                        findNavController().popBackStack()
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
