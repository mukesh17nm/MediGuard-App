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
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    
    private lateinit var binding: ActivityMainBinding
    private var isVerifyingAuth = false
    private var lastVerifiedUserId: String? = null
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

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }
        com.mediguard.app.notifications.NotificationSoundManager.setupNotificationChannels(this)

        intent?.let { intentVal ->
            SupabaseService.client.handleDeeplinks(intentVal)
            intentVal.data?.let { uri ->
                when (uri.host) {
                    "home" -> navController.navigate(R.id.nav_home)
                    "medicines" -> navController.navigate(R.id.nav_medicines)
                    "talk" -> navController.navigate(R.id.nav_talk)
                    "complete_profile" -> navController.navigate(R.id.nav_complete_profile)
                    else -> {}
                }
            }
        }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            when (destination.id) {
                R.id.nav_welcome,
                R.id.nav_login,
                R.id.nav_register,
                R.id.nav_otp,
                R.id.nav_admin_dashboard,
                R.id.nav_admin_users,
                R.id.nav_admin_user_details,
                R.id.nav_admin_feedback,
                R.id.nav_admin_reports,
                R.id.nav_admin_send_notification,
                R.id.nav_notifications,
                R.id.nav_account_suspended -> {
                    binding.bottomNavView.visibility = View.GONE
                }
                else -> {
                    binding.bottomNavView.visibility = View.VISIBLE
                }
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

                val destination = RoleNavigationResolver.resolve(profile)
                applyResolvedDestination(userId, profile, destination, navController)
            } catch (e: Exception) {
                binding.authLoadingOverlay.visibility = View.GONE
                isVerifyingAuth = false

                val db = AppDatabase.getDatabase(this@MainActivity)
                val localUser = db.userDao().getUserById(userId)
                val cachedPatientExists = localUser != null && localUser.id == userId && localUser.phone.isNotBlank() && !localUser.dob.isNullOrBlank()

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
        val navOptions = NavOptions.Builder()
            .setPopUpTo(R.id.nav_welcome, true)
            .build()

        when (destination) {
            RoleNavigationDestination.ADMIN_DASHBOARD -> {
                lastVerifiedUserId = userId
                navController.navigate(R.id.nav_admin_dashboard, null, navOptions)
            }
            RoleNavigationDestination.ACCOUNT_SUSPENDED -> {
                lastVerifiedUserId = userId
                navController.navigate(R.id.nav_account_suspended, null, navOptions)
            }
            RoleNavigationDestination.PATIENT_HOME -> {
                lastVerifiedUserId = userId
                if (profile != null) {
                    val db = AppDatabase.getDatabase(this@MainActivity)
                    db.userDao().insertUser(profile.toEntity(syncStatus = "SYNCED"))
                }
                navController.navigate(R.id.nav_home, null, navOptions)
            }
            RoleNavigationDestination.PATIENT_COMPLETE_PROFILE -> {
                lastVerifiedUserId = userId
                if (profile != null) {
                    val db = AppDatabase.getDatabase(this@MainActivity)
                    db.userDao().insertUser(profile.toEntity(syncStatus = "SYNCED"))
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

    override fun onDestroy() {
        dismissVerificationDialog()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent?.let { intentVal ->
            SupabaseService.client.handleDeeplinks(intentVal)
            val navHostFragment = supportFragmentManager
                .findFragmentById(R.id.nav_host_fragment) as? NavHostFragment
            navHostFragment?.let { host ->
                intentVal.data?.let { uri ->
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
