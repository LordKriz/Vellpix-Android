package com.lordkriz.vellpix

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.Calendar
import java.util.concurrent.TimeUnit

object ScheduleManager {
    private const val AUTOMATIC_CHANGES_ENABLED = "automatic_changes_enabled"
    private const val SCHEDULE_PREFS = "vellpix_saved_schedule"

    fun loadSavedSettings(context: Context, fallback: WallpaperSettings): WallpaperSettings {
        val saved = context.getSharedPreferences(SCHEDULE_PREFS, Context.MODE_PRIVATE)
        if (!saved.contains("mode")) return fallback
        return fallback.copy(
            mode = saved.getString("mode", fallback.mode) ?: fallback.mode,
            interval = saved.getInt("interval", fallback.interval),
            timesPerDay = saved.getInt("timesPerDay", fallback.timesPerDay),
            gapHours = saved.getInt("gapHours", fallback.gapHours),
            monthlyCount = saved.getInt("monthlyCount", fallback.monthlyCount),
            atHour = saved.getInt("atHour", fallback.atHour),
            atMinute = saved.getInt("atMinute", fallback.atMinute),
            days = saved.getString("days", fallback.days) ?: fallback.days
        )
    }

    fun automaticChangesEnabled(context: Context): Boolean =
        context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
            .getBoolean(AUTOMATIC_CHANGES_ENABLED, true)

    fun stop(context: Context) {
        context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(AUTOMATIC_CHANGES_ENABLED, false).commit()
        WorkManager.getInstance(context).apply {
            cancelUniqueWork(WallpaperWorker.SCHEDULE_NAME)
            cancelUniqueWork(WallpaperWorker.NOW_NAME)
        }
    }

    fun scheduleNext(context: Context, settings: WallpaperSettings, replace: Boolean = true) {
        if (replace) {
            context.getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(AUTOMATIC_CHANGES_ENABLED, true).apply()
            context.getSharedPreferences(SCHEDULE_PREFS, Context.MODE_PRIVATE).edit()
                .putString("mode", settings.mode)
                .putInt("interval", settings.interval)
                .putInt("timesPerDay", settings.timesPerDay)
                .putInt("gapHours", settings.gapHours)
                .putInt("monthlyCount", settings.monthlyCount)
                .putInt("atHour", settings.atHour)
                .putInt("atMinute", settings.atMinute)
                .putString("days", settings.days)
                .apply()
        } else if (!automaticChangesEnabled(context)) {
            return
        }
        val delay = (nextChangeAtMillis(settings) - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<WallpaperWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putBoolean(WallpaperWorker.INPUT_SCHEDULED, true).build())
            .build()
        val policy = if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE
        WorkManager.getInstance(context).enqueueUniqueWork(WallpaperWorker.SCHEDULE_NAME, policy, request)
    }

    fun nextChangeAtMillis(settings: WallpaperSettings): Long = nextTimeMillis(settings)

    private fun nextTimeMillis(settings: WallpaperSettings): Long {
        val now = System.currentTimeMillis()
        if (settings.mode == WallpaperSettings.MODE_MINUTES) return now + settings.interval.coerceAtLeast(1) * 60_000L
        if (settings.mode == WallpaperSettings.MODE_HOURS) return now + settings.interval.coerceIn(1, 24) * 3_600_000L

        val base = Calendar.getInstance()
        val today = atTime(base.clone() as Calendar, settings.atHour, settings.atMinute)
        when (settings.mode) {
            WallpaperSettings.MODE_DAILY -> {
                for (offset in 0..1) {
                    val date = base.clone() as Calendar
                    date.add(Calendar.DAY_OF_YEAR, offset)
                    for (i in 0 until settings.timesPerDay.coerceIn(1, 24)) {
                        val slot = atTime(date.clone() as Calendar, settings.atHour, settings.atMinute)
                        slot.add(Calendar.HOUR_OF_DAY, i * settings.gapHours.coerceIn(1, 23))
                        if (sameDate(slot, date) && slot.timeInMillis > now) return slot.timeInMillis
                    }
                }
            }
            WallpaperSettings.MODE_WEEKLY -> {
                val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                for (offset in 0..7) {
                    val date = base.clone() as Calendar
                    date.add(Calendar.DAY_OF_YEAR, offset)
                    val mondayIndex = (date.get(Calendar.DAY_OF_WEEK) + 5) % 7
                    if (names[mondayIndex] in settings.days.split(',')) {
                        val slot = atTime(date, settings.atHour, settings.atMinute)
                        if (slot.timeInMillis > now) return slot.timeInMillis
                    }
                }
            }
            else -> {
                for (monthOffset in 0..2) {
                    val month = base.clone() as Calendar
                    month.set(Calendar.DAY_OF_MONTH, 1)
                    month.add(Calendar.MONTH, monthOffset)
                    val count = settings.monthlyCount.coerceIn(1, 28)
                    val daysInMonth = month.getActualMaximum(Calendar.DAY_OF_MONTH)
                    for (i in 0 until count) {
                        val day = if (count == 1) 1 else 1 + i * (daysInMonth - 1) / (count - 1)
                        val slot = month.clone() as Calendar
                        slot.set(Calendar.DAY_OF_MONTH, day)
                        atTime(slot, settings.atHour, settings.atMinute)
                        if (slot.timeInMillis > now) return slot.timeInMillis
                    }
                }
            }
        }
        return today.timeInMillis + TimeUnit.DAYS.toMillis(1)
    }

    private fun atTime(calendar: Calendar, hour: Int, minute: Int): Calendar = calendar.apply {
        set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
        set(Calendar.MINUTE, minute.coerceIn(0, 59))
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun sameDate(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}
