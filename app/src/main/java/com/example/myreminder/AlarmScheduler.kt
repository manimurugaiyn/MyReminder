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

enum class VibrationPatternOption(
    val id: String,
    val label: String,
    val timings: LongArray
) {
    STANDARD("STANDARD", "Standard Pulse", longArrayOf(0, 500, 400, 500)),
    HEARTBEAT("HEARTBEAT", "Heartbeat", longArrayOf(0, 200, 150, 200, 600)),
    LONG_URGENT("LONG_URGENT", "Long Urgent", longArrayOf(0, 900, 300, 900)),
    RAPID_BUZZ("RAPID_BUZZ", "Rapid Buzz", longArrayOf(0, 150, 120, 150, 120, 150, 400)),
    NONE("NONE", "No Vibration", longArrayOf(0));

    companion object {
        fun fromId(id: String?): VibrationPatternOption {
            return entries.firstOrNull { it.id == id } ?: STANDARD
        }
    }
}

object AlertPreferences {
    private const val PREFS_NAME = "myreminder_alert_prefs"
    private const val KEY_RINGTONE_URI = "ringtone_uri"
    private const val KEY_RINGTONE_SILENT = "ringtone_silent"
    private const val KEY_VIBRATION_PATTERN = "vibration_pattern"
    private const val KEY_WATCH_CONTINUOUS = "watch_continuous_pulse"
    private const val KEY_COMPLETED_RETENTION_DAYS = "completed_retention_days"
    private const val KEY_DELETED_RETENTION_DAYS = "deleted_retention_days"

    fun isRingtoneSilent(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_RINGTONE_SILENT, false)
    }

    fun getRingtoneUri(context: Context): Uri? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_RINGTONE_SILENT, false)) return null
        val saved = prefs.getString(KEY_RINGTONE_URI, null)
        if (!saved.isNullOrBlank()) {
            return Uri.parse(saved)
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }

    fun setRingtoneUri(context: Context, uri: Uri?) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (uri == null) {
                putBoolean(KEY_RINGTONE_SILENT, true)
                remove(KEY_RINGTONE_URI)
            } else {
                putBoolean(KEY_RINGTONE_SILENT, false)
                putString(KEY_RINGTONE_URI, uri.toString())
            }
            apply()
        }
    }

    fun getRingtoneTitle(context: Context): String {
        if (isRingtoneSilent(context)) return "Silent"
        val uri = getRingtoneUri(context) ?: return "Default Alarm"
        return try {
            val ringtone = RingtoneManager.getRingtone(context, uri)
            ringtone?.getTitle(context)?.takeIf { it.isNotBlank() } ?: "Custom Ringtone"
        } catch (_: Exception) {
            "Default Alarm"
        }
    }

    fun getVibrationPattern(context: Context): VibrationPatternOption {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return VibrationPatternOption.fromId(prefs.getString(KEY_VIBRATION_PATTERN, null))
    }

    fun setVibrationPattern(context: Context, option: VibrationPatternOption) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_VIBRATION_PATTERN, option.id).apply()
    }

    fun isWatchContinuousPulseEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_WATCH_CONTINUOUS, false)
    }

    fun setWatchContinuousPulseEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_WATCH_CONTINUOUS, enabled).apply()
    }

    fun getCompletedRetentionDays(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_COMPLETED_RETENTION_DAYS, 30)
    }

    fun setCompletedRetentionDays(context: Context, days: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_COMPLETED_RETENTION_DAYS, days).apply()
    }

    fun getDeletedRetentionDays(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_DELETED_RETENTION_DAYS, 30)
    }

    fun setDeletedRetentionDays(context: Context, days: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_DELETED_RETENTION_DAYS, days).apply()
    }
}

object AlarmScheduler {
    const val CHANNEL_LIGHT = "reminder_light_v9"
    const val CHANNEL_MEDIUM = "reminder_medium_v9"
    const val CHANNEL_STRONG = "reminder_strong_v9"

