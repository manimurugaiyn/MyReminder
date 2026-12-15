package com.example.myreminder

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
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
import android.provider.Settings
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object AlertPreferences {
    private const val PREFS_NAME = "myreminder_alert_prefs"
    private const val KEY_RINGTONE_URI = "ringtone_uri"
    private const val KEY_VIBRATION_INDEX = "vibration_index"
    private const val KEY_WATCH_PULSE = "watch_pulse_enabled"
    private const val KEY_COMPLETED_RETENTION_DAYS = "completed_retention_days"
    private const val KEY_RECYCLE_RETENTION_DAYS = "recycle_retention_days"
    private const val KEY_WIDGET_THEME = "widget_theme_key"

    val VIBRATION_LABELS = listOf(
        "Standard Pulse",
        "Heartbeat",
        "Long Urgent",
        "Rapid Buzz",
        "No Vibration"
    )

    private val VIBRATION_PATTERNS = listOf(
        longArrayOf(0, 500, 500),
        longArrayOf(0, 200, 150, 200, 700),
        longArrayOf(0, 1000, 400),
        longArrayOf(0, 150, 150),
        longArrayOf(0)
    )

    fun getRingtoneUri(context: Context): Uri? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_RINGTONE_URI)) {
            return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        }
        val stored = prefs.getString(KEY_RINGTONE_URI, null)
        return if (stored.isNullOrBlank()) null else Uri.parse(stored)
    }

    fun setRingtoneUri(context: Context, uri: Uri?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RINGTONE_URI, uri?.toString() ?: "")
            .apply()
    }

    fun getRingtoneTitle(context: Context, uri: Uri? = getRingtoneUri(context)): String {
        if (uri == null) return "Silent (No Ringtone)"
        return try {
            val ringtone = RingtoneManager.getRingtone(context, uri)
            ringtone?.getTitle(context)?.takeIf { it.isNotBlank() } ?: "Default Alarm"
        } catch (_: Exception) {
            "Default Alarm"
        }
    }

    fun getVibrationIndex(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_VIBRATION_INDEX, 0)
            .coerceIn(0, VIBRATION_LABELS.lastIndex)
    }

    fun setVibrationIndex(context: Context, index: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_VIBRATION_INDEX, index.coerceIn(0, VIBRATION_LABELS.lastIndex))
            .apply()
    }

    fun getVibrationPattern(context: Context): LongArray {
        return VIBRATION_PATTERNS[getVibrationIndex(context)]
    }

    fun isWatchPulseEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_WATCH_PULSE, false)
    }

    fun setWatchPulseEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_WATCH_PULSE, enabled)
            .apply()
    }

    fun getCompletedRetentionDays(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_COMPLETED_RETENTION_DAYS, 30)
    }

    fun setCompletedRetentionDays(context: Context, days: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_COMPLETED_RETENTION_DAYS, days)
            .apply()
    }

    fun getRecycleRetentionDays(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_RECYCLE_RETENTION_DAYS, 30)
    }

    fun setRecycleRetentionDays(context: Context, days: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_RECYCLE_RETENTION_DAYS, days)
            .apply()
    }

    fun getWidgetThemeKey(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WIDGET_THEME, "BLUE") ?: "BLUE"
    }

    fun setWidgetThemeKey(context: Context, key: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WIDGET_THEME, key)
            .apply()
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
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_NOTES = "extra_notes"
    const val EXTRA_STRENGTH = "extra_strength"

    private const val WATCH_PULSE_OFFSET = 500_000
    private const val WATCH_PULSE_INTERVAL_MS = 8_000L

    private var activeMediaPlayer: MediaPlayer? = null
    private var activeVibrator: Vibrator? = null
    private var activeAudioFocusRequest: AudioFocusRequest? = null
    private var activeReminderId: Long = -1L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var watchdogRunnable: Runnable? = null

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val lightChannel = NotificationChannel(
                CHANNEL_LIGHT,
                "Light Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Standard reminder notifications"
                setBypassDnd(false)
            }

            val mediumChannel = NotificationChannel(
                CHANNEL_MEDIUM,
                "Medium Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority reminder alerts"
                enableVibration(true)
                setBypassDnd(false)
            }

            val strongChannel = NotificationChannel(
                CHANNEL_STRONG,
                "Strong Alarm Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Audible alarm reminders with vibration"
                enableVibration(true)
                setSound(null, null)
                setBypassDnd(false)
            }

            nm.createNotificationChannels(listOf(lightChannel, mediumChannel, strongChannel))
        }
    }

    fun isDoNotDisturbActive(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = nm.currentInterruptionFilter
        return filter == NotificationManager.INTERRUPTION_FILTER_NONE ||
            filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY ||
            filter == NotificationManager.INTERRUPTION_FILTER_ALARMS
    }

    fun isPhoneMutedOrVibrate(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return am.ringerMode != AudioManager.RINGER_MODE_NORMAL
    }

    fun startAlertEffects(context: Context, reminderId: Long = -1L, isPreview: Boolean = false) {
        stopAlertEffects()
        if (!isPreview && isDoNotDisturbActive(context)) return

        val appCtx = context.applicationContext
        activeReminderId = reminderId

        val shouldPlaySound = isPreview || !isPhoneMutedOrVibrate(appCtx)
        if (shouldPlaySound) {
            val uri = AlertPreferences.getRingtoneUri(appCtx)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            if (uri != null) {
                try {
                    val am = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                    val attrs = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                            .setAudioAttributes(attrs)
                            .build()
                        activeAudioFocusRequest = focusReq
                        am.requestAudioFocus(focusReq)
                    }

                    val player = MediaPlayer().apply {
                        setAudioAttributes(attrs)
                        setDataSource(appCtx, uri)
                        isLooping = true
                        prepare()
                        start()
                    }
                    activeMediaPlayer = player
                } catch (_: Exception) {
                    try {
                        val fallbackUri = Settings.System.DEFAULT_ALARM_ALERT_URI
                        val attrs = AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        val fallbackPlayer = MediaPlayer().apply {
                            setAudioAttributes(attrs)
                            setDataSource(appCtx, fallbackUri)
                            isLooping = true
                            prepare()
                            start()
                        }
                        activeMediaPlayer = fallbackPlayer
                    } catch (_: Exception) {
                    }
                }
            }
        }

        val vibIndex = AlertPreferences.getVibrationIndex(appCtx)
        if (vibIndex != 4) {
            val pattern = AlertPreferences.getVibrationPattern(appCtx)
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            activeVibrator = vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(pattern, 0)
            }
        }

        val maxDurationMs = if (isPreview) 3_500L else 60_000L
        val startTime = System.currentTimeMillis()
        val runnable = object : Runnable {
            override fun run() {
                if (System.currentTimeMillis() - startTime >= maxDurationMs) {
                    stopAlertEffects()
                    return
                }
                if (!isPreview && reminderId > 0L) {
                    val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    val stillVisible = nm.activeNotifications.any { it.id == reminderId.toInt() }
                    if (!stillVisible) {
                        stopAlertEffects()
                        return
                    }
                }
                mainHandler.postDelayed(this, 2_000L)
            }
        }
        watchdogRunnable = runnable
        mainHandler.postDelayed(runnable, 2_000L)
    }

    fun stopAlertEffects() {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
        activeReminderId = -1L

        try {
            activeMediaPlayer?.apply {
                if (isPlaying) stop()
                release()
            }
        } catch (_: Exception) {
        }
        activeMediaPlayer = null

        try {
            activeVibrator?.cancel()
        } catch (_: Exception) {
        }
        activeVibrator = null

        activeAudioFocusRequest = null
    }

    fun scheduleReminder(context: Context, reminder: ReminderEntity) {
        val triggerAt = reminder.triggerAtMillis ?: return
        if (reminder.isCompleted || reminder.isDeleted) {
            cancelReminder(context, reminder.id)
            return
        }
        if (triggerAt <= System.currentTimeMillis() - 10_000L) {
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER
            putExtra(EXTRA_REMINDER_ID, reminder.id)
            putExtra(EXTRA_TITLE, reminder.title)
            putExtra(EXTRA_NOTES, reminder.notes)
            putExtra(EXTRA_STRENGTH, reminder.alertStrength)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            reminder.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val strength = AlertStrength.fromName(reminder.alertStrength)
        if (strength == AlertStrength.STRONG) {
            val showIntent = PendingIntent.getActivity(
                context,
                reminder.id.toInt(),
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val info = AlarmManager.AlarmClockInfo(triggerAt, showIntent)
            alarmManager.setAlarmClock(info, pendingIntent)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            } else {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            }
        }
    }

    fun cancelReminder(context: Context, reminderId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER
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
        cancelWatchPulse(context, reminderId)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(reminderId.toInt())

        if (activeReminderId == reminderId) {
            stopAlertEffects()
        }
    }

    fun scheduleWatchPulse(
        context: Context,
        reminderId: Long,
        title: String,
        notes: String,
        strengthName: String
    ) {
        if (!AlertPreferences.isWatchPulseEnabled(context)) return
        if (isDoNotDisturbActive(context)) return

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_NOTES, notes)
            putExtra(EXTRA_STRENGTH, strengthName)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            (reminderId.toInt() + WATCH_PULSE_OFFSET),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val nextAt = System.currentTimeMillis() + WATCH_PULSE_INTERVAL_MS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi)
        } else {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt, pi)
        }
    }

    fun cancelWatchPulse(context: Context, reminderId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_WATCH_PULSE
        }
        val pi = PendingIntent.getBroadcast(
            context,
            (reminderId.toInt() + WATCH_PULSE_OFFSET),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            alarmManager.cancel(pi)
            pi.cancel()
        }
    }

    fun computeNextTriggerMillis(currentTriggerMillis: Long, rule: RepeatRule): Long? {
        if (rule.unit == RepeatUnit.NONE) return null

        val now = System.currentTimeMillis()
        val interval = rule.interval.coerceAtLeast(1)
        val cal = Calendar.getInstance().apply {
            timeInMillis = currentTriggerMillis
        }
        val targetHour = cal.get(Calendar.HOUR_OF_DAY)
        val targetMinute = cal.get(Calendar.MINUTE)

        fun applyTime(target: Calendar) {
            target.set(Calendar.HOUR_OF_DAY, targetHour)
            target.set(Calendar.MINUTE, targetMinute)
            target.set(Calendar.SECOND, 0)
            target.set(Calendar.MILLISECOND, 0)
        }

        var candidate = cal.clone() as Calendar
        var safety = 0

        while (candidate.timeInMillis <= now && safety < 500) {
            safety++
            when (rule.unit) {
                RepeatUnit.NONE -> return null
                RepeatUnit.MINUTE -> {
                    candidate.add(Calendar.MINUTE, interval)
                }
                RepeatUnit.HOUR -> {
                    candidate.add(Calendar.HOUR_OF_DAY, interval)
                }
                RepeatUnit.DAY -> {
                    candidate.add(Calendar.DAY_OF_YEAR, interval)
                    applyTime(candidate)
                }
                RepeatUnit.WEEK -> {
                    val days = rule.weekDays.sorted()
                    if (days.isEmpty()) {
                        candidate.add(Calendar.WEEK_OF_YEAR, interval)
                        applyTime(candidate)
                    } else {
                        val currentDow = candidate.get(Calendar.DAY_OF_WEEK)
                        val nextSameWeek = days.firstOrNull { it > currentDow }
                        if (nextSameWeek != null) {
                            candidate.add(Calendar.DAY_OF_YEAR, nextSameWeek - currentDow)
                        } else {
                            val firstDow = days.first()
                            val daysToEndOfWeek = Calendar.SATURDAY - currentDow
                            candidate.add(Calendar.DAY_OF_YEAR, daysToEndOfWeek + 1 + (interval - 1) * 7 + (firstDow - 1))
                        }
                        applyTime(candidate)
                    }
                }
                RepeatUnit.MONTH -> {
                    when (rule.monthlyMode) {
                        MonthlyMode.DAY_OF_MONTH -> {
                            val anchorDay = cal.get(Calendar.DAY_OF_MONTH)
                            candidate.set(Calendar.DAY_OF_MONTH, 1)
                            candidate.add(Calendar.MONTH, interval)
                            val maxDay = candidate.getActualMaximum(Calendar.DAY_OF_MONTH)
                            candidate.set(Calendar.DAY_OF_MONTH, anchorDay.coerceAtMost(maxDay))
                            applyTime(candidate)
                        }
                        MonthlyMode.NTH_WEEKDAY -> {
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val nth = ((cal.get(Calendar.DAY_OF_MONTH) - 1) / 7) + 1
                            candidate.set(Calendar.DAY_OF_MONTH, 1)
                            candidate.add(Calendar.MONTH, interval)
                            candidate = nthWeekdayOfMonth(
                                candidate.get(Calendar.YEAR),
                                candidate.get(Calendar.MONTH),
                                dow,
                                nth
                            )
                            applyTime(candidate)
                        }
                        MonthlyMode.SPECIFIC_DATES -> {
                            val dates = rule.specificMonthDates.sorted()
                            if (dates.isEmpty()) {
                                candidate.add(Calendar.MONTH, interval)
                            } else {
                                val curDay = candidate.get(Calendar.DAY_OF_MONTH)
                                val nextInMonth = dates.firstOrNull { it > curDay }
                                if (nextInMonth != null) {
                                    val maxDay = candidate.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    candidate.set(Calendar.DAY_OF_MONTH, nextInMonth.coerceAtMost(maxDay))
                                } else {
                                    candidate.set(Calendar.DAY_OF_MONTH, 1)
                                    candidate.add(Calendar.MONTH, interval)
                                    val maxDay = candidate.getActualMaximum(Calendar.DAY_OF_MONTH)
                                    candidate.set(Calendar.DAY_OF_MONTH, dates.first().coerceAtMost(maxDay))
                                }
                            }
                            applyTime(candidate)
                        }
                    }
                }
                RepeatUnit.YEAR -> {
                    when (rule.yearlyMode) {
                        YearlyMode.DATE_OF_YEAR -> {
                            val anchorMonth = cal.get(Calendar.MONTH)
                            val anchorDay = cal.get(Calendar.DAY_OF_MONTH)
                            candidate.set(Calendar.DAY_OF_MONTH, 1)
                            candidate.add(Calendar.YEAR, interval)
                            candidate.set(Calendar.MONTH, anchorMonth)
                            val maxDay = candidate.getActualMaximum(Calendar.DAY_OF_MONTH)
                            candidate.set(Calendar.DAY_OF_MONTH, anchorDay.coerceAtMost(maxDay))
                            applyTime(candidate)
                        }
                        YearlyMode.NTH_WEEKDAY_OF_MONTH -> {
                            val anchorMonth = cal.get(Calendar.MONTH)
                            val dow = cal.get(Calendar.DAY_OF_WEEK)
                            val nth = ((cal.get(Calendar.DAY_OF_MONTH) - 1) / 7) + 1
                            candidate.set(Calendar.DAY_OF_MONTH, 1)
                            candidate.add(Calendar.YEAR, interval)
                            candidate = nthWeekdayOfMonth(
                                candidate.get(Calendar.YEAR),
                                anchorMonth,
                                dow,
                                nth
                            )
                            applyTime(candidate)
                        }
                        YearlyMode.SPECIFIC_MONTHS -> {
                            val months = rule.yearlyMonths.sorted()
                            val anchorDay = cal.get(Calendar.DAY_OF_MONTH)
                            if (months.isEmpty()) {
                                candidate.add(Calendar.YEAR, interval)
                            } else {
                                val curMonth = candidate.get(Calendar.MONTH)
                                val nextMonth = months.firstOrNull { it > curMonth }
                                if (nextMonth != null) {
                                    candidate.set(Calendar.DAY_OF_MONTH, 1)
                                    candidate.set(Calendar.MONTH, nextMonth)
                                } else {
                                    candidate.set(Calendar.DAY_OF_MONTH, 1)
                                    candidate.add(Calendar.YEAR, interval)
                                    candidate.set(Calendar.MONTH, months.first())
                                }
                                val maxDay = candidate.getActualMaximum(Calendar.DAY_OF_MONTH)
                                candidate.set(Calendar.DAY_OF_MONTH, anchorDay.coerceAtMost(maxDay))
                            }
                            applyTime(candidate)
                        }
                    }
                }
            }
        }

        val nextMillis = candidate.timeInMillis
        if (nextMillis <= now) return null

        if (rule.durationType == RepeatDurationType.UNTIL_DATE) {
            val until = rule.untilDateMillis
            if (until != null && nextMillis > until) return null
        }

        return nextMillis
    }

    private fun nthWeekdayOfMonth(year: Int, month: Int, dayOfWeek: Int, nth: Int): Calendar {
        val c = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val firstDow = c.get(Calendar.DAY_OF_WEEK)
        val offset = (dayOfWeek - firstDow + 7) % 7
        var day = 1 + offset + (nth - 1) * 7
        val maxDay = c.getActualMaximum(Calendar.DAY_OF_MONTH)
        if (day > maxDay) {
            day -= 7
        }
        c.set(Calendar.DAY_OF_MONTH, day)
        return c
    }

    fun postReminderNotification(
        context: Context,
        reminderId: Long,
        title: String,
        notes: String,
        strengthName: String,
        isPulseRealert: Boolean = false
    ) {
        createNotificationChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val strength = AlertStrength.fromName(strengthName)
        val dndActive = isDoNotDisturbActive(context)

        val channelId = when (strength) {
            AlertStrength.LIGHT -> CHANNEL_LIGHT
            AlertStrength.MEDIUM -> CHANNEL_MEDIUM
            AlertStrength.STRONG -> CHANNEL_STRONG
        }

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION, ReminderWidgetProvider.ACTION_OPEN_DETAIL)
            putExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, reminderId)
        }
        val contentPi = PendingIntent.getActivity(
            context,
            reminderId.toInt(),
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_DISMISS
            putExtra(EXTRA_REMINDER_ID, reminderId)
        }
        val dismissPi = PendingIntent.getBroadcast(
            context,
            (reminderId.toInt() + 100_000),
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val snoozeIntent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_SNOOZE
            putExtra(EXTRA_REMINDER_ID, reminderId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_NOTES, notes)
            putExtra(EXTRA_STRENGTH, strengthName)
        }
        val snoozePi = PendingIntent.getBroadcast(
            context,
            (reminderId.toInt() + 200_000),
            snoozeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = androidx.core.app.NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title.ifBlank { "Reminder" })
            .setContentText(notes.ifBlank { "Tap to view reminder" })
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .setCategory(androidx.core.app.NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PUBLIC)
            .setDeleteIntent(dismissPi)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Dismiss", dismissPi)
            .addAction(android.R.drawable.ic_popup_sync, "Snooze 10m", snoozePi)

        if (dndActive) {
            builder.setSilent(true)
        }

        if (strength == AlertStrength.STRONG && !dndActive) {
            val fullScreenIntent = Intent(context, FullScreenAlertActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_REMINDER_ID, reminderId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_NOTES, notes)
            }
            val fullScreenPi = PendingIntent.getActivity(
                context,
                (reminderId.toInt() + 300_000),
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setPriority(androidx.core.app.NotificationCompat.PRIORITY_MAX)
                .setFullScreenIntent(fullScreenPi, true)
        } else {
            builder.setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
        }

        nm.notify(reminderId.toInt(), builder.build())

        if (strength == AlertStrength.STRONG && !dndActive) {
            if (!isPulseRealert) {
                startAlertEffects(context, reminderId = reminderId, isPreview = false)
            }
            scheduleWatchPulse(context, reminderId, title, notes, strengthName)
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Reminder"
        val notes = intent.getStringExtra(AlarmScheduler.EXTRA_NOTES) ?: ""
        val strengthName = intent.getStringExtra(AlarmScheduler.EXTRA_STRENGTH) ?: AlertStrength.MEDIUM.name

        when (intent.action) {
            AlarmScheduler.ACTION_TRIGGER -> {
                if (reminderId <= 0L) return
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val db = ReminderDatabase.getInstance(context)
                        val reminder = db.reminderDao().getReminderById(reminderId)
                        if (reminder == null || reminder.isCompleted || reminder.isDeleted) {
                            return@launch
                        }

                        AlarmScheduler.postReminderNotification(
                            context = context,
                            reminderId = reminder.id,
                            title = reminder.title,
                            notes = reminder.notes,
                            strengthName = reminder.alertStrength,
                            isPulseRealert = false
                        )

                        val rule = reminder.getRepeatRule()
                        val currentTrigger = reminder.triggerAtMillis ?: System.currentTimeMillis()
                        val nextTrigger = AlarmScheduler.computeNextTriggerMillis(currentTrigger, rule)
                        if (nextTrigger != null) {
                            val updated = reminder.copy(
                                triggerAtMillis = nextTrigger,
                                lastModifiedMillis = System.currentTimeMillis()
                            )
                            db.reminderDao().updateReminder(updated)
                            AlarmScheduler.scheduleReminder(context, updated)
                        }
                        ReminderWidgetProvider.notifyAllWidgets(context)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }

            AlarmScheduler.ACTION_WATCH_PULSE -> {
                if (reminderId <= 0L) return
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val stillActive = nm.activeNotifications.any { it.id == reminderId.toInt() }
                if (!stillActive) {
                    AlarmScheduler.cancelWatchPulse(context, reminderId)
                    AlarmScheduler.stopAlertEffects()
                    return
                }
                AlarmScheduler.postReminderNotification(
                    context = context,
                    reminderId = reminderId,
                    title = title,
                    notes = notes,
                    strengthName = strengthName,
                    isPulseRealert = true
                )
            }

            AlarmScheduler.ACTION_DISMISS -> {
                AlarmScheduler.stopAlertEffects()
                if (reminderId > 0L) {
                    AlarmScheduler.cancelWatchPulse(context, reminderId)
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(reminderId.toInt())
                }
            }

            AlarmScheduler.ACTION_SNOOZE -> {
                AlarmScheduler.stopAlertEffects()
                if (reminderId > 0L) {
                    AlarmScheduler.cancelWatchPulse(context, reminderId)
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.cancel(reminderId.toInt())

                    val snoozeAt = System.currentTimeMillis() + 10 * 60 * 1000L
                    val snoozedEntity = ReminderEntity(
                        id = reminderId,
                        title = title,
                        notes = notes,
                        triggerAtMillis = snoozeAt,
                        alertStrength = strengthName
                    )
                    AlarmScheduler.scheduleReminder(context, snoozedEntity)
                }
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
                    val db = ReminderDatabase.getInstance(context)
                    val active = db.reminderDao().getAllScheduledRemindersSync()
                    val now = System.currentTimeMillis()
                    active.forEach { reminder ->
                        val t = reminder.triggerAtMillis ?: return@forEach
                        if (t > now) {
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON
        )

        val reminderId = intent.getLongExtra(AlarmScheduler.EXTRA_REMINDER_ID, -1L)
        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: "Reminder"
        val notes = intent.getStringExtra(AlarmScheduler.EXTRA_NOTES) ?: ""

        setContent {
            MaterialTheme {
                FullScreenAlertContent(
                    title = title,
                    notes = notes,
                    onDismiss = {
                        AlarmScheduler.stopAlertEffects()
                        if (reminderId > 0L) {
                            AlarmScheduler.cancelWatchPulse(this, reminderId)
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            nm.cancel(reminderId.toInt())
                        }
                        finish()
                    },
                    onSnooze = {
                        AlarmScheduler.stopAlertEffects()
                        if (reminderId > 0L) {
                            AlarmScheduler.cancelWatchPulse(this, reminderId)
                            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                            nm.cancel(reminderId.toInt())
                            val snoozeIntent = Intent(this, AlarmReceiver::class.java).apply {
                                action = AlarmScheduler.ACTION_SNOOZE
                                putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                                putExtra(AlarmScheduler.EXTRA_TITLE, title)
                                putExtra(AlarmScheduler.EXTRA_NOTES, notes)
                                putExtra(AlarmScheduler.EXTRA_STRENGTH, AlertStrength.STRONG.name)
                            }
                            sendBroadcast(snoozeIntent)
                        }
                        finish()
                    }
                )
            }
        }
    }
}

@Composable
private fun FullScreenAlertContent(
    title: String,
    notes: String,
    onDismiss: () -> Unit,
    onSnooze: () -> Unit
) {
    val timeText = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date())

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF10131A)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .background(Color(0xFF2B6CB0).copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = null,
                        tint = Color(0xFF63B3ED),
                        modifier = Modifier.size(38.dp)
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = timeText,
                    color = Color(0xFF90CDF4),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title.ifBlank { "Reminder" },
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                if (notes.isNotBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = notes,
                        color = Color(0xFFCBD5E0),
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedButton(
                    onClick = onSnooze,
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Icon(Icons.Default.Snooze, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Snooze 10m", color = Color.White, fontSize = 16.sp)
                }

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                    shape = RoundedCornerShape(28.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53E3E))
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, tint = Color.White)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Dismiss", color = Color.White, fontSize = 16.sp)
                }
            }
        }
    }
}
