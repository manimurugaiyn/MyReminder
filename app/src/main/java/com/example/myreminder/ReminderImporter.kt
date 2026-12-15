package com.example.myreminder

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

data class ImportedReminderCandidate(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val triggerTimeMillis: Long? = null,
    val isSelected: Boolean = true
)

object ReminderImporter {

    private val MONTH_MAP = mapOf(
        "jan" to Calendar.JANUARY, "january" to Calendar.JANUARY,
        "feb" to Calendar.FEBRUARY, "february" to Calendar.FEBRUARY,
        "mar" to Calendar.MARCH, "march" to Calendar.MARCH,
        "apr" to Calendar.APRIL, "april" to Calendar.APRIL,
        "may" to Calendar.MAY,
        "jun" to Calendar.JUNE, "june" to Calendar.JUNE,
        "jul" to Calendar.JULY, "july" to Calendar.JULY,
        "aug" to Calendar.AUGUST, "august" to Calendar.AUGUST,
        "sep" to Calendar.SEPTEMBER, "sept" to Calendar.SEPTEMBER, "september" to Calendar.SEPTEMBER,
        "oct" to Calendar.OCTOBER, "october" to Calendar.OCTOBER,
        "nov" to Calendar.NOVEMBER, "november" to Calendar.NOVEMBER,
        "dec" to Calendar.DECEMBER, "december" to Calendar.DECEMBER
    )

    fun parseVoiceInput(rawText: String): Pair<String, Long?> {
        val cleaned = rawText.trim()
        if (cleaned.isBlank()) return "" to null

        val lower = cleaned.lowercase(Locale.getDefault())
        val cal = Calendar.getInstance().apply {
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var hasDetectedTime = false
        var titleCandidate = cleaned

        val inRegex = Regex("\\bin\\s+(\\d+)\\s+(minute|minutes|min|mins|hour|hours|hr|hrs)\\b")
        inRegex.find(lower)?.let { match ->
            val amount = match.groupValues[1].toIntOrNull() ?: 0
            val unit = match.groupValues[2]
            if (amount > 0) {
                if (unit.startsWith("hour") || unit.startsWith("hr")) {
                    cal.add(Calendar.HOUR_OF_DAY, amount)
                } else {
                    cal.add(Calendar.MINUTE, amount)
                }
                hasDetectedTime = true
                titleCandidate = titleCandidate.replace(match.value, "", ignoreCase = true)
            }
        }

        if (lower.contains("tomorrow")) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(Regex("\\btomorrow\\b", RegexOption.IGNORE_CASE), "")
        } else if (lower.contains("tonight")) {
            cal.set(Calendar.HOUR_OF_DAY, 20)
            cal.set(Calendar.MINUTE, 0)
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(Regex("\\btonight\\b", RegexOption.IGNORE_CASE), "")
        } else if (lower.contains("today")) {
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(Regex("\\btoday\\b", RegexOption.IGNORE_CASE), "")
        }

        val timeRegex = Regex("\\b(?:at\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(a\\.?m\\.?|p\\.?m\\.?)\\b")
        timeRegex.find(lower)?.let { match ->
            var hour = match.groupValues[1].toIntOrNull() ?: 9
            val minute = match.groupValues[2].toIntOrNull() ?: 0
            val ampm = match.groupValues[3].replace(".", "")

            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0

            cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
            if (!lower.contains("tomorrow") && !lower.contains("today") && cal.timeInMillis <= System.currentTimeMillis()) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            hasDetectedTime = true
            titleCandidate = titleCandidate.replace(match.value, "", ignoreCase = true)
        }

        val finalTitle = titleCandidate
            .replace(Regex("\\s+"), " ")
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
            .ifBlank { cleaned }

        return finalTitle to (if (hasDetectedTime) cal.timeInMillis else null)
    }

    suspend fun extractRemindersFromScreenshots(
        context: Context,
        uris: List<Uri>
    ): List<ImportedReminderCandidate> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val candidates = mutableListOf<ImportedReminderCandidate>()
        val seenTitles = mutableSetOf<String>()

