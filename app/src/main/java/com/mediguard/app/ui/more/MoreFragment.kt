package com.mediguard.app.ui.more

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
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
import com.mediguard.app.notifications.NotificationHelper
import com.mediguard.app.notifications.NotificationSoundManager
import com.mediguard.app.ui.auth.AuthState
import com.mediguard.app.ui.auth.AuthViewModel
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

class MoreFragment : Fragment() {

    private var _binding: FragmentMoreBinding? = null
    private val binding get() = _binding!!

    private var activeSettingsDialog: AlertDialog? = null
    private var previewMediaPlayer: MediaPlayer? = null
    private var previewRingtone: Ringtone? = null

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            }
            if (uri != null) {
                try {
                    requireContext().contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {}

                NotificationSoundManager.setCustomSoundUri(requireContext(), uri)
                val toneName = NotificationSoundManager.getSoundDisplayName(requireContext())
                Toast.makeText(requireContext(), "Reminder sound set to: $toneName", Toast.LENGTH_SHORT).show()
            }
            showNotificationSettingsDialog()
        } else {
            showNotificationSettingsDialog()
        }
    }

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

        // Initialize user display synchronously from session to prevent any UI flicker
        val cachedAuthUser = SupabaseService.client.auth.currentSessionOrNull()?.user
        if (cachedAuthUser != null) {
            binding.tvProfileEmail.text = cachedAuthUser.email ?: ""
            val nameMeta = cachedAuthUser.userMetadata?.get("full_name")?.toString()?.removeSurrounding("\"")
            if (!nameMeta.isNullOrBlank()) {
                binding.tvProfileName.text = nameMeta
            }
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
            showNotificationSettingsDialog()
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
            showAccessibilityOptionsDialog()
        }

        // Share MediGuard App
        binding.menuShareApp.setOnClickListener {
            shareAppApk()
        }

        // Privacy & Security
        binding.menuPrivacy.setOnClickListener {
            findNavController().navigate(R.id.action_more_to_complete_profile)
        }

        // Data & Sync
        binding.menuDataSync.setOnClickListener {
            Toast.makeText(requireContext(), "Syncing data with cloud...", Toast.LENGTH_SHORT).show()
            SyncManager.triggerImmediateSync(requireContext())
            viewLifecycleOwner.lifecycleScope.launch {
                delay(1200)
                updateSyncStatus()
                Toast.makeText(requireContext(), "Data sync completed", Toast.LENGTH_SHORT).show()
            }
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

    private fun showNotificationSettingsDialog() {
        stopAudioPreview()
        activeSettingsDialog?.dismiss()

        val context = requireContext()
        val dialogView = layoutInflater.inflate(R.layout.dialog_notification_settings, null)

        val rgSoundMode = dialogView.findViewById<android.widget.RadioGroup>(R.id.rgSoundMode)
        val rbSoundOnly = dialogView.findViewById<android.widget.RadioButton>(R.id.rbSoundOnly)
        val rbSoundVibrate = dialogView.findViewById<android.widget.RadioButton>(R.id.rbSoundVibrate)
        val rbSilent = dialogView.findViewById<android.widget.RadioButton>(R.id.rbSilent)

        val tvToneName = dialogView.findViewById<android.widget.TextView>(R.id.tvToneName)
        val tvToneType = dialogView.findViewById<android.widget.TextView>(R.id.tvToneType)
        val btnPreviewTone = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnPreviewTone)
        val btnChooseLocalSound = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnChooseLocalSound)
        val btnResetDefaultSound = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnResetDefaultSound)

        val btnTestAlert = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnTestAlert)
        val btnCancelDialog = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnCancelDialog)
        val btnApplyDialog = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnApplyDialog)

        val cardExactAlarmStatus = dialogView.findViewById<com.google.android.material.card.MaterialCardView>(R.id.cardExactAlarmStatus)
        val ivExactAlarmIcon = dialogView.findViewById<android.widget.ImageView>(R.id.ivExactAlarmIcon)
        val tvExactAlarmTitle = dialogView.findViewById<android.widget.TextView>(R.id.tvExactAlarmTitle)
        val tvExactAlarmSubtitle = dialogView.findViewById<android.widget.TextView>(R.id.tvExactAlarmSubtitle)
        val tvExactAlarmAction = dialogView.findViewById<android.widget.TextView>(R.id.tvExactAlarmAction)

        val reminderMgr = com.mediguard.app.notifications.ReminderManager(context)
        val hasExactPermission = reminderMgr.canScheduleExactAlarms()

        if (hasExactPermission) {
            tvExactAlarmTitle.text = "Exact On-Time Alarms: Active"
            tvExactAlarmSubtitle.text = "Reminders use precise alarm clock delivery with custom sound"
            tvExactAlarmAction.visibility = View.GONE
            cardExactAlarmStatus.setCardBackgroundColor(Color.parseColor("#F0FDF4"))
            cardExactAlarmStatus.strokeColor = Color.parseColor("#BBF7D0")
            ivExactAlarmIcon.setImageResource(R.drawable.ic_check_circle_teal)
            ivExactAlarmIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#16A34A"))
        } else {
            tvExactAlarmTitle.text = "Exact Alarms: Permission Recommended"
            tvExactAlarmSubtitle.text = "Tap to grant 'Alarms & Reminders' permission in system settings"
            tvExactAlarmAction.visibility = View.VISIBLE
            cardExactAlarmStatus.setCardBackgroundColor(Color.parseColor("#FEF3C7"))
            cardExactAlarmStatus.strokeColor = Color.parseColor("#FDE68A")
            ivExactAlarmIcon.setImageResource(android.R.drawable.ic_dialog_alert)
            ivExactAlarmIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#D97706"))
            cardExactAlarmStatus.setOnClickListener {
                reminderMgr.openExactAlarmSettings()
            }
        }

        var currentMode = NotificationSoundManager.getSoundMode(context)
        when (currentMode) {
            NotificationSoundManager.SOUND_ONLY -> rbSoundOnly.isChecked = true
            NotificationSoundManager.SOUND_AND_VIBRATION -> rbSoundVibrate.isChecked = true
            NotificationSoundManager.SILENT -> rbSilent.isChecked = true
            else -> rbSoundVibrate.isChecked = true
        }

        fun updateToneDisplay() {
            val isCustom = NotificationSoundManager.isCustomSoundActive(context)
            tvToneName.text = NotificationSoundManager.getSoundDisplayName(context)
            if (isCustom) {
                tvToneType.text = "Custom local audio tone"
                btnResetDefaultSound.isEnabled = true
                btnResetDefaultSound.alpha = 1.0f
            } else {
                tvToneType.text = "Signature offline chime • 2.2s"
                btnResetDefaultSound.isEnabled = false
                btnResetDefaultSound.alpha = 0.5f
            }
        }

        updateToneDisplay()

        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? android.os.VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
        }

        fun playPreview(withVibration: Boolean) {
            stopAudioPreview()
            val uri = NotificationSoundManager.getActiveSoundUri(context)
            try {
                previewMediaPlayer = MediaPlayer().apply {
                    setDataSource(context, uri)
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    prepare()
                    start()
                    setOnCompletionListener { mp ->
                        try { mp.release() } catch (_: Exception) {}
                        if (previewMediaPlayer == mp) previewMediaPlayer = null
                    }
                }
            } catch (_: Exception) {
                try {
                    previewRingtone = RingtoneManager.getRingtone(context, uri)
                    previewRingtone?.play()
                } catch (_: Exception) {}
            }

            if (withVibration) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator?.vibrate(android.os.VibrationEffect.createOneShot(350, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(350)
                }
            }
        }

        rgSoundMode.setOnCheckedChangeListener { _, checkedId ->
            when (checkedId) {
                R.id.rbSoundOnly -> {
                    currentMode = NotificationSoundManager.SOUND_ONLY
                    playPreview(withVibration = false)
                }
                R.id.rbSoundVibrate -> {
                    currentMode = NotificationSoundManager.SOUND_AND_VIBRATION
                    playPreview(withVibration = true)
                }
                R.id.rbSilent -> {
                    currentMode = NotificationSoundManager.SILENT
                    stopAudioPreview()
                }
            }
        }

        btnPreviewTone.setOnClickListener {
            playPreview(withVibration = (currentMode == NotificationSoundManager.SOUND_AND_VIBRATION))
        }

        btnChooseLocalSound.setOnClickListener {
            stopAudioPreview()
            activeSettingsDialog?.dismiss()
            activeSettingsDialog = null

            val currentSoundUri = NotificationSoundManager.getCustomSoundUri(context)
                ?: NotificationSoundManager.getDefaultSoundUri(context)
            val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_ALARM)
                putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Reminder Sound")
                putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, currentSoundUri)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            }
            ringtonePickerLauncher.launch(intent)
        }

        btnResetDefaultSound.setOnClickListener {
            NotificationSoundManager.resetToDefaultSound(context)
            updateToneDisplay()
            Toast.makeText(context, "Reset to MediGuard Signature sound", Toast.LENGTH_SHORT).show()
            playPreview(withVibration = (currentMode == NotificationSoundManager.SOUND_AND_VIBRATION))
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(dialogView)
            .create()

        btnTestAlert.setOnClickListener {
            stopAudioPreview()
            NotificationSoundManager.setSoundMode(context, currentMode)
            NotificationHelper(context).showTestReminder()
            Toast.makeText(context, "Test reminder alert sent to notification bar!", Toast.LENGTH_SHORT).show()
        }

        btnCancelDialog.setOnClickListener {
            stopAudioPreview()
            dialog.dismiss()
        }

        btnApplyDialog.setOnClickListener {
            stopAudioPreview()
            NotificationSoundManager.setSoundMode(context, currentMode)
            NotificationHelper(context).showTestReminder()
            Toast.makeText(context, "Reminder settings saved & alert tested!", Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }

        dialog.setOnDismissListener {
            stopAudioPreview()
            activeSettingsDialog = null
        }

        activeSettingsDialog = dialog
        dialog.show()
    }

    private fun showAccessibilityOptionsDialog() {
        val prefs = requireContext().getSharedPreferences("accessibility_prefs", Context.MODE_PRIVATE)
        val isHighContrast = prefs.getBoolean(
            "high_contrast",
            com.mediguard.app.util.ThemePreferences.getThemeMode(requireContext()) == com.mediguard.app.util.ThemePreferences.MODE_DARK
        )
        val isLargeFont = prefs.getBoolean("large_font", false)
        val isHaptic = prefs.getBoolean("haptic_feedback", true)

        val options = arrayOf(
            "High Contrast Display (Dark / High Visibility)",
            "Large Font / Enhanced Readability",
            "Haptic Vibration Feedback",
            "Open System Accessibility (TalkBack & Screen Reader)"
        )
        val checked = booleanArrayOf(isHighContrast, isLargeFont, isHaptic, false)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Accessibility Options")
            .setMultiChoiceItems(options, checked) { _, which, isChecked ->
                checked[which] = isChecked
                if (which == 3 && isChecked) {
                    try {
                        startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (e: Exception) {
                        Toast.makeText(requireContext(), "Unable to open system accessibility", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setPositiveButton("Save Settings") { _, _ ->
                val newHighContrast = checked[0]
                val newLargeFont = checked[1]
                val newHaptic = checked[2]

                prefs.edit()
                    .putBoolean("high_contrast", newHighContrast)
                    .putBoolean("large_font", newLargeFont)
                    .putBoolean("haptic_feedback", newHaptic)
                    .apply()

                if (newHighContrast) {
                    com.mediguard.app.util.ThemePreferences.setThemeMode(requireContext(), com.mediguard.app.util.ThemePreferences.MODE_DARK)
                } else if (isHighContrast) {
                    com.mediguard.app.util.ThemePreferences.setThemeMode(requireContext(), com.mediguard.app.util.ThemePreferences.MODE_LIGHT)
                }

                if (newHaptic) {
                    _binding?.root?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                }

                Toast.makeText(requireContext(), "Accessibility preferences applied", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("System Settings") { _, _ ->
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (e: Exception) {
                    Toast.makeText(requireContext(), "Unable to open system accessibility", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun shareAppApk() {
        try {
            val appInfo = requireContext().applicationInfo
            val sourceApk = File(appInfo.sourceDir)
            val splits = appInfo.splitSourceDirs

            if (!sourceApk.exists()) {
                Toast.makeText(requireContext(), "APK file not found on device", Toast.LENGTH_SHORT).show()
                return
            }

            val apkSizeMb = sourceApk.length() / (1024.0 * 1024.0)
            val formattedSize = String.format(Locale.US, "%.1f MB", apkSizeMb)

            if (!splits.isNullOrEmpty()) {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Developer Split APK ($formattedSize)")
                    .setMessage(
                        "This installation was deployed via Android Studio split debugging ($formattedSize base + splits).\n\n" +
                        "If you send this split file, other phones may fail with 'App not installed' because it lacks the architecture splits.\n\n" +
                        "To share an APK that installs on all phones:\n" +
                        "• Share the full standalone app-debug.apk (54-56 MB) from your build folder: app/build/outputs/apk/debug/app-debug.apk\n" +
                        "• Or install that app-debug.apk directly onto this phone first."
                    )
                    .setPositiveButton("Share Anyway") { _, _ ->
                        dispatchShareApk(sourceApk, formattedSize)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                return
            }

            dispatchShareApk(sourceApk, formattedSize)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Unable to share APK: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dispatchShareApk(sourceApk: File, formattedSize: String) {
        val cacheApk = File(requireContext().cacheDir, "MediGuard_v1.0.apk")
        sourceApk.copyTo(cacheApk, overwrite = true)
        val apkUri = androidx.core.content.FileProvider.getUriForFile(
            requireContext(),
            "${requireContext().packageName}.fileprovider",
            cacheApk
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, apkUri)
            putExtra(Intent.EXTRA_SUBJECT, "MediGuard App ($formattedSize)")
            putExtra(
                Intent.EXTRA_TEXT,
                "Download & install MediGuard ($formattedSize) - Smart Medicine & Prescription Health Assistant!\n\n(Tip: If updating from an earlier test build, uninstall the old version first if prompted)."
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, "Share MediGuard APK ($formattedSize)"))
    }

    private fun stopAudioPreview() {
        try {
            previewMediaPlayer?.stop()
            previewMediaPlayer?.release()
        } catch (_: Exception) {}
        previewMediaPlayer = null

        try {
            previewRingtone?.stop()
        } catch (_: Exception) {}
        previewRingtone = null
    }

    override fun onDestroyView() {
        stopAudioPreview()
        activeSettingsDialog?.dismiss()
        activeSettingsDialog = null
        super.onDestroyView()
        _binding = null
    }
}