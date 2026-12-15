package com.example.myreminder

import android.app.Activity
import android.app.AlarmManager
import android.app.KeyguardManager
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material3.*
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
import java.util.*

object AlertPreferences {
    private const val PREFS_NAME = "myreminder_alert_prefs"
    private const val KEY_RINGTONE_URI = "ringtone_uri"
    private const val KEY_VIBRATION_INDEX = "vibration_index"
    private const val KEY_WATCH_PULSE = "watch_pulse_enabled"
    private const val KEY_RECYCLE_DAYS = "recycle_retention_days"
    private const val KEY_COMPLETED_DAYS = "completed_retention_days"

    val vibrationLabels = listOf(
        "Standard Pulse",
        "Heartbeat",
        "Long Urgent",
        "Rapid Buzz",
        "No Vibration"
    )

    private val vibrationPatterns = listOf(
        longArrayOf(0, 500, 500),
        longArrayOf(0, 200, 150, 200, 700),
        longArrayOf(0, 1000, 400),
        longArrayOf(0, 150, 100, 150, 100, 150, 500),
        longArrayOf(0)
    )

    private var previewPlayer: MediaPlayer? = null
    private var previewVibrator: Vibrator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var stopPreviewRunnable: Runnable? = null

    fun getRingtoneUri(context: Context): Uri {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_RINGTONE_URI, null)
        return if (!saved.isNullOrBlank()) {
            Uri.parse(saved)
        } else {
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: Uri.EMPTY
        }
    }

    fun setRingtoneUri(context: Context, uri: Uri?) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_RINGTONE_URI, uri?.toString() ?: "").apply()
    }

    fun getCurrentRingtoneTitle(context: Context): String {
        val uri = getRingtoneUri(context)
        if (uri == Uri.EMPTY) return "Silent"
        return try {
            val ringtone = RingtoneManager.getRingtone(context, uri)
            ringtone?.getTitle(context) ?: "Default Alarm"
        } catch (_: Exception) {
            "Default Alarm"
        }
    }

    fun getVibrationIndex(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_VIBRATION_INDEX, 0).coerceIn(0, vibrationPatterns.lastIndex)
    }

    fun setVibrationIndex(context: Context, index: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_VIBRATION_INDEX, index.coerceIn(0, vibrationPatterns.lastIndex)).apply()
    }

    fun getVibrationPattern(context: Context): LongArray {
        return vibrationPatterns[getVibrationIndex(context)]
    }

    fun isWatchPulseEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_WATCH_PULSE, false)
    }

    fun setWatchPulseEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_WATCH_PULSE, enabled).apply()
    }

    fun getRecycleRetentionDays(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_RECYCLE_DAYS, 30)
    }

    fun setRecycleRetentionDays(context: Context, days: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_RECYCLE_DAYS, days).apply()
    }

    fun getCompletedRetentionDays(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_COMPLETED_DAYS, 30)
    }

    fun setCompletedRetentionDays(context: Context, days: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_COMPLETED_DAYS, days).apply()
    }

    fun playTestAlert(context: Context) {
        stopTestAlert()
        try {
            val uri = getRingtoneUri(context)
            if (uri != Uri.EMPTY) {
                previewPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(context, uri)
                    isLooping = true
                    prepare()
                    start()
                }
            }
        } catch (_: Exception) {
            try {
                val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                if (fallback != null) {
                    previewPlayer = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(context, fallback)
                        isLooping = true
                        prepare()
                        start()
                    }
                }
            } catch (_: Exception) { }
        }

        val vibIndex = getVibrationIndex(context)
        if (vibIndex != 4) {
            val pattern = getVibrationPattern(context)
            val vib = getVibrator(context)
            previewVibrator = vib
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
        }

        val r = Runnable { stopTestAlert() }
        stopPreviewRunnable = r
        handler.postDelayed(r, 3000L)
    }

    fun stopTestAlert() {
        stopPreviewRunnable?.let { handler.removeCallbacks(it) }
        stopPreviewRunnable = null
        try {
            previewPlayer?.stop()
            previewPlayer?.release()
        } catch (_: Exception) { }
        previewPlayer = null
        try {
            previewVibrator?.cancel()
        } catch (_: Exception) { }
        previewVibrator = null
    }

    fun getVibrator(context: Context): Vibrator {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
    }
}

object AlarmScheduler {

