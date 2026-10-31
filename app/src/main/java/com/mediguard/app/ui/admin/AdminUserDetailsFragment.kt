package com.mediguard.app.ui.admin

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import android.graphics.BitmapFactory
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.FeedbackDto
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.databinding.FragmentAdminUserDetailsBinding
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class AdminUserDetailsFragment : Fragment() {

    private var _binding: FragmentAdminUserDetailsBinding? = null
    private val binding get() = _binding!!

    private val adminViewModel: AdminViewModel by activityViewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private lateinit var timelineAdapter: UserTimelineAdapter
    private lateinit var medicinesAdapter: AdminUserMedicinesAdapter
    private lateinit var feedbackAdapter: AdminFeedbackAdapter
    private var currentTabIndex: Int = 1
    private var currentUserId: String = ""
    private var currentUserProfile: ProfileDto? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentUserId = arguments?.getString("userId") ?: ""
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAdminUserDetailsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupAdapters()
        setupListeners()
        observeViewModel()

        if (currentUserId.isNotBlank()) {
            adminViewModel.loadUserDetails(currentUserId)
        } else {
            Toast.makeText(requireContext(), "User ID not found", Toast.LENGTH_SHORT).show()
            findNavController().popBackStack()
        }
    }

    private fun setupAdapters() {
        timelineAdapter = UserTimelineAdapter()
        medicinesAdapter = AdminUserMedicinesAdapter()
        feedbackAdapter = AdminFeedbackAdapter { feedback ->
            showReviewFeedbackDialog(feedback)
        }
        binding.rvUserActivityTimeline.layoutManager = LinearLayoutManager(requireContext())
        selectTab(1)
    }

    private fun setupListeners() {
        binding.btnDetailsBack.setOnClickListener {
            findNavController().popBackStack()
        }

        binding.btnDetailsMore.setOnClickListener { view ->
            val popup = androidx.appcompat.widget.PopupMenu(requireContext(), view)
            popup.menu.add(0, 1, 0, "Change User Role")
            popup.menu.add(0, 2, 1, if (currentUserProfile?.isSuspended == true) "Reactivate Account" else "Suspend Account")
            popup.menu.add(0, 3, 2, "Send Password Reset Email")
            popup.menu.add(0, 4, 3, "Send Direct Notification")
            popup.menu.add(0, 5, 4, "Refresh Data")
            popup.menu.add(0, 6, 5, "Delete User Account")
            popup.setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    1 -> binding.btnActionChangeRole.performClick()
                    2 -> binding.btnActionSuspend.performClick()
                    3 -> binding.btnActionResetPassword.performClick()
                    4 -> binding.btnActionSendNotification.performClick()
                    5 -> {
                        adminViewModel.loadUserDetails(currentUserId)
                        Toast.makeText(requireContext(), "Refreshing details...", Toast.LENGTH_SHORT).show()
                    }
                    6 -> binding.btnActionDeleteUser.performClick()
                }
                true
            }
            popup.show()
        }

        binding.btnActionSendNotification.setOnClickListener {
            val user = currentUserProfile
            val bundle = Bundle().apply {
                putString("targetUserId", currentUserId)
                putString("targetUserName", user?.fullName ?: user?.displayName ?: user?.email ?: "Patient")
            }
            findNavController().navigate(R.id.action_admin_user_details_to_send_notification, bundle)
        }

        binding.btnActionDeleteUser.setOnClickListener {
            showDeleteUserConfirmationDialog()
        }

        binding.btnActionChangeRole.setOnClickListener {
            currentUserProfile?.let { user ->
                AdminChangeRoleBottomSheet.newInstance(
                    userId = user.id,
                    userName = user.fullName ?: user.displayName ?: "User",
                    userEmail = user.email ?: "",
                    currentRole = user.role ?: "USER",
                    isSuspended = user.isSuspended ?: false
                ).show(childFragmentManager, AdminChangeRoleBottomSheet.TAG)
            }
        }

        binding.btnActionSuspend.setOnClickListener {
            currentUserProfile?.let { user ->
                val currentAdminId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
                if (user.id == currentAdminId) {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Action Restricted")
                        .setMessage("You cannot suspend your own administrative account to prevent admin lockout.")
                        .setPositiveButton("OK", null)
                        .show()
                    return@setOnClickListener
                }

                AdminSuspendUserBottomSheet.newInstance(
                    userId = user.id,
                    userName = user.fullName ?: user.displayName ?: "User",
                    userEmail = user.email ?: "",
                    currentRole = user.role ?: "USER",
                    isSuspended = user.isSuspended ?: false
                ).show(childFragmentManager, AdminSuspendUserBottomSheet.TAG)
            }
        }

        binding.btnActionResetPassword.setOnClickListener {
            val email = currentUserProfile?.email
            if (!email.isNullOrBlank()) {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Reset Password")
                    .setMessage("Send a secure password recovery email to $email?")
                    .setPositiveButton("Send Reset Email") { _, _ ->
                        lifecycleScope.launch {
                            try {
                                SupabaseService.client.auth.resetPasswordForEmail(email)
                                Toast.makeText(
                                    requireContext(),
                                    "Password recovery email sent successfully",
                                    Toast.LENGTH_LONG
                                ).show()
                            } catch (e: Exception) {
                                val sanitized = adminViewModel.sanitizeErrorMessage(e)
                                Toast.makeText(
                                    requireContext(),
                                    "Failed to send recovery email: $sanitized",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            } else {
                Toast.makeText(requireContext(), "User does not have a registered email", Toast.LENGTH_SHORT).show()
            }
        }

        binding.tabDetailMedicines.setOnClickListener {
            selectTab(0)
        }

        binding.tabDetailActivity.setOnClickListener {
            selectTab(1)
        }

        binding.tabDetailFeedback.setOnClickListener {
            selectTab(2)
        }

        binding.btnActionViewPrescriptions.setOnClickListener {
            val bundle = Bundle().apply {
                putString("filterUserId", currentUserId)
            }
            findNavController().navigate(R.id.action_admin_user_details_to_prescriptions, bundle)
        }

        binding.btnActionViewChats.setOnClickListener {
            val bundle = Bundle().apply {
                putString("filterUserId", currentUserId)
            }
            findNavController().navigate(R.id.action_admin_user_details_to_chats, bundle)
        }

        binding.btnViewFullActivityHistory.setOnClickListener {
            val bundle = Bundle().apply {
                putString("filterUserId", currentUserId)
                putString("filterUserName", currentUserProfile?.fullName ?: currentUserProfile?.displayName ?: "User")
            }
            findNavController().navigate(R.id.action_admin_user_details_to_reports, bundle)
        }
    }

    private fun showDeleteUserConfirmationDialog() {
        val currentAdminId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
        if (currentUserId == currentAdminId) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Action Restricted")
                .setMessage("You cannot delete your own administrative account to prevent admin lockout.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val user = currentUserProfile
        val userName = user?.fullName ?: user?.displayName ?: user?.email ?: "this user"

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Permanently Delete User Account?")
            .setMessage("Are you sure you want to permanently delete the account for $userName?\n\nAll associated patient records, medicines, dose history, and messages will be permanently removed. This action cannot be undone.")
            .setPositiveButton("Delete User") { _, _ ->
                adminViewModel.deleteUserAccount(currentUserId, "Deleted by administrator via Admin Console") { success ->
                    if (success) {
                        Toast.makeText(requireContext(), "User account deleted successfully", Toast.LENGTH_SHORT).show()
                        findNavController().popBackStack()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showReviewFeedbackDialog(feedback: FeedbackDto) {
        val statuses = arrayOf("PENDING", "REVIEWED", "RESOLVED")
        var selectedStatus = feedback.status

        val input = android.widget.EditText(requireContext()).apply {
            hint = "Admin review notes (optional)"
            textSize = 14f
            setPadding(32, 24, 32, 24)
        }

        val container = android.widget.LinearLayout(requireContext()).apply {
            orientation = android.widget.LinearLayout.VERTICAL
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
                    // Reload user feedback
                    currentUserProfile?.id?.let { adminViewModel.loadUserDetails(it) }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun selectTab(index: Int) {
        currentTabIndex = index
        val selectedBg = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.brand_teal)
        val unselectedBg = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.badge_neutral_bg)
        val selectedText = Color.WHITE
        val unselectedText = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.badge_neutral_text)

        when (index) {
            0 -> {
                binding.tabDetailMedicines.backgroundTintList = ColorStateList.valueOf(selectedBg)
                binding.tabDetailMedicines.setTextColor(selectedText)
                binding.tabDetailActivity.backgroundTintList = ColorStateList.valueOf(unselectedBg)
                binding.tabDetailActivity.setTextColor(unselectedText)
                binding.tabDetailFeedback.backgroundTintList = ColorStateList.valueOf(unselectedBg)
                binding.tabDetailFeedback.setTextColor(unselectedText)

                binding.rvUserActivityTimeline.adapter = medicinesAdapter
                binding.tvTabContentTitle.text = "Patient Medicines"
                binding.btnViewFullActivityHistory.visibility = View.GONE

                val items = adminViewModel.selectedUserMedicines.value
                binding.tvNoActivityTimeline.text = "No medicines recorded for this user"
                binding.tvNoActivityTimeline.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                binding.rvUserActivityTimeline.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
            }
            1 -> {
                binding.tabDetailActivity.backgroundTintList = ColorStateList.valueOf(selectedBg)
                binding.tabDetailActivity.setTextColor(selectedText)
                binding.tabDetailMedicines.backgroundTintList = ColorStateList.valueOf(unselectedBg)
                binding.tabDetailMedicines.setTextColor(unselectedText)
                binding.tabDetailFeedback.backgroundTintList = ColorStateList.valueOf(unselectedBg)
                binding.tabDetailFeedback.setTextColor(unselectedText)

                binding.rvUserActivityTimeline.adapter = timelineAdapter
                binding.tvTabContentTitle.text = "Login & Activity Timeline"
                binding.btnViewFullActivityHistory.visibility = View.VISIBLE

                val error = adminViewModel.userTimelineError.value
                val items = adminViewModel.userActivityTimeline.value
                if (error != null) {
                    binding.tvNoActivityTimeline.text = error
                    binding.tvNoActivityTimeline.visibility = View.VISIBLE
                    binding.rvUserActivityTimeline.visibility = View.GONE
                } else {
                    binding.tvNoActivityTimeline.text = "No recent login activity"
                    binding.tvNoActivityTimeline.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                    binding.rvUserActivityTimeline.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
                }
            }
            2 -> {
                binding.tabDetailFeedback.backgroundTintList = ColorStateList.valueOf(selectedBg)
                binding.tabDetailFeedback.setTextColor(selectedText)
                binding.tabDetailMedicines.backgroundTintList = ColorStateList.valueOf(unselectedBg)
                binding.tabDetailMedicines.setTextColor(unselectedText)
                binding.tabDetailActivity.backgroundTintList = ColorStateList.valueOf(unselectedBg)
                binding.tabDetailActivity.setTextColor(unselectedText)

                binding.rvUserActivityTimeline.adapter = feedbackAdapter
                binding.tvTabContentTitle.text = "Submitted User Feedback"
                binding.btnViewFullActivityHistory.visibility = View.GONE

                val items = adminViewModel.selectedUserFeedback.value
                binding.tvNoActivityTimeline.text = "No feedback submitted by this user"
                binding.tvNoActivityTimeline.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
                binding.rvUserActivityTimeline.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
            }
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    adminViewModel.selectedUser.collect { user ->
                        currentUserProfile = user
                        user?.let { bindUserData(it) }
                    }
                }

                launch {
                    adminViewModel.selectedUserMedicinesCount.collect { count ->
                        binding.tvDetailTotalMedicines.text = count.toString()
                        binding.tabDetailMedicines.text = "Medicines ($count)"
                    }
                }

                launch {
                    adminViewModel.selectedUserMedicines.collect { medicines ->
                        medicinesAdapter.submitList(medicines)
                        if (currentTabIndex == 0) {
                            binding.tvNoActivityTimeline.text = "No medicines recorded for this user"
                            binding.tvNoActivityTimeline.visibility = if (medicines.isEmpty()) View.VISIBLE else View.GONE
                            binding.rvUserActivityTimeline.visibility = if (medicines.isEmpty()) View.GONE else View.VISIBLE
                        }
                    }
                }

                launch {
                    adminViewModel.selectedUserFeedbackCount.collect { count ->
                        binding.tvDetailFeedbackSubmitted.text = count.toString()
                        binding.tabDetailFeedback.text = "Feedback ($count)"
                    }
                }

                launch {
                    adminViewModel.selectedUserFeedback.collect { feedbackList ->
                        feedbackAdapter.submitList(feedbackList)
                        if (currentTabIndex == 2) {
                            binding.tvNoActivityTimeline.text = "No feedback submitted by this user"
                            binding.tvNoActivityTimeline.visibility = if (feedbackList.isEmpty()) View.VISIBLE else View.GONE
                            binding.rvUserActivityTimeline.visibility = if (feedbackList.isEmpty()) View.GONE else View.VISIBLE
                        }
                    }
                }

                launch {
                    adminViewModel.userActivityTimeline.collect { timeline ->
                        timelineAdapter.submitList(timeline)
                        if (currentTabIndex == 1) {
                            val error = adminViewModel.userTimelineError.value
                            if (error != null) {
                                binding.tvNoActivityTimeline.text = error
                                binding.tvNoActivityTimeline.visibility = View.VISIBLE
                                binding.rvUserActivityTimeline.visibility = View.GONE
                            } else {
                                binding.tvNoActivityTimeline.text = "No recent login activity"
                                binding.tvNoActivityTimeline.visibility = if (timeline.isEmpty()) View.VISIBLE else View.GONE
                                binding.rvUserActivityTimeline.visibility = if (timeline.isEmpty()) View.GONE else View.VISIBLE
                            }
                        }
                    }
                }

                launch {
                    adminViewModel.userTimelineError.collect { error ->
                        if (currentTabIndex == 1 && error != null) {
                            binding.tvNoActivityTimeline.text = error
                            binding.tvNoActivityTimeline.visibility = View.VISIBLE
                            binding.rvUserActivityTimeline.visibility = View.GONE
                        }
                    }
                }
            }
        }
    }

    private fun bindUserData(user: ProfileDto) {
        val name = user.fullName ?: user.displayName ?: "User"
        binding.tvProfileFullNameHeader.text = name
        binding.tvDetailFullName.text = name
        
        loadUserPhoto(user.id, name)

        val email = user.email ?: "Not provided"
        binding.tvProfileEmailHeader.text = email
        binding.tvDetailEmail.text = email

        val phone = user.phone ?: "Not provided"
        binding.tvDetailPhone.text = phone

        val dob = user.dob ?: "Not provided"
        binding.tvDetailDob.text = dob

        val gender = user.gender?.replaceFirstChar { it.uppercase() } ?: "Not provided"
        binding.tvDetailGender.text = gender

        val blood = user.bloodGroup ?: "Not provided"
        binding.tvDetailBloodGroup.text = blood

        val joinedDateFormatted = formatTimestamp(user.createdAt)
        binding.tvProfileJoinedDateHeader.text = "Joined $joinedDateFormatted"
        binding.tvDetailJoinedDate.text = joinedDateFormatted

        val lastLoginFormatted = formatTimestamp(user.updatedAt)
        binding.tvDetailLastLogin.text = lastLoginFormatted

        val isSuspended = user.isSuspended ?: false
        val successBg = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_success_bg)
        val successText = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_success_text)
        val errorBg = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_error_bg)
        val errorText = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_error_text)

        if (isSuspended) {
            binding.tvProfileStatusBadge.text = "Suspended"
            binding.tvProfileStatusBadge.background = requireContext().getDrawable(R.drawable.bg_pill_red)
            binding.tvProfileStatusBadge.setTextColor(errorText)

            binding.dotAccountStatus.background = requireContext().getDrawable(R.drawable.bg_circle_red)
            binding.tvDetailAccountStatus.text = "Suspended"
            binding.tvDetailAccountStatus.setTextColor(errorText)

            binding.tvActionSuspendText.text = "Reactivate User"
            binding.tvActionSuspendText.setTextColor(successText)
            binding.ivActionSuspendIcon.imageTintList = ColorStateList.valueOf(successText)
            binding.btnActionSuspend.setCardBackgroundColor(successBg)
        } else {
            binding.tvProfileStatusBadge.text = "Active"
            binding.tvProfileStatusBadge.background = requireContext().getDrawable(R.drawable.bg_pill_green)
            binding.tvProfileStatusBadge.setTextColor(successText)

            binding.dotAccountStatus.background = requireContext().getDrawable(R.drawable.bg_circle_green)
            binding.tvDetailAccountStatus.text = "Active"
            binding.tvDetailAccountStatus.setTextColor(successText)

            binding.tvActionSuspendText.text = "Suspend User"
            binding.tvActionSuspendText.setTextColor(errorText)
            binding.ivActionSuspendIcon.imageTintList = ColorStateList.valueOf(errorText)
            binding.btnActionSuspend.setCardBackgroundColor(errorBg)
        }

        val role = if (user.role == "ADMIN") "Administrator" else "Patient"
        binding.tvProfileRoleBadge.text = role
        binding.tvDetailUserRole.text = role
        if (user.role == "ADMIN") {
            val purpleBg = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_purple_bg)
            val purpleText = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_purple_text)
            binding.tvProfileRoleBadge.backgroundTintList = ColorStateList.valueOf(purpleBg)
            binding.tvProfileRoleBadge.setTextColor(purpleText)
        } else {
            val infoBg = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_info_bg)
            val infoText = androidx.core.content.ContextCompat.getColor(requireContext(), com.mediguard.app.R.color.badge_info_text)
            binding.tvProfileRoleBadge.backgroundTintList = ColorStateList.valueOf(infoBg)
            binding.tvProfileRoleBadge.setTextColor(infoText)
        }
    }

    private fun loadUserPhoto(userId: String, name: String) {
        binding.ivProfileAvatarLarge.visibility = View.GONE
        binding.tvProfileAvatarLarge.visibility = View.VISIBLE
        binding.tvProfileAvatarLarge.text = name.firstOrNull()?.uppercase() ?: "U"

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val userAvatarFile = File(requireContext().filesDir, "users/$userId/profile_avatar.jpg")
                var loadedBmp: android.graphics.Bitmap? = null
                if (userAvatarFile.exists()) {
                    loadedBmp = BitmapFactory.decodeFile(userAvatarFile.absolutePath)
                } else {
                    withContext(Dispatchers.IO) {
                        try {
                            val storagePath = "$userId/avatar.jpg"
                            val bytes = SupabaseService.client.storage["prescriptions"].downloadAuthenticated(storagePath)
                            userAvatarFile.parentFile?.mkdirs()
                            userAvatarFile.writeBytes(bytes)
                            loadedBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        } catch (_: Exception) {}
                    }
                }

                if (loadedBmp != null && _binding != null) {
                    binding.ivProfileAvatarLarge.setImageBitmap(loadedBmp)
                    binding.ivProfileAvatarLarge.visibility = View.VISIBLE
                    binding.tvProfileAvatarLarge.visibility = View.GONE
                }
            } catch (_: Exception) {}
        }
    }

    private fun formatTimestamp(raw: String?): String {
        return com.mediguard.app.util.DateTimeUtils.formatToLocalDisplay(raw)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
