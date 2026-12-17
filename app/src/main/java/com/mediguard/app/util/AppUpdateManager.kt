package com.mediguard.app.util

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mediguard.app.BuildConfig
import com.mediguard.app.R
import com.mediguard.app.data.remote.SupabaseService
import com.mediguard.app.data.remote.dto.AppUpdateDto
import com.mediguard.app.data.remote.dto.BroadcastNotificationDto
import com.mediguard.app.databinding.DialogAppUpdateBinding
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

sealed class UpdateCheckResult {
    data class UpdateAvailable(
        val update: AppUpdateDto,
        val currentVersionCode: Long,
        val currentVersionName: String
    ) : UpdateCheckResult()

    data class UpToDate(
        val currentVersionCode: Long,
        val currentVersionName: String,
        val latestUpdate: AppUpdateDto?
    ) : UpdateCheckResult()

    data class DowngradePrevented(
        val currentVersionCode: Long,
        val currentVersionName: String,
        val serverVersionCode: Int,
        val serverVersionName: String
    ) : UpdateCheckResult()

    data class Error(
        val message: String,
        val cause: Throwable? = null
    ) : UpdateCheckResult()
}

object AppUpdateManager {

    private const val TAG = "AppUpdateManager"
    private const val PREFS_NAME = "mediguard_app_update_prefs"
    private const val KEY_LAST_DISMISSED_VERSION = "last_dismissed_version"
    private const val KEY_LAST_AUTO_CHECK_TIME = "last_auto_check_timestamp"
    private const val AUTO_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L // 24 hours
    private const val SHORT_COOLDOWN_MS = 30_000L // 30 seconds debounce for in-session duplicate lifecycle triggers
    private const val UPDATES_DIR_NAME = "updates"

    // In-memory session dismissal: resets when app process is closed/killed or onActivityExit() is called.
    // Ensures user is not repeatedly prompted in the same session, but is prompted again on fresh launch.
    @Volatile
    private var sessionDismissedVersion: String? = null

    // Concurrency lock preventing duplicate simultaneous update network requests
    private val isCheckingUpdate = AtomicBoolean(false)

    // Cooldown tracker for repeated onResume calls in the same session (e.g. rotation, permissions, app switches)
    @Volatile
    private var lastCheckTimestamp: Long = 0L

    // Flag tracking if initial startup check has already completed in the current app session
    @Volatile
    private var hasCheckedOnStartup: Boolean = false

    // Reference to currently active update dialog to prevent duplicate dialogs from stacking
    @Volatile
    private var activeUpdateDialog: android.app.Dialog? = null

