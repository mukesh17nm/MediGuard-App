package com.mediguard.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.mediguard.app.R
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.ProfileDto
import com.mediguard.app.data.remote.dto.toEntity
import com.mediguard.app.databinding.ActivityMainBinding
import com.mediguard.app.domain.model.RoleNavigationDestination
import com.mediguard.app.domain.model.RoleNavigationResolver
import io.github.jan.supabase.gotrue.SessionStatus
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.gotrue.handleDeeplinks
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var isVerifyingAuth = false
    private var lastVerifiedUserId: String? = null
    private var currentVerifiedRole: String? = null
    private var errorDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTheme(R.style.Theme_MediGuard) // Switch from splash theme
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, windowInsets ->
            val statusBars = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars())
            val displayCutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val topInset = maxOf(statusBars.top, displayCutout.top)
            val leftInset = maxOf(statusBars.left, displayCutout.left)
            val rightInset = maxOf(statusBars.right, displayCutout.right)
            view.setPadding(leftInset, topInset, rightInset, 0)
            windowInsets
        }

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        val navController = navHostFragment.navController
        binding.bottomNavView.setupWithNavController(navController)
        binding.bottomNavView.setOnItemReselectedListener {
            // Safe no-op on reselection to prevent crashes and duplicate transactions on rapid clicks
        }

        val savedUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
        if (savedUserId != null) {
            currentVerifiedRole = getSharedPreferences("auth_prefs", MODE_PRIVATE)
                .getString("verified_role_$savedUserId", null)
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
        com.mediguard.app.notifications.NotificationSoundManager.setupNotificationChannels(this)

        intent?.let { intentVal ->
            SupabaseService.client.handleDeeplinks(intentVal)
            handleIncomingNotificationIntent(intentVal)
            intentVal.data?.let { uri ->
                if (currentVerifiedRole != "ADMIN") {
                    when (uri.host) {
                        "home" -> navController.navigate(R.id.nav_home)
                        "medicines" -> navController.navigate(R.id.nav_medicines)
                        "talk" -> navController.navigate(R.id.nav_talk)
                        "complete_profile" -> navController.navigate(R.id.nav_complete_profile)
                        else -> {}
                    }
                }
            }
        }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            val isAdminDestination = when (destination.id) {
                R.id.nav_admin_dashboard,
                R.id.nav_admin_users,
                R.id.nav_admin_user_details,
                R.id.nav_admin_feedback,
                R.id.nav_admin_reports,
                R.id.nav_admin_send_notification,
                R.id.nav_admin_prescriptions,
                R.id.nav_admin_chats -> true
                else -> false
            }

            val isAuthOrSystemDestination = when (destination.id) {
                R.id.nav_welcome,
                R.id.nav_login,
                R.id.nav_register,
                R.id.nav_otp,
                R.id.nav_notifications,
                R.id.nav_account_suspended -> true
                else -> false
            }

            if (currentVerifiedRole == "ADMIN" || isAdminDestination || isAuthOrSystemDestination) {
                binding.bottomNavView.visibility = View.GONE
            } else {
                binding.bottomNavView.visibility = View.VISIBLE
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                SupabaseService.client.auth.sessionStatus.collect { status ->
                    when (status) {
                        is SessionStatus.Authenticated -> {
                            val userId = status.session.user?.id ?: ""
                            if (userId.isNotBlank()) {
                                val currentDestinationId = navController.currentDestination?.id
                                if (currentDestinationId == R.id.nav_welcome ||
                                    currentDestinationId == R.id.nav_login ||
                                    currentDestinationId == R.id.nav_register ||
                                    currentDestinationId == R.id.nav_otp) {
                                    verifyAndNavigateSession(userId)
                                }
                            }
                        }
                        is SessionStatus.NotAuthenticated -> {
                            // User logged out or session invalidated
                            lastVerifiedUserId = null
                            currentVerifiedRole = null
                            getSharedPreferences("auth_prefs", MODE_PRIVATE).edit().clear().apply()
                            isVerifyingAuth = false
                            binding.authLoadingOverlay.visibility = View.GONE
                            dismissVerificationDialog()

                            val currentDestinationId = navController.currentDestination?.id
                            if (currentDestinationId != R.id.nav_welcome &&
                                currentDestinationId != R.id.nav_login &&
                                currentDestinationId != R.id.nav_register &&
                                currentDestinationId != R.id.nav_otp) {
                                val navOptions = NavOptions.Builder()
                                    .setPopUpTo(R.id.nav_graph, true)
                                    .build()
                                navController.navigate(R.id.nav_welcome, null, navOptions)
                            }
                        }
                        else -> {
                            // Loading / other status
                        }
                    }
                }
            }
        }
    }

    fun triggerRoleNavigation() {
        val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
        if (!currentUserId.isNullOrBlank()) {
            verifyAndNavigateSession(currentUserId)
        }
    }

    private fun verifyAndNavigateSession(userId: String) {
        if (isFinishing || isDestroyed) return
        if (isVerifyingAuth) return

        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as? NavHostFragment ?: return
        val navController = navHostFragment.navController

        lifecycleScope.launch {
            try {
                isVerifyingAuth = true
                binding.authLoadingOverlay.visibility = View.VISIBLE

                // Query live Supabase public.profiles for the authenticated user ID
                val profile = SupabaseService.client.postgrest["profiles"]
                    .select { filter { eq("id", userId) } }
                    .decodeSingleOrNull<ProfileDto>()

                binding.authLoadingOverlay.visibility = View.GONE
                isVerifyingAuth = false

                val currentSessionUser = SupabaseService.client.auth.currentSessionOrNull()?.user
                if (currentSessionUser != null) {
                    com.mediguard.app.util.GoogleAvatarHelper.syncGoogleAvatarOnFirstLogin(this@MainActivity, currentSessionUser)
                    // Claim any unauthenticated guest medicines, schedules, and history into the user account
                    com.mediguard.app.data.local.GuestDataClaimManager(this@MainActivity).claimGuestData("guest", userId)
                    com.mediguard.app.data.local.GuestDataClaimManager(this@MainActivity).claimGuestData("local_user", userId)
                    com.mediguard.app.notifications.ReminderManager(this@MainActivity).rescheduleUserActiveReminders(userId)
                    com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(this@MainActivity)
                }

                val destination = RoleNavigationResolver.resolve(profile)

                val currentDestinationId = navController.currentDestination?.id
                val isAlreadyOnAdminScreen = when (currentDestinationId) {
                    R.id.nav_admin_dashboard,
                    R.id.nav_admin_users,
                    R.id.nav_admin_user_details,
                    R.id.nav_admin_feedback,
                    R.id.nav_admin_reports,
                    R.id.nav_admin_send_notification,
                    R.id.nav_admin_prescriptions,
                    R.id.nav_admin_chats -> true
                    else -> false
                }

                if (destination == RoleNavigationDestination.ADMIN_DASHBOARD && isAlreadyOnAdminScreen) {
                    // Keep administrator role and active admin screen stable across session refresh
                    lastVerifiedUserId = userId
                    currentVerifiedRole = "ADMIN"
                    return@launch
                }

                applyResolvedDestination(userId, profile, destination, navController)
            } catch (e: Exception) {
                binding.authLoadingOverlay.visibility = View.GONE
                isVerifyingAuth = false

                val cachedRole = currentVerifiedRole
                    ?: getSharedPreferences("auth_prefs", MODE_PRIVATE).getString("verified_role_$userId", null)

                if (cachedRole == "ADMIN") {
                    // Never fall back to Patient silently when role loading fails. Show clear error and retry.
                    currentVerifiedRole = "ADMIN"
                    applyResolvedDestination(userId, null, RoleNavigationDestination.VERIFICATION_FAILED_RETRY, navController)
                    return@launch
                }

                val db = AppDatabase.getDatabase(this@MainActivity)
                val localUser = db.userDao().getUserById(userId)
                val cachedPatientExists = (cachedRole == "USER" || cachedRole == null) &&
                    localUser != null && localUser.id == userId && localUser.phone.isNotBlank() && !localUser.dob.isNullOrBlank()

                val destination = RoleNavigationResolver.resolve(
                    profile = null,
                    isNetworkError = true,
                    cachedPatientExists = cachedPatientExists
                )
                applyResolvedDestination(userId, null, destination, navController)
            }
        }
    }

    private suspend fun applyResolvedDestination(
        userId: String,
        profile: ProfileDto?,
        destination: RoleNavigationDestination,
        navController: androidx.navigation.NavController
    ) {
        val currentSessionUser = SupabaseService.client.auth.currentSessionOrNull()?.user
        if (currentSessionUser == null || currentSessionUser.id != userId) {
            return
        }

        val navOptions = NavOptions.Builder()
            .setPopUpTo(R.id.nav_graph, true)
            .build()

        when (destination) {
            RoleNavigationDestination.ADMIN_DASHBOARD -> {
                if (profile?.role != "ADMIN") return
                lastVerifiedUserId = userId
                currentVerifiedRole = "ADMIN"
                getSharedPreferences("auth_prefs", MODE_PRIVATE).edit()
                    .putString("verified_role_$userId", "ADMIN")
                    .apply()
                navController.navigate(R.id.nav_admin_dashboard, null, navOptions)
            }
            RoleNavigationDestination.ACCOUNT_SUSPENDED -> {
                lastVerifiedUserId = userId
                currentVerifiedRole = null
                getSharedPreferences("auth_prefs", MODE_PRIVATE).edit()
                    .remove("verified_role_$userId")
                    .apply()
                navController.navigate(R.id.nav_account_suspended, null, navOptions)
            }
            RoleNavigationDestination.PATIENT_HOME -> {
                lastVerifiedUserId = userId
                currentVerifiedRole = "USER"
                getSharedPreferences("auth_prefs", MODE_PRIVATE).edit()
                    .putString("verified_role_$userId", "USER")
                    .apply()
                if (profile != null) {
                    val db = AppDatabase.getDatabase(this@MainActivity)
                    db.userDao().insertUser(profile.toEntity(syncStatus = "SYNCED"))
                }
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val db = AppDatabase.getDatabase(this@MainActivity)
                        val memoryRepo = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(
                            memoryDao = db.medicalMemoryDao(),
                            userDao = db.userDao(),
                            context = applicationContext
                        )
                        memoryRepo.restoreAccountMedicalMemory(userId)
                    } catch (e: Exception) {
                        android.util.Log.w("MainActivity", "Medical memory restoration skipped/failed: ${e.message}")
                    }
                }
                // Asynchronously restore account medical memory from Supabase cloud into Room cache
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val db = AppDatabase.getDatabase(this@MainActivity)
                        val memoryRepo = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(
                            memoryDao = db.medicalMemoryDao(),
                            userDao = db.userDao(),
                            context = applicationContext
                        )
                        memoryRepo.restoreAccountMedicalMemory(userId)
                    } catch (e: Exception) {
                        android.util.Log.w("MainActivity", "Medical memory restoration skipped/failed: ${e.message}")
                    }
                }
                navController.navigate(R.id.nav_home, null, navOptions)
            }
            RoleNavigationDestination.PATIENT_COMPLETE_PROFILE -> {
                lastVerifiedUserId = userId
                currentVerifiedRole = "USER"
                getSharedPreferences("auth_prefs", MODE_PRIVATE).edit()
                    .putString("verified_role_$userId", "USER")
                    .apply()
                if (profile != null) {
                    val db = AppDatabase.getDatabase(this@MainActivity)
                    db.userDao().insertUser(profile.toEntity(syncStatus = "SYNCED"))
                }
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val db = AppDatabase.getDatabase(this@MainActivity)
                        val memoryRepo = com.mediguard.app.data.repository.MedicalMemoryRepositoryImpl(
                            memoryDao = db.medicalMemoryDao(),
                            userDao = db.userDao(),
                            context = applicationContext
                        )
                        memoryRepo.restoreAccountMedicalMemory(userId)
                    } catch (e: Exception) {
                        android.util.Log.w("MainActivity", "Medical memory restoration skipped/failed: ${e.message}")
                    }
                }
                if (navController.currentDestination?.id != R.id.nav_complete_profile) {
                    navController.navigate(R.id.nav_complete_profile, null, navOptions)
                }
            }
            RoleNavigationDestination.VERIFICATION_FAILED_RETRY -> {
                showVerificationErrorDialog(
                    title = "Verification Failed",
                    message = "Could not verify your role authorization with the server. Please check your connection and retry.",
                    userId = userId,
                    canRetry = true
                )
            }
            RoleNavigationDestination.VERIFICATION_FAILED_TERMINAL -> {
                showVerificationErrorDialog(
                    title = "Authorization Error",
                    message = "Unrecognized user role. Administrative access is denied.",
                    userId = userId,
                    canRetry = false
                )
            }
        }
    }

    private fun showVerificationErrorDialog(
        title: String,
        message: String,
        userId: String,
        canRetry: Boolean
    ) {
        if (isFinishing || isDestroyed) return
        errorDialog?.dismiss()

        val builder = AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setNegativeButton("Sign Out") { dialog, _ ->
                dialog.dismiss()
                lifecycleScope.launch {
                    try {
                        SupabaseService.client.auth.signOut(io.github.jan.supabase.gotrue.SignOutScope.LOCAL)
                    } catch (e: Exception) {
                        android.util.Log.w("MainActivity", "Remote signOut error: ${e.message}")
                    } finally {
                        try {
                            SupabaseService.client.auth.clearSession()
                        } catch (_: Exception) {}
                    }
                    lastVerifiedUserId = null
                    val navHostFragment = supportFragmentManager
                        .findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
                    val navOptions = NavOptions.Builder()
                        .setPopUpTo(R.id.nav_graph, true)
                        .build()
                    navHostFragment?.navController?.navigate(R.id.nav_welcome, null, navOptions)
                }
            }

        if (canRetry) {
            builder.setPositiveButton("Retry") { dialog, _ ->
                dialog.dismiss()
                verifyAndNavigateSession(userId)
            }
        }

        errorDialog = builder.show()
    }

    private fun dismissVerificationDialog() {
        errorDialog?.dismiss()
        errorDialog = null
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            com.mediguard.app.notifications.BroadcastNotificationManager.checkAndDeliverBroadcasts(applicationContext)
        }
        com.mediguard.app.util.AppUpdateManager.promptUpdateIfAvailable(this)
    }

    override fun onDestroy() {
        dismissVerificationDialog()
        if (isFinishing) {
            com.mediguard.app.util.AppUpdateManager.onActivityExit()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent?.let { intentVal ->
            SupabaseService.client.handleDeeplinks(intentVal)
            handleIncomingNotificationIntent(intentVal)
            val navHostFragment = supportFragmentManager
                .findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
            navHostFragment?.let { host ->
                intentVal.data?.let { uri ->
                    if (currentVerifiedRole != "ADMIN") {
                        when (uri.host) {
                            "home" -> host.navController.navigate(R.id.nav_home)
                            "medicines" -> host.navController.navigate(R.id.nav_medicines)
                            "talk" -> host.navController.navigate(R.id.nav_talk)
                            "complete_profile" -> host.navController.navigate(R.id.nav_complete_profile)
                            else -> {}
                        }
                    }
                }
            }
        }
    }

    private fun handleIncomingNotificationIntent(intent: Intent) {
        if (intent.action == com.mediguard.app.notifications.NotificationHelper.ACTION_OPEN_REMINDER_DIALOG) {
            val medicineId = intent.getStringExtra(com.mediguard.app.notifications.ReminderManager.EXTRA_MEDICINE_ID).orEmpty()
            val timeOfDay = intent.getStringExtra(com.mediguard.app.notifications.ReminderManager.EXTRA_TIME_OF_DAY).orEmpty()
            val targetUserId = intent.getStringExtra(com.mediguard.app.notifications.ReminderManager.EXTRA_USER_ID).orEmpty()
            val currentSessionUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id

            // Account isolation guard
            if (targetUserId.isNotBlank() && currentSessionUserId != null && targetUserId != currentSessionUserId) {
                android.util.Log.w("MainActivity", "Suppressed reminder popup for mismatched account: target=$targetUserId, active=$currentSessionUserId")
                return
            }

            if (medicineId.isNotBlank()) {
                supportFragmentManager.findFragmentByTag(com.mediguard.app.ui.medicine.MedicineReminderDialogFragment.TAG)?.let {
                    (it as? androidx.fragment.app.DialogFragment)?.dismissAllowingStateLoss()
                }
                val dialog = com.mediguard.app.ui.medicine.MedicineReminderDialogFragment.newInstance(medicineId, timeOfDay, targetUserId)
                dialog.show(supportFragmentManager, com.mediguard.app.ui.medicine.MedicineReminderDialogFragment.TAG)
            }
        }

        if (intent.getBooleanExtra("OPEN_ANNOUNCEMENT", false)) {
            val navHostFragment = supportFragmentManager
                .findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
            navHostFragment?.navController?.let { nav ->
                if (nav.currentDestination?.id != R.id.nav_notifications) {
                    try {
                        nav.navigate(R.id.nav_notifications)
                    } catch (e: Exception) {
                        android.util.Log.w("MainActivity", "Failed to navigate to notifications: ${e.message}")
                    }
                }
            }
        }
    }
}