    const val ACTION_TRIGGER = "com.example.myreminder.ACTION_TRIGGER"
    const val ACTION_DISMISS = "com.example.myreminder.ACTION_DISMISS"
    const val ACTION_SNOOZE = "com.example.myreminder.ACTION_SNOOZE"
    const val ACTION_WATCH_PULSE = "com.example.myreminder.ACTION_WATCH_PULSE"
    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_PULSE_COUNT = "extra_pulse_count"

    private const val WATCH_PULSE_INTERVAL_MS = 8_000L
    private const val MAX_WATCH_PULSES = 22

    fun isDoNotDisturbActive(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = nm.currentInterruptionFilter
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    fun isPhoneMutedOrVibrateOnly(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.ringerMode != AudioManager.RINGER_MODE_NORMAL
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val soundUri = AlertPreferences.getRingtoneUri(context)
            val vibOption = AlertPreferences.getVibrationPattern(context)

            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val lightChannel = NotificationChannel(
                CHANNEL_LIGHT,
                "Light Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Gentle reminder alerts"
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption != VibrationPatternOption.NONE) {
                    vibrationPattern = vibOption.timings
                }
                setBypassDnd(false)
                setSound(soundUri, audioAttrs)
            }

            val mediumChannel = NotificationChannel(
                CHANNEL_MEDIUM,
                "Medium Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Standard high-priority reminders"
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption != VibrationPatternOption.NONE) {
                    vibrationPattern = vibOption.timings
                }
                setBypassDnd(false)
                setSound(soundUri, audioAttrs)
            }

