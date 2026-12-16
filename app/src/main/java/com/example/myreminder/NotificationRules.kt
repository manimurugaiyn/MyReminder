package com.example.myreminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class NotificationRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val enabled: Boolean = true,
    val packageName: String = "",
    val appLabel: String = "",
    val keywords: List<String> = emptyList(),
    val matchAll: Boolean = false,
    val excludeKeywords: List<String> = emptyList(),
    val titleTemplate: String = "{title}",
    val delayMinutes: Int = 5,
    val repeatInterval: Int = 0,
    val repeatUnit: String = "MINUTE",
    val alertStrength: String = AlertStrength.STRONG.name,
    val dedupeMinutes: Int = 10,
    val lastTriggeredMillis: Long = 0L,
    val triggerCount: Int = 0
)

data class InstalledAppOption(
    val packageName: String,
    val label: String
)

object NotificationRuleStore {
    private const val PREFS_NAME = "myreminder_notification_rules"
    private const val KEY_RULES_JSON = "rules_json"

    fun load(context: Context): List<NotificationRule> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RULES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { idx ->
                val obj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val kwArr = obj.optJSONArray("keywords") ?: JSONArray()
                val exArr = obj.optJSONArray("excludeKeywords") ?: JSONArray()
                NotificationRule(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    name = obj.optString("name", ""),
                    enabled = obj.optBoolean("enabled", true),
                    packageName = obj.optString("packageName", ""),
                    appLabel = obj.optString("appLabel", ""),
                    keywords = (0 until kwArr.length()).mapNotNull { i -> kwArr.optString(i).trim().takeIf { it.isNotEmpty() } },
                    matchAll = obj.optBoolean("matchAll", false),
                    excludeKeywords = (0 until exArr.length()).mapNotNull { i -> exArr.optString(i).trim().takeIf { it.isNotEmpty() } },
                    titleTemplate = obj.optString("titleTemplate", "{title}").ifBlank { "{title}" },
                    delayMinutes = obj.optInt("delayMinutes", 5).coerceAtLeast(0),
                    repeatInterval = obj.optInt("repeatInterval", 0).coerceAtLeast(0),
                    repeatUnit = obj.optString("repeatUnit", "MINUTE").ifBlank { "MINUTE" },
                    alertStrength = obj.optString("alertStrength", AlertStrength.STRONG.name).ifBlank { AlertStrength.STRONG.name },
                    dedupeMinutes = obj.optInt("dedupeMinutes", 10).coerceAtLeast(1),
                    lastTriggeredMillis = obj.optLong("lastTriggeredMillis", 0L),
                    triggerCount = obj.optInt("triggerCount", 0)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, rules: List<NotificationRule>) {
        val arr = JSONArray()
        rules.forEach { rule ->
            arr.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("name", rule.name)
                    put("enabled", rule.enabled)
                    put("packageName", rule.packageName)
                    put("appLabel", rule.appLabel)
                    put("keywords", JSONArray(rule.keywords))
                    put("matchAll", rule.matchAll)
                    put("excludeKeywords", JSONArray(rule.excludeKeywords))
                    put("titleTemplate", rule.titleTemplate)
                    put("delayMinutes", rule.delayMinutes)
                    put("repeatInterval", rule.repeatInterval)
                    put("repeatUnit", rule.repeatUnit)
                    put("alertStrength", rule.alertStrength)
                    put("dedupeMinutes", rule.dedupeMinutes)
                    put("lastTriggeredMillis", rule.lastTriggeredMillis)
                    put("triggerCount", rule.triggerCount)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RULES_JSON, arr.toString())
            .apply()
    }

    fun getLaunchableApps(context: Context): List<InstalledAppOption> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolveInfos
            .mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName) return@mapNotNull null
                val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                InstalledAppOption(packageName = pkg, label = label)
            }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }
    }
}

object NotificationRuleEngine {
    const val CHANNEL_RULE_CREATED = "reminder_rule_created_v1"