    /**
     * Core update check: queries active release from Supabase public.app_updates
     * and evaluates whether an update is available, already up to date, or downgrade prevented.
     */
    suspend fun checkUpdateStatus(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        val currentCode = getAppVersionCode(context)
        val currentName = getAppVersionName(context)
        android.util.Log.i(TAG, "Update check started. Installed version: v$currentName (code=$currentCode)")

        try {
            // 1. Primary Strategy: Query active release from public.app_updates table
            val update = runCatching {
                android.util.Log.d(TAG, "Strategy 1: Querying public.app_updates table from Supabase PostgREST...")
                SupabaseService.client.postgrest["app_updates"]
                    .select {
                        filter {
                            eq("is_active", true)
                        }
                        order("version_code", order = Order.DESCENDING)
                        limit(1)
                    }
                    .decodeList<AppUpdateDto>()
                    .firstOrNull()
            }.getOrElse { e ->
                android.util.Log.w(TAG, "Failed to query app_updates table: ${e.message}")
                null
            }

            if (update != null) {
                android.util.Log.i(TAG, "Strategy 1 Success: Received active release v${update.versionName} (code=${update.versionCode}), URL: ${update.apkUrl}")
                return@withContext classifyUpdate(update, currentCode, currentName)
            }

            // 2. Secondary Strategy: Fallback check on broadcast_notifications table
            val fallbackUpdate = runCatching {
                android.util.Log.d(TAG, "Strategy 2: Fallback query on broadcast_notifications table...")
                SupabaseService.client.postgrest["broadcast_notifications"]
                    .select {
                        filter {
                            eq("status", "SENT")
                        }
                        order("created_at", order = Order.DESCENDING)
                        limit(10)
                    }
                    .decodeList<BroadcastNotificationDto>()
                    .firstOrNull { notif ->
                        notif.category.equals("NEW_FEATURE", ignoreCase = true) ||
                        notif.category.equals("APP_UPDATE", ignoreCase = true) ||
                        notif.title.contains("Update", ignoreCase = true)
                    }
            }.getOrNull()

            if (fallbackUpdate != null) {
                val parsedVersion = extractVersionName(fallbackUpdate.title) ?: extractVersionName(fallbackUpdate.message)
                if (parsedVersion != null) {
                    val fallbackDto = AppUpdateDto(
                        id = fallbackUpdate.id,
                        versionCode = (currentCode + 1).toInt(),
                        versionName = parsedVersion,
                        title = fallbackUpdate.title,
                        releaseNotes = fallbackUpdate.message,
                        apkUrl = extractUrl(fallbackUpdate.message),
                        isMandatory = false,
                        isActive = true
                    )
                    android.util.Log.i(TAG, "Strategy 2 Success: Received broadcast release v${fallbackDto.versionName}")
                    return@withContext classifyUpdate(fallbackDto, currentCode, currentName)
                }
            }

            // 3. Tertiary Strategy: Fallback check on Supabase Storage release_manifest.json
            val storageManifestUpdate = runCatching {
                val manifestUrl = "${BuildConfig.SUPABASE_URL.trimEnd('/')}/storage/v1/object/public/mediaguard-datasets/manifests/release_manifest.json"
                android.util.Log.d(TAG, "Strategy 3: Checking storage manifest fallback at: $manifestUrl")
                val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    requestMethod = "GET"
                    setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
                }
                val respCode = conn.responseCode
                android.util.Log.d(TAG, "Storage manifest HTTP response: $respCode")
                if (respCode in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<AppUpdateDto>(body)
                } else {
                    null
                }
            }.getOrNull()

            if (storageManifestUpdate != null && storageManifestUpdate.isActive) {
                android.util.Log.i(TAG, "Strategy 3 Success: Parsed storage release manifest v${storageManifestUpdate.versionName} (code=${storageManifestUpdate.versionCode})")
                return@withContext classifyUpdate(storageManifestUpdate, currentCode, currentName)
            }

            // If no active update was found anywhere on server, app is considered up to date
            android.util.Log.i(TAG, "No active update found across server endpoints. App is up to date.")
            UpdateCheckResult.UpToDate(currentCode, currentName, null)
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Error checking update status: ${e.message}", e)
            UpdateCheckResult.Error(e.localizedMessage ?: "Network connection or server error", e)
        }
    }

    /**
     * Evaluates version codes strictly, preventing application downgrades.
     */
    fun classifyUpdate(
        serverRelease: AppUpdateDto,
        currentCode: Long,
        currentName: String
    ): UpdateCheckResult {
        val serverCode = serverRelease.versionCode.toLong()

        val result = when {
            serverCode > currentCode -> {
                UpdateCheckResult.UpdateAvailable(serverRelease, currentCode, currentName)
            }
            serverCode == currentCode -> {
                // Secondary check: semantic version comparison if codes match
                if (isVersionNewer(serverRelease.versionName, currentName)) {
                    UpdateCheckResult.UpdateAvailable(serverRelease, currentCode, currentName)
                } else {
                    UpdateCheckResult.UpToDate(currentCode, currentName, serverRelease)
                }
            }
            else -> {
                // serverCode < currentCode: Running a newer development build, strictly do not downgrade
                UpdateCheckResult.DowngradePrevented(currentCode, currentName, serverRelease.versionCode, serverRelease.versionName)
            }
        }
        android.util.Log.i(TAG, "Version comparison: serverCode=$serverCode (v${serverRelease.versionName}) vs installedCode=$currentCode (v$currentName) -> $result")
        return result
    }

    /**
     * Backward-compatible helper returning AppUpdateDto if an update is available.
     */
    suspend fun checkForUpdates(context: Context): AppUpdateDto? {
        return when (val result = checkUpdateStatus(context)) {
            is UpdateCheckResult.UpdateAvailable -> result.update
            else -> null
        }
    }

    /**
     * Part A: Automatic Update Checking on Application Startup & Resume.
     * Enforces:
     * - Immediate check on fresh application launch (no 24-hour block).
     * - Cooldown debouncing (30 seconds) for in-session duplicate onResume events (rotation, tab switches).
     * - In-memory session dismissal: user tapping 'Later' suppresses prompts in this session only;
     *   reopening the app prompts again.
     * - Concurrency lock preventing duplicate simultaneous network requests.
     * - Duplicate dialog prevention: never opens multiple dialogs simultaneously.
     * - Asynchronous non-blocking background execution (never delays home screen).
     * - Silent failure on network error (does not disrupt normal app usage).
     */
    fun promptUpdateIfAvailable(
        activity: Activity,
        force: Boolean = false,
        onNoUpdate: (() -> Unit)? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        // 1. Guard against duplicate visible dialogs
        if (activeUpdateDialog?.isShowing == true) {
            android.util.Log.d(TAG, "Update dialog is already showing. Skipping duplicate check.")
            return
        }

        val now = System.currentTimeMillis()

        // 2. Sensible Cooldown for in-session duplicate lifecycle triggers:
        // Fresh launch (!hasCheckedOnStartup) ALWAYS executes immediately.
        // Subsequent onResume triggers in the same session are debounced by SHORT_COOLDOWN_MS (30s).
        if (!force && hasCheckedOnStartup) {
            val elapsed = now - lastCheckTimestamp
            if (elapsed in 0..SHORT_COOLDOWN_MS) {
                android.util.Log.d(TAG, "Automatic update check debounced: checked ${elapsed / 1000}s ago.")
                onNoUpdate?.invoke()
                return
            }
        }

        // 3. Prevent duplicate simultaneous network requests
        if (!isCheckingUpdate.compareAndSet(false, true)) {
            android.util.Log.d(TAG, "Update check already in progress. Skipping duplicate concurrent request.")
            return
        }

        // 4. Remove any legacy persistent dismissal from SharedPreferences to prevent permanent suppression
        runCatching {
            val prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.contains(KEY_LAST_DISMISSED_VERSION)) {
                prefs.edit().remove(KEY_LAST_DISMISSED_VERSION).apply()
            }
        }

        CoroutineScope(Dispatchers.Main).launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    checkUpdateStatus(activity.applicationContext)
                }

                lastCheckTimestamp = System.currentTimeMillis()
                hasCheckedOnStartup = true

                if (activity.isFinishing || activity.isDestroyed) {
                    android.util.Log.d(TAG, "Activity finished before update result could be presented.")
                    return@launch
                }

                when (result) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        // If optional update, do not re-prompt if already dismissed in this session
                        if (!result.update.isMandatory && sessionDismissedVersion == result.update.versionName) {
                            android.util.Log.i(TAG, "Update v${result.update.versionName} previously dismissed with 'Later' in this session.")
                            onNoUpdate?.invoke()
                            return@launch
                        }

                        if (activeUpdateDialog?.isShowing == true) {
                            android.util.Log.d(TAG, "Update dialog already active when result arrived.")
                            return@launch
                        }

                        android.util.Log.i(TAG, "Displaying update dialog for v${result.update.versionName} (Build ${result.update.versionCode})")
                        showUpdateDialog(activity, result.update, result.currentVersionCode, result.currentVersionName)
                    }
                    is UpdateCheckResult.UpToDate -> {
                        android.util.Log.i(TAG, "Application is up to date (Installed: v${result.currentVersionName}, Code: ${result.currentVersionCode})")
                        onNoUpdate?.invoke()
                    }
                    is UpdateCheckResult.DowngradePrevented -> {
                        android.util.Log.w(TAG, "Downgrade prevented: serverCode=${result.serverVersionCode} < installedCode=${result.currentVersionCode}")
                        onNoUpdate?.invoke()
                    }
                    is UpdateCheckResult.Error -> {
                        android.util.Log.e(TAG, "Update check error: ${result.message}", result.cause)
                        onNoUpdate?.invoke()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w(TAG, "Automatic update check failed silently: ${e.message}")
                onNoUpdate?.invoke()
            } finally {
                isCheckingUpdate.set(false)
            }
        }
    }

    /**
     * Part B: Manual Update Checking from More → About MediGuard → Check for Updates.
     * Enforces:
     * - Immediate contact with Supabase (bypasses cooldowns and session dismissals).
     * - Informative user feedback for all 4 possible outcomes:
     *   A. Update available -> Shows Calm Clinical Premium update dialog.
     *   B. Already up to date -> Shows confirmation dialog.
     *   C. Internet unavailable -> Shows clear network connection prompt.
     *   D. Server error -> Shows friendly error dialog with Retry option.
     */
    fun checkAndHandleUserInitiatedUpdate(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return

        if (activeUpdateDialog?.isShowing == true) {
            android.util.Log.d(TAG, "Update dialog already showing.")
            return
        }

        Toast.makeText(activity, "Checking for latest MediGuard updates...", Toast.LENGTH_SHORT).show()

        CoroutineScope(Dispatchers.Main).launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    checkUpdateStatus(activity.applicationContext)
                }

                lastCheckTimestamp = System.currentTimeMillis()

                if (activity.isFinishing || activity.isDestroyed) return@launch

                when (result) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        // User explicitly requested checking: allow seeing update even if dismissed earlier
                        sessionDismissedVersion = null
                        showUpdateDialog(activity, result.update, result.currentVersionCode, result.currentVersionName)
                    }
                    is UpdateCheckResult.UpToDate -> {
                        MaterialAlertDialogBuilder(activity)
                            .setTitle("You're Up to Date")
                            .setMessage(
                                "You're using the latest version of MediGuard.\n\n" +
                                "• Installed Version: v${result.currentVersionName} (Build ${result.currentVersionCode})\n" +
                                "• Status: Active & Secured"
                            )
                            .setPositiveButton("OK", null)
                            .show()
                    }
                    is UpdateCheckResult.DowngradePrevented -> {
                        MaterialAlertDialogBuilder(activity)
                            .setTitle("Newer Build Installed")
                            .setMessage(
                                "You are currently running a newer development build than the active public release.\n\n" +
                                "• Installed: v${result.currentVersionName} (Build ${result.currentVersionCode})\n" +
                                "• Server Release: v${result.serverVersionName} (Build ${result.serverVersionCode})\n\n" +
                                "To preserve your medical database integrity, downgrade is not permitted."
                            )
                            .setPositiveButton("OK", null)
                            .show()
                    }
                    is UpdateCheckResult.Error -> {
                        val cause = result.cause
                        val isNetworkError = cause is UnknownHostException ||
                            cause is ConnectException ||
                            cause is SocketTimeoutException ||
                            result.message.contains("network", ignoreCase = true) ||
                            result.message.contains("host", ignoreCase = true) ||
                            result.message.contains("connection", ignoreCase = true)

                        if (isNetworkError) {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle("Internet Unavailable")
                                .setMessage("Unable to check for updates. Please check your internet connection.")
                                .setPositiveButton("Retry") { _, _ ->
                                    checkAndHandleUserInitiatedUpdate(activity)
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        } else {
                            MaterialAlertDialogBuilder(activity)
                                .setTitle("Server Error")
                                .setMessage(
                                    "Unable to retrieve release information from server.\n\n" +
                                    "Details: ${result.message}\n\n" +
                                    "Please try again later."
                                )
                                .setPositiveButton("Retry") { _, _ ->
                                    checkAndHandleUserInitiatedUpdate(activity)
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e(TAG, "Manual update check failed: ${e.message}", e)
            }
        }
    }

    /**
     * Part C & H: Update Available UI (Calm Clinical Premium Dialog)
     * Displays:
     * - MediGuard App Logo
     * - Update Available Heading
     * - Current Version & Latest Version
     * - Release Title
     * - Release Notes
     * - APK File Size
     * - Download Update Button
     * - Later Button (hidden if mandatory)
     * - Clear explanation if mandatory
     * - Session dismissal prevention
     */
    fun showUpdateDialog(
        activity: Activity,
        update: AppUpdateDto,
        currentVersionCode: Long = getAppVersionCode(activity),
        currentVersionName: String = getAppVersionName(activity)
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        if (activeUpdateDialog?.isShowing == true) {
            android.util.Log.d(TAG, "Update dialog already active. Skipping duplicate.")
            return
        }

        val dialogBinding = DialogAppUpdateBinding.inflate(LayoutInflater.from(activity))
        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(dialogBinding.root)
            .setCancelable(!update.isMandatory)
            .create()

        if (update.isMandatory) {
            dialog.setCanceledOnTouchOutside(false)
            dialogBinding.layoutMandatoryNotice.visibility = View.VISIBLE
            dialogBinding.btnUpdateDialogClose.visibility = View.GONE
            dialogBinding.btnUpdateLater.visibility = View.GONE
        } else {
            dialogBinding.layoutMandatoryNotice.visibility = View.GONE
            dialogBinding.btnUpdateDialogClose.visibility = View.VISIBLE
            dialogBinding.btnUpdateLater.visibility = View.VISIBLE

            dialogBinding.btnUpdateDialogClose.setOnClickListener {
                saveDismissedVersion(activity, update.versionName)
                dialog.dismiss()
            }
            dialogBinding.btnUpdateLater.setOnClickListener {
                saveDismissedVersion(activity, update.versionName)
                dialog.dismiss()
            }
        }

        // Populate metadata
        dialogBinding.tvUpdateDialogTitle.text = "MediGuard Update Available"
        dialogBinding.tvUpdateDialogSubtitle.text = "A new version of MediGuard is ready to install with improvements and new features."
        dialogBinding.tvInstalledVersion.text = "v$currentVersionName"
        dialogBinding.tvLatestVersion.text = "v${update.versionName}"
        dialogBinding.tvWhatsNewHeader.text = "What's New in v${update.versionName}?"
        dialogBinding.btnUpdateAction.text = "Update Now"
        dialogBinding.btnUpdateAction.setIconResource(R.drawable.ic_refresh)
        dialogBinding.btnUpdateLater.text = "Later"

        val formattedSize = update.apkSizeBytes?.let { formatBytes(it) }
        if (!formattedSize.isNullOrBlank()) {
            dialogBinding.tvApkSize.text = formattedSize
            dialogBinding.tvApkSize.visibility = View.VISIBLE
        } else {
            dialogBinding.tvApkSize.visibility = View.GONE
        }

        dialogBinding.tvReleaseNotes.text = if (update.releaseNotes.isNotBlank()) {
            update.releaseNotes.trim()
        } else {
            "• Improved application performance.\n• Improved prescription management.\n• Bug fixes and security improvements."
        }

        var currentUpdate = update
        var downloadJob: Job? = null
        var isCancelled = false

        dialogBinding.btnUpdateAction.setOnClickListener {
            isCancelled = false
            val apkUrl = currentUpdate.apkUrl
            if (apkUrl.isNullOrBlank()) {
                dialogBinding.layoutUpdateError.visibility = View.VISIBLE
                dialogBinding.tvUpdateErrorTitle.text = "Download Error"
                dialogBinding.tvUpdateErrorMessage.text = "APK download URL is missing from server release."
                return@setOnClickListener
            }

            // Prepare UI for downloading
            dialogBinding.btnUpdateAction.visibility = View.GONE
            dialogBinding.btnUpdateLater.visibility = View.GONE
            dialogBinding.layoutUpdateError.visibility = View.GONE
            dialogBinding.layoutDownloadProgress.visibility = View.VISIBLE
            dialogBinding.progressBarUpdate.progress = 0
            dialogBinding.tvDownloadProgressPercent.text = "0%"
            dialogBinding.tvDownloadProgressText.text = "Downloading update..."

            downloadJob = CoroutineScope(Dispatchers.Main).launch {
                // Refresh server release metadata on retry to ensure latest size and checksum
                val freshUpdate = withContext(Dispatchers.IO) {
                    runCatching { checkForUpdates(activity.applicationContext) }.getOrNull()
                }
                if (freshUpdate != null) {
                    currentUpdate = freshUpdate
                }

                val downloadResult = withContext(Dispatchers.IO) {
                    downloadApk(
                        context = activity.applicationContext,
                        apkUrl = currentUpdate.apkUrl ?: apkUrl,
                        versionName = currentUpdate.versionName,
                        versionCode = currentUpdate.versionCode,
                        expectedSizeBytes = currentUpdate.apkSizeBytes,
                        onProgress = { bytesRead, totalBytes ->
                            val percent = if (totalBytes > 0) ((bytesRead * 100) / totalBytes).toInt() else 0
                            CoroutineScope(Dispatchers.Main).launch {
                                dialogBinding.progressBarUpdate.progress = percent
                                dialogBinding.tvDownloadProgressPercent.text = "$percent%"
                                dialogBinding.tvDownloadBytes.text = "${formatBytes(bytesRead)} / ${if (totalBytes > 0) formatBytes(totalBytes) else "--"}"
                            }
                        },
                        isCancelled = { isCancelled }
                    )
                }

                if (downloadResult.isFailure) {
                    val ex = downloadResult.exceptionOrNull()
                    if (ex is CancellationException) {
                        dialogBinding.layoutDownloadProgress.visibility = View.GONE
                        dialogBinding.btnUpdateAction.visibility = View.VISIBLE
                        if (!currentUpdate.isMandatory) dialogBinding.btnUpdateLater.visibility = View.VISIBLE
                        return@launch
                    }

                    dialogBinding.layoutDownloadProgress.visibility = View.GONE
                    dialogBinding.layoutUpdateError.visibility = View.VISIBLE
                    dialogBinding.tvUpdateErrorTitle.text = "Download Failed"
                    dialogBinding.tvUpdateErrorMessage.text = ex?.message ?: "Unknown network error"
                    dialogBinding.btnUpdateAction.text = "Retry Download"
                    dialogBinding.btnUpdateAction.setIconResource(R.drawable.ic_refresh)
                    dialogBinding.btnUpdateAction.visibility = View.VISIBLE
                    if (!currentUpdate.isMandatory) dialogBinding.btnUpdateLater.visibility = View.VISIBLE
                    return@launch
                }

                val downloadedFile = downloadResult.getOrThrow()

                // Step 2: Verification of Integrity & Security
                dialogBinding.layoutDownloadProgress.visibility = View.GONE
                dialogBinding.layoutVerification.visibility = View.VISIBLE

                val verificationResult = withContext(Dispatchers.IO) {
                    runCatching {
                        verifyDownloadedApk(
                            context = activity.applicationContext,
                            apkFile = downloadedFile,
                            expectedSha256 = currentUpdate.sha256,
                            currentVersionCode = currentVersionCode
                        ).getOrThrow()
                    }
                }

                if (verificationResult.isFailure) {
                    dialogBinding.layoutVerification.visibility = View.GONE
                    dialogBinding.layoutUpdateError.visibility = View.VISIBLE
                    dialogBinding.tvUpdateErrorTitle.text = "Security Verification Failed"
                    val errorMsg = verificationResult.exceptionOrNull()?.message ?: "Security verification failed."
                    dialogBinding.tvUpdateErrorMessage.text = errorMsg
                    dialogBinding.btnUpdateAction.text = "Retry Download"
                    dialogBinding.btnUpdateAction.setIconResource(R.drawable.ic_refresh)
                    dialogBinding.btnUpdateAction.visibility = View.VISIBLE
                    if (!update.isMandatory) dialogBinding.btnUpdateLater.visibility = View.VISIBLE
                    return@launch
                }

                // Step 3: Launch OS Package Installer
                dialogBinding.layoutVerification.visibility = View.GONE
                installApk(activity, downloadedFile)
                dialog.dismiss()
            }
        }

        dialog.setOnDismissListener {
            isCancelled = true
            downloadJob?.cancel()
            if (activeUpdateDialog === dialog) {
                activeUpdateDialog = null
            }
        }

        activeUpdateDialog = dialog
        dialog.show()
    }

    /**
     * Part D: APK Download into application-specific cache storage with progress reporting.
     */
    suspend fun downloadApk(
        context: Context,
        apkUrl: String,
        versionName: String,
        versionCode: Int,
        expectedSizeBytes: Long? = null,
        onProgress: (Long, Long) -> Unit,
        isCancelled: () -> Boolean
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply {
                if (!exists()) mkdirs()
            }

            // Clean up any stale APKs in updates directory
            updatesDir.listFiles()?.forEach { file ->
                if (file.name.endsWith(".apk") || file.name.endsWith(".tmp")) {
                    runCatching { file.delete() }
                }
            }

            val tempFile = File(updatesDir, "MediGuard_v${versionName}_${versionCode}.apk.tmp")
            val targetFile = File(updatesDir, "MediGuard_v${versionName}_${versionCode}.apk")

            android.util.Log.i(TAG, "Starting APK download from $apkUrl (Expected size: ${expectedSizeBytes ?: -1} bytes)")

            var currentUrl = apkUrl
            var connection: HttpURLConnection? = null
            var redirects = 0
            val maxRedirects = 5

            while (redirects < maxRedirects) {
                val url = URL(currentUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "MediGuard-Android/${getAppVersionName(context)}")
                    if (currentUrl.contains("supabase.co", ignoreCase = true)) {
                        setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
                    }
                }

                val responseCode = conn.responseCode
                if (responseCode in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrBlank()) {
                        return@withContext Result.failure(IOException("HTTP redirect with missing Location header (Code $responseCode)"))
                    }
                    currentUrl = if (location.startsWith("http://") || location.startsWith("https://")) {
                        location
                    } else {
                        URL(url, location).toString()
                    }
                    redirects++
                    continue
                }

                connection = conn
                break
            }

            val httpConn = connection ?: return@withContext Result.failure(IOException("Failed to establish download connection"))
            val responseCode = httpConn.responseCode
            android.util.Log.i(TAG, "APK download HTTP response: $responseCode ${httpConn.responseMessage}")
            if (responseCode !in 200..299) {
                return@withContext Result.failure(IOException("Server returned HTTP $responseCode: ${httpConn.responseMessage}"))
            }

            val totalLength = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                httpConn.contentLengthLong
            } else {
                httpConn.contentLength.toLong()
            }

            httpConn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var bytesRead: Int
                    var totalRead = 0L

                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        if (isCancelled()) {
                            tempFile.delete()
                            throw CancellationException("Download was cancelled by user.")
                        }
                        output.write(buffer, 0, bytesRead)
                        totalRead += bytesRead
                        onProgress(totalRead, if (totalLength > 0) totalLength else (expectedSizeBytes ?: 0L))
                    }
                    output.flush()
                }
            }

            val actualDownloadedBytes = tempFile.length()

            // Verify file size: mandatory for production release integrity
            if (expectedSizeBytes == null || expectedSizeBytes <= 0L) {
                tempFile.delete()
                return@withContext Result.failure(
                    SecurityException("Security Rejection: Server release metadata is missing mandatory APK file size.")
                )
            }
            if (actualDownloadedBytes == 0L) {
                tempFile.delete()
                return@withContext Result.failure(
                    IOException("Download failed: Received 0 bytes from server.")
                )
            }
            if (actualDownloadedBytes != expectedSizeBytes) {
                tempFile.delete()
                return@withContext Result.failure(
                    IOException("File size mismatch.\nExpected: $expectedSizeBytes bytes | Got: $actualDownloadedBytes bytes.")
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            Result.success(targetFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Part D: Multi-Stage Cryptographic & Package Validation:
     * 1. SHA-256 Checksum Verification against Supabase metadata.
     * 2. Android Package Archive parse test.
     * 3. Package name matching ("com.mediguard.app").
     * 4. Version code verification (candidate APK versionCode > installed version).
     * 5. Signing certificate fingerprint matching against running application.
     */
    fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSha256: String?,
        currentVersionCode: Long = getAppVersionCode(context)
    ): Result<PackageInfo> {
        if (!apkFile.exists() || apkFile.length() == 0L) {
            return Result.failure(IOException("Downloaded APK file is empty or missing."))
        }

        // 1. Mandatory SHA-256 Checksum check (Fail-closed)
        if (expectedSha256.isNullOrBlank()) {
            apkFile.delete()
            return Result.failure(
                SecurityException("Security Rejection: Server release metadata is missing mandatory SHA-256 checksum.")
            )
        }

        val computedHash = calculateSha256(apkFile)
        if (!computedHash.equals(expectedSha256.trim(), ignoreCase = true)) {
            apkFile.delete()
            return Result.failure(
                SecurityException("Integrity Check Failed: Expected SHA-256 '$expectedSha256', but found '$computedHash'.")
            )
        }

        // 2. Package Archive Parse Check
        val pm = context.packageManager
        val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_ACTIVITIES)
            ?: run {
                apkFile.delete()
                return Result.failure(IllegalArgumentException("Package parser failed: The downloaded file is not a valid Android APK archive."))
            }

        // 3. Package Name Match Check
        if (archiveInfo.packageName != context.packageName) {
            apkFile.delete()
            return Result.failure(
                SecurityException("Package mismatch: Release APK belongs to '${archiveInfo.packageName}', but installed app is '${context.packageName}'.")
            )
        }

        // 4. Version Code Check (candidate must be newer or equal)
        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }

        if (archiveVersionCode < currentVersionCode) {
            apkFile.delete()
            return Result.failure(
                SecurityException("Downgrade rejected: Candidate APK versionCode ($archiveVersionCode) is older than installed version ($currentVersionCode).")
            )
        }

        // 5. Signing Certificate Fingerprint Check (Fail-closed)
        val installedFingerprints = getInstalledCertificateFingerprints(context)
        val archiveFingerprints = getArchiveCertificateFingerprints(context, apkFile.absolutePath)

        if (installedFingerprints.isEmpty() || archiveFingerprints.isEmpty()) {
            apkFile.delete()
            return Result.failure(
                SecurityException("Signing verification failed: Unable to verify APK signing certificate.")
            )
        }
        val hasMatchingCertificate = archiveFingerprints.any { archiveCert ->
            installedFingerprints.contains(archiveCert)
        }
        if (!hasMatchingCertificate) {
            apkFile.delete()
            return Result.failure(
                SecurityException("Signing certificate mismatch: This APK was signed with a different key than the installed application.")
            )
        }

        return Result.success(archiveInfo)
    }

    /**
     * Part E: Official Package Installation via FileProvider & Intent.ACTION_VIEW.
     * Enforces:
     * - Unknown app installation permission check (API 26+).
     * - Clear guidance dialog directing user to Settings if permission is missing.
     * - FileProvider URI resolution with read grant.
     * - Never attempts silent installation.
     */
    fun installApk(activity: Activity, apkFile: File) {
        if (!apkFile.exists()) {
            Toast.makeText(activity, "APK file not found.", Toast.LENGTH_SHORT).show()
            return
        }

        // Android 8.0+ Unknown App Installation Permission Check
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!activity.packageManager.canRequestPackageInstalls()) {
                MaterialAlertDialogBuilder(activity)
                    .setTitle("Installation Permission Required")
                    .setMessage(
                        "To complete installing this verified MediGuard update, Android requires you to allow installation of unknown apps for MediGuard.\n\n" +
                        "Please tap 'Settings', enable 'Allow from this source', and return to complete installation."
                    )
                    .setPositiveButton("Open Settings") { _, _ ->
                        try {
                            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                                data = Uri.parse("package:${activity.packageName}")
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                            }
                            activity.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(activity, "Unable to open Settings: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                return
            }
        }

        // Launch standard Package Installer via FileProvider
        try {
            val apkUri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
            android.util.Log.i(TAG, "Launching package installer intent with FileProvider URI: $apkUri (APK size: ${apkFile.length()} bytes)")

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
        } catch (e: Throwable) {
            android.util.Log.e(TAG, "Failed to launch package installer: ${e.message}", e)
            Toast.makeText(activity, "Could not launch package installer: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Calculates SHA-256 hash of a file as a lowercase hexadecimal string.
     */
    fun calculateSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            var bytesRead: Int
            while (input.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Retrieves SHA-256 certificate fingerprints of the currently running application.
     */
    fun getInstalledCertificateFingerprints(context: Context): List<String> {
        return try {
            val pm = context.packageManager
            val certByteArrays = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val pInfo = pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
                val signingInfo = pInfo.signingInfo
                if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners.map { it.toByteArray() }
                    } else {
                        signingInfo.signingCertificateHistory?.map { it.toByteArray() }
                            ?: signingInfo.apkContentsSigners.map { it.toByteArray() }
                    }
                } else emptyList()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                val pInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = pInfo.signingInfo
                if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners.map { it.toByteArray() }
                    } else {
                        signingInfo.signingCertificateHistory?.map { it.toByteArray() }
                            ?: signingInfo.apkContentsSigners.map { it.toByteArray() }
                    }
                } else emptyList()
            } else {
                @Suppress("DEPRECATION")
                val pInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                pInfo.signatures?.map { it.toByteArray() } ?: emptyList()
            }
            certByteArrays.map { sha256Hex(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /**
     * Retrieves SHA-256 certificate fingerprints from an uninstalled APK archive.
     */
    fun getArchiveCertificateFingerprints(context: Context, apkPath: String): List<String> {
        return try {
            val pm = context.packageManager
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
            } ?: return emptyList()

            val certByteArrays = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && archiveInfo.signingInfo != null) {
                val signingInfo = archiveInfo.signingInfo
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners.map { it.toByteArray() }
                } else {
                    signingInfo.signingCertificateHistory?.map { it.toByteArray() }
                        ?: signingInfo.apkContentsSigners.map { it.toByteArray() }
                }
            } else {
                @Suppress("DEPRECATION")
                archiveInfo.signatures?.map { it.toByteArray() } ?: emptyList()
            }
            certByteArrays.map { sha256Hex(it) }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun getAppVersionCode(context: Context): Long {
        return try {
            val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode.toLong()
            }
        } catch (_: Exception) {
            1L
        }
    }

    fun getAppVersionName(context: Context): String {
        return try {
            val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pInfo.versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
    }

    fun isVersionNewer(remoteVersion: String, currentVersion: String): Boolean {
        val cleanRemote = remoteVersion.trim().removePrefix("v").removePrefix("V")
        val cleanCurrent = currentVersion.trim().removePrefix("v").removePrefix("V")

        val remoteParts = cleanRemote.split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = cleanCurrent.split(".").mapNotNull { it.toIntOrNull() }

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, units.lastIndex)
        return String.format(Locale.US, "%.1f %s", bytes / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
    }

    fun saveDismissedVersion(context: Context? = null, versionName: String) {
        sessionDismissedVersion = versionName
        if (context != null) {
            runCatching {
                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                prefs.edit().remove(KEY_LAST_DISMISSED_VERSION).apply()
            }
        }
    }

    fun isDismissedInSession(@Suppress("UNUSED_PARAMETER") context: Context? = null, versionName: String): Boolean {
        return sessionDismissedVersion == versionName
    }

    fun resetSessionDismissal() {
        sessionDismissedVersion = null
    }

    fun resetStartupCheck() {
        hasCheckedOnStartup = false
        lastCheckTimestamp = 0L
    }

    fun onActivityExit() {
        hasCheckedOnStartup = false
        sessionDismissedVersion = null
        activeUpdateDialog?.dismiss()
        activeUpdateDialog = null
    }

    fun isDialogShowing(): Boolean = activeUpdateDialog?.isShowing == true

    fun dismissActiveDialog() {
        activeUpdateDialog?.dismiss()
        activeUpdateDialog = null
    }

    private fun extractVersionName(text: String): String? {
        val regex = Regex("""v?([0-9]+\.[0-9]+(?:\.[0-9]+)?)""", RegexOption.IGNORE_CASE)
        return regex.find(text)?.groupValues?.get(1)
    }

    private fun extractUrl(text: String): String? {
        val regex = Regex("""(https://[^\s]+)""", RegexOption.IGNORE_CASE)
        return regex.find(text)?.groupValues?.get(1)
    }
}
