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
import android.media.Ringtone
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
    private const val KEY_WATCH_CONTINUOUS_REPEAT = "watch_continuous_repeat"

    fun getRingtoneUri(context: Context): Uri? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_RINGTONE_URI, null)
        return when {
            saved == "" -> null // Explicitly silent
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

    fun isWatchContinuousRepeatEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_WATCH_CONTINUOUS_REPEAT, true)
    }

    fun setWatchContinuousRepeatEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_WATCH_CONTINUOUS_REPEAT, enabled).apply()
    }
}

object AlarmScheduler {
    const val CHANNEL_LIGHT = "reminder_light_v7"
    const val CHANNEL_MEDIUM = "reminder_medium_v7"
    const val CHANNEL_STRONG = "reminder_strong_v7"

    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val ACTION_DISMISS = "com.example.myreminder.ACTION_DISMISS"
    const val ACTION_SNOOZE = "com.example.myreminder.ACTION_SNOOZE"

    // Galaxy Watch 9 mirrors each distinct notification post as a fresh vibration pulse.
    // Re-posting Strong notifications every 8 seconds while active causes Watch 9 to buzz continuously
    // until Dismiss or Snooze is tapped on either the watch or the phone.
    private val watchHandler = Handler(Looper.getMainLooper())
    private var activeWatchRepeatId: Long = -1L
    private var watchRepeatRunnable: Runnable? = null

    fun startWatchPulseLoop(
        context: Context,
        reminder: ReminderEntity,
        strength: AlertStrength
    ) {
        stopWatchPulseLoop()
        if (strength != AlertStrength.STRONG) return
        if (!AlertPreferences.isWatchContinuousRepeatEnabled(context)) return

        val appContext = context.applicationContext
        activeWatchRepeatId = reminder.id
        var pulseCount = 0

        val runnable = object : Runnable {
            override fun run() {
                if (activeWatchRepeatId != reminder.id) return
                if (isDoNotDisturbActive(appContext)) {
                    stopWatchPulseLoop()
                    return
                }
                pulseCount++
                // Cap at 40 pulses (~5 minutes) to prevent runaway battery drain if unattended
                if (pulseCount <= 40) {
                    AlarmReceiver.postReminderNotification(
                        context = appContext,
                        reminder = reminder,
                        strength = strength,
                        dndActive = false,
                        isWatchRepulse = true
                    )
                    watchHandler.postDelayed(this, 8_000L)
                } else {
                    stopWatchPulseLoop()
                }
            }
        }
        watchRepeatRunnable = runnable
        watchHandler.postDelayed(runnable, 8_000L)
    }

    fun stopWatchPulseLoop() {
        watchRepeatRunnable?.let { watchHandler.removeCallbacks(it) }
        watchRepeatRunnable = null
        activeWatchRepeatId = -1L
    }

    fun isDoNotDisturbActive(context: Context): Boolean {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = nm.currentInterruptionFilter
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
                filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val notifSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val chosenRingtone = AlertPreferences.getRingtoneUri(context) ?: notifSound
            val vibOption = AlertPreferences.getVibrationPattern(context)

            val notifAudio = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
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
                setSound(chosenRingtone, notifAudio)
                enableVibration(vibOption != VibrationPatternOption.NONE)
                if (vibOption.pattern.isNotEmpty()) vibrationPattern = vibOption.pattern
                setBypassDnd(false)
            }