    const val CHANNEL_STRONG = "reminder_strong_v8"
    const val CHANNEL_MEDIUM = "reminder_medium_v8"
    const val CHANNEL_LIGHT = "reminder_light_v8"
    const val CHANNEL_SILENT = "reminder_silent_v8"

    const val ACTION_FIRE_REMINDER = "com.example.myreminder.ACTION_FIRE_REMINDER"
    const val ACTION_WATCH_PULSE = "com.example.myreminder.ACTION_WATCH_PULSE"
    const val ACTION_DISMISS_REMINDER = "com.example.myreminder.ACTION_DISMISS_REMINDER"
    const val ACTION_SNOOZE_REMINDER = "com.example.myreminder.ACTION_SNOOZE_REMINDER"
    const val EXTRA_REMINDER_ID = "extra_reminder_id"

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val soundUri = AlertPreferences.getRingtoneUri(context)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val strongChannel = NotificationChannel(
                CHANNEL_STRONG,
                "Strong Reminder Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for important reminders"
                enableVibration(true)
                vibrationPattern = AlertPreferences.getVibrationPattern(context)
                setSound(soundUri, audioAttrs)
                setBypassDnd(false)
            }

            val mediumChannel = NotificationChannel(
                CHANNEL_MEDIUM,
                "Medium Reminder Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Standard notification alerts"
                enableVibration(true)
                setSound(soundUri, audioAttrs)
                setBypassDnd(false)
            }

            val lightChannel = NotificationChannel(
                CHANNEL_LIGHT,
                "Light Reminder Alerts",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Gentle notification alerts"
                enableVibration(false)
                setSound(null, null)
                setBypassDnd(false)
            }

            val silentChannel = NotificationChannel(
                CHANNEL_SILENT,
                "Do Not Disturb Silent Alerts",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent notifications shown when Do Not Disturb is active"
                enableVibration(false)
                setSound(null, null)
                setBypassDnd(false)
            }

