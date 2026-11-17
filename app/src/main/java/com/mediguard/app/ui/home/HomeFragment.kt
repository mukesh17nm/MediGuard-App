package com.mediguard.app.ui.home

import android.Manifest
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.R
import com.mediguard.app.ViewModelFactory
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.databinding.FragmentHomeBinding
import com.mediguard.app.ui.nearby.NearbyHealthcareFragment
import com.mediguard.app.util.LocationHelper
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class HomeFragment : Fragment() {
    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private var locationProgressDialog: AlertDialog? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val granted = fineGranted || coarseGranted

        if (granted) {
            fetchLocationAndNavigateToNearby()
        } else {
            handleLocationPermissionDenied()
        }
    }

    private val viewModel: HomeViewModel by viewModels {
        ViewModelFactory(requireActivity().application as com.mediguard.app.MediGuardApplication)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupClickListeners()
        loadUserProfileAvatar()
        observeViewModel()
    }

    private fun setupClickListeners() {
        // Profile Avatar Click -> Open Complete Profile
        binding.ivProfile.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_complete_profile)
        }
        binding.cardProfileAvatar.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_complete_profile)
        }

        // Notification Bell Click -> Open Notifications Screen directly
        binding.btnNotificationBell.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_notifications)
        }
        binding.ivNotification.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_notifications)
        }

        // Take Now Button
        binding.btnTakeNow.setOnClickListener {
            viewModel.takeCurrentDose()
            Toast.makeText(requireContext(), "Dose marked as taken!", Toast.LENGTH_SHORT).show()
        }

        // Swipe to Refresh
        binding.swipeRefreshLayout.setOnRefreshListener {
            viewModel.refresh()
            binding.swipeRefreshLayout.isRefreshing = false
        }

        // Today's Medication "See all" -> Navigates to History
        binding.layoutSeeAllMedication.setOnClickListener {
            findNavController().navigate(R.id.nav_history)
        }

        // Next Dose "See all" -> Navigates to History
        binding.tvSeeAllNextDose.setOnClickListener {
            findNavController().navigate(R.id.nav_history)
        }

        // My Medicines "See all" -> Navigates to Medicines Screen
        binding.tvSeeAllMedicines.setOnClickListener {
            findNavController().navigate(R.id.nav_medicines)
        }

        // Quick Actions
        binding.cardActionScan.setOnClickListener {
            findNavController().navigate(R.id.nav_scanner)
        }

        binding.cardActionAdd.setOnClickListener {
            findNavController().navigate(R.id.nav_add_medicine)
        }

        binding.cardActionAskAi.setOnClickListener {
            findNavController().navigate(R.id.nav_talk)
        }

        binding.cardActionNearby.setOnClickListener {
            handleNearbyActionClicked()
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // User Name Greeting
                launch {
                    viewModel.userName.collect { name ->
                        binding.tvGreeting.text = "Hi, $name \uD83D\uDC4B"
                    }
                }

                // Unread Notification Badge (+1, red count badge)
                launch {
                    viewModel.unreadNotifCount.collect { count ->
                        if (count > 0) {
                            binding.tvHomeBellBadge.visibility = View.VISIBLE
                            binding.tvHomeBellBadge.text = if (count > 99) "99+" else if (count == 1L) "+1" else count.toString()
                        } else {
                            binding.tvHomeBellBadge.visibility = View.GONE
                        }
                    }
                }

                // Action Error Notification
                launch {
                    viewModel.actionError.collect { errorMsg ->
                        Toast.makeText(requireContext(), errorMsg, Toast.LENGTH_LONG).show()
                    }
                }

                // Dynamic Adherence Stats
                launch {
                    viewModel.adherenceStats.collect { stats ->
                        binding.tvTakenCount.text = stats.takenCount.toString()
                        binding.tvPendingCount.text = stats.pendingCount.toString()
                        binding.tvMissedCount.text = stats.missedCount.toString()
                        binding.progressCircular.progress = stats.adherenceScore
                        binding.tvAdherencePercent.text = "${stats.adherenceScore}%"

                        binding.tvProgressStats.text = when {
                            stats.totalScheduled == 0 -> "No doses scheduled today"
                            stats.missedCount == 0 -> "Keep it up! ${stats.adherenceScore}% adherence"
                            else -> "${stats.missedCount} missed dose • ${stats.adherenceScore}% adherence"
                        }
                    }
                }

                // Today's Next Dose Section
                launch {
                    viewModel.todayDoses.collect { doses ->
                        if (doses.isNotEmpty()) {
                            val nextDose = doses.firstOrNull { it.history.status != "Taken" }
                            if (nextDose != null) {
                                binding.tvMedName.text = nextDose.medicine.name
                                val timeText = if (nextDose.medicine.dose.isNotBlank()) {
                                    "${nextDose.medicine.dose} • ${nextDose.medicine.frequency}"
                                } else {
                                    nextDose.medicine.frequency
                                }
                                binding.tvMedTime.text = timeText
                                binding.btnTakeNow.isEnabled = true
                                binding.btnTakeNow.alpha = 1.0f

                                // Display tablet photo if present
                                val instructions = nextDose.medicine.instructions.orEmpty()
                                var photoLoaded = false
                                if (instructions.startsWith("IMG:")) {
                                    val photoPath = instructions.substringAfter("IMG:").substringBefore("|")
                                    val photoFile = File(photoPath)
                                    if (photoFile.exists()) {
                                        val bmp = BitmapFactory.decodeFile(photoFile.absolutePath)
                                        if (bmp != null) {
                                            binding.ivPillIcon.setImageBitmap(bmp)
                                            binding.ivPillIcon.imageTintList = null
                                            binding.ivPillIcon.scaleType = ImageView.ScaleType.CENTER_CROP
                                            binding.ivPillIcon.layoutParams = FrameLayout.LayoutParams(
                                                FrameLayout.LayoutParams.MATCH_PARENT,
                                                FrameLayout.LayoutParams.MATCH_PARENT
                                            )
                                            photoLoaded = true
                                        }
                                    }
                                }
                                if (!photoLoaded) {
                                    val density = resources.displayMetrics.density
                                    val size34dp = (34 * density).toInt()
                                    binding.ivPillIcon.layoutParams = FrameLayout.LayoutParams(size34dp, size34dp).apply {
                                        gravity = Gravity.CENTER
                                    }
                                    binding.ivPillIcon.scaleType = ImageView.ScaleType.FIT_CENTER
                                    binding.ivPillIcon.imageTintList = null
                                    binding.ivPillIcon.clearColorFilter()

                                    val dosageForm = com.mediguard.app.domain.medicine.DosageForm.resolve(
                                        nextDose.medicine.unit,
                                        nextDose.medicine.instructions,
                                        nextDose.medicine.name
                                    )
                                    dosageForm.applyToImageView(
                                        imageView = binding.ivPillIcon,
                                        cardView = binding.cardPillIcon,
                                        preferCataloguePng = true
                                    )
                                }
                            } else {
                                binding.tvMedName.text = "All caught up!"
                                binding.tvMedTime.text = "All scheduled doses taken for today"
                                binding.btnTakeNow.isEnabled = false
                                binding.btnTakeNow.alpha = 0.5f
                                resetDefaultHomePillIcon()
                            }
                        } else {
                            binding.tvMedName.text = "No doses today"
                            binding.tvMedTime.text = "Tap Add to set up reminders"
                            binding.btnTakeNow.isEnabled = false
                            binding.btnTakeNow.alpha = 0.5f
                            resetDefaultHomePillIcon()
                        }
                    }
                }

                // First Active Medicine Preview Card
                launch {
                    viewModel.firstActiveMedicine.collect { med ->
                        if (med != null) {
                            binding.tvHomeMedName.text = med.name
                            binding.tvHomeMedDosage.text = "${med.dose} · ${med.frequency}"
                            binding.chipHomeMedStatus.text = com.mediguard.app.domain.medicine.MedicineStatusHelper.getEffectiveStatus(med).displayName
                            binding.cardHomeMedicine.setOnClickListener {
                                findNavController().navigate(R.id.nav_medicines)
                            }
                        } else {
                            binding.tvHomeMedName.text = "No medicines added"
                            binding.tvHomeMedDosage.text = "Tap to add your first medicine"
                            binding.chipHomeMedStatus.text = "Add"
                            binding.cardHomeMedicine.setOnClickListener {
                                findNavController().navigate(R.id.nav_add_medicine)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun showNotificationBellDialog() {
        val stats = viewModel.adherenceStats.value
        val summaryMsg = if (stats.totalScheduled > 0) {
            "Today's Overview:\n• Taken: ${stats.takenCount}\n• Pending: ${stats.pendingCount}\n• Missed: ${stats.missedCount}\n• Adherence: ${stats.adherenceScore}%\n\nNotifications are active for all scheduled reminders."
        } else {
            "No active medicine reminders scheduled for today.\n\nAdd medicines with reminder times to receive automated alerts."
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Medication Reminders & Alerts")
            .setMessage(summaryMsg)
            .setPositiveButton("Manage Medicines") { _, _ ->
                findNavController().navigate(R.id.nav_medicines)
            }
            .setNeutralButton("View Notifications") { _, _ ->
                findNavController().navigate(R.id.action_home_to_notifications)
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun handleNearbyActionClicked() {
        if (LocationHelper.hasLocationPermission(requireContext())) {
            fetchLocationAndNavigateToNearby()
        } else {
            showLocationRationaleDialog()
        }
    }

    private fun showLocationRationaleDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Find Healthcare Near You")
            .setMessage("MediGuard uses your location to show hospitals, clinics, and pharmacies closest to you on Google Maps.\n\nYour location is only used to center your search and is never stored or uploaded.")
            .setPositiveButton("Allow Location") { _, _ ->
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            }
            .setNegativeButton("Continue Without Location") { _, _ ->
                navigateToNearbyHealthcare(null, null)
            }
            .show()
    }

    private fun handleLocationPermissionDenied() {
        val showRationale = shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) ||
                shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)

        if (showRationale) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Location Access Denied")
                .setMessage("Without location access, Google Maps will search around its default area. You can still browse nearby healthcare categories.")
                .setPositiveButton("Continue") { _, _ ->
                    navigateToNearbyHealthcare(null, null)
                }
                .setNegativeButton("Retry") { _, _ ->
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
                .show()
        } else {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Location Permission Disabled")
                .setMessage("Location access has been disabled in settings. You can enable it in App Settings or continue searching with Google Maps' default area.")
                .setPositiveButton("Continue") { _, _ ->
                    navigateToNearbyHealthcare(null, null)
                }
                .setNeutralButton("Settings") { _, _ ->
                    try {
                        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", requireContext().packageName, null)
                        }
                        startActivity(intent)
                    } catch (_: Exception) {
                        navigateToNearbyHealthcare(null, null)
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun fetchLocationAndNavigateToNearby() {
        if (!isAdded) return

        if (!LocationHelper.isLocationEnabled(requireContext())) {
            Toast.makeText(
                requireContext(),
                "Device location is turned off. Google Maps will search around you.",
                Toast.LENGTH_SHORT
            ).show()
            navigateToNearbyHealthcare(null, null)
            return
        }

        val progressView = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_loading_location, null)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(progressView)
            .setCancelable(true)
            .setOnCancelListener {
                navigateToNearbyHealthcare(null, null)
            }
            .create()
        dialog.show()
        locationProgressDialog = dialog

        viewLifecycleOwner.lifecycleScope.launch {
            val userLoc = try {
                LocationHelper.getCurrentLocation(requireContext(), timeoutMs = 5000L)
            } catch (_: Exception) {
                null
            }

            if (isAdded) {
                dialog.dismiss()
                locationProgressDialog = null
                navigateToNearbyHealthcare(
                    latitude = userLoc?.latitude,
                    longitude = userLoc?.longitude
                )
            }
        }
    }

    private fun navigateToNearbyHealthcare(latitude: Double?, longitude: Double?) {
        if (!isAdded) return
        val bundle = Bundle().apply {
            if (latitude != null && longitude != null) {
                putDouble(NearbyHealthcareFragment.ARG_LATITUDE, latitude)
                putDouble(NearbyHealthcareFragment.ARG_LONGITUDE, longitude)
            }
        }
        findNavController().navigate(R.id.action_home_to_nearby_healthcare, bundle)
    }

    private fun resetDefaultHomePillIcon() {
        binding.ivPillIcon.setImageResource(android.R.drawable.ic_menu_agenda)
        binding.ivPillIcon.imageTintList = ColorStateList.valueOf(Color.parseColor("#4F46E5"))
        binding.ivPillIcon.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val density = resources.displayMetrics.density
        val size24dp = (24 * density).toInt()
        val lp = FrameLayout.LayoutParams(size24dp, size24dp).apply {
            gravity = Gravity.CENTER
        }
        binding.ivPillIcon.layoutParams = lp
    }

    private fun loadUserProfileAvatar() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
                if (currentUserId != null) {
                    val db = AppDatabase.getDatabase(requireContext())
                    val localUser = withContext(Dispatchers.IO) {
                        db.userDao().getUserById(currentUserId)
                    }
                    val userAvatarFile = File(requireContext().filesDir, "users/$currentUserId/profile_avatar.jpg")
                    var loadedBmp: android.graphics.Bitmap? = null
                    val photoPath = localUser?.profilePhotoPath

                    if (userAvatarFile.exists()) {
                        loadedBmp = BitmapFactory.decodeFile(userAvatarFile.absolutePath)
                    } else if (!photoPath.isNullOrBlank() && File(photoPath).exists()) {
                        loadedBmp = BitmapFactory.decodeFile(photoPath)
                    } else {
                        withContext(Dispatchers.IO) {
                            try {
                                val storagePath = "$currentUserId/avatar.jpg"
                                val bytes = SupabaseService.client.storage["prescriptions"].downloadAuthenticated(storagePath)
                                userAvatarFile.parentFile?.mkdirs()
                                userAvatarFile.writeBytes(bytes)
                                loadedBmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                if (localUser != null) {
                                    db.userDao().insertUser(localUser.copy(profilePhotoPath = userAvatarFile.absolutePath))
                                }
                            } catch (_: Exception) {
                                // If not in Supabase storage, check if this is a first-time Google sign-in
                                val authUser = SupabaseService.client.auth.currentSessionOrNull()?.user
                                if (authUser != null) {
                                    com.mediguard.app.util.GoogleAvatarHelper.syncGoogleAvatarOnFirstLogin(requireContext(), authUser)
                                    if (userAvatarFile.exists()) {
                                        loadedBmp = BitmapFactory.decodeFile(userAvatarFile.absolutePath)
                                    }
                                }
                            }
                        }
                    }

                    if (loadedBmp != null && _binding != null) {
                        binding.ivProfile.setImageBitmap(loadedBmp)
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
        viewModel.refreshUnreadNotifications()
        lifecycleScope.launch {
            com.mediguard.app.notifications.BroadcastNotificationManager.checkAndDeliverBroadcasts(requireContext().applicationContext)
        }
    }

    override fun onDestroyView() {
        locationProgressDialog?.dismiss()
        locationProgressDialog = null
        super.onDestroyView()
        _binding = null
    }
}