    fun ensureRuleCreatedChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_RULE_CREATED,
            "Rule Alert Confirmations",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when a notification rule creates a reminder alert"
            setBypassDnd(false)
        }
        nm.createNotificationChannel(channel)
    }

    fun postRuleCreatedNotification(
        context: Context,
        reminderId: Long,
        reminderTitle: String,
        sourceAppName: String,
        receivedAtMillis: Long
    ) {
        ensureRuleCreatedChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val dndActive = AlarmScheduler.isDoNotDisturbActive(context)

        val timeFormatted = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(receivedAtMillis))
        val bodyText = "Alert created based on $sourceAppName notification received at $timeFormatted"

        val openIntent = PendingIntent.getActivity(
            context,
            (reminderId.toInt() xor 0x1234567),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ReminderWidgetProvider.EXTRA_WIDGET_ACTION, ReminderWidgetProvider.ACTION_OPEN_DETAIL)
                putExtra(ReminderWidgetProvider.EXTRA_REMINDER_ID, reminderId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_RULE_CREATED)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(reminderTitle.ifBlank { "Reminder alert created" })
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openIntent)

        if (dndActive) {
            builder.setSilent(true)
        }

        val notifId = (reminderId.toInt() xor 0x55555555).let { if (it == 0) 999999 else it }
        nm.notify(notifId, builder.build())
    }

    fun matches(
        rule: NotificationRule,
        packageName: String,
        title: String,
        text: String = ""
    ): Boolean {
        if (!rule.enabled) return false
        if (rule.packageName.isNotBlank() && !rule.packageName.equals(packageName, ignoreCase = true)) {
            return false
        }
        val combined = "$title $text".lowercase(Locale.getDefault()).trim()
        if (rule.excludeKeywords.any { ex ->
                ex.isNotBlank() && combined.contains(ex.lowercase(Locale.getDefault()))
            }
        ) {
            return false
        }
        val activeKeywords = rule.keywords.map { it.trim().lowercase(Locale.getDefault()) }.filter { it.isNotEmpty() }
        if (activeKeywords.isEmpty()) return true
        return if (rule.matchAll) {
            activeKeywords.all { kw -> combined.contains(kw) }
        } else {
            activeKeywords.any { kw -> combined.contains(kw) }
        }
    }

    fun formatTitle(
        rule: NotificationRule,
        appLabel: String,
        title: String,
        text: String = ""
    ): String {
        val cleanTitle = title.trim()
        val cleanText = text.trim()
        val cleanApp = appLabel.trim().ifBlank { rule.appLabel.trim() }.ifBlank { rule.packageName }
        val fallback = when {
            cleanTitle.isNotEmpty() && cleanText.isNotEmpty() -> "$cleanTitle: $cleanText"
            cleanTitle.isNotEmpty() -> cleanTitle
            cleanText.isNotEmpty() -> cleanText
            else -> rule.name.ifBlank { "Notification from $cleanApp" }
        }
        val rendered = rule.titleTemplate
            .replace("{title}", cleanTitle.ifBlank { cleanText }.ifBlank { fallback })
            .replace("{text}", cleanText.ifBlank { cleanTitle })
            .replace("{app}", cleanApp)
            .trim()
        return rendered.ifBlank { fallback }.take(140)
    }

    suspend fun createReminderSuspend(
        context: Context,
        rule: NotificationRule,
        packageName: String,
        appLabel: String,
        title: String,
        text: String = "",
        now: Long = System.currentTimeMillis()
    ) {
        val db = ReminderDatabase.getInstance(context)
        val dao = db.reminderDao()
        val converters = Converters()

        val resolvedAppName = appLabel.trim().ifBlank { rule.appLabel.trim() }.ifBlank { packageName }
        val reminderTitle = formatTitle(rule, resolvedAppName, title, text)
        val triggerMillis = now + rule.delayMinutes.coerceAtLeast(0) * 60_000L
        val repeatUnit = if (rule.repeatInterval > 0) {
            runCatching { RepeatUnit.valueOf(rule.repeatUnit) }.getOrDefault(RepeatUnit.MINUTE)
        } else {
            RepeatUnit.NONE
        }
        val repeatRule = RepeatRule(
            enabled = rule.repeatInterval > 0 && repeatUnit != RepeatUnit.NONE,
            interval = rule.repeatInterval.coerceAtLeast(1),
            unit = repeatUnit
        )

        val entity = ReminderEntity(
            title = reminderTitle,
            triggerTimeMillis = triggerMillis,
            repeatRuleJson = converters.repeatRuleToJson(repeatRule),
            placeName = resolvedAppName,
            categoryId = 1L,
            alertStrength = rule.alertStrength,
            createdAtMillis = now,
            lastModifiedMillis = now
        )
        val newId = dao.insertReminder(entity)
        val saved = entity.copy(id = newId)
        AlarmScheduler.scheduleReminder(context, saved)
        ReminderWidgetProvider.notifyAllWidgets(context)

        postRuleCreatedNotification(
            context = context,
            reminderId = newId,
            reminderTitle = reminderTitle,
            sourceAppName = resolvedAppName,
            receivedAtMillis = now
        )
    }

    fun createReminder(
        context: Context,
        rule: NotificationRule,
        packageName: String,
        appLabel: String,
        title: String,
        text: String = "",
        now: Long = System.currentTimeMillis()
    ) {
        runBlocking(Dispatchers.IO) {
            createReminderSuspend(
                context = context,
                rule = rule,
                packageName = packageName,
                appLabel = appLabel,
                title = title,
                text = text,
                now = now
            )
        }
    }

    fun handle(context: Context, sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == context.packageName) return
        if (sbn.isOngoing) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString().orEmpty()
        val text = (extras.getCharSequence("android.bigText")
            ?: extras.getCharSequence("android.text")
            ?: extras.getCharSequence("android.subText"))?.toString().orEmpty()

        if (title.isBlank() && text.isBlank()) return

        val resolvedAppLabel = runCatching {
            val ai = context.packageManager.getApplicationInfo(pkg, 0)
            context.packageManager.getApplicationLabel(ai)?.toString()?.trim().orEmpty()
        }.getOrDefault("")

        val now = if (sbn.postTime > 0L) sbn.postTime else System.currentTimeMillis()

        runBlocking(Dispatchers.IO) {
            processNotificationSuspend(
                context = context.applicationContext,
                pkg = pkg,
                title = title,
                text = text,
                resolvedAppLabel = resolvedAppLabel,
                now = now
            )
        }
    }

    suspend fun processNotificationSuspend(
        context: Context,
        pkg: String,
        title: String,
        text: String = "",
        resolvedAppLabel: String,
        now: Long = System.currentTimeMillis()
    ) {
        val rules = NotificationRuleStore.load(context)
        if (rules.isEmpty()) return

        var changed = false
        val updatedRules = rules.map { rule ->
            if (!matches(rule, pkg, title, text)) {
                rule
            } else {
                val dedupeWindowMs = rule.dedupeMinutes.coerceAtLeast(1) * 60_000L
                if (rule.lastTriggeredMillis > 0L && (now - rule.lastTriggeredMillis) < dedupeWindowMs) {
                    rule
                } else {
                    createReminderSuspend(
                        context = context,
                        rule = rule,
                        packageName = pkg,
                        appLabel = resolvedAppLabel.ifBlank { rule.appLabel },
                        title = title,
                        text = text,
                        now = now
                    )
                    changed = true
                    rule.copy(
                        lastTriggeredMillis = now,
                        triggerCount = rule.triggerCount + 1
                    )
                }
            }
        }
        if (changed) {
            NotificationRuleStore.save(context, updatedRules)
        }
    }
}

class IncomingNotificationListener : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg == applicationContext.packageName) return
        if (sbn.isOngoing) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString().orEmpty()
        val text = (extras.getCharSequence("android.bigText")
            ?: extras.getCharSequence("android.text")
            ?: extras.getCharSequence("android.subText"))?.toString().orEmpty()

        if (title.isBlank() && text.isBlank()) return

        val resolvedAppLabel = runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai)?.toString()?.trim().orEmpty()
        }.getOrDefault("")

        val now = if (sbn.postTime > 0L) sbn.postTime else System.currentTimeMillis()

        serviceScope.launch {
            NotificationRuleEngine.processNotificationSuspend(
                context = applicationContext,
                pkg = pkg,
                title = title,
                text = text,
                resolvedAppLabel = resolvedAppLabel,
                now = now
            )
        }
    }
}