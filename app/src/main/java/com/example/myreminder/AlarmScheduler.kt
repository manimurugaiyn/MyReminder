package com.example.myreminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

enum class VibrationPatternOption(val id: String, val label: String, val timings: LongArray) {
    STANDARD("STANDARD", "Standard Pulse", longArrayOf(0, 500, 400, 500, 800)),
    HEARTBEAT("HEARTBEAT", "Heartbeat", longArrayOf(0, 200, 150, 200, 900)),
    LONG_URGENT("LONG_URGENT", "Long Urgent", longArrayOf(0, 1000, 500, 1000, 500)),
    RAPID_BUZZ("RAPID_BUZZ", "Rapid Buzz", longArrayOf(0, 180, 120, 180, 120, 180, 700)),
    NONE("NONE", "No Vibration", longArrayOf(0));

    companion object {
        fun fromId(id: String?): VibrationPatternOption =
            entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

object AlertPreferences {
    private const val PREFS_NAME = "myreminder_alert_prefs"
    private const val KEY_RINGTONE_URI = "ringtone_uri"
    private const val KEY_VIBRATION_ID = "vibration_pattern_id"
    private const val KEY_WATCH_PULSE = "watch_continuous_pulse"
    private const val KEY_COMPLETED_DAYS = "completed_retention_days"
    private const val KEY_DELETED_DAYS = "deleted_retention_days"

    fun getRingtoneUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RINGTONE_URI, null)
        return when {
            raw == null -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            raw.isEmpty() -> null
            else -> Uri.parse(raw)
        }
    }

    fun setRingtoneUri(context: Context, uri: Uri?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RINGTONE_URI, uri?.toString() ?: "")
            .apply()
    }

    fun getRingtoneTitle(context: Context): String {
        val uri = getRingtoneUri(context) ?: return "Silent"
        return try {
            RingtoneManager.getRingtone(context, uri)?.getTitle(context) ?: "Default Alarm"
        } catch (_: Exception) {
            "Default Alarm"
        }
    }

    fun getVibrationPattern(context: Context): VibrationPatternOption {
        val id = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_VIBRATION_ID, VibrationPatternOption.STANDARD.id)
        return VibrationPatternOption.fromId(id)
    }

    fun setVibrationPattern(context: Context, option: VibrationPatternOption) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VIBRATION_ID, option.id)
            .apply()
    }

    fun isWatchContinuousPulseEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_WATCH_PULSE, false)

    fun setWatchContinuousPulseEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WATCH_PULSE, enabled)
            .apply()
    }

    fun getCompletedRetentionDays(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_COMPLETED_DAYS, 30)

    fun setCompletedRetentionDays(context: Context, days: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_COMPLETED_DAYS, days)
            .apply()
    }

    fun getDeletedRetentionDays(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_DELETED_DAYS, 30)

    fun setDeletedRetentionDays(context: Context, days: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_DELETED_DAYS, days)
            .apply()
    }
}

object AlarmScheduler {
    const val CHANNEL_LIGHT = "reminder_light_v8"
    const val CHANNEL_MEDIUM = "reminder_medium_v8"
    const val CHANNEL_STRONG = "reminder_strong_v8"

    const val ACTION_FIRE_REMINDER = "com.example.myreminder.ACTION_FIRE_REMINDER"
    const val ACTION_DISMISS = "com.example.myreminder.ACTION_DISMISS"
    const val ACTION_SNOOZE = "com.example.myreminder.ACTION_SNOOZE"
    const val ACTION_WATCH_PULSE = "com.example.myreminder.ACTION_WATCH_PULSE"
    const val EXTRA_REMINDER_ID = "extra_reminder_id"

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val soundUri = AlertPreferences.getRingtoneUri(context)
            val vibOption = AlertPreferences.getVibrationPattern(context)