        for (uri in uris) {
            val rawText = recognizeTextFromUri(context, recognizer, uri)
            val lines = rawText.lines().map { cleanOcrLine(it) }.filter { it.isNotBlank() }

            var pendingTitle: String? = null
            var pendingTimeMillis: Long? = null

            fun flushPending() {
                val title = pendingTitle?.trim()
                if (!title.isNullOrBlank() && title.length >= 2) {
                    val key = title.lowercase(Locale.getDefault())
                    if (seenTitles.add(key)) {
                        candidates.add(
                            ImportedReminderCandidate(
                                title = title,
                                triggerTimeMillis = pendingTimeMillis,
                                isSelected = true
                            )
                        )
                    }
                }
                pendingTitle = null
                pendingTimeMillis = null
            }

            for (line in lines) {
                if (isNoiseOrSectionHeader(line)) {
                    flushPending()
                    continue
                }

                if (isRepeatOrCategoryLine(line)) {
                    continue
                }

                val parsedDateMillis = parseSamsungReminderDateLine(line)
                if (parsedDateMillis != null) {
                    if (pendingTitle != null) {
                        pendingTimeMillis = parsedDateMillis
                        flushPending()
                    }
                    continue
                }

                if (pendingTitle != null) {
                    flushPending()
                }
                pendingTitle = line
            }
            flushPending()
        }
        return candidates
    }

    private fun cleanOcrLine(raw: String): String {
        return raw
            .replace(Regex("^[○◯oO0•\\-*]+\\s+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun isNoiseOrSectionHeader(line: String): Boolean {
        if (line.length < 2 || line.length > 140) return true
        val lower = line.lowercase(Locale.getDefault()).trim()

        val exactNoise = setOf(
            "reminders", "my reminders", "today", "scheduled", "all", "completed",
            "flagged", "search", "edit", "done", "cancel", "save", "add reminder",
            "+ add reminder", "new reminder", "no reminders", "earlier", "upcoming",
            "overdue", "past", "later", "someday"
        )
        if (lower in exactNoise) return true

        if (Regex("^(jan|january|feb|february|mar|march|apr|april|may|jun|june|jul|july|aug|august|sep|sept|september|oct|october|nov|november|dec|december)(\\s+\\d{4})?$").matches(lower)) {
            return true
        }

        if (Regex("^\\d{1,2}:\\d{2}(\\s*[ap]\\.?m\\.?)?$").matches(lower)) return true
        if (Regex("^\\d{1,3}%$").matches(lower)) return true
        if (Regex("^[\\W\\d_]+$").matches(lower)) return true

        return false
    }

    private fun isRepeatOrCategoryLine(line: String): Boolean {
        val lower = line.lowercase(Locale.getDefault()).trim()
        if (lower.startsWith("every ")) return true
        if (lower.startsWith("repeats ")) return true
        if (lower == "my reminders" || lower == "family" || lower == "tasks" || lower == "doctors appointment") {
            return true
        }
        return false
    }

    private fun parseSamsungReminderDateLine(line: String): Long? {
        val lower = line.lowercase(Locale.getDefault()).trim()

        val timeRegex = Regex("(\\d{1,2}):(\\d{2})\\s*(a\\.?m\\.?|p\\.?m\\.?)")
        val timeMatch = timeRegex.find(lower)
        var hour = 9
        var minute = 0
        if (timeMatch != null) {
            hour = timeMatch.groupValues[1].toIntOrNull() ?: 9
            minute = timeMatch.groupValues[2].toIntOrNull() ?: 0
            val ampm = timeMatch.groupValues[3].replace(".", "")
            if (ampm == "pm" && hour in 1..11) hour += 12
            if (ampm == "am" && hour == 12) hour = 0
        }

        val now = Calendar.getInstance()
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (lower.startsWith("tomorrow")) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            return cal.timeInMillis
        }

        if (lower.startsWith("today")) {
            return cal.timeInMillis
        }

        val dateRegex = Regex("(?:(?:mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)[a-z]*,?\\s+)?([a-z]{3,9})\\s+(\\d{1,2})(?:,?\\s+(\\d{4}))?")
        val dateMatch = dateRegex.find(lower)
        if (dateMatch != null) {
            val monthStr = dateMatch.groupValues[1]
            val month = MONTH_MAP[monthStr] ?: return null
            val day = dateMatch.groupValues[2].toIntOrNull() ?: return null
            val explicitYear = dateMatch.groupValues[3].toIntOrNull()

            cal.set(Calendar.MONTH, month)
            cal.set(Calendar.DAY_OF_MONTH, day.coerceIn(1, 31))
            if (explicitYear != null) {
                cal.set(Calendar.YEAR, explicitYear)
            } else {
                cal.set(Calendar.YEAR, now.get(Calendar.YEAR))
                if (cal.timeInMillis < now.timeInMillis - 24 * 60 * 60 * 1000L) {
                    cal.add(Calendar.YEAR, 1)
                }
            }
            return cal.timeInMillis
        }

        if (timeMatch != null && lower.length <= 12) {
            if (cal.timeInMillis <= now.timeInMillis) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }

        return null
    }

    private suspend fun recognizeTextFromUri(
        context: Context,
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        uri: Uri
    ): String = suspendCoroutine { continuation ->
        try {
            val image = InputImage.fromFilePath(context, uri)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    continuation.resume(visionText.text ?: "")
                }
                .addOnFailureListener {
                    continuation.resume("")
                }
        } catch (e: Exception) {
            continuation.resume("")
        }
    }
}