            nm.createNotificationChannel(strongChannel)
            nm.createNotificationChannel(mediumChannel)
            nm.createNotificationChannel(lightChannel)
            nm.createNotificationChannel(silentChannel)
        }
    }

    fun isDoNotDisturbActive(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val filter = nm.currentInterruptionFilter
            return filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY ||
                filter == NotificationManager.INTERRUPTION_FILTER_NONE ||
                filter == NotificationManager.INTERRUPTION_FILTER_ALARMS
        }
        return false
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

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                val info = AlarmManager.AlarmClockInfo(triggerMillis, pendingIntent)
                alarmManager.setAlarmClock(info, pendingIntent)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        }
    }

    fun scheduleWatchPulse(context: Context, reminderId: Long) {
        if (!AlertPreferences.isWatchPulseEnabled(context)) return
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            (reminderId.toInt() + 100000),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val triggerAt = System.currentTimeMillis() + 8000L
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
        } catch (_: Exception) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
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
            (reminderId.toInt() + 100000),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pendingIntent)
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
    }

    fun postReminderNotification(context: Context, reminder: ReminderEntity, isPulse: Boolean = false) {
        createNotificationChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val dndActive = isDoNotDisturbActive(context)
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val isPhoneSilent = audioManager.ringerMode == AudioManager.RINGER_MODE_SILENT
        val strength = AlertStrength.fromName(reminder.alertStrength)

        val channelId = when {
            dndActive || isPhoneSilent -> CHANNEL_SILENT
            strength == AlertStrength.STRONG -> CHANNEL_STRONG
            strength == AlertStrength.MEDIUM -> CHANNEL_MEDIUM
            else -> CHANNEL_LIGHT
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            reminder.id.toInt() + 20000,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_DISMISS_REMINDER
            putExtra(EXTRA_REMINDER_ID, reminder.id)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt() + 30000,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_SNOOZE_REMINDER
            putExtra(EXTRA_REMINDER_ID, reminder.id)
        }
        val snoozePending = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt() + 40000,
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val contentText = buildString {
            reminder.triggerTimeMillis?.let {
                val fmt = SimpleDateFormat("EEE, MMM d, h:mm a", Locale.getDefault())
                append(fmt.format(Date(it)))
            }
            if (!reminder.placeName.isNullOrBlank()) {
                if (isNotEmpty()) append(" • ")
                append(reminder.placeName)
            }
            if (isEmpty()) append("Reminder alert")
        }

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(reminder.title.ifBlank { "Reminder" })
            .setContentText(contentText)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(
                if (dndActive || isPhoneSilent) NotificationCompat.PRIORITY_LOW
                else if (strength == AlertStrength.STRONG) NotificationCompat.PRIORITY_MAX
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setContentIntent(openPending)
            .setDeleteIntent(dismissPending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .addAction(android.R.drawable.ic_menu_recent_history, "Snooze 10m", snoozePending)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss", dismissPending)

        if (!isPulse && strength == AlertStrength.STRONG && !dndActive && !isPhoneSilent) {
            val fullScreenIntent = Intent(context, FullScreenAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_REMINDER_ID, reminder.id)
            }
            val fullScreenPending = PendingIntent.getActivity(
                context,
                reminder.id.toInt() + 50000,
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setFullScreenIntent(fullScreenPending, true)
        }

        nm.notify(reminder.id.toInt(), builder.build())
    }

    fun computeNextTriggerMillis(currentTriggerMillis: Long, rule: RepeatRule): Long? {
        if (rule.unit == RepeatUnit.NONE) return null
        val now = System.currentTimeMillis()
        if (rule.durationType == RepeatDurationType.UNTIL && rule.untilDateMillis != null && now >= rule.untilDateMillis) {
            return null
        }

        val interval = rule.interval.coerceAtLeast(1)
        val cal = Calendar.getInstance().apply { timeInMillis = currentTriggerMillis }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)

        var safetyCounter = 0
        while (cal.timeInMillis <= now && safetyCounter < 500) {
            safetyCounter++
            when (rule.unit) {
                RepeatUnit.NONE -> return null
                RepeatUnit.HOUR -> cal.add(Calendar.HOUR_OF_DAY, interval)
                RepeatUnit.DAY -> cal.add(Calendar.DAY_OF_YEAR, interval)
                RepeatUnit.WEEK -> {
                    val days = rule.weekDays.sorted()
                    if (days.isEmpty()) {
                        cal.add(Calendar.WEEK_OF_YEAR, interval)
                    } else {
                        val currentDow = cal.get(Calendar.DAY_OF_WEEK)
                        val nextInWeek = days.firstOrNull { it > currentDow }
                        if (nextInWeek != null) {
                            cal.add(Calendar.DAY_OF_YEAR, nextInWeek - currentDow)
                        } else {
                            val daysToEndOfWeek = Calendar.SATURDAY - currentDow
                            cal.add(Calendar.DAY_OF_YEAR, daysToEndOfWeek + 1 + (interval - 1) * 7 + (days.first() - 1))
                        }
                    }
                }
                RepeatUnit.MONTH -> {
                    when (rule.monthlyMode) {
                        MonthlyMode.DAY_OF_MONTH -> {
                            val targetDay = cal.get(Calendar.DAY_OF_MONTH)
                            cal.add(Calendar.MONTH, interval)
                            val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                            cal.set(Calendar.DAY_OF_MONTH, targetDay.coerceAtMost(maxDay))
                        }
                        MonthlyMode.NTH_WEEKDAY -> {
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val nth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
                            cal.add(Calendar.MONTH, interval)
                            cal.set(Calendar.DAY_OF_MONTH, 1)
                            cal.set(Calendar.DAY_OF_WEEK, dow)
                            cal.set(Calendar.DAY_OF_WEEK_IN_MONTH, nth)
                        }
                        MonthlyMode.SPECIFIC_DATES -> {
                            val dates = rule.specificMonthDates.sorted()
                            if (dates.isEmpty()) {
                                cal.add(Calendar.MONTH, interval)
                            } else {
                                val today = cal.get(Calendar.DAY_OF_MONTH)
                                val nextDate = dates.firstOrNull { it > today }
                                if (nextDate != null) {
                                    val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    cal.set(Calendar.DAY_OF_MONTH, nextDate.coerceAtMost(maxDay))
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
                            cal.add(Calendar.YEAR, interval)
                        }
                        YearlyMode.NTH_WEEKDAY_OF_MONTH -> {
                            val month = cal.get(Calendar.MONTH)
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val nth = cal.get(Calendar.DAY_OF_WEEK_IN_MONTH)
                            cal.add(Calendar.YEAR, interval)
                            cal.set(Calendar.MONTH, month)
                            cal.set(Calendar.DAY_OF_MONTH, 1)
                            cal.set(Calendar.DAY_OF_WEEK, dow)
                            cal.set(Calendar.DAY_OF_WEEK_IN_MONTH, nth)
                        }
                        YearlyMode.SPECIFIC_MONTHS -> {
                            val months = rule.yearlyMonths.sorted()
                            val dayOfMonth = cal.get(Calendar.DAY_OF_MONTH)
                            if (months.isEmpty()) {
                                cal.add(Calendar.YEAR, interval)
                            } else {
                                val currentMonth1Based = cal.get(Calendar.MONTH) + 1
                                val nextMonth = months.firstOrNull { it > currentMonth1Based }
                                if (nextMonth != null) {
                                    cal.set(Calendar.MONTH, nextMonth - 1)
                                } else {
                                    cal.add(Calendar.YEAR, interval)
                                    cal.set(Calendar.MONTH, months.first() - 1)
                                }
                                val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                                cal.set(Calendar.DAY_OF_MONTH, dayOfMonth.coerceAtMost(maxDay))
                            }
                        }
                    }
                }
            }
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
        }

        val result = cal.timeInMillis
        if (result <= now) return null
        if (rule.durationType == RepeatDurationType.UNTIL && rule.untilDateMillis != null && result > rule.untilDateMillis) {
            return null
        }
        return result
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        if (reminderId == -1L) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = ReminderDatabase.getInstance(context)
                val dao = db.reminderDao()
                val converters = Converters()

                when (intent.action) {
                    AlarmScheduler.ACTION_DISMISS_REMINDER -> {
                        AlarmScheduler.cancelWatchPulse(context, reminderId)
                        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.cancel(reminderId.toInt())
                        FullScreenAlertActivity.activeInstance?.finishAndStop()
                    }

                    AlarmScheduler.ACTION_SNOOZE_REMINDER -> {
                        AlarmScheduler.cancelWatchPulse(context, reminderId)
                        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.cancel(reminderId.toInt())
                        FullScreenAlertActivity.activeInstance?.finishAndStop()

                        dao.getReminderById(reminderId)?.let { reminder ->
                            val snoozeTime = System.currentTimeMillis() + 10 * 60 * 1000L
                            val snoozed = reminder.copy(
                                triggerTimeMillis = snoozeTime,
                                isCompleted = false,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(snoozed)
                            AlarmScheduler.scheduleReminder(context, snoozed)
                            ReminderWidgetProvider.notifyAllWidgets(context)
                        }
                    }

                    AlarmScheduler.ACTION_WATCH_PULSE -> {
                        val reminder = dao.getReminderById(reminderId)
                        if (reminder != null && !reminder.isCompleted && !reminder.isDeleted &&
                            AlertPreferences.isWatchPulseEnabled(context) &&
                            !AlarmScheduler.isDoNotDisturbActive(context)
                        ) {
                            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            val stillActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                nm.activeNotifications.any { it.id == reminderId.toInt() }
                            } else {
                                true
                            }
                            if (stillActive) {
                                AlarmScheduler.postReminderNotification(context, reminder, isPulse = true)
                                AlarmScheduler.scheduleWatchPulse(context, reminderId)
                            }
                        }
                    }

                    AlarmScheduler.ACTION_FIRE_REMINDER -> {
                        val reminder = dao.getReminderById(reminderId) ?: return@launch
                        if (reminder.isCompleted || reminder.isDeleted) return@launch

                        AlarmScheduler.postReminderNotification(context, reminder, isPulse = false)

                        val strength = AlertStrength.fromName(reminder.alertStrength)
                        if (strength == AlertStrength.STRONG && AlertPreferences.isWatchPulseEnabled(context)) {
                            AlarmScheduler.scheduleWatchPulse(context, reminder.id)
                        }

                        val rule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
                        val currentTrigger = reminder.triggerTimeMillis ?: System.currentTimeMillis()
                        val nextTrigger = AlarmScheduler.computeNextTriggerMillis(currentTrigger, rule)
                        if (nextTrigger != null) {
                            val nextReminder = reminder.copy(
                                triggerTimeMillis = nextTrigger,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            dao.updateReminder(nextReminder)
                            AlarmScheduler.scheduleReminder(context, nextReminder)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    }
                }
            } finally {
                pendingResult.finish()
            }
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
                    val now = System.currentTimeMillis()
                    dao.getAllScheduledRemindersSync().forEach { reminder ->
                        if (!reminder.isCompleted && !reminder.isDeleted &&
                            reminder.triggerTimeMillis != null && reminder.triggerTimeMillis > now
                        ) {
                            AlarmScheduler.scheduleReminder(context, reminder)
                        }
                    }
                    ReminderWidgetProvider.notifyAllWidgets(context)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}

class FullScreenAlertActivity : ComponentActivity() {

    companion object {
        var activeInstance: FullScreenAlertActivity? = null
    }

    private var mediaPlayer: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var reminderId: Long = -1L
    private val watchdogHandler = Handler(Looper.getMainLooper())
    private var watchdogRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = this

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

        reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        if (reminderId == -1L || AlarmScheduler.isDoNotDisturbActive(this)) {
            finish()
            return
        }

        startAlertEffects()
        startNotificationWatchdog()

        val db = ReminderDatabase.getInstance(this)
        CoroutineScope(Dispatchers.IO).launch {
            val reminder = db.reminderDao().getReminderById(reminderId)
            runOnUiThread {
                setContent {
                    MaterialTheme {
                        FullScreenAlertUI(
                            title = reminder?.title?.ifBlank { "Reminder" } ?: "Reminder",
                            place = reminder?.placeName ?: "",
                            onSnooze = {
                                sendBroadcast(
                                    Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                        action = AlarmScheduler.ACTION_SNOOZE_REMINDER
                                        putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                    }
                                )
                                finishAndStop()
                            },
                            onDismiss = {
                                sendBroadcast(
                                    Intent(this@FullScreenAlertActivity, AlarmReceiver::class.java).apply {
                                        action = AlarmScheduler.ACTION_DISMISS_REMINDER
                                        putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                    }
                                )
                                finishAndStop()
                            }
                        )
                    }
                }
            }
        }
    }

    private fun startAlertEffects() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (audioManager.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            try {
                val uri = AlertPreferences.getRingtoneUri(this)
                if (uri != Uri.EMPTY) {
                    mediaPlayer = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_ALARM)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(this@FullScreenAlertActivity, uri)
                        isLooping = true
                        prepare()
                        start()
                    }
                }
            } catch (_: Exception) {
                try {
                    val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    if (fallback != null) {
                        mediaPlayer = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_ALARM)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build()
                            )
                            setDataSource(this@FullScreenAlertActivity, fallback)
                            isLooping = true
                            prepare()
                            start()
                        }
                    }
                } catch (_: Exception) { }
            }
        }

        if (audioManager.ringerMode != AudioManager.RINGER_MODE_SILENT &&
            AlertPreferences.getVibrationIndex(this) != 4
        ) {
            val pattern = AlertPreferences.getVibrationPattern(this)
            val vib = AlertPreferences.getVibrator(this)
            vibrator = vib
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
        }
    }

    private fun startNotificationWatchdog() {
        val startedAt = System.currentTimeMillis()
        val runnable = object : Runnable {
            override fun run() {
                val elapsed = System.currentTimeMillis() - startedAt
                if (elapsed > 60_000L) {
                    finishAndStop()
                    return
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && elapsed > 2000L) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val exists = nm.activeNotifications.any { it.id == reminderId.toInt() }
                    if (!exists) {
                        finishAndStop()
                        return
                    }
                }
                watchdogHandler.postDelayed(this, 2000L)
            }
        }
        watchdogRunnable = runnable
        watchdogHandler.postDelayed(runnable, 2000L)
    }

    fun finishAndStop() {
        stopAlertEffects()
        if (!isFinishing) {
            finish()
        }
    }

    private fun stopAlertEffects() {
        watchdogRunnable?.let { watchdogHandler.removeCallbacks(it) }
        watchdogRunnable = null
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) { }
        mediaPlayer = null
        try {
            vibrator?.cancel()
        } catch (_: Exception) { }
        vibrator = null
    }

    override fun onDestroy() {
        stopAlertEffects()
        if (activeInstance == this) {
            activeInstance = null
        }
        super.onDestroy()
    }
}

@Composable
private fun FullScreenAlertUI(
    title: String,
    place: String,
    onSnooze: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF10141C))
            .padding(28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = Color(0xFF2962FF).copy(alpha = 0.2f),
                modifier = Modifier.size(92.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        tint = Color(0xFF64B5F6),
                        modifier = Modifier.size(48.dp)
                    )
                }
            }

            Text(
                text = title,
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            if (place.isNotBlank()) {
                Text(
                    text = place,
                    color = Color(0xFFB0BEC5),
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedButton(
                    onClick = onSnooze,
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Icon(Icons.Default.Snooze, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Snooze 10m", fontSize = 16.sp)
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935))
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Dismiss", fontSize = 16.sp, color = Color.White)
                }
            }
        }
    }
}
