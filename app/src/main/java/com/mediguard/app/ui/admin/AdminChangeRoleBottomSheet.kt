package com.mediguard.app.ui.admin

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.activityViewModels
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.databinding.DialogChangeRoleBinding
import io.github.jan.supabase.gotrue.auth

class AdminChangeRoleBottomSheet : BottomSheetDialogFragment() {

    private var _binding: DialogChangeRoleBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by activityViewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private var targetUserId: String = ""
    private var targetUserName: String = ""
    private var targetUserEmail: String = ""
    private var currentRole: String = "USER"
    private var isSuspended: Boolean = false
    private var selectedRole: String = "USER"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        targetUserId = arguments?.getString(ARG_USER_ID) ?: ""
        targetUserName = arguments?.getString(ARG_USER_NAME) ?: "User"
        targetUserEmail = arguments?.getString(ARG_USER_EMAIL) ?: ""
        currentRole = arguments?.getString(ARG_CURRENT_ROLE) ?: "USER"
        isSuspended = arguments?.getBoolean(ARG_IS_SUSPENDED, false) ?: false
        selectedRole = currentRole
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogChangeRoleBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvRoleModalName.text = targetUserName
        binding.tvRoleModalEmail.text = targetUserEmail
        binding.tvRoleModalAvatar.text = targetUserName.firstOrNull()?.uppercase() ?: "U"

        updateRoleSelection(selectedRole)

        binding.btnCloseChangeRole.setOnClickListener {
            dismiss()
        }

        binding.cardOptionPatient.setOnClickListener {
            val currentAdminId = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user?.id
            if (targetUserId == currentAdminId) {
                Toast.makeText(requireContext(), "You cannot revoke your own administrator role.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            updateRoleSelection("USER")
        }

        binding.cardOptionAdmin.setOnClickListener {
            updateRoleSelection("ADMIN")
        }

        binding.btnSubmitRoleUpdate.setOnClickListener {
            if (targetUserId.isBlank()) {
                Toast.makeText(requireContext(), "Invalid user ID", Toast.LENGTH_SHORT).show()
                dismiss()
                return@setOnClickListener
            }
            val currentAdminId = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user?.id
            if (targetUserId == currentAdminId && selectedRole != "ADMIN") {
                Toast.makeText(requireContext(), "You cannot revoke your own administrator privileges.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            adminViewModel.updateUserRole(targetUserId, selectedRole, isSuspended)
            dismiss()
        }
    }

    private fun updateRoleSelection(role: String) {
        selectedRole = role
        val isPatient = role != "ADMIN"
        val activeTeal = Color.parseColor("#00897B")
        val greyBorder = Color.parseColor("#E5E7EB")

        binding.rbPatientRole.isChecked = isPatient
        binding.rbAdminRole.isChecked = !isPatient

        binding.cardOptionPatient.strokeColor = if (isPatient) activeTeal else greyBorder
        binding.cardOptionPatient.strokeWidth = if (isPatient) 4 else 2

        binding.cardOptionAdmin.strokeColor = if (!isPatient) activeTeal else greyBorder
        binding.cardOptionAdmin.strokeWidth = if (!isPatient) 4 else 2
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "AdminChangeRoleBottomSheet"
        private const val ARG_USER_ID = "userId"
        private const val ARG_USER_NAME = "userName"
        private const val ARG_USER_EMAIL = "userEmail"
        private const val ARG_CURRENT_ROLE = "currentRole"
        private const val ARG_IS_SUSPENDED = "isSuspended"

        fun newInstance(
            userId: String,
            userName: String,
            userEmail: String,
            currentRole: String,
            isSuspended: Boolean
        ): AdminChangeRoleBottomSheet {
            return AdminChangeRoleBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_USER_ID, userId)
                    putString(ARG_USER_NAME, userName)
                    putString(ARG_USER_EMAIL, userEmail)
                    putString(ARG_CURRENT_ROLE, currentRole)
                    putBoolean(ARG_IS_SUSPENDED, isSuspended)
                }
            }
        }
    }
}
