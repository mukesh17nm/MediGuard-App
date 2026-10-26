package com.mediguard.app.ui.admin

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.FragmentAdminSendNotificationBinding

class AdminSendNotificationFragment : Fragment() {

    private var _binding: FragmentAdminSendNotificationBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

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

        binding.btnSendNotifBack.setOnClickListener {
            findNavController().popBackStack()
        }

        binding.btnViewBroadcastHistory.setOnClickListener {
            findNavController().navigate(R.id.action_admin_send_notification_to_notifications)
        }

        binding.btnSubmitBroadcast.setOnClickListener {
            validateAndSubmit()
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

        val audience = when (binding.rgTargetAudience.checkedRadioButtonId) {
            R.id.rbAudiencePatients -> "PATIENTS"
            R.id.rbAudienceAdmins -> "ADMINS"
            R.id.rbAudienceAll -> "ALL"
            else -> "ALL"
        }

        val category = when (binding.rgCategory.checkedRadioButtonId) {
            R.id.rbCategoryMaintenance -> "MAINTENANCE"
            R.id.rbCategoryAlert -> "IMPORTANT"
            R.id.rbCategoryGeneral -> "GENERAL"
            else -> "GENERAL"
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Confirm Broadcast")
            .setMessage("Are you sure you want to broadcast \"$title\" to $audience?")
            .setPositiveButton("Broadcast") { _, _ ->
                binding.btnSubmitBroadcast.isEnabled = false
                adminViewModel.sendBroadcast(title, message, category, audience) { success ->
                    binding.btnSubmitBroadcast.isEnabled = true
                    if (success) {
                        Toast.makeText(requireContext(), "Broadcast sent successfully", Toast.LENGTH_SHORT).show()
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
