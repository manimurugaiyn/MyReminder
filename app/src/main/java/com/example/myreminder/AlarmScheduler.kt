package com.example.myreminder

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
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
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class VibrationPatternOption(val label: String, val pattern: LongArray) {
    STANDARD("Standard Pulse", longArrayOf(0, 600, 400, 600, 400)),
    HEARTBEAT("Heartbeat", longArrayOf(0, 200, 150, 200, 700)),
    LONG_URGENT("Long Urgent", longArrayOf(0, 1200, 400, 1200, 400)),
    RAPID("Rapid Buzz", longArrayOf(0, 250, 150, 250, 150, 250, 500)),
    NONE("No Vibration", longArrayOf());

    companion object {
        fun fromName(name: String?): VibrationPatternOption {
            return entries.firstOrNull { it.name == name } ?: STANDARD
        }
    }
}

object AlertPreferences {
    private const val PREFS_NAME = "myreminder_alert_prefs"
    private const val KEY_RINGTONE_URI = "ringtone_uri"
    private const val KEY_VIBRATION_PATTERN = "vibration_pattern"
    private const val KEY_COMPLETED_RETENTION_DAYS = "completed_retention_days"
    private const val KEY_DELETED_RETENTION_DAYS = "deleted_retention_days"
    private const val KEY_WATCH_CONTINUOUS_PULSE = "watch_continuous_pulse"