            val alarmAudioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val notifAudioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val light = NotificationChannel(
                CHANNEL_LIGHT,
                "Light Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Standard reminder notifications"
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption != VibrationPatternOption.NONE) {
                    vibrationPattern = vibOption.timings
                }
                setSound(soundUri, notifAudioAttrs)
                setBypassDnd(false)
            }

            val medium = NotificationChannel(
                CHANNEL_MEDIUM,
                "Medium Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High priority reminder alerts"
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption != VibrationPatternOption.NONE) {
                    vibrationPattern = vibOption.timings
                }
                setSound(soundUri, notifAudioAttrs)
                setBypassDnd(false)
            }

            val strong = NotificationChannel(
                CHANNEL_STRONG,
                "Strong Alarm Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alarm-grade reminder alerts"
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption != VibrationPatternOption.NONE) {
                    vibrationPattern = vibOption.timings
                }
                setSound(soundUri, alarmAudioAttrs)
                setBypassDnd(false)
            }

            nm.createNotificationChannel(light)
            nm.createNotificationChannel(medium)
            nm.createNotificationChannel(strong)
        }
    }

    fun isDoNotDisturbActive(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = nm.currentInterruptionFilter
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    fun isRingerSilentOrVibrate(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.ringerMode != AudioManager.RINGER_MODE_NORMAL
    }

    fun scheduleReminder(context: Context, reminder: ReminderEntity) {
        val triggerMillis = reminder.triggerTimeMillis ?: return
        if (reminder.isCompleted || reminder.isDeleted) {
            cancelReminder(context, reminder.id)
            return
        }
        val now = System.currentTimeMillis()
        if (triggerMillis <= now) {
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            putExtra(EXTRA_REMINDER_ID, reminder.id)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val showIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_REMINDER_ID, reminder.id)
        }
        val showPendingIntent = PendingIntent.getActivity(
            context,
            reminder.id.toInt() + 50000,
            showIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            } else {
                val info = AlarmManager.AlarmClockInfo(triggerMillis, showPendingIntent)
                alarmManager.setAlarmClock(info, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        }
    }

    fun cancelReminder(context: Context, reminderId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE_REMINDER
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        cancelWatchPulse(context, reminderId)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(reminderId.toInt())
        FullScreenAlertActivity.stopAlertEffects(context)
    }

    fun scheduleWatchPulse(context: Context, reminderId: Long) {
        if (!AlertPreferences.isWatchContinuousPulseEnabled(context)) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reminderId.toInt() + 90000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nextPulse = System.currentTimeMillis() + 8_000L
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextPulse, pi)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextPulse, pi)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextPulse, pi)
        }
    }

    fun cancelWatchPulse(context: Context, reminderId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reminderId.toInt() + 90000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
    }

    fun computeNextTriggerMillis(currentTrigger: Long, rule: RepeatRule): Long? {
        if (rule.unit == RepeatUnit.NONE || rule.interval <= 0) return null
        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = currentTrigger }
        val origHour = cal.get(Calendar.HOUR_OF_DAY)
        val origMin = cal.get(Calendar.MINUTE)
        val origSec = cal.get(Calendar.SECOND)

        fun applyOriginalTime(target: Calendar) {
            target.set(Calendar.HOUR_OF_DAY, origHour)
            target.set(Calendar.MINUTE, origMin)
            target.set(Calendar.SECOND, origSec)
            target.set(Calendar.MILLISECOND, 0)
        }

        var safetyCounter = 0
        while (cal.timeInMillis <= now && safetyCounter < 500) {
            safetyCounter++
            when (rule.unit) {
                RepeatUnit.NONE -> return null
                RepeatUnit.MINUTE -> cal.add(Calendar.MINUTE, rule.interval)
                RepeatUnit.HOUR -> cal.add(Calendar.HOUR_OF_DAY, rule.interval)
                RepeatUnit.DAY -> cal.add(Calendar.DAY_OF_YEAR, rule.interval)
                RepeatUnit.WEEK -> {
                    val days = rule.weekDays.sorted()
                    if (days.isEmpty()) {
                        cal.add(Calendar.WEEK_OF_YEAR, rule.interval)
                    } else {
                        val currentDow = cal.get(Calendar.DAY_OF_WEEK)
                        val nextSameWeek = days.firstOrNull { it > currentDow }
                        if (nextSameWeek != null) {
                            cal.add(Calendar.DAY_OF_YEAR, nextSameWeek - currentDow)
                        } else {
                            val firstDow = days.first()
                            val daysToEndOfWeek = Calendar.SATURDAY - currentDow
                            cal.add(Calendar.DAY_OF_YEAR, daysToEndOfWeek + 1 + (rule.interval - 1) * 7 + (firstDow - 1))
                        }
                    }
                    applyOriginalTime(cal)
                }
                RepeatUnit.MONTH -> {
                    when (rule.monthlyMode) {
                        MonthlyMode.DAY_OF_MONTH -> {
                            val targetDay = cal.get(Calendar.DAY_OF_MONTH)
                            cal.add(Calendar.MONTH, rule.interval)
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            cal.set(Calendar.DAY_OF_MONTH, targetDay.coerceAtMost(maxDay))
                        }
                        MonthlyMode.NTH_WEEKDAY -> {
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val nth = ((cal.get(Calendar.DAY_OF_MONTH) - 1) / 7) + 1
                            cal.add(Calendar.MONTH, rule.interval)
                            cal.set(Calendar.DAY_OF_MONTH, 1)
                            val firstDow = cal.get(Calendar.DAY_OF_WEEK)
                            val offset = (dow - firstDow + 7) % 7
                            var targetDay = 1 + offset + (nth - 1) * 7
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            while (targetDay > maxDay) targetDay -= 7
                            cal.set(Calendar.DAY_OF_MONTH, targetDay)
                        }
                        MonthlyMode.SPECIFIC_DATES -> {
                            val dates = rule.specificMonthDates.sorted()
                            if (dates.isEmpty()) {
                                cal.add(Calendar.MONTH, rule.interval)
                            } else {
                                val curDay = cal.get(Calendar.DAY_OF_MONTH)
                                val nextSameMonth = dates.firstOrNull { it > curDay }
                                if (nextSameMonth != null) {
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, nextSameMonth.coerceAtMost(maxDay))
                                } else {
                                    cal.add(Calendar.MONTH, rule.interval)
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, dates.first().coerceAtMost(maxDay))
                                }
                            }
                        }
                    }
                    applyOriginalTime(cal)
                }
                RepeatUnit.YEAR -> {
                    when (rule.yearlyMode) {
                        YearlyMode.DATE_OF_YEAR -> {
                            val targetMonth = cal.get(Calendar.MONTH)
                            val targetDay = cal.get(Calendar.DAY_OF_MONTH)
                            cal.add(Calendar.YEAR, rule.interval)
                            cal.set(Calendar.MONTH, targetMonth)
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            cal.set(Calendar.DAY_OF_MONTH, targetDay.coerceAtMost(maxDay))
                        }
                        YearlyMode.NTH_WEEKDAY_OF_MONTH -> {
                            val targetMonth = cal.get(Calendar.MONTH)
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val nth = ((cal.get(Calendar.DAY_OF_MONTH) - 1) / 7) + 1
                            cal.add(Calendar.YEAR, rule.interval)
                            cal.set(Calendar.MONTH, targetMonth)
                            cal.set(Calendar.DAY_OF_MONTH, 1)
                            val firstDow = cal.get(Calendar.DAY_OF_WEEK)
                            val offset = (dow - firstDow + 7) % 7
                            var targetDay = 1 + offset + (nth - 1) * 7
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            while (targetDay > maxDay) targetDay -= 7
                            cal.set(Calendar.DAY_OF_MONTH, targetDay)
                        }
                        YearlyMode.SPECIFIC_MONTHS -> {
                            val targetDay = cal.get(Calendar.DAY_OF_MONTH)
                            val months = rule.yearlyMonths.sorted()
                            if (months.isEmpty()) {
                                cal.add(Calendar.YEAR, rule.interval)
                            } else {
                                val curMonth = cal.get(Calendar.MONTH)
                                val nextSameYear = months.firstOrNull { it > curMonth }
                                if (nextSameYear != null) {
                                    cal.set(Calendar.MONTH, nextSameYear)
                                } else {
                                    cal.add(Calendar.YEAR, rule.interval)
                                    cal.set(Calendar.MONTH, months.first())
                                }
                                val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                cal.set(Calendar.DAY_OF_MONTH, targetDay.coerceAtMost(maxDay))
                            }
                        }
                    }
                    applyOriginalTime(cal)
                }
            }
        }

        val nextMillis = cal.timeInMillis
        if (nextMillis <= now) return null
        if (rule.durationType == RepeatDurationType.UNTIL && rule.untilDateMillis != null && nextMillis > rule.untilDateMillis) {
            return null
        }
        return nextMillis
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        if (reminderId <= 0L) return

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (intent.action) {
            AlarmScheduler.ACTION_DISMISS -> {
                AlarmScheduler.cancelWatchPulse(context, reminderId)
                nm.cancel(reminderId.toInt())
                FullScreenAlertActivity.stopAlertEffects(context)
                return
            }
            AlarmScheduler.ACTION_SNOOZE -> {
                AlarmScheduler.cancelWatchPulse(context, reminderId)
                nm.cancel(reminderId.toInt())
                FullScreenAlertActivity.stopAlertEffects(context)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = ReminderDatabase.getInstance(context)
                        val reminder = db.reminderDao().getReminderById(reminderId)
                        if (reminder != null && !reminder.isCompleted && !reminder.isDeleted) {
                            val snoozeTime = System.currentTimeMillis() + 10 * 60 * 1000L
                            val updated = reminder.copy(triggerTimeMillis = snoozeTime)
                            db.reminderDao().updateReminder(updated)
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
                return
            }
            AlarmScheduler.ACTION_WATCH_PULSE -> {
                if (AlarmScheduler.isDoNotDisturbActive(context)) {
                    AlarmScheduler.cancelWatchPulse(context, reminderId)
                    return
                }
                val isStillActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    nm.activeNotifications.any { it.id == reminderId.toInt() }
                } else {
                    true
                }
                if (!isStillActive) {
                    AlarmScheduler.cancelWatchPulse(context, reminderId)
                    FullScreenAlertActivity.stopAlertEffects(context)
                    return
                }
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = ReminderDatabase.getInstance(context)
                        val reminder = db.reminderDao().getReminderById(reminderId)
                        if (reminder != null && !reminder.isCompleted && !reminder.isDeleted) {
                            postReminderNotification(context, reminder, isPulseRealert = true)
                            AlarmScheduler.scheduleWatchPulse(context, reminderId)
                        } else {
                            AlarmScheduler.cancelWatchPulse(context, reminderId)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
                return
            }
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = ReminderDatabase.getInstance(context)
                val dao = db.reminderDao()
                val converters = Converters()
                val reminder = dao.getReminderById(reminderId) ?: return@launch
                if (reminder.isCompleted || reminder.isDeleted) return@launch

                AlarmScheduler.createNotificationChannels(context)
                val strength = AlertStrength.fromName(reminder.alertStrength)
                val dndActive = AlarmScheduler.isDoNotDisturbActive(context)
                val silentOrVibrate = AlarmScheduler.isRingerSilentOrVibrate(context)

                postReminderNotification(context, reminder, isPulseRealert = false)

                if (strength == AlertStrength.STRONG && !dndActive) {
                    AlarmScheduler.scheduleWatchPulse(context, reminder.id)
                    if (!silentOrVibrate) {
                        FullScreenAlertActivity.startAlertEffects(context.applicationContext, reminder.id)
                    }
                    val fullIntent = Intent(context, FullScreenAlertActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                    }
                    try {
                        context.startActivity(fullIntent)
                    } catch (_: Exception) {
                    }
                }

                val rule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
                val baseTime = reminder.triggerTimeMillis ?: System.currentTimeMillis()
                val nextTrigger = AlarmScheduler.computeNextTriggerMillis(baseTime, rule)
                if (nextTrigger != null) {
                    val updated = reminder.copy(triggerTimeMillis = nextTrigger)
                    dao.updateReminder(updated)
                    AlarmScheduler.scheduleReminder(context, updated)
                }
                ReminderWidgetProvider.updateAllWidgets(context)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postReminderNotification(
        context: Context,
        reminder: ReminderEntity,
        isPulseRealert: Boolean
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val strength = AlertStrength.fromName(reminder.alertStrength)
        val dndActive = AlarmScheduler.isDoNotDisturbActive(context)

        val channelId = when (strength) {
            AlertStrength.LIGHT -> AlarmScheduler.CHANNEL_LIGHT
            AlertStrength.MEDIUM -> AlarmScheduler.CHANNEL_MEDIUM
            AlertStrength.STRONG -> AlarmScheduler.CHANNEL_STRONG
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val openPending = PendingIntent.getActivity(
            context,
            reminder.id.toInt() + 1000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_DISMISS
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt() + 2000,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_SNOOZE
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt() + 3000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(reminder.title.ifBlank { "Reminder" })
            .setContentText(reminder.placeName ?: "Tap to view reminder")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(
                if (strength == AlertStrength.LIGHT) NotificationCompat.PRIORITY_DEFAULT
                else NotificationCompat.PRIORITY_MAX
            )
            .setContentIntent(openPending)
            .setDeleteIntent(dismissPending)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setSilent(dndActive)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss", dismissPending)
            .addAction(android.R.drawable.ic_popup_sync, "Snooze 10m", snoozePending)

        if (strength == AlertStrength.STRONG && !dndActive && !isPulseRealert) {
            val fullIntent = Intent(context, FullScreenAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
            }
            val fullPending = PendingIntent.getActivity(
                context,
                reminder.id.toInt() + 4000,
                fullIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setFullScreenIntent(fullPending, true)
        }

        nm.notify(reminder.id.toInt(), builder.build())
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = ReminderDatabase.getInstance(context)
                    val list = db.reminderDao().getAllScheduledRemindersSync()
                    val now = System.currentTimeMillis()
                    list.filter { !it.isCompleted && !it.isDeleted && (it.triggerTimeMillis ?: 0L) > now }
                        .forEach { AlarmScheduler.scheduleReminder(context, it) }
                    ReminderWidgetProvider.updateAllWidgets(context)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}

class FullScreenAlertActivity : ComponentActivity() {

    companion object {
        private var activePlayer: MediaPlayer? = null
        private var activeVibrator: Vibrator? = null
        private var activeReminderId: Long = -1L
        private val watchdogHandler = Handler(Looper.getMainLooper())
        private var watchdogRunnable: Runnable? = null

        fun startAlertEffects(context: Context, reminderId: Long) {
            stopAlertEffects(context)
            if (AlarmScheduler.isDoNotDisturbActive(context)) return
            if (AlarmScheduler.isRingerSilentOrVibrate(context)) return

            activeReminderId = reminderId

            val soundUri = AlertPreferences.getRingtoneUri(context)
            if (soundUri != null) {
                try {
                    val player = MediaPlayer().apply {
                        setDataSource(context, soundUri)
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        isLooping = true
                        prepare()
                        start()
                    }
                    activePlayer = player
                } catch (_: Exception) {
                    try {
                        val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        if (fallbackUri != null) {
                            val fallbackPlayer = MediaPlayer().apply {
                                setDataSource(context, fallbackUri)
                                setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ALARM)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                        .build()
                                )
                                isLooping = true
                                prepare()
                                start()
                            }
                            activePlayer = fallbackPlayer
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            val vibOption = AlertPreferences.getVibrationPattern(context)
            if (vibOption != VibrationPatternOption.NONE) {
                try {
                    val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                        vm.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                    }
                    activeVibrator = vib
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vib.vibrate(VibrationEffect.createWaveform(vibOption.timings, 0))
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(vibOption.timings, 0)
                    }
                } catch (_: Exception) {
                }
            }

            val startedAt = System.currentTimeMillis()
            val runnable = object : Runnable {
                override fun run() {
                    if (System.currentTimeMillis() - startedAt > 60_000L) {
                        stopAlertEffects(context)
                        return
                    }
                    if (reminderId > 0L && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        val exists = nm.activeNotifications.any { it.id == reminderId.toInt() }
                        if (!exists) {
                            stopAlertEffects(context)
                            return
                        }
                    }
                    watchdogHandler.postDelayed(this, 2_000L)
                }
            }
            watchdogRunnable = runnable
            watchdogHandler.postDelayed(runnable, 2_500L)
        }

        fun stopAlertEffects(context: Context? = null) {
            watchdogRunnable?.let { watchdogHandler.removeCallbacks(it) }
            watchdogRunnable = null
            activeReminderId = -1L

            try {
                activePlayer?.let {
                    if (it.isPlaying) it.stop()
                    it.release()
                }
            } catch (_: Exception) {
            }
            activePlayer = null

            try {
                activeVibrator?.cancel()
            } catch (_: Exception) {
            }
            activeVibrator = null

            if (context != null) {
                try {
                    val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                        vm.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                    }
                    vib.cancel()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)

        setContent {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color(0xFF121212)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Spacer(modifier = Modifier.height(24.dp))

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .background(Color(0xFF2962FF), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(24.dp))

                        Text(
                            text = "Reminder",
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        val timeStr = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())
                        Text(
                            text = timeStr,
                            color = Color(0xFFB0BEC5),
                            fontSize = 18.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val snoozeIntent = Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                    action = AlarmScheduler.ACTION_SNOOZE
                                    putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                }
                                sendBroadcast(snoozeIntent)
                                stopAlertEffects(this@FullScreenAlertActivity)
                                finish()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            shape = RoundedCornerShape(28.dp)
                        ) {
                            Text("Snooze 10m", color = Color.White, fontSize = 16.sp)
                        }

                        Button(
                            onClick = {
                                val dismissIntent = Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                    action = AlarmScheduler.ACTION_DISMISS
                                    putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                }
                                sendBroadcast(dismissIntent)
                                stopAlertEffects(this@FullScreenAlertActivity)
                                finish()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(56.dp),
                            shape = RoundedCornerShape(28.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2962FF))
                        ) {
                            Text("Dismiss", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        stopAlertEffects(this)
        super.onDestroy()
    }
}