            val strongChannel = NotificationChannel(
                CHANNEL_STRONG,
                "Strong Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Loud continuous reminders for phone & watch"
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption != VibrationPatternOption.NONE) {
                    vibrationPattern = vibOption.timings
                }
                setBypassDnd(false)
                setSound(soundUri, audioAttrs)
            }

            nm.createNotificationChannels(listOf(lightChannel, mediumChannel, strongChannel))
        }
    }

    fun scheduleReminder(context: Context, reminder: ReminderEntity) {
        val triggerTime = reminder.triggerTimeMillis ?: return
        if (reminder.isCompleted || reminder.isDeleted) return

        val now = System.currentTimeMillis()
        if (triggerTime <= now) {
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER
            putExtra(EXTRA_REMINDER_ID, reminder.id)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val strength = AlertStrength.fromName(reminder.alertStrength)
        if (strength == AlertStrength.STRONG) {
            val showIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_REMINDER_ID, reminder.id)
            }
            val showPending = PendingIntent.getActivity(
                context,
                reminder.id.toInt() + 10000,
                showIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val clockInfo = AlarmManager.AlarmClockInfo(triggerTime, showPending)
            alarmManager.setAlarmClock(clockInfo, pendingIntent)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
            }
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerTime, pendingIntent)
        }
    }

    fun scheduleWatchPulse(context: Context, reminderId: Long, nextPulseCount: Int) {
        if (!AlertPreferences.isWatchContinuousPulseEnabled(context)) return
        if (nextPulseCount > MAX_WATCH_PULSES) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_PULSE_COUNT, nextPulseCount)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.toInt() + 60000,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextAt = System.currentTimeMillis() + WATCH_PULSE_INTERVAL_MS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pendingIntent)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pendingIntent)
        }
    }

    fun cancelWatchPulse(context: Context, reminderId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.toInt() + 60000,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    fun cancelReminder(context: Context, reminderId: Long) {
        cancelWatchPulse(context, reminderId)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(reminderId.toInt())
        FullScreenAlertActivity.stopAlertEffects(context)
    }

    fun computeNextTriggerMillis(currentTriggerMillis: Long, rule: RepeatRule): Long? {
        if (rule.unit == RepeatUnit.NONE) return null

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance().apply { timeInMillis = currentTriggerMillis }
        val interval = rule.interval.coerceAtLeast(1)
        val targetHour = cal.get(Calendar.HOUR_OF_DAY)
        val targetMinute = cal.get(Calendar.MINUTE)
        val targetSecond = cal.get(Calendar.SECOND)

        fun applyTime(c: Calendar) {
            c.set(Calendar.HOUR_OF_DAY, targetHour)
            c.set(Calendar.MINUTE, targetMinute)
            c.set(Calendar.SECOND, targetSecond)
            c.set(Calendar.MILLISECOND, 0)
        }

        var nextMillis: Long? = null
        var safetySteps = 0

        while ((nextMillis == null || nextMillis <= now) && safetySteps < 500) {
            safetySteps++
            when (rule.unit) {
                RepeatUnit.NONE -> return null
                RepeatUnit.MINUTE -> cal.add(Calendar.MINUTE, interval)
                RepeatUnit.HOUR -> cal.add(Calendar.HOUR_OF_DAY, interval)
                RepeatUnit.DAY -> cal.add(Calendar.DAY_OF_YEAR, interval)
                RepeatUnit.WEEK -> {
                    if (rule.weekDays.isEmpty()) {
                        cal.add(Calendar.WEEK_OF_YEAR, interval)
                    } else {
                        var found = false
                        for (i in 1..28) {
                            cal.add(Calendar.DAY_OF_YEAR, 1)
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            if (rule.weekDays.contains(dow)) {
                                found = true
                                break
                            }
                        }
                        if (!found) cal.add(Calendar.WEEK_OF_YEAR, interval)
                    }
                }
                RepeatUnit.MONTH -> {
                    when (rule.monthlyMode) {
                        MonthlyMode.DAY_OF_MONTH -> {
                            val origDay = cal.get(Calendar.DAY_OF_MONTH)
                            cal.add(Calendar.MONTH, interval)
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            cal.set(Calendar.DAY_OF_MONTH, origDay.coerceAtMost(maxDay))
                        }
                        MonthlyMode.NTH_WEEKDAY -> {
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val weekOfMonth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
                            cal.add(Calendar.MONTH, interval)
                            cal.set(Calendar.DAY_OF_MONTH, 1)
                            var matches = 0
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            for (d in 1..maxDay) {
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                if (cal.get(Calendar.DAY_OF_WEEK) == dow) {
                                    matches++
                                    if (matches == weekOfMonth) break
                                }
                            }
                        }
                        MonthlyMode.SPECIFIC_DATES -> {
                            val dates = rule.monthlyDates.sorted()
                            if (dates.isEmpty()) {
                                cal.add(Calendar.MONTH, interval)
                            } else {
                                val currentDay = cal.get(Calendar.DAY_OF_MONTH)
                                val nextInMonth = dates.firstOrNull { it > currentDay }
                                if (nextInMonth != null) {
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, nextInMonth.coerceAtMost(maxDay))
                                } else {
                                    cal.add(Calendar.MONTH, interval)
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, dates.first().coerceAtMost(maxDay))
                                }
                            }
                        }
                    }
                }
                RepeatUnit.YEAR -> {
                    when (rule.yearlyMode) {
                        YearlyMode.DATE_OF_YEAR -> {
                            val origMonth = cal.get(Calendar.MONTH)
                            val origDay = cal.get(Calendar.DAY_OF_MONTH)
                            cal.add(Calendar.YEAR, interval)
                            cal.set(Calendar.MONTH, origMonth)
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            cal.set(Calendar.DAY_OF_MONTH, origDay.coerceAtMost(maxDay))
                            applyTime(cal)
                        }
                        YearlyMode.NTH_WEEKDAY_OF_MONTH -> {
                            val origMonth = cal.get(Calendar.MONTH)
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val weekOfMonth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
                            cal.add(Calendar.YEAR, interval)
                            cal.set(Calendar.MONTH, origMonth)
                            cal.set(Calendar.DAY_OF_MONTH, 1)
                            var matches = 0
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            for (d in 1..maxDay) {
                                cal.set(Calendar.DAY_OF_MONTH, d)
                                if (cal.get(Calendar.DAY_OF_WEEK) == dow) {
                                    matches++
                                    if (matches == weekOfMonth) break
                                }
                            }
                            applyTime(cal)
                        }
                        YearlyMode.SPECIFIC_MONTHS -> {
                            val months = rule.yearlyMonths.sorted()
                            val origDay = cal.get(Calendar.DAY_OF_MONTH)
                            if (months.isEmpty()) {
                                cal.add(Calendar.YEAR, interval)
                            } else {
                                val currentMonth = cal.get(Calendar.MONTH)
                                val nextInYear = months.firstOrNull { it > currentMonth }
                                if (nextInYear != null) {
                                    cal.set(Calendar.DAY_OF_MONTH, 1)
                                    cal.set(Calendar.MONTH, nextInYear)
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, origDay.coerceAtMost(maxDay))
                                } else {
                                    cal.add(Calendar.YEAR, interval)
                                    cal.set(Calendar.DAY_OF_MONTH, 1)
                                    cal.set(Calendar.MONTH, months.first())
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, origDay.coerceAtMost(maxDay))
                                }
                            }
                            applyTime(cal)
                        }
                    }
                }
            }
            nextMillis = cal.timeInMillis
        }

        if (nextMillis == null || nextMillis <= now) return null

        if (rule.durationType == RepeatDurationType.UNTIL && rule.untilDateMillis != null) {
            if (nextMillis > rule.untilDateMillis) return null
        }

        return nextMillis
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        if (reminderId == -1L) return

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        when (action) {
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
                val snoozeAt = System.currentTimeMillis() + 10 * 60 * 1000L
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = ReminderDatabase.getInstance(context)
                        val reminder = db.reminderDao().getReminderById(reminderId)
                        if (reminder != null && !reminder.isCompleted && !reminder.isDeleted) {
                            val updated = reminder.copy(triggerTimeMillis = snoozeAt)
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
                val pulseCount = intent.getIntExtra(AlarmScheduler.EXTRA_PULSE_COUNT, 1)
                val isStillActive = nm.activeNotifications.any { it.id == reminderId.toInt() }
                if (!isStillActive || AlarmScheduler.isDoNotDisturbActive(context)) {
                    AlarmScheduler.cancelWatchPulse(context, reminderId)
                    return
                }
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = ReminderDatabase.getInstance(context)
                        val reminder = db.reminderDao().getReminderById(reminderId)
                        if (reminder != null && !reminder.isCompleted && !reminder.isDeleted) {
                            postReminderNotification(context, reminder, isWatchPulse = true)
                            AlarmScheduler.scheduleWatchPulse(context, reminderId, pulseCount + 1)
                        } else {
                            AlarmScheduler.cancelWatchPulse(context, reminderId)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
                return
            }

            AlarmScheduler.ACTION_TRIGGER -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = ReminderDatabase.getInstance(context)
                        val converters = Converters()
                        val reminder = db.reminderDao().getReminderById(reminderId) ?: return@launch
                        if (reminder.isCompleted || reminder.isDeleted) return@launch

                        val dndActive = AlertPreferences.isRingtoneSilent(context) ||
                                AlarmScheduler.isDoNotDisturbActive(context)

                        postReminderNotification(context, reminder, isWatchPulse = false)

                        val strength = AlertStrength.fromName(reminder.alertStrength)
                        if (strength == AlertStrength.STRONG && !dndActive) {
                            FullScreenAlertActivity.startAlertEffects(context.applicationContext, reminder.id)
                            val fullScreenIntent = Intent(context, FullScreenAlertActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                            }
                            try {
                                context.startActivity(fullScreenIntent)
                            } catch (_: Exception) {
                            }

                            if (AlertPreferences.isWatchContinuousPulseEnabled(context)) {
                                AlarmScheduler.scheduleWatchPulse(context, reminder.id, 1)
                            }
                        }

                        val rule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
                        val baseTime = reminder.triggerTimeMillis ?: System.currentTimeMillis()
                        val nextTime = AlarmScheduler.computeNextTriggerMillis(baseTime, rule)
                        if (nextTime != null) {
                            val nextReminder = reminder.copy(triggerTimeMillis = nextTime)
                            db.reminderDao().updateReminder(nextReminder)
                            AlarmScheduler.scheduleReminder(context, nextReminder)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private fun postReminderNotification(
        context: Context,
        reminder: ReminderEntity,
        isWatchPulse: Boolean
    ) {
        AlarmScheduler.createNotificationChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val strength = AlertStrength.fromName(reminder.alertStrength)
        val channelId = when (strength) {
            AlertStrength.LIGHT -> AlarmScheduler.CHANNEL_LIGHT
            AlertStrength.MEDIUM -> AlarmScheduler.CHANNEL_MEDIUM
            AlertStrength.STRONG -> AlarmScheduler.CHANNEL_STRONG
        }

        val dndActive = AlarmScheduler.isDoNotDisturbActive(context)
        val soundUri = AlertPreferences.getRingtoneUri(context)
        val vibOption = AlertPreferences.getVibrationPattern(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val openPending = PendingIntent.getActivity(
            context,
            reminder.id.toInt() + 20000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_DISMISS
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt() + 30000,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmScheduler.ACTION_SNOOZE
            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt() + 40000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = buildString {
            append(reminder.placeName?.takeIf { it.isNotBlank() } ?: "Reminder alert")
            if (isWatchPulse) append(" • Tap Dismiss or Snooze")
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(reminder.title.ifBlank { "MyReminder" })
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(
                if (strength == AlertStrength.LIGHT) NotificationCompat.PRIORITY_DEFAULT
                else NotificationCompat.PRIORITY_MAX
            )
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(openPending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss", dismissPending)
            .addAction(android.R.drawable.ic_popup_sync, "Snooze 10m", snoozePending)

        if (dndActive || soundUri == null) {
            builder.setSilent(true)
        } else {
            builder.setSound(soundUri)
            if (vibOption != VibrationPatternOption.NONE) {
                builder.setVibrate(vibOption.timings)
            }
        }

        if (strength == AlertStrength.STRONG && !dndActive && !isWatchPulse) {
            val fullScreenIntent = Intent(context, FullScreenAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
            }
            val fullScreenPending = PendingIntent.getActivity(
                context,
                reminder.id.toInt() + 50000,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setFullScreenIntent(fullScreenPending, true)
        }

        val notification = builder.build()
        if (strength == AlertStrength.STRONG && !dndActive) {
            notification.flags = notification.flags or NotificationCompat.FLAG_INSISTENT
        }

        nm.notify(reminder.id.toInt(), notification)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = ReminderDatabase.getInstance(context)
                    val upcoming = db.reminderDao().getScheduledRemindersSync()
                    val now = System.currentTimeMillis()
                    upcoming.forEach { reminder ->
                        if (reminder.triggerTimeMillis != null && reminder.triggerTimeMillis > now) {
                            AlarmScheduler.scheduleReminder(context, reminder)
                        }
                    }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}

class FullScreenAlertActivity : ComponentActivity() {

    companion object {
        private var mediaPlayer: MediaPlayer? = null
        private var activeVibrator: Vibrator? = null
        private var activeReminderId: Long = -1L
        private val watchdogHandler = Handler(Looper.getMainLooper())
        private var watchdogRunnable: Runnable? = null

        fun startAlertEffects(context: Context, reminderId: Long) {
            val appCtx = context.applicationContext
            stopAlertEffects(appCtx)

            if (AlarmScheduler.isDoNotDisturbActive(appCtx)) return

            activeReminderId = reminderId
            val mutedOrVibrateOnly = AlarmScheduler.isPhoneMutedOrVibrateOnly(appCtx)
            val soundUri = AlertPreferences.getRingtoneUri(appCtx)
            val vibOption = AlertPreferences.getVibrationPattern(appCtx)

            if (!mutedOrVibrateOnly && soundUri != null) {
                try {
                    val player = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(appCtx, soundUri)
                        isLooping = true
                        prepare()
                        start()
                    }
                    mediaPlayer = player
                } catch (_: Exception) {
                    try {
                        val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        if (fallbackUri != null) {
                            val fallbackPlayer = MediaPlayer().apply {
                                setAudioAttributes(
                                    AudioAttributes.Builder()
                                        .setUsage(AudioAttributes.USAGE_ALARM)
                                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                        .build()
                                )
                                setDataSource(appCtx, fallbackUri)
                                isLooping = true
                                prepare()
                                start()
                            }
                            mediaPlayer = fallbackPlayer
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            if (vibOption != VibrationPatternOption.NONE) {
                try {
                    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                        vm.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        appCtx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                    }
                    activeVibrator = vibrator
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createWaveform(vibOption.timings, 0))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(vibOption.timings, 0)
                    }
                } catch (_: Exception) {
                }
            }

            val startTime = System.currentTimeMillis()
            val checkRunnable = object : Runnable {
                override fun run() {
                    val elapsed = System.currentTimeMillis() - startTime
                    if (elapsed >= 60_000L) {
                        stopAlertEffects(appCtx)
                        return
                    }
                    if (activeReminderId > 0L) {
                        val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        val stillShowing = nm.activeNotifications.any { it.id == activeReminderId.toInt() }
                        if (!stillShowing) {
                            stopAlertEffects(appCtx)
                            return
                        }
                    }
                    watchdogHandler.postDelayed(this, 2_000L)
                }
            }
            watchdogRunnable = checkRunnable
            watchdogHandler.postDelayed(checkRunnable, 2_500L)
        }

        fun stopAlertEffects(context: Context? = null) {
            watchdogRunnable?.let { watchdogHandler.removeCallbacks(it) }
            watchdogRunnable = null
            activeReminderId = -1L

            try {
                mediaPlayer?.let {
                    if (it.isPlaying) it.stop()
                    it.release()
                }
            } catch (_: Exception) {
            }
            mediaPlayer = null

            try {
                activeVibrator?.cancel()
            } catch (_: Exception) {
            }
            activeVibrator = null

            if (context != null) {
                try {
                    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                        vm.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                    }
                    vibrator.cancel()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)

        CoroutineScope(Dispatchers.Main).launch {
            val reminder = if (reminderId != -1L) {
                ReminderDatabase.getInstance(this@FullScreenAlertActivity).reminderDao().getReminderById(reminderId)
            } else null

            val title = reminder?.title?.ifBlank { "Reminder" } ?: "Reminder"
            val timeStr = reminder?.triggerTimeMillis?.let {
                SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault()).format(Date(it))
            } ?: "Now"

            setContent {
                MaterialTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF101828))
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = Color(0xFF4F8BFF),
                                modifier = Modifier.size(64.dp)
                            )
                            Text(
                                text = "REMINDER ALERT",
                                color = Color(0xFF98A2B3),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.5.sp
                            )
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = timeStr,
                                color = Color(0xFFD0D5DD),
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        stopAlertEffects(this@FullScreenAlertActivity)
                                        val snoozeIntent = Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                            action = AlarmScheduler.ACTION_SNOOZE
                                            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                        }
                                        sendBroadcast(snoozeIntent)
                                        finish()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(54.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                                ) {
                                    Text("Snooze 10m", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Button(
                                    onClick = {
                                        stopAlertEffects(this@FullScreenAlertActivity)
                                        val dismissIntent = Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                            action = AlarmScheduler.ACTION_DISMISS
                                            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                        }
                                        sendBroadcast(dismissIntent)
                                        finish()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(54.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2962FF))
                                ) {
                                    Text("Dismiss", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