    fun getRingtoneUri(context: Context): Uri? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_RINGTONE_URI, null)
        return when {
            saved == "" -> null
            !saved.isNullOrBlank() -> Uri.parse(saved)
            else -> RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
    }

    fun getRingtoneTitle(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_RINGTONE_URI, null)
        if (saved == "") return "Silent (None)"
        val uri = getRingtoneUri(context) ?: return "Default Alarm"
        return try {
            val ringtone = RingtoneManager.getRingtone(context, uri)
            val title = ringtone?.getTitle(context)
            if (!title.isNullOrBlank()) title else "Default Alarm"
        } catch (_: Exception) {
            "Default Alarm"
        }
    }

    fun setRingtoneUri(context: Context, uri: Uri?) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_RINGTONE_URI, uri?.toString() ?: "").apply()
    }

    fun getVibrationPattern(context: Context): VibrationPatternOption {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return VibrationPatternOption.fromName(prefs.getString(KEY_VIBRATION_PATTERN, null))
    }

    fun setVibrationPattern(context: Context, option: VibrationPatternOption) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_VIBRATION_PATTERN, option.name).apply()
    }

    fun isWatchContinuousPulseEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_WATCH_CONTINUOUS_PULSE, true)
    }

    fun setWatchContinuousPulseEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_WATCH_CONTINUOUS_PULSE, enabled).apply()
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

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_IS_WATCH_PULSE = "extra_is_watch_pulse"
    const val ACTION_DISMISS = "com.example.myreminder.ACTION_DISMISS"
    const val ACTION_SNOOZE = "com.example.myreminder.ACTION_SNOOZE"
    const val ACTION_WATCH_PULSE = "com.example.myreminder.ACTION_WATCH_PULSE"

    private const val WATCH_PULSE_INTERVAL_MS = 8_000L
    private const val WATCH_PULSE_MAX_DURATION_MS = 5 * 60 * 1000L // 5 min safety cap

    fun isDoNotDisturbActive(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = nm.currentInterruptionFilter
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    fun scheduleWatchPulseAlarm(context: Context, reminderId: Long, startedAtMillis: Long) {
        if (!AlertPreferences.isWatchContinuousPulseEnabled(context)) return
        if (isDoNotDisturbActive(context)) return
        if (System.currentTimeMillis() - startedAtMillis > WATCH_PULSE_MAX_DURATION_MS) {
            cancelWatchPulseAlarm(context, reminderId)
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra("startedAtMillis", startedAtMillis)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            (reminderId + 50000).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val nextPulse = System.currentTimeMillis() + WATCH_PULSE_INTERVAL_MS
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextPulse, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextPulse, pendingIntent)
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextPulse, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, nextPulse, pendingIntent)
        }
    }

    fun cancelWatchPulseAlarm(context: Context, reminderId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            (reminderId + 50000).toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val notifSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val chosenRingtone = AlertPreferences.getRingtoneUri(context)
            val vibOption = AlertPreferences.getVibrationPattern(context)

            val notifAudio = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val alarmAudio = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val lightChannel = NotificationChannel(
                CHANNEL_LIGHT,
                "Light Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Standard reminder notification"
                setSound(notifSound, notifAudio)
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption.pattern.isNotEmpty()) vibrationPattern = vibOption.pattern
                setBypassDnd(false)
            }

            val mediumChannel = NotificationChannel(
                CHANNEL_MEDIUM,
                "Medium Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen reminder with sound"
                setSound(chosenRingtone, alarmAudio)
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption.pattern.isNotEmpty()) vibrationPattern = vibOption.pattern
                setBypassDnd(false)
            }

            val strongChannel = NotificationChannel(
                CHANNEL_STRONG,
                "Strong Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen alarm reminder (respects DND)"
                setSound(chosenRingtone, alarmAudio)
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption.pattern.isNotEmpty()) vibrationPattern = vibOption.pattern
                setBypassDnd(false)
            }

            nm.createNotificationChannel(lightChannel)
            nm.createNotificationChannel(mediumChannel)
            nm.createNotificationChannel(strongChannel)
        }
    }

    fun scheduleReminder(context: Context, reminder: ReminderEntity) {
        val triggerTime = reminder.triggerTimeMillis ?: return
        if (reminder.isCompleted || reminder.isDeleted) {
            cancelReminder(context, reminder.id)
            return
        }

        val now = System.currentTimeMillis()
        if (triggerTime <= now - 15_000L) {
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(EXTRA_REMINDER_ID, reminder.id)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val fireAt = maxOf(triggerTime, now + 1_000L)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pendingIntent)
                }
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, fireAt, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, fireAt, pendingIntent)
        }
    }

    fun cancelReminder(context: Context, reminderId: Long) {
        cancelWatchPulseAlarm(context, reminderId)
        FullScreenAlertActivity.stopAlertEffects(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminderId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(reminderId.toInt())
    }

    fun computeNextTriggerMillis(currentMillis: Long, rule: RepeatRule): Long? {
        if (rule.unit == RepeatUnit.NONE) return null

        val now = System.currentTimeMillis()
        var candidateMillis = currentMillis
        var occurrences = rule.completedOccurrences
        var safetyCounter = 0

        while (candidateMillis <= now + 5_000L && safetyCounter < 500) {
            safetyCounter++
            occurrences++
            if (rule.durationType == RepeatDurationType.COUNT && occurrences >= rule.repeatCount) {
                return null
            }

            val cal = Calendar.getInstance().apply { timeInMillis = candidateMillis }
            when (rule.unit) {
                RepeatUnit.NONE -> return null
                RepeatUnit.MINUTE -> cal.add(Calendar.MINUTE, rule.interval.coerceAtLeast(1))
                RepeatUnit.HOUR -> cal.add(Calendar.HOUR_OF_DAY, rule.interval.coerceAtLeast(1))
                RepeatUnit.DAY -> cal.add(Calendar.DAY_OF_YEAR, rule.interval.coerceAtLeast(1))
                RepeatUnit.WEEK -> cal.add(Calendar.WEEK_OF_YEAR, rule.interval.coerceAtLeast(1))
                RepeatUnit.YEAR -> cal.add(Calendar.YEAR, rule.interval.coerceAtLeast(1))
                RepeatUnit.MONTH -> {
                    val step = rule.interval.coerceAtLeast(1)
                    when (rule.monthlyMode) {
                        MonthlyMode.ON_DAY_OF_MONTH -> {
                            val targetDay = cal.get(Calendar.DAY_OF_MONTH)
                            cal.add(Calendar.MONTH, step)
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            cal.set(Calendar.DAY_OF_MONTH, targetDay.coerceAtMost(maxDay))
                        }
                        MonthlyMode.ON_NTH_WEEKDAY -> {
                            val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
                            val nth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
                            cal.add(Calendar.MONTH, step)
                            cal.set(Calendar.DAY_OF_WEEK, dayOfWeek)
                            cal.set(Calendar.DAY_OF_WEEK_IN_MONTH, nth)
                        }
                        MonthlyMode.SPECIFIC_DATES -> {
                            val sortedDays = rule.selectedMonthDays.sorted()
                            if (sortedDays.isEmpty()) {
                                cal.add(Calendar.MONTH, step)
                            } else {
                                val today = cal.get(Calendar.DAY_OF_MONTH)
                                val nextInSameMonth = sortedDays.firstOrNull {
                                    it > today && it <= cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                }
                                if (nextInSameMonth != null) {
                                    cal.set(Calendar.DAY_OF_MONTH, nextInSameMonth)
                                } else {
                                    cal.add(Calendar.MONTH, step)
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, sortedDays.first().coerceAtMost(maxDay))
                                }
                            }
                        }
                    }
                }
            }
            candidateMillis = cal.timeInMillis
            if (rule.durationType == RepeatDurationType.UNTIL_DATE && rule.repeatUntilMillis != null) {
                if (candidateMillis > rule.repeatUntilMillis) return null
            }
        }

        return if (candidateMillis > now + 5_000L) candidateMillis else null
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AlarmScheduler.createNotificationChannels(context)
        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        if (reminderId == -1L) return

        val action = intent.action
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = ReminderDatabase.getInstance(context)
                val dao = db.reminderDao()
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                if (action == AlarmScheduler.ACTION_DISMISS) {
                    AlarmScheduler.cancelWatchPulseAlarm(context.applicationContext, reminderId)
                    nm.cancel(reminderId.toInt())
                    FullScreenAlertActivity.stopAlertEffects(context.applicationContext)
                    return@launch
                }

                if (action == AlarmScheduler.ACTION_SNOOZE) {
                    AlarmScheduler.cancelWatchPulseAlarm(context.applicationContext, reminderId)
                    nm.cancel(reminderId.toInt())
                    FullScreenAlertActivity.stopAlertEffects(context.applicationContext)
                    val reminder = dao.getReminderById(reminderId) ?: return@launch
                    val snoozedTime = System.currentTimeMillis() + 10 * 60 * 1000L
                    val updated = reminder.copy(triggerTimeMillis = snoozedTime)
                    dao.updateReminder(updated)
                    AlarmScheduler.scheduleReminder(context, updated)
                    return@launch
                }

                val reminder = dao.getReminderById(reminderId) ?: return@launch
                if (reminder.isCompleted || reminder.isDeleted) {
                    AlarmScheduler.cancelWatchPulseAlarm(context.applicationContext, reminderId)
                    return@launch
                }

                // Handle 8-second Galaxy Watch pulse re-alert
                if (action == AlarmScheduler.ACTION_WATCH_PULSE) {
                    val startedAt = intent.getLongExtra("startedAtMillis", 0L)
                    // Only pulse if the original notification is still active (user hasn't swiped/dismissed it)
                    val stillActive = nm.activeNotifications.any { it.id == reminderId.toInt() }
                    if (!stillActive || AlarmScheduler.isDoNotDisturbActive(context)) {
                        AlarmScheduler.cancelWatchPulseAlarm(context.applicationContext, reminderId)
                        FullScreenAlertActivity.stopAlertEffects(context.applicationContext)
                        return@launch
                    }
                    val strength = AlertStrength.fromName(reminder.alertStrength)
                    postReminderNotification(context, reminder, strength, dndActive = false, isWatchPulse = true)
                    AlarmScheduler.scheduleWatchPulseAlarm(context.applicationContext, reminderId, startedAt)
                    return@launch
                }

                val scheduledAt = reminder.triggerTimeMillis ?: return@launch
                if (scheduledAt < System.currentTimeMillis() - 10 * 60 * 1000L) {
                    return@launch
                }

                val strength = AlertStrength.fromName(reminder.alertStrength)
                val dndActive = AlarmScheduler.isDoNotDisturbActive(context)

                // Always post the notification FIRST so the user always has Dismiss / Snooze controls
                postReminderNotification(context, reminder, strength, dndActive, isWatchPulse = false)

                if (strength == AlertStrength.STRONG && !dndActive) {
                    FullScreenAlertActivity.startAlertEffects(context.applicationContext, reminder.id)
                    if (AlertPreferences.isWatchContinuousPulseEnabled(context)) {
                        AlarmScheduler.scheduleWatchPulseAlarm(
                            context.applicationContext,
                            reminder.id,
                            System.currentTimeMillis()
                        )
                    }
                }

                val converters = Converters()
                val rule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
                val nextTime = AlarmScheduler.computeNextTriggerMillis(scheduledAt, rule)
                if (nextTime != null) {
                    val updatedRule = rule.copy(completedOccurrences = rule.completedOccurrences + 1)
                    val nextReminder = reminder.copy(
                        triggerTimeMillis = nextTime,
                        repeatRuleJson = converters.repeatRuleToJson(updatedRule),
                        lastModifiedMillis = System.currentTimeMillis()
                    )
                    dao.updateReminder(nextReminder)
                    AlarmScheduler.scheduleReminder(context, nextReminder)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        fun postReminderNotification(
            context: Context,
            reminder: ReminderEntity,
            strength: AlertStrength,
            dndActive: Boolean,
            isWatchPulse: Boolean
        ) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val channelId = when (strength) {
                AlertStrength.LIGHT -> AlarmScheduler.CHANNEL_LIGHT
                AlertStrength.MEDIUM -> AlarmScheduler.CHANNEL_MEDIUM
                AlertStrength.STRONG -> AlarmScheduler.CHANNEL_STRONG
            }

            // On a watch pulse, cancel the existing notification first so Galaxy Wearable
            // treats it as a fresh notification and triggers a new vibration buzz on Watch 9.
            if (isWatchPulse) {
                nm.cancel(reminder.id.toInt())
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
            }
            val openPending = PendingIntent.getActivity(
                context,
                reminder.id.toInt(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
                action = AlarmScheduler.ACTION_DISMISS
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
            }
            val dismissPending = PendingIntent.getBroadcast(
                context,
                (reminder.id + 10000).toInt(),
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
                action = AlarmScheduler.ACTION_SNOOZE
                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
            }
            val snoozePending = PendingIntent.getBroadcast(
                context,
                (reminder.id + 20000).toInt(),
                snoozeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val timeText = reminder.triggerTimeMillis?.let {
                SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault()).format(Date(it))
            } ?: "Reminder"

            val titleText = reminder.title.ifBlank { "Reminder" }

            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle(titleText)
                .setContentText(timeText)
                .setWhen(System.currentTimeMillis())
                .setShowWhen(true)
                .setPriority(if (dndActive) NotificationCompat.PRIORITY_DEFAULT else NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOnlyAlertOnce(false)
                .setContentIntent(openPending)
                .setAutoCancel(true)
                .setDeleteIntent(dismissPending)
                .addAction(0, "Snooze 10m", snoozePending)
                .addAction(0, "Dismiss", dismissPending)

            if (dndActive) {
                builder.setSilent(true)
            } else {
                val chosenSound = AlertPreferences.getRingtoneUri(context)
                val vibOption = AlertPreferences.getVibrationPattern(context)
                builder.setSound(chosenSound)
                if (vibOption != VibrationPatternOption.NONE && vibOption.pattern.isNotEmpty()) {
                    builder.setVibrate(vibOption.pattern)
                }
            }

            if (!dndActive && !isWatchPulse && (strength == AlertStrength.MEDIUM || strength == AlertStrength.STRONG)) {
                val fullScreenIntent = Intent(context, FullScreenAlertActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION
                    putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminder.id)
                    putExtra("title", reminder.title)
                    putExtra("timeText", timeText)
                    putExtra("isStrong", strength == AlertStrength.STRONG)
                }
                val fullScreenPending = PendingIntent.getActivity(
                    context,
                    (reminder.id + 30000).toInt(),
                    fullScreenIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.setFullScreenIntent(fullScreenPending, true)
            }

            val notification = builder.build()
            if (!dndActive && strength == AlertStrength.STRONG) {
                notification.flags = notification.flags or Notification.FLAG_INSISTENT
            }

            nm.notify(reminder.id.toInt(), notification)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val dao = ReminderDatabase.getInstance(context).reminderDao()
                    val upcoming = dao.getScheduledRemindersSync()
                    val now = System.currentTimeMillis()
                    upcoming.filter { (it.triggerTimeMillis ?: 0L) > now }
                        .forEach { AlarmScheduler.scheduleReminder(context, it) }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}

class FullScreenAlertActivity : ComponentActivity() {
    companion object {
        private var activeMediaPlayer: MediaPlayer? = null
        private val watchdogHandler = Handler(Looper.getMainLooper())
        private var activeReminderId: Long = -1L

        fun startAlertEffects(context: Context, reminderId: Long = -1L) {
            stopAlertEffects(context)
            if (AlarmScheduler.isDoNotDisturbActive(context)) return

            activeReminderId = reminderId
            val appContext = context.applicationContext
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val ringerMode = am.ringerMode
            val chosenUri = AlertPreferences.getRingtoneUri(appContext)
            val vibOption = AlertPreferences.getVibrationPattern(appContext)

            if (ringerMode == AudioManager.RINGER_MODE_NORMAL && chosenUri != null) {
                try {
                    val player = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(appContext, chosenUri)
                        isLooping = true
                        prepare()
                        start()
                    }
                    activeMediaPlayer = player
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
                                setDataSource(appContext, fallbackUri)
                                isLooping = true
                                prepare()
                                start()
                            }
                            activeMediaPlayer = fallbackPlayer
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            if (ringerMode != AudioManager.RINGER_MODE_SILENT &&
                vibOption != VibrationPatternOption.NONE &&
                vibOption.pattern.isNotEmpty()
            ) {
                try {
                    val pattern = vibOption.pattern
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                        vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                    } else {
                        @Suppress("DEPRECATION")
                        val v = appContext.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            v.vibrate(VibrationEffect.createWaveform(pattern, 0))
                        } else {
                            @Suppress("DEPRECATION")
                            v.vibrate(pattern, 0)
                        }
                    }
                } catch (_: Exception) {
                }
            }

            // Watchdog: every 2 seconds check if the notification was swiped/dismissed from the shade.
            // If the notification is gone (and we're not in the 3s settings preview), stop sound & vibration immediately!
            val startTime = System.currentTimeMillis()
            val watchdog = object : Runnable {
                override fun run() {
                    val elapsed = System.currentTimeMillis() - startTime
                    if (elapsed > 60_000L) {
                        stopAlertEffects(appContext)
                        return
                    }
                    if (activeReminderId > 0L) {
                        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        val notifStillPresent = nm.activeNotifications.any { it.id == activeReminderId.toInt() }
                        if (!notifStillPresent) {
                            stopAlertEffects(appContext)
                            return
                        }
                    }
                    watchdogHandler.postDelayed(this, 2_000L)
                }
            }
            watchdogHandler.removeCallbacksAndMessages(null)
            watchdogHandler.postDelayed(watchdog, 2_000L)
        }

        fun stopAlertEffects(context: Context? = null) {
            watchdogHandler.removeCallbacksAndMessages(null)
            activeReminderId = -1L
            try {
                activeMediaPlayer?.let { mp ->
                    if (mp.isPlaying) mp.stop()
                    mp.release()
                }
            } catch (_: Exception) {
            } finally {
                activeMediaPlayer = null
            }

            if (context != null) {
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                        vm.defaultVibrator.cancel()
                    } else {
                        @Suppress("DEPRECATION")
                        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                        v.cancel()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (AlarmScheduler.isDoNotDisturbActive(this)) {
            finish()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            km.requestDismissKeyguard(this, null)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                        WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                        WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        val title = intent.getStringExtra("title") ?: "Reminder"
        val timeText = intent.getStringExtra("timeText") ?: ""
        val isStrong = intent.getBooleanExtra("isStrong", false)

        if (isStrong) {
            startAlertEffects(applicationContext, reminderId)
        }

        setContent {
            MaterialTheme {
                FullScreenAlertScreen(
                    title = title,
                    timeText = timeText,
                    isStrong = isStrong,
                    onSnooze = {
                        AlarmScheduler.cancelWatchPulseAlarm(applicationContext, reminderId)
                        stopAlertEffects(applicationContext)
                        val snoozeIntent = Intent(this, AlarmReceiver::class.java).apply {
                            action = AlarmScheduler.ACTION_SNOOZE
                            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                        }
                        sendBroadcast(snoozeIntent)
                        finish()
                    },
                    onDismiss = {
                        AlarmScheduler.cancelWatchPulseAlarm(applicationContext, reminderId)
                        stopAlertEffects(applicationContext)
                        val dismissIntent = Intent(this, AlarmReceiver::class.java).apply {
                            action = AlarmScheduler.ACTION_DISMISS
                            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                        }
                        sendBroadcast(dismissIntent)
                        finish()
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        stopAlertEffects(applicationContext)
        super.onDestroy()
    }
}

@Composable
fun FullScreenAlertScreen(
    title: String,
    timeText: String,
    isStrong: Boolean,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFFF6F7F9)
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
                        .size(80.dp)
                        .background(
                            if (isStrong) Color(0xFFFFEBEE) else Color(0xFFE3F2FD),
                            CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        tint = if (isStrong) Color(0xFFD32F2F) else Color(0xFF1976D2),
                        modifier = Modifier.size(40.dp)
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = if (isStrong) "STRONG REMINDER" else "REMINDER",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isStrong) Color(0xFFD32F2F) else Color(0xFF1976D2),
                    letterSpacing = 1.5.sp
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title.ifBlank { "Reminder" },
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1C1B1F),
                    textAlign = TextAlign.Center
                )
                if (timeText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = timeText,
                        fontSize = 16.sp,
                        color = Color(0xFF6E6E73)
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2962FF))
                ) {
                    Icon(Icons.Default.Check, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Dismiss", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = onSnooze,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Icon(Icons.Default.Snooze, contentDescription = null)
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Snooze 10 minutes", fontSize = 16.sp)
                }
            }
        }
    }
}
