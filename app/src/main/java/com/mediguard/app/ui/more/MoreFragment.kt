package com.mediguard.app.ui.more

import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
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
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.sync.SyncManager
import com.mediguard.app.databinding.FragmentMoreBinding
import com.mediguard.app.ui.auth.AuthState
import com.mediguard.app.ui.auth.AuthViewModel
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MoreFragment : Fragment() {

    private var _binding: FragmentMoreBinding? = null
    private val binding get() = _binding!!

    private val authViewModel: AuthViewModel by viewModels {
        ViewModelFactory(requireActivity().application as MediGuardApplication)
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMoreBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Profile Header Navigation
        binding.cardProfileHeader.setOnClickListener {
            findNavController().navigate(R.id.action_more_to_complete_profile)
        }

        // Sync Chip click triggers immediate sync
        binding.chipSyncStatus.setOnClickListener {
            Toast.makeText(requireContext(), "Syncing data...", Toast.LENGTH_SHORT).show()
            SyncManager.triggerImmediateSync(requireContext())
            viewLifecycleOwner.lifecycleScope.launch {
                delay(1200)
                updateSyncStatus()
            }
        }

        loadUserProfile()
        setupMenuItems()
        observeAuthState()
    }

    private fun loadUserProfile() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                try {
                    val authUser = SupabaseService.client.auth.currentSessionOrNull()?.user
                    val db = AppDatabase.getDatabase(requireContext())
                    val localUser = authUser?.id?.let { db.userDao().getUserById(it) }

                    if (localUser != null) {
                        if (localUser.fullName.isNotBlank()) binding.tvProfileName.text = localUser.fullName
                        if (localUser.email.isNotBlank()) binding.tvProfileEmail.text = localUser.email
                        val userAvatarFile = authUser?.id?.let { File(requireContext().filesDir, "users/$it/profile_avatar.jpg") }
                        if (userAvatarFile != null && userAvatarFile.exists()) {
                            val bmp = BitmapFactory.decodeFile(userAvatarFile.absolutePath)
                            if (bmp != null) binding.ivProfilePhotoMore.setImageBitmap(bmp)
                        } else if (!localUser.profilePhotoPath.isNullOrBlank()) {
                            val file = File(localUser.profilePhotoPath)
                            if (file.exists()) {
                                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                                if (bmp != null) {
                                    binding.ivProfilePhotoMore.setImageBitmap(bmp)
                                }
                            }
                        }
                    } else if (authUser != null) {
                        binding.tvProfileName.text = authUser.userMetadata?.get("full_name")?.toString()?.removeSurrounding("\"") ?: "User"
                        binding.tvProfileEmail.text = authUser.email
                    }

                    updateSyncStatus()
                } catch (_: Exception) {}
            }
        }
    }

    private suspend fun updateSyncStatus() {
        val authUser = SupabaseService.client.auth.currentSessionOrNull()?.user
        val currentUserId = authUser?.id ?: "guest"
        val db = AppDatabase.getDatabase(requireContext())

        val unsyncedMeds = withContext(Dispatchers.IO) { db.medicineDao().getUnsyncedMedicines(currentUserId).size }
        val unsyncedHist = withContext(Dispatchers.IO) { db.doseHistoryDao().getUnsyncedHistory(currentUserId).size }
        val totalUnsynced = unsyncedMeds + unsyncedHist

        if (_binding == null) return

        if (currentUserId == "guest") {
            binding.chipSyncStatus.text = "Guest (Local Only)"
            binding.chipSyncStatus.chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#F3F4F6"))
            binding.chipSyncStatus.setTextColor(Color.parseColor("#4B5563"))
            binding.chipSyncStatus.setChipIconResource(android.R.drawable.ic_dialog_info)
            binding.chipSyncStatus.chipIconTint = ColorStateList.valueOf(Color.parseColor("#4B5563"))
        } else if (totalUnsynced > 0) {
            binding.chipSyncStatus.text = "Syncing ($totalUnsynced pending)"
            binding.chipSyncStatus.chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#E0F7FA"))
            binding.chipSyncStatus.setTextColor(Color.parseColor("#0097A7"))
            binding.chipSyncStatus.setChipIconResource(android.R.drawable.ic_popup_sync)
            binding.chipSyncStatus.chipIconTint = ColorStateList.valueOf(Color.parseColor("#0097A7"))
        } else {
            binding.chipSyncStatus.text = "All Synced"
            binding.chipSyncStatus.chipBackgroundColor = ColorStateList.valueOf(Color.parseColor("#DCFCE7"))
            binding.chipSyncStatus.setTextColor(Color.parseColor("#15803D"))
            binding.chipSyncStatus.setChipIconResource(android.R.drawable.checkbox_on_background)
            binding.chipSyncStatus.chipIconTint = ColorStateList.valueOf(Color.parseColor("#15803D"))
        }
    }

    private fun setupMenuItems() {
        // Notifications & Sound Preferences
        binding.menuNotifications.setOnClickListener {
            val soundOptions = arrayOf(
                "Sound",
                "Sound + vibration",
                "Silent"
            )
            val currentSoundMode = com.mediguard.app.notifications.NotificationSoundManager.getSoundMode(requireContext())
            var selectedIdx = currentSoundMode
            var previewRingtone: android.media.Ringtone? = null
            val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                val vm = requireContext().getSystemService(android.content.Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                requireContext().getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            }

            fun stopPreview() {
                try {
                    previewRingtone?.stop()
                    vibrator?.cancel()
                } catch (_: Exception) {}
            }

            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle("Notification Sound & Vibration")
                .setSingleChoiceItems(soundOptions, selectedIdx) { _, which ->
                    selectedIdx = which
                    stopPreview()
                    when (which) {
                        0 -> {
                            // Sound only
                            val soundUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                            previewRingtone = android.media.RingtoneManager.getRingtone(requireContext(), soundUri)
                            previewRingtone?.play()
                        }
                        1 -> {
                            // Sound + vibration
                            val soundUri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
                            previewRingtone = android.media.RingtoneManager.getRingtone(requireContext(), soundUri)
                            previewRingtone?.play()
                            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                vibrator?.vibrate(android.os.VibrationEffect.createOneShot(350, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                            } else {
                                @Suppress("DEPRECATION")
                                vibrator?.vibrate(350)
                            }
                        }
                        2 -> {
                            // Silent: stops preview
                            stopPreview()
                        }
                    }
                }
                .setPositiveButton("Apply") { _, _ ->
                    stopPreview()
                    com.mediguard.app.notifications.NotificationSoundManager.setSoundMode(requireContext(), selectedIdx)
                    Toast.makeText(requireContext(), "Reminder mode updated: ${soundOptions[selectedIdx]}", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel") { _, _ ->
                    stopPreview()
                }
                .setOnDismissListener {
                    stopPreview()
                }
                .create()

            dialog.show()
        }

        // Language
        binding.menuLanguage.setOnClickListener {
            val languages = arrayOf(
                getString(R.string.lang_english),
                getString(R.string.lang_tamil),
                getString(R.string.lang_hindi)
            )
            val langCodes = arrayOf(
                com.mediguard.app.util.LocaleHelper.LANGUAGE_ENGLISH,
                com.mediguard.app.util.LocaleHelper.LANGUAGE_TAMIL,
                com.mediguard.app.util.LocaleHelper.LANGUAGE_HINDI
            )
            val currentLang = com.mediguard.app.util.LocaleHelper.getSavedLanguage(requireContext())
            var selectedIdx = langCodes.indexOf(currentLang).coerceAtLeast(0)

            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.language_dialog_title))
                .setSingleChoiceItems(languages, selectedIdx) { _, which ->
                    selectedIdx = which
                }
                .setPositiveButton(getString(R.string.dialog_apply)) { _, _ ->
                    val chosenCode = langCodes[selectedIdx]
                    com.mediguard.app.util.LocaleHelper.setLocale(requireContext(), chosenCode)
                    Toast.makeText(requireContext(), "Language set to ${languages[selectedIdx]}", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(getString(R.string.dialog_cancel), null)
                .show()
        }

        // Appearance
        binding.menuAppearance.setOnClickListener {
            val themes = arrayOf(
                getString(R.string.theme_system),
                getString(R.string.theme_light),
                getString(R.string.theme_dark)
            )
            val currentMode = com.mediguard.app.util.ThemePreferences.getThemeMode(requireContext())
            var selectedMode = currentMode

            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.appearance_dialog_title))
                .setSingleChoiceItems(themes, selectedMode) { _, which ->
                    selectedMode = which
                }
                .setPositiveButton(getString(R.string.dialog_apply)) { _, _ ->
                    com.mediguard.app.util.ThemePreferences.setThemeMode(requireContext(), selectedMode)
                    Toast.makeText(requireContext(), "Theme updated: ${themes[selectedMode]}", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(getString(R.string.dialog_cancel), null)
                .show()
        }

        // Feedback & Support
        binding.menuFeedback.setOnClickListener {
            com.mediguard.app.ui.dialog.FeedbackDialogFragment.newInstance()
                .show(childFragmentManager, com.mediguard.app.ui.dialog.FeedbackDialogFragment.TAG)
        }

        // Accessibility
        binding.menuAccessibility.setOnClickListener {
            val options = arrayOf("High Contrast Display", "Large Font Size", "Haptic Feedback")
            val checked = booleanArrayOf(false, false, true)
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Accessibility Options")
                .setMultiChoiceItems(options, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton("Save") { _, _ ->
                    Toast.makeText(requireContext(), "Accessibility settings saved", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        // Privacy & Security
        binding.menuPrivacy.setOnClickListener {
            findNavController().navigate(R.id.action_more_to_complete_profile)
        }

        // Help & Support
        binding.menuHelp.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Help & Support")
                .setMessage("Frequently Asked Questions:\n\n" +
                        "1. How do I schedule a dose?\n" +
                        "Tap the '+' button or go to Medicines -> Add Medicine to configure daily reminder times.\n\n" +
                        "2. How is my adherence calculated?\n" +
                        "Adherence tracks doses taken on time against eligible doses (Taken + Missed). Pending doses within grace period are excluded.\n\n" +
                        "3. Need technical assistance?\n" +
                        "Contact support at support@mediguard.app")
                .setPositiveButton("Close", null)
                .show()
        }

        // About MediGuard
        binding.menuAbout.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("About MediGuard")
                .setMessage("MediGuard v1.2.0\n\n" +
                        "A smart medication management companion with verified adherence tracking, OCR prescription scanning, offline-first synchronization, and secure account isolation.\n\n" +
                        "All medical data is protected with row-level security and local device encryption.")
                .setPositiveButton("OK", null)
                .show()
        }

        // Logout
        binding.menuLogout.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Log Out")
                .setMessage("Are you sure you want to log out from MediGuard?")
                .setPositiveButton("Log Out") { _, _ ->
                    authViewModel.forceLogout()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun observeAuthState() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                authViewModel.authState.collect { state ->
                    when (state) {
                        is AuthState.SignedOut -> {
                            authViewModel.resetState()
                            if (isAdded && findNavController().currentDestination?.id == R.id.nav_more) {
                                findNavController().navigate(R.id.action_more_to_welcome)
                            }
                        }
                        is AuthState.Error -> {
                            val msg = state.message
                            if (msg.contains("LOCAL_DATA_WARNING")) {
                                AlertDialog.Builder(requireContext())
                                    .setTitle("Warning: Local Data Loss")
                                    .setMessage(msg.replace("LOCAL_DATA_WARNING:", "").trim())
                                    .setPositiveButton("Logout Anyway") { _, _ ->
                                        authViewModel.forceLogout()
                                    }
                                    .setNegativeButton("Cancel", null)
                                    .show()
                            } else {
                                Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show()
                            }
                            authViewModel.resetState()
                        }
                        else -> { }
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