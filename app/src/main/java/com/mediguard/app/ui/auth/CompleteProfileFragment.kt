package com.mediguard.app.ui.auth

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.mediguard.app.MediGuardApplication
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.databinding.FragmentCompleteProfileBinding
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CompleteProfileFragment : Fragment() {

    private var _binding: FragmentCompleteProfileBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AuthViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    private var selectedProfilePhotoUri: String? = null

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { handleSelectedPhoto(it) }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCompleteProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnBack.setOnClickListener {
            findNavController().navigateUp()
        }

        // Setup Gender Pills
        binding.pillMale.setOnClickListener { updateGenderSelection("Male") }
        binding.pillFemale.setOnClickListener { updateGenderSelection("Female") }
        binding.pillOther.setOnClickListener { updateGenderSelection("Other") }
        updateGenderSelection("Male")

        // Setup Blood Group Dialog Picker (Instant 1-Click)
        val bloodOptions = arrayOf("A+", "A-", "B+", "B-", "AB+", "AB-", "O+", "O-")
        fun showBloodPicker() {
            val current = binding.actvBloodType.text.toString().trim()
            val selectedIndex = bloodOptions.indexOf(current)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Select Blood Group")
                .setSingleChoiceItems(bloodOptions, if (selectedIndex >= 0) selectedIndex else 0) { dialog, which ->
                    binding.actvBloodType.setText(bloodOptions[which], false)
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        binding.actvBloodType.setOnClickListener { showBloodPicker() }
        binding.cardBloodType.setOnClickListener { showBloodPicker() }

        // Setup Date of Birth Picker
        val openDatePicker = {
            val picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText("Select Date of Birth")
                .build()

            picker.addOnPositiveButtonClickListener { selection ->
                val formatter = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
                binding.etDob.setText(formatter.format(Date(selection)))
            }
            picker.show(childFragmentManager, "DOB_PICKER")
        }

        binding.etDob.setOnClickListener { openDatePicker() }
        binding.cardDob.setOnClickListener { openDatePicker() }

        // Setup Photo Picker
        val openPhotoPicker = {
            photoPickerLauncher.launch("image/*")
        }
        binding.layoutAvatar.setOnClickListener { openPhotoPicker() }
        binding.ivProfilePhoto.setOnClickListener { openPhotoPicker() }
        binding.badgeCamera.setOnClickListener { openPhotoPicker() }
        binding.tvTapToChange.setOnClickListener { openPhotoPicker() }

        // Pre-fill user data
        loadExistingUserData()

        // Check if navigated from Forgot Password
        val openChangePassword = arguments?.getBoolean("open_change_password", false) ?: false
        if (openChangePassword) {
            binding.root.post {
                showChangePasswordDialog()
            }
        }

        // Change Password Card
        binding.cardChangePassword.setOnClickListener {
            showChangePasswordDialog()
        }

        // Save Profile Button
        binding.btnSaveProfile.setOnClickListener {
            val name = binding.etFullName.text.toString().trim()
            val phone = binding.etPhone.text.toString().trim()
            val dob = binding.etDob.text.toString().trim()
            val bloodGroup = binding.actvBloodType.text.toString().trim()
            val gender = binding.actvGender.text.toString().trim()

            if (name.isBlank()) {
                binding.etFullName.error = "Full Name is required"
                return@setOnClickListener
            }
            if (phone.isBlank()) {
                binding.etPhone.error = "Phone Number is required"
                return@setOnClickListener
            }
            if (dob.isBlank()) {
                Toast.makeText(requireContext(), "Please select your date of birth", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (bloodGroup.isBlank()) {
                Toast.makeText(requireContext(), "Please select your blood group", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (gender.isBlank()) {
                Toast.makeText(requireContext(), "Please select your gender", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            viewModel.updateProfile(name, phone, dob, gender, bloodGroup, selectedProfilePhotoUri)
        }

        // Observe ViewModel AuthState
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.authState.collect { state ->
                    when (state) {
                        is AuthState.Loading -> {
                            binding.btnSaveProfile.isEnabled = false
                        }
                        is AuthState.Success -> {
                            binding.btnSaveProfile.isEnabled = true
                            Toast.makeText(requireContext(), "Profile updated successfully!", Toast.LENGTH_SHORT).show()
                            viewModel.resetState()
                            findNavController().navigate(R.id.action_complete_profile_to_home)
                        }
                        is AuthState.PasswordChanged -> {
                            binding.btnSaveProfile.isEnabled = true
                            Toast.makeText(requireContext(), "Password updated successfully!", Toast.LENGTH_LONG).show()
                            viewModel.resetState()
                        }
                        is AuthState.Error -> {
                            binding.btnSaveProfile.isEnabled = true
                            Toast.makeText(requireContext(), state.message, Toast.LENGTH_LONG).show()
                            viewModel.resetState()
                        }
                        else -> {
                            binding.btnSaveProfile.isEnabled = true
                        }
                    }
                }
            }
        }
    }

    private fun updateGenderSelection(selected: String) {
        val b = _binding ?: return
        b.actvGender.setText(selected, false)
        when (selected.lowercase(Locale.ROOT)) {
            "male" -> {
                b.pillMale.setBackgroundResource(R.drawable.bg_gender_pill_selected)
                b.tvMaleText.setTextColor(Color.parseColor("#0D9488"))
                b.tvMaleText.text = "♂ Male  ✓"

                b.pillFemale.setBackgroundResource(R.drawable.bg_gender_pill_unselected)
                b.tvFemaleText.setTextColor(Color.parseColor("#64748B"))
                b.tvFemaleText.text = "♀ Female"

                b.pillOther.setBackgroundResource(R.drawable.bg_gender_pill_unselected)
                b.tvOtherText.setTextColor(Color.parseColor("#64748B"))
                b.tvOtherText.text = "👥 Other"
            }
            "female" -> {
                b.pillMale.setBackgroundResource(R.drawable.bg_gender_pill_unselected)
                b.tvMaleText.setTextColor(Color.parseColor("#64748B"))
                b.tvMaleText.text = "♂ Male"

                b.pillFemale.setBackgroundResource(R.drawable.bg_gender_pill_selected)
                b.tvFemaleText.setTextColor(Color.parseColor("#0D9488"))
                b.tvFemaleText.text = "♀ Female  ✓"

                b.pillOther.setBackgroundResource(R.drawable.bg_gender_pill_unselected)
                b.tvOtherText.setTextColor(Color.parseColor("#64748B"))
                b.tvOtherText.text = "👥 Other"
            }
            else -> {
                b.pillMale.setBackgroundResource(R.drawable.bg_gender_pill_unselected)
                b.tvMaleText.setTextColor(Color.parseColor("#64748B"))
                b.tvMaleText.text = "♂ Male"

                b.pillFemale.setBackgroundResource(R.drawable.bg_gender_pill_unselected)
                b.tvFemaleText.setTextColor(Color.parseColor("#64748B"))
                b.tvFemaleText.text = "♀ Female"

                b.pillOther.setBackgroundResource(R.drawable.bg_gender_pill_selected)
                b.tvOtherText.setTextColor(Color.parseColor("#0D9488"))
                b.tvOtherText.text = "👥 Other  ✓"
            }
        }
    }

    private fun loadExistingUserData() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val session = SupabaseService.client.auth.currentSessionOrNull()
                val currentUserId = session?.user?.id
                val email = session?.user?.email.orEmpty()
                _binding?.etEmail?.setText(email)

                // Read metadata fields if present
                val metaData = session?.user?.userMetadata
                val metaName = metaData?.get("full_name")?.toString()?.removeSurrounding("\"")
                if (!metaName.isNullOrBlank()) {
                    _binding?.etFullName?.setText(metaName)
                }
                val metaPhone = metaData?.get("phone")?.toString()?.removeSurrounding("\"")
                if (!metaPhone.isNullOrBlank()) {
                    _binding?.etPhone?.setText(metaPhone)
                }
                val metaDob = metaData?.get("dob")?.toString()?.removeSurrounding("\"")
                if (!metaDob.isNullOrBlank()) {
                    _binding?.etDob?.setText(metaDob)
                }
                val metaGender = metaData?.get("gender")?.toString()?.removeSurrounding("\"")
                if (!metaGender.isNullOrBlank()) {
                    updateGenderSelection(metaGender)
                }
                val metaBlood = metaData?.get("blood_group")?.toString()?.removeSurrounding("\"")
                if (!metaBlood.isNullOrBlank()) {
                    _binding?.actvBloodType?.setText(metaBlood, false)
                }

                if (currentUserId != null) {
                    val db = AppDatabase.getDatabase(requireContext())
                    val localUser = withContext(Dispatchers.IO) {
                        db.userDao().getUserById(currentUserId)
                    }

                    if (localUser != null) {
                        if (localUser.fullName.isNotBlank()) _binding?.etFullName?.setText(localUser.fullName)
                        if (localUser.phone.isNotBlank()) _binding?.etPhone?.setText(localUser.phone)
                        if (!localUser.dob.isNullOrBlank()) _binding?.etDob?.setText(localUser.dob)
                        if (!localUser.bloodGroup.isNullOrBlank()) _binding?.actvBloodType?.setText(localUser.bloodGroup, false)
                        if (localUser.gender.isNotBlank()) updateGenderSelection(localUser.gender)
                    }

                    // Check profile photo in priority: userAvatarFile -> localUser.profilePhotoPath -> remote sync
                    val userAvatarFile = File(requireContext().filesDir, "users/$currentUserId/profile_avatar.jpg")
                    val localPath = localUser?.profilePhotoPath
                    val resolvedFile = when {
                        userAvatarFile.exists() -> userAvatarFile
                        !localPath.isNullOrBlank() && File(localPath).exists() -> File(localPath)
                        else -> null
                    }

                    if (resolvedFile != null) {
                        val bmp = BitmapFactory.decodeFile(resolvedFile.absolutePath)
                        if (bmp != null) {
                            _binding?.ivProfilePhoto?.setImageBitmap(bmp)
                            _binding?.tvTapToChangeText?.text = "Tap to change profile photo"
                            selectedProfilePhotoUri = resolvedFile.absolutePath
                        }
                    } else if (session.user != null) {
                        // Attempt sync from Supabase/Google avatar in background
                        withContext(Dispatchers.IO) {
                            com.mediguard.app.util.GoogleAvatarHelper.syncGoogleAvatarOnFirstLogin(requireContext(), session.user!!)
                            if (userAvatarFile.exists()) {
                                val bmp = BitmapFactory.decodeFile(userAvatarFile.absolutePath)
                                if (bmp != null) {
                                    withContext(Dispatchers.Main) {
                                        _binding?.ivProfilePhoto?.setImageBitmap(bmp)
                                        _binding?.tvTapToChangeText?.text = "Tap to change profile photo"
                                        selectedProfilePhotoUri = userAvatarFile.absolutePath
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun handleSelectedPhoto(uri: Uri) {
        val userId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
        val userDir = File(requireContext().filesDir, "users/$userId")
        userDir.mkdirs()
        val targetFile = File(userDir, "profile_avatar.jpg")

        childFragmentManager.setFragmentResultListener(
            com.mediguard.app.ui.common.ImageCropDialogFragment.REQUEST_KEY_CROP,
            viewLifecycleOwner
        ) { _, bundle ->
            val path = bundle.getString(com.mediguard.app.ui.common.ImageCropDialogFragment.BUNDLE_KEY_PATH)
            if (!path.isNullOrBlank()) {
                val file = File(path)
                if (file.exists()) {
                    val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    binding.ivProfilePhoto.setImageBitmap(bmp)
                    binding.tvTapToChangeText.text = "Tap to change profile photo"
                    selectedProfilePhotoUri = file.absolutePath

                    val session = SupabaseService.client.auth.currentSessionOrNull()
                    if (session?.user != null) {
                        val db = AppDatabase.getDatabase(requireContext())
                        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                            val user = db.userDao().getUserById(session.user!!.id)
                            if (user != null) {
                                db.userDao().insertUser(user.copy(profilePhotoPath = file.absolutePath))
                            }
                        }
                    }
                    Toast.makeText(requireContext(), "Profile photo updated", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val cropDialog = com.mediguard.app.ui.common.ImageCropDialogFragment.newInstance(
            uri,
            targetFile.absolutePath,
            "Crop Profile Photo"
        )
        cropDialog.show(childFragmentManager, com.mediguard.app.ui.common.ImageCropDialogFragment.TAG)
    }

    private fun showChangePasswordDialog() {
        val context = requireContext()
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(50, 40, 50, 20)
        }

        val tilNewPassword = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = "New Password (min 6 characters)"
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        }
        val etNewPassword = TextInputEditText(context).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        tilNewPassword.addView(etNewPassword)

        val tilConfirmPassword = TextInputLayout(context, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = "Confirm New Password"
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        }
        val etConfirmPassword = TextInputEditText(context).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        tilConfirmPassword.addView(etConfirmPassword)

        layout.addView(tilNewPassword)
        layout.addView(tilConfirmPassword)

        MaterialAlertDialogBuilder(context)
            .setTitle("Change Password")
            .setMessage("Enter your new password below:")
            .setView(layout)
            .setPositiveButton("Update Password") { _, _ ->
                val newPass = etNewPassword.text?.toString()?.trim().orEmpty()
                val confirmPass = etConfirmPassword.text?.toString()?.trim().orEmpty()

                if (newPass.length < 6) {
                    Toast.makeText(context, "Password must be at least 6 characters", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newPass != confirmPass) {
                    Toast.makeText(context, "Passwords do not match", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                viewModel.changePassword(newPass)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