            val strongChannel = NotificationChannel(
                CHANNEL_STRONG,
                "Strong Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Continuous reminder for phone and Galaxy Watch (respects DND)"
                setSound(chosenRingtone, notifAudio)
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
        if (reminder.isCompleted) {
            cancelReminder(context, reminder.id)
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

        if (triggerTime < System.currentTimeMillis() - 10_000L) {
            return
        }

        val fireAt = maxOf(triggerTime, System.currentTimeMillis() + 500L)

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
        stopWatchPulseLoop()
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

        val nextOccurrenceCount = rule.completedOccurrences + 1
        if (rule.durationType == RepeatDurationType.COUNT && nextOccurrenceCount >= rule.repeatCount) {
            return null
        }

        val cal = Calendar.getInstance().apply { timeInMillis = currentMillis }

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
                            val nextInSameMonth = sortedDays.firstOrNull { it > today && it <= cal.getActualMaximum(Calendar.DAY_OF_MONTH) }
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

        val candidateMillis = cal.timeInMillis
        if (rule.durationType == RepeatDurationType.UNTIL_DATE && rule.repeatUntilMillis != null) {
            if (candidateMillis > rule.repeatUntilMillis) return null
        }

        return candidateMillis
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
                val reminder = dao.getReminderById(reminderId) ?: return@launch
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                if (action == AlarmScheduler.ACTION_DISMISS) {
                    AlarmScheduler.stopWatchPulseLoop()
                    nm.cancel(reminderId.toInt())
                    FullScreenAlertActivity.stopAlertEffects(context)
                    return@launch
                }

                if (action == AlarmScheduler.ACTION_SNOOZE) {
                    AlarmScheduler.stopWatchPulseLoop()
                    nm.cancel(reminderId.toInt())
                    FullScreenAlertActivity.stopAlertEffects(context)
                    val snoozedTime = System.currentTimeMillis() + 10 * 60 * 1000L
                    val updated = reminder.copy(triggerTimeMillis = snoozedTime)
                    dao.updateReminder(updated)
                    AlarmScheduler.scheduleReminder(context, updated)
                    return@launch
                }

                val strength = AlertStrength.fromName(reminder.alertStrength)
                val dndActive = AlarmScheduler.isDoNotDisturbActive(context)

                if (strength == AlertStrength.STRONG && !dndActive) {
                    FullScreenAlertActivity.startAlertEffects(context.applicationContext)
                }

                postReminderNotification(context, reminder, strength, dndActive, isWatchRepulse = false)

                if (strength == AlertStrength.STRONG && !dndActive) {
                    AlarmScheduler.startWatchPulseLoop(context.applicationContext, reminder, strength)
                }

                val converters = Converters()
                val rule = converters.jsonToRepeatRule(reminder.repeatRuleJson)
                val currentTrigger = reminder.triggerTimeMillis ?: System.currentTimeMillis()
                val nextTime = AlarmScheduler.computeNextTriggerMillis(currentTrigger, rule)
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
            isWatchRepulse: Boolean
        ) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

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

            // Cancel previous instance on re-pulse so Galaxy Watch 9 registers a brand-new alert
            if (isWatchRepulse) {
                nm.cancel(reminder.id.toInt())
            }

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

            if (!dndActive && !isWatchRepulse && (strength == AlertStrength.MEDIUM || strength == AlertStrength.STRONG)) {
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
                    upcoming.forEach { AlarmScheduler.scheduleReminder(context, it) }
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}

class FullScreenAlertActivity : ComponentActivity() {
    companion object {
        private var activeRingtone: Ringtone? = null

        fun startAlertEffects(context: Context) {
            if (AlarmScheduler.isDoNotDisturbActive(context)) return

            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val ringerMode = am.ringerMode
            val chosenUri = AlertPreferences.getRingtoneUri(context)
            val vibOption = AlertPreferences.getVibrationPattern(context)

            if (ringerMode == AudioManager.RINGER_MODE_NORMAL && chosenUri != null) {
                try {
                    if (activeRingtone?.isPlaying != true) {
                        activeRingtone = RingtoneManager.getRingtone(context, chosenUri)?.apply {
                            audioAttributes = AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                isLooping = true
                            }
                            play()
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (ringerMode != AudioManager.RINGER_MODE_SILENT &&
                vibOption != VibrationPatternOption.NONE &&
                vibOption.pattern.isNotEmpty()
            ) {
                try {
                    val pattern = vibOption.pattern
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                        vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
                    } else {
                        @Suppress("DEPRECATION")
                        val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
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
        }

        fun stopAlertEffects(context: Context? = null) {
            try {
                activeRingtone?.stop()
                activeRingtone = null
            } catch (_: Exception) {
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
            startAlertEffects(applicationContext)
        }

        setContent {
            MaterialTheme {
                FullScreenAlertScreen(
                    title = title,
                    timeText = timeText,
                    isStrong = isStrong,
                    onSnooze = {
                        AlarmScheduler.stopWatchPulseLoop()
                        stopAlertEffects(applicationContext)
                        val snoozeIntent = Intent(this, AlarmReceiver::class.java).apply {
                            action = AlarmScheduler.ACTION_SNOOZE
                            putExtra(AlarmScheduler.EXTRA_REMINDER_ID, reminderId)
                        }
                        sendBroadcast(snoozeIntent)
                        finish()
                    },
                    onDismiss = {
                        AlarmScheduler.stopWatchPulseLoop()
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
