package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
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
import com.mediguard.app.databinding.DialogSuspendUserBinding
import io.github.jan.supabase.gotrue.auth

class AdminSuspendUserBottomSheet : BottomSheetDialogFragment() {

    private var _binding: DialogSuspendUserBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by activityViewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private var targetUserId: String = ""
    private var targetUserName: String = ""
    private var targetUserEmail: String = ""
    private var currentRole: String = "USER"
    private var isCurrentlySuspended: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        targetUserId = arguments?.getString(ARG_USER_ID) ?: ""
        targetUserName = arguments?.getString(ARG_USER_NAME) ?: "User"
        targetUserEmail = arguments?.getString(ARG_USER_EMAIL) ?: ""
        currentRole = arguments?.getString(ARG_CURRENT_ROLE) ?: "USER"
        isCurrentlySuspended = arguments?.getBoolean(ARG_IS_SUSPENDED, false) ?: false
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = DialogSuspendUserBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.tvSuspendModalName.text = targetUserName
        binding.tvSuspendModalEmail.text = targetUserEmail
        binding.tvSuspendModalAvatar.text = targetUserName.firstOrNull()?.uppercase() ?: "U"

        if (isCurrentlySuspended) {
            binding.tvSuspendModalTitle.text = "Reactivate User"
            binding.btnConfirmSuspend.text = "Reactivate User"
            binding.btnConfirmSuspend.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#059669"))
        } else {
            binding.tvSuspendModalTitle.text = "Suspend User"
            binding.btnConfirmSuspend.text = "Suspend User"
            binding.btnConfirmSuspend.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#DC2626"))
        }

        binding.btnCloseSuspend.setOnClickListener { dismiss() }
        binding.btnCancelSuspend.setOnClickListener { dismiss() }

        binding.btnConfirmSuspend.setOnClickListener {
            if (targetUserId.isBlank()) {
                Toast.makeText(requireContext(), "Invalid user ID", Toast.LENGTH_SHORT).show()
                dismiss()
                return@setOnClickListener
            }
            val currentAdminId = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user?.id
            if (targetUserId == currentAdminId) {
                Toast.makeText(requireContext(), "You cannot suspend your own administrative account.", Toast.LENGTH_LONG).show()
                dismiss()
                return@setOnClickListener
            }
            val newSuspendedState = !isCurrentlySuspended
            adminViewModel.updateUserRole(targetUserId, currentRole, newSuspendedState)
            dismiss()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "AdminSuspendUserBottomSheet"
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
        ): AdminSuspendUserBottomSheet {
            return AdminSuspendUserBottomSheet().apply {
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
