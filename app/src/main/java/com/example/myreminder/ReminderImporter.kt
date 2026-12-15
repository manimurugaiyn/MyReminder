package com.example.myreminder

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlin.math.abs

data class ImportedReminderCandidate(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val triggerTimeMillis: Long? = null,
    val repeatRule: RepeatRule = RepeatRule(),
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

    private data class OcrRow(
        val top: Int,
        val bottom: Int,
        val left: Int,
        val text: String
    )

    suspend fun extractRemindersFromScreenshots(
        context: Context,
        uris: List<Uri>
    ): List<ImportedReminderCandidate> {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val candidates = mutableListOf<ImportedReminderCandidate>()
        val seenTitles = mutableSetOf<String>()

        for (uri in uris) {
            val rows = extractOrderedRowsFromImage(context, recognizer, uri)
            if (rows.isEmpty()) continue

            // Group rows into single reminder cards using vertical gap between lines.
            // Inside one Samsung Reminder card, title -> date -> repeat are tightly spaced (~8-28px apart),
            // whereas separate cards have a larger gap (>36px) or start with a checkbox/new title after date/repeat.
            val cards = mutableListOf<MutableList<OcrRow>>()
            var currentCard = mutableListOf<OcrRow>()

            for (row in rows) {
                val cleaned = cleanOcrLine(row.text)
                if (cleaned.isBlank() || isSectionOrNoise(cleaned)) {
                    if (currentCard.isNotEmpty()) {
                        cards.add(currentCard)
                        currentCard = mutableListOf()
                    }
                    continue
                }

                if (currentCard.isEmpty()) {
                    currentCard.add(row.copy(text = cleaned))
                    continue
                }

                val prev = currentCard.last()
                val verticalGap = row.top - prev.bottom
                val lineHeight = (prev.bottom - prev.top).coerceAtLeast(24)

                val prevIsMeta = isRepeatLine(prev.text) || isCategoryLine(prev.text)
                val prevIsDate = parseDateLine(prev.text) != null
                val currIsDate = parseDateLine(cleaned) != null
                val currIsMeta = isRepeatLine(cleaned) || isCategoryLine(cleaned)

                val startsNewCard = when {
                    prevIsMeta && !isCategoryLine(cleaned) -> true
                    prevIsDate && !currIsMeta -> true
                    verticalGap > (lineHeight * 1.35).toInt() && !currIsDate && !currIsMeta -> true
                    else -> false
                }

                if (startsNewCard) {
                    cards.add(currentCard)
                    currentCard = mutableListOf(row.copy(text = cleaned))
                } else {
                    currentCard.add(row.copy(text = cleaned))
                }
            }
            if (currentCard.isNotEmpty()) {
                cards.add(currentCard)
            }

            // Convert each grouped card into ONE single ImportedReminderCandidate
            for (card in cards) {
                val titleParts = mutableListOf<String>()
                var detectedTime: Long? = null
                var detectedRepeat = RepeatRule()

                for (r in card) {
                    val line = r.text
                    if (isCategoryLine(line)) continue
                    if (isRepeatLine(line)) {
                        detectedRepeat = parseRepeatLine(line)
                        continue
                    }
                    val parsedDate = parseDateLine(line)
                    if (parsedDate != null) {
                        if (detectedTime == null) {
                            detectedTime = parsedDate
                        }
                        continue
                    }
                    titleParts.add(line)
                }

                val fullTitle = titleParts.joinToString(" ").replace(Regex("\\s+"), " ").trim()
                if (isValidReminderTitle(fullTitle)) {
                    val key = fullTitle.lowercase(Locale.getDefault())
                    if (seenTitles.add(key)) {
                        candidates.add(
                            ImportedReminderCandidate(
                                title = fullTitle,
                                triggerTimeMillis = detectedTime,
                                repeatRule = detectedRepeat,
                                isSelected = true
                            )
                        )
                    }
                }
            }
        }
        return candidates
    }

    private suspend fun extractOrderedRowsFromImage(
        context: Context,
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        uri: Uri
    ): List<OcrRow> {
        val fullBitmap = decodeFullBitmap(context, uri) ?: return emptyList()
        val width = fullBitmap.width
        val height = fullBitmap.height

        val sliceHeight = (width * 2.2).toInt().coerceAtLeast(1200)
        val overlap = 260
        val rawRows = mutableListOf<OcrRow>()

        if (height <= sliceHeight) {
            processBitmap(recognizer, fullBitmap)?.let {
                rawRows.addAll(extractRowsFromVisionText(it, 0))
            }
        } else {
            var yOffset = 0
            while (yOffset < height) {
                val cropH = minOf(sliceHeight, height - yOffset)
                val slice = Bitmap.createBitmap(fullBitmap, 0, yOffset, width, cropH)
                processBitmap(recognizer, slice)?.let {
                    rawRows.addAll(extractRowsFromVisionText(it, yOffset))
                }
                if (slice !== fullBitmap) slice.recycle()
                if (yOffset + cropH >= height) break
                yOffset += (sliceHeight - overlap)
            }
        }
        fullBitmap.recycle()

        val sorted = rawRows.sortedBy { it.top }
        val deduped = mutableListOf<OcrRow>()
        for (row in sorted) {
            val norm = row.text.lowercase(Locale.getDefault()).trim()
            val isDup = deduped.any { existing ->
                abs(existing.top - row.top) < 28 &&
                    (existing.text.lowercase(Locale.getDefault()).trim() == norm ||
                        existing.text.lowercase(Locale.getDefault()).contains(norm) ||
                        norm.contains(existing.text.lowercase(Locale.getDefault())))
            }
            if (!isDup) {
                deduped.add(row)
            }
        }
        return deduped
    }

    private fun extractRowsFromVisionText(visionText: Text, yOffset: Int): List<OcrRow> {
        val allLines = visionText.textBlocks.flatMap { it.lines }.sortedBy { it.boundingBox?.top ?: 0 }
        if (allLines.isEmpty()) return emptyList()

        val rows = mutableListOf<OcrRow>()
        var group = mutableListOf<Text.Line>()
        var groupTop = (allLines.first().boundingBox?.top ?: 0) + yOffset

        for (line in allLines) {
            val box: Rect = line.boundingBox ?: continue
            val top = box.top + yOffset
            if (group.isNotEmpty() && abs(top - groupTop) <= 16) {
                group.add(line)
            } else {
                if (group.isNotEmpty()) {
                    rows.add(buildOcrRow(group, yOffset))
                }
                group = mutableListOf(line)
                groupTop = top
            }
        }
        if (group.isNotEmpty()) {
            rows.add(buildOcrRow(group, yOffset))
        }
        return rows
    }

    private fun buildOcrRow(group: List<Text.Line>, yOffset: Int): OcrRow {
        val ordered = group.sortedBy { it.boundingBox?.left ?: 0 }
        val top = ordered.minOf { (it.boundingBox?.top ?: 0) + yOffset }
        val bottom = ordered.maxOf { (it.boundingBox?.bottom ?: 0) + yOffset }
        val left = ordered.minOf { it.boundingBox?.left ?: 0 }
        val text = ordered.joinToString(" ") { it.text.trim() }
        return OcrRow(top = top, bottom = bottom, left = left, text = text)
    }

    private fun decodeFullBitmap(context: Context, uri: Uri): Bitmap? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeStream(stream, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun processBitmap(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): Text? = suspendCoroutine { continuation ->
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { continuation.resume(it) }
                .addOnFailureListener { continuation.resume(null) }
        } catch (_: Exception) {
            continuation.resume(null)
        }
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

    private fun isRepeatLine(line: String): Boolean {
        val lower = line.lowercase(Locale.getDefault()).trim()
        return lower.startsWith("every ") ||
            lower.startsWith("repeats ") ||
            lower.contains("every year") ||
            lower.contains("every month") ||
            lower.contains("every week") ||
            lower.contains("every day")
    }

    private fun isCategoryLine(line: String): Boolean {
        val lower = line.lowercase(Locale.getDefault()).trim()
        return lower == "my reminders" ||
            lower.endsWith("my reminders") ||
            lower == "family" ||
            lower == "tasks" ||
            lower == "doctors appointment"
    }

    private fun parseRepeatLine(line: String): RepeatRule {
        val lower = line.lowercase(Locale.getDefault())
        return when {
            lower.contains("year") -> RepeatRule(unit = RepeatUnit.YEAR, interval = 1)
            lower.contains("month") -> RepeatRule(unit = RepeatUnit.MONTH, interval = 1)
            lower.contains("week") -> RepeatRule(unit = RepeatUnit.WEEK, interval = 1)
            lower.contains("day") -> RepeatRule(unit = RepeatUnit.DAY, interval = 1)
            else -> RepeatRule()
        }
    }

    private fun isValidReminderTitle(title: String): Boolean {
        if (title.length < 2) return false
        if (parseDateLine(title) != null) return false
        if (isSectionOrNoise(title) || isRepeatLine(title) || isCategoryLine(title)) return false
        return true
    }

    private fun parseDateLine(line: String): Long? {
        val lower = line.lowercase(Locale.getDefault()).trim()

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
}
