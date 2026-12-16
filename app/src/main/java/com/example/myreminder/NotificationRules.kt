package com.example.myreminder

import android.app.Notification
import android.content.Context
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * "When a notification arrives that matches X, create a reminder."
 * Similar to a Samsung Routine / Bixby quick command, but built into MyReminder.
 */
data class NotificationRule(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val enabled: Boolean = true,
    /** Empty = any app */
    val packageName: String = "",
    val appLabel: String = "",
    val keywords: List<String> = emptyList(),
    /** false = any keyword matches, true = all keywords must match */
    val matchAll: Boolean = false,
    val excludeKeywords: List<String> = emptyList(),
    /** Placeholders: {title} {text} {app} */
    val titleTemplate: String = "{title}",
    val delayMinutes: Int = 5,
    /** 0 = do not repeat */
    val repeatInterval: Int = 0,
    /** MINUTE, HOUR or DAY */
    val repeatUnit: String = "MINUTE",
    val alertStrength: String = AlertStrength.STRONG.name,
    /** Ignore the same notification again for this many minutes */
    val dedupeMinutes: Int = 10,
    val lastTriggeredMillis: Long = 0L,
    val triggerCount: Int = 0
)

object NotificationRuleStore {
    private const val PREFS = "notification_rules"
    private const val KEY = "rules_json"

    @Synchronized
    fun load(context: Context): List<NotificationRule> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun save(context: Context, rules: List<NotificationRule>) {
        val arr = JSONArray()
        rules.forEach { arr.put(toJson(it)) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    fun recordTrigger(context: Context, ruleId: String, now: Long) {
        val updated = load(context).map {
            if (it.id == ruleId) it.copy(lastTriggeredMillis = now, triggerCount = it.triggerCount + 1) else it
        }
        save(context, updated)
    }

    private fun listToJson(list: List<String>): JSONArray {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        return arr
    }

    private fun jsonToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { arr.getString(it) }
    }

    private fun toJson(r: NotificationRule) = JSONObject().apply {
        put("id", r.id)
        put("name", r.name)
        put("enabled", r.enabled)
        put("packageName", r.packageName)
        put("appLabel", r.appLabel)
        put("keywords", listToJson(r.keywords))
        put("matchAll", r.matchAll)
        put("excludeKeywords", listToJson(r.excludeKeywords))
        put("titleTemplate", r.titleTemplate)
        put("delayMinutes", r.delayMinutes)
        put("repeatInterval", r.repeatInterval)
        put("repeatUnit", r.repeatUnit)
        put("alertStrength", r.alertStrength)
        put("dedupeMinutes", r.dedupeMinutes)
        put("lastTriggeredMillis", r.lastTriggeredMillis)
        put("triggerCount", r.triggerCount)
    }

    private fun fromJson(o: JSONObject) = NotificationRule(
        id = o.optString("id", UUID.randomUUID().toString()),
        name = o.optString("name", ""),
        enabled = o.optBoolean("enabled", true),
        packageName = o.optString("packageName", ""),
        appLabel = o.optString("appLabel", ""),
        keywords = jsonToList(o.optJSONArray("keywords")),
        matchAll = o.optBoolean("matchAll", false),
        excludeKeywords = jsonToList(o.optJSONArray("excludeKeywords")),
        titleTemplate = o.optString("titleTemplate", "{title}"),
        delayMinutes = o.optInt("delayMinutes", 5),
        repeatInterval = o.optInt("repeatInterval", 0),
        repeatUnit = o.optString("repeatUnit", "MINUTE"),
        alertStrength = o.optString("alertStrength", AlertStrength.STRONG.name),
        dedupeMinutes = o.optInt("dedupeMinutes", 10),
        lastTriggeredMillis = o.optLong("lastTriggeredMillis", 0L),
        triggerCount = o.optInt("triggerCount", 0)
    )
}

object NotificationRuleEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val SEEN_PREFS = "notification_rule_seen"
    private const val SEEN_KEY = "seen_entries"
    private val seenCache = ConcurrentHashMap<String, Long>()
    private var seenLoaded = false

    @Synchronized
    private fun ensureSeenLoaded(context: Context) {
        if (seenLoaded) return
        seenLoaded = true
        val raw = context.getSharedPreferences(SEEN_PREFS, Context.MODE_PRIVATE)
            .getString(SEEN_KEY, null) ?: return
        raw.split(";").forEach { entry ->
            val sepIdx = entry.lastIndexOf('|')
            if (sepIdx > 0) {
                val k = entry.substring(0, sepIdx)
                val ts = entry.substring(sepIdx + 1).toLongOrNull()
                if (ts != null) seenCache[k] = ts
            }
        }
    }

    @Synchronized
    private fun persistSeen(context: Context) {
        val serialized = seenCache.entries
            .sortedByDescending { it.value }
            .take(400)
            .joinToString(";") { "${it.key}|${it.value}" }
        context.getSharedPreferences(SEEN_PREFS, Context.MODE_PRIVATE)
            .edit().putString(SEEN_KEY, serialized).apply()
    }

