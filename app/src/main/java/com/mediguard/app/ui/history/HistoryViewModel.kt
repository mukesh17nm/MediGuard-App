package com.mediguard.app.ui.history

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.data.local.AppDatabase
import com.mediguard.app.data.local.entity.DoseHistoryEntity
import com.mediguard.app.domain.model.AdherenceCalculator
import com.mediguard.app.ui.home.DoseItem
import io.github.jan.supabase.gotrue.auth
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class HistoryPeriod {
    DAY,
    WEEK
}

enum class DayOutcome {
    ALL_TAKEN,
    PENDING,
    MISSED,
    MIXED,
    NEUTRAL
}

data class CalendarDay(
    val date: Date,
    val dayOfMonth: Int,
    val dayOfWeek: String,
    val isSelected: Boolean,
    val isToday: Boolean,
    val isFuture: Boolean,
    val outcome: DayOutcome
)

data class HistoryUiState(
    val period: HistoryPeriod = HistoryPeriod.DAY,
    val dateLabel: String = "",
    val monthYearLabel: String = "",
    val calendarDays: List<CalendarDay> = emptyList(),
    val items: List<DoseItem> = emptyList(),
    val takenCount: Int = 0,
    val pendingCount: Int = 0,
    val missedCount: Int = 0,
    val totalCount: Int = 0,
    val adherencePercent: Int = 0,
    val canNavigateNext: Boolean = false,
    val canNavigateNextMonth: Boolean = false
)

class HistoryViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    private val doseHistoryDao = db.doseHistoryDao()
    private val medicineDao = db.medicineDao()

    private val _uiState = MutableStateFlow(HistoryUiState())
    val uiState: StateFlow<HistoryUiState> = _uiState

    private var currentCalendar: Calendar = Calendar.getInstance()
    private var currentPeriod: HistoryPeriod = HistoryPeriod.DAY
    private var historyJob: Job? = null

    init {
        viewModelScope.launch {
            ensureTodayDoses()
            loadHistoryForCurrentSelection()
        }
    }

    fun setPeriod(period: HistoryPeriod) {
        if (currentPeriod != period) {
            currentPeriod = period
            loadHistoryForCurrentSelection()
        }
    }

    fun navigatePrevious() {
        if (currentPeriod == HistoryPeriod.DAY) {
            currentCalendar.add(Calendar.DAY_OF_YEAR, -1)
        } else {
            currentCalendar.add(Calendar.WEEK_OF_YEAR, -1)
        }
        loadHistoryForCurrentSelection()
    }

    fun navigateNext() {
        val now = Calendar.getInstance()
        if (currentPeriod == HistoryPeriod.DAY) {
            if (isSameDay(currentCalendar, now)) return
            currentCalendar.add(Calendar.DAY_OF_YEAR, 1)
        } else {
            if (isSameWeek(currentCalendar, now)) return
            currentCalendar.add(Calendar.WEEK_OF_YEAR, 1)
        }
        loadHistoryForCurrentSelection()
    }

    fun navigatePreviousMonth() {
        currentCalendar.add(Calendar.MONTH, -1)
        // Ensure not in future
        val now = Calendar.getInstance()
        if (currentCalendar.after(now)) {
            currentCalendar.time = now.time
        }
        loadHistoryForCurrentSelection()
    }

    fun navigateNextMonth() {
        val nextMonth = currentCalendar.clone() as Calendar
        nextMonth.add(Calendar.MONTH, 1)
        val now = Calendar.getInstance()
        // If next month is strictly after current month/year, clamp or return
        if (nextMonth.get(Calendar.YEAR) > now.get(Calendar.YEAR) ||
            (nextMonth.get(Calendar.YEAR) == now.get(Calendar.YEAR) && nextMonth.get(Calendar.MONTH) > now.get(Calendar.MONTH))
        ) {
            return
        }
        currentCalendar = nextMonth
        if (currentCalendar.after(now)) {
            currentCalendar.time = now.time
        }
        loadHistoryForCurrentSelection()
    }

    fun selectDate(calendarDay: CalendarDay) {
        if (calendarDay.isFuture) return
        val targetCal = Calendar.getInstance().apply { time = calendarDay.date }
        currentCalendar.set(Calendar.YEAR, targetCal.get(Calendar.YEAR))
        currentCalendar.set(Calendar.MONTH, targetCal.get(Calendar.MONTH))
        currentCalendar.set(Calendar.DAY_OF_MONTH, targetCal.get(Calendar.DAY_OF_MONTH))
        loadHistoryForCurrentSelection()
    }

    fun getSelectedDateMillis(): Long = currentCalendar.timeInMillis

    fun selectTimestamp(timeMs: Long) {
        val targetCal = Calendar.getInstance().apply { timeInMillis = timeMs }
        val now = Calendar.getInstance()
        if (targetCal.after(now)) {
            targetCal.time = now.time
        }
        currentCalendar.set(Calendar.YEAR, targetCal.get(Calendar.YEAR))
        currentCalendar.set(Calendar.MONTH, targetCal.get(Calendar.MONTH))
        currentCalendar.set(Calendar.DAY_OF_MONTH, targetCal.get(Calendar.DAY_OF_MONTH))
        loadHistoryForCurrentSelection()
    }

    fun clearHistoryForCurrentPeriod() {
        viewModelScope.launch {
            val currentUserId = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
            val (startMs, endMs, _, _) = calculateRangeAndLabel(currentCalendar, currentPeriod, Calendar.getInstance())

            doseHistoryDao.markHistoryPendingDeleteBetween(currentUserId, startMs, endMs)
            doseHistoryDao.hardDeleteUnsyncedHistoryBetween(currentUserId, startMs, endMs)

            com.mediguard.app.data.sync.SyncManager.triggerImmediateSync(getApplication())
        }
    }

    private fun loadHistoryForCurrentSelection() {
        historyJob?.cancel()
        historyJob = viewModelScope.launch {
            val currentUserId = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
            val nowCal = Calendar.getInstance()

            val (startMs, endMs, dateLabel, canNext) = calculateRangeAndLabel(currentCalendar, currentPeriod, nowCal)
            val monthYearLabel = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(currentCalendar.time)

            val canNextMonth = currentCalendar.get(Calendar.YEAR) < nowCal.get(Calendar.YEAR) ||
                    (currentCalendar.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) && currentCalendar.get(Calendar.MONTH) < nowCal.get(Calendar.MONTH))

            // Build calendar days for the active month or 14-day strip
            val calendarDays = buildCalendarDays(currentUserId, currentCalendar, nowCal)

            doseHistoryDao.getHistoryBetween(currentUserId, startMs, endMs).collect { histories ->
                val items = mutableListOf<DoseItem>()

                for (history in histories) {
                    val medicine = medicineDao.getMedicineByIdIncludingDeleted(history.medicineId, currentUserId)
                    if (medicine != null) {
                        items.add(DoseItem(medicine, history))
                    }
                }

                val stats = AdherenceCalculator.calculate(histories)

                _uiState.value = HistoryUiState(
                    period = currentPeriod,
                    dateLabel = dateLabel,
                    monthYearLabel = monthYearLabel,
                    calendarDays = calendarDays,
                    items = items,
                    takenCount = stats.takenCount,
                    pendingCount = stats.pendingCount,
                    missedCount = stats.missedCount,
                    totalCount = stats.totalScheduled,
                    adherencePercent = stats.adherenceScore,
                    canNavigateNext = canNext,
                    canNavigateNextMonth = canNextMonth
                )
            }
        }
    }

    private suspend fun buildCalendarDays(
        userId: String,
        anchorCal: Calendar,
        nowCal: Calendar
    ): List<CalendarDay> {
        val days = mutableListOf<CalendarDay>()
        val cal = anchorCal.clone() as Calendar

        // Display all days in the current month
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val maxDays = cal.getActualMaximum(Calendar.DAY_OF_MONTH)

        val dayOfWeekFormat = SimpleDateFormat("EEE", Locale.getDefault())

        val nowMs = nowCal.timeInMillis
        val todayStartMs = nowCal.clone().let {
            (it as Calendar).set(Calendar.HOUR_OF_DAY, 0)
            it.set(Calendar.MINUTE, 0)
            it.set(Calendar.SECOND, 0)
            it.set(Calendar.MILLISECOND, 0)
            it.timeInMillis
        }

        for (dayNum in 1..maxDays) {
            cal.set(Calendar.DAY_OF_MONTH, dayNum)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)

            val dayStartMs = cal.timeInMillis
            val dayEndMs = dayStartMs + 24L * 60 * 60 * 1000

            val isSelected = isSameDay(cal, anchorCal)
            val isToday = isSameDay(cal, nowCal)
            val isFuture = dayStartMs > todayStartMs

            val outcome = if (isFuture) {
                DayOutcome.NEUTRAL
            } else {
                val dayDoses = doseHistoryDao.getTodayDosesSync(userId, dayStartMs, dayEndMs)
                if (dayDoses.isEmpty()) {
                    DayOutcome.NEUTRAL
                } else {
                    val stats = AdherenceCalculator.calculate(dayDoses, now = nowMs)
                    val hasTaken = stats.takenCount > 0
                    val hasMissed = stats.missedCount > 0
                    val hasPending = stats.pendingCount > 0

                    when {
                        hasTaken && hasMissed -> DayOutcome.MIXED
                        hasMissed -> DayOutcome.MISSED
                        hasTaken && !hasPending -> DayOutcome.ALL_TAKEN
                        hasPending -> DayOutcome.PENDING
                        else -> DayOutcome.NEUTRAL
                    }
                }
            }

            days.add(
                CalendarDay(
                    date = cal.time,
                    dayOfMonth = dayNum,
                    dayOfWeek = dayOfWeekFormat.format(cal.time),
                    isSelected = isSelected,
                    isToday = isToday,
                    isFuture = isFuture,
                    outcome = outcome
                )
            )
        }

        return days
    }

    private suspend fun ensureTodayDoses() {
        try {
            val currentUserId = com.mediguard.app.data.remote.SupabaseService.client.auth.currentSessionOrNull()?.user?.id ?: "guest"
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

    private fun calculateRangeAndLabel(
        cal: Calendar,
        period: HistoryPeriod,
        now: Calendar
    ): RangeInfo {
        return if (period == HistoryPeriod.DAY) {
            val dayCal = cal.clone() as Calendar
            dayCal.set(Calendar.HOUR_OF_DAY, 0)
            dayCal.set(Calendar.MINUTE, 0)
            dayCal.set(Calendar.SECOND, 0)
            dayCal.set(Calendar.MILLISECOND, 0)
            val startMs = dayCal.timeInMillis
            val endMs = startMs + 24L * 60 * 60 * 1000

            val isToday = isSameDay(dayCal, now)
            val label = if (isToday) {
                "Today, " + SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(dayCal.time)
            } else {
                SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(dayCal.time)
            }
            val canNext = !isToday && dayCal.before(now)
            RangeInfo(startMs, endMs, label, canNext)
        } else {
            val weekCal = cal.clone() as Calendar
            weekCal.firstDayOfWeek = Calendar.MONDAY
            weekCal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
            weekCal.set(Calendar.HOUR_OF_DAY, 0)
            weekCal.set(Calendar.MINUTE, 0)
            weekCal.set(Calendar.SECOND, 0)
            weekCal.set(Calendar.MILLISECOND, 0)
            val startMs = weekCal.timeInMillis
            val endMs = startMs + 7L * 24 * 60 * 60 * 1000

            val startFmt = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(startMs))
            val endFmt = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(endMs - 1000))
            val label = "$startFmt - $endFmt"
            val isCurrentWeek = isSameWeek(cal, now)
            val canNext = !isCurrentWeek && cal.before(now)
            RangeInfo(startMs, endMs, label, canNext)
        }
    }

    private fun isSameDay(c1: Calendar, c2: Calendar): Boolean {
        return c1.get(Calendar.ERA) == c2.get(Calendar.ERA) &&
                c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
                c1.get(Calendar.DAY_OF_YEAR) == c2.get(Calendar.DAY_OF_YEAR)
    }

    private fun isSameWeek(c1: Calendar, c2: Calendar): Boolean {
        return c1.get(Calendar.ERA) == c2.get(Calendar.ERA) &&
                c1.get(Calendar.YEAR) == c2.get(Calendar.YEAR) &&
                c1.get(Calendar.WEEK_OF_YEAR) == c2.get(Calendar.WEEK_OF_YEAR)
    }

    private data class RangeInfo(
        val startMs: Long,
        val endMs: Long,
        val label: String,
        val canNext: Boolean
    )
}
