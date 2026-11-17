package com.mediguard.app.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.data.local.entity.MedicineEntity
import com.mediguard.app.domain.model.AdherenceCalculator
import com.mediguard.app.domain.model.AdherenceStats
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import com.mediguard.app.data.remote.SupabaseService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Calendar

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val doseHistoryDao = db.doseHistoryDao()
    private val medicineDao = db.medicineDao()
    private val userDao = db.userDao()

    private val adminRepository: com.mediguard.app.domain.repository.AdminRepository by lazy {
        com.mediguard.app.data.repository.AdminRepositoryImpl(application)
    }

    private val _unreadNotifCount = MutableStateFlow<Long>(0L)
    val unreadNotifCount: StateFlow<Long> = _unreadNotifCount.asStateFlow()

    private val _todayDoses = MutableStateFlow<List<DoseItem>>(emptyList())
    val todayDoses: StateFlow<List<DoseItem>> = _todayDoses.asStateFlow()

    private val _adherenceStats = MutableStateFlow(
        AdherenceStats(
            takenCount = 0,
            pendingCount = 0,
            missedCount = 0,
            totalScheduled = 0,
            eligibleCount = 0,
            adherenceScore = 0
        )
    )
    val adherenceStats: StateFlow<AdherenceStats> = _adherenceStats.asStateFlow()

    private val _userName = MutableStateFlow("Patient")
    val userName: StateFlow<String> = _userName.asStateFlow()

    private val _firstActiveMedicine = MutableStateFlow<MedicineEntity?>(null)
    val firstActiveMedicine: StateFlow<MedicineEntity?> = _firstActiveMedicine.asStateFlow()

    private val _actionError = kotlinx.coroutines.flow.MutableSharedFlow<String>()
    val actionError: kotlinx.coroutines.flow.SharedFlow<String> = _actionError.asSharedFlow()

    private var isTakingDose = false

    init {
        loadData()
    }

    fun refresh() {
        loadData()
    }

    private fun loadData() {
        loadUserName()
        loadTodayDoses()
        loadActiveMedicines()
        refreshUnreadNotifications()
    }

    fun refreshUnreadNotifications() {
        viewModelScope.launch {
            try {
                val session = SupabaseService.client.auth.currentSessionOrNull()
                if (session != null) {
                    val rpcCount = try {
                        SupabaseService.client.postgrest.rpc("get_unread_notification_count").decodeAs<Long>()
                    } catch (_: Exception) {
                        0L
                    }
                    val repoCount = try {
                        adminRepository.getBroadcastNotifications().getOrNull()?.count { !it.isRead }?.toLong() ?: 0L
                    } catch (_: Exception) {
                        0L
                    }
                    _unreadNotifCount.value = maxOf(rpcCount, repoCount)
                } else {
                    _unreadNotifCount.value = 0L
                }
            } catch (_: Exception) {
                // Keep existing count on transient failure
            }
        }
    }

    private fun loadUserName() {
        viewModelScope.launch {
            try {
                val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id
                if (!currentUserId.isNullOrBlank()) {
                    val localUser = userDao.getUserById(currentUserId)
                    if (localUser != null && localUser.fullName.isNotBlank()) {
                        _userName.value = localUser.fullName
                        return@launch
                    }
                }
                val authUser = SupabaseService.client.auth.currentSessionOrNull()?.user
                val metaName = authUser?.userMetadata?.get("full_name")?.toString()?.replace("\"", "")
                if (!metaName.isNullOrBlank()) {
                    _userName.value = metaName
                } else {
                    _userName.value = "Patient"
                }
            } catch (_: Exception) {
                _userName.value = "Patient"
            }
        }
    }

    private fun loadActiveMedicines() {
        viewModelScope.launch {
            try {
                val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
                val meds = medicineDao.getAllMedicinesList(currentUserId)
                val today = java.time.LocalDate.now(java.time.ZoneId.systemDefault())
                _firstActiveMedicine.value = meds.firstOrNull {
                    com.mediguard.app.domain.medicine.MedicineStatusHelper.isMedicineActive(it, today)
                } ?: meds.firstOrNull()
            } catch (_: Exception) {
                _firstActiveMedicine.value = null
            }
        }
    }

    private fun loadTodayDoses() {
        viewModelScope.launch {
            val currentUserId = SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
            val today = Calendar.getInstance()
            today.set(Calendar.HOUR_OF_DAY, 0)
            today.set(Calendar.MINUTE, 0)
            today.set(Calendar.SECOND, 0)
            today.set(Calendar.MILLISECOND, 0)
            val startOfDay = today.timeInMillis
            today.add(Calendar.DAY_OF_YEAR, 1)
            val endOfDay = today.timeInMillis

            // Auto-generate today doses for active medicines if not yet present
            ensureTodayDoses(currentUserId)

            doseHistoryDao.getHistoryForDate(currentUserId, startOfDay, endOfDay).collect { histories ->
                val items = mutableListOf<DoseItem>()
                for (history in histories) {
                    val medicine = medicineDao.getMedicineByIdIncludingDeleted(history.medicineId, currentUserId)
                    if (medicine != null) {
                        items.add(DoseItem(medicine, history))
                    }
                }
                _todayDoses.value = items

                // Calculate adherence strictly using unified AdherenceCalculator
                val rawHistories = items.map { it.history }
                val stats = AdherenceCalculator.calculate(rawHistories, now = System.currentTimeMillis())
                _adherenceStats.value = stats
            }
        }
    }

    private suspend fun ensureTodayDoses(currentUserId: String) {
        try {
            val now = System.currentTimeMillis()
            val activeMeds = medicineDao.getAllMedicinesList(currentUserId)

            // Check past 7 days up to today to automatically record missed/pending doses for each date
            val dayCal = Calendar.getInstance()
            for (daysAgo in 6 downTo 0) {
                dayCal.timeInMillis = now - (daysAgo * 24L * 60 * 60 * 1000L)
                dayCal.set(Calendar.HOUR_OF_DAY, 0)
                dayCal.set(Calendar.MINUTE, 0)
                dayCal.set(Calendar.SECOND, 0)
                dayCal.set(Calendar.MILLISECOND, 0)
                val dayStart = dayCal.timeInMillis
                val dayEnd = dayStart + 24L * 60 * 60 * 1000L

                val dayLocalDate = java.time.Instant.ofEpochMilli(dayStart).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                for (med in activeMeds) {
                    if (!com.mediguard.app.domain.medicine.MedicineStatusHelper.isMedicineActive(med, dayLocalDate)) continue

                    val schedules = medicineDao.getSchedulesForMedicine(med.id, currentUserId).ifEmpty {
                        medicineDao.getSchedulesForMedicineLegacy(med.id)
                    }
                    for (sched in schedules) {
                        val scheduledTimeMs = com.mediguard.app.util.TimeParser.parseScheduleTimeToDayMs(sched.timeOfDay, dayStart)
                        val existing = doseHistoryDao.getHistoryForScheduleAndDate(currentUserId, sched.id, dayStart, dayEnd)
                        if (existing == null) {
                            val isPastDose = scheduledTimeMs + (60 * 60 * 1000L) < now
                            val initialStatus = if (isPastDose) "Missed" else "Pending"
                            val history = DoseHistoryEntity(
                                id = java.util.UUID.randomUUID().toString(),
                                userId = med.userId,
                                medicineId = med.id,
                                scheduleId = sched.id,
                                scheduledTimeMs = scheduledTimeMs,
                                actualActionTimeMs = null,
                                status = initialStatus,
                                syncStatus = "PENDING_INSERT",
                                createdAt = now,
                                updatedAt = now
                            )
                            doseHistoryDao.insert(history)
                        } else if (existing.status == "Pending" && existing.scheduledTimeMs != scheduledTimeMs) {
                            // Automatically heal any pending dose whose scheduledTime was wrongly parsed previously (e.g. defaulted to 8:00 AM)
                            val isPastDose = scheduledTimeMs + (60 * 60 * 1000L) < now
                            val healedStatus = if (isPastDose) "Missed" else "Pending"
                            doseHistoryDao.update(existing.copy(scheduledTimeMs = scheduledTimeMs, status = healedStatus, updatedAt = now))
                        }
                    }
                }
            }

            // Automatically transition any past pending doses (older than 60 minutes) to "Missed" for this user
            val graceThresholdMs = now - (60 * 60 * 1000L)
            doseHistoryDao.markPastPendingDosesAsMissedForUser(currentUserId, graceThresholdMs)
        } catch (_: Exception) {}
    }

    private fun parseScheduleTimeToDayMs(timeStr: String, dayStartMs: Long): Long {
        return com.mediguard.app.util.TimeParser.parseScheduleTimeToDayMs(timeStr, dayStartMs)
    }

    fun takeCurrentDose() {
        if (isTakingDose) return
        isTakingDose = true
        viewModelScope.launch {
            try {
                val list = _todayDoses.value
                val next = list.firstOrNull { it.history.status != "Taken" }
                if (next != null) {
                    val now = System.currentTimeMillis()
                    val updated = next.history.copy(
                        status = "Taken",
                        actualActionTimeMs = now,
                        updatedAt = now,
                        syncStatus = "PENDING_UPDATE"
                    )
                    doseHistoryDao.update(updated)
                    com.mediguard.app.notifications.ReminderManager(getApplication()).cancelFollowUpReminders(next.medicine.id)
                    val nm = getApplication<android.app.Application>().getSystemService(android.content.Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                    nm?.cancel(next.medicine.id.hashCode())
                    com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(getApplication())
                    com.mediguard.app.util.UserActivityTracker.recordEvent(
                        userId = next.history.userId,
                        eventType = "DOSE_TAKEN",
                        title = "Dose Taken: ${next.medicine.name}",
                        details = "Marked as taken from home screen"
                    )
                }
            } catch (e: Exception) {
                _actionError.emit(e.message ?: "Failed to mark dose as taken")
            } finally {
                isTakingDose = false
            }
        }
    }
}

data class DoseItem(
    val medicine: MedicineEntity,
    val history: DoseHistoryEntity
)