    private fun contentFingerprint(title: String, text: String, big: String): String {
        val normalized = "$title|$text|$big"
            .lowercase(Locale.getDefault())
            .replace(Regex("\\b\\d+\\s+(new|unread)\\b.*"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return normalized.hashCode().toString()
    }

    /** Used by the service and by the "Test rule" box in the editor. */
    fun matches(rule: NotificationRule, packageName: String, haystackLower: String): Boolean {
        if (rule.packageName.isNotBlank() && rule.packageName != packageName) return false
        val include = rule.keywords.map { it.trim().lowercase(Locale.getDefault()) }.filter { it.isNotEmpty() }
        val exclude = rule.excludeKeywords.map { it.trim().lowercase(Locale.getDefault()) }.filter { it.isNotEmpty() }
        if (exclude.any { haystackLower.contains(it) }) return false
        if (include.isEmpty()) return rule.packageName.isNotBlank()
        return if (rule.matchAll) include.all { haystackLower.contains(it) }
        else include.any { haystackLower.contains(it) }
    }

    fun handle(context: Context, sbn: StatusBarNotification) {
        // Never react to our own reminder alerts (would loop forever)
        if (sbn.packageName == context.packageName) return
        val n = sbn.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val rules = NotificationRuleStore.load(context).filter { it.enabled }
        if (rules.isEmpty()) return

        val appCtx = context.applicationContext
        ensureSeenLoaded(appCtx)

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val sub = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString("\n") { it.toString() }.orEmpty()

        val haystack = listOf(title, text, big, sub, lines)
            .joinToString("\n").lowercase(Locale.getDefault())
        val now = System.currentTimeMillis()
        val fp = contentFingerprint(title, text, big)
        var dirty = false

        for (rule in rules) {
            if (!matches(rule, sbn.packageName, haystack)) continue

            val windowMillis = rule.dedupeMinutes.coerceAtLeast(1) * 60_000L
            val notifKey = "notif_${rule.id}_${sbn.key.hashCode()}_${sbn.postTime}"
            val activeSbnKey = "sbn_${rule.id}_${sbn.key.hashCode()}"
            val contentKey = "fp_${rule.id}_${sbn.packageName}_$fp"

            val lastExact = seenCache[notifKey]
            val lastSbn = seenCache[activeSbnKey]
            val lastContent = seenCache[contentKey]

            if (lastExact != null ||
                (lastSbn != null && now - lastSbn < windowMillis) ||
                (lastContent != null && now - lastContent < windowMillis)
            ) {
                continue
            }

            seenCache[notifKey] = now
            seenCache[activeSbnKey] = now
            seenCache[contentKey] = now
            dirty = true

            createReminder(
                appCtx,
                rule,
                title,
                text.ifBlank { big },
                sbn.packageName
            )
        }

        if (dirty) {
            prune(now)
            persistSeen(appCtx)
        }
    }

    private fun prune(now: Long) {
        if (seenCache.size < 300) return
        val cutoff = now - 24 * 60 * 60_000L
        seenCache.entries.removeIf { it.value < cutoff }
    }

    private fun createReminder(
        ctx: Context,
        rule: NotificationRule,
        notifTitle: String,
        notifText: String,
        pkg: String
    ) {
        scope.launch {
            try {
                val appLabel = rule.appLabel.ifBlank {
                    runCatching {
                        val pm = ctx.packageManager
                        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    }.getOrDefault(pkg)
                }
                var title = rule.titleTemplate.ifBlank { "{title}" }
                    .replace("{title}", notifTitle)
                    .replace("{text}", notifText)
                    .replace("{app}", appLabel)
                title = title.replace(Regex("\\s+"), " ").trim().take(140)
                if (title.isBlank()) title = rule.name.ifBlank { "Notification reminder" }

                val now = System.currentTimeMillis()
                val trigger = now + rule.delayMinutes.coerceAtLeast(0) * 60_000L + 3_000L

                val repeat = if (rule.repeatInterval > 0) {
                    RepeatRule(
                        enabled = true,
                        interval = rule.repeatInterval,
                        unit = when (rule.repeatUnit) {
                            "HOUR" -> RepeatUnit.HOUR
                            "DAY" -> RepeatUnit.DAY
                            else -> RepeatUnit.MINUTE
                        }
                    )
                } else {
                    RepeatRule()
                }

                val entity = ReminderEntity(
                    title = title,
                    triggerTimeMillis = trigger,
                    alertStrength = rule.alertStrength,
                    repeatRuleJson = Converters().repeatRuleToJson(repeat),
                    createdAtMillis = now,
                    lastModifiedMillis = now
                )
                val dao = ReminderDatabase.getInstance(ctx).reminderDao()
                val id = dao.insertReminder(entity)
                val saved = entity.copy(id = id)
                AlarmScheduler.scheduleReminder(ctx, saved)
                ReminderWidgetProvider.notifyAllWidgets(ctx)
                NotificationRuleStore.recordTrigger(ctx, rule.id, now)
            } catch (_: Exception) {
                // Never crash the listener service
            }
        }
    }
}