package com.example.myreminder

import android.content.Context
import android.graphics.Rect
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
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

    private val DAY_PREFIX_REGEX = Regex(
        "^(mon|monday|tue|tues|tuesday|wed|wednesday|thu|thur|thurs|thursday|fri|friday|sat|saturday|sun|sunday|today|tomorrow)\\b",
        RegexOption.IGNORE_CASE
    )

    private val DATE_LINE_REGEX = Regex(
        "^(?:(?:mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)[a-z]*,?\\s+)?(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?\\s+\\d{1,2}(?:,?\\s+\\d{4})?(?:,?\\s+\\d{1,2}:\\d{2}\\s*[ap]\\.?m\\.?)?$",
        RegexOption.IGNORE_CASE
    )

    private val MONTH_HEADER_REGEX = Regex(
        "^(jan|january|feb|february|mar|march|apr|april|may|jun|june|jul|july|aug|august|sep|sept|september|oct|october|nov|november|dec|december)(\\s+\\d{4})?$",
        RegexOption.IGNORE_CASE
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
            val visionText = recognizeVisionText(context, recognizer, uri) ?: continue

            // Sort all ML Kit lines strictly top-to-bottom by bounding box Y-coordinate
            val sortedLines = visionText.textBlocks
                .flatMap { it.lines }
                .sortedBy { it.boundingBox?.top ?: 0 }

            val mergedRows = mergeSameRowLines(sortedLines)

            var pendingTitleLines = mutableListOf<String>()
            var pendingTimeMillis: Long? = null

            fun flushCard() {
                if (pendingTitleLines.isNotEmpty()) {
                    val fullTitle = pendingTitleLines.joinToString(" ").trim()
                    if (isValidReminderTitle(fullTitle)) {
                        val key = fullTitle.lowercase(Locale.getDefault())
                        if (seenTitles.add(key)) {
                            candidates.add(
                                ImportedReminderCandidate(
                                    title = fullTitle,
                                    triggerTimeMillis = pendingTimeMillis,
                                    isSelected = true
                                )
                            )
                        }
                    }
                }
                pendingTitleLines = mutableListOf()
                pendingTimeMillis = null
            }

            for (rowText in mergedRows) {
                val cleaned = cleanOcrLine(rowText)
                if (cleaned.isBlank()) continue

                // 1. Section headers like "Past", "Upcoming", "May", "Apr 2027", "+ Add reminder" end any card
                if (isSectionOrNoise(cleaned)) {
                    flushCard()
                    continue
                }

                // 2. Metadata lines inside a card ("Every year on...", "My reminders") complete the card
                if (isMetadataLine(cleaned)) {
                    flushCard()
                    continue
                }

                // 3. Date/time line ("Thu, Dec 17, 9:00 AM", "Mon, Jan 11, 2027, 9:00 AM", "Tomorrow, 10:00 AM")
                val parsedDate = parseDateLine(cleaned)
                if (parsedDate != null) {
                    if (pendingTitleLines.isNotEmpty()) {
                        pendingTimeMillis = parsedDate
                    }
                    // Never allow a date line to become a reminder title
                    continue
                }

                // 4. If we already parsed a date for the previous card, this line starts a NEW reminder card
                if (pendingTimeMillis != null) {
                    flushCard()
                }

                // 5. Title line (can wrap across 1-2 lines in Samsung Reminder)
                if (pendingTitleLines.size < 2) {
                    pendingTitleLines.add(cleaned)
                } else {
                    flushCard()
                    pendingTitleLines.add(cleaned)
                }
            }
            flushCard()
        }
        return candidates
    }

    private fun mergeSameRowLines(lines: List<Text.Line>): List<String> {
        if (lines.isEmpty()) return emptyList()
        val result = mutableListOf<String>()
        var currentGroup = mutableListOf<Text.Line>()
        var currentTop = lines.first().boundingBox?.top ?: 0

        for (line in lines) {
            val box: Rect? = line.boundingBox
            val top = box?.top ?: currentTop
            if (kotlin.math.abs(top - currentTop) <= 14 && currentGroup.isNotEmpty()) {
                currentGroup.add(line)
            } else {
                if (currentGroup.isNotEmpty()) {
                    val joined = currentGroup
                        .sortedBy { it.boundingBox?.left ?: 0 }
                        .joinToString(" ") { it.text.trim() }
                    result.add(joined)
                }
                currentGroup = mutableListOf(line)
                currentTop = top
            }
        }
        if (currentGroup.isNotEmpty()) {
            val joined = currentGroup
                .sortedBy { it.boundingBox?.left ?: 0 }
                .joinToString(" ") { it.text.trim() }
            result.add(joined)
        }
        return result
    }

    private fun cleanOcrLine(raw: String): String {
        return raw
            .replace(Regex("^[○◯oO0•\\-*]+\\s+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun isSectionOrNoise(line: String): Boolean {
        if (line.length < 2 || line.length > 140) return true
        val lower = line.lowercase(Locale.getDefault()).trim()

        val noise = setOf(
            "reminders", "my reminders", "today", "scheduled", "all", "completed",
            "flagged", "search", "edit", "done", "cancel", "save", "add reminder",
            "+ add reminder", "new reminder", "no reminders", "earlier", "upcoming",
            "overdue", "past", "later", "someday", "voice note", "import shots"
        )
        if (lower in noise) return true
        if (lower.contains("add reminder")) return true
        if (MONTH_HEADER_REGEX.matches(lower)) return true
        if (Regex("^\\d{1,2}:\\d{2}(\\s*[ap]\\.?m\\.?)?$").matches(lower)) return true
        if (Regex("^\\d{1,3}%$").matches(lower)) return true
        if (Regex("^[\\W\\d_]+$").matches(lower)) return true
        return false
    }

    private fun isMetadataLine(line: String): Boolean {
        val lower = line.lowercase(Locale.getDefault()).trim()
        if (lower.startsWith("every ") || lower.startsWith("repeats ") || lower.contains("every year") || lower.contains("every month") || lower.contains("every week") || lower.contains("every day")) {
            return true
        }
        if (lower.endsWith("my reminders") || lower.endsWith("family") || lower.endsWith("tasks") || lower.endsWith("doctors appointment")) {
            return true
        }
        return false
    }

    private fun isValidReminderTitle(title: String): Boolean {
        if (title.length < 2) return false
        if (parseDateLine(title) != null) return false
        if (isSectionOrNoise(title) || isMetadataLine(title)) return false
        return true
    }

    private fun parseDateLine(line: String): Long? {
        val lower = line.lowercase(Locale.getDefault()).trim()

        // Must look like a date/time line (starts with day name, month name, Today/Tomorrow, or is pure time)
        val hasTime = Regex("\\d{1,2}:\\d{2}\\s*[ap]\\.?m\\.?").containsMatchIn(lower)
        val startsWithDayOrMonth = DAY_PREFIX_REGEX.containsMatchIn(lower) || DATE_LINE_REGEX.matches(lower)
        if (!hasTime && !startsWithDayOrMonth) return null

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

        val dateRegex = Regex("(?:(?:mon|tue|tues|wed|thu|thur|thurs|fri|sat|sun)[a-z]*,?\\s+)?([a-z]{3,9})\\.?\\s+(\\d{1,2})(?:,?\\s+(\\d{4}))?")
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

        if (timeMatch != null && lower.length <= 16) {
            if (cal.timeInMillis <= now.timeInMillis) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            return cal.timeInMillis
        }

        return null
    }

    private suspend fun recognizeVisionText(
        context: Context,
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        uri: Uri
    ): Text? = suspendCoroutine { continuation ->
        try {
            val image = InputImage.fromFilePath(context, uri)
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    continuation.resume(visionText)
                }
                .addOnFailureListener {
                    continuation.resume(null)
                }
        } catch (e: Exception) {
            continuation.resume(null)
        }
    }
}